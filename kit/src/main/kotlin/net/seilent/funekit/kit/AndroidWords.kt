package net.seilent.funekit.kit

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.isSpecified
import java.text.Bidi

private class PaintFace(val paint: Paint) : WordFace

private val WordFace.paint: Paint get() = (this as PaintFace).paint

private fun inkOf(p: Paint, s: String, start: Int, end: Int): RectF {
    val path = Path()
    p.getTextPath(s, start, end, 0f, 0f, path)
    return RectF().also { path.computeBounds(it, true) }
}

private fun inkOf(p: Paint, s: String): RectF = inkOf(p, s, 0, s.length)

private fun ltr(t: String): Boolean = !Bidi.requiresBidi(t.toCharArray(), 0, t.length) || Bidi(t, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight()

private fun RectF.rect(): Rect = Rect(left, top, right, bottom)

internal class AndroidWords : WordMetrics {
    override fun face(style: TextStyle, fonts: FontFamily.Resolver, d: Density): WordFace {
        val face = fonts.resolve(style.fontFamily, style.fontWeight ?: FontWeight.Normal, FontStyle.Normal, FontSynthesis.None).value as Typeface
        val size = with(d) { style.fontSize.toPx() }
        val track = if (style.letterSpacing.isSpecified) with(d) { style.letterSpacing.toPx() } else 0f
        return PaintFace(Paint().also {
            it.isAntiAlias = true
            it.isLinearText = true
            it.isSubpixelText = true
            it.typeface = face
            it.textSize = size
            it.letterSpacing = track / size
        })
    }

    override fun flat(f: WordFace): WordFace = PaintFace(Paint(f.paint).also { it.letterSpacing = 0f })

    override fun spaced(f: WordFace, letterSpacing: Float): WordFace = PaintFace(Paint(f.paint).also { it.letterSpacing = letterSpacing })

    override fun scaled(f: WordFace, em: Float): WordFace {
        val p = f.paint
        return PaintFace(Paint(p).also {
            it.textSize = p.textSize * em
            it.letterSpacing = p.letterSpacing * p.textSize / it.textSize
        })
    }

    override fun size(f: WordFace): Float = f.paint.textSize

    override fun letterSpacing(f: WordFace): Float = f.paint.letterSpacing

    override fun key(f: WordFace): Any = f.paint.typeface

    override fun ink(f: WordFace, s: String, start: Int, end: Int): Rect = inkOf(f.paint, s, start, end).rect()

    override fun markInk(f: WordFace, s: String, rtl: Boolean, mark: String): Rect {
        val p = f.paint
        if (rtl) return inkOf(p, RLM.toChar() + s).rect()
        if (ltr(s)) return inkOf(p, s).rect()
        val shift = inkOf(p, LRM.toChar() + mark).left - inkOf(p, mark).left
        return inkOf(p, LRM.toChar() + s).also { it.offset(-shift, 0f) }.rect()
    }

    override fun advance(f: WordFace, s: String, start: Int, end: Int, ctxStart: Int, ctxEnd: Int, rtl: Boolean, offset: Int): Float =
        f.paint.getRunAdvance(s, start, end, ctxStart, ctxEnd, rtl, offset)

    override fun measure(f: WordFace, s: String): Float = f.paint.measureText(s)
}
