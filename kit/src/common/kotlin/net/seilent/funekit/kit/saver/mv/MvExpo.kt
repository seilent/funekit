package net.seilent.funekit.kit.saver.mv

import net.seilent.funekit.fx
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.saver.A256
import net.seilent.funekit.kit.saver.ms
import net.seilent.funekit.kit.saver.rnd
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val TWO = 2L
private const val NEWEST = 8
private const val ENTRY = 0
private const val GAP = 1
private const val CUT = 2
private const val GAP_END = 3

private val full = A256.toInt()

private class ExpoKey(at: Float, gain: Float, lift: Float) {
    val at = ms(fx(at)).toLong()
    val gain = (fx(gain) / A256.toDouble()).roundToInt()
    val lift = rnd(fx(lift))
}

private val expoE = arrayOf(
    ExpoKey(Tok.motion_mvExpoE1, Tok.mvExpoE1G, Tok.mvExpoE1L),
    ExpoKey(Tok.motion_mvExpoE2, Tok.mvExpoE2G, Tok.mvExpoE2L),
    ExpoKey(Tok.motion_mvExpoE3, Tok.mvExpoE3G, Tok.mvExpoE3L),
    ExpoKey(Tok.motion_mvExpoE4, Tok.mvExpoE4G, Tok.mvExpoE4L),
    ExpoKey(Tok.motion_mvExpoE5, Tok.mvExpoE5G, Tok.mvExpoE5L),
    ExpoKey(Tok.motion_mvExpoE6, Tok.mvExpoE6G, Tok.mvExpoE6L),
    ExpoKey(Tok.motion_mvExpoE7, Tok.mvExpoE7G, Tok.mvExpoE7L),
    ExpoKey(Tok.motion_mvExpoE8, Tok.mvExpoE8G, Tok.mvExpoE8L),
    ExpoKey(Tok.motion_mvExpoE9, Tok.mvExpoE9G, Tok.mvExpoE9L),
)
private val expoS = arrayOf(
    ExpoKey(Tok.motion_mvExpoS1, Tok.mvExpoS1G, Tok.mvExpoS1L),
    ExpoKey(Tok.motion_mvExpoS2, Tok.mvExpoS2G, Tok.mvExpoS2L),
    ExpoKey(Tok.motion_mvExpoS3, Tok.mvExpoS3G, Tok.mvExpoS3L),
    ExpoKey(Tok.motion_mvExpoS4, Tok.mvExpoS4G, Tok.mvExpoS4L),
    ExpoKey(Tok.motion_mvExpoS5, Tok.mvExpoS5G, Tok.mvExpoS5L),
    ExpoKey(Tok.motion_mvExpoS6, Tok.mvExpoS6G, Tok.mvExpoS6L),
    ExpoKey(Tok.motion_mvExpoS7, Tok.mvExpoS7G, Tok.mvExpoS7L),
    ExpoKey(Tok.motion_mvExpoS8, Tok.mvExpoS8G, Tok.mvExpoS8L),
    ExpoKey(Tok.motion_mvExpoS9, Tok.mvExpoS9G, Tok.mvExpoS9L),
    ExpoKey(Tok.motion_mvExpoS10, Tok.mvExpoS10G, Tok.mvExpoS10L),
)
private val expoC = arrayOf(
    ExpoKey(Tok.motion_mvExpoC1, Tok.mvExpoC1G, Tok.mvExpoC1L),
    ExpoKey(Tok.motion_mvExpoC2, Tok.mvExpoC2G, Tok.mvExpoC2L),
    ExpoKey(Tok.motion_mvExpoC3, Tok.mvExpoC3G, Tok.mvExpoC3L),
    ExpoKey(Tok.motion_mvExpoC4, Tok.mvExpoC4G, Tok.mvExpoC4L),
    ExpoKey(Tok.motion_mvExpoC5, Tok.mvExpoC5G, Tok.mvExpoC5L),
    ExpoKey(Tok.motion_mvExpoC6, Tok.mvExpoC6G, Tok.mvExpoC6L),
    ExpoKey(Tok.motion_mvExpoC7, Tok.mvExpoC7G, Tok.mvExpoC7L),
    ExpoKey(Tok.motion_mvExpoC8, Tok.mvExpoC8G, Tok.mvExpoC8L),
    ExpoKey(Tok.motion_mvExpoC9, Tok.mvExpoC9G, Tok.mvExpoC9L),
)
private val expoG = arrayOf(
    ExpoKey(Tok.motion_mvExpoG1, Tok.mvExpoG1G, Tok.mvExpoG1L),
    ExpoKey(Tok.motion_mvExpoG2, Tok.mvExpoG2G, Tok.mvExpoG2L),
    ExpoKey(Tok.motion_mvExpoG3, Tok.mvExpoG3G, Tok.mvExpoG3L),
    ExpoKey(Tok.motion_mvExpoG4, Tok.mvExpoG4G, Tok.mvExpoG4L),
    ExpoKey(Tok.motion_mvExpoG5, Tok.mvExpoG5G, Tok.mvExpoG5L),
    ExpoKey(Tok.motion_mvExpoG6, Tok.mvExpoG6G, Tok.mvExpoG6L),
    ExpoKey(Tok.motion_mvExpoG7, Tok.mvExpoG7G, Tok.mvExpoG7L),
)
private val kinds = arrayOf(expoE, expoS, expoC, expoG)

private fun lead(d: Array<ExpoKey>): Long = TWO * d[0].at - d[1].at

