package net.seilent.funekit.kit.saver.mv

import net.seilent.funekit.fx
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.saver.A256
import net.seilent.funekit.kit.saver.ONE
import net.seilent.funekit.kit.saver.SaverRect
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

private const val BYTE_TOP = 255.0
private const val LIN_KNEE = 0.04045
private const val LIN_SLOPE = 12.92
private const val LIN_OFF = 0.055
private const val LIN_SCALE = 1.055
private const val LIN_POW = 2.4
private const val GAM_KNEE = 0.0031308
private const val LAB_E = 216.0 / 24389
private const val LAB_K = 24389.0 / 27
private const val LAB_16 = 16.0
private const val LAB_116 = 116.0
private const val LAB_500 = 500.0
private const val LAB_200 = 200.0
private const val LAB_27 = 27.0
private const val LAB_24389 = 24389.0
private const val XR = 0.4124564
private const val XG = 0.3575761
private const val XB = 0.1804375
private const val YR = 0.2126729
private const val YG = 0.7151522
private const val YB = 0.0721750
private const val ZR = 0.0193339
private const val ZG = 0.1191920
private const val ZB = 0.9503041
private const val WX = 0.95047
private const val WZ = 1.08883
private const val RX = 3.2404542
private const val RY = -1.5371385
private const val RZ = -0.4985314
private const val GX = -0.9692660
private const val GY = 1.8760108
private const val GZ = 0.0415560
private const val BX = 0.0556434
private const val BY = -0.2040259
private const val BZ = 1.0572252
private const val FLARE = 0.05
private const val LCH_TRIES = 40
private const val LCH_SHRINK = 0.9
private const val GAMUT = 1e-6
private const val L_BYTE = 2.55
private const val AB_MID = 128.0
private const val CELLS = 60
private const val CELL_MIN = 2
private const val R_SHIFT = 16
private const val G_SHIFT = 8
private const val BYTE = 0xFF
private const val TWO = 2
private const val BLUE = 2
private const val FAR = 1e9
private const val TURN = 360.0
private const val STEP_MIN = 0.5
internal const val PATH_MS = 100L
private const val PATH_STEPS = 16L
private const val THREE = 3
private const val MID = 0.5
private const val RGB_MASK = 0xFFFFFFL
private const val HALF_TURN = 180.0

private val full = A256.toInt()
private val one = ONE.toDouble()
internal val mvContrastFloor = fx(Tok.mvContrast) / one
private val darkL = fx(Tok.mvDarkL) / one
private val darkFlat = fx(Tok.mvDarkFlat) / one
private val darkC = fx(Tok.mvDarkC) / one
private val darkCOver = fx(Tok.mvDarkCOver) / one
private val darkL0 = fx(Tok.mvDarkL0) / one
private val darkMin = fx(Tok.mvDarkMin) / one
private val darkStep = fx(Tok.mvDarkStep) / one
private val haloDark = fx(Tok.mvHaloDark) / one
private val haloU = fx(Tok.mvHalo)
private val haloFadeU = fx(Tok.mvHaloFade)
private val noExpo = MvExpo()
internal val mvWhiteRgb = (Tok.color_mvWhite and RGB_MASK).toInt()
private val shadeRgb = (Tok.color_black and RGB_MASK).toInt()

private val linTable = DoubleArray(BYTE + 1) { lin(it.toDouble()) }

private fun lin(c: Double): Double {
    val v = c / BYTE_TOP
    return if (v <= LIN_KNEE) v / LIN_SLOPE else ((v + LIN_OFF) / LIN_SCALE).pow(LIN_POW)
}

private fun gam(l: Double): Double {
    val v = l.coerceIn(0.0, 1.0)
    return BYTE_TOP * if (v <= GAM_KNEE) LIN_SLOPE * v else LIN_SCALE * v.pow(1 / LIN_POW) - LIN_OFF
}

private fun labF(t: Double): Double = if (t > LAB_E) cbrt(t) else (LAB_K * t + LAB_16) / LAB_116

private fun labR(f: Double): Double = if (f * f * f > LAB_E) f * f * f else (LAB_116 * f - LAB_16) * LAB_27 / LAB_24389

internal class Lab(var l: Double = 0.0, var a: Double = 0.0, var b: Double = 0.0) {
    fun set(l: Double, a: Double, b: Double): Lab {
        this.l = l
        this.a = a
        this.b = b
        return this
    }
}

