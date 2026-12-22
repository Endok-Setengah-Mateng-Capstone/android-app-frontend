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

/** Renders one formula to a bitmap, or null when JLatexMath cannot parse it. */
private fun renderFormula(latex: String, sizePx: Float, argb: Int): Bitmap? = runCatching {
    val d = JLatexMathDrawable.builder(latex).textSize(sizePx).color(argb).build()
    val w = d.intrinsicWidth.coerceAtLeast(1)
    val h = d.intrinsicHeight.coerceAtLeast(1)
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
        val s = buildAnnotatedString {
            segments.forEachIndexed { n, seg ->
                when (seg) {
                    is MathSegment.T -> append(seg.text)
                    is MathSegment.M -> {
                        val bmp = renderFormula(seg.latex, sizePx, argb)
                        if (bmp == null) append("\$${seg.latex}\$") else {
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
