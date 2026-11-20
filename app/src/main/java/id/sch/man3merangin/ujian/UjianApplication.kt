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
import id.sch.man3merangin.ujian.time.MemoryClockStore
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

        clock = TrustedClock(store = MemoryClockStore())

        api = HttpExamApi(
            baseUrl = BuildConfig.API_BASE_URL,
            sessionProvider = { session.token },
            deviceIdProvider = { DeviceId.get(prefs) }
        )

        answerRepository = AnswerRepository(database)
        violationRepository = ViolationRepository(database)
        examRepository = ExamRepository(api, database, clock)
        alarmPlayer = AlarmPlayer(this)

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
