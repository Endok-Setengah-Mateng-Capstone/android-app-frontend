package id.sch.man3merangin.ujian.time

import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import android.os.SystemClock

enum class WindowState {
    NOT_SYNCED,
    BEFORE,
    OPEN,
    ENDED
}

interface ClockStore {
    var serverMs: Long
    var elapsedAtSync: Long
    var bootId: String?
}

class MemoryClockStore(
    override var serverMs: Long = 0L,
    override var elapsedAtSync: Long = 0L,
    override var bootId: String? = null
) : ClockStore

/** Boot counter; "-1" when the device does not expose it (callers then fall back to the elapsed-time rule). */
fun bootId(context: Context): String = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1).toString()

/** Survives process death; the offset stays valid only while the boot (and so elapsedRealtime) is the same. */
class PrefsClockStore(private val prefs: SharedPreferences) : ClockStore {
    override var serverMs: Long
        get() = prefs.getLong("clock.serverMs", 0L)
        set(v) = prefs.edit().putLong("clock.serverMs", v).apply()
    override var elapsedAtSync: Long
        get() = prefs.getLong("clock.elapsedAtSync", 0L)
        set(v) = prefs.edit().putLong("clock.elapsedAtSync", v).apply()
    override var bootId: String?
        get() = prefs.getString("clock.bootId", null)
        set(v) = prefs.edit().putString("clock.bootId", v).apply()
}

class TrustedClock(
    private val elapsed: () -> Long = { SystemClock.elapsedRealtime() },
    private val boot: () -> String? = { null },
    private val store: ClockStore
) {
    fun sync(serverNowMs: Long) {
        // invalidate first so a kill mid-sync never leaves a new boot paired with an old offset
        store.serverMs = 0L
        store.bootId = boot()
        store.elapsedAtSync = elapsed()
        store.serverMs = serverNowMs
    }

    fun nowMs(): Long? {
        if (store.serverMs <= 0L || store.elapsedAtSync <= 0L || store.bootId != boot()) {
            return null
        }
        val currentElapsed = elapsed()
        if (currentElapsed < store.elapsedAtSync) {
            // Device rebooted; elapsed reset
            return null
        }
        return store.serverMs + (currentElapsed - store.elapsedAtSync)
    }

    fun windowState(startAt: Long, endAt: Long): WindowState {
        val currentNow = nowMs() ?: return WindowState.NOT_SYNCED
        return when {
            currentNow < startAt -> WindowState.BEFORE
            currentNow > endAt -> WindowState.ENDED
            else -> WindowState.OPEN
        }
    }
}
