package id.sch.man3merangin.ujian.violation

enum class ViolationCategory(val isViolation: Boolean) {
    APP_EXIT(true),
    SPLIT_SCREEN(true),
    FLOATING_PIP(true),
    NOTIFICATION_PANEL(true),
    COPY_PASTE(true),

    INCOMING_CALL(false),
    ROTATION(false),
    NETWORK_LOST(false),
    LOW_BATTERY(false),
    CLOCK_UNVERIFIED(false)
}

sealed interface Signal {
    data object UserLeaveHint : Signal
    data object Stopped : Signal
    data object Started : Signal
    data object FocusLost : Signal
    data object FocusGained : Signal
    data class MultiWindow(val inMulti: Boolean) : Signal
    data class Pip(val inPip: Boolean) : Signal
    data object ClipboardChanged : Signal
    data object ConfigRotation : Signal
    data object PhoneRinging : Signal
    /** OFFHOOK (true) or IDLE (false); RINGING is [PhoneRinging]. */
    data class CallStateChanged(val active: Boolean) : Signal
    data object NetworkLost : Signal
    data object LowBattery : Signal
}

data class Detected(
    val category: ViolationCategory,
    val startedAt: Long,
    val durationMs: Long
)

class ViolationTracker {
    // wall = trusted time stamped on the row; elapsed = monotonic, used for durations so a clock sync mid-span cannot distort them
    private class Span(val wall: Long, val elapsed: Long, val call: Boolean)

    private var away: Span? = null

    /** The open away span as (wall start, elapsed start, is a call), so it can be stored while the student is away. */
    val openAway: Triple<Long, Long, Boolean>? get() = away?.let { Triple(it.wall, it.elapsed, it.call) }
    private var focusLost: Span? = null
    private var multiWindow: Span? = null
    private var lastPhoneRingingMs: Long? = null
    private var lastRotationMs: Long? = null
    private var callActive = false
    private var ringing = false

    // ponytail: fixed 1 s window for the stop/focus churn Android emits while recreating the activity; tune if devices are slower
    private fun rotating(nowMs: Long) = lastRotationMs?.let { nowMs - it in 0 until 1000L } ?: false

    // A span is a call if one is active when it opens, or a ring came within 5 s before it.
    private fun span(nowMs: Long, elapsedMs: Long) = Span(
        nowMs, elapsedMs, callActive || lastPhoneRingingMs?.let { nowMs - it in 0 until 5000L } == true
    )

    fun resetFocusLost() {
        focusLost = null
    }

    /** [elapsedMs] is a monotonic clock; defaults to [nowMs] for callers without one. */
    fun onSignal(s: Signal, nowMs: Long, elapsedMs: Long = nowMs): List<Detected> {
        val detected = mutableListOf<Detected>()

        when (s) {
            is Signal.PhoneRinging -> {
                lastPhoneRingingMs = nowMs
                ringing = true
            }

            // OFFHOOK counts as an incoming call only if it followed RINGING; an outgoing call is the student's own action
            is Signal.CallStateChanged -> {
                callActive = s.active && ringing
                ringing = false
            }

            is Signal.ConfigRotation -> {
                lastRotationMs = nowMs
                detected.add(Detected(ViolationCategory.ROTATION, nowMs, 0L))
            }

            is Signal.UserLeaveHint, is Signal.Stopped -> {
                if (away == null && !rotating(nowMs)) {
                    away = span(nowMs, elapsedMs)
                }
            }

            is Signal.Started -> {
                away?.let {
                    val category = if (it.call) ViolationCategory.INCOMING_CALL else ViolationCategory.APP_EXIT
                    detected.add(Detected(category, it.wall, (elapsedMs - it.elapsed).coerceAtLeast(0L)))
                    away = null
                }
                focusLost = null
            }

            is Signal.FocusLost -> {
                if (!rotating(nowMs)) {
                    focusLost = span(nowMs, elapsedMs)
                }
            }

            is Signal.FocusGained -> {
                val f = focusLost
                if (f != null && away == null && !rotating(nowMs)) {
                    val duration = (elapsedMs - f.elapsed).coerceAtLeast(0L)
                    val category = if (f.call) ViolationCategory.INCOMING_CALL else ViolationCategory.NOTIFICATION_PANEL
                    if (duration >= 300L) {
                        detected.add(Detected(category, f.wall, duration))
                    }
                }
                focusLost = null
            }

            is Signal.MultiWindow -> {
                if (s.inMulti) {
                    if (multiWindow == null) {
                        multiWindow = Span(nowMs, elapsedMs, false)
                        detected.add(Detected(ViolationCategory.SPLIT_SCREEN, nowMs, 0L))
                    }
                } else {
                    multiWindow?.let {
                        detected.add(Detected(ViolationCategory.SPLIT_SCREEN, it.wall, (elapsedMs - it.elapsed).coerceAtLeast(0L)))
                        multiWindow = null
                    }
                }
            }

            is Signal.Pip -> {
                if (s.inPip) {
                    detected.add(Detected(ViolationCategory.FLOATING_PIP, nowMs, 0L))
                }
            }

            is Signal.ClipboardChanged -> {
                detected.add(Detected(ViolationCategory.COPY_PASTE, nowMs, 0L))
            }

            is Signal.NetworkLost -> {
                detected.add(Detected(ViolationCategory.NETWORK_LOST, nowMs, 0L))
            }

            is Signal.LowBattery -> {
                detected.add(Detected(ViolationCategory.LOW_BATTERY, nowMs, 0L))
            }
        }

        return detected
    }
}
