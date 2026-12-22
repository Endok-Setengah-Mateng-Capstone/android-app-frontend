package id.sch.man3merangin.ujian.ui

import id.sch.man3merangin.ujian.ui.MathSegment.M
import id.sch.man3merangin.ujian.ui.MathSegment.T
import org.junit.Assert.assertEquals
import org.junit.Test

class MathSegmentsTest {
    @Test fun plain() = assertEquals(listOf(T("Tanpa rumus")), mathSegments("Tanpa rumus"))

    @Test fun inlineFormula() = assertEquals(
        listOf(T("Luas "), M("\\frac{1}{2}at"), T(" cm")), mathSegments("Luas \$\\frac{1}{2}at\$ cm")
    )

    @Test fun escapedDollarIsLiteral() = assertEquals(listOf(T("Harga \$5")), mathSegments("Harga \\\$5"))

    @Test fun unclosedDollarIsLiteral() = assertEquals(listOf(T("a \$b")), mathSegments("a \$b"))

    @Test fun emptyFormulaIsLiteral() = assertEquals(listOf(T("\$\$")), mathSegments("\$\$"))

    @Test fun adjacentFormulas() = assertEquals(listOf(M("x^2"), M("y")), mathSegments("\$x^2\$\$y\$"))

    @Test fun escapedDollarInsideFormulaKept() = assertEquals(listOf(M("a\\\$b")), mathSegments("\$a\\\$b\$"))

    @Test fun empty() = assertEquals(emptyList<MathSegment>(), mathSegments(""))

    @Test fun formulaGuard() {
        for (ok in listOf("\\frac{1}{2} + \\sqrt{x}", "2*3", "a * -1", "x^{*}", "\\left(x\\right)", "\\begin{array}{cc}1&2\\end{array}", "50\\%")) {
            assertEquals(ok, true, formulaAllowed(ok))
        }
        for (bad in listOf("\\def\\a{x}", "\\newcommand{\\b}{x}", "\\renewcommand\\c{x}", "\\let\\a\\b", "\\jlmText{x}", "\\DeclareMathOperator{\\f}{f}", "\\romannumeral 5000", "\\begin{array}{*{1000}{c}}x\\end{array}", "\\begin{array}{*{+1000}{c}}x\\end{array}", "\\begin{array}{*9{*9{c}}}x\\end{array}", "\\begin {tabular}{*{99}{l}}x\\end{tabular}", "\\makeatletter\\array@@env{*{1000}{c}}{x}", "\\makeatletter\\array@env{*{1000}{c}}{x}", "\\@x", "\\begin{array}{*%\n{1000}{c}}x\\end{array}", "\\begin%\n{array}{*{1000}{c}}x\\end{array}", "\\multicolumn{1000}{c}{x}", "\\hdotsfor{1000}", "\\begin{array}{c}a\\\\%\n\\end{array}","\\multirow{1000}{*}{x}", "x".repeat(301))) {
            assertEquals(bad, false, formulaAllowed(bad))
        }
    }
}
