package id.sch.man3merangin.ujian.ui

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import id.sch.man3merangin.ujian.UjianApplication
import id.sch.man3merangin.ujian.ui.theme.UjianAppTheme

/** One ViewModel per process (owned by the Application) so MainActivity and ExamActivity share the flow state. */
internal fun ComponentActivity.examViewModel(): ExamViewModel =
    ViewModelProvider(application as UjianApplication)[ExamViewModel::class.java]

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val viewModel = examViewModel()
        askPhoneStateOnce()

        setContent {
            UjianAppTheme {
                val state by viewModel.uiState.collectAsState()
                val inExam = state is UiState.InExam || state is UiState.Submitted
                LaunchedEffect(inExam) {
                    if (inExam) {
                        startActivity(Intent(this@MainActivity, ExamActivity::class.java))
                        finish()
                    }
                }
                ExamApp(viewModel)
            }
        }
    }

    /** READ_PHONE_STATE lets ExamActivity tell a phone call from leaving the app; asked once, before any exam. */
    private fun askPhoneStateOnce() {
        val prefs = getSharedPreferences("permissions", MODE_PRIVATE)
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED ||
            prefs.getBoolean("phoneStateAsked", false)
        ) return
        // marked asked only once the student answers, so a dialog killed midway is shown again
        val asked = { prefs.edit().putBoolean("phoneStateAsked", true).apply() }
        val request = registerForActivityResult(ActivityResultContracts.RequestPermission()) { asked() }
        AlertDialog.Builder(this)
            .setTitle("Izin status telepon")
            .setMessage("Izin ini dipakai agar panggilan telepon masuk tidak dicatat sebagai keluar dari aplikasi ujian. Isi telepon tidak dibaca.")
            .setPositiveButton("Lanjut") { _, _ -> request.launch(Manifest.permission.READ_PHONE_STATE) }
            .setNegativeButton("Lewati") { _, _ -> asked() }
            .show()
    }
}
