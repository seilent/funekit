package net.seilent.funekit.kit.saver.mv

import android.graphics.Matrix
import net.seilent.funekit.fx
import net.seilent.funekit.fxMul
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.saver.BITS
import net.seilent.funekit.kit.saver.MS_PER_S
import net.seilent.funekit.kit.saver.ONE
import net.seilent.funekit.kit.saver.ms
import net.seilent.funekit.kit.saver.rnd
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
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
private const val FAR = 1e9
private const val BELOW = 1e-6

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
private val lineless = max(1L, ms(fx(Tok.motion_mvLineless)).toLong())
private val piece = max(1L, ms(fx(Tok.motion_mvGapShot)).toLong())
private val shotApart = fx(Tok.mvShotApart) / one
private val shotOverlap = fx(Tok.mvShotOverlap) / one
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
private val bigY = fx(Tok.mvBigY)
private val smallY = fx(Tok.mvSmallY)
private val probes = doubleArrayOf(0.0, PROBE_1, PROBE_2, PROBE_3, PROBE_4, PROBE_5, landMs.toDouble())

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

    internal fun same(o: MvPose): Boolean = scale == o.scale && sx == o.sx && sy == o.sy && ax == o.ax && ay == o.ay && roll == o.roll
}

internal class MvWalk(val subjects: IntArray, val thirds: IntArray, val card: LongArray = LongArray(0), val ends: LongArray = LongArray(TWO)) {
    var landed = -1L
}

internal fun mvSettle(t: Long): Long {
    if (t < 0 || t.toDouble() >= settleEnd) return 0L
    val floor = exp(-settleEnd / settleTau)
    return ((exp(-t.toDouble() / settleTau) - floor) / (1 - floor) * one).roundToLong()
}

internal enum class MvScene { Intro, White, Entry, Half, Gap, Outro, Floor, Face }

private enum class MvShot { Intro, Pan, Tilt, Hold, Entry, Half, Gap, Outro, Floor, Face }

internal data class MvTake(
    var at: Long,
    var end: Long,
    var kind: MvScene,
    var chorus: Boolean,
    var move: Int = 0,
    var sign: Int = 0,
    var dir: Int = 0,
    var sx: Double = 0.0,
    var sy: Double = 0.0,
    var sec: Int = -1,
    var block: Int = -1,
    var tall: Int = 0,
    var ax: Double = 0.0,
    var ay: Double = 0.0,
    var anchored: Boolean = false,
    var z: Double = 0.0,
    var tx: Double = 0.0,
    var ty: Double = 0.0,
    var to: Boolean = false,
)

private class MvBox {
    var x0 = 0.0
    var y0 = 0.0
    var x1 = 0.0
    var y1 = 0.0
    var z = 0.0
}

internal class MvCamera(private val f: MvFrame) {
    private val g = f.h.toDouble()
    private val sw = f.w.toDouble()
    private val sh = f.h.toDouble()
    private val rate = sw * holdPan / MS_PER_S
    private val travel = sh * tiltRatio
    private val least = max(sw, sh) / g
    private val lo = sw / (TWO * least)
    private val tight = mvRest * reframe
    private val above = sh * (1 - smallY / one) / TWO
    private val drift = rate / least * (piece + ramp * rampTau * TWO * (1 - exp(-piece / rampTau)))
    private val roomy = (g - TWO * lo - drift) * least / sw >= shotApart - EPS

    private fun lineOf(p: MvPlan, a: Long): MvLine? {
        for (l in p.lines) if (!l.blank && l.ms >= a) return l
        return null
    }

    private fun within(v: Double, h: Double): Double = if (h * TWO >= g) g / TWO else clamp(v, h, g - h)

