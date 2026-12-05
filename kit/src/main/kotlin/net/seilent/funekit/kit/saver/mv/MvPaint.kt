package net.seilent.funekit.kit.saver.mv

import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import net.seilent.funekit.fxMul
import net.seilent.funekit.fxProgress
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.saver.A256
import net.seilent.funekit.kit.saver.TOP_ALPHA
import net.seilent.funekit.kit.saver.easeOut
import kotlin.math.max
import kotlin.math.min

private const val A_BITS = 8

private val smallFade = max(1L, mvSmallInMs)

internal class MvPaints {
    val glyph = Paint().also {
        it.isAntiAlias = true
        it.color = Color(Tok.color_mvWhite).toArgb()
    }
    val order = IntArray(MV_SLOTS)
}

private fun old(mv: SaverMv, s: MvSlot): Boolean = s.leave >= 0 || s.plan !== mv.plan

private fun before(mv: SaverMv, x: MvSlot, y: MvSlot): Boolean = if (old(mv, x) != old(mv, y)) old(mv, x) else x.phrase < y.phrase

fun DrawScope.saverMv(mv: SaverMv, now: Long, a: Int = A256.toInt()) {
    val f = mv.frame
    drawRect(Ink.bg, Offset(f.x.toFloat(), f.y.toFloat()), Size(f.w.toFloat(), f.h.toFloat()), a / A256.toFloat())
    if (!mv.on || a <= 0) return
    val pos = mv.position(now)
    if (pos < 0) return
    val paints = mv.paints
    val order = paints.order
    val slots = mv.slots
    for (k in order.indices) {
        var j = k
        while (j > 0 && before(mv, slots[k], slots[order[j - 1]])) {
            order[j] = order[j - 1]
            j--
        }
        order[j] = k
    }
    drawIntoCanvas { c ->
        val nc = c.nativeCanvas
        for (k in order) {
            val s = slots[k]
            val sp = s.plan ?: continue
            if (s.phrase < 0 || s.phrase >= sp.lines.size || s.g.isEmpty()) continue
            val l = sp.lines[s.phrase]
            var off = mvOffIn(sp, s.phrase) + s.lag
            var p = pos
            if (s.leave >= 0) {
                val at = l.ms + s.lag + s.cutE
                off = min(off, at)
                p = at + (now - s.leave)
            }
            val e = p - l.ms - s.lag
            if (p < l.ms + s.lag || p >= off + mvOutMs) continue
            val q = if (p >= off) fxProgress(p - off, mvOutMs) else 0L
            var la = ((A256 - fxMul(A256, fxMul(q, q))) * a shr A_BITS).toInt()
            val small = s.kind == MvKind.Small
            if (small) la = (la * min(e, smallFade) / smallFade).toInt()
            val going = q > 0
            val left = max(off - l.ms - s.lag, e - max(0L, p - off))
            for (i in s.g.indices) {
                val g = s.g[i]
                val t0 = (if (going) left else e) - g.at
                val ga = when {
                    small || t0 >= mvWordFadeMs -> la
                    !going && t0 < 0 -> 0
                    else -> fxMul(la.toLong(), easeOut(fxProgress(t0, mvWordFadeMs))).toInt()
                }
                if (ga <= 0) continue
                val r = mv.glyphs.raster(g.face, g.px, g.gid, 0, 0, 0) ?: continue
                paints.glyph.alpha = min(ga, TOP_ALPHA)
                nc.drawBitmap(r.bitmap, (f.x + s.x + g.ox + r.x).toFloat(), (f.y + s.y + g.oy + r.y).toFloat(), paints.glyph)
            }
        }
    }
}
