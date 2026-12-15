package id.sch.man3merangin.ujian.work

import id.sch.man3merangin.ujian.data.AnswerRepository
import id.sch.man3merangin.ujian.data.BlockedExams
import id.sch.man3merangin.ujian.data.net.DeviceMismatchException
import id.sch.man3merangin.ujian.data.net.ExamApi
import id.sch.man3merangin.ujian.time.TrustedClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Pings the server while the exam screen is in the foreground; the caller starts/stops it with the screen. */
class Heartbeat(
    private val api: ExamApi,
    private val answers: AnswerRepository,
    private val clock: TrustedClock,
    private val scope: CoroutineScope,
    private val intervalMs: Long = 30_000L,
    private val blocked: BlockedExams = BlockedExams(),
    private val onMismatch: () -> Unit = {},
    private val onUnblocked: () -> Unit = {}
) {
    private var job: Job? = null

    fun start(examId: String, nisn: String) {
        stop()
        job = scope.launch {
            while (isActive) {
                delay(intervalMs)
                try {
                    val answeredCount = answers.load(examId, nisn).count { it.value.isNotEmpty() }
                    clock.sync(api.heartbeat(examId, answeredCount))
                    if (blocked.unblock(nisn, examId)) onUnblocked() // the guru reset this device: queued rows can go out
                } catch (e: CancellationException) {
                    throw e
                } catch (_: DeviceMismatchException) {
                    // keeps pinging: the first success after the guru resets the device lifts the block
                    if (blocked.block(nisn, examId)) onMismatch()
                } catch (_: Exception) {
                    // offline or server error: ignored, never queued; the next tick retries
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}
