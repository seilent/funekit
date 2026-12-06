package net.seilent.funekit.kit.saver.mv

import android.graphics.Matrix
import net.seilent.funekit.fx
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.saver.BITS
import net.seilent.funekit.kit.saver.MS_PER_S
import net.seilent.funekit.kit.saver.ONE
import net.seilent.funekit.kit.saver.ms
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sin

private const val TWO = 2
private const val THIRDS = 3
private const val TILT = 2
private const val ROUNDS = 8
private const val PROBE_1 = 458.0
private const val PROBE_2 = 1000.0
private const val PROBE_3 = 2000.0
private const val PROBE_4 = 3500.0
private const val PROBE_5 = 5000.0
private const val SNUG = 0.5
private const val PEAK = 1.5
private const val SUBJECTS = 4
private const val APART = 3
private const val SIXTHS = 6
private const val FIVE = 5
private const val EPS = 1e-9

private val one = ONE.toDouble()
internal val mvRest = fx(Tok.mvZoom) / one
private val reframe = fx(Tok.mvReframe) / one
private val rollDeg = fx(Tok.mvRoll) / one
private val holdPan = fx(Tok.mvHoldPan) / one
private val tiltRatio = fx(Tok.mvTilt) / one
private val upMs = ms(fx(Tok.motion_mvFlashUp)).toLong()
private val holdMs = ms(fx(Tok.motion_mvFlashHold)).toLong()
private val cutMs = ms(fx(Tok.motion_mvCut)).toLong()
internal val mvSwapMs = max(1L, cutMs / THIRDS) + (cutMs - cutMs / TWO)
private val openMs = ms(fx(Tok.motion_mvOpen)).toLong()
private val landMs = max(1L, ms(fx(Tok.motion_mvReframeEnd)).toLong())
private val tiltTau = max(1.0, ms(fx(Tok.motion_mvTilt)).toDouble())
private val pull = fx(Tok.mvGapPull) / one
private val shotMin = ms(fx(Tok.motion_mvShotMin)).toLong()
private val piece = max(1L, ms(fx(Tok.motion_mvGapShot)).toLong())
private val shotApart = fx(Tok.mvShotApart) / one
private val ramp = fx(Tok.mvPanRamp) / one
private val rampTau = max(1.0, ms(fx(Tok.motion_mvPanRamp)).toDouble())
private val rollTau = max(1.0, ms(fx(Tok.motion_mvRoll)).toDouble())
private val settleTau = max(1L, fx(Tok.motion_mvReframe) shr BITS).toDouble()
private val settleEnd = max(1L, fx(Tok.motion_mvReframeEnd) shr BITS).toDouble()
internal val mvGrid = (fx(Tok.mvGrid) shr BITS).toInt()
private val bottomMargin = fx(Tok.saverBottomMargin)
private val cardU = fx(Tok.mvCard)
private val padY = fx(Tok.mvPillPadY) / one
private val gapK = fx(Tok.mvCardGap) / one
private val cardY = fx(Tok.mvCardY) / one

class MvPose {
    var scale = ONE
    var sx = 0L
    var sy = 0L
    var ax = 0L
    var ay = 0L
    var roll = 0L

    internal fun set(o: MvPose) {
        scale = o.scale
        sx = o.sx
        sy = o.sy
        ax = o.ax
        ay = o.ay
        roll = o.roll
    }

    internal fun put(x: Double, y: Double, px: Double, py: Double, s: Double, r: Double) {
        sx = (x * one).roundToLong()
        sy = (y * one).roundToLong()
        ax = (px * one).roundToLong()
        ay = (py * one).roundToLong()
        scale = (s * one).roundToLong()
        roll = (r * one).roundToLong()
    }
}

internal class MvWalk(val subjects: IntArray, val corners: IntArray, val ends: LongArray = LongArray(TWO)) {
    var landed = -1L
}

internal fun mvSettle(t: Long): Long {
    if (t < 0 || t.toDouble() >= settleEnd) return 0L
    val floor = exp(-settleEnd / settleTau)
    return ((exp(-t.toDouble() / settleTau) - floor) / (1 - floor) * one).roundToLong()
}

private enum class ShotKind { Intro, White, Entry, Half, Gap, Outro, Floor }

private enum class MvShot { Intro, Pan, EdgePan, Tilt, EdgeTilt, Hold, Entry, Half, Gap, Outro, Floor }

