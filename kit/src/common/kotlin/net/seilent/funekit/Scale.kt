package net.seilent.funekit

import net.seilent.funekit.core.decimalHalfUp
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.gen.TokBoard
import net.seilent.funekit.gen.TokFit
import net.seilent.funekit.gen.TokLandscape
import net.seilent.funekit.kit.home.HomeLay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class Nav { Buttons, Gesture, None }

enum class Surface { Home, Page, NowPlaying, Lyrics, Saver }

class Insets(val left: Int, val top: Int, val right: Int, val bottom: Int)

class Dpi(
    val x: Float,
    val y: Float,
    val stable: Int,
    val modeW: Int,
    val modeH: Int,
    val modeSizes: Int,
    val logicalW: Int,
    val logicalH: Int,
)

class Window(
    val widthPx: Int,
    val heightPx: Int,
    val sdk: Int,
    val statusBars: Insets,
    val navigationBars: Insets,
    val systemGestures: Insets,
    val cutout: Insets,
    val ime: Insets,
    val dpi: Dpi? = null,
)

class Scale(
    val ppu: Float,
    val stdPpu: Float,
    val w: Float,
    val h: Float,
    val stdH: Float,
    val left: Int,
    val widthPx: Int,
    val heightPx: Int,
    val board: TokBoard.Board,
    val nav: Nav,
    val navOn: Boolean,
    val stdContentBottom: Float,
    val edgeBack: Boolean,
    val bottomSwipe: Boolean,
    val statusBar: Boolean,
    val stdStatusOverlap: Float,
    val stdNavOverlap: Float,
    val stdImeTop: Float?,
    val fit: Scale? = null,
    val coast: Boolean = false,
    val headerDrop: Int = 0,
    val landscape: Landscape? = null,
) {
    val touchPpu: Float get() = fit?.stdPpu ?: stdPpu
    val canvasW: Float get() = when {
        landscape == null -> Tok.canvasW
        widthPx == px(TokLandscape.canvasW, stdPpu) -> TokLandscape.canvasW
        else -> w
    }
    val perspective: Float get() = landscape?.let { it.motion_perspective * canvasW / TokLandscape.canvasW } ?: Tok.motion_perspective
    val homeLay: HomeLay by lazy(LazyThreadSafetyMode.NONE) { HomeLay(this) }
    val minStem: Long = fx(board.minStemPx)
}

private const val FX = 65536f
private const val FX_BITS = 16
private const val HALF = 2f
const val A105_PPI = 407.94f
private const val DEADBAND = 0.9f
private const val FLOOR = 0.5f
private const val AXIS = 1.1f
private const val NEAR = 1f
private const val DENSITY_LOW = 120
private const val DENSITY_140 = 140
private const val DENSITY_MEDIUM = 160
private const val DENSITY_180 = 180
private const val DENSITY_200 = 200
private const val DENSITY_TV = 213
private const val DENSITY_220 = 220
private const val DENSITY_HIGH = 240
private const val DENSITY_260 = 260
private const val DENSITY_280 = 280
private const val DENSITY_300 = 300
private const val DENSITY_XHIGH = 320
private const val DENSITY_340 = 340
private const val DENSITY_360 = 360
private const val DENSITY_390 = 390
private const val DENSITY_400 = 400
private const val DENSITY_420 = 420
private const val DENSITY_440 = 440
private const val DENSITY_450 = 450
private const val DENSITY_XXHIGH = 480
private const val DENSITY_520 = 520
private const val DENSITY_560 = 560
private const val DENSITY_600 = 600
private const val DENSITY_XXXHIGH = 640
private const val SDK_Q = 29

private val buckets = intArrayOf(
    DENSITY_LOW, DENSITY_140, DENSITY_MEDIUM, DENSITY_180,
    DENSITY_200, DENSITY_TV, DENSITY_220, DENSITY_HIGH,
    DENSITY_260, DENSITY_280, DENSITY_300, DENSITY_XHIGH,
    DENSITY_340, DENSITY_360, DENSITY_390, DENSITY_400,
    DENSITY_420, DENSITY_440, DENSITY_450, DENSITY_XXHIGH,
    DENSITY_520, DENSITY_560, DENSITY_600, DENSITY_XXXHIGH,
)

fun px(u: Float, ppu: Float): Int = (u * ppu).roundToInt()

fun textPx(size: Float, ppu: Float, minTextPx: Float): Int = max(minTextPx, size * ppu).roundToInt()

fun fx(u: Float): Long = decimalHalfUp(u, FX)

fun fxU(v: Long): Float = (v.toDouble() / FX).toFloat()

fun fxInt(v: Int): Long = v.toLong() shl FX_BITS

