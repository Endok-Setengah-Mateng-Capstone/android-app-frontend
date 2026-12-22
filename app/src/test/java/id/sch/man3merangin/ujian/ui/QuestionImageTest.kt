package id.sch.man3merangin.ujian.ui

import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import id.sch.man3merangin.ujian.data.crypto.Option
import id.sch.man3merangin.ujian.data.crypto.Question
import id.sch.man3merangin.ujian.data.crypto.QuestionType
import id.sch.man3merangin.ujian.ui.screens.QuestionScreen
import id.sch.man3merangin.ujian.ui.theme.UjianAppTheme
import java.io.ByteArrayOutputStream
import java.util.Base64
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QuestionImageTest {
    @get:Rule val rule = createComposeRule()

    private fun pngB64(): String {
        val bmp = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        return Base64.getEncoder().encodeToString(out.toByteArray())
    }

    private fun show(imageB64: String?, options: Int = 4) {
        val q = Question(
            id = "q1", no = 1, text = "Perhatikan gambar berikut.", type = QuestionType.SINGLE,
            options = (1..options).map { Option("o$it", "Pilihan $it") }, imageB64 = imageB64
        )
        rule.setContent {
            UjianAppTheme {
                QuestionScreen(
                    examTitle = "UTS", questions = listOf(q), currentIndex = 0,
                    selectedAnswers = emptyMap(), doubtfulIndices = emptySet(), remainingMs = 600_000,
                    onOptionSelected = { _, _, _ -> }, onToggleDoubtful = {}, onNavigateIndex = {},
                    onRequestSubmit = {}
                )
            }
        }
    }

    @Test fun questionImageIsShown() {
        show(pngB64())
        rule.onNodeWithContentDescription("Gambar soal 1").assertIsDisplayed()
    }

    @Test fun brokenImageShowsMessageInsteadOfCrashing() {
        show("bukan-base64-gambar")
        rule.onNodeWithText("Gambar soal tidak dapat dimuat. Lapor ke pengawas.").assertIsDisplayed()
    }

    @Test fun questionWithoutImageShowsNoImage() {
        show(null)
        rule.onNodeWithText("Perhatikan gambar berikut.").assertIsDisplayed()
        rule.onNodeWithContentDescription("Gambar soal 1").assertDoesNotExist()
    }

    private fun zoom(percent: Int) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Perbesaran $percent%")

    @Test fun tappingTheImageOpensAViewerInsideTheExamWindow() {
        show(pngB64())
        rule.onNodeWithContentDescription("Gambar soal 1").performClick()
        rule.onNodeWithText("Tutup").assertIsDisplayed()
        rule.onNode(zoom(100)).assertIsDisplayed()
        // one root: the viewer is not a Dialog window, so the exam window keeps focus
        // (no NOTIFICATION_PANEL violation) and FLAG_SECURE still covers the image
        rule.onAllNodes(isRoot()).assertCountEquals(1)
        rule.onNodeWithText("Tutup").performClick()
        rule.onNodeWithText("Tutup").assertDoesNotExist()
    }

    @Test fun viewerZoomsWithButtonsAndPinch() {
        show(pngB64())
        rule.onNodeWithContentDescription("Gambar soal 1").performClick()
        rule.onNodeWithContentDescription("Perbesar").performClick()
        rule.onNode(zoom(150)).assertExists()
        rule.onNodeWithContentDescription("Perkecil").performClick()
        rule.onNode(zoom(100)).assertExists()
        rule.onNode(zoom(100)).performTouchInput {
            pinch(center - Offset(20f, 0f), center - Offset(200f, 0f), center + Offset(20f, 0f), center + Offset(200f, 0f))
        }
        rule.onNode(zoom(100)).assertDoesNotExist()
    }

    @Test fun sixthOptionIsLetteredF() {
        show(null, options = 6)
        rule.onNodeWithText("F").performScrollTo().assertIsDisplayed()
    }
}
