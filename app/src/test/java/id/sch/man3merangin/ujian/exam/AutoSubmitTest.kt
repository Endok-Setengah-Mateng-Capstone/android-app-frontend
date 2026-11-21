package id.sch.man3merangin.ujian.exam

import id.sch.man3merangin.ujian.data.AnswerRepository
import id.sch.man3merangin.ujian.data.ExamEndedException
import id.sch.man3merangin.ujian.data.ViolationRepository
import id.sch.man3merangin.ujian.data.db.AppDatabase
import id.sch.man3merangin.ujian.data.db.ExamPackageEntity
import id.sch.man3merangin.ujian.time.MemoryClockStore
import id.sch.man3merangin.ujian.time.TrustedClock
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutoSubmitTest {
    private val db = AppDatabase.inMemory(RuntimeEnvironment.getApplication())
    private val end = 1_060_000L
    private var elapsed = 10_000L
    private var wall = 1_000_000L
    private var n = 0
    private val clock = TrustedClock(elapsed = { elapsed }, store = MemoryClockStore())
    private val timer = ExamTimer(clock, { elapsed }, { wall }, DbSessionStore(db))
    private val answers = AnswerRepository(db, { wall }, { "uuid-${n++}" }, { e, nisn -> timer.remainingMs(e, nisn, end) <= 0 })

    @After fun tearDown() { db.close() }

    private fun submitRows() = runBlocking { db.outboxDao().pending(50).count { it.kind == "SUBMIT" } }

    @Test fun submitsOnceWhenTimeUp() = runBlocking {
        timer.remainingMs("e", "n", end) // exam started
        wall = end + 1
        assertTrue(AutoSubmit.runIfDue("e", "n", timer, end, answers))
        assertFalse(AutoSubmit.runIfDue("e", "n", timer, end, answers))
        assertEquals(1, submitRows())
    }

    @Test fun saveAfterSubmitThrows() = runBlocking {
        timer.remainingMs("e", "n", end)
        answers.save("e", "n", "q1", setOf("a"))
        assertTrue(answers.submit("e", "n"))
        assertThrows(ExamEndedException::class.java) { runBlocking { answers.save("e", "n", "q1", setOf("b")) } }
        assertEquals("a", db.answerDao().forUser("e", "n").single().selected)
        assertEquals(1, db.outboxDao().pending(50).count { it.kind == "ANSWER" })
    }

    @Test fun receiptChecksumIsFixedAtSubmitTime() = runBlocking {
        timer.remainingMs("e", "n", end)
        answers.save("e", "n", "q1", setOf("a"))
        answers.submit("e", "n")
        val first = answers.receipt("e", "n")!!
        db.answerDao().upsert(id.sch.man3merangin.ujian.data.db.AnswerEntity("e", "n", "q1", "z", 1L)) // tampering after submit
        assertEquals(first, answers.receipt("e", "n"))
    }

    @Test fun notDueDoesNotSubmit() = runBlocking {
        assertFalse(AutoSubmit.runIfDue("e", "n", timer, end, answers))
        assertEquals(0, submitRows())
    }

    @Test fun appOpenedAfterEndSubmitsImmediately() = runBlocking {
        db.examPackageDao().insert(ExamPackageEntity("e", "t", 0, end, "{}", 1))
        timer.remainingMs("e", "n", end) // started earlier
        wall = end + 3_600_000L // phone was off past the end
        elapsed = 100L // rebooted
        AutoSubmit.runAllDue(db, timer, answers) // app-open / SyncWorker entry point
        AutoSubmit.runAllDue(db, timer, answers)
        assertEquals(1, submitRows())
        assertEquals("uuid-0", db.examSessionDao().get("e", "n")!!.submitId)
    }

    @Test fun saveAfterEndThrowsExamEnded() = runBlocking {
        timer.remainingMs("e", "n", end)
        wall = end + 1
        assertThrows(ExamEndedException::class.java) { runBlocking { answers.save("e", "n", "q1", setOf("a")) } }
        assertTrue(db.answerDao().forUser("e", "n").isEmpty())
        assertEquals(0, db.outboxDao().count())
    }

    @Test fun unverifiedResumeRecordsClockUnverifiedEvent() = runBlocking {
        val violations = ViolationRepository(db)
        timer.resume("e", "n", end, violations, 1) // first start: nothing to resume
        assertTrue(db.violationDao().forUser("e", "n").isEmpty())
        timer.resume("e", "n", end, violations, 3) // unsynced resume
        val v = db.violationDao().forUser("e", "n").single()
        assertEquals("CLOCK_UNVERIFIED", v.category)
        assertEquals(3, v.questionNo)
        assertEquals(1, db.outboxDao().pending(50).count { it.kind == "VIOLATION" })
    }

    @Test fun syncedResumeRecordsNoEvent() = runBlocking {
        clock.sync(1_000_000L)
        val violations = ViolationRepository(db)
        timer.resume("e", "n", end, violations, 1)
        timer.resume("e", "n", end, violations, 1)
        assertTrue(db.violationDao().forUser("e", "n").isEmpty())
    }
}
