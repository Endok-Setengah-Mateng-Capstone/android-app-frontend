package id.sch.man3merangin.ujian

import android.app.Application
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import android.preference.PreferenceManager
import id.sch.man3merangin.ujian.data.AnswerRepository
import id.sch.man3merangin.ujian.data.BlockedExams
import id.sch.man3merangin.ujian.data.DeviceId
import id.sch.man3merangin.ujian.data.ExamRepository
import id.sch.man3merangin.ujian.data.Session
import id.sch.man3merangin.ujian.data.ViolationRepository
import id.sch.man3merangin.ujian.data.db.AppDatabase
import id.sch.man3merangin.ujian.data.net.ExamApi
import id.sch.man3merangin.ujian.data.net.HttpExamApi
import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap
import id.sch.man3merangin.ujian.time.bootId
import id.sch.man3merangin.ujian.exam.AutoSubmit
import id.sch.man3merangin.ujian.exam.DbSessionStore
import id.sch.man3merangin.ujian.exam.ExamTimer
import id.sch.man3merangin.ujian.time.PrefsClockStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import id.sch.man3merangin.ujian.time.TrustedClock
import id.sch.man3merangin.ujian.violation.AlarmPlayer
import id.sch.man3merangin.ujian.violation.IAlarmPlayer
import id.sch.man3merangin.ujian.work.Scheduler

class UjianApplication : Application(), ViewModelStoreOwner {
    // Shared by MainActivity and ExamActivity so the exam flow state survives the activity switch.
    override val viewModelStore = ViewModelStore()

    lateinit var database: AppDatabase // setter open for test injection
    lateinit var session: Session
        private set
    lateinit var clock: TrustedClock // setter open for test injection
    lateinit var api: ExamApi // setter open for test injection
    lateinit var answerRepository: AnswerRepository // setter open for test injection
    lateinit var violationRepository: ViolationRepository // setter open for test injection
    lateinit var examRepository: ExamRepository // setter open for test injection
    lateinit var alarmPlayer: IAlarmPlayer // setter open for test injection

    override fun onCreate() {
        super.onCreate()
        instance = this

        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        session = Session(prefs)
        database = AppDatabase.build(this)

        clock = TrustedClock(
            boot = { bootId(this) },
            store = PrefsClockStore(getSharedPreferences("trusted_clock", MODE_PRIVATE))
        )

        api = HttpExamApi(
            baseUrl = BuildConfig.API_BASE_URL,
            sessionProvider = { session.token },
            deviceIdProvider = { DeviceId.get(prefs) }
        )

        val timer = ExamTimer(clock, store = DbSessionStore(database), boot = { bootId(this) })
        answerRepository = AnswerRepository(
            database,
            clock = { clock.nowMs() ?: System.currentTimeMillis() },
            isEnded = { examId, nisn ->
                val endAt = runBlocking { database.examPackageDao().getById(examId)?.endAt }
                endAt != null && timer.remainingMs(examId, nisn, endAt) <= 0
            }
        )
        violationRepository = ViolationRepository(database)
        examRepository = ExamRepository(api, database, clock, BlockedExams(getSharedPreferences("blocked_exams", MODE_PRIVATE))) { session.nisn }
        alarmPlayer = AlarmPlayer(this)

        // app open: exams whose time ran out while the app was closed or the phone was off are submitted now
        CoroutineScope(Dispatchers.IO).launch {
            recoverAndAutoSubmit()
            Scheduler.kickSyncNow(this@UjianApplication)
        }

        try {
            Scheduler.schedulePackages(this)
            Scheduler.pullNow(this)
        } catch (_: Throwable) {
            // Ignored in test environments where WorkManager is uninitialized
        }
    }

    /** "examId:nisn" of away spans the running exam screen still owns; recovery must leave them alone. */
    val liveSpans: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * App start and before every sync: record away spans orphaned by a dead process, then submit exams whose time is up.
     * Each step is isolated so a failure never blocks the other or the outbox drain; only cancellation propagates.
     */
    suspend fun recoverAndAutoSubmit() {
        try {
            violationRepository.recoverAllOpenSpans(
                clock.nowMs() ?: System.currentTimeMillis(), SystemClock.elapsedRealtime(), bootId(this)
            ) { examId, nisn -> "$examId:$nisn" in liveSpans }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("UjianApplication", "open span recovery failed", e)
        }
        try {
            AutoSubmit.runAllDue(database, ExamTimer(clock, store = DbSessionStore(database), boot = { bootId(this) }), answerRepository)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("UjianApplication", "auto-submit failed", e)
        }
    }

    companion object {
        lateinit var instance: UjianApplication
            private set
    }
}
