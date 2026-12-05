package net.seilent.funekit.kit.saver.mv

import android.graphics.Bitmap
import net.seilent.funekit.kit.saver.SaverGlyphs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToLong

private const val Q = 32
private const val D = 45
private const val TOP = 255
private const val ALPHA_SHIFT = 24
private const val TWO = 2

internal class MvHalo(val bitmap: Bitmap, val x: Int, val y: Int)

internal fun mvRing(a: IntArray, w: Int, h: Int, r0: Double, r1: Double): IntArray {
    val out = IntArray(a.size) { if (a[it] != 0) (TOP - a[it]) * Q / TOP else TOP }
    fun relax(i: Int, j: Int, c: Int) {
        val v = out[j] + c
        if (v < out[i]) out[i] = v
    }
    for (y in 0 until h) for (x in 0 until w) {
        val i = y * w + x
        if (x > 0) relax(i, i - 1, Q)
        if (y > 0) {
            relax(i, i - w, Q)
            if (x > 0) relax(i, i - w - 1, D)
            if (x + 1 < w) relax(i, i - w + 1, D)
        }
    }
    for (y in h - 1 downTo 0) for (x in w - 1 downTo 0) {
        val i = y * w + x
        if (x + 1 < w) relax(i, i + 1, Q)
        if (y + 1 < h) {
            relax(i, i + w, Q)
            if (x + 1 < w) relax(i, i + w + 1, D)
            if (x > 0) relax(i, i + w - 1, D)
        }
    }
    for (i in out.indices) {
        val d = out[i] / Q.toDouble()
        val v = if (d <= r0) TOP.toDouble() else if (d >= r1) 0.0 else TOP * (r1 - d) / (r1 - r0)
        out[i] = max(a[i].toLong(), v.roundToLong()).toInt()
    }
    return out
}

internal fun mvPut(a: IntArray, w: Int, h: Int, g: Bitmap, x0: Int, y0: Int) {
    val gw = g.width
    val gh = g.height
    if (gw <= 0 || gh <= 0) return
    val src = IntArray(gw * gh)
    g.getPixels(src, 0, gw, 0, 0, gw, gh)
    for (y in 0 until gh) for (x in 0 until gw) {
        val v = src[y * gw + x] ushr ALPHA_SHIFT
        val px = x0 + x
        val py = y0 + y
        if (v == 0 || px < 0 || py < 0 || px >= w || py >= h) continue
        val i = py * w + px
        if (v > a[i]) a[i] = v
    }
}

internal fun mvAlpha8(a: IntArray, w: Int, h: Int): Bitmap {
    for (i in a.indices) a[i] = a[i].coerceAtMost(TOP) shl ALPHA_SHIFT
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
    b.setPixels(a, 0, w, 0, 0, w, h)
    return b
}

internal fun mvSlotHalo(glyphs: SaverGlyphs, g: List<MvGlyph>, r0: Double, r1: Double): MvHalo? {
    if (g.isEmpty()) return null
    var ink = g[0].box
    for (q in g) ink = ink.unite(q.box)
    val pad = max(1, ceil(r1).toInt())
    val w = ink.x1 - ink.x0 + pad * TWO
    val h = ink.y1 - ink.y0 + pad * TWO
    val a = IntArray(w * h)
    for (q in g) {
        val r = glyphs.raster(q.face, q.px, q.gid, 0, 0, 0) ?: return null
        mvPut(a, w, h, r.bitmap, q.ox + r.x - ink.x0 + pad, q.oy + r.y - ink.y0 + pad)
    }
    return MvHalo(mvAlpha8(mvRing(a, w, h, r0, r1), w, h), ink.x0 - pad, ink.y0 - pad)
}
