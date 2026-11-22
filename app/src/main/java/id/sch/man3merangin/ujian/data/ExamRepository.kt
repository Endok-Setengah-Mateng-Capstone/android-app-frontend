package id.sch.man3merangin.ujian.data

import androidx.room.withTransaction
import id.sch.man3merangin.ujian.data.db.AnswerEntity
import id.sch.man3merangin.ujian.data.db.AppDatabase
import id.sch.man3merangin.ujian.data.db.ExamPackageEntity
import id.sch.man3merangin.ujian.data.db.ExamSessionEntity
import id.sch.man3merangin.ujian.data.net.DeviceMismatchException
import id.sch.man3merangin.ujian.data.net.ExamApi
import id.sch.man3merangin.ujian.data.net.ExamSummary
import id.sch.man3merangin.ujian.time.TrustedClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

sealed interface DownloadResult {
    data class Success(val downloaded: Int) : DownloadResult
    data class Error(val message: String) : DownloadResult
}

class ExamRepository(
    private val api: ExamApi,
    private val db: AppDatabase,
    private val clock: TrustedClock,
    val blocked: BlockedExams = BlockedExams(),
    private val owner: () -> String? = { null } // active student; keys the device block
) {
    private val json = Json { ignoreUnknownKeys = true }

    // last successful GET /exams, to tell listed-but-not-downloaded exams from ready ones
    @Volatile private var listing: List<ExamSummary> = emptyList()

    fun packages(): Flow<List<ExamPackageEntity>> = db.examPackageDao().getAllFlow()

    /** Exams the server lists that have no local package yet ("Belum diunduh"). */
    suspend fun missing(): List<ExamSummary> {
        val have = db.examPackageDao().getAll().map { it.examId }.toSet()
        return listing.filter { it.examId !in have }
    }

    /** [downloaded] new packages; [failures] = listing or per-exam download errors (worker retries when > 0). */
    data class RefreshResult(val downloaded: Int, val failures: Int)

    suspend fun refresh(): RefreshResult {
        var count = 0
        var failures = 0
        val remoteExams = try {
            clock.sync(api.serverTime())
            api.listExams().also {
                listing = it
                db.examPackageDao().setPublished(it.map { e -> e.examId })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return RefreshResult(0, 1)
        }
        for (exam in remoteExams) {
            try {
                val local = db.examPackageDao().getById(exam.examId)
                if (local == null || exam.version > local.version) {
                    val env = try {
                        api.downloadPackage(exam.examId)
                    } catch (e: DeviceMismatchException) {
                        owner()?.let { blocked.block(it, exam.examId) }
                        throw e
                    }
                    db.examPackageDao().insert(
                        ExamPackageEntity(
                            examId = exam.examId,
                            title = env.title,
                            startAt = env.startAt,
                            endAt = env.endAt,
                            envelopeJson = json.encodeToString(env),
                            version = exam.version,
                            readyAcked = false
                        )
                    )
                    count++
                }
                sendReady(exam.examId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failures++
            }
        }
        return RefreshResult(count, failures)
    }

    /** POST /ready for a package the server has not acknowledged yet; a failure keeps the package and is retried on the next refresh. */
    private suspend fun sendReady(examId: String) {
        val pkg = db.examPackageDao().getById(examId)?.takeIf { !it.readyAcked } ?: return
        try {
            api.ready(examId, pkg.version)
            db.examPackageDao().markReadyAcked(examId, pkg.version)
            owner()?.let { blocked.unblock(it, examId) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: DeviceMismatchException) {
            owner()?.let { blocked.block(it, examId) }
        } catch (_: Exception) {
        }
    }

    /** Cheap my-answers probe for the active student's blocked exams: success means the guru reset the binding. Returns true if any block was lifted. */
    suspend fun retryBlocked(): Boolean {
        val nisn = owner() ?: return false
        var lifted = false
        for (examId in blocked.examsOf(nisn)) {
            try {
                api.myAnswers(examId)
                lifted = blocked.unblock(nisn, examId) || lifted
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // still blocked or offline: retried on the next run
            }
        }
        return lifted
    }

    /** Button "Unduh sekarang": the same download as the periodic worker, run directly (not through WorkManager). */
    suspend fun downloadNow(): DownloadResult {
        val r = refresh()
        return if (r.failures > 0) DownloadResult.Error("Gagal mengunduh paket ujian") else DownloadResult.Success(r.downloaded)
    }

    /**
     * Merges the server copy into Room: newer answeredAt wins, no outbox rows (the server already has these).
     * Does nothing once the exam is submitted locally. A remote submit marks the exam submitted here.
     * Network errors are ignored (offline start); [DeviceMismatchException] propagates.
     */
    suspend fun restoreAnswers(examId: String, nisn: String) {
        val remote = try {
            api.myAnswers(examId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DeviceMismatchException) {
            blocked.block(nisn, examId)
            throw e
        } catch (_: Exception) {
            return
        }
        blocked.unblock(nisn, examId)
        db.withTransaction {
            val sessions = db.examSessionDao()
            if (sessions.get(examId, nisn)?.submitId != null) return@withTransaction
            val local = db.answerDao().forUser(examId, nisn).associateBy { it.questionId }
            for (r in remote.answers) {
                if (r.answeredAt > (local[r.questionId]?.answeredAt ?: Long.MIN_VALUE)) {
                    db.answerDao().upsert(AnswerEntity(examId, nisn, r.questionId, r.selected.sorted().joinToString(","), r.answeredAt))
                }
            }
            remote.submittedAt?.let {
                sessions.insertIfAbsent(ExamSessionEntity(examId, nisn, 0L, 0L, "", false))
                sessions.markSubmitted(examId, nisn, UUID.randomUUID().toString(), it, answersChecksum(db.answerDao().forUser(examId, nisn)))
            }
        }
    }
}
