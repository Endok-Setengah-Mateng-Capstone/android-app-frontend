package id.sch.man3merangin.ujian.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import id.sch.man3merangin.ujian.ui.theme.UjianAppTheme
import id.sch.man3merangin.ujian.violation.Signal
import id.sch.man3merangin.ujian.violation.ViolationCategory

class ExamActivity : ComponentActivity() {
    private lateinit var viewModel: ExamViewModel
    private var clipboardManager: ClipboardManager? = null
    private var clipListener: ClipboardManager.OnPrimaryClipChangedListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel = examViewModel()

        // FLAG_SECURE blocks screenshots, screen recording and the recents thumbnail
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )

        // Back during the exam counts as leaving the app instead of closing it
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val state = viewModel.uiState.value
                if (state is UiState.InExam) {
                    viewModel.triggerImmediateViolation(ViolationCategory.APP_EXIT)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        // Clipboard listener
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipListener = ClipboardManager.OnPrimaryClipChangedListener {
            viewModel.onSignal(Signal.ClipboardChanged)
        }
        clipboardManager?.addPrimaryClipChangedListener(clipListener)

        setContent {
            UjianAppTheme {
                val state by viewModel.uiState.collectAsState()
                val inExam = state is UiState.InExam || state is UiState.Submitted
                // Logout (or a restarted process with no exam in memory) goes back to the login/list flow.
                LaunchedEffect(inExam) {
                    if (!inExam) {
                        startActivity(Intent(this@ExamActivity, MainActivity::class.java))
                        finish()
                    }
                }
                ExamApp(viewModel)
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        viewModel.onSignal(Signal.UserLeaveHint)
        viewModel.triggerImmediateViolation(ViolationCategory.APP_EXIT)

        // Keep / bring ExamActivity back to front immediately
        try {
            val intent = Intent(this, ExamActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            startActivity(intent)
        } catch (_: Exception) {}
    }

    override fun onStart() {
        super.onStart()
        viewModel.onSignal(Signal.Started)
    }

    override fun onStop() {
        super.onStop()
        viewModel.onSignal(Signal.Stopped)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            viewModel.onSignal(Signal.FocusGained)
        } else {
            viewModel.onSignal(Signal.FocusLost)
        }
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        if (isInMultiWindowMode) {
            viewModel.triggerImmediateViolation(ViolationCategory.SPLIT_SCREEN)
        }
        viewModel.onSignal(Signal.MultiWindow(isInMultiWindowMode))
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            viewModel.triggerImmediateViolation(ViolationCategory.FLOATING_PIP)
        }
        viewModel.onSignal(Signal.Pip(isInPictureInPictureMode))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        viewModel.onSignal(Signal.ConfigRotation)
    }

    override fun onDestroy() {
        super.onDestroy()
        clipListener?.let { clipboardManager?.removePrimaryClipChangedListener(it) }
    }
}
