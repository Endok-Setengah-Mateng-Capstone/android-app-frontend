package id.sch.man3merangin.ujian.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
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
import id.sch.man3merangin.ujian.data.net.RemoteAnswer
import id.sch.man3merangin.ujian.data.net.RemoteAnswers
import id.sch.man3merangin.ujian.exam.ExamOrder
import id.sch.man3merangin.ujian.time.MemoryClockStore
import id.sch.man3merangin.ujian.time.TrustedClock
import id.sch.man3merangin.ujian.ui.theme.UjianAppTheme
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.security.MessageDigest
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

    // the condition must idle the main looper itself, or coroutines resuming on Main never run
    private fun waitFor(cond: () -> Boolean) = rule.waitUntil(30_000) { rule.waitForIdle(); cond() }

    private fun waitText(text: String, substring: Boolean = false) =
        waitFor { rule.onAllNodesWithText(text, substring).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(text: String) =
        waitFor { rule.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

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
        repeat(2) {
            rule.onNodeWithTag("tokenSubmit").performScrollTo().performClick()
            waitFor { (vm.uiState.value as? UiState.TokenEntry)?.let { !it.loading && it.error != null } == true }
        }
        rule.onNodeWithTag("token").assertExists()
        assertTrue(vm.uiState.value is UiState.TokenEntry)
        assertEquals(0, runBlocking { db.outboxDao().count() })
        assertTrue(runBlocking { db.answerDao().forUser("exam-bio-fikih-01", "212210045") }.isEmpty())
        rule.onAllNodesWithText(q1a).assertCountEquals(0)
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
        waitFor { storedAnswer("212210045", "q2") == "a,d" }
    }

    @Test fun userBDoesNotSeeUserAAnswers() {
        launch()
        login("A")
        startExam()
        rule.onNodeWithText(q1a).performClick()
        rule.onNodeWithText(q1a).assertIsSelected()
        waitFor { storedAnswer("A", "q1") == "a" }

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
        waitFor { vm.uiState.value is UiState.Submitted }
        val kinds = runBlocking { db.outboxDao().pending("212210045", 50).map { it.kind } }
        assertTrue("SUBMIT" in kinds)
        assertTrue("ANSWER" in kinds)
    }

    @Test fun receiptShowsRealSubmitData() {
        launch()
        login()
        startExam()
        rule.runOnUiThread {
            vm.selectOption("q2", "b", true)
            vm.selectOption("q1", "a", false)
        }
        waitFor { storedAnswer("212210045", "q1") == "a" && storedAnswer("212210045", "q2") == "b" }
        rule.runOnUiThread { vm.confirmSubmit() }
        waitFor { vm.uiState.value is UiState.Submitted }
        val s = vm.uiState.value as UiState.Submitted
        val submit = runBlocking { db.outboxDao().pending("212210045", 50) }.single { it.kind == "SUBMIT" }
        assertEquals(submit.id.take(8).uppercase().chunked(4).joinToString("-"), s.receiptCode)
        val at = Json.parseToJsonElement(submit.payloadJson).jsonObject["submittedAt"]!!.jsonPrimitive.long
        assertEquals(formatWib(at), s.timestampWib)
        val sha = MessageDigest.getInstance("SHA-256").digest("q1:a\nq2:b".toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals(sha, s.checksumSha256)
    }

    @Test fun reopenSubmittedExamShowsReceipt() {
        launch()
        login()
        startExam()
        rule.runOnUiThread { vm.selectOption("q1", "a", false) }
        waitFor { storedAnswer("212210045", "q1") == "a" }
        rule.runOnUiThread { vm.confirmSubmit() }
        waitFor { vm.uiState.value is UiState.Submitted }
        val first = vm.uiState.value as UiState.Submitted
        rule.runOnUiThread { vm.logout() }
        waitFor { vm.uiState.value is UiState.LoggedOut }
        // the same student opens the exam again: no new answering, the stored receipt comes back
        login()
        openExam()
        enterToken(fake.token)
        waitText("Mulai ujian")
        rule.onNodeWithText("Mulai ujian").performClick()
        waitFor { vm.uiState.value is UiState.Submitted }
        assertEquals(first, vm.uiState.value)
        assertEquals(1, runBlocking { db.outboxDao().pending("212210045", 50) }.count { it.kind == "SUBMIT" })
    }

    private fun clickStart() {
        openExam()
        enterToken(fake.token)
        waitText("Mulai ujian")
        rule.onNodeWithText("Mulai ujian").performClick()
    }

    @Test fun restoreAfterRemoteSubmitShowsReceipt() {
        fake.remote = RemoteAnswers(listOf(RemoteAnswer("q1", listOf("a"), 1000L)), submittedAt = 2000L)
        launch()
        login()
        clickStart()
        waitFor { vm.uiState.value is UiState.Submitted }
        val s = vm.uiState.value as UiState.Submitted
        assertEquals(formatWib(2000L), s.timestampWib)
        assertEquals(1, s.answeredCount)
        assertEquals(0, runBlocking { db.outboxDao().count() })
    }

    @Test fun restoredAnswersAreShownAndNotQueued() {
        fake.remote = RemoteAnswers(listOf(RemoteAnswer("q1", listOf("b"), 1000L)), submittedAt = null)
        launch()
        login()
        clickStart()
        waitText(q1a)
        assertEquals("b", storedAnswer("212210045", "q1"))
        assertEquals(setOf("b"), (vm.uiState.value as UiState.InExam).selectedAnswers["q1"])
        assertEquals(0, runBlocking { db.outboxDao().count() })
    }

    @Test fun deviceMismatchShowsMessageAndKeepsLocalRows() {
        fake.mismatch = true
        launch()
        login()
        clickStart()
        waitText("Perangkat ini belum diizinkan. Hubungi pengawas.")
        rule.runOnUiThread { vm.selectOption("q1", "a", false) }
        waitFor { storedAnswer("212210045", "q1") == "a" }
        assertEquals(1, runBlocking { db.outboxDao().pending("212210045", 50) }.size) // kept for later
    }

    @Test fun listShowsNotDownloadedThenDownloadNow() {
        fake.failDownload = true
        launch()
        login()
        waitText("Belum diunduh")
        fake.failDownload = false
        rule.onNodeWithText("Unduh sekarang").performClick()
        waitText("Siap v1")
        waitGone("Belum diunduh")
    }

    @Test fun downloadNowFailureShowsError() {
        fake.failDownload = true
        launch()
        login()
        waitText("Belum diunduh")
        rule.onNodeWithText("Unduh sekarang").performClick()
        waitText("Gagal mengunduh paket ujian")
    }

    @Test fun wibFormatShiftsUtcPlusSeven() {
        assertEquals("1 Jan 1970, 07:00:00 WIB", formatWib(0L))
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

    @Test fun rapidTapsPersistLastSelection() {
        var first = true
        // the first write is slow: unserialized writes would commit it last and overwrite the newer selection
        app.answerRepository = AnswerRepository(db, uuid = {
            if (first) { first = false; Thread.sleep(400) }
            java.util.UUID.randomUUID().toString()
        })
        launch()
        login()
        startExam()
        rule.runOnUiThread {
            vm.selectOption("q2", "a", true)
            vm.selectOption("q2", "d", true)
            vm.selectOption("q2", "b", true)
        }
        waitFor { storedAnswer("212210045", "q2") == "a,b,d" }
        Thread.sleep(800) // a late stale write would land here
        assertEquals("a,b,d", storedAnswer("212210045", "q2"))
    }

    @Test fun submitFailureStaysInExamAndShowsError() {
        var failing = false
        app.answerRepository = AnswerRepository(db, uuid = {
            if (failing) error("disk full")
            java.util.UUID.randomUUID().toString()
        })
        launch()
        login()
        startExam()
        failing = true
        rule.runOnUiThread { vm.confirmSubmit() }
        waitText("Gagal mengumpulkan, coba lagi")
        assertTrue(vm.uiState.value is UiState.InExam)
        assertEquals(0, runBlocking { db.outboxDao().pending("212210045", 50) }.count { it.kind == "SUBMIT" })
    }

    @Test fun submitWaitsForPendingSave() {
        var first = true
        var tick = 0L
        // the first (save) clock read is slow; without the write lock submit would read the clock first and finish first
        app.answerRepository = AnswerRepository(db, clock = {
            if (first) { first = false; Thread.sleep(400) }
            ++tick
        })
        launch()
        login()
        startExam()
        rule.runOnUiThread {
            vm.selectOption("q1", "a", false)
            vm.confirmSubmit()
        }
        waitFor { vm.uiState.value is UiState.Submitted }
        val rows = runBlocking { db.outboxDao().pending("212210045", 50) }
        val answer = rows.single { it.kind == "ANSWER" }
        val submit = rows.single { it.kind == "SUBMIT" }
        assertTrue(answer.createdAt < submit.createdAt)
    }

    @Test fun saveFailureRevertsOnlyFailedQuestion() {
        var failing = false
        app.answerRepository = AnswerRepository(db, uuid = {
            if (failing) error("disk full")
            java.util.UUID.randomUUID().toString()
        })
        launch()
        login()
        startExam()
        rule.runOnUiThread { vm.selectOption("q1", "a", false) }
        waitFor { storedAnswer("212210045", "q1") == "a" }
        failing = true
        rule.runOnUiThread { vm.selectOption("q2", "a", true) }
        waitFor { (vm.uiState.value as? UiState.InExam)?.message == "Jawaban gagal disimpan" }
        assertEquals(mapOf("q1" to setOf("a")), (vm.uiState.value as UiState.InExam).selectedAnswers)
    }

    @Test fun saveFailureRevertsSelectionAndShowsMessage() {
        var failing = false
        app.answerRepository = AnswerRepository(db, uuid = {
            if (failing) error("disk full")
            java.util.UUID.randomUUID().toString()
        })
        launch()
        login()
        startExam()
        failing = true
        rule.onNodeWithText(q1a).performClick()
        waitText("Jawaban gagal disimpan")
        rule.onNodeWithText(q1a).assertIsNotSelected()
        assertEquals(null, storedAnswer("212210045", "q1"))
    }

    @Test fun tokenScreenEnablesWhenWindowOpens() {
        var elapsed = 1000L
        val clock = TrustedClock(elapsed = { elapsed }, store = MemoryClockStore())
        app.clock = clock
        app.examRepository = ExamRepository(fake, db, clock)
        fake.startAt = fake.currentTimeMs + 3_000L
        fake.endAt = fake.currentTimeMs + 3_600_000L
        launch()
        login()
        openExam()
        waitText("Ujian belum dimulai")
        rule.onNodeWithTag("tokenSubmit").assertIsNotEnabled()
        elapsed += 10_000L
        waitFor {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
            (vm.uiState.value as UiState.TokenEntry).window == id.sch.man3merangin.ujian.time.WindowState.OPEN
        }
        rule.onNodeWithTag("token").performTextInput(fake.token)
        rule.onNodeWithTag("tokenSubmit").assertIsEnabled()
    }

    @Test fun loginWithUnexpectedFailureShowsGenericError() {
        app.api = object : id.sch.man3merangin.ujian.data.net.ExamApi by fake {
            override suspend fun login(nisn: String, password: String): id.sch.man3merangin.ujian.data.net.LoginResult =
                throw kotlinx.serialization.SerializationException("malformed")
        }
        launch()
        login()
        waitText("Gagal masuk. Coba lagi.")
        rule.onNodeWithTag("nisn").assertExists()
    }

    @Test fun violationRecordsOriginalNoUnderShuffle() {
        fake.shuffleQuestions = true
        val first = ExamOrder.arrange(fake.sampleContent.copy(shuffleQuestions = true), "exam-bio-fikih-01", "212210045").questions.first()
        assertTrue("pick a nisn whose first shuffled question is not no=1", first.no != 1)
        launch()
        login()
        openExam()
        enterToken(fake.token)
        waitText("Mulai ujian")
        rule.onNodeWithText("Mulai ujian").performClick()
        waitText("Soal 1 dari 3", substring = true)
        rule.runOnUiThread {
            vm.onSignal(id.sch.man3merangin.ujian.violation.Signal.UserLeaveHint)
            vm.onSignal(id.sch.man3merangin.ujian.violation.Signal.Started)
        }
        waitFor { runBlocking { db.violationDao().forUser("exam-bio-fikih-01", "212210045") }.isNotEmpty() }
        assertEquals(first.no, runBlocking { db.violationDao().forUser("exam-bio-fikih-01", "212210045") }.single().questionNo)
    }
}