internal class MvCamera(private val w: Int, private val h: Int) {
    private val g = h.toDouble()
    private val sw = w.toDouble()
    private val sh = h.toDouble()
    private val rate = sw * holdPan / MS_PER_S
    private val travel = sh * tiltRatio
    private val least = max(sw, sh) / g
    private val lo = sw / (TWO * least)
    private val drift = rate / least * (piece + ramp * rampTau * TWO * (1 - exp(-piece / rampTau)))
    private val roomy = (g - TWO * lo - drift) * least / sw >= shotApart - EPS
    private var plan: MvPlan? = null
    private var walk: MvWalk? = null
    private var landed = -1L
    private var built = false
    private var n = 0
    private var at = LongArray(0)
    private var end = LongArray(0)
    private var kind = arrayOf<ShotKind>()
    private var chorus = BooleanArray(0)
    private var move = IntArray(0)
    private var sign = IntArray(0)
    private var dir = IntArray(0)
    private var shotX = DoubleArray(0)
    private var shotY = DoubleArray(0)
    private var shotZ = DoubleArray(0)
    private val probes = doubleArrayOf(0.0, PROBE_1, PROBE_2, PROBE_3, PROBE_4, PROBE_5, landMs.toDouble(), 0.0)

    private fun grow(k: Int) {
        if (at.size >= k) return
        at = at.copyOf(k)
        end = end.copyOf(k)
        kind = Array(k) { if (it < kind.size) kind[it] else ShotKind.White }
        chorus = chorus.copyOf(k)
        move = move.copyOf(k)
        sign = sign.copyOf(k)
        dir = dir.copyOf(k)
        shotX = shotX.copyOf(k)
        shotY = shotY.copyOf(k)
        shotZ = shotZ.copyOf(k)
    }

    private fun put(j: Int, a: Long, e: Long, k: ShotKind, c: Boolean) {
        at[j] = a
        end[j] = e
        kind[j] = k
        chorus[j] = c
        move[j] = 0
        sign[j] = 0
        dir[j] = 0
        shotX[j] = g / TWO
        shotY[j] = g / TWO
        shotZ[j] = 0.0
    }

    private fun add(a: Long, e: Long, k: ShotKind, c: Boolean) = put(n++, a, e, k, c)

    private fun insert(j: Int, a: Long, e: Long, k: ShotKind) {
        grow(n + 1)
        at.copyInto(at, j + 1, j, n)
        end.copyInto(end, j + 1, j, n)
        kind.copyInto(kind, j + 1, j, n)
        chorus.copyInto(chorus, j + 1, j, n)
        move.copyInto(move, j + 1, j, n)
        sign.copyInto(sign, j + 1, j, n)
        dir.copyInto(dir, j + 1, j, n)
        shotX.copyInto(shotX, j + 1, j, n)
        shotY.copyInto(shotY, j + 1, j, n)
        shotZ.copyInto(shotZ, j + 1, j, n)
        n++
        put(j, a, e, k, false)
    }

    private fun lineOf(p: MvPlan, a: Long): MvLine? {
        for (l in p.lines) if (!l.blank && l.ms >= a) return l
        return null
    }

