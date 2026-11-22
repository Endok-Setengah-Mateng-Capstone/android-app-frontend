package id.sch.man3merangin.ujian.data

import id.sch.man3merangin.ujian.data.db.AppDatabase
import id.sch.man3merangin.ujian.data.net.ExamApi
import id.sch.man3merangin.ujian.data.net.FakeExamApi
import id.sch.man3merangin.ujian.time.MemoryClockStore
import id.sch.man3merangin.ujian.time.TrustedClock
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExamRepositoryReadyTest {
    private lateinit var db: AppDatabase
    private val fake = FakeExamApi()
    private lateinit var repo: ExamRepository
    private fun clock() = TrustedClock(elapsed = { 1_000L }, store = MemoryClockStore())

    @Before fun setUp() {
        db = AppDatabase.inMemory(RuntimeEnvironment.getApplication())
        repo = ExamRepository(fake, db, clock())
    }

    @After fun tearDown() { db.close() }

    @Test fun readyCalledAfterDownload() = runBlocking {
        repo.refresh()
        assertEquals(1, fake.readyCount)
        repo.refresh() // nothing new to download
        assertEquals(1, fake.readyCount)
    }

    @Test fun readyFailureDoesNotDeletePackage() = runBlocking {
        fake.failReady = true
        assertEquals(1, repo.refresh().downloaded)
        assertEquals(1, db.examPackageDao().getAll().size)
    }

    @Test fun downloadNowBypassesWorkManager() = runBlocking {
        // no WorkManager is initialised in this test: a direct coroutine must still download
        assertEquals(DownloadResult.Success(1), repo.downloadNow())
        assertEquals(1, db.examPackageDao().getAll().size)
        assertEquals(1, fake.readyCount)
    }

    @Test fun downloadNowReportsListFailure() = runBlocking {
        val failing = ExamRepository(object : ExamApi by fake {
            override suspend fun serverTime(): Long = throw IOException("down")
        }, db, clock())
        assertTrue(failing.downloadNow() is DownloadResult.Error)
    }

    @Test fun listingTracksMissingPackages() = runBlocking {
        fake.failDownload = true
        repo.refresh()
        assertEquals(listOf("exam-bio-fikih-01"), repo.missing().map { it.examId })
        fake.failDownload = false
        repo.refresh()
        assertTrue(repo.missing().isEmpty())
    }

    @Test fun readyRetriedOnNextRefresh() = runBlocking {
        fake.failReady = true
        repo.refresh()
        assertEquals(0, fake.readyCount)
        assertEquals(false, db.examPackageDao().getAll().single().readyAcked)
        fake.failReady = false
        assertEquals(0, repo.refresh().downloaded) // nothing new to download, ready still goes out
        assertEquals(1, fake.readyCount)
        assertEquals(true, db.examPackageDao().getAll().single().readyAcked)
        repo.refresh()
        assertEquals(1, fake.readyCount)
    }

    @Test fun readyMismatchBlocksExamAndSuccessUnblocks() = runBlocking {
        val blocked = BlockedExams()
        val r = ExamRepository(fake, db, clock(), blocked) { "A" }
        fake.mismatch = true
        r.refresh()
        assertTrue(blocked.isBlocked("A", "exam-bio-fikih-01"))
        assertTrue(!blocked.isBlocked("B", "exam-bio-fikih-01"))
        fake.mismatch = false
        r.refresh()
        assertTrue(!blocked.isBlocked("A", "exam-bio-fikih-01"))
    }

    @Test fun packageMismatchBlocksExam() = runBlocking {
        val blocked = BlockedExams()
        val r = ExamRepository(fake, db, clock(), blocked) { "A" }
        fake.mismatchPackage = true
        r.refresh()
        assertTrue(blocked.isBlocked("A", "exam-bio-fikih-01"))
    }

    @Test fun retryBlockedUnblocksOnlyCurrentOwnerWhenServerAllows() = runBlocking {
        val blocked = BlockedExams()
        val r = ExamRepository(fake, db, clock(), blocked) { "A" }
        blocked.block("A", "e1")
        blocked.block("B", "e1")
        fake.mismatch = true
        r.retryBlocked()
        assertTrue(blocked.isBlocked("A", "e1"))
        fake.mismatch = false
        r.retryBlocked()
        assertTrue(!blocked.isBlocked("A", "e1"))
        assertTrue(blocked.isBlocked("B", "e1"))
    }
}