private fun toLab(r: Double, g: Double, b: Double, o: Lab): Lab {
    val x = XR * r + XG * g + XB * b
    val y = YR * r + YG * g + YB * b
    val z = ZR * r + ZG * g + ZB * b
    val fx0 = labF(x / WX)
    val fy = labF(y)
    val fz = labF(z / WZ)
    return o.set(LAB_116 * fy - LAB_16, LAB_500 * (fx0 - fy), LAB_200 * (fy - fz))
}

private fun fromLab(l: Double, a: Double, b: Double, out: DoubleArray) {
    val fy = (l + LAB_16) / LAB_116
    val fx0 = fy + a / LAB_500
    val fz = fy - b / LAB_200
    val x = WX * labR(fx0)
    val y = labR(fy)
    val z = WZ * labR(fz)
    out[0] = RX * x + RY * y + RZ * z
    out[1] = GX * x + GY * y + GZ * z
    out[BLUE] = BX * x + BY * y + BZ * z
}

private fun yOf(c: Int): Double = YR * linTable[c shr R_SHIFT and BYTE] + YG * linTable[c shr G_SHIFT and BYTE] + YB * linTable[c and BYTE]

private fun contrast(y1: Double, y2: Double): Double = (max(y1, y2) + FLARE) / (min(y1, y2) + FLARE)

internal fun mvOn(p: MvPick, on: MvPick): Double {
    val y = yOf(p.ink)
    if (p.dark) return if (on.dark) contrast(y, labR((on.lo + LAB_16) / LAB_116)) else 0.0
    return contrast(y, lin(gam(labR((on.hi + LAB_16) / LAB_116))) * (1 - p.haloA / A256.toDouble()))
}

private fun lch(l: Double, c0: Double, h: Double, rgb: DoubleArray): Int {
    var c = c0
    for (k in 0 until LCH_TRIES) {
        fromLab(l, c * cos(h), c * sin(h), rgb)
        if (min(rgb[0], min(rgb[1], rgb[BLUE])) >= -GAMUT && max(rgb[0], max(rgb[1], rgb[BLUE])) <= 1 + GAMUT) break
        c *= LCH_SHRINK
    }
    fun q(v: Double): Int = gam(v).roundToInt()
    return (q(rgb[0]) shl R_SHIFT) or (q(rgb[1]) shl G_SHIFT) or q(rgb[BLUE])
}

class MvLab internal constructor(internal val cell: Int, internal val w: Int, internal val h: Int, internal val lab: ByteArray)

internal fun mvLabCell(frameW: Int): Int = max(CELL_MIN, frameW / CELLS)

class MvLabRows(width: Int, height: Int, frameW: Int) {
    val cell = mvLabCell(frameW)
    private val w = width / cell
    private val h = height / cell
    private val vw = min(w * cell, width)
    private val vh = min(h * cell, height)
    private val col = IntArray(vw) { min(w - 1, it / cell) }
    private val sum = DoubleArray(THREE * w * h)
    private val count = IntArray(w * h)

    fun row(px: IntArray, y: Int) {
        if (y >= vh) return
        val o = min(h - 1, y / cell) * w
        for (x in 0 until vw) {
            val c = o + col[x]
            val p = px[x]
            sum[THREE * c] += linTable[p shr R_SHIFT and BYTE]
            sum[THREE * c + 1] += linTable[p shr G_SHIFT and BYTE]
            sum[THREE * c + BLUE] += linTable[p and BYTE]
            count[c]++
        }
    }

    fun lab(): MvLab {
        val n = w * h
        val lab = ByteArray(THREE * n)
        val v = Lab()
        for (c in 0 until n) {
            val k = if (count[c] > 0) 1.0 / count[c] else 0.0
            toLab(sum[THREE * c] * k, sum[THREE * c + 1] * k, sum[THREE * c + BLUE] * k, v)
            lab[THREE * c] = (v.l.coerceIn(0.0, LAB_116 - LAB_16) * L_BYTE).roundToLong().toByte()
            lab[THREE * c + 1] = (v.a + AB_MID).coerceIn(0.0, BYTE_TOP).roundToLong().toByte()
            lab[THREE * c + BLUE] = (v.b + AB_MID).coerceIn(0.0, BYTE_TOP).roundToLong().toByte()
        }
        return MvLab(cell, w, h, lab)
    }
}

internal class MvPick {
    var ink = mvWhiteRgb
    var halo = shadeRgb
    var haloA = 0
    var dark = false
    var l = 0.0
    var hue = 0.0
    var chroma = 0.0
    var lo = 0.0
    var hi = 0.0
    var contrast = 0.0
    var ring0 = 0.0
    var ring1 = 0.0
}

