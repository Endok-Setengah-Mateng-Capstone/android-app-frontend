package id.sch.man3merangin.ujian.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface AnswerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(answer: AnswerEntity)

    @Query("SELECT * FROM answers WHERE examId = :examId AND nisn = :nisn")
    suspend fun forUser(examId: String, nisn: String): List<AnswerEntity>

    @Query("DELETE FROM answers WHERE examId = :examId AND nisn = :nisn")
    suspend fun clearForUser(examId: String, nisn: String)
}

@Dao
interface OutboxDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(outbox: OutboxEntity)

    @Query("SELECT * FROM sync_outbox ORDER BY createdAt ASC LIMIT :limit")
    suspend fun pending(limit: Int): List<OutboxEntity>

    @Query("SELECT * FROM sync_outbox WHERE nisn = :nisn ORDER BY createdAt ASC LIMIT :limit")
    suspend fun pending(nisn: String, limit: Int): List<OutboxEntity>

    @Query("SELECT DISTINCT nisn FROM sync_outbox")
    suspend fun pendingNisns(): List<String>

    @Query("DELETE FROM sync_outbox WHERE id IN (:ids)")
    suspend fun delete(ids: List<String>)

    @Query("UPDATE sync_outbox SET attempts = attempts + 1 WHERE id IN (:ids)")
    suspend fun bumpAttempts(ids: List<String>)

    @Query("SELECT COUNT(*) FROM sync_outbox")
    suspend fun count(): Int
}

@Dao
interface ExamPackageDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(pkg: ExamPackageEntity)

    @Query("SELECT * FROM exam_packages WHERE examId = :examId LIMIT 1")
    suspend fun getById(examId: String): ExamPackageEntity?

    @Query("SELECT * FROM exam_packages WHERE published = 1 ORDER BY startAt DESC")
    fun getAllFlow(): Flow<List<ExamPackageEntity>>

    @Query("SELECT * FROM exam_packages ORDER BY startAt DESC")
    suspend fun getAll(): List<ExamPackageEntity>

    @Query("UPDATE exam_packages SET published = (examId IN (:ids))")
    suspend fun setPublished(ids: List<String>)

    @Query("UPDATE exam_packages SET readyAcked = 1 WHERE examId = :examId AND version = :version")
    suspend fun markReadyAcked(examId: String, version: Int)

    @Query("DELETE FROM exam_packages WHERE examId = :examId")
    suspend fun delete(examId: String)
}

@Dao
interface ViolationDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(violation: ViolationEntity)

    @Query("SELECT * FROM violations WHERE examId = :examId AND nisn = :nisn ORDER BY startedAt ASC")
    suspend fun forUser(examId: String, nisn: String): List<ViolationEntity>
}

@Dao
interface ExamSessionDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(session: ExamSessionEntity)

    @Query("UPDATE exam_sessions SET remainingMs = :remainingMs, snapshotElapsed = :snapshotElapsed, snapshotBootId = :snapshotBootId, clockUnverified = :clockUnverified WHERE examId = :examId AND nisn = :nisn")
    suspend fun updateTimer(examId: String, nisn: String, remainingMs: Long, snapshotElapsed: Long, snapshotBootId: String, clockUnverified: Boolean)

    /** Writes the timer columns only, so a concurrent timer persist can never wipe the submit receipt. */
    @Transaction
    suspend fun saveTimer(s: ExamSessionEntity) {
        insertIfAbsent(s)
        updateTimer(s.examId, s.nisn, s.remainingMs, s.snapshotElapsed, s.snapshotBootId, s.clockUnverified)
    }

    @Query("UPDATE exam_sessions SET submitId = :submitId, submittedAt = :submittedAt, answersChecksum = :checksum WHERE examId = :examId AND nisn = :nisn")
    suspend fun markSubmitted(examId: String, nisn: String, submitId: String, submittedAt: Long, checksum: String)

    @Query("SELECT * FROM exam_sessions WHERE examId = :examId AND nisn = :nisn LIMIT 1")
    suspend fun get(examId: String, nisn: String): ExamSessionEntity?

    @Query("SELECT * FROM exam_sessions WHERE submitId IS NULL")
    suspend fun unsubmitted(): List<ExamSessionEntity>
}

@Dao
interface OpenSpanDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(span: OpenSpanEntity)

    @Query("SELECT * FROM open_spans WHERE examId = :examId AND nisn = :nisn LIMIT 1")
    suspend fun get(examId: String, nisn: String): OpenSpanEntity?

    @Query("SELECT * FROM open_spans")
    suspend fun all(): List<OpenSpanEntity>

    @Query("DELETE FROM open_spans WHERE examId = :examId AND nisn = :nisn")
    suspend fun delete(examId: String, nisn: String)
}
