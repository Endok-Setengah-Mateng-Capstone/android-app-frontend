package id.sch.man3merangin.ujian.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ExamPackageEntity::class,
        AnswerEntity::class,
        ViolationEntity::class,
        OutboxEntity::class,
        ExamSessionEntity::class,
        OpenSpanEntity::class
    ],
    version = 6,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun answerDao(): AnswerDao
    abstract fun outboxDao(): OutboxDao
    abstract fun examPackageDao(): ExamPackageDao
    abstract fun violationDao(): ViolationDao
    abstract fun examSessionDao(): ExamSessionDao
    abstract fun openSpanDao(): OpenSpanDao

    companion object {
        // ponytail: pre-upgrade rows get nisn '' (payload has no nisn); the worker sends them with the active session, acceptable for one-off legacy rows
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sync_outbox ADD COLUMN nisn TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE exam_packages ADD COLUMN published INTEGER NOT NULL DEFAULT 1")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS open_spans (examId TEXT NOT NULL, nisn TEXT NOT NULL, category TEXT NOT NULL, " +
                        "startedAt INTEGER NOT NULL, startedElapsed INTEGER NOT NULL, bootId TEXT NOT NULL, questionNo INTEGER NOT NULL, " +
                        "PRIMARY KEY(examId, nisn))"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE exam_sessions ADD COLUMN snapshotBootId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE exam_sessions ADD COLUMN submitId TEXT")
                db.execSQL("ALTER TABLE exam_sessions ADD COLUMN submittedAt INTEGER")
                db.execSQL("ALTER TABLE exam_sessions ADD COLUMN answersChecksum TEXT")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE exam_packages ADD COLUMN readyAcked INTEGER NOT NULL DEFAULT 1")
            }
        }

        private const val DB_NAME = "man3_ujian.db"

        fun build(context: Context): AppDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                DB_NAME
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).build()
        }

        fun inMemory(context: Context): AppDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                AppDatabase::class.java
            ).allowMainThreadQueries().build()
        }
    }
}
