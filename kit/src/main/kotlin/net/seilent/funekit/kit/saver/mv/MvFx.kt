package net.seilent.funekit.kit.saver.mv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import net.seilent.funekit.fx
import net.seilent.funekit.fxInt
import net.seilent.funekit.fxMul
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.motion.Curves
import net.seilent.funekit.kit.saver.A256
import net.seilent.funekit.kit.saver.BITS
import net.seilent.funekit.kit.saver.Mt19937
import net.seilent.funekit.kit.saver.ONE
import net.seilent.funekit.kit.saver.alpha256
import net.seilent.funekit.kit.saver.ms
import net.seilent.funekit.kit.saver.rnd
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val FX_DIV = 4
private const val GRAIN_DIV = 2
private const val SEED = 0x6d76
private const val BYTE_TOP = 255
private const val TWO = 2
private const val THREE = 3.0
private const val MID = 0.5
private const val TURN = 360
private const val QUARTER = 90
private const val O1 = 7919L
private const val O2 = 104729L
private const val O2_ADD = 31L
private const val A_BITS = 8
private const val U32 = 0xFFFFFFFFL

private val full = A256.toInt()
private val vignetteXA = alpha256(fx(Tok.mvVignetteXA)) / A256.toDouble()
private val vignetteYA = alpha256(fx(Tok.mvVignetteYA)) / A256.toDouble()
private val vignetteX = fx(Tok.mvVignetteX) / (1L shl BITS).toDouble()
private val vignetteY = fx(Tok.mvVignetteY) / (1L shl BITS).toDouble()
private val grainEvery = max(1L, fx(Tok.mvGrainEvery) shr BITS)
private val grainLo = min(BYTE_TOP, alpha256(fx(Tok.mvGrainLo)))
private val leakMs = max(1L, ms(fx(Tok.motion_mvLeak)).toLong())
private val grainStepMs = max(1L, ms(fx(Tok.motion_mvGrainStep)).toLong())
private val leakA = alpha256(fx(Tok.mvLeakA))
private val grainA = alpha256(fx(Tok.mvGrainA))

private fun rampAt(d: Double, band: Double): Double {
    val t = (1.0 - d / max(band, 1.0)).coerceIn(0.0, 1.0)
    return t * t * (THREE - TWO * t)
}

internal fun mvEdge(x: Double, y: Double, w: Double, h: Double): Double {
    val ex = vignetteXA * rampAt(min(x, w - x), w * vignetteX)
    val ey = vignetteYA * rampAt(min(y, h - y), h * vignetteY)
    return 1 - (1 - ex) * (1 - ey)
}

private inline fun mask(w: Int, h: Int, at: (Int, Int) -> Int): Bitmap {
    val px = IntArray(w * h)
    for (y in 0 until h) for (x in 0 until w) px[y * w + x] = at(x, y)
    return mvAlpha8(px, w, h)
}

private fun sinDeg(deg: Long): Long {
    val q = fxInt(QUARTER)
    val turn = fxInt(TURN)
    var d = deg % turn
    if (d < 0) d += turn
    val neg = d >= TWO * q
    if (neg) d -= TWO * q
    if (d > q) d = TWO * q - d
    val v = Curves.sine.fx(d * ONE / q)
    return if (neg) -v else v
}

