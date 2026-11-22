package id.sch.man3merangin.ujian.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import id.sch.man3merangin.ujian.UjianApplication
import id.sch.man3merangin.ujian.data.net.ApiException
import id.sch.man3merangin.ujian.data.net.DeviceMismatchException
import id.sch.man3merangin.ujian.data.net.SyncItem
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class SyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? UjianApplication ?: return Result.failure()
        val db = app.database
        val api = app.api

        // orphaned away spans and exams whose time ran out while the app was closed are queued before draining; never throws but cancellation
        app.recoverAndAutoSubmit()

        val session = app.session
        val blocked = app.examRepository.blocked
        // a blocked exam (409 DEVICE_MISMATCH) keeps its rows: the server would ack and drop them
        fun isBlocked(owner: String, payload: String) = runCatching {
            blocked.isBlocked(owner.ifEmpty { session.nisn.orEmpty() }, Json.parseToJsonElement(payload).jsonObject["examId"]!!.jsonPrimitive.content)
        }.getOrDefault(false)
        // the guru may have reset the binding: lift the active student's block before draining
        app.examRepository.retryBlocked()
        var result: Result = Result.success()
        for (owner in db.outboxDao().pendingNisns()) {
            // ponytail: '' = rows from before migration 1->2, sent with the active session
            val token = (if (owner.isEmpty()) session.token else session.tokenFor(owner)) ?: continue
            try {
                // drain in batches of up to 50 (halved on 413); stop when empty or the server accepts none of the rows sent
                var size = 50
                while (true) {
                    // ponytail: scans up to 5000 queued rows to skip blocked exams; an SQL filter on examId if queues grow beyond that
                    val rows = db.outboxDao().pending(owner, 5000).filterNot { isBlocked(owner, it.payloadJson) }.take(size)
                    if (rows.isEmpty()) break
                    val accepted = try {
                        api.sync(rows.map { SyncItem(it.id, it.kind, it.payloadJson) }, token).acceptedIds
                    } catch (e: ApiException) {
                        if (e.code != 413) throw e
                        if (size == 1) { result = Result.retry(); break } // rows stay queued, never dropped
                        size /= 2
                        continue
                    }
                    if (accepted.isEmpty()) result = Result.retry() // abnormal: server always acks a 2xx batch
                    if (rows.none { it.id in accepted }) break
                    db.outboxDao().delete(accepted)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                result = Result.retry()
            } catch (_: DeviceMismatchException) {
                // this device is not allowed for the exam: rows stay queued untouched; the exam screen shows the message
            } catch (e: ApiException) {
                if (e.code == 401) session.forgetToken(owner) // rows kept; owner waits for a new login
                if (e.code == 401 || e.code == 403 || e.code in 500..599) result = Result.retry()
                else if (result != Result.retry()) result = Result.failure()
            } catch (_: Exception) {
                result = Result.retry()
            }
        }
        // drop tokens of non-active students whose queue is empty
        val waiting = db.outboxDao().pendingNisns().toSet()
        session.storedNisns().filter { it != session.nisn && it !in waiting }.forEach(session::forgetToken)
        return result
    }
}
