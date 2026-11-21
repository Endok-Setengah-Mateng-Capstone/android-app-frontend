package id.sch.man3merangin.ujian.data

import androidx.room.withTransaction
import id.sch.man3merangin.ujian.data.db.AppDatabase
import id.sch.man3merangin.ujian.data.db.OpenSpanEntity
import id.sch.man3merangin.ujian.data.db.OutboxEntity
import id.sch.man3merangin.ujian.violation.ViolationCategory
import id.sch.man3merangin.ujian.data.db.ViolationEntity
import id.sch.man3merangin.ujian.violation.Detected
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
data class ViolationPayload(
    val examId: String,
    val category: String,
    val startedAt: Long,
    val durationMs: Long,
    val questionNo: Int
)

class ViolationRepository(
    private val db: AppDatabase,
    private val uuid: () -> String = { UUID.randomUUID().toString() }
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun record(examId: String, nisn: String, d: Detected, questionNo: Int, closesSpan: Boolean = false) = withContext(Dispatchers.IO) {
        val violationId = uuid()
        val violationEntity = ViolationEntity(
            id = violationId,
            examId = examId,
            nisn = nisn,
            category = d.category.name,
            startedAt = d.startedAt,
            durationMs = d.durationMs,
            questionNo = questionNo
        )

        val payload = ViolationPayload(
            examId = examId,
            category = d.category.name,
            startedAt = d.startedAt,
            durationMs = d.durationMs,
            questionNo = questionNo
        )

        val outboxEntity = OutboxEntity(
            id = violationId, // server uses the item id as the violation PK
            kind = "VIOLATION",
            payloadJson = json.encodeToString(payload),
            createdAt = d.startedAt,
            nisn = nisn
        )

        db.withTransaction {
            db.violationDao().insert(violationEntity)
            db.outboxDao().insert(outboxEntity)
            if (closesSpan) db.openSpanDao().delete(examId, nisn)
        }
    }

    suspend fun openSpan(
        examId: String, nisn: String, category: ViolationCategory,
        startedAt: Long, startedElapsed: Long, bootId: String, questionNo: Int
    ) {
        val endAt = db.examPackageDao().getById(examId)?.endAt ?: Long.MAX_VALUE
        db.withTransaction {
            // an orphan still stored for this exam is recorded first, or the upsert would silently replace (lose) it
            recoverOpenSpan(examId, nisn, startedAt, startedElapsed, bootId, endAt)
            db.openSpanDao().upsert(OpenSpanEntity(examId, nisn, category.name, startedAt, startedElapsed, bootId, questionNo))
        }
    }

    /**
     * Recovers every orphaned span (any exam, any NISN) except [isLive] ones. Called on app start and before each sync,
     * so an exam the student never reopens still gets its APP_EXIT. One failing span does not block the others.
     */
    suspend fun recoverAllOpenSpans(
        nowMs: Long, elapsedMs: Long, bootId: String,
        isLive: (examId: String, nisn: String) -> Boolean = { _, _ -> false }
    ) {
        for (s in db.openSpanDao().all()) {
            if (isLive(s.examId, s.nisn)) continue
            // package gone: nothing to cap against, the wall-clock gap is used as is
            val endAt = db.examPackageDao().getById(s.examId)?.endAt ?: Long.MAX_VALUE
            try {
                recoverOpenSpan(s.examId, s.nisn, nowMs, elapsedMs, bootId, endAt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("ViolationRepository", "Failed to recover open span", e)
            }
        }
    }

    /**
     * Records the span left open by a dead process as ONE violation and deletes it in the same transaction.
     * Same boot: duration from the monotonic clock. Rebooted: wall-clock gap, capped at the exam end.
     */
    suspend fun recoverOpenSpan(examId: String, nisn: String, nowMs: Long, elapsedMs: Long, bootId: String, endAt: Long) {
        // read, violation + outbox rows and delete in ONE transaction: a concurrent recovery finds the row gone
        db.withTransaction {
            val s = db.openSpanDao().get(examId, nisn) ?: return@withTransaction
            // ponytail: BOOT_COUNT may be unavailable (-1 both times); elapsed < startedElapsed then still reveals a reboot
            val sameBoot = s.bootId == bootId && elapsedMs >= s.startedElapsed
            val duration = if (sameBoot) elapsedMs - s.startedElapsed else minOf(nowMs, endAt) - s.startedAt
            record(
                examId, nisn,
                Detected(ViolationCategory.valueOf(s.category), s.startedAt, duration.coerceAtLeast(0L)),
                s.questionNo, closesSpan = true
            )
        }
    }
}