    private fun build(p: MvPlan, wk: MvWalk) {
        n = 0
        grow(TWO * p.sections.size + TWO)
        val lead = if (p.first >= 0) p.lines[p.first] else null
        val card = lead != null && lead.ms >= upMs + holdMs
        val go = if (lead == null || !card) 0L else if (lead.entry) lead.ms - holdMs else if (lead.ms > openMs) lead.ms - mvSwapMs else lead.ms
        val fall = if (card) min(max(openMs, if (wk.landed < 0) go else wk.landed), go) else 0L
        if (card && go > fall) {
            add(fall, go, ShotKind.Intro, false)
            move[n - 1] = TILT
            dir[n - 1] = -1
        }
        for (j in p.sections.indices) {
            var a = p.sections[j]
            val b = if (j + 1 < p.sections.size) p.sections[j + 1] else max(p.end, a + 1)
            val l = lineOf(p, a)
            val ch = j < p.chorus.size && p.chorus[j]
            var k = if (l != null && l.entry) (if (l.half) ShotKind.Half else ShotKind.Entry) else ShotKind.White
            if (j == 0 && card) a = go
            else if (l != null && l.entry && l.ms >= upMs + holdMs) a = l.ms - holdMs
            else if (j > 0 && l != null) a = l.ms - mvSwapMs
            var gapAt = -1L
            var outro = false
            for (s in p.gaps) {
                if (s.a <= a && a <= s.b && s.b < p.end && j > 0) {
                    val e = mvLineIndex(p, s.b)
                    val entry = e < p.lines.size && p.lines[e].ms == s.b && p.lines[e].entry
                    a = if (entry) s.b - holdMs else s.b - mvSwapMs
                    k = if (entry) (if (l != null && l.half) ShotKind.Half else ShotKind.Entry) else ShotKind.White
                } else if (a < s.a && s.a < b) {
                    gapAt = s.a + upMs
                    outro = s.b >= p.end
                }
            }
            if (n > 0) end[n - 1] = min(end[n - 1], a)
            add(a, if (gapAt >= 0) gapAt else b, k, ch)
            if (gapAt >= 0) add(gapAt, b, if (outro) ShotKind.Outro else ShotKind.Gap, false)
        }
        for (i in 0 until n - 1) end[i] = min(end[i], at[i + 1])
        var i = 0
        while (i < n) {
            if (kind[i] != ShotKind.Gap && kind[i] != ShotKind.Outro) {
                i++
                continue
            }
            val a = at[i]
            val len = end[i] - a
            val m = if (roomy) (len + piece - 1) / piece else 1L
            for (k in m - 1 downTo 1) insert(i + 1, a + len * k / m, a + len * (k + 1) / m, ShotKind.Floor)
            if (m > 1) {
                end[i] = a + len / m
                dir[i] = if (kind[i] == ShotKind.Outro && wk.ends[0] < wk.ends[1]) 1 else -1
            }
            i += max(1L, m).toInt()
        }
        assign(wk, card && go > fall)
    }

    private fun assign(wk: MvWalk, intro: Boolean) {
        val subs = wk.subjects.size / TWO
        val corners = wk.corners.size / TWO
        val taken = BooleanArray(subs)
        var ci = 0
        var si = 0
        var last = 0
        var entrySign = 0
        var verses = 0
        var side = -1
        var pans = 0
        var tilts = if (intro) 1 else 0
        val mid = (g / TWO).toInt().toDouble()
        for (i in 0 until n) {
            val k = kind[i]
            if (k == ShotKind.Intro || k == ShotKind.Gap || k == ShotKind.Outro) {
                if (k == ShotKind.Outro) {
                    sign[i] = if (last != 0) -last else 1
                    last = sign[i]
                }
                continue
            }
            if (k == ShotKind.Floor) {
                val x = if (kind[i - 1] == ShotKind.Floor) shotX[i - 1] else if (dir[i - 1] < 0) lo else if (dir[i - 1] > 0) g - lo else g / TWO
                shotX[i] = if (x * TWO <= g) g - lo else lo
                shotZ[i] = least
                continue
            }
            val walk = wk.landed >= 0 && at[i] >= wk.landed && (subs > 0 || corners > 0)
            var x = mid
            var y = mid
            if (k == ShotKind.Entry || k == ShotKind.Half) {
                if (k == ShotKind.Entry) entrySign = if (entrySign != 0) -entrySign else 1
                sign[i] = if (k == ShotKind.Entry) entrySign else -entrySign
                last = sign[i]
                if (walk && subs > 0) {
                    var pick = 0
                    for (c in 0 until subs) {
                        val q = (si + c) % subs
                        val half = if (wk.subjects[TWO * q] * TWO >= g.toInt()) 1 else 0
                        if (side < 0 || half != side || c + 1 == subs) {
                            si = q + 1
                            side = half
                            taken[q] = true
                            pick = q
                            break
                        }
                    }
                    x = wk.subjects[TWO * pick].toDouble()
                    y = wk.subjects[TWO * pick + 1].toDouble()
                }
            } else {
                if (walk) {
                    val m = corners + subs
                    var tries = 0
                    while (tries < m && m > 0) {
                        val q = ci++ % m
                        if (q < corners) {
                            x = wk.corners[TWO * q].toDouble()
                            y = wk.corners[TWO * q + 1].toDouble()
                            break
                        }
                        if (!taken[q - corners]) {
                            x = wk.subjects[TWO * (q - corners)].toDouble()
                            y = wk.subjects[TWO * (q - corners) + 1].toDouble()
                            break
                        }
                        tries++
                    }
                }
                if (!chorus[i]) {
                    move[i] = if (verses++ % TWO == 0) 1 else TILT
                    dir[i] = if (move[i] == 1) (if (pans++ % TWO != 0) -1 else 1) else (if (tilts++ % TWO != 0) 1 else -1)
                }
            }
            shotX[i] = x
            shotY[i] = y
        }
    }

