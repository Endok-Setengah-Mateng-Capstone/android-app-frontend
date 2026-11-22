package id.sch.man3merangin.ujian.work

import androidx.work.ListenableWorker.Result
import androidx.work.testing.TestListenableWorkerBuilder
import id.sch.man3merangin.ujian.UjianApplication
import id.sch.man3merangin.ujian.data.BlockedExams
import id.sch.man3merangin.ujian.data.ExamRepository
import id.sch.man3merangin.ujian.data.db.AppDatabase
import id.sch.man3merangin.ujian.time.MemoryClockStore
import id.sch.man3merangin.ujian.time.TrustedClock
import id.sch.man3merangin.ujian.data.db.OutboxEntity
import id.sch.man3merangin.ujian.data.net.ApiException
import id.sch.man3merangin.ujian.data.net.DeviceMismatchException
import id.sch.man3merangin.ujian.data.net.ExamApi
import id.sch.man3merangin.ujian.data.net.FakeExamApi
import id.sch.man3merangin.ujian.data.net.SyncItem
import id.sch.man3merangin.ujian.data.net.SyncResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = UjianApplication::class)
class SyncWorkerTest {
    private val app get() = RuntimeEnvironment.getApplication() as UjianApplication
    private lateinit var db: AppDatabase
    private lateinit var fake: FakeExamApi

    @Before fun setUp() {
        db = AppDatabase.inMemory(app)
        fake = FakeExamApi()
        app.session.rememberToken("A", "tokA")
        app.database = db
        app.api = fake
    }
    @After fun tearDown() { db.close() }

    private fun seed(n: Int) = runBlocking {
        repeat(n) { db.outboxDao().insert(OutboxEntity("id$it", "ANSWER", "{}", it.toLong(), 0, "A")) }
    }
    private fun run() = runBlocking { TestListenableWorkerBuilder<SyncWorker>(app).build().doWork() }
    private fun ids() = runBlocking { db.outboxDao().pending(100).map { it.id } }

    @Test fun deletesOnlyAcceptedIds() {
        seed(3)
        app.api = object : ExamApi by fake {
            override suspend fun sync(batch: List<SyncItem>, sessionToken: String) = SyncResult(listOf("id0", "id2"))
        }
        assertEquals(Result.success(), run())
        assertEquals(listOf("id1"), ids())
    }

    @Test fun ioExceptionReturnsRetryAndKeepsRows() {
        seed(2)
        app.api = object : ExamApi by fake {
            override suspend fun sync(batch: List<SyncItem>, sessionToken: String): SyncResult = throw IOException("down")
        }
        assertEquals(Result.retry(), run())
        assertEquals(listOf("id0", "id1"), ids())
    }

    @Test fun retryResendsSameIds() {
        seed(2)
        val sent = mutableListOf<List<String>>()
        var fail = true
        app.api = object : ExamApi by fake {
            // server accepted, client timed out
            override suspend fun sync(batch: List<SyncItem>, sessionToken: String): SyncResult {
                sent += batch.map { it.id }
                if (fail) throw IOException("timeout")
                return SyncResult(batch.map { it.id })
            }
        }
        assertEquals(Result.retry(), run())
        fail = false
        assertEquals(Result.success(), run())
        assertEquals(listOf(listOf("id0", "id1"), listOf("id0", "id1")), sent)
        assertEquals(emptyList<String>(), ids())
    }

    @Test fun emptyOutboxIsSuccess() {
        assertEquals(Result.success(), run())
        assertEquals(0, fake.receivedSyncItems.size)
    }

    @Test fun unauthorizedReturnsRetryAndKeepsRows() {
        for (code in listOf(401, 403)) {
            db.clearAllTables()
            app.session.rememberToken("A", "tokA")
            seed(2)
            app.api = object : ExamApi by fake {
                override suspend fun sync(batch: List<SyncItem>, sessionToken: String): SyncResult = throw ApiException(code)
            }
            assertEquals(Result.retry(), run())
            assertEquals(listOf("id0", "id1"), ids())
            if (code == 401) assertNull(app.session.tokenFor("A"))
        }
    }

    @Test fun deviceMismatchKeepsRowsAndSucceeds() {
        seed(1)
        fake.shouldThrow409 = true
        assertEquals(Result.success(), run())
        assertEquals(listOf("id0"), ids())
    }

