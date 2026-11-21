package id.sch.man3merangin.ujian.data

import android.content.Context
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceIdTest {
    private fun prefs(name: String) = RuntimeEnvironment.getApplication().getSharedPreferences(name, Context.MODE_PRIVATE)

    @Test fun deviceIdStableAcrossCalls() {
        val id = DeviceId.get(prefs("a"))
        assertEquals(id, DeviceId.get(prefs("a"))) // persisted, not per instance
        assertEquals(36, id.length)
        assertNotEquals(id, DeviceId.get(prefs("b")))
    }

    @Test fun concurrentCallsReturnOneId() {
        val p = prefs("race")
        val start = CountDownLatch(1)
        val ids = java.util.Collections.synchronizedList(mutableListOf<String>())
        val ts = List(8) { thread { start.await(); ids += DeviceId.get(p) } }
        start.countDown()
        ts.forEach { it.join() }
        assertEquals(1, ids.toSet().size)
    }
}
