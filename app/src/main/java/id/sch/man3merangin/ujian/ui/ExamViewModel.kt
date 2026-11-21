package id.sch.man3merangin.ujian.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.sch.man3merangin.ujian.UjianApplication
import id.sch.man3merangin.ujian.data.crypto.Envelope
import id.sch.man3merangin.ujian.data.crypto.ExamContent
import id.sch.man3merangin.ujian.data.crypto.PackageCrypto
import id.sch.man3merangin.ujian.data.crypto.Question
import id.sch.man3merangin.ujian.data.crypto.WrongTokenException
import id.sch.man3merangin.ujian.data.db.ExamPackageEntity
import id.sch.man3merangin.ujian.data.db.ExamSessionEntity
import id.sch.man3merangin.ujian.data.net.ApiException
import id.sch.man3merangin.ujian.data.net.DeviceMismatchException
import id.sch.man3merangin.ujian.exam.AutoSubmit
import id.sch.man3merangin.ujian.exam.ExamOrder
import id.sch.man3merangin.ujian.exam.ExamTimer
import id.sch.man3merangin.ujian.exam.SessionStore
import id.sch.man3merangin.ujian.time.WindowState
import id.sch.man3merangin.ujian.violation.Detected
import id.sch.man3merangin.ujian.violation.Signal
import id.sch.man3merangin.ujian.violation.ViolationCategory
import id.sch.man3merangin.ujian.violation.ViolationTracker
import id.sch.man3merangin.ujian.work.Heartbeat
import id.sch.man3merangin.ujian.work.Scheduler
import android.os.SystemClock
import android.provider.Settings
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

sealed interface UiState {
    data class LoggedOut(val loading: Boolean = false, val error: String? = null) : UiState
    data class ExamList(
        val studentName: String,
        val exams: List<ExamPackageEntity>,
        val refreshing: Boolean = false
    ) : UiState
    data class TokenEntry(
        val examId: String,
        val title: String,
        val startAt: Long,
        val endAt: Long,
        val window: WindowState,
        val loading: Boolean = false,
        val error: String? = null
    ) : UiState
    data class Instruction(
        val examId: String,
        val title: String,
        val studentName: String,
        val nisn: String,
        val durationMinutes: Int,
        val endAt: Long,
        val content: ExamContent
    ) : UiState
    data class InExam(
        val examId: String,
        val examTitle: String,
        val questions: List<Question>,
        val currentIndex: Int = 0,
        val selectedAnswers: Map<String, Set<String>> = emptyMap(),
        val doubtfulIndices: Set<Int> = emptySet(),
        val remainingMs: Long = 0L,
        val activeViolation: Detected? = null,
        val violationCount: Int = 0,
        val maxViolations: Int = 3,
        val showSubmitConfirm: Boolean = false,
        val message: String? = null
    ) : UiState
    data class Submitted(
        val studentName: String,
        val nisn: String,
        val examTitle: String,
        val answeredCount: Int,
        val receiptCode: String,
        val timestampWib: String,
        val checksumSha256: String
    ) : UiState
}

class ExamViewModel(private val app: UjianApplication = UjianApplication.instance) : ViewModel() {
    private val session = app.session
    private val db = app.database
    private val answerRepo = app.answerRepository
    private val violationRepo = app.violationRepository
    private val examRepo = app.examRepository
    private val clock = app.clock
    private val alarm = app.alarmPlayer

    private var violationTracker = ViolationTracker()
    private val heartbeat = Heartbeat(app.api, answerRepo, clock, viewModelScope)

    private val _uiState = MutableStateFlow<UiState>(UiState.LoggedOut())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val nisn: String get() = session.nisn.orEmpty()
    private var examEndAtMs: Long = 0L
    private var timerJob: Job? = null
    private var tokenTicker: Job? = null
    // Every answer save and the submit go through this lock in call order, so a stale write never lands last.
    private val writes = Mutex()

    // ExamTimer wants a blocking store; serve reads from memory and write through on IO.
    private val timerSessions = HashMap<String, ExamSessionEntity>()
    private val sessionStore = object : SessionStore {
        override fun get(examId: String, nisn: String) = timerSessions["$examId:$nisn"]
        override fun put(session: ExamSessionEntity) {
            timerSessions["${session.examId}:${session.nisn}"] = session
            viewModelScope.launch(Dispatchers.IO) { db.examSessionDao().upsert(session) }
        }
    }
    private val examTimer = ExamTimer(clock = clock, store = sessionStore)