    @Test fun drainsAllRowsInOneRun() {
        seed(120)
        val sizes = mutableListOf<Int>()
        app.api = object : ExamApi by fake {
            override suspend fun sync(batch: List<SyncItem>, sessionToken: String): SyncResult {
                sizes += batch.size
                return SyncResult(batch.map { it.id })
            }
        }
        assertEquals(Result.success(), run())
        assertEquals(listOf(50, 50, 20), sizes)
        assertEquals(emptyList<String>(), ids())
    }

    @Test fun zeroAcceptedStopsDrain() {
        seed(3)
        var calls = 0
        app.api = object : ExamApi by fake {
            override suspend fun sync(batch: List<SyncItem>, sessionToken: String): SyncResult { calls++; return SyncResult(emptyList()) }
        }
        assertEquals(Result.retry(), run())
        assertEquals(1, calls)
        assertEquals(3, ids().size)
    }

    @Test fun blockedExamRowsAreNotSentNorDeletedUntilUnblocked() {
        val blocked = BlockedExams()
        app.examRepository = ExamRepository(fake, db, TrustedClock(elapsed = { 1L }, store = MemoryClockStore()), blocked)
        runBlocking {
            db.outboxDao().insert(OutboxEntity("b1", "ANSWER", """{"examId":"eB"}""", 1, 0, "A"))
            db.outboxDao().insert(OutboxEntity("a1", "ANSWER", """{"examId":"eA"}""", 2, 0, "A"))
        }
        blocked.block("A", "eB")
        // like the real server: 200 and every item acked
        assertEquals(Result.success(), run())
        assertEquals(listOf("a1"), fake.receivedSyncItems.map { it.id })
        assertEquals(listOf("b1"), ids())
        blocked.unblock("A", "eB")
        assertEquals(Result.success(), run())
        assertEquals(listOf("a1", "b1"), fake.receivedSyncItems.map { it.id })
        assertEquals(emptyList<String>(), ids())
    }

    @Test fun blockForOtherStudentDoesNotSkipRows() {
        val blocked = BlockedExams()
        app.examRepository = ExamRepository(fake, db, TrustedClock(elapsed = { 1L }, store = MemoryClockStore()), blocked)
        runBlocking { db.outboxDao().insert(OutboxEntity("a1", "ANSWER", """{"examId":"eB"}""", 1, 0, "A")) }
        blocked.block("B", "eB")
        assertEquals(Result.success(), run())
        assertEquals(listOf("a1"), fake.receivedSyncItems.map { it.id })
    }

    @Test fun payloadTooLargeHalvesBatchAndNeverDropsRows() {
        seed(10)
        val sizes = mutableListOf<Int>()
        app.api = object : ExamApi by fake {
            override suspend fun sync(batch: List<SyncItem>, sessionToken: String): SyncResult {
                sizes += batch.size
                if (batch.size > 3) throw ApiException(413)
                return SyncResult(batch.map { it.id })
            }
        }
        assertEquals(Result.success(), run())
        assertEquals(listOf(10, 10, 10, 6, 3, 3, 3, 1), sizes) // cap 50 -> 25 -> 12 -> 6 -> 3
        assertEquals(emptyList<String>(), ids())
    }

    @Test fun singleItem413KeepsRowsAndRetries() {
        seed(2)
        app.api = object : ExamApi by fake {
            override suspend fun sync(batch: List<SyncItem>, sessionToken: String): SyncResult = throw ApiException(413)
        }
        assertEquals(Result.retry(), run())
        assertEquals(listOf("id0", "id1"), ids())
    }

    @Test fun blockedRowsAtTheHeadDoNotStarveOtherExams() {
        val blocked = BlockedExams()
        app.examRepository = ExamRepository(fake, db, TrustedClock(elapsed = { 1L }, store = MemoryClockStore()), blocked)
        runBlocking {
            repeat(60) { db.outboxDao().insert(OutboxEntity("b$it", "ANSWER", """{"examId":"eB"}""", it.toLong(), 0, "A")) }
            db.outboxDao().insert(OutboxEntity("a1", "ANSWER", """{"examId":"eA"}""", 100, 0, "A"))
        }
        blocked.block("A", "eB")
        run()
        assertEquals(listOf("a1"), fake.receivedSyncItems.map { it.id })
    }
}