    private fun ends(u: Double, d: Double): Double {
        val v = min(u, d)
        return rampTau * (1 - exp(-v / rampTau) + exp((v - d) / rampTau) - exp(-d / rampTau))
    }

    private fun lean(u: Double): Double {
        val e = exp(-u / rollTau)
        val f = exp(-landMs.toDouble() / rollTau)
        return if (u >= landMs) 0.0 else (e - f) / (1 - f)
    }

    fun pose(p: MvPlan?, wk: MvWalk, pos: Long, o: MvPose) {
        o.put(g / TWO, g / TWO, sw / TWO, sh / TWO, mvRest, 0.0)
        if (p == null) return
        if (!built || p !== plan || wk !== walk || wk.landed != landed) {
            built = true
            plan = p
            walk = wk
            landed = wk.landed
            build(p, wk)
        }
        if (p.sections.isEmpty() || pos < 0 || n == 0 || pos < at[0]) return
        var i = 0
        while (i + 1 < n && at[i + 1] <= pos) i++
        val t = (pos - at[i]).toDouble()
        val d = max(1L, end[i] - at[i]).toDouble()
        val sx = shotX[i]
        val sy = shotY[i]
        val hx = sw / (TWO * mvRest)
        val hy = sh / (TWO * mvRest)
        val cx = clamp(sx, hx, g - hx)
        val cy = clamp(sy, hy, g - hy)
        val edgeX = sx <= 0 || sx >= g
        val edgeY = sy <= 0 || sy >= g
        val k = kind[i]
        val shot = when {
            k == ShotKind.Gap -> MvShot.Gap
            k == ShotKind.Floor -> MvShot.Floor
            k == ShotKind.Outro -> MvShot.Outro
            k == ShotKind.Entry -> MvShot.Entry
            k == ShotKind.Half -> MvShot.Half
            k == ShotKind.Intro -> MvShot.Intro
            move[i] == TILT -> if (edgeY) MvShot.EdgeTilt else MvShot.Tilt
            move[i] == 1 -> if (edgeX) MvShot.EdgePan else MvShot.Pan
            else -> MvShot.Hold
        }
        when (shot) {
            MvShot.Gap, MvShot.Outro -> {
                val r = if (k == ShotKind.Outro) sign[i] * rollDeg * lean(t) else 0.0
                val c = abs(cos(Math.toRadians(r)))
                val s = abs(sin(Math.toRadians(r)))
                val fill = max(sw * c + sh * s, sw * s + sh * c) / g
                val e = max(1.0, d * pull)
                val q = if (d < shotMin) 0.0 else min(1.0, (1 - exp(-t / e)) / (1 - exp(-d / e)))
                val sc = exp(ln(mvRest) + (ln(fill) - ln(mvRest)) * q)
                val z = max(fill, sc)
                val hb = (sw * c + sh * s) / (TWO * z)
                val x = g / TWO + dir[i] * (g / TWO - sw / (TWO * least)) * q
                o.put(if (hb * TWO >= g) g / TWO else clamp(x, hb, g - hb), g / TWO, sw / TWO, sh / TWO, z, r)
            }
            MvShot.Floor -> {
                val z = shotZ[i]
                val hw = sw / (TWO * z)
                val hh = sh / (TWO * z)
                val x = if (hw * TWO >= g) g / TWO else clamp(sx, hw, g - hw)
                val y = if (hh * TWO >= g) g / TWO else clamp(sy, hh, g - hh)
                val v = rate / z
                val dr = if (x <= hw + SNUG) 1 else if (x >= g - hw - SNUG) -1 else dir[i]
                val room = max(0.0, if (dr > 0) g - hw - x else x - hw)
                o.put(x + dr * min(room, v * t + ramp * v * ends(t, d)), y, sw / TWO, sh / TWO, z, 0.0)
            }
            MvShot.Entry, MvShot.Half -> {
                var ax = sw / TWO + mvRest * (sx - (if (hx * TWO >= g) g / TWO else clamp(sx, hx, g - hx)))
                var ay = sh / TWO + mvRest * (sy - (if (hy * TWO >= g) g / TWO else clamp(sy, hy, g - hy)))
                probes[probes.size - 1] = d
                for (round in 0 until ROUNDS) {
                    var dx = 0.0
                    var dy = 0.0
                    for (u in probes) {
                        val sc = scaleAt(u)
                        val r = Math.toRadians(sign[i] * rollDeg * lean(u))
                        val c = cos(r)
                        val s = sin(r)
                        for (qi in 0..1) for (qj in 0..1) {
                            val vx = (qi * sw - ax) / sc
                            val vy = (qj * sh - ay) / sc
                            val px = sx + c * vx - s * vy
                            val py = sy + s * vx + c * vy
                            dx = if (px < 0) min(dx, px) else if (px > g) max(dx, px - g) else dx
                            dy = if (py < 0) min(dy, py) else if (py > g) max(dy, py - g) else dy
                        }
                    }
                    if (abs(dx) < SNUG && abs(dy) < SNUG) break
                    ax += dx * mvRest
                    ay += dy * mvRest
                }
                o.put(sx, sy, ax, ay, scaleAt(t), sign[i] * rollDeg * lean(t))
            }
            MvShot.Intro, MvShot.Tilt, MvShot.EdgeTilt -> {
                val room = max(0.0, g - sh / mvRest)
                val dist = min(travel / mvRest, room)
                val run = dist * (1 - exp(-t / tiltTau))
                if (edgeY) {
                    val dr = if (sy <= 0) -1 else 1
                    val off = dist / TWO
                    o.put(cx, (if (dr < 0) hy else g - hy) - dr * (off - min(off, run)), sw / TWO, sh / TWO, mvRest, 0.0)
                } else {
                    val dr = if (sy * TWO < g) 1 else if (sy * TWO > g) -1 else dir[i]
                    o.put(cx, (if (dr < 0) g - hy else hy) + dr * min(room, run), sw / TWO, sh / TWO, mvRest, 0.0)
                }
            }
            MvShot.EdgePan -> {
                val dr = if (sx <= 0) -1 else 1
                val v = rate / mvRest
                val off = min(v * d / TWO, max(0.0, g - TWO * hx))
                o.put((if (dr < 0) hx else g - hx) - dr * (off - min(off, v * t)), cy, sw / TWO, sh / TWO, mvRest, 0.0)
            }
            MvShot.Pan -> {
                val dr = if (cx <= hx + SNUG) 1 else if (cx >= g - hx - SNUG) -1 else dir[i]
                val room = max(0.0, if (dr > 0) g - hx - cx else cx - hx)
                o.put(cx + dr * min(room, rate / mvRest * t), cy, sw / TWO, sh / TWO, mvRest, 0.0)
            }
            MvShot.Hold -> {
                val ax = sw / TWO + mvRest * (sx - (if (hx * TWO >= g) g / TWO else clamp(sx, hx, g - hx)))
                val ay = sh / TWO + mvRest * (sy - (if (hy * TWO >= g) g / TWO else clamp(sy, hy, g - hy)))
                o.put(sx, sy, ax, ay, mvRest, 0.0)
            }
        }
    }

