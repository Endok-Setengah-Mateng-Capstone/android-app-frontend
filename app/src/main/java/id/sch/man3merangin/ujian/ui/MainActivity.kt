package id.sch.man3merangin.ujian.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
}