    init {
        if (session.isLoggedIn()) showList()
    }

    fun login(nisn: String, password: String) {
        val id = nisn.trim()
        if (id.isEmpty() || password.isEmpty()) {
            _uiState.value = UiState.LoggedOut(error = "NISN dan kata sandi wajib diisi.")
            return
        }
        _uiState.value = UiState.LoggedOut(loading = true)
        viewModelScope.launch {
            val error = try {
                val r = app.api.login(id, password)
                session.nisn = r.nisn
                session.token = r.sessionToken
                session.studentName = r.name
                session.rememberToken(r.nisn, r.sessionToken)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.code == 401) "NISN atau kata sandi salah." else "Gagal masuk (${e.code})."
            } catch (e: DeviceMismatchException) {
                e.message
            } catch (_: IOException) {
                "Tidak dapat terhubung ke server. Periksa koneksi."
            } catch (_: Exception) {
                "Gagal masuk. Coba lagi."
            }
            if (error != null) {
                _uiState.value = UiState.LoggedOut(error = error)
            } else {
                Scheduler.pullNow(app)
                showList()
            }
        }
    }

    /** Shows cached published packages at once, then refreshes from the server (also syncs the trusted clock). */
    fun showList() {
        viewModelScope.launch {
            val name = session.studentName.orEmpty()
            _uiState.value = UiState.ExamList(name, db.examPackageDao().getAllFlow().first(), refreshing = true)
            examRepo.refresh()
            val fresh = db.examPackageDao().getAllFlow().first()
            // the student may have opened an exam while refreshing: do not yank them back to the list
            if (_uiState.value is UiState.ExamList) _uiState.value = UiState.ExamList(name, fresh)
        }
    }

    fun openToken(pkg: ExamPackageEntity) {
        _uiState.value = UiState.TokenEntry(
            pkg.examId, pkg.title, pkg.startAt, pkg.endAt, clock.windowState(pkg.startAt, pkg.endAt)
        )
        tokenTicker?.cancel()
        tokenTicker = viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                val t = _uiState.value as? UiState.TokenEntry ?: break
                val w = clock.windowState(t.startAt, t.endAt)
                if (w != t.window) _uiState.value = t.copy(window = w)
            }
        }
    }

    /** The token only derives the decryption key on the device; it is never sent to the server. */
    fun submitToken(token: String) {
        val s = _uiState.value as? UiState.TokenEntry ?: return
        viewModelScope.launch {
            _uiState.value = s.copy(loading = true, error = null)
            val pkg = db.examPackageDao().getById(s.examId)
            if (pkg == null) {
                _uiState.value = s.copy(loading = false, error = "Paket ujian tidak ditemukan. Muat ulang daftar ujian.")
                return@launch
            }
            val window = clock.windowState(pkg.startAt, pkg.endAt)
            if (window != WindowState.OPEN) {
                _uiState.value = s.copy(loading = false, window = window)
                return@launch
            }
            _uiState.value = try {
                val content = withContext(Dispatchers.Default) {
                    val envelope = Json.decodeFromString(Envelope.serializer(), pkg.envelopeJson)
                    PackageCrypto.open(envelope, token.trim())
                }
                UiState.Instruction(
                    examId = pkg.examId,
                    title = pkg.title,
                    studentName = session.studentName.orEmpty(),
                    nisn = nisn,
                    durationMinutes = ((pkg.endAt - pkg.startAt) / 60_000L).toInt(),
                    endAt = pkg.endAt,
                    content = content
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: WrongTokenException) {
                s.copy(loading = false, error = "Token salah")
            } catch (_: Exception) {
                s.copy(loading = false, error = "Paket ujian rusak. Hubungi pengawas.")
            }
        }
    }

    fun startExam() {
        val s = _uiState.value as? UiState.Instruction ?: return
        viewModelScope.launch {
            val arranged = ExamOrder.arrange(s.content, s.examId, nisn)
            val loadedAnswers = answerRepo.load(s.examId, nisn)
            withContext(Dispatchers.IO) { db.examSessionDao().get(s.examId, nisn) }
                ?.let { timerSessions["${s.examId}:$nisn"] = it }
            examEndAtMs = s.endAt
            _uiState.value = UiState.InExam(
                examId = s.examId,
                examTitle = s.title,
                questions = arranged.questions,
                selectedAnswers = loadedAnswers,
                remainingMs = examTimer.remainingMs(s.examId, nisn, examEndAtMs)
            )
            // a span left open by a dead process becomes one violation row now
            val owner = nisn
            viewModelScope.launch(writer) {
                runCatching {
                    violationRepo.recoverOpenSpan(
                        s.examId, owner, clock.nowMs() ?: System.currentTimeMillis(), SystemClock.elapsedRealtime(), bootId(), s.endAt
                    )
                }.onFailure { android.util.Log.e("ExamViewModel", "Failed to recover open span", it) }
            }
            heartbeat.start(s.examId, nisn)
            Scheduler.kickSyncNow(app)
            startTimerCountdown(s.examId, nisn)
        }
    }

    /** Clears the active student only; DB rows and per-NISN session tokens stay for the outbox. */
    fun logout() {
        timerJob?.cancel()
        tokenTicker?.cancel()
        heartbeat.stop()
        violationTracker = ViolationTracker()
        timerSessions.clear()
        session.clear()
        _uiState.value = UiState.LoggedOut()
    }

    private fun startTimerCountdown(examId: String, nisn: String) {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                val remaining = examTimer.remainingMs(examId, nisn, examEndAtMs)
                val state = _uiState.value
                if (state is UiState.InExam) {
                    if (remaining <= 0) {
                        AutoSubmit.runIfDue(examId, nisn, examTimer, examEndAtMs, answerRepo)
                        finishExam()
                        break
                    } else {
                        _uiState.value = state.copy(remainingMs = remaining)
                    }
                }
            }
        }
    }

    fun selectOption(questionId: String, optionId: String, isMulti: Boolean) {
        val state = _uiState.value as? UiState.InExam ?: return
        val currentSelections = state.selectedAnswers[questionId] ?: emptySet()

        val newSelections = if (isMulti) {
            if (currentSelections.contains(optionId)) {
                currentSelections - optionId
            } else {
                currentSelections + optionId
            }
        } else {
            setOf(optionId)
        }

        val updatedMap = state.selectedAnswers + (questionId to newSelections)
        _uiState.value = state.copy(selectedAnswers = updatedMap)

        val owner = nisn
        viewModelScope.launch {
            writes.withLock {
                try {
                    answerRepo.save(state.examId, owner, questionId, newSelections)
                    Scheduler.enqueueSync(app)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.e("ExamViewModel", "Failed to save answer", e)
                    // show what is really stored instead of an answer that was never saved
                    // only the failed question; answers saved meanwhile stay as shown
                    val stored = answerRepo.load(state.examId, owner)[questionId]
                    (_uiState.value as? UiState.InExam)?.let {
                        val answers = if (stored == null) it.selectedAnswers - questionId else it.selectedAnswers + (questionId to stored)
                        _uiState.value = it.copy(selectedAnswers = answers, message = "Jawaban gagal disimpan")
                    }
                }
            }
        }
    }

    fun toggleDoubtful(index: Int) {
        val state = _uiState.value as? UiState.InExam ?: return
        val newSet = if (state.doubtfulIndices.contains(index)) {
            state.doubtfulIndices - index
        } else {
            state.doubtfulIndices + index
        }
        _uiState.value = state.copy(doubtfulIndices = newSet)
    }

    fun navigateQuestion(index: Int) {
        val state = _uiState.value as? UiState.InExam ?: return
        if (index in state.questions.indices) {
            _uiState.value = state.copy(currentIndex = index)
        }
    }

    fun showSubmitConfirmation(show: Boolean) {
        val state = _uiState.value as? UiState.InExam ?: return
        _uiState.value = state.copy(showSubmitConfirm = show)
    }

    fun confirmSubmit() {
        val state = _uiState.value as? UiState.InExam ?: return
        val owner = nisn
        viewModelScope.launch {
            // queued behind pending answer saves; Submitted only once the SUBMIT row is really stored
            val ok = writes.withLock {
                try {
                    answerRepo.submit(state.examId, owner)
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.e("ExamViewModel", "Failed to submit exam", e)
                    false
                }
            }
            if (ok) {
                Scheduler.kickSyncNow(app)
                finishExam()
            } else {
                (_uiState.value as? UiState.InExam)?.let {
                    _uiState.value = it.copy(message = "Gagal mengumpulkan, coba lagi")
                }
            }
        }
    }

    fun dismissMessage() {
        val state = _uiState.value as? UiState.InExam ?: return
        _uiState.value = state.copy(message = null)
    }

    private fun finishExam() {
        timerJob?.cancel()
        heartbeat.stop()

        val state = _uiState.value as? UiState.InExam
        val answeredCount = state?.selectedAnswers?.count { it.value.isNotEmpty() } ?: 0

        _uiState.value = UiState.Submitted(
            studentName = session.studentName.orEmpty(),
            nisn = nisn,
            examTitle = state?.examTitle.orEmpty(),
            answeredCount = answeredCount,
            receiptCode = "TRX-MN3-2024-${(1000000..9999999).random()}",
            timestampWib = "16 Nov 2026, 09:15:22 WIB",
            checksumSha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        )
    }

    /**
     * The tracker is the only source of violation rows; every signal reaches it, even while the warning dialog is up.
     * Timestamps use the trusted clock.
     */
    fun onSignal(signal: Signal) {
        // ponytail: wall clock until the first server sync, CLOCK_UNVERIFIED marking comes with Task 10b
        val now = clock.nowMs() ?: System.currentTimeMillis()
        val before = _uiState.value
        // warn at once on leave; the APP_EXIT row (with its real duration) is written when the tracker closes the span
        if (signal is Signal.UserLeaveHint && before is UiState.InExam && before.activeViolation == null) {
            _uiState.value = before.copy(activeViolation = Detected(ViolationCategory.APP_EXIT, now, 0L))
        }
        // rows that failed to save earlier get another chance on every signal
        while (true) persist(unsaved.poll() ?: break)
        val hadSpan = violationTracker.openAway != null
        // durations come from the monotonic clock so a trusted-clock sync mid-span cannot distort them
        val detected = violationTracker.onSignal(signal, now, SystemClock.elapsedRealtime())
        val opened = violationTracker.openAway
        val inExam = before as? UiState.InExam
        // store the span at once: if the process dies while away, the next start still records it
        if (!hadSpan && opened != null && inExam != null) {
            val (wall, elapsed, call) = opened
            val category = if (call) ViolationCategory.INCOMING_CALL else ViolationCategory.APP_EXIT
            val qNo = inExam.questions.getOrNull(inExam.currentIndex)?.no ?: 1
            val owner = nisn
            viewModelScope.launch(writer) {
                // ponytail: one try; a failure only loses the process-death protection for this span
                runCatching { violationRepo.openSpan(inExam.examId, owner, category, wall, elapsed, bootId(), qNo) }
                    .onFailure { android.util.Log.e("ExamViewModel", "Failed to store open span", it) }
            }
        }
        for (d in detected) {
            val state = _uiState.value as? UiState.InExam ?: continue
            val qNo = state.questions.getOrNull(state.currentIndex)?.no ?: 1
            // the split-screen exit only closes the row's duration; the entry already alarmed and counted
            val closesSplit = signal is Signal.MultiWindow && !signal.inMulti
            if (d.category.isViolation && !closesSplit) {
                alarm.play()
                _uiState.value = state.copy(activeViolation = d, violationCount = state.violationCount + 1)
            }
            persist(PendingViolation(state.examId, nisn, d, qNo, closesSpan = signal is Signal.Started))
        }
    }

    private class PendingViolation(val examId: String, val owner: String, val d: Detected, val qNo: Int, val closesSpan: Boolean = false)

    // one at a time and in order: an open-span write must land before the write that closes it
    private val writer = Dispatchers.IO.limitedParallelism(1)

    private fun bootId() = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, -1).toString()

    private val unsaved = ConcurrentLinkedQueue<PendingViolation>()

    /** Tries twice; a row that still fails stays in memory and is retried on the next signal, never dropped. */
    private fun persist(p: PendingViolation) {
        viewModelScope.launch(writer) {
            repeat(2) {
                try {
                    violationRepo.record(p.examId, p.owner, p.d, p.qNo, p.closesSpan)
                    runCatching { Scheduler.enqueueSync(app) } // the row is stored; a retry would duplicate it
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.e("ExamViewModel", "Failed to record violation", e)
                }
            }
            unsaved.add(p)
        }
    }

    fun dismissViolation() {
        alarm.stop()
        violationTracker.resetFocusLost()
        val state = _uiState.value as? UiState.InExam ?: return
        _uiState.value = state.copy(activeViolation = null)
    }
}