internal class MvScratch {
    var ls = DoubleArray(1)
        private set
    var as0 = DoubleArray(1)
        private set
    var bs = DoubleArray(1)
        private set
    var med = DoubleArray(1)
        private set
    var hit = BooleanArray(0)
        private set
    val rgb = DoubleArray(THREE)
    val uv = DoubleArray(TWO)
    val m = Lab()
    val here = Lab()
    val tmp = Lab()
    val poses = ArrayList<MvPose>()
    val ex = ArrayList<MvExpo>()
    var at = LongArray((PATH_STEPS + 1).toInt())
        private set
    var times = 0
        private set

    fun fit(cells: Int) {
        val n = max(1, cells)
        if (ls.size < n) {
            ls = DoubleArray(n)
            as0 = DoubleArray(n)
            bs = DoubleArray(n)
            med = DoubleArray(n)
        }
        if (hit.size < cells) hit = BooleanArray(cells)
    }

    fun clearTimes() {
        times = 0
    }

    fun time(x: Long) {
        if (times == at.size) at = at.copyOf(at.size * TWO)
        at[times++] = x
    }

    fun pose(k: Int): MvPose {
        while (poses.size <= k) poses += MvPose()
        return poses[k]
    }

    fun expo(k: Int): MvExpo {
        while (ex.size <= k) ex += MvExpo()
        return ex[k]
    }
}

private fun median(v: DoubleArray, n: Int, s: DoubleArray): Double {
    v.copyInto(s, 0, 0, n)
    s.sort(0, n)
    return s[n / TWO]
}

internal fun mvGain(f: MvFrame, r: SaverRect): Double {
    if (r.x1 <= r.x0 || r.y1 <= r.y0) return 1.0
    var gx = 0.0
    var gy = 0.0
    for (x in r.x0 until r.x1) gx += 1 - mvEdge(x + MID, f.h / TWO.toDouble(), f.w.toDouble(), f.h.toDouble())
    for (y in r.y0 until r.y1) gy += 1 - mvEdge(f.w / TWO.toDouble(), y + MID, f.w.toDouble(), f.h.toDouble())
    return gx / (r.x1 - r.x0) * gy / (r.y1 - r.y0)
}