    private fun scaleAt(u: Double): Double = mvRest * (1 + (reframe - 1) * mvSettle(u.toLong()) / one)

    fun rest(o: MvPose) {
        val s = max(sw / g, sh / g)
        o.put(0.0, 0.0, (sw - s * g) / TWO, (sh - s * g) / TWO, s, 0.0)
    }

    fun eased(from: MvPose, k: Long, o: MvPose) {
        rest(o)
        val q = k / one
        val s = from.scale / one
        val r = Math.toRadians(-from.roll / one)
        var c = cos(r) * s
        var n0 = sin(r) * s
        val fx0 = from.sx / one
        val fy0 = from.sy / one
        val x = from.ax / one - c * fx0 + n0 * fy0
        val y = from.ay / one - n0 * fx0 - c * fy0
        c += (o.scale / one - c) * q
        n0 -= n0 * q
        val ox = o.ax / one
        val oy = o.ay / one
        o.put(0.0, 0.0, x + (ox - x) * q, y + (oy - y) * q, hypot(c, n0), -Math.toDegrees(atan2(n0, c)))
    }
}

private fun clamp(v: Double, lo: Double, hi: Double): Double = if (v < lo) lo else if (hi < v) hi else v

internal fun mvLineIndex(p: MvPlan, ms: Long): Int {
    var lo = 0
    var hi = p.lines.size
    while (lo < hi) {
        val m = (lo + hi) ushr 1
        if (p.lines[m].ms < ms) lo = m + 1 else hi = m
    }
    return lo
}

