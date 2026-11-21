package id.sch.man3merangin.ujian.data

import android.content.SharedPreferences
import java.util.UUID

object DeviceId {
    private const val KEY_DEVICE_ID = "app_device_uuid"

    // synchronized + commit: two racing first calls must never persist two different ids
    @Synchronized
    fun get(prefs: SharedPreferences): String {
        var id = prefs.getString(KEY_DEVICE_ID, null)
        if (id.isNullOrBlank()) {
            id = UUID.randomUUID().toString()
            prefs.edit().putString(KEY_DEVICE_ID, id).commit()
        }
        return id
    }
}

/**
 * Exams for which the server answered 409 DEVICE_MISMATCH. Their outbox rows stay in Room and are not sent
 * (the server would ack and drop them); the block is lifted when ready/heartbeat/my-answers succeed again.
 * [prefs] null = in memory only.
 */
class BlockedExams(private val prefs: SharedPreferences? = null) {
    private val ids = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().apply {
        prefs?.getStringSet(KEY, null)?.let(::addAll)
    }

    fun isBlocked(examId: String) = examId in ids

    /** True when newly blocked. */
    @Synchronized fun block(examId: String) = ids.add(examId).also { if (it) save() }

    /** True when it was blocked. */
    @Synchronized fun unblock(examId: String) = ids.remove(examId).also { if (it) save() }

    private fun save() { prefs?.edit()?.putStringSet(KEY, HashSet(ids))?.commit() }

    private companion object { const val KEY = "blocked_exams" }
}
