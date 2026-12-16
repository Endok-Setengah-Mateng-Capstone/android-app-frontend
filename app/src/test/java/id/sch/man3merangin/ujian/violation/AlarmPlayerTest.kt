package id.sch.man3merangin.ujian.violation

import android.media.AudioAttributes
import android.net.Uri
import android.provider.Settings
import id.sch.man3merangin.ujian.UjianApplication
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = UjianApplication::class)
class AlarmPlayerTest {
    private val app get() = RuntimeEnvironment.getApplication()

    // ringtone usage would follow the ring volume and be silent in silent/vibrate mode
    @Test fun playsAsAlarmUsage() {
        assertEquals(AudioAttributes.USAGE_ALARM, AlarmPlayer.ALARM_AUDIO.usage)
    }

    @Test fun alarmSoundSetToNoneFallsBackToNotificationSound() {
        val notif = "content://media/internal/audio/media/7"
        Settings.System.putString(app.contentResolver, Settings.System.ALARM_ALERT, null)
        Settings.System.putString(app.contentResolver, Settings.System.NOTIFICATION_SOUND, notif)
        assertEquals(Uri.parse(notif), AlarmPlayer(app).soundUri())
    }
}