internal class MvFx(private val f: MvFrame) {
    val ew = (f.w + FX_DIV - 1) / FX_DIV
    val eh = (f.h + FX_DIV - 1) / FX_DIV
    val lw = (rnd(fxMul(fx(Tok.mvLeakW), fxInt(f.w))) + FX_DIV - 1) / FX_DIV
    val lh = (rnd(fxMul(fx(Tok.mvLeakH), fxInt(f.h))) + FX_DIV - 1) / FX_DIV
    private val band = rnd(fxMul(fx(Tok.mvVignetteY), fxInt(f.h)))
    val gw = (f.w + GRAIN_DIV - 1) / GRAIN_DIV
    val gh = TWO * ((band + GRAIN_DIV - 1) / GRAIN_DIV)
    private val leakX = rnd(fxMul(fx(Tok.mvLeakX), fxInt(f.w)))
    private val swing = fxMul(fx(Tok.mvLeakSwing), fxInt(f.w))
    private val leakY = -(fxMul(fx(Tok.mvLeakY), fxInt(lh * FX_DIV)) shr BITS).toInt()
    private val bx = (rnd(fxMul(fx(Tok.mvVignetteX), fxInt(f.w))) + FX_DIV - 1) / FX_DIV
    private val by = (rnd(fxMul(fx(Tok.mvVignetteY), fxInt(f.h))) + FX_DIV - 1) / FX_DIV
    var edge: Bitmap? = null
        private set
    var leak: Bitmap? = null
        private set
    var grain: Bitmap? = null
        private set

    @Volatile
    var done = false
        private set
    private val src = Rect()
    private val dst = Rect()
    private val paint = Paint().also { it.isFilterBitmap = false }

    fun build() {
        edge = mask(ew, eh) { x, y -> (mvEdge(x + MID, y + MID, ew.toDouble(), eh.toDouble()) * BYTE_TOP).roundToInt() }
        leak = mask(lw, lh) { x, y ->
            val dx = (x + MID) / lw * TWO - 1
            val dy = (y + MID) / lh * TWO - 1
            val r = sqrt(dx * dx + dy * dy)
            if (r < 1) ((1 - r) * (1 - r) * BYTE_TOP).roundToInt() else 0
        }
        val rng = Mt19937().also { it.seed(SEED) }
        grain = mask(gw, gh) { _, _ -> if (rng.next() % grainEvery == 0L) (grainLo + rng.next() % (full - grainLo)).toInt() else 0 }
        done = true
    }

    private fun quad(nc: Canvas, b: Bitmap, x0: Int, y0: Int, x1: Int, y1: Int, x: Int, y: Int, s: Int, rgb: Int, a: Int) {
        if (a <= 0 || x1 <= x0 || y1 <= y0) return
        src.set(x0, y0, x1, y1)
        dst.set(f.x + x + x0 * s, f.y + y + y0 * s, f.x + x + x1 * s, f.y + y + y1 * s)
        paint.color = rgb
        paint.alpha = min(a, BYTE_TOP)
        nc.drawBitmap(b, src, dst, paint)
    }

    fun ops(nc: Canvas, pos: Long, a: Int, white: Int, black: Int) {
        if (!done || a <= 0) return
        val e = edge
        val l = leak
        val g = grain
        if (e == null || l == null || g == null) return
        val deg = (pos % leakMs) * TURN * ONE / leakMs
        val lx = leakX + rnd(fxMul(swing, sinDeg(deg))) - lw * FX_DIV / TWO
        quad(nc, l, 0, 0, lw, lh, lx, leakY, FX_DIV, white, leakA * a shr A_BITS)
        quad(nc, e, 0, 0, ew, by, 0, 0, FX_DIV, black, a)
        quad(nc, e, 0, eh - by, ew, eh, 0, 0, FX_DIV, black, a)
        quad(nc, e, 0, by, bx, eh - by, 0, 0, FX_DIV, black, a)
        quad(nc, e, ew - bx, by, ew, eh - by, 0, 0, FX_DIV, black, a)
        val half = gh / TWO
        val ga = grainA * a shr A_BITS
        val step = pos / grainStepMs
        val o1 = ((step * O1) and U32) % (half + 1)
        val o2 = ((step * O2 + O2_ADD) and U32) % (half + 1)
        quad(nc, g, 0, o1.toInt(), gw, o1.toInt() + half, 0, -o1.toInt() * GRAIN_DIV, GRAIN_DIV, white, ga)
        quad(nc, g, 0, o2.toInt(), gw, o2.toInt() + half, 0, f.h - (half + o2.toInt()) * GRAIN_DIV, GRAIN_DIV, white, ga)
    }

    fun drop() {
        edge = null
        leak = null
        grain = null
    }
}
