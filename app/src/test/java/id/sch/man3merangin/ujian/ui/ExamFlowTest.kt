package id.sch.man3merangin.ujian.ui

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import id.sch.man3merangin.ujian.UjianApplication
import id.sch.man3merangin.ujian.data.AnswerRepository
import id.sch.man3merangin.ujian.data.ExamRepository
import id.sch.man3merangin.ujian.data.ViolationRepository
import id.sch.man3merangin.ujian.data.db.AppDatabase
import id.sch.man3merangin.ujian.data.net.FakeExamApi
import id.sch.man3merangin.ujian.time.MemoryClockStore
import id.sch.man3merangin.ujian.time.TrustedClock
import id.sch.man3merangin.ujian.ui.theme.UjianAppTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = UjianApplication::class)
class ExamFlowTest {
    @get:Rule val rule = createComposeRule()

    private val app get() = RuntimeEnvironment.getApplication() as UjianApplication
    private lateinit var db: AppDatabase
    private lateinit var fake: FakeExamApi
    private lateinit var vm: ExamViewModel
    private val title = "Biologi & Fikih Lingkungan"
    private val q1a = "Tingkat keasaman (pH) rendah dan keterbatasan oksigen terlarut"
    private val q1b = "Kandungan mineral nitrogen anorganik yang terlalu pekat"
    private val q2a = "Hifzh al-bi'ah (pemeliharaan lingkungan hidup sebagai amanah khalifah)"
    private val q2d = "Tawazun (menjaga keseimbangan ekologis yang telah diciptakan Allah)"

    @Before fun setUp() {
        db = AppDatabase.inMemory(app)
        fake = FakeExamApi()
        // constant elapsed: clock reads exactly the server time given at sync
        val clock = TrustedClock(elapsed = { 1000L }, store = MemoryClockStore())
        app.database = db
        app.api = fake
        app.clock = clock
        app.examRepository = ExamRepository(fake, db, clock)
        app.answerRepository = AnswerRepository(db)
        app.violationRepository = ViolationRepository(db)
    }

    @After fun tearDown() { db.close() }

    private fun launch() {
        vm = ExamViewModel(app)
        rule.setContent { UjianAppTheme { ExamApp(vm) } }
    }

    private fun waitText(text: String, substring: Boolean = false) =
        rule.waitUntil(30_000) { rule.onAllNodesWithText(text, substring).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(text: String) =
        rule.waitUntil(30_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    private fun login(nisn: String = "212210045", password: String = "rahasia") {
        rule.onNodeWithTag("nisn").performTextInput(nisn)
        rule.onNodeWithTag("password").performTextInput(password)
        rule.onNodeWithText("Masuk").performScrollTo().performClick()
    }

    private fun openExam() {
        waitText(title)
        rule.onNodeWithText(title).performClick()
        waitText("Token ujian")
    }

    private fun enterToken(token: String) {
        rule.onNodeWithTag("token").performTextInput(token)
        rule.onNodeWithTag("tokenSubmit").performScrollTo().performClick()
    }

    private fun startExam(token: String = fake.token) {
        openExam()
        enterToken(token)
        waitText("Mulai ujian")
        rule.onNodeWithText("Mulai ujian").performClick()
        waitText(q1a)
    }

    private fun storedAnswer(nisn: String, qId: String) = runBlocking {
        db.answerDao().forUser("exam-bio-fikih-01", nisn).firstOrNull { it.questionId == qId }?.selected
    }

    @Test fun loginSuccessShowsExamList() {
        launch()
        login()
        waitText(title)
        rule.onNodeWithText("Daftar ujian").assertExists()
    }

    @Test fun badPasswordShowsError() {
        launch()
        login(password = "wrong")
        waitText("NISN atau kata sandi salah.")
        rule.onNodeWithTag("nisn").assertExists()
    }

    @Test fun examBeforeStartCannotEnterToken() {
        fake.startAt = fake.currentTimeMs + 3_600_000L
        fake.endAt = fake.currentTimeMs + 7_200_000L
        launch()
        login()
        openExam()
        waitText("Ujian belum dimulai")
        rule.onNodeWithTag("tokenSubmit").assertIsNotEnabled()
    }

    @Test fun wrongTokenShowsMessageAndStaysOnToken() {
        launch()
        login()
        openExam()
        enterToken("salah-total")
        waitText("Token salah")
        rule.onNodeWithTag("token").assertExists()
        assertTrue(vm.uiState.value is UiState.TokenEntry)
    }

    @Test fun multiChoiceAllowsSeveralAndPersists() {
        launch()
        login()
        startExam()
        waitText("2,5 poin", substring = true)
        rule.runOnUiThread { vm.navigateQuestion(1) }
        waitText(q2a)
        rule.onNodeWithText(q2a).performClick()
        rule.onNodeWithText(q2d).performClick()
        rule.onNodeWithText(q2a).assertIsOn()
        rule.onNodeWithText(q2d).assertIsOn()
        rule.waitUntil(30_000) { storedAnswer("212210045", "q2") == "a,d" }
    }

    @Test fun userBDoesNotSeeUserAAnswers() {
        launch()
        login("A")
        startExam()
        rule.onNodeWithText(q1a).performClick()
        rule.onNodeWithText(q1a).assertIsSelected()
        rule.waitUntil(30_000) { storedAnswer("A", "q1") == "a" }

        rule.runOnUiThread { vm.logout() }
        waitText("Masuk")
        login("B")
        startExam()
        rule.onNodeWithText(q1a).assertIsNotSelected()
        assertEquals(null, storedAnswer("B", "q1"))
        assertEquals("a", storedAnswer("A", "q1"))
    }

    @Test fun submitMarksSubmittedAndEnqueues() {
        launch()
        login()
        startExam()
        rule.onNodeWithText(q1b).performClick()
        rule.onNodeWithText("Kumpulkan jawaban").performScrollTo().performClick()
        waitText("Kumpulkan sekarang")
        rule.onNodeWithText("Saya sudah memeriksa jawaban dan siap mengumpulkan.").performClick()
        rule.onNodeWithText("Kumpulkan sekarang").performClick()
        rule.waitUntil(30_000) { vm.uiState.value is UiState.Submitted }
        val kinds = runBlocking { db.outboxDao().pending("212210045", 50).map { it.kind } }
        assertTrue("SUBMIT" in kinds)
        assertTrue("ANSWER" in kinds)
    }

    @Test fun customLongTokenWorks() {
        fake.token = "aB3-xYz_Qw9!kL"
        launch()
        login()
        openExam()
        enterToken("  aB3-xYz_Qw9!kL ") // outer whitespace trimmed, case kept
        waitText("Mulai ujian")
    }

    @Test fun unpublishedExamNotListed() {
        runBlocking { app.examRepository.refresh() } // package cached while published
        fake.listed = false
        launch()
        login()
        waitText("Belum ada ujian")
        waitGone(title)
        assertTrue(runBlocking { db.examPackageDao().getAll() }.isNotEmpty()) // package kept
    }
}
