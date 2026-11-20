package id.sch.man3merangin.ujian.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.os.Looper
import android.view.WindowManager
import androidx.lifecycle.ViewModelProvider
import id.sch.man3merangin.ujian.UjianApplication
import id.sch.man3merangin.ujian.data.AnswerRepository
import id.sch.man3merangin.ujian.data.ExamRepository
import id.sch.man3merangin.ujian.data.ViolationRepository
import id.sch.man3merangin.ujian.data.db.AppDatabase
import id.sch.man3merangin.ujian.data.db.ViolationEntity
import id.sch.man3merangin.ujian.data.net.FakeExamApi
import id.sch.man3merangin.ujian.time.MemoryClockStore
import id.sch.man3merangin.ujian.time.TrustedClock
import id.sch.man3merangin.ujian.violation.IAlarmPlayer
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = UjianApplication::class)
class ExamActivitySignalsTest {
    private class CountingAlarm : IAlarmPlayer {
        var plays = 0
        override fun play() { plays++ }
        override fun stop() {}
    }

    private val app get() = RuntimeEnvironment.getApplication() as UjianApplication
    private val examId = "exam-bio-fikih-01"
    private val nisn = "212210045"
    private lateinit var db: AppDatabase
    private lateinit var fake: FakeExamApi
    private lateinit var vm: ExamViewModel
    private val alarm = CountingAlarm()
    private var elapsed = 1000L

    @Before fun setUp() {
        db = AppDatabase.inMemory(app)
        fake = FakeExamApi()
        val clock = TrustedClock(elapsed = { elapsed }, store = MemoryClockStore())
        app.database = db
        app.api = fake
        app.clock = clock
        app.examRepository = ExamRepository(fake, db, clock)
        app.answerRepository = AnswerRepository(db)
        app.violationRepository = ViolationRepository(db)
        app.alarmPlayer = alarm
        vm = ViewModelProvider(app)[ExamViewModel::class.java]
    }

    // clearing cancels the exam timer and heartbeat so they cannot leak into other tests
    @After fun tearDown() {
        controllers.forEach { c -> runCatching { c.pause().stop() }; c.destroy() }
        shadowOf(Looper.getMainLooper()).idle()
        app.viewModelStore.clear()
        db.close()
    }

    private fun await(cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!cond()) {
            check(System.currentTimeMillis() < end) { "timeout, state=${vm.uiState.value}" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun startExam() {
        vm.login(nisn, "rahasia")
        await { (vm.uiState.value as? UiState.ExamList)?.let { !it.refreshing && it.exams.isNotEmpty() } == true }
        vm.openToken(runBlocking { db.examPackageDao().getAllFlow().first() }.first())
        vm.submitToken(fake.token)
        await { vm.uiState.value is UiState.Instruction }
        vm.startExam()
        await { vm.uiState.value is UiState.InExam }
    }

    private fun rows(): List<ViolationEntity> = runBlocking { db.violationDao().forUser(examId, nisn) }

    private fun awaitRows(n: Int) = await { rows().size >= n }

    private val controllers = mutableListOf<org.robolectric.android.controller.ActivityController<ExamActivity>>()

    private fun launchActivity() = Robolectric.buildActivity(ExamActivity::class.java).setup().also { controllers += it }

    @Test fun windowHasFlagSecure() {
        val a = Robolectric.buildActivity(ExamActivity::class.java).create().also { controllers += it }.get()
        assertTrue(a.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
    }

    @Test fun manifestDisablesResizeable() {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val ns = "http://schemas.android.com/apk/res/android"
        val activities = doc.getElementsByTagName("activity")
        val el = (0 until activities.length).map { activities.item(it) as org.w3c.dom.Element }
            .single { it.getAttributeNS(ns, "name") == ".ui.ExamActivity" }
        assertEquals("false", el.getAttributeNS(ns, "resizeableActivity"))
        val cc = el.getAttributeNS(ns, "configChanges").split("|").toSet()
        assertEquals(setOf("orientation", "screenSize", "screenLayout", "smallestScreenSize", "keyboardHidden"), cc)
    }

    @Test fun multiWindowCallbackRecordsSplitScreen() {
        startExam()
        val a = launchActivity().get()
        a.onMultiWindowModeChanged(true, Configuration())
        awaitRows(1)
        assertEquals("SPLIT_SCREEN", rows().single().category)
        assertEquals(1, alarm.plays)
    }

    @Test fun leaveAndRestartRecordsAppExitWithQuestionNo() {
        startExam()
        val c = launchActivity()
        c.pause().userLeaving().stop()
        elapsed += 4000L
        c.restart().start().resume()
        awaitRows(1)
        Thread.sleep(300)
        val r = rows()
        assertEquals(1, r.size)
        assertEquals("APP_EXIT", r.single().category)
        assertTrue(r.single().durationMs > 0)
        assertEquals(1, r.single().questionNo)
    }

    @Test fun infoCategoryDoesNotPlayAlarm() {
        startExam()
        val c = launchActivity()
        c.get().onConfigurationChanged(Configuration().apply { orientation = Configuration.ORIENTATION_LANDSCAPE })
        awaitRows(1)
        assertEquals("ROTATION", rows().single().category)
        assertEquals(0, alarm.plays)
    }

    @Test fun rotationWithoutOrientationChangeIgnored() {
        startExam()
        val a = launchActivity().get()
        a.onConfigurationChanged(Configuration(a.resources.configuration))
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(300)
        assertTrue(rows().isEmpty())
    }

    @Test fun signalsForwardedWhileDialogShown() {
        startExam()
        val c = launchActivity()
        c.pause().userLeaving().stop()
        elapsed += 2000L
        assertTrue((vm.uiState.value as UiState.InExam).activeViolation != null)
        (app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("x", "y"))
        c.restart().start().resume()
        await { rows().map { it.category }.containsAll(listOf("COPY_PASTE", "APP_EXIT")) }
    }

    @Test fun networkLostRecordsInfoWithoutAlarm() {
        startExam()
        launchActivity()
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = Shadow.newInstanceOf(Network::class.java)
        shadowOf(cm).networkCallbacks.forEach { it.onLost(net) }
        awaitRows(1)
        assertEquals("NETWORK_LOST", rows().single().category)
        assertEquals(0, alarm.plays)
    }
}
