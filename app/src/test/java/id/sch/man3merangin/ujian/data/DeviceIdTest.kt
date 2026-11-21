package id.sch.man3merangin.ujian.data

import android.content.Context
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
}