private val before = kinds.fold(0L) { m, d -> max(m, -lead(d)) }
private val after = kinds.fold(0L) { m, d -> max(m, d[d.size - 1].at) }
private val gainLo = kinds.fold(full) { m, d -> d.fold(m) { q, k -> min(q, k.gain) } }
private val gainHi = kinds.fold(full) { m, d -> d.fold(m) { q, k -> max(q, k.gain) } }
private val liftLo = kinds.fold(0) { m, d -> d.fold(m) { q, k -> min(q, k.lift) } }
private val liftHi = kinds.fold(0) { m, d -> d.fold(m) { q, k -> max(q, k.lift) } }
private val upMs = ms(fx(Tok.motion_mvFlashUp)).toLong()
private val holdMs = ms(fx(Tok.motion_mvFlashHold)).toLong()
private val mixMs = max(1L, ms(fx(Tok.motion_mvShotMix)).toLong())
private val inEMs = ms(fx(Tok.motion_mvShotInE)).toLong()
private val inSMs = ms(fx(Tok.motion_mvShotInS)).toLong()

internal fun mvKeyed(l: MvLine): Boolean = l.entry && l.ms >= upMs + holdMs

class MvExpo {
    var gain = A256.toInt()
    var lift = 0

    internal fun set(g: Int, l: Int) {
        gain = g
        lift = l
    }
}

internal class MvMixAt {
    val at = LongArray(NEWEST)
    val from = LongArray(NEWEST)
    var pivot = -1L
    var next = -1L
    var until = -1L
}

private inline fun events(p: MvPlan, from: Long, to: Long, visit: (Int, Long) -> Unit) {
    var i = mvLineIndex(p, from - after)
    val ahead = max(holdMs, mvSwapMs)
    while (i < p.lines.size && p.lines[i].ms - ahead <= to + before) {
        val l = p.lines[i]
        if (mvKeyed(l)) visit(ENTRY, l.ms - holdMs)
        if (l.cut) {
            var end = false
            for (k in 0 until p.gaps.size) end = end || (p.gaps[k].b == l.ms && p.gaps[k].b < p.end)
            visit(if (end) GAP_END else CUT, l.ms - mvSwapMs)
        }
        i++
    }
    for (k in 0 until p.gaps.size) {
        val g = p.gaps[k]
        if (g.a > 0 && g.a + upMs >= from - after && g.a + upMs <= to + before) visit(GAP, g.a + upMs)
    }
}

internal fun mvExpo(p: MvPlan, pos: Long, calm: Int, out: MvExpo) {
    var dg = 0
    var dl = 0
    events(p, pos, pos) { kind, at ->
        val d = kinds[kind]
        val t = pos - at
        var x0 = lead(d)
        if (t < x0 || t >= d[d.size - 1].at) return@events
        var g0 = full
        var l0 = 0
        var i = 0
        while (i < d.size && d[i].at <= t) {
            x0 = d[i].at
            g0 = d[i].gain
            l0 = d[i].lift
            i++
        }
        var xg = full
        var xl = 0
        if (i < d.size) {
            val span = max(1L, d[i].at - x0)
            xg = g0 + ((d[i].gain - g0) * (t - x0) / span).toInt()
            xl = l0 + ((d[i].lift - l0) * (t - x0) / span).toInt()
        }
        dg += xg - full
        dl += xl
    }
    val g = (full + dg).coerceIn(gainLo, gainHi)
    val l = dl.coerceIn(liftLo, liftHi)
    out.set(full + (g - full) * calm / full, l * calm / full)
}

internal fun mvShotMix(p: MvPlan, pos: Long, m: MvMixAt): Int {
    m.pivot = -1
    m.next = -1
    m.until = -1
    var end = Long.MIN_VALUE
    var n = 0
    events(p, pos, pos) { kind, at ->
        val from = at + when (kind) {
            ENTRY -> inEMs
            GAP -> inSMs
            else -> 0L
        }
        if (at > pos) return@events
        if (n < NEWEST) {
            m.at[n] = at
            m.from[n] = from
            n++
            return@events
        }
        var o = 0
        for (q in 1 until n) if (m.at[q] < m.at[o] || (m.at[q] == m.at[o] && m.from[q] < m.from[o])) o = q
        if (at > m.at[o]) {
            m.at[o] = at
            m.from[o] = from
        }
    }
    for (i in 1 until n) {
        val a = m.at[i]
        val f = m.from[i]
        var j = i - 1
        while (j >= 0 && (m.at[j] > a || (m.at[j] == a && m.from[j] > f))) {
            m.at[j + 1] = m.at[j]
            m.from[j + 1] = m.from[j]
            j--
        }
        m.at[j + 1] = a
        m.from[j + 1] = f
    }
    for (i in 0 until n) {
        if (i > 0 && m.at[i] == m.at[i - 1]) continue
        val from = max(m.from[i], end)
        end = from + mixMs
        if (pos < end) {
            var k = i + 1
            while (k < n && m.at[k] == m.at[i]) k++
            m.pivot = m.at[i]
            m.next = if (k < n) m.at[k] else -1L
            m.until = end
            return ((pos - from).coerceIn(0L, mixMs) * full / mixMs).toInt()
        }
    }
    return -1
}

internal fun mvExpoPeaks(p: MvPlan, from: Long, to: Long, out: MvScratch) {
    events(p, from, to) { kind, at ->
        val d = kinds[kind]
        var hi = 0
        var lo = 0
        for (i in 1 until d.size) {
            if (d[i].lift > d[hi].lift) hi = i
            if (d[i].lift < d[lo].lift) lo = i
        }
        val xh = at + d[hi].at
        if (xh > from && xh < to) out.time(xh)
        val xl = at + d[lo].at
        if (xl > from && xl < to && (lo == hi || d[lo].lift < 0)) out.time(xl)
    }
}
