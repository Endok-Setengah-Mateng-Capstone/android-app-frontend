package id.sch.man3merangin.ujian.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import id.sch.man3merangin.ujian.ui.screens.ExamFinishedReceiptScreen
import id.sch.man3merangin.ujian.ui.screens.ExamInstructionScreen
import id.sch.man3merangin.ujian.ui.screens.ExamListScreen
import id.sch.man3merangin.ujian.ui.screens.LoginScreen
import id.sch.man3merangin.ujian.ui.screens.QuestionScreen
import id.sch.man3merangin.ujian.ui.screens.SubmitConfirmationDialog
import id.sch.man3merangin.ujian.ui.screens.TokenEntryScreen
import id.sch.man3merangin.ujian.ui.screens.ViolationWarningDialog

/** Renders the whole student flow: LoggedOut -> ExamList -> TokenEntry -> Instruction -> InExam -> Submitted. */
@Composable
fun ExamApp(viewModel: ExamViewModel) {
    val state by viewModel.uiState.collectAsState()

    when (val current = state) {
        is UiState.LoggedOut -> LoginScreen(
            isLoading = current.loading,
            errorMessage = current.error,
            onLogin = viewModel::login
        )

        is UiState.ExamList -> ExamListScreen(
            studentName = current.studentName,
            exams = current.exams,
            missing = current.missing,
            downloading = current.downloading,
            error = current.error,
            refreshing = current.refreshing,
            onOpen = viewModel::openToken,
            onRefresh = viewModel::showList,
            onDownloadNow = viewModel::downloadNow,
            onLogout = viewModel::logout
        )

        is UiState.TokenEntry -> TokenEntryScreen(
            examTitle = current.title,
            window = current.window,
            isLoading = current.loading,
            errorMessage = current.error,
            onSubmit = viewModel::submitToken,
            onBack = viewModel::showList
        )

        is UiState.Instruction -> ExamInstructionScreen(
            studentName = current.studentName,
            nisn = current.nisn,
            examTitle = current.title,
            durationMinutes = current.durationMinutes,
            totalQuestions = current.content.questions.size,
            onStartExam = viewModel::startExam
        )

        is UiState.InExam -> {
            QuestionScreen(
                examTitle = current.examTitle,
                questions = current.questions,
                currentIndex = current.currentIndex,
                selectedAnswers = current.selectedAnswers,
                doubtfulIndices = current.doubtfulIndices,
                remainingMs = current.remainingMs,
                onOptionSelected = viewModel::selectOption,
                onToggleDoubtful = viewModel::toggleDoubtful,
                onNavigateIndex = viewModel::navigateQuestion,
                onRequestSubmit = { viewModel.showSubmitConfirmation(true) }
            )

            current.activeViolation?.let { violation ->
                ViolationWarningDialog(
                    detected = violation,
                    violationCount = current.violationCount,
                    maxViolations = current.maxViolations,
                    onDismiss = viewModel::dismissViolation
                )
            }

            current.message?.let { message ->
                AlertDialog(
                    onDismissRequest = viewModel::dismissMessage,
                    confirmButton = { TextButton(onClick = viewModel::dismissMessage) { Text("Tutup") } },
                    text = { Text(message) }
                )
            }

            if (current.showSubmitConfirm) {
                SubmitConfirmationDialog(
                    totalQuestions = current.questions.size,
                    answeredCount = current.selectedAnswers.count { it.value.isNotEmpty() },
                    doubtfulCount = current.doubtfulIndices.size,
                    onConfirmSubmit = {
                        viewModel.showSubmitConfirmation(false)
                        viewModel.confirmSubmit()
                    },
                    onDismiss = { viewModel.showSubmitConfirmation(false) }
                )
            }
        }

        is UiState.Submitted -> ExamFinishedReceiptScreen(
            studentName = current.studentName,
            nisn = current.nisn,
            examTitle = current.examTitle,
            answeredCount = current.answeredCount,
            receiptCode = current.receiptCode,
            timestampWib = current.timestampWib,
            checksumSha256 = current.checksumSha256,
            onExitSession = viewModel::logout
        )
    }
}
