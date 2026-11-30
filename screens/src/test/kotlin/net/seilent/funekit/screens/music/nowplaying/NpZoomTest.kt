package net.seilent.funekit.screens.music.nowplaying

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import net.seilent.funekit.Fonts
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Roles
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.PlayerState
import net.seilent.funekit.api.Row
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.Play
import net.seilent.funekit.kit.StatusInk
import net.seilent.funekit.kit.StatusState
import net.seilent.funekit.kit.StatusText
import net.seilent.funekit.kit.motion.Part
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.np.NpWakeBand
import net.seilent.funekit.kit.npStatus
import net.seilent.funekit.kit.roleStyle
import net.seilent.funekit.kit.statusLine
import net.seilent.funekit.kit.word
import net.seilent.funekit.px
import net.seilent.funekit.scale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class NpZoomTest {
    private val none = Insets(0, 0, 0, 0)
    private val s = scale(Window(W, H, SDK, none, none, none, none, none, null), Nav.None, Surface.NowPlaying, false)
    private val g = NpLayout(s)
    private val density = Density(1f)
    private val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())

    private fun red(side: Int): ImageBitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.RED) }.asImageBitmap()

    private fun statusInk(): StatusInk {
        val box = npStatus(s)
        val line = statusLine(s, box)
        val style = roleStyle(Roles.time, s, density, Ink.white, Tok.alpha_full).merge(Fonts.style(Roles.time, line.textPx, density, Roles.time.tracking * s.ppu))
        val percent = TextMeasurer(fonts, density, LayoutDirection.Ltr).word(BATTERY, Roles.time, style, fonts, density, null, s.board.fontHanMinPx)
        return StatusInk(StatusState("", PERCENT, true, Play.Playing, false, -1, -1), StatusText(null, percent, null), line, s, box)
    }

    private fun paint(art: ImageBitmap?, status: StatusInk?): NpPaint {
        val m = NowPlayingModel()
        m.feed(PlayerState(queueSize = 1, index = 0, track = 1, playing = true))
        m.sync(NpShown.of(listOf(Row(1, Kind.Song, "Song", "Artist", null, durationMs = DURATION))), 0)
        m.resetFocus(0)
        val inks = NpInks(NpMeasure(g, TextMeasurer(fonts, density, LayoutDirection.Ltr), fonts, density, null), m)
        return NpPaint(g, m, listOf(npFlat(g) to inks), { art }, Color.Red, status = { status })
    }

    private fun frame(block: DrawScope.() -> Unit): Bitmap {
        val img = ImageBitmap(W, H)
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(img), Size(W.toFloat(), H.toFloat())) {
            drawRect(Color.Black, Offset.Zero, size)
            block()
        }
        return img.asAndroidBitmap()
    }

    private fun Bitmap.red(x: Int, y: Int) = (getPixel(x, y) shr RED) and BYTE

    private fun Bitmap.lit(x: Int, y: Int) = getPixel(x, y) and RGB != 0

    private fun redRun(b: Bitmap, y: Int): Pair<Int, Int> {
        var x0 = -1
        var x1 = -1
        for (x in 0 until b.width) if (b.red(x, y) > HALF_RED) {
            if (x0 < 0) x0 = x
            x1 = x + 1
        }
        return x0 to x1
    }

    @Test
    fun theWakeBandsCutThePageAtFuneOsEdges() {
        val b = g.wakeBands
        val order = NpWakeBand.entries
        assertEquals("the bands start at the top", 0, b.getValue(NpWakeBand.Top).y0)
        assertEquals("the bands end at the bottom", s.heightPx, b.getValue(NpWakeBand.Rings).y1)
        for (i in 1 until order.size) assertEquals("${order[i]} starts where ${order[i - 1]} ends", b.getValue(order[i - 1]).y1, b.getValue(order[i]).y0)
        for (w in order) assertTrue("$w spans the page", b.getValue(w).x0 == 0 && b.getValue(w).x1 == s.widthPx)
        assertEquals("the top band ends under the back ring", px(Tok.npBackRingY + Tok.npBackRing, g.p), b.getValue(NpWakeBand.Top).y1)
        assertEquals("the art band starts at the art", g.artY, b.getValue(NpWakeBand.Art).y0)
        assertEquals("the art band ends under the bar", g.bar.y1, b.getValue(NpWakeBand.Art).y1)
        assertEquals("the rings band starts above the rings", px(g.ringYU - Tok.npRing / HALVES - Tok.npRingStroke, g.p), b.getValue(NpWakeBand.Rings).y0)
    }

    @Test
    fun aZoomedPartDrawsItsPartScaledAboutItsPointAtItsAlpha() {
        val p = paint(red(g.artSide), null)
        val cx = g.artX + g.artSide / HALVES.toFloat()
        val cy = g.artY + g.artSide / HALVES.toFloat()
        val y = cy.toInt()
        val flat = frame { with(p) { npPartZoom(Part.NpIn, 1f, { NpZoom(1f, 0f, 0f) }, NOW, null) } }
        val (a0, a1) = redRun(flat, y)
        assertEquals("premise: the art row draws the art at its place", g.artX to g.artX + g.artSide, a0 to a1)
        val zoom = frame { with(p) { npPartZoom(Part.NpIn, 1f, { h -> NpZoom(ZOOM, h.artX + h.artSide / HALVES.toFloat(), h.artY + h.artSide / HALVES.toFloat()) }, NOW, null) } }
        val (z0, z1) = redRun(zoom, y)
        assertTrue("the zoomed art is wider by its zoom about its center: $z0 to $z1", abs((z1 - z0) - ZOOM * g.artSide) <= EDGE && abs((z0 + z1) / HALVES.toFloat() - cx) <= EDGE)
        val half = frame { with(p) { npPartZoom(Part.NpIn, HALF_A, { NpZoom(1f, 0f, 0f) }, NOW, null) } }
        assertTrue("the part draws at its alpha: ${half.red(cx.toInt(), y)}", abs(half.red(cx.toInt(), y) - BYTE / HALVES) <= EDGE)
        val off = frame { with(p) { npPartZoom(Part.NpIn, 0f, { NpZoom(1f, 0f, 0f) }, NOW, null) } }
        assertEquals("a part at alpha 0 draws nothing", 0, off.red(cx.toInt(), y))
    }

    @Test
    fun aZoomedBandDrawsItsRowsOfThePageWithoutTheStatusRow() {
        val p = paint(null, statusInk())
        val rest = frame { with(p) { rest(NOW, null, "np") } }
        val top = frame { with(p) { npBandZoom(NpWakeBand.Top, 1f, { NpZoom(1f, 0f, 0f) }, NOW, null) } }
        val band = g.wakeBands.getValue(NpWakeBand.Top)
        var status = 0
        var leaked = 0
        for (y in 0 until minOf(g.statusClip, band.y1)) for (x in 0 until s.widthPx) {
            if (x < g.backClip.x1 && y < g.backClip.y1) continue
            if (rest.lit(x, y)) status++
            if (top.lit(x, y)) leaked++
        }
        assertTrue("premise: the page draws its status row", status > 0)
        assertEquals("the band leaves the status row out", 0, leaked)
        var lit = 0
        var diff = 0
        for (y in g.statusClip until band.y1) for (x in 0 until s.widthPx) {
            if (rest.lit(x, y)) lit++
            if (rest.getPixel(x, y) != top.getPixel(x, y)) diff++
        }
        assertTrue("premise: the page inks the band's rows under the status row", lit > 0)
        assertEquals("the band draws its rows as the page does", 0, diff)
        val art = frame { with(p) { npBandZoom(NpWakeBand.Art, 1f, { NpZoom(1f, 0f, 0f) }, NOW, null) } }
        assertTrue("the art band draws the art", art.lit(g.artX + g.artSide / HALVES, g.artY + g.artSide / HALVES))
        val rows = g.wakeBands.getValue(NpWakeBand.Art)
        var outside = 0
        var under = 0
        for (y in 0 until s.heightPx) {
            if (y in rows.y0 until rows.y1) continue
            for (x in 0 until s.widthPx) {
                if (rest.lit(x, y)) outside++
                if (art.lit(x, y)) under++
            }
        }
        assertTrue("premise: the page inks rows outside the art band", outside > 0)
        assertEquals("the art band inks only its own rows", 0, under)
    }

    private companion object {
        const val W = 720
        const val H = 1280
        const val SDK = 35
        const val NOW = 1000L
        const val DURATION = 180000L
        const val BATTERY = "80%"
        const val PERCENT = 80
        const val HALVES = 2
        const val ZOOM = 1.1f
        const val HALF_A = 0.5f
        const val EDGE = 3
        const val RED = 16
        const val BYTE = 0xFF
        const val RGB = 0xFFFFFF
        const val HALF_RED = 128
    }
}
