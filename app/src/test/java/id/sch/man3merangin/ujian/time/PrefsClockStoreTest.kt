package id.sch.man3merangin.ujian.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrefsClockStoreTest {
    private val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("clock-test", 0)

    @Test fun clockStoreSurvivesRecreation() {
        var elapsed = 10_000L
        TrustedClock(elapsed = { elapsed }, boot = { "7" }, store = PrefsClockStore(prefs)).sync(1_700_000_000L)
        elapsed += 5_000L
        // process death: everything rebuilt from the same preferences file
        val reborn = TrustedClock(elapsed = { elapsed }, boot = { "7" }, store = PrefsClockStore(prefs))
        assertEquals(1_700_005_000L, reborn.nowMs())
    }

    @Test fun rebootWithLargerElapsedIsNotTrusted() {
        var elapsed = 10_000L
        var boot = "7"
        val clock = TrustedClock(elapsed = { elapsed }, boot = { boot }, store = PrefsClockStore(prefs))
        clock.sync(1_700_000_000L)
        boot = "8"; elapsed = 50_000L // new boot that has already been up longer than the sync point
        assertNull(clock.nowMs())
    }
}
