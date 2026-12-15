package id.sch.man3merangin.ujian.exam

import android.util.Log
import id.sch.man3merangin.ujian.data.AnswerRepository
import id.sch.man3merangin.ujian.data.db.AppDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
