package id.sch.man3merangin.ujian.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "exam_packages")
data class ExamPackageEntity(
    @PrimaryKey val examId: String,
    val title: String,
    val startAt: Long,
    val endAt: Long,
    val envelopeJson: String,
    val version: Int,
    val published: Boolean = true, // false once the exam disappears from GET /exams; package kept for pending answers
    val readyAcked: Boolean = true // false while POST /ready still has to be (re)sent
)

@Entity(
    tableName = "answers",
    primaryKeys = ["examId", "nisn", "questionId"]
)
data class AnswerEntity(
    val examId: String,
    val nisn: String,
    val questionId: String,
    val selected: String, // Comma-joined sorted option IDs, "" for none
    val answeredAt: Long
)

@Entity(tableName = "violations")
data class ViolationEntity(
    @PrimaryKey val id: String,
    val examId: String,
    val nisn: String,
    val category: String,
    val startedAt: Long,
    val durationMs: Long,
    val questionNo: Int
)

@Entity(tableName = "sync_outbox")
data class OutboxEntity(
    @PrimaryKey val id: String,
    val kind: String, // ANSWER, VIOLATION, SUBMIT
    val payloadJson: String,
    val createdAt: Long,
    val attempts: Int = 0,
    val nisn: String = "" // owner of the row; '' only for rows created before migration 1->2
)

@Entity(
    tableName = "exam_sessions",
    primaryKeys = ["examId", "nisn"]
)
data class ExamSessionEntity(
    val examId: String,
    val nisn: String,
    val remainingMs: Long,
    val snapshotElapsed: Long,
    /** Boot (BOOT_COUNT) the snapshot was taken in; "" when unavailable. */
    @ColumnInfo(defaultValue = "''") val snapshotBootId: String,
    val clockUnverified: Boolean,
    /** Id of the SUBMIT outbox row once submitted (the receipt code derives from it); null while the exam is open. */
    val submitId: String? = null,
    val submittedAt: Long? = null,
    /** SHA-256 of the sorted answers, fixed inside the submit transaction. */
    val answersChecksum: String? = null
)

/** An away span that has started but is not yet recorded as a violation; survives process death. */
@Entity(tableName = "open_spans", primaryKeys = ["examId", "nisn"])
data class OpenSpanEntity(
    val examId: String,
    val nisn: String,
    val category: String,
    val startedAt: Long,
    val startedElapsed: Long,
    val bootId: String,
    val questionNo: Int
)
