package id.sch.man3merangin.ujian.violation

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import androidx.annotation.VisibleForTesting

interface IAlarmPlayer {
    fun play()
    fun stop()
}

class AlarmPlayer(private val context: Context) : IAlarmPlayer {
    private var ringtone: Ringtone? = null

    override fun play() {
        try {
            if (ringtone == null) {
                ringtone = RingtoneManager.getRingtone(context.applicationContext, soundUri())
                    ?.apply { audioAttributes = ALARM_AUDIO }
            }
            if (ringtone?.isPlaying == false) {
                ringtone?.play()
            }
        } catch (_: Exception) {}
    }

    /** The first sound the user has not set to "None": alarm, then notification, then ringtone. */
    @VisibleForTesting
    internal fun soundUri(): Uri {
        val c = context.applicationContext
        return listOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_NOTIFICATION, RingtoneManager.TYPE_RINGTONE)
            .firstNotNullOfOrNull { RingtoneManager.getActualDefaultRingtoneUri(c, it) }
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
    }

    override fun stop() {
        try {
            if (ringtone?.isPlaying == true) {
                ringtone?.stop()
            }
        } catch (_: Exception) {}
    }

    companion object {
        // alarm usage: audible in silent/vibrate mode and allowed through Do Not Disturb by default
        @VisibleForTesting
        internal val ALARM_AUDIO: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    }
}
