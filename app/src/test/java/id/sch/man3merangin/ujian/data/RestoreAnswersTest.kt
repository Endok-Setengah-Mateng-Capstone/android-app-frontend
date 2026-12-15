package id.sch.man3merangin.ujian.data

import id.sch.man3merangin.ujian.data.db.AnswerEntity
import id.sch.man3merangin.ujian.data.db.AppDatabase
import id.sch.man3merangin.ujian.data.net.DeviceMismatchException
import id.sch.man3merangin.ujian.data.net.ExamApi
import id.sch.man3merangin.ujian.data.net.FakeExamApi
import id.sch.man3merangin.ujian.data.net.RemoteAnswer
import id.sch.man3merangin.ujian.data.net.RemoteAnswers
import id.sch.man3merangin.ujian.time.MemoryClockStore
import id.sch.man3merangin.ujian.time.TrustedClock
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RestoreAnswersTest {
    private lateinit var db: AppDatabase
    private val fake = FakeExamApi()
    private lateinit var repo: ExamRepository
    private fun clock() = TrustedClock(elapsed = { 1_000L }, store = MemoryClockStore())

    @Before fun setUp() {
        db = AppDatabase.inMemory(RuntimeEnvironment.getApplication())
        repo = ExamRepository(fake, db, clock())
    }

    @After fun tearDown() { db.close() }

    private fun local(q: String, sel: String, at: Long) = runBlocking { db.answerDao().upsert(AnswerEntity("e1", "A", q, sel, at)) }
    private fun stored() = runBlocking { db.answerDao().forUser("e1", "A") }.associate { it.questionId to it.selected }
    private fun remote(vararg a: RemoteAnswer, submittedAt: Long? = null) { fake.remote = RemoteAnswers(a.toList(), submittedAt) }

    @Test fun restoreMergesNewerRemoteOnly() = runBlocking {
        local("q1", "a", 2000); local("q2", "a", 2000)
        remote(RemoteAnswer("q1", listOf("b"), 1000), RemoteAnswer("q2", listOf("c", "b"), 3000), RemoteAnswer("q3", listOf("d"), 500))
        repo.restoreAnswers("e1", "A")
        assertEquals(mapOf("q1" to "a", "q2" to "b,c", "q3" to "d"), stored())
    }

    @Test fun restoreCreatesNoOutboxRows() = runBlocking {
        remote(RemoteAnswer("q1", listOf("b"), 1000), submittedAt = 9000)
        repo.restoreAnswers("e1", "A")
        assertEquals(0, db.outboxDao().count())
    }

    @Test fun restoreNeverOverwritesAfterLocalSubmit() = runBlocking {
        local("q1", "a", 2000)
        AnswerRepository(db, { 5000L }).submit("e1", "A")
        remote(RemoteAnswer("q1", listOf("z"), 99_000))
        repo.restoreAnswers("e1", "A")
        assertEquals(mapOf("q1" to "a"), stored())
    }

    @Test fun remoteSubmitMarksLocalSubmittedWithReceipt() = runBlocking {
        local("q1", "a", 2000)
        remote(RemoteAnswer("q2", listOf("b"), 3000), submittedAt = 7000)
        repo.restoreAnswers("e1", "A")
        val r = AnswerRepository(db).receipt("e1", "A")
        assertNotNull(r)
        assertEquals(7000L, r!!.submittedAt)
        assertEquals(0, db.outboxDao().count())
    }

    @Test fun notSubmittedRemotelyLeavesNoReceipt() = runBlocking {
        remote(RemoteAnswer("q2", listOf("b"), 3000))
        repo.restoreAnswers("e1", "A")
        assertNull(AnswerRepository(db).receipt("e1", "A"))
    }

    @Test fun networkFailureIsSilentButMismatchPropagates() = runBlocking {
        val down = ExamRepository(object : ExamApi by fake {
            override suspend fun myAnswers(examId: String): RemoteAnswers = throw IOException("down")
        }, db, clock())
        down.restoreAnswers("e1", "A")
        fake.mismatch = true
        try { repo.restoreAnswers("e1", "A"); fail() } catch (_: DeviceMismatchException) {}
    }

    @Test fun restoreMismatchBlocksAndSuccessUnblocks() = runBlocking {
        val blocked = BlockedExams()
        val r = ExamRepository(fake, db, clock(), blocked)
        fake.mismatch = true
        try { r.restoreAnswers("e1", "A"); fail() } catch (_: DeviceMismatchException) {}
        assertTrue(blocked.isBlocked("A", "e1"))
        fake.mismatch = false
        r.restoreAnswers("e1", "A")
        assertTrue(!blocked.isBlocked("A", "e1"))
    }
}
