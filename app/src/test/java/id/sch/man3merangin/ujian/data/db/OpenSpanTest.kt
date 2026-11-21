package id.sch.man3merangin.ujian.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import id.sch.man3merangin.ujian.data.ViolationRepository
import id.sch.man3merangin.ujian.violation.Detected
import id.sch.man3merangin.ujian.violation.ViolationCategory
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpenSpanTest {
    private val db = AppDatabase.inMemory(RuntimeEnvironment.getApplication())
    private val repo = ViolationRepository(db)
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)
    @After fun tearDown() { db.close() }

    private suspend fun open(category: ViolationCategory = ViolationCategory.APP_EXIT) =
        repo.openSpan("e1", "A", category, startedAt = 1000L, startedElapsed = 500L, bootId = "7", questionNo = 2)

    @Test fun processDeathWhileAwayStillRecordsAppExit() = runBlocking {
        open()
        // new process: a fresh repository on the same database, no live span in memory
        ViolationRepository(db).recoverOpenSpan("e1", "A", nowMs = 9000L, elapsedMs = 6500L, bootId = "7", endAt = 100_000L)
        val v = db.violationDao().forUser("e1", "A").single()
        assertEquals("APP_EXIT", v.category)
        assertEquals(1000L, v.startedAt)
        assertEquals(6000L, v.durationMs)
        assertEquals(2, v.questionNo)
        assertEquals(1, db.outboxDao().pending(10).count { it.kind == "VIOLATION" })
        assertNull(db.openSpanDao().get("e1", "A"))
        // a second recovery finds nothing
        repo.recoverOpenSpan("e1", "A", 9000L, 6500L, "7", 100_000L)
        assertEquals(1, db.violationDao().forUser("e1", "A").size)
    }

    @Test fun normalReturnDeletesOpenSpanAndRecordsOnce() = runBlocking {
        open()
        repo.record("e1", "A", Detected(ViolationCategory.APP_EXIT, 1000L, 4000L), 2, closesSpan = true)
        assertNull(db.openSpanDao().get("e1", "A"))
        assertEquals(1, db.violationDao().forUser("e1", "A").size)
        repo.recoverOpenSpan("e1", "A", 9000L, 6500L, "7", 100_000L)
        assertEquals(1, db.violationDao().forUser("e1", "A").size)
        assertEquals(1, db.outboxDao().pending(10).size)
    }

    @Test fun rebootWhileAwayUsesWallClockDurationCappedAtEnd() = runBlocking {
        open(ViolationCategory.INCOMING_CALL)
        // different boot: elapsed is meaningless, wall clock gap is capped at the exam end
        repo.recoverOpenSpan("e1", "A", nowMs = 61_000L, elapsedMs = 10L, bootId = "8", endAt = 31_000L)
        val v = db.violationDao().forUser("e1", "A").single()
        assertEquals("INCOMING_CALL", v.category)
        assertEquals(30_000L, v.durationMs)
    }

    @Test fun neverReturnedAppOpenedAfterEndRecordsExactlyOneAppExit() = runBlocking {
        db.examPackageDao().insert(ExamPackageEntity("e1", "t", 0L, 31_000L, "{}", 1))
        open() // away since 1000, process died
        // next day: a fresh process runs the recovery on app start, then again before the sync
        repeat(2) { repo.recoverAllOpenSpans(nowMs = 90_000_000L, elapsedMs = 10L, bootId = "8") }
        val v = db.violationDao().forUser("e1", "A").single()
        assertEquals("APP_EXIT", v.category)
        assertEquals(30_000L, v.durationMs) // capped at the exam end
        assertEquals(1, db.outboxDao().pending(10).count { it.kind == "VIOLATION" })
        assertNull(db.openSpanDao().get("e1", "A"))
    }

    @Test fun liveSpanIsNotRecovered() = runBlocking {
        open()
        repo.recoverAllOpenSpans(nowMs = 9000L, elapsedMs = 6500L, bootId = "7", isLive = { e, n -> e == "e1" && n == "A" })
        assertEquals(0, db.violationDao().forUser("e1", "A").size)
        assertEquals(1000L, db.openSpanDao().get("e1", "A")!!.startedAt)
    }

    @Test fun migrationAddsOpenSpanKeepsRows() {
        helper.createDatabase("mig3.db", 3).apply {
            execSQL("INSERT INTO violations (id, examId, nisn, category, startedAt, durationMs, questionNo) VALUES ('v','e','A','APP_EXIT',1,2,3)")
            close()
        }
        val m = helper.runMigrationsAndValidate("mig3.db", 4, true, AppDatabase.MIGRATION_3_4)
        m.query("SELECT id FROM violations").use { assertEquals(1, it.count) }
        m.execSQL("INSERT INTO open_spans (examId, nisn, category, startedAt, startedElapsed, bootId, questionNo) VALUES ('e','A','APP_EXIT',1,2,'7',3)")
        m.query("SELECT COUNT(*) FROM open_spans").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
    }

    @Test fun concurrentRecoveriesRecordExactlyOneAppExit() = runBlocking {
        repeat(20) { i ->
            db.clearAllTables()
            open()
            val a = async(Dispatchers.IO) { repo.recoverOpenSpan("e1", "A", 9000L, 6500L, "7", 100_000L) }
            val b = async(Dispatchers.IO) { ViolationRepository(db).recoverOpenSpan("e1", "A", 9000L, 6500L, "7", 100_000L) }
            a.await(); b.await()
            assertEquals("round $i", 1, db.violationDao().forUser("e1", "A").size)
            assertEquals("round $i", 1, db.outboxDao().pending(10).size)
        }
    }

    @Test fun openingNewSpanRecoversExistingOrphanFirst() = runBlocking {
        open() // orphan from a dead process: away since 1000 (elapsed 500)
        repo.openSpan("e1", "A", ViolationCategory.INCOMING_CALL, startedAt = 5000L, startedElapsed = 4500L, bootId = "7", questionNo = 3)
        val v = db.violationDao().forUser("e1", "A").single()
        assertEquals("APP_EXIT", v.category)
        assertEquals(4000L, v.durationMs)
        val open = db.openSpanDao().get("e1", "A")!!
        assertEquals("INCOMING_CALL", open.category)
        assertEquals(5000L, open.startedAt)
    }
}
