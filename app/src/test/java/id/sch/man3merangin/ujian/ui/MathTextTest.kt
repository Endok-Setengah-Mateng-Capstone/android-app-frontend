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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test fun everyEditorToolbarSnippetRenders() {
        // keep in step with SNIPPETS in web-guru/src/pages/Questions.tsx
        JLatexMathAndroid.init(RuntimeEnvironment.getApplication())
        val snippets = listOf(
            "\\frac{a}{b}", "\\sqrt{x}", "x^{2}", "x_{1}", "\\pi", "\\times", "\\div", "\\pm",
            "\\le", "\\ge", "\\ne", "^{\\circ}", "\\int_{a}^{b}", "\\sum_{i=1}^{n}",
        )
        for (s in snippets) assertNotNull(s, renderFormula(s, 40f, 0xFF000000.toInt(), budget = Long.MAX_VALUE))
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
