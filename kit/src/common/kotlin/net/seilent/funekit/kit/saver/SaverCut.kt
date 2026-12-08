package net.seilent.funekit.kit.saver

import kotlin.math.max
import kotlin.math.min

private const val BOX_OVER = 5
private const val BOX_UNDER = 4
private const val BOX_ROUND = 2
private const val BOX_FROM = 2
private const val AREA_UNDER = 20
private const val AREA_OVER = 23
private const val RED = 16
private const val CHANNEL = 8
private const val BYTE = 0xFF
private const val ALPHA_BITS = 24

internal enum class Cut { Tile, Area, BoxArea, BoxUp, BoxTurn }

internal fun cutForm(side: Int, w: Int, h: Int, angle: Int, slot: Boolean): Cut {
    val m = max(w, h)
    if (!slot || side < m) return Cut.Tile
    if (angle != 0) return if (BOX_UNDER * side >= BOX_OVER * w) Cut.BoxTurn else Cut.Tile
    if (side >= BOX_FROM * m) return Cut.BoxArea
    return if (AREA_UNDER * side >= AREA_OVER * m) Cut.Area else Cut.BoxUp
}

internal fun boxOf(form: Cut, w: Int, h: Int): Pair<Int, Int>? = when (form) {
    Cut.BoxArea -> (BOX_OVER * w + BOX_ROUND) / BOX_UNDER to (BOX_OVER * h + BOX_ROUND) / BOX_UNDER
    Cut.BoxUp -> (BOX_UNDER * w + BOX_ROUND) / BOX_OVER to (BOX_UNDER * h + BOX_ROUND) / BOX_OVER
    Cut.BoxTurn -> ((BOX_OVER * w + BOX_ROUND) / BOX_UNDER).let { it to it }
    else -> null
}

private class Taps(out: Int, src: Int) {
    val j0 = IntArray(out)
    val count = IntArray(out)
    val at = IntArray(out)
    val sum = LongArray(out)
    val wt = LongArray(out + src)
}

private fun taps(nOut: Int, nSrc: Int, len: Int, s: Long): Taps {
    val t = Taps(nOut, nSrc)
    var k = 0
    for (i in 0 until nOut) {
        t.at[i] = k
        val a = max(i.toLong() shl BITS, s)
        val b = min((i + 1).toLong() shl BITS, s + (len.toLong() shl BITS))
        if (b <= a) continue
        val sa = (a - s) * nSrc / len
        val sb = (b - s) * nSrc / len
        t.j0[i] = (sa shr BITS).toInt()
        val j1 = min((sb - 1) shr BITS, (nSrc - 1).toLong()).toInt()
        for (j in t.j0[i]..j1) {
            val v = max(min(sb, (j + 1).toLong() shl BITS) - max(sa, j.toLong() shl BITS), 0L)
            t.wt[k++] = v
            t.sum[i] += v
        }
        t.count[i] = k - t.at[i]
    }
    return t
}

private fun part(at: Long, lo: Long, hi: Long): Long = (min(at + ONE, hi) - max(at, lo)).coerceIn(0L, ONE)

internal fun areaInto(src: IntArray, sw: Int, sh: Int, w: Int, h: Int, sx: Int, sy: Int, out: (Int, IntArray) -> Unit) {
    if (sw <= 0 || sh <= 0 || w <= 0 || h <= 0) return
    val ow = w + (if (sx != 0) 1 else 0)
    val oh = h + (if (sy != 0) 1 else 0)
    val shifted = sx != 0 || sy != 0
    val tx = taps(ow, sw, w, sx.toLong())
    val ty = taps(oh, sh, h, sy.toLong())
    val rowR = LongArray(ow)
    val rowG = LongArray(ow)
    val rowB = LongArray(ow)
    val accR = LongArray(ow)
    val accG = LongArray(ow)
    val accB = LongArray(ow)
    val line = IntArray(ow)
    var have = -1
    for (y in 0 until oh) {
        accR.fill(0L)
        accG.fill(0L)
        accB.fill(0L)
        line.fill(0)
        for (k in 0 until ty.count[y]) {
            val j = ty.j0[y] + k
            if (j != have) {
                val base = j * sw
                for (x in 0 until ow) {
                    var r = 0L
                    var g = 0L
                    var b = 0L
                    val at = tx.at[x]
                    val from = base + tx.j0[x]
                    for (i in 0 until tx.count[x]) {
                        val p = src[from + i]
                        val v = tx.wt[at + i]
                        r += (p shr RED and BYTE) * v
                        g += (p shr CHANNEL and BYTE) * v
                        b += (p and BYTE) * v
                    }
                    rowR[x] = r
                    rowG[x] = g
                    rowB[x] = b
                }
                have = j
            }
            val v = ty.wt[ty.at[y] + k]
            for (x in 0 until ow) {
                accR[x] += rowR[x] * v
                accG[x] += rowG[x] * v
                accB[x] += rowB[x] * v
            }
        }
        for (x in 0 until ow) {
            val den = tx.sum[x] * ty.sum[y]
            if (den == 0L) continue
            var a = TOP_ALPHA
            if (shifted) {
                val c = part(x.toLong() shl BITS, sx.toLong(), sx + (w.toLong() shl BITS)) *
                    part(y.toLong() shl BITS, sy.toLong(), sy + (h.toLong() shl BITS)) shr BITS
                a = min(TOP_ALPHA.toLong(), (c * TOP_ALPHA + HALF) shr BITS).toInt()
                if (a == 0) continue
            }
            val half = den shr 1
            val r = ((accR[x] + half) / den).toInt()
            val g = ((accG[x] + half) / den).toInt()
            val b = ((accB[x] + half) / den).toInt()
            line[x] = (a shl ALPHA_BITS) or (r shl RED) or (g shl CHANNEL) or b
        }
        out(y, line)
    }
}
