package id.sch.man3merangin.ujian.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import id.sch.man3merangin.ujian.data.crypto.Option
import id.sch.man3merangin.ujian.data.crypto.Question
import id.sch.man3merangin.ujian.data.crypto.QuestionType
import id.sch.man3merangin.ujian.ui.screens.QuestionScreen
import id.sch.man3merangin.ujian.ui.theme.UjianAppTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import ru.noties.jlatexmath.JLatexMathAndroid
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MathTextTest {
    @get:Rule val rule = createComposeRule()

    private fun show(text: String, option: String) {
        val q = Question(
            id = "q1", no = 1, text = text, type = QuestionType.SINGLE,
            options = listOf(Option("o1", option), Option("o2", "Biasa")), imageB64 = null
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

    @Test fun formulasInQuestionAndOptionAreRendered() {
        show("Luas \$\\frac{1}{2}at\$ cm", "\$x^2\$")
        rule.onNodeWithContentDescription("\\frac{1}{2}at", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithContentDescription("x^2", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun unparsableFormulaFallsBackToRawSource() {
        show("Rusak \$\\frac{\$ selesai", "A")
        rule.onNodeWithText("Rusak \$\\frac{\$ selesai").assertIsDisplayed()
    }

    @Test fun macroDefinitionIsNotRenderedButShownRaw() {
        show("M \$\\def\\a{\\a}\\a\$ x", "A")
        rule.onNodeWithText("M \$\\def\\a{\\a}\\a\$ x").assertIsDisplayed()
    }

    private fun bmp(tex: String) = renderFormula(tex, 40f, 0xFF000000.toInt(), budget = Long.MAX_VALUE)

    @Test fun everyEditorKeyRenders() {
        // what the web formula pad (web-guru/src/components/MathPad.tsx KEYS) produces, as MathLive writes it
        JLatexMathAndroid.init(RuntimeEnvironment.getApplication())
        val outputs = listOf(
            "\\frac23", "\\sqrt23", "\\sqrt[3]{2}3", "2^23", "2^3", "2_3", "\\left(2\\right)3", "2\\pi3",
            "2\\times3", "2\\div3", "2\\pm3", "2\\le3", "2\\ge3", "2\\ne3", "2^{\\circ}3", "\\int_3^4", "\\sum_{i=1}^{n}",
            // typed straight into the pad
            "2\\cdot3", "x^2+y", "a\\le b", "3.5", "45\\%", "\\left(x+1\\right)\\left(x-1\\right)", "\\sin\\left(30\\right)",
            "x\\ne2", "\\alpha", "\\int_0^1xdx", "\\mathrm{e}", "\\infty", "\\left\\lbrack x\\right\\rbrack", "\\left|x\\right|",
            "\\left\\lbrace1,2\\right\\rbrace", "\\log_{\\left(x\\right)}", "a\\to b", "1,2,\\ldots", "f^{\\prime}\\left(x\\right)",
            "\\frac{x}{y+1}", "\\sin^2x", "\\left\\lbrack0,1\\right)", "x=-b\\pm\\sqrt{\\left(b^2-4ac\\right)}", "n!", "a_{n}",
            "\\theta", "\\delta", "\\cos\\left(x\\right)", "1.000.000", "2:3",
        )
        for (s in outputs) assertNotNull(s, bmp(s))
    }

    @Test fun mathLiveShortFormsDrawLikeTheirBracedForms() {
        // MathLive drops braces around one-character arguments; the phone must read them the same way
        JLatexMathAndroid.init(RuntimeEnvironment.getApplication())
        for ((short, braced) in listOf(
            "\\frac23" to "\\frac{2}{3}", "\\sqrt23" to "\\sqrt{2}3", "2^23" to "2^{2}3", "2_3" to "2_{3}", "\\int_3^4" to "\\int_{3}^{4}",
        )) {
            assertTrue("$short vs $braced", bmp(short)!!.sameAs(bmp(braced)!!))
        }
        // the comparison really looks at pixels: same size, different drawing
        assertFalse(bmp("\\frac23")!!.sameAs(bmp("\\frac{3}{2}")!!))
    }

    @Test fun oversizedFormulaIsNotRasterised() {
        JLatexMathAndroid.init(RuntimeEnvironment.getApplication())
        assertNotNull(renderFormula("x^2", 40f, 0xFF000000.toInt(), budget = Long.MAX_VALUE))
        assertNull(renderFormula("\\hspace{20000pt}x", 40f, 0xFF000000.toInt(), budget = Long.MAX_VALUE))
        // the remaining per-text budget is checked before any bitmap is allocated
        assertNull(renderFormula("x^2", 40f, 0xFF000000.toInt(), budget = 10))
    }

    @Test fun formulaCountPerTextIsCapped() {
        show((1..31).joinToString(" ") { "\$x\$" }, "A")
        rule.onAllNodesWithContentDescription("x", useUnmergedTree = true).assertCountEquals(30)
    }

    @Test fun failedFormulasCountTowardsTheCap() {
        // 30 unparsable attempts use up the cap, so the valid one after them is not rendered
        show((1..30).joinToString(" ") { "\$\\frac{\$" } + " \$y\$", "A")
        rule.onAllNodesWithContentDescription("y", useUnmergedTree = true).assertCountEquals(0)
    }
}