fun fxDiv(a: Long, b: Long): Long = (a shl FX_BITS) / b

fun fxMul(a: Long, b: Long): Long = a * b shr FX_BITS

fun fxProgress(e: Long, d: Long): Long = if (d > 0) fxDiv(e, d).coerceIn(0L, fxInt(1)) else fxInt(1)

fun fxOfPx(px: Float, ppu: Long): Long = fxDiv((px.toDouble() * FX).roundToLong(), ppu)

fun px64(u: Long, ppu: Long): Int = (((u * ppu shr FX_BITS) + (1L shl (FX_BITS - 1))) shr FX_BITS).toInt()

fun navMode(w: Window): Nav {
    val g = w.systemGestures
    val n = w.navigationBars
    return when {
        w.sdk >= SDK_Q && (g.left > n.left || g.right > n.right) -> Nav.Gesture
        n.left > 0 || n.top > 0 || n.right > 0 || n.bottom > 0 -> Nav.Buttons
        else -> Nav.None
    }
}

enum class DpiReject { Value, Axis, Stable, Bucket, Modes, Size }

fun dpiReject(d: Dpi): DpiReject? = when {
    !(d.x > 0f && d.y > 0f && d.x.isFinite() && d.y.isFinite()) -> DpiReject.Value
    max(d.x, d.y) > AXIS * min(d.x, d.y) -> DpiReject.Axis
    abs(d.x - d.stable) <= NEAR -> DpiReject.Stable
    buckets.any { abs(d.x - it) <= NEAR } -> DpiReject.Bucket
    d.modeSizes > 1 -> DpiReject.Modes
    min(d.modeW, d.modeH) <= 0 || min(d.logicalW, d.logicalH) <= 0 -> DpiReject.Size
    else -> null
}

fun appPpi(d: Dpi): Float? = if (dpiReject(d) != null) null else d.x * min(d.logicalW, d.logicalH) / min(d.modeW, d.modeH)

private fun physicalPpu(d: Dpi?, fit: Float): Float? {
    val ppi = d?.let(::appPpi) ?: return null
    val phys = TokBoard.a105.u * ppi / A105_PPI
    val p = fx(phys)
    return if (p < fx(fit * DEADBAND) && p >= fx(fit * FLOOR)) phys else null
}

private fun pagePpu(w: Window, fit: Float): Float? {
    if (w.widthPx / Tok.canvasW > w.heightPx / TokBoard.v1.canvasH) return null
    return physicalPpu(w.dpi, fit)
}

private fun phonePanel(d: Dpi?): Boolean {
    if (d == null) return false
    val fit = min(min(d.logicalW, d.logicalH) / Tok.canvasW, max(d.logicalW, d.logicalH) / TokBoard.v1.canvasH)
    return physicalPpu(d, fit) != null
}

private fun build(
    w: Window,
    nav: Nav,
    surface: Surface,
    stdPpu: Float,
    widthPx: Int,
    left: Int,
    board: TokBoard.Board,
    fit: Scale?,
    coast: Boolean,
    landscape: Landscape? = null,
): Scale {
    val stdH = w.heightPx / stdPpu
    val navOn = nav == Nav.Buttons && w.navigationBars.bottom > 0 && surface != Surface.Home && surface != Surface.Saver
    return Scale(
        ppu = stdPpu,
        stdPpu = stdPpu,
        w = widthPx / stdPpu,
        h = stdH,
        stdH = stdH,
        left = left,
        widthPx = widthPx,
        heightPx = w.heightPx,
        board = board,
        nav = nav,
        navOn = navOn,
        stdContentBottom = if (navOn) (w.heightPx - w.navigationBars.bottom) / stdPpu else stdH,
        edgeBack = nav != Nav.Gesture,
        bottomSwipe = nav != Nav.Gesture,
        statusBar = surface == Surface.Home || surface == Surface.Page,
        stdStatusOverlap = max(0f, w.statusBars.top / stdPpu - (Tok.statusTop + Tok.statusHeight)),
        stdNavOverlap = if (nav == Nav.Buttons && !navOn) max(0f, w.navigationBars.bottom / stdPpu - Tok.navH) else 0f,
        stdImeTop = if (w.ime.bottom > 0) (w.heightPx - w.ime.bottom) / stdPpu else null,
        fit = fit,
        coast = coast,
        landscape = landscape,
    )
}

private fun sideL(w: Window): Int = max(w.navigationBars.left, w.cutout.left)

private fun sideR(w: Window): Int = max(w.navigationBars.right, w.cutout.right)

private fun centred(w: Window, widthPx: Int): Int =
    if (widthPx < w.widthPx) sideL(w) + ((w.widthPx - sideL(w) - sideR(w) - widthPx) / HALF).roundToInt() else 0