    fun shots(p: MvPlan, wk: MvWalk, landed: Long): List<MvTake> {
        val shots = ArrayList<MvTake>()
        val lead = if (p.first >= 0) p.lines[p.first] else null
        val card = lead != null && lead.ms >= upMs + holdMs
        val go = if (lead == null || !card) 0L else if (lead.entry) lead.ms - holdMs else if (lead.ms > openMs) lead.ms - mvSwapMs else lead.ms
        val fall = if (card) min(max(openMs, if (landed < 0) go else landed), go) else 0L
        val intro = card && go > fall
        if (intro) shots += MvTake(fall, go, MvScene.Intro, false, move = TILT, dir = -1, sx = g / TWO, sy = g / TWO)
        for (j in p.sections.indices) {
            var a = p.sections[j]
            val b = if (j + 1 < p.sections.size) p.sections[j + 1] else max(p.end, a + 1)
            val l = lineOf(p, a)
            val ch = j < p.chorus.size && p.chorus[j]
            var k = if (l != null && l.entry) (if (l.half) MvScene.Half else MvScene.Entry) else MvScene.White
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
                    k = if (entry) (if (l != null && l.half) MvScene.Half else MvScene.Entry) else MvScene.White
                } else if (a < s.a && s.a < b) {
                    gapAt = s.a + upMs
                    outro = s.b >= p.end
                }
            }
            if (shots.isNotEmpty()) shots.last().end = min(shots.last().end, a)
            shots += MvTake(a, if (gapAt >= 0) gapAt else b, k, ch, sx = g / TWO, sy = g / TWO, sec = j)
            if (gapAt >= 0) shots += MvTake(gapAt, b, if (outro) MvScene.Outro else MvScene.Gap, false, sx = g / TWO, sy = g / TWO, sec = j)
        }
        for (i in 0 until shots.size - 1) shots[i].end = min(shots[i].end, shots[i + 1].at)
        if (landed >= 0 && shots.isNotEmpty()) {
            var k = 0
            for (b in p.blocks.indices) {
                val at = p.blocks[b].ms - mvSwapMs
                if (!p.blocks[b].hard || at < landed) continue
                while (k + 1 < shots.size && shots[k + 1].at <= at) k++
                val t = shots[k]
                val lined = t.kind == MvScene.White || t.kind == MvScene.Entry || t.kind == MvScene.Half || t.kind == MvScene.Face
                if (at <= t.at || at >= t.end || !lined) continue
                val c = t.copy(at = at, kind = if (t.chorus) MvScene.Face else MvScene.White, block = b)
                t.end = at
                shots.add(++k, c)
            }
        }
        if (shots.isNotEmpty() && shots[0].kind == MvScene.Intro) {
            val a = shots[0].at
            val len = shots[0].end - a
            val n = max(1L, len / lineless)
            shots[0].end = a + len / n
            for (q in n - 1 downTo 1) shots.add(1, MvTake(a + len * q / n, a + len * (q + 1) / n, MvScene.White, false, move = TILT, sx = g / TWO, sy = g / TWO))
        }
        var gap = 0
        while (gap < shots.size) {
            val s = shots[gap]
            if (s.kind != MvScene.Gap && s.kind != MvScene.Outro) {
                gap++
                continue
            }
            val a = s.at
            val len = s.end - a
            val m = if (roomy) (len + piece - 1) / piece else 1L
            for (q in m - 1 downTo 1) shots.add(gap + 1, MvTake(a + len * q / m, a + len * (q + 1) / m, MvScene.Floor, false, sx = g / TWO, sy = g / TWO, sec = s.sec))
            if (m > 1) {
                s.end = a + len / m
                s.dir = if (s.kind == MvScene.Outro && wk.ends[0] < wk.ends[1]) 1 else -1
            }
            gap += max(1L, m).toInt()
        }
        var last = 0
        var entrySign = 0
        var tilts = if (intro) 1 else 0
        for (s in shots) {
            if (s.kind != MvScene.Entry && s.kind != MvScene.Half) continue
            if (s.kind == MvScene.Entry) entrySign = if (entrySign != 0) -entrySign else 1
            s.sign = if (s.kind == MvScene.Entry) entrySign else -entrySign
        }
        val nt = wk.thirds.size / TWO
        val ns = wk.subjects.size / TWO
        val np = nt + ns
        val poolX = DoubleArray(np) { (if (it < nt) wk.thirds[TWO * it] else wk.subjects[TWO * (it - nt)]).toDouble() }
        val poolY = DoubleArray(np) { (if (it < nt) wk.thirds[TWO * it + 1] else wk.subjects[TWO * (it - nt) + 1]).toDouble() }
        fun walks(s: MvTake): Boolean = landed >= 0 && s.at >= landed && np > 0
        val thirdQ = ArrayList<Int>()
        val faceQ = ArrayList<Int>()
        for (k in 0 until np) if (k < nt) thirdQ += k else faceQ += k
        var lastFace = -1
        var lastPan = -1
        var lastThird = true
        val verseOf = IntArray(p.sections.size)
        var verses = 0
        for (j in p.sections.indices) {
            verseOf[j] = verses
            if (j >= p.chorus.size || !p.chorus[j]) verses++
        }
        val alone = arrayListOf(MvTake(0L, 0L, MvScene.White, false))
        val ps = MvPose()
        val was = MvPose()
        val uv = DoubleArray(TWO)
        fun poseAt(t: MvTake, at: Long) {
            alone[0] = t
            pose(p, alone, at, ps)
        }
        fun box(at: MvPose, b: MvBox): MvBox {
            b.x0 = FAR
            b.y0 = FAR
            b.x1 = -FAR
            b.y1 = -FAR
            b.z = at.scale / one
            for (qx in 0..1) for (qy in 0..1) {
                mvUnview(at, qx * sw, qy * sh, uv)
                b.x0 = min(b.x0, uv[0])
                b.y0 = min(b.y0, uv[1])
                b.x1 = max(b.x1, uv[0])
                b.y1 = max(b.y1, uv[1])
            }
            return b
        }
        fun apartOf(a: MvBox, b: MvBox): Double {
            val hi = max(a.z, b.z)
            val z = min(a.z, b.z)
            if (hi >= z * mvRest - EPS) return FAR
            val w = max(a.x1 - a.x0, b.x1 - b.x0)
            val h = max(a.y1 - a.y0, b.y1 - b.y0)
            val ix = max(0.0, min(a.x1, b.x1) - max(a.x0, b.x0))
            val iy = max(0.0, min(a.y1, b.y1) - max(a.y0, b.y0))
            val un = (a.x1 - a.x0) * (a.y1 - a.y0) + (b.x1 - b.x0) * (b.y1 - b.y0) - ix * iy
            val d = hypot((a.x0 + a.x1 - b.x0 - b.x1) / (TWO * w), (a.y0 + a.y1 - b.y0 - b.y1) / (TWO * h))
            return if (ix * iy > shotOverlap * un + EPS) min(d, shotApart - BELOW) else d
        }
        fun dress(i: Int, k: Int): MvTake {
            val t = shots[i].copy(sx = poolX[k], sy = poolY[k])
            if (t.move == TILT) {
                t.dir = if (tilts % TWO != 0) 1 else -1
            } else if (!t.chorus) {
                t.move = 1
                t.dir = if (t.sec >= 0 && verseOf[t.sec] % TWO != 0) -1 else 1
                t.z = if (k < nt) tight else 0.0
            }
            if (t.kind == MvScene.Face) {
                var far = -1.0
                for (q in 0 until ns) {
                    val x = wk.subjects[TWO * q].toDouble()
                    val y = wk.subjects[TWO * q + 1].toDouble()
                    val d = hypot(x - t.sx, y - t.sy)
                    if (d > far) {
                        far = d
                        t.tx = x
                        t.ty = y
                    }
                }
                if (lastPan >= 0 && (shots[lastPan].sx != t.sx || shots[lastPan].sy != t.sy)) {
                    t.tx = shots[lastPan].sx
                    t.ty = shots[lastPan].sy
                }
            }
            return t
        }
        val used = LongArray(np) { -1L }
        var clock = 0L
        fun tallest(i: Int): Int {
            var h = 0
            for (l in p.lines) if (!l.blank && l.ms >= shots[i].at && l.ms < shots[i].end) h = max(h, l.tall)
            return h
        }
        val busy = BooleanArray(mvBands)
        val times = ArrayList<Long>()
        val band = sh / mvBands
        val bwid = sw / mvBands
        fun room(i: Int, k: Int): Boolean {
            val t = dress(i, k)
            val next = if (i + 1 < shots.size) shots[i + 1].kind else MvScene.Intro
            val on = next == MvScene.Entry || next == MvScene.Half || next == MvScene.Gap || next == MvScene.Outro
            busy.fill(false)
            times.clear()
            var stop = t.end
            for (j in p.lines.indices) {
                val l = p.lines[j]
                if (l.blank || l.ms < t.at || l.ms >= t.end) continue
                val e = if (on) mvOffAt(p, j) + mvOutMs else min(mvOffAt(p, j) + mvOutMs, t.end)
                stop = max(stop, e)
                times += l.ms
                times += max(l.ms + 1, e) - 1
            }
            var a = t.at
            while (a < stop) {
                times += a
                a += PATH_MS
            }
            times.sort()
            for (n in times.indices) {
                if (times[n] < t.end) poseAt(t, times[n]) else poseAt(shots[i + 1], times[n])
                if (n > 0 && ps.same(was)) continue
                was.set(ps)
                for (q in 0 until ns) {
                    mvToView(ps, wk.subjects[TWO * q].toDouble(), wk.subjects[TWO * q + 1].toDouble(), uv)
                    val x = uv[0]
                    val y = uv[1]
                    if (x + bwid / TWO <= 0 || x - bwid / TWO >= sw || y + band / TWO <= 0 || y - band >= sh) continue
                    val row = floor(y / band).toInt().coerceIn(0, mvBands - 1)
                    busy[row] = true
                    busy[max(0, row - 1)] = true
                }
            }
            for (l in p.lines) {
                if (l.blank || l.ms < t.at || l.ms >= t.end || l.low <= 0) continue
                val y = if (l.kind == MvKind.Big || l.kind == MvKind.Lead) bigY else smallY
                if (!mvReach(busy, l.low, rnd(fxMul(y, f.h.toLong() shl BITS)), f)) return false
            }
            return true
        }
        val roomed = IntArray(np) { -1 }
        var roomAt = -1
        var roomKind = MvScene.Intro
        fun hasRoom(i: Int, k: Int): Boolean {
            if (roomAt != i || roomKind != shots[i].kind) {
                roomed.fill(-1)
                roomAt = i
                roomKind = shots[i].kind
            }
            if (roomed[k] < 0) roomed[k] = if (room(i, k)) 1 else 0
            return roomed[k] == 1
        }
        fun pivot(b: MvTake, h0: MvTake): MvTake {
            val pan = b.kind == MvScene.Face
            val hx = sw / (TWO * mvRest)
            val hy = sh / (TWO * mvRest)
            val cx = within(h0.sx, hx)
            val cy = within(h0.sy, hy)
            val h = h0.copy(tx = h0.sx, ty = h0.sy, to = true)
            h.sx = clamp(if (pan) b.tx else b.sx, cx - hx, cx + hx)
            h.sy = clamp(if (pan) b.ty else b.sy, cy - hy, cy + hy)
            return h
        }
        fun pivots(i: Int): Boolean = i > 0 && shots[i].kind == MvScene.Half && walks(shots[i]) &&
            (shots[i - 1].kind == MvScene.Face || shots[i - 1].kind == MvScene.White)
        val before = arrayOf(MvBox(), MvBox())
        val next = MvBox()
        val settled = MvBox()
        val open = MvBox()
        val tail = MvBox()
        val into = MvBox()
        val out = MvBox()
        val sc = DoubleArray(np)
        val seen = DoubleArray(np)
        val two = DoubleArray(np)
        val calm = DoubleArray(np)
        val lru = ArrayList<Int>()
        fun choose(i: Int, face: Boolean): Int {
            val fixed = i + 1 < shots.size && (shots[i + 1].kind == MvScene.Entry || shots[i + 1].kind == MvScene.Half)
            if (fixed) {
                poseAt(shots[i + 1], shots[i + 1].at)
                box(ps, next)
                poseAt(shots[i + 1], shots[i + 1].end - 1)
                box(ps, settled)
            }
            var nb = 0
            var back = 1
            while (back <= (if (face) 1 else TWO) && back <= i) {
                val b = shots[i - back]
                poseAt(b, b.end - 1)
                box(ps, before[nb])
                if (b.kind == MvScene.Gap || b.kind == MvScene.Outro) before[nb].z = least
                back++
                nb++
            }
            sc.fill(FAR)
            seen.fill(FAR)
            two.fill(FAR)
            calm.fill(FAR)
            for (k in 0 until np) {
                val t = dress(i, k)
                poseAt(t, t.at)
                box(ps, open)
                if (nb > 0) seen[k] = apartOf(open, before[0])
                if (fixed) {
                    poseAt(t, t.end - 1)
                    box(ps, tail)
                    var a = next
                    var b = settled
                    if (pivots(i + 1)) {
                        val h = pivot(t, shots[i + 1])
                        poseAt(h, h.at)
                        a = box(ps, into)
                        poseAt(h, h.end - 1)
                        b = box(ps, out)
                    }
                    seen[k] = min(seen[k], apartOf(tail, a))
                    calm[k] = apartOf(tail, b)
                }
                if (nb > 1) two[k] = apartOf(open, before[1])
                sc[k] = min(seen[k], min(two[k], calm[k]))
            }
            var avoid = -1
            if (!face && fixed && shots[i + 1].kind == MvScene.Entry) {
                var n = 0
                while (avoid < 0 && n < faceQ.size) {
                    if (faceQ[n] != lastFace) avoid = faceQ[n]
                    n++
                }
            }
            fun ok(k: Int): Boolean = sc[k] >= shotApart - EPS && k != avoid
            val leans = face || shots[i].tall > 0
            val real = shots[i].kind == MvScene.Face
            val high = shots[i].tall > 0
            fun fit(n: Int): Boolean = !leans || hasRoom(i, n)
            fun fresh(n: Int): Boolean = !high || (fit(n) && n != lastFace)
            fun score(n: Int): Long = if (n < wk.card.size) wk.card[n] else 0L
            var k = -1
            val shown = shots[i].kind == MvScene.White && shots[i].move == TILT
            if (shown) for (n in 0 until np) if (ok(n) && (k < 0 || score(n) < score(k))) k = n
            var n = 0
            while (real && lastPan >= 0 && k < 0 && n < faceQ.size) {
                val q = faceQ[n]
                if (poolX[q] == shots[lastPan].tx && poolY[q] == shots[lastPan].ty &&
                    (q != lastFace || shots[i - 1].kind != MvScene.Face) && ok(q) && hasRoom(i, q)
                ) k = q
                n++
            }
            if (face) {
                n = 0
                while (k < 0 && n < faceQ.size) {
                    val q = faceQ[n]
                    if (q != lastFace && ok(q) && hasRoom(i, q)) {
                        k = q
                        faceQ.removeAt(n)
                        faceQ += q
                    }
                    n++
                }
            } else {
                lru.clear()
                for (q in 0 until np) lru += q
                lru.sortWith { a, b ->
                    val ta = (a < nt) == lastThird
                    val tb = (b < nt) == lastThird
                    if (ta != tb) (if (tb) -1 else 1) else used[a].compareTo(used[b])
                }
                n = 0
                while (k < 0 && n < lru.size) {
                    if (ok(lru[n]) && fresh(lru[n])) k = lru[n]
                    n++
                }
            }
            n = 0
            while (!real && k < 0 && n < thirdQ.size) {
                if (ok(thirdQ[n]) && fresh(thirdQ[n])) k = thirdQ[n]
                n++
            }
            if (k < 0) {
                fun ranks(a: Int, b: Int): Boolean {
                    if ((a != avoid) != (b != avoid)) return a != avoid
                    val sa = min(seen[a], shotApart)
                    val sb = min(seen[b], shotApart)
                    if (sa != sb) return sa > sb
                    val wa = min(two[a], shotApart)
                    val wb = min(two[b], shotApart)
                    if (wa != wb) return wa > wb
                    return calm[a] > calm[b]
                }
                fun can(q: Int): Boolean = fit(q) && (!real || q >= nt) && (!(real || high) || q != lastFace)
                var any = false
                for (q in 0 until np) any = any || can(q)
                for (q in 0 until np) if ((!any || can(q)) && (!high || q != lastFace)) k = if (k < 0 || ranks(q, k)) q else k
            }
            if (k >= 0 && !face) {
                used[k] = clock++
                lastThird = k < nt
            }
            if ((face || high) && k >= 0) lastFace = k
            return k
        }
        for (j in shots.indices) {
            var s = shots[j]
            if (s.kind == MvScene.Intro || s.kind == MvScene.Gap || s.kind == MvScene.Outro) {
                if (s.kind == MvScene.Outro) {
                    s.sign = if (last != 0) -last else 1
                    last = s.sign
                }
                continue
            }
            if (s.kind == MvScene.Floor) {
                val b = shots[j - 1]
                val x = if (b.kind == MvScene.Floor) b.sx else if (b.dir < 0) lo else if (b.dir > 0) g - lo else g / TWO
                s.sx = if (x * TWO <= g) g - lo else lo
                s.z = least
                continue
            }
            if (s.kind == MvScene.Entry || s.kind == MvScene.Half) {
                last = s.sign
                if (s.kind == MvScene.Half && j > 0 && shots[j - 1].kind == MvScene.Entry && walks(s)) {
                    val k = choose(j, true)
                    s.sx = if (k < 0) g / TWO else poolX[k]
                    s.sy = if (k < 0) g / TWO else poolY[k]
                } else if (pivots(j)) {
                    shots[j] = pivot(shots[j - 1], s)
                }
                continue
            }
            if (s.kind == MvScene.Face && walks(s) && faceQ.isNotEmpty() && faceQ.none { it != lastFace && hasRoom(j, it) }) {
                s.kind = MvScene.White
                s.move = 1
                s.dir = if (s.sec >= 0 && verseOf[s.sec] % TWO != 0) -1 else 1
                s.tall = max(1, tallest(j))
            }
            val k = if (walks(s)) choose(j, s.kind == MvScene.Face) else -1
            if (k >= 0) {
                s = dress(j, k)
                shots[j] = s
            } else {
                s.sx = g / TWO
                s.sy = g / TWO
                s.tx = g / TWO
                s.ty = g / TWO
            }
            if (s.kind == MvScene.Face) {
                lastPan = j
                for (q in faceQ) if (poolX[q] == s.tx && poolY[q] == s.ty) lastFace = q
            }
            if (s.move == TILT) {
                s.dir = if (tilts++ % TWO != 0) 1 else -1
            } else if (!s.chorus) {
                s.move = 1
                s.dir = if (s.sec >= 0 && verseOf[s.sec] % TWO != 0) -1 else 1
            }
        }
        for (s in shots) {
            if (s.kind != MvScene.Entry && s.kind != MvScene.Half) continue
            poseAt(s, s.at)
            s.ax = ps.ax / one
            s.ay = ps.ay / one
            s.anchored = true
        }
        return shots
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

    fun pose(p: MvPlan?, takes: List<MvTake>, pos: Long, o: MvPose) {
        o.put(g / TWO, g / TWO, sw / TWO, sh / TWO, mvRest, 0.0)
        if (p == null || p.sections.isEmpty() || pos < 0 || takes.isEmpty() || pos < takes[0].at) return
        var lo0 = 0
        var hi0 = takes.size
        while (lo0 < hi0) {
            val mid = (lo0 + hi0) ushr 1
            if (pos < takes[mid].at) hi0 = mid else lo0 = mid + 1
        }
        val s = takes[lo0 - 1]
        val t = (pos - s.at).toDouble()
        val d = max(1L, s.end - s.at).toDouble()
        val hx = sw / (TWO * mvRest)
        val hy = sh / (TWO * mvRest)
        val cx = clamp(s.sx, hx, g - hx)
        val shot = when (s.kind) {
            MvScene.Gap -> MvShot.Gap
            MvScene.Floor -> MvShot.Floor
            MvScene.Face -> MvShot.Face
            MvScene.Outro -> MvShot.Outro
            MvScene.Entry -> MvShot.Entry
            MvScene.Half -> MvShot.Half
            MvScene.Intro -> MvShot.Intro
            MvScene.White -> if (s.move == TILT) MvShot.Tilt else if (s.move == 1) MvShot.Pan else MvShot.Hold
        }
        when (shot) {
            MvShot.Gap, MvShot.Outro -> {
                val r = if (s.kind == MvScene.Outro) s.sign * rollDeg * lean(t) else 0.0
                val c = abs(cos(Math.toRadians(r)))
                val n = abs(sin(Math.toRadians(r)))
                val fill = max(sw * c + sh * n, sw * n + sh * c) / g
                val e = max(1.0, d * pull)
                val q = if (d < shotMin) 0.0 else min(1.0, (1 - exp(-t / e)) / (1 - exp(-d / e)))
                val sc = exp(ln(mvRest) + (ln(fill) - ln(mvRest)) * q)
                val z = max(fill, sc)
                val hb = (sw * c + sh * n) / (TWO * z)
                val x = g / TWO + s.dir * (g / TWO - sw / (TWO * least)) * q
                o.put(if (hb * TWO >= g) g / TWO else clamp(x, hb, g - hb), g / TWO, sw / TWO, sh / TWO, z, r)
            }
            MvShot.Entry, MvShot.Half -> {
                var ax = s.ax
                var ay = s.ay
                if (!s.anchored) {
                    ax = sw / TWO + mvRest * (s.sx - within(if (s.to) s.tx else s.sx, hx))
                    ay = sh / TWO + mvRest * (s.sy - within(if (s.to) s.ty else s.sy, hy))
                    for (round in 0 until ROUNDS) {
                        var dx = 0.0
                        var dy = 0.0
                        for (k in 0..probes.size) {
                            val u = if (k < probes.size) probes[k] else d
                            val sc = scaleAt(u)
                            val r = Math.toRadians(s.sign * rollDeg * lean(u))
                            val c = cos(r)
                            val n = sin(r)
                            for (qi in 0..1) for (qj in 0..1) {
                                val vx = (qi * sw - ax) / sc
                                val vy = (qj * sh - ay) / sc
                                val px = s.sx + c * vx - n * vy
                                val py = s.sy + n * vx + c * vy
                                dx = if (px < 0) min(dx, px) else if (px > g) max(dx, px - g) else dx
                                dy = if (py < 0) min(dy, py) else if (py > g) max(dy, py - g) else dy
                            }
                        }
                        if (abs(dx) < SNUG && abs(dy) < SNUG) break
                        ax += dx * mvRest
                        ay += dy * mvRest
                    }
                }
                o.put(s.sx, s.sy, ax, ay, scaleAt(t), s.sign * rollDeg * lean(t))
            }
            MvShot.Face -> {
                val z = mvRest * reframe
                val hw = sw / (TWO * z)
                val hh = sh / (TWO * z)
                val up = above / z
                val x0 = within(s.sx, hw)
                val y0 = within(s.sy + up, hh)
                val x1 = within(s.tx, hw)
                val y1 = within(s.ty + up, hh)
                val dist = hypot(x1 - x0, y1 - y0)
                val lift = ramp * rate / z
                val bump = lift * ends(d, d)
                val share = if (bump > dist) dist / bump else 1.0
                val run = (dist - share * bump) * t / d + share * lift * ends(t, d)
                val q = if (dist > 0) min(1.0, run / dist) else 0.0
                o.put(x0 + (x1 - x0) * q, y0 + (y1 - y0) * q, sw / TWO, sh / TWO, z, 0.0)
            }
            MvShot.Intro, MvShot.Tilt -> {
                val room = max(0.0, g - sh / mvRest)
                val dist = min(travel / mvRest, room)
                val run = dist * (1 - exp(-t / tiltTau))
                val dr = if (s.sy * TWO < g) 1 else if (s.sy * TWO > g) -1 else s.dir
                o.put(cx, (if (dr < 0) g - hy else hy) + dr * min(room, run), sw / TWO, sh / TWO, mvRest, 0.0)
            }
            MvShot.Floor, MvShot.Pan -> {
                val z = if (s.z > 0) s.z else mvRest
                val hw = sw / (TWO * z)
                val hh = sh / (TWO * z)
                val x = within(s.sx, hw)
                val y = within(s.sy + (if (s.z > 0) 0.0 else above / z), hh)
                val v = rate / z
                val dr = if (x <= hw + SNUG) 1 else if (x >= g - hw - SNUG) -1 else s.dir
                val room = max(0.0, if (dr > 0) g - hw - x else x - hw)
                o.put(x + dr * min(room, v * t + ramp * v * ends(t, d)), y, sw / TWO, sh / TWO, z, 0.0)
            }
            MvShot.Hold -> o.put(s.sx, s.sy, sw / TWO + mvRest * (s.sx - within(s.sx, hx)), sh / TWO + mvRest * (s.sy - within(s.sy, hy)), mvRest, 0.0)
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
    if (subs.size / TWO == 1) {
        subs += if (subs[0] * TWO < g) g * FIVE / SIXTHS else g / SIXTHS
        subs += g / TWO
    }
    val subjects = if (subs.size / TWO < TWO) intArrayOf(g / SIXTHS, g / TWO, g * FIVE / SIXTHS, g / TWO) else subs.toIntArray()
    val thirds = intArrayOf(
        g / THIRDS, g / THIRDS, g * TWO / THIRDS, g * TWO / THIRDS, g * TWO / THIRDS, g / THIRDS,
        g / THIRDS, g * TWO / THIRDS, g / TWO, g / THIRDS, g / TWO, g * TWO / THIRDS,
    )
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
    val nt = thirds.size / TWO
    val card = LongArray(nt + subjects.size / TWO)
    for (k in card.indices) {
        val q = if (k < nt) thirds else subjects
        val at = TWO * (if (k < nt) k else k - nt)
        card[k] = under(q[at].toDouble(), q[at + 1].toDouble(), mvRest)
    }
    val ends = longArrayOf(under(lo, gd / TWO, least), under(gd - lo, gd / TWO, least))
    return MvWalk(subjects, thirds, card, ends)
}
