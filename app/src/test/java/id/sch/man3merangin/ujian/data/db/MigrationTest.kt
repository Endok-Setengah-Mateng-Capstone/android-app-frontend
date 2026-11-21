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
        db.query("SELECT remainingMs, clockUnverified, submitId, submittedAt FROM exam_sessions").use {
            it.moveToFirst()
            assertEquals(5000L, it.getLong(0))
            assertEquals(1, it.getInt(1))
            assertEquals(true, it.isNull(2))
            assertEquals(0L, it.getLong(3))
        }
        db.query("SELECT selected FROM answers").use { it.moveToFirst(); assertEquals("a", it.getString(0)) }
    }
}
