package id.sch.man3merangin.ujian

import android.app.Application
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import android.preference.PreferenceManager
import id.sch.man3merangin.ujian.data.AnswerRepository
import id.sch.man3merangin.ujian.data.DeviceId
import id.sch.man3merangin.ujian.data.ExamRepository
import id.sch.man3merangin.ujian.data.Session
import id.sch.man3merangin.ujian.data.ViolationRepository
import id.sch.man3merangin.ujian.data.db.AppDatabase
import id.sch.man3merangin.ujian.data.net.ExamApi
import id.sch.man3merangin.ujian.data.net.HttpExamApi
import android.provider.Settings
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
            boot = { Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1).toString() },
            store = PrefsClockStore(getSharedPreferences("trusted_clock", MODE_PRIVATE))
        )

        api = HttpExamApi(
            baseUrl = BuildConfig.API_BASE_URL,
            sessionProvider = { session.token },
            deviceIdProvider = { DeviceId.get(prefs) }
        )

        val timer = ExamTimer(clock, store = DbSessionStore(database))
        answerRepository = AnswerRepository(
            database,
            clock = { clock.nowMs() ?: System.currentTimeMillis() },
            isEnded = { examId, nisn ->
                val endAt = runBlocking { database.examPackageDao().getById(examId)?.endAt }
                endAt != null && timer.remainingMs(examId, nisn, endAt) <= 0
            }
        )
        violationRepository = ViolationRepository(database)
        examRepository = ExamRepository(api, database, clock)
        alarmPlayer = AlarmPlayer(this)

        // app open: exams whose time ran out while the app was closed or the phone was off are submitted now
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AutoSubmit.runAllDue(database, timer, answerRepository)
                Scheduler.kickSyncNow(this@UjianApplication)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("UjianApplication", "app-open auto-submit failed", e)
            }
        }

        try {
            Scheduler.schedulePackages(this)
            Scheduler.pullNow(this)
        } catch (_: Throwable) {
            // Ignored in test environments where WorkManager is uninitialized
        }
    }

    companion object {
        lateinit var instance: UjianApplication
            private set
    }
}
