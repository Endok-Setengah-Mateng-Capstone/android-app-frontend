package id.sch.man3merangin.ujian.work

import id.sch.man3merangin.ujian.data.AnswerRepository
import id.sch.man3merangin.ujian.data.BlockedExams
import id.sch.man3merangin.ujian.data.db.AppDatabase
import id.sch.man3merangin.ujian.data.net.FakeExamApi
import id.sch.man3merangin.ujian.time.MemoryClockStore
import id.sch.man3merangin.ujian.time.TrustedClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HeartbeatTest {
    private lateinit var db: AppDatabase
    private val fake = FakeExamApi()
    private val clock = TrustedClock(elapsed = { 1_000L }, store = MemoryClockStore())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var mismatches = 0
    private var unblocked = 0
    private val blocked = BlockedExams()
    private lateinit var hb: Heartbeat

    @Before fun setUp() {
        db = AppDatabase.inMemory(RuntimeEnvironment.getApplication())
        hb = Heartbeat(fake, AnswerRepository(db), clock, scope, intervalMs = 20L, blocked = blocked, onMismatch = { mismatches++ }, onUnblocked = { unblocked++ })
    }

    @After fun tearDown() {
        hb.stop()
        scope.cancel()
        db.close()
    }

    private fun waitUntil(c: () -> Boolean) = runBlocking {
        repeat(200) { if (!c()) delay(20) }
        assertTrue(c())
    }

    @Test fun heartbeatSyncsClockOnSuccess() {
        fake.currentTimeMs = 5_000_000L
        assertNull(clock.nowMs())
        hb.start("e1", "A")
        waitUntil { clock.nowMs() != null }
        hb.stop() // sync is not atomic: stop re-syncing before the final read
        runBlocking { delay(60) }
        assertEquals(5_000_000L, clock.nowMs())
    }

    @Test fun heartbeatFailureIsIgnored() {
        fake.failHeartbeat = true
        hb.start("e1", "A")
        waitUntil { fake.heartbeatCount >= 3 } // keeps going after failures
        assertNull(clock.nowMs())
        assertEquals(0, runBlocking { db.outboxDao().count() }) // never queued
    }

    @Test fun heartbeatStopsWhenScreenLeaves() {
        hb.start("e1", "A")
        waitUntil { fake.heartbeatCount >= 2 }
        hb.stop()
        runBlocking { delay(60) } // an in-flight beat may finish
        val n = fake.heartbeatCount
        runBlocking { delay(150) }
        assertEquals(n, fake.heartbeatCount)
    }

    @Test fun mismatchBlocksNotifiesOnceAndKeepsPingingUntilGuruResets() {
        fake.mismatch = true
        hb.start("e1", "A")
        waitUntil { fake.heartbeatCount >= 3 }
        assertEquals(1, mismatches)
        assertTrue(blocked.isBlocked("A", "e1"))
        fake.mismatch = false
        waitUntil { unblocked == 1 }
        assertTrue(!blocked.isBlocked("A", "e1"))
    }
}