internal fun mvPick(f: MvFrame, j: MvLab?, boxes: List<SaverRect>, poses: List<MvPose>, ex: List<MvExpo>, n: Int, bg: Int, sc: MvScratch): MvPick {
    var bx0 = Int.MAX_VALUE
    var by0 = Int.MAX_VALUE
    var bx1 = Int.MIN_VALUE
    var by1 = Int.MIN_VALUE
    for (b in boxes) {
        bx0 = min(bx0, b.x0)
        by0 = min(by0, b.y0)
        bx1 = max(bx1, b.x1)
        by1 = max(by1, b.y1)
    }
    val gain = if (boxes.isEmpty()) 1.0 else mvGain(f, SaverRect(bx0, by0, bx1, by1)).coerceIn(0.0, 1.0)
    val rgb = sc.rgb
    fun gained(l: Double, a: Double, b: Double, e: MvExpo, out: Lab): Lab {
        fromLab(l, a, b, rgb)
        fun k(v: Double): Double = lin((gam(v) * (e.gain / A256.toDouble()) + e.lift).coerceIn(0.0, BYTE_TOP) * gain)
        return toLab(k(rgb[0]), k(rgb[1]), k(rgb[BLUE]), out)
    }
    fun labOf(c: Int, out: Lab): Lab = toLab(linTable[c shr R_SHIFT and BYTE], linTable[c shr G_SHIFT and BYTE], linTable[c and BYTE], out)
    fun yOfL(l: Double): Double = labR((l + LAB_16) / LAB_116)
    var lo = FAR
    var hi = -FAR
    val m = sc.m.set(FAR, 0.0, 0.0)
    val cells = if (j != null) j.w * j.h else 0
    sc.fit(cells)
    val ls = sc.ls
    val as0 = sc.as0
    val bs = sc.bs
    val hit = sc.hit
    val uv = sc.uv
    for (i in 0 until n) {
        val ps = poses[i]
        val e = if (i < ex.size) ex[i] else noExpo
        var c = 0
        if (j != null) {
            hit.fill(false, 0, cells)
            val whole = max(1, (j.cell * ps.scale / one).roundToInt())
            val step = max(1, whole / TWO)
            for (b in boxes) {
                var y = b.y0
                while (y < b.y1) {
                    var x = b.x0
                    while (x < b.x1) {
                        mvUnview(ps, x + MID, y + MID, uv)
                        val cx = (uv[0] / j.cell).toInt().coerceIn(0, j.w - 1)
                        val cy = (uv[1] / j.cell).toInt().coerceIn(0, j.h - 1)
                        val at = cy * j.w + cx
                        if (!hit[at]) {
                            hit[at] = true
                            ls[c] = (j.lab[THREE * at].toInt() and BYTE) / L_BYTE
                            as0[c] = (j.lab[THREE * at + 1].toInt() and BYTE) - AB_MID
                            bs[c] = (j.lab[THREE * at + BLUE].toInt() and BYTE) - AB_MID
                            c++
                        }
                        x += step
                    }
                    y += step
                }
            }
        }
        if (c == 0) {
            val v = labOf(bg, sc.tmp)
            ls[0] = v.l
            as0[0] = v.a
            bs[0] = v.b
            c = 1
        }
        val here = gained(median(ls, c, sc.med), median(as0, c, sc.med), median(bs, c, sc.med), e, sc.here)
        if (here.l < m.l) m.set(here.l, here.a, here.b)
        var mn = FAR
        var mx = -FAR
        for (k in 0 until c) {
            mn = min(mn, ls[k])
            mx = max(mx, ls[k])
        }
        lo = min(lo, gained(mn, 0.0, 0.0, e, sc.tmp).l)
        hi = max(hi, gained(mx, 0.0, 0.0, e, sc.tmp).l)
    }
    if (n == 0) {
        val b = labOf(bg, sc.tmp)
        gained(b.l, b.a, b.b, noExpo, m)
        val l = gained(m.l, 0.0, 0.0, noExpo, sc.tmp).l
        lo = l
        hi = l
    }
    val yg = yOfL(m.l)
    val p = MvPick()
    p.l = m.l
    p.chroma = hypot(m.a, m.b)
    p.hue = (atan2(m.b, m.a) * HALF_TURN / PI + TURN) % TURN
    p.lo = lo
    p.hi = hi
    val ylo = yOfL(p.lo)
    val yhi = yOfL(p.hi)
    if (p.lo >= darkL && p.hi - p.lo <= darkFlat) {
        val c = min(darkC, p.chroma + darkCOver)
        val h = p.hue * PI / HALF_TURN
        val step = max(STEP_MIN, darkStep)
        var l = darkL0
        while (true) {
            p.ink = lch(max(l, darkMin), c, h, rgb)
            p.contrast = contrast(yOf(p.ink), ylo)
            if (p.contrast >= mvContrastFloor || l - step < darkMin) break
            l -= step
        }
        p.dark = p.contrast >= mvContrastFloor
        p.ring0 = 0.0
        p.ring1 = 1.0
    }
    if (!p.dark) {
        p.ink = mvWhiteRgb
        val yw = yOf(p.ink)
        val yf = max(0.0, (yw + FLARE) / mvContrastFloor - FLARE)
        val lf = gam(yf)
        val lmed = gam(yg)
        val lmax = gam(yhi)
        val a = max(haloDark / max(1.0, lmed), if (lmax > lf) 1 - lf / lmax else 0.0).coerceIn(0.0, 1.0)
        p.haloA = min(full, ceil(full * a).toInt())
        p.contrast = contrast(yw, lin(lmax * (1 - p.haloA / A256.toDouble())))
        p.ring0 = max(1.0, f.pxf(haloU))
        p.ring1 = max(p.ring0 + 1, f.pxf(haloFadeU))
    }
    return p
}

internal fun mvPath(p: MvPlan, s: MvSlot, mv: SaverMv, last: MvPose, sc: MvScratch): Int {
    if (s.phrase < 0 || s.phrase >= p.lines.size) {
        sc.pose(0).set(last)
        return 1
    }
    val t0 = p.lines[s.phrase].ms + s.lag
    val off = mv.offIn(p, s.phrase, s.lag)
    val t2 = max(t0, if (mv.outIn(p, s.phrase, s.lag) > 0) off else off - 1)
    val n = ((t2 - t0) / PATH_MS).coerceIn(1L, PATH_STEPS)
    sc.clearTimes()
    for (k in 0..n) sc.time(t0 + (t2 - t0) * k / n)
    mvExpoPeaks(p, t0, t2, sc)
    sc.at.sort(0, sc.times)
    val takes = mv.takes(p)
    for (k in 0 until sc.times) {
        val x = sc.at[k]
        mv.camera.pose(p, takes, x, sc.pose(k))
        mvExpo(p, x, full, sc.expo(k))
    }
    return sc.times
}