internal fun mvMatrix(ps: MvPose, f: MvFrame, m: Matrix) {
    val s = (ps.scale / one).toFloat()
    m.reset()
    m.postTranslate(-(ps.sx / one).toFloat(), -(ps.sy / one).toFloat())
    if (ps.roll != 0L) m.postRotate(-(ps.roll / one).toFloat())
    m.postScale(s, s)
    m.postTranslate((ps.ax / one).toFloat() + f.x, (ps.ay / one).toFloat() + f.y)
}

private fun score(map: IntArray): LongArray? {
    val m = mvGrid / TWO
    if (map.size != mvGrid * mvGrid) return null
    val out = LongArray(m * m)
    for (y in 0 until mvGrid) for (x in 0 until mvGrid) out[(y / TWO) * m + x / TWO] += map[y * mvGrid + x]
    return out
}

internal fun mvWalk(map: IntArray, f: MvFrame): MvWalk {
    val g = f.h
    val m = mvGrid / TWO
    val subs = ArrayList<Int>()
    val sc = score(map)
    if (sc != null) {
        val median = sc.copyOf().also { it.sort() }[sc.size / TWO]
        val peaks = ArrayList<Int>()
        for (k in 0 until m * m) {
            val x = k % m
            val y = k / m
            val v = sc[k]
            var top = v > 0 && v >= PEAK * median
            for (dy in -1..1) for (dx in -1..1) {
                if (!top) continue
                val u = x + dx
                val w = y + dy
                top = u < 0 || w < 0 || u >= m || w >= m || sc[w * m + u] <= v
            }
            if (top) peaks += k
        }
        peaks.sortWith { a, b -> sc[b].compareTo(sc[a]) }
        for (k in peaks) {
            var apart = subs.size / TWO < SUBJECTS
            var i = 0
            while (apart && i < subs.size) {
                val u = subs[i] * m / g
                val w = subs[i + 1] * m / g
                apart = max(abs(u - k % m), abs(w - k / m)) >= APART
                i += TWO
            }
            if (apart) {
                subs += (k % m * TWO + 1) * g / (TWO * m)
                subs += (k / m * TWO + 1) * g / (TWO * m)
            }
        }
    }
    val subjects = if (subs.size / TWO < TWO) intArrayOf(g / SIXTHS, g / TWO, g * FIVE / SIXTHS, g / TWO) else subs.toIntArray()
    val gd = g.toDouble()
    val sw = f.w.toDouble()
    val sh = f.h.toDouble()
    val least = max(sw, sh) / gd
    val lo = sw / (TWO * least)
    val tall = f.textPx(cardU) * (1 + TWO * padY)
    val high = tall * (1 + gapK) + f.minPx
    val top = min(cardY * sh - tall / TWO, sh - f.px(bottomMargin) - high)
    val r0 = (top * mvBands / sh).toInt().coerceIn(0, mvBands - 1)
    val r1 = ((top + high - 1) * mvBands / sh).toInt().coerceIn(r0, mvBands - 1)
    val view = IntArray(mvBands * mvBands)
    val uv = DoubleArray(TWO)
    val ps = MvPose()
    fun under(x: Double, y: Double, z: Double): Long {
        val hx = sw / (TWO * z)
        val hy = sh / (TWO * z)
        ps.put(if (hx * TWO >= gd) gd / TWO else clamp(x, hx, gd - hx), if (hy * TWO >= gd) gd / TWO else clamp(y, hy, gd - hy), sw / TWO, sh / TWO, z, 0.0)
        val v = mvView(f, map, ps, view, uv) ?: return 0L
        var sum = 0L
        for (r in r0..r1) for (c in 0 until mvBands) sum += v[r * mvBands + c]
        return sum
    }
    val ends = longArrayOf(under(lo, gd / TWO, least), under(gd - lo, gd / TWO, least))
    return MvWalk(subjects, intArrayOf(0, 0, g, g, g, 0, 0, g, g / TWO, 0, g / TWO, g), ends)
}
