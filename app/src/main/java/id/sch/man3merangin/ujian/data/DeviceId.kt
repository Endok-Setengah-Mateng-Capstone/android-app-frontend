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
 * (student, exam) pairs for which the server answered 409 DEVICE_MISMATCH (binding is per exam and NISN). Their outbox rows
 * stay in Room and are not sent (the server would ack and quarantine them); the block is lifted when
 * ready/heartbeat/my-answers succeed again for that same student.
 * [prefs] null = in memory only.
 */
class BlockedExams(private val prefs: SharedPreferences? = null) {
    private val ids = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().apply {
        prefs?.getStringSet(KEY, null)?.let(::addAll)
    }

    private fun key(nisn: String, examId: String) = "$nisn|$examId"

    fun isBlocked(nisn: String, examId: String) = key(nisn, examId) in ids

    /** Exam ids blocked for [nisn]. */
    fun examsOf(nisn: String) = ids.filter { it.startsWith("$nisn|") }.map { it.substringAfter('|') }

    /** True when newly blocked. */
    @Synchronized fun block(nisn: String, examId: String) = ids.add(key(nisn, examId)).also { if (it) save() }

    /** True when it was blocked. */
    @Synchronized fun unblock(nisn: String, examId: String) = ids.remove(key(nisn, examId)).also { if (it) save() }

    private fun save() { prefs?.edit()?.putStringSet(KEY, HashSet(ids))?.commit() }

    private companion object { const val KEY = "blocked_exams_v2" }
}