private fun landscapeScale(w: Window, nav: Nav, surface: Surface): Scale {
    val widthPx = w.widthPx - sideL(w) - sideR(w)
    val stdPpu = min(widthPx / TokLandscape.canvasW, w.heightPx / TokBoard.pb.canvasH)
    val at = TokLandscape.At(w.heightPx / stdPpu, stdPpu)
    return build(w, nav, surface, stdPpu, widthPx, sideL(w), at, null, phonePanel(w.dpi), at)
}

fun scale(w: Window, nav: Nav, surface: Surface, wide: Boolean = false): Scale {
    if (wide && w.widthPx > w.heightPx) return landscapeScale(w, nav, surface)
    val stdPpu = min(w.widthPx / Tok.canvasW, w.heightPx / TokBoard.v1.canvasH)
    val widthPx = min(w.widthPx, px(Tok.canvasW, stdPpu))
    val left = centred(w, widthPx)
    val board = TokFit.at(w.heightPx / stdPpu, stdPpu)
    val coast = phonePanel(w.dpi)
    val ww = w.widthPx - sideL(w) - sideR(w)
    if (wide && widthPx < ww && (surface == Surface.Home || surface == Surface.Page)) {
        return build(w, nav, surface, stdPpu, ww, sideL(w), board, null, coast)
    }
    val fit = build(w, nav, surface, stdPpu, widthPx, left, board, null, coast)
    if (surface != Surface.Page) return fit
    val page = pagePpu(w, stdPpu) ?: return fit
    return build(w, nav, surface, page, w.widthPx, 0, TokFit.at(w.heightPx / page, page, board), fit, coast)
}

fun Scale.kept(): Scale {
    val b = fit ?: this
    return Scale(
        ppu = b.stdPpu,
        stdPpu = b.stdPpu,
        w = b.widthPx / b.stdPpu,
        h = b.heightPx / b.stdPpu,
        stdH = b.stdH,
        left = b.left,
        widthPx = b.widthPx,
        heightPx = b.heightPx,
        board = b.board,
        nav = b.nav,
        navOn = b.navOn,
        stdContentBottom = b.stdContentBottom,
        edgeBack = b.edgeBack,
        bottomSwipe = b.bottomSwipe,
        statusBar = b.statusBar,
        stdStatusOverlap = b.stdStatusOverlap,
        stdNavOverlap = b.stdNavOverlap,
        stdImeTop = b.stdImeTop,
        coast = coast,
        headerDrop = headerDrop,
        landscape = b.landscape,
    )
}

fun Scale.dropped(d: Int): Scale = Scale(
    ppu = ppu,
    stdPpu = stdPpu,
    w = w,
    h = h - d / ppu,
    stdH = stdH - d / ppu,
    left = left,
    widthPx = widthPx,
    heightPx = heightPx - d,
    board = board,
    nav = nav,
    navOn = navOn,
    stdContentBottom = stdContentBottom - d / stdPpu,
    edgeBack = edgeBack,
    bottomSwipe = bottomSwipe,
    statusBar = statusBar,
    stdStatusOverlap = stdStatusOverlap,
    stdNavOverlap = stdNavOverlap,
    stdImeTop = stdImeTop?.let { it - d / stdPpu },
    fit = fit?.dropped(d),
    coast = coast,
    headerDrop = d,
    landscape = landscape,
)

fun Scale.narrowed(x: Int): Scale = Scale(
    ppu = ppu,
    stdPpu = stdPpu,
    w = w - x / ppu,
    h = h,
    stdH = stdH,
    left = left + x,
    widthPx = widthPx - x,
    heightPx = heightPx,
    board = board,
    nav = nav,
    navOn = navOn,
    stdContentBottom = stdContentBottom,
    edgeBack = edgeBack,
    bottomSwipe = bottomSwipe,
    statusBar = statusBar,
    stdStatusOverlap = stdStatusOverlap,
    stdNavOverlap = stdNavOverlap,
    stdImeTop = stdImeTop,
    fit = fit?.narrowed(x),
    coast = coast,
    headerDrop = headerDrop,
    landscape = landscape,
)

fun keptU(u: Float, s: Scale): Long {
    val v = fx(u)
    val ppu = fx(s.ppu)
    val std = fx(s.stdPpu)
    return if (ppu == std) v else fxDiv(fxInt(px64(v, std)), ppu)
}

fun keptExact(u: Float, s: Scale): Long {
    val v = fx(u)
    val ppu = fx(s.ppu)
    val std = fx(s.stdPpu)
    return if (ppu == std) v else ((fxMul(v, std) shl FX_BITS) + ppu - 1) / ppu
}
