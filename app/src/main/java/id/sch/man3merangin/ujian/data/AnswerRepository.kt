package id.sch.man3merangin.ujian.data

import androidx.room.withTransaction
import id.sch.man3merangin.ujian.data.db.AnswerEntity
import id.sch.man3merangin.ujian.data.db.AppDatabase
import id.sch.man3merangin.ujian.data.db.ExamSessionEntity
import id.sch.man3merangin.ujian.data.db.OutboxEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.UUID

class ExamEndedException : Exception("Waktu ujian telah berakhir")

@Serializable
data class AnswerPayload(
    val examId: String,
    val questionId: String,
    val selected: List<String>,
    val answeredAt: Long
)

@Serializable
data class SubmitPayload(
    val examId: String,
    val submittedAt: Long
)

/** What the student sees after submitting; all fields are derived from stored data. */
data class SubmitReceipt(val code: String, val submittedAt: Long, val checksum: String)

class AnswerRepository(
    private val db: AppDatabase,
    // production passes TrustedClock.nowMs() with a wall-clock fallback
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val uuid: () -> String = { UUID.randomUUID().toString() },
    // true once the exam window is over (ExamTimer); blocking, called on IO
    private val isEnded: (examId: String, nisn: String) -> Boolean = { _, _ -> false }
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun save(examId: String, nisn: String, questionId: String, selected: Set<String>) = withContext(Dispatchers.IO) {
        if (isEnded(examId, nisn)) throw ExamEndedException()
        val now = clock()
        val sortedList = selected.sorted()
        val joined = sortedList.joinToString(",")

        val answerEntity = AnswerEntity(
            examId = examId,
            nisn = nisn,
            questionId = questionId,
            selected = joined,
            answeredAt = now
        )

        val payload = AnswerPayload(
            examId = examId,
            questionId = questionId,
            selected = sortedList,
            answeredAt = now
        )

        val outboxEntity = OutboxEntity(
            id = uuid(),
            kind = "ANSWER",
            payloadJson = json.encodeToString(payload),
            createdAt = now,
            nisn = nisn
        )

        // withTransaction = suspend-friendly runInTransaction: one atomic Room transaction
        db.withTransaction {
            // a submitted exam is locked; checked in the same transaction as the write so a racing submit cannot be overwritten
            if (db.examSessionDao().get(examId, nisn)?.submitId != null) throw ExamEndedException()
            db.answerDao().upsert(answerEntity)
            db.outboxDao().insert(outboxEntity)
        }
    }

    suspend fun load(examId: String, nisn: String): Map<String, Set<String>> = withContext(Dispatchers.IO) {
        val list = db.answerDao().forUser(examId, nisn)
        list.associate { entity ->
            val set = if (entity.selected.isBlank()) {
                emptySet()
            } else {
                entity.selected.split(",").filter { it.isNotBlank() }.toSet()
            }
            entity.questionId to set
        }
    }

    /** Idempotent: one SUBMIT row and one session mark in a single transaction. Returns false if already submitted. */
    suspend fun submit(examId: String, nisn: String): Boolean = withContext(Dispatchers.IO) {
        val now = clock()
        val id = uuid()
        val outboxEntity = OutboxEntity(
            id = id,
            kind = "SUBMIT",
            payloadJson = json.encodeToString(SubmitPayload(examId = examId, submittedAt = now)),
            createdAt = now,
            nisn = nisn
        )
        db.withTransaction {
            val dao = db.examSessionDao()
            if (dao.get(examId, nisn)?.submitId != null) return@withTransaction false
            dao.insertIfAbsent(ExamSessionEntity(examId, nisn, 0L, 0L, "", false))
            dao.markSubmitted(examId, nisn, id, now, checksum(db.answerDao().forUser(examId, nisn)))
            db.outboxDao().insert(outboxEntity)
            true
        }
    }

    /** Receipt of a submitted exam: code from the SUBMIT row id, its time and the checksum fixed at submit time. */
    suspend fun receipt(examId: String, nisn: String): SubmitReceipt? = withContext(Dispatchers.IO) {
        val s = db.examSessionDao().get(examId, nisn) ?: return@withContext null
        val id = s.submitId ?: return@withContext null
        SubmitReceipt(id.take(8).uppercase().chunked(4).joinToString("-"), s.submittedAt ?: return@withContext null, s.answersChecksum ?: return@withContext null)
    }

    /** SHA-256 hex of the sorted `questionId:selected` lines. */
    private fun checksum(answers: List<AnswerEntity>): String {
        val lines = answers.sortedBy { it.questionId }.joinToString("\n") { "${it.questionId}:${it.selected}" }
        return MessageDigest.getInstance("SHA-256").digest(lines.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
