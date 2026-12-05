package net.seilent.funekit.kit.saver.mv

import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import net.seilent.funekit.fx
import net.seilent.funekit.fxMul
import net.seilent.funekit.fxProgress
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.saver.A256
import net.seilent.funekit.kit.saver.ONE
import net.seilent.funekit.kit.saver.TOP_ALPHA
import net.seilent.funekit.kit.saver.easeOut
import net.seilent.funekit.kit.saver.ms
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val A_BITS = 8

private val smallFade = max(1L, mvSmallInMs)
private val wakeMs = ms(fx(Tok.motion_npWake)).toLong()
private val full = A256.toInt()

internal class MvPaints {
    val glyph = Paint().also {
        it.isAntiAlias = true
        it.color = Color(Tok.color_mvWhite).toArgb()
    }
    val order = IntArray(MV_SLOTS)
    val ground = Paint(Paint.FILTER_BITMAP_FLAG)
    val rest = Paint(Paint.FILTER_BITMAP_FLAG)
    val matrix = Matrix()
    val pose = MvPose()
    val expo = MvExpo()
    private val cm = ColorMatrix()
    private val values = FloatArray(cm.array.size)
    private var gain = full
    private var lift = 0

    fun expose(g: Int, l: Int) {
        if (g == gain && l == lift) return
        gain = g
        lift = l
        if (g == full && l == 0) {
            ground.colorFilter = null
            return
        }
        val k = g / A256.toFloat()
        values.fill(0f)
        for (c in 0 until RGB) {
            values[c * ROW + c] = k
            values[c * ROW + RGB + 1] = l.toFloat()
        }
        values[RGB * ROW + RGB] = 1f
        cm.set(values)
        ground.colorFilter = ColorMatrixColorFilter(cm)
    }
}

private const val RGB = 3
private const val ROW = 5

private fun Paint.drawGround(nc: android.graphics.Canvas, g: Bitmap, ps: MvPose, f: MvFrame, m: Matrix, a: Int) {
    mvMatrix(ps, f, m)
    m.preScale(f.h / g.width.toFloat(), f.h / g.height.toFloat())
    alpha = min(a, TOP_ALPHA)
    nc.drawBitmap(g, m, this)
}

private fun groundOps(nc: android.graphics.Canvas, mv: SaverMv, now: Long, pos: Long, fade: Int) {
    val g = mv.ground ?: return
    if (mv.cardUp(now, pos)) return
    val paints = mv.paints
    val f = mv.frame
    var a = mv.groundA(now)
    mv.expoAt(now, fade, paints.expo)
    paints.expose(paints.expo.gain, paints.expo.lift)
    val mix = mv.lastMix
    val on = if (mix > 0) mix * a shr A_BITS else 0
    if (mix > 0 && a < full) a = a * (full - mix) / max(1, full - on)
    if (mix >= 0) paints.pose.set(mv.oldPose) else mv.pose(now, paints.pose)
    paints.ground.drawGround(nc, g, paints.pose, f, paints.matrix, a)
    if (mix <= 0) return
    if (mv.froze) paints.pose.set(mv.nextPose) else mv.pose(now, paints.pose)
    paints.ground.drawGround(nc, g, paints.pose, f, paints.matrix, on)
}

fun DrawScope.saverMvRest(mv: SaverMv, now: Long) {
    val f = mv.frame
    drawRect(Ink.bg, Offset(f.x.toFloat(), f.y.toFloat()), Size(f.w.toFloat(), f.h.toFloat()))
    val g = mv.ground ?: return
    if (mv.restAt < 0) return
    val k = if (wakeMs > 0) easeOut((now - mv.restAt).coerceIn(0L, wakeMs) * ONE / wakeMs) else ONE
    val paints = mv.paints
    mv.camera.eased(mv.restFrom, k, paints.pose)
    drawIntoCanvas { c -> paints.rest.drawGround(c.nativeCanvas, g, paints.pose, f, paints.matrix, mv.groundA(now)) }
}

private fun old(mv: SaverMv, s: MvSlot): Boolean = s.leave >= 0 || s.plan !== mv.plan

private fun before(mv: SaverMv, x: MvSlot, y: MvSlot): Boolean = if (old(mv, x) != old(mv, y)) old(mv, x) else x.phrase < y.phrase

fun DrawScope.saverMv(mv: SaverMv, now: Long, a: Int = A256.toInt(), shown: Float = 1f) {
    val f = mv.frame
    drawRect(Ink.bg, Offset(f.x.toFloat(), f.y.toFloat()), Size(f.w.toFloat(), f.h.toFloat()), a / A256.toFloat())
    if (!mv.on || a <= 0) return
    val pos = mv.position(now)
    val fade = (shown * full).roundToInt()
    drawIntoCanvas { c -> groundOps(c.nativeCanvas, mv, now, pos, fade) }
    val pl = mv.plan
    if (fade < full && pl != null) {
        val card = mv.open(pl, pos, mv.cardIn(now), mv.cardOn(now))
        if (card > 0) {
            drawRect(Ink.white, Offset(f.x.toFloat(), f.y.toFloat()), Size(f.w.toFloat(), f.h.toFloat()), card / A256.toFloat())
            return
        }
    }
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
    val flash = if (pl != null) mv.open(pl, pos, mv.cardIn(now), mv.cardOn(now)) else 0
    if (flash > 0) drawRect(Ink.white, Offset(f.x.toFloat(), f.y.toFloat()), Size(f.w.toFloat(), f.h.toFloat()), flash / A256.toFloat())
}
