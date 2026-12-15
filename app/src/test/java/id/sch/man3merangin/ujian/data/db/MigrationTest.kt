package id.sch.man3merangin.ujian.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationTest {
    @get:Rule val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java
    )

    @Test fun migration1To2KeepsRows() {
        helper.createDatabase("mig.db", 1).apply {
            execSQL("INSERT INTO sync_outbox (id, kind, payloadJson, createdAt, attempts) VALUES ('x','ANSWER','{}',5,2)")
            close()
        }
        val db = helper.runMigrationsAndValidate("mig.db", 2, true, AppDatabase.MIGRATION_1_2)
        db.query("SELECT id, nisn, attempts FROM sync_outbox").use {
            assertEquals(1, it.count)
            it.moveToFirst()
            assertEquals("x", it.getString(0))
            assertEquals("", it.getString(1))
            assertEquals(2, it.getInt(2))
        }
    }

    @Test fun migration2To3KeepsPackagesPublished() {
        helper.createDatabase("mig2.db", 2).apply {
            execSQL("INSERT INTO exam_packages (examId, title, startAt, endAt, envelopeJson, version) VALUES ('e','t',1,2,'{}',1)")
            close()
        }
        val db = helper.runMigrationsAndValidate("mig2.db", 3, true, AppDatabase.MIGRATION_2_3)
        db.query("SELECT published FROM exam_packages").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
    }

    @Test fun migrationToV5KeepsRows() {
        helper.createDatabase("mig4.db", 4).apply {
            execSQL("INSERT INTO exam_sessions (examId, nisn, remainingMs, snapshotElapsed, clockUnverified) VALUES ('e','A',5000,9,1)")
            execSQL("INSERT INTO answers (examId, nisn, questionId, selected, answeredAt) VALUES ('e','A','q1','a',3)")
            close()
        }
        val db = helper.runMigrationsAndValidate("mig4.db", 5, true, AppDatabase.MIGRATION_4_5)
        db.query("SELECT remainingMs, clockUnverified, snapshotBootId, submitId, submittedAt, answersChecksum FROM exam_sessions").use {
            it.moveToFirst()
            assertEquals(5000L, it.getLong(0))
            assertEquals(1, it.getInt(1))
            assertEquals("", it.getString(2))
            assertEquals(true, it.isNull(3))
            assertEquals(true, it.isNull(4))
            assertEquals(true, it.isNull(5))
        }
        db.query("SELECT selected FROM answers").use { it.moveToFirst(); assertEquals("a", it.getString(0)) }
    }

    @Test fun fullChainFrom1To5KeepsRowsInEveryTable() {
        helper.createDatabase("chain.db", 1).apply {
            execSQL("INSERT INTO exam_packages (examId, title, startAt, endAt, envelopeJson, version) VALUES ('e','t',1,2,'{}',1)")
            execSQL("INSERT INTO answers (examId, nisn, questionId, selected, answeredAt) VALUES ('e','A','q1','a',3)")
            execSQL("INSERT INTO violations (id, examId, nisn, category, startedAt, durationMs, questionNo) VALUES ('v','e','A','APP_EXIT',1,2,3)")
            execSQL("INSERT INTO sync_outbox (id, kind, payloadJson, createdAt, attempts) VALUES ('o','ANSWER','{}',5,2)")
            execSQL("INSERT INTO exam_sessions (examId, nisn, remainingMs, snapshotElapsed, clockUnverified) VALUES ('e','A',5000,9,1)")
            close()
        }
        helper.runMigrationsAndValidate("chain.db", 4, true, AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4).apply {
            execSQL("INSERT INTO open_spans (examId, nisn, category, startedAt, startedElapsed, bootId, questionNo) VALUES ('e','A','APP_EXIT',1,2,'7',3)")
            close()
        }
        val db = helper.runMigrationsAndValidate("chain.db", 5, true, AppDatabase.MIGRATION_4_5)
        for (t in listOf("exam_packages", "answers", "violations", "sync_outbox", "exam_sessions", "open_spans")) {
            db.query("SELECT COUNT(*) FROM $t").use { it.moveToFirst(); assertEquals(t, 1, it.getInt(0)) }
        }
        db.query("SELECT published FROM exam_packages").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        db.query("SELECT nisn, attempts FROM sync_outbox").use { it.moveToFirst(); assertEquals("", it.getString(0)); assertEquals(2, it.getInt(1)) }
    }

    @Test fun migration5To6KeepsPackagesAcked() {
        helper.createDatabase("mig5.db", 5).apply {
            execSQL("INSERT INTO exam_packages (examId, title, startAt, endAt, envelopeJson, version, published) VALUES ('e','t',1,2,'{}',3,1)")
            close()
        }
        val db = helper.runMigrationsAndValidate("mig5.db", 6, true, AppDatabase.MIGRATION_5_6)
        db.query("SELECT version, readyAcked FROM exam_packages").use { it.moveToFirst(); assertEquals(3, it.getInt(0)); assertEquals(1, it.getInt(1)) }
    }
}
