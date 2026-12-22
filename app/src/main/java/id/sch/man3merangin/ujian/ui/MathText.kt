package id.sch.man3merangin.ujian.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import ru.noties.jlatexmath.JLatexMathDrawable
import ru.noties.jlatexmath.JLatexMathAndroid

sealed interface MathSegment {
    data class T(val text: String) : MathSegment
    data class M(val latex: String) : MathSegment
}

/**
 * Splits text into plain and inline-LaTeX segments. `\$` outside a formula is a literal `$`;
 * a `$` without a closing `$` (or `$$`) is literal. Formula bodies are kept verbatim.
 */
fun mathSegments(text: String): List<MathSegment> {
    val out = mutableListOf<MathSegment>()
    val buf = StringBuilder()
    fun flush() { if (buf.isNotEmpty()) { out += MathSegment.T(buf.toString()); buf.clear() } }
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '\\' && text.getOrNull(i + 1) == '$') { buf.append('$'); i += 2; continue }
        if (c == '$') {
            var j = i + 1
            while (j < text.length && !(text[j] == '$' && text[j - 1] != '\\')) j++
            if (j < text.length && j > i + 1) {
                flush(); out += MathSegment.M(text.substring(i + 1, j)); i = j + 1; continue
            }
        }
        buf.append(c); i++
    }
    flush()
    return out
}

private var mathReady = false

private const val MAX_LATEX = 300
private const val MAX_SIDE_PX = 2048
private const val MAX_PIXELS = 2_000_000L
/** Per text block (question or option): later formulas are shown raw once either cap is hit. */
private const val MAX_FORMULAS = 30
private const val MAX_TOTAL_PIXELS = 3_000_000L
/**
 * Macro definitions can recurse forever, \romannumeral and array column repetition (`*{n}`, `*9{`,
 * `*{+n}`) blow up from a short source, JLatexMath's own \jlm* commands are not maths, and internal
 * `@` commands (\makeatletter, \array@env) would reach arrays without \begin{array}. Count-taking
 * commands (\multicolumn, \multirow, \hdotsfor) are refused, and so is an unescaped `%`: a comment
 * would hide the rest of the line from these checks but not from the parser (`\%` stays allowed,
 * `\\%` is a line break then a comment). In an
 * array or tabular, any `*` followed by a brace, digit or sign is refused; elsewhere `*` is plain
 * multiplication (`2*3`).
 * ponytail: denylist, not an allowlist of maths commands; switch if teachers find a new way in.
 */
private val FORBIDDEN = Regex(
    """\\(def|edef|gdef|xdef|let|newcommand|renewcommand|providecommand|newenvironment|renewenvironment|DeclareMathOperator|romannumeral|makeatletter|makeatother|multicolumn|multirow|hdotsfor|jlm[A-Za-z]*)(?![A-Za-z])|\\[A-Za-z]*@|(?<!\\)(\\\\)*%"""
)
private val COLUMN_ENV = Regex("""\\begin\s*\{\s*(array|tabular)""")
private val REPEAT = Regex("""\*\s*[{\d+\-]""")

/**
 * Formulas come from teachers but run on every student's phone during the exam: a broken or
 * hostile one must not hang or exhaust it. Rejected formulas are shown as their raw source.
 */
internal fun formulaAllowed(latex: String): Boolean =
    latex.length <= MAX_LATEX && !FORBIDDEN.containsMatchIn(latex) &&
        !(COLUMN_ENV.containsMatchIn(latex) && REPEAT.containsMatchIn(latex))

/**
 * Renders one formula to a bitmap, or null when it is rejected, unparsable, too big, or bigger than
 * [budget] pixels (checked before the bitmap is allocated).
 */
// ponytail: rendered on the main thread inside remember with no parse timeout; the length cap and
// denylist bound the parse, the pixel caps bound memory. Move to produceState + Dispatchers.Default
// (and a watchdog) if formula rendering ever stalls the screen.
internal fun renderFormula(latex: String, sizePx: Float, argb: Int, budget: Long): Bitmap? = runCatching {
    if (!formulaAllowed(latex)) return null
    val d = JLatexMathDrawable.builder(latex).textSize(sizePx).color(argb).build()
    val w = d.intrinsicWidth.coerceAtLeast(1)
    val h = d.intrinsicHeight.coerceAtLeast(1)
    val px = w.toLong() * h
    if (w > MAX_SIDE_PX || h > MAX_SIDE_PX || px > MAX_PIXELS || px > budget) return null
    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
        d.setBounds(0, 0, w, h)
        d.draw(Canvas(it))
    }
}.getOrNull()

@Composable
fun MathText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val segments = remember(text) { mathSegments(text) }
    if (segments.none { it is MathSegment.M }) {
        Text(text = text, style = style, color = color, modifier = modifier)
        return
    }
    val context = LocalContext.current
    val density = LocalDensity.current
    val fontSize = if (style.fontSize == TextUnit.Unspecified) 16.sp else style.fontSize
    val argb = color.toArgb()
    // ponytail: formulas wider than the screen are not scaled down, wrap in a horizontal scroll or scale the bitmap if teachers write very long formulas.
    val (annotated, inline) = remember(text, fontSize, argb) {
        if (!mathReady) { JLatexMathAndroid.init(context.applicationContext); mathReady = true }
        val sizePx = with(density) { fontSize.toPx() }
        val content = mutableMapOf<String, InlineTextContent>()
        var pixels = 0L
        var attempts = 0 // failed and rejected formulas count too: each one may cost a parse
        val s = buildAnnotatedString {
            segments.forEachIndexed { n, seg ->
                when (seg) {
                    is MathSegment.T -> append(seg.text)
                    is MathSegment.M -> {
                        val bmp = if (attempts++ < MAX_FORMULAS) {
                            renderFormula(seg.latex, sizePx, argb, budget = MAX_TOTAL_PIXELS - pixels)
                        } else null
                        if (bmp == null) append("\$${seg.latex}\$") else {
                            pixels += bmp.width.toLong() * bmp.height
                            val id = "m$n"
                            appendInlineContent(id, "\$${seg.latex}\$")
                            content[id] = InlineTextContent(
                                Placeholder(
                                    with(density) { bmp.width.toSp() }, with(density) { bmp.height.toSp() },
                                    PlaceholderVerticalAlign.TextCenter
                                )
                            ) { Image(bmp.asImageBitmap(), contentDescription = seg.latex) }
                        }
                    }
                }
            }
        }
        s to content
    }
    Text(text = annotated, inlineContent = inline, style = style, color = color, modifier = modifier)
}
