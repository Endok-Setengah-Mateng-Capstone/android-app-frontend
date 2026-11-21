package id.sch.man3merangin.ujian.exam

import android.os.SystemClock
import android.util.Log
import id.sch.man3merangin.ujian.data.AnswerRepository
import id.sch.man3merangin.ujian.data.ViolationRepository
import id.sch.man3merangin.ujian.data.db.AppDatabase
import id.sch.man3merangin.ujian.data.db.ExamSessionEntity
import id.sch.man3merangin.ujian.time.TrustedClock
import id.sch.man3merangin.ujian.violation.Detected
import id.sch.man3merangin.ujian.violation.ViolationCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

interface SessionStore {
    fun get(examId: String, nisn: String): ExamSessionEntity?
    fun put(session: ExamSessionEntity)
}

/** Room-backed store. Blocking by contract: call from a background thread, never from Main. */
class DbSessionStore(private val db: AppDatabase) : SessionStore {
    override fun get(examId: String, nisn: String) = runBlocking { db.examSessionDao().get(examId, nisn) }
    override fun put(session: ExamSessionEntity) = runBlocking { db.examSessionDao().saveTimer(session) }
}

/**
 * Fixed window: everyone ends at endAt. Synced clock -> endAt - server now. Unsynced -> the stored remaining
 * counts down by monotonic time within one boot, is reused unchanged after a reboot, and is always capped by the wall clock.
 */
class ExamTimer(
    private val clock: TrustedClock,
    private val elapsed: () -> Long = { SystemClock.elapsedRealtime() },
    private val wall: () -> Long = { System.currentTimeMillis() },
    private val store: SessionStore
) {
    fun remainingMs(examId: String, nisn: String, endAt: Long): Long {
        clock.nowMs()?.let { return (endAt - it).coerceAtLeast(0L) }

        val session = store.get(examId, nisn)
        val curElapsed = elapsed()
        val wallCap = (endAt - wall()).coerceAtLeast(0L)
        if (session == null) {
            persist(examId, nisn, wallCap, clockUnverified = true)
            return wallCap
        }
        val rebooted = curElapsed < session.snapshotElapsed // time while the phone was off is not counted
        val stored = if (rebooted) session.remainingMs else session.remainingMs - (curElapsed - session.snapshotElapsed)
        val effective = stored.coerceIn(0L, wallCap)
        if (rebooted) persist(examId, nisn, effective, clockUnverified = true) // new snapshot base for this boot
        return effective
    }

    fun persist(examId: String, nisn: String, remainingMs: Long, clockUnverified: Boolean = false) {
        store.put(ExamSessionEntity(examId, nisn, remainingMs, elapsed(), clockUnverified))
    }

    /** Call when the exam (re)opens. Resuming without a trusted clock records the info event CLOCK_UNVERIFIED (no alarm). */
    suspend fun resume(examId: String, nisn: String, endAt: Long, violations: ViolationRepository, questionNo: Int): Long {
        val unverifiedResume = withContext(Dispatchers.IO) { clock.nowMs() == null && store.get(examId, nisn) != null }
        val remaining = withContext(Dispatchers.IO) {
            remainingMs(examId, nisn, endAt).also { persist(examId, nisn, it, clockUnverified = clock.nowMs() == null) }
        }
        if (unverifiedResume) {
            try {
                violations.record(examId, nisn, Detected(ViolationCategory.CLOCK_UNVERIFIED, wall(), 0L), questionNo)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ExamTimer", "Failed to record CLOCK_UNVERIFIED", e) // info event only; never block the exam
            }
        }
        return remaining
    }
}

object AutoSubmit {
    /** Submits once when the time is up; false when not due or already submitted. Blocking timer work runs on IO. */
    suspend fun runIfDue(examId: String, nisn: String, timer: ExamTimer, endAt: Long, answers: AnswerRepository): Boolean {
        if (withContext(Dispatchers.IO) { timer.remainingMs(examId, nisn, endAt) } > 0) return false
        return answers.submit(examId, nisn)
    }

    /** App open and before each sync: every started, unsubmitted exam whose time is up gets submitted. */
    suspend fun runAllDue(db: AppDatabase, timer: ExamTimer, answers: AnswerRepository) {
        for (s in db.examSessionDao().unsubmitted()) {
            val endAt = db.examPackageDao().getById(s.examId)?.endAt ?: continue
            try {
                runIfDue(s.examId, s.nisn, timer, endAt, answers)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("AutoSubmit", "auto-submit failed, retried on the next run", e)
            }
        }
    }
}
