package id.sch.man3merangin.ujian.ui

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.core.content.ContextCompat
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import id.sch.man3merangin.ujian.ui.theme.UjianAppTheme
import id.sch.man3merangin.ujian.violation.Signal

class ExamActivity : ComponentActivity() {
    private lateinit var viewModel: ExamViewModel
    private var clipboardManager: ClipboardManager? = null
    private var clipListener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private var batteryReceiver: BroadcastReceiver? = null
    private var telephonyCallback: Any? = null // TelephonyCallback (API 31+) or PhoneStateListener (26-30)
    private var lastOrientation = Configuration.ORIENTATION_UNDEFINED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel = examViewModel()

        // FLAG_SECURE blocks screenshots, screen recording and the recents thumbnail
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )

        lastOrientation = resources.configuration.orientation

        // Back is swallowed during the exam (it would otherwise close it); leaving via Home/Recents is detected by the tracker
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (viewModel.uiState.value !is UiState.InExam) {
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

        registerDetectors()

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

    private fun onCallState(state: Int) = viewModel.onSignal(
        if (state == TelephonyManager.CALL_STATE_RINGING) Signal.PhoneRinging
        else Signal.CallStateChanged(state == TelephonyManager.CALL_STATE_OFFHOOK)
    )

    private fun registerDetectors() {
        val main = Handler(Looper.getMainLooper())

        // ponytail: without READ_PHONE_STATE (asked once in MainActivity) a call shows up as APP_EXIT; grant makes it INCOMING_CALL
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            if (Build.VERSION.SDK_INT >= 31) {
                val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        onCallState(state)
                    }
                }
                tm?.registerTelephonyCallback(mainExecutor, cb)
                telephonyCallback = cb
            } else {
                @Suppress("DEPRECATION")
                val l = object : PhoneStateListener() {
                    @Deprecated("API 26-30 path")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        onCallState(state)
                    }
                }
                @Suppress("DEPRECATION")
                tm?.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
                telephonyCallback = l
            }
        }

        (getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.let { cm ->
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) = viewModel.onSignal(Signal.NetworkLost)
            }
            // handler on main: the tracker is not thread-safe
            cm.registerDefaultNetworkCallback(cb, main)
            netCallback = cb
        }

        batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = viewModel.onSignal(Signal.LowBattery)
        }.also {
            ContextCompat.registerReceiver(this, it, IntentFilter(Intent.ACTION_BATTERY_LOW), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Only during the exam: after submit or logout our own startActivity(MainActivity) also fires this hint,
        // and bouncing back here would relaunch ExamActivity -> MainActivity endlessly.
        if (viewModel.uiState.value !is UiState.InExam) return
        viewModel.onSignal(Signal.UserLeaveHint)

        // Keep / bring ExamActivity back to front immediately
        try {
            val intent = Intent(this, ExamActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            startActivity(intent)
        } catch (_: Exception) {}
    }

    override fun onResume() {
        super.onResume()
        viewModel.onScreenResume()
    }

    override fun onPause() {
        super.onPause()
        viewModel.onScreenPause()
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
        viewModel.onSignal(Signal.MultiWindow(isInMultiWindowMode))
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        viewModel.onSignal(Signal.Pip(isInPictureInPictureMode))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // also fires for screenLayout/smallestScreenSize; only a real orientation change is a rotation
        if (newConfig.orientation != lastOrientation) {
            lastOrientation = newConfig.orientation
            viewModel.onSignal(Signal.ConfigRotation)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        clipListener?.let { clipboardManager?.removePrimaryClipChangedListener(it) }
        netCallback?.let { (getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.unregisterNetworkCallback(it) }
        batteryReceiver?.let { unregisterReceiver(it) }
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        telephonyCallback?.let { t ->
            // SDK check first: TelephonyCallback does not exist below API 31
            if (Build.VERSION.SDK_INT >= 31) tm?.unregisterTelephonyCallback(t as TelephonyCallback)
            else @Suppress("DEPRECATION") tm?.listen(t as PhoneStateListener, PhoneStateListener.LISTEN_NONE)
        }
    }
}
