package net.seilent.funekit.screens.settings

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.scale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.ceil
import kotlin.math.floor

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ArtPickTest {
    private fun across(): PickView = PickView(ImageBitmap(SRC_W, SRC_H), IntRect(WIN_X, 0, WIN_X + WIN_W, SRC_H), SOURCE)

    private fun model(vararg views: PickView): ArtPickModel = ArtPickModel(1L, ArtPickId).also { it.views = views.toList() }

    @Test
    fun aDragMovesTheWindowOnItsFreeAxisOnlyAndStopsAtTheSourceEdges() {
        val m = model(across())
        m.drag(0f, STEP, 1f)
        assertEquals("a drag across a window with no vertical room moves nothing", WIN_X.toFloat(), m.window()?.x)
        m.drag(-STEP, 0f, 1f)
        assertEquals("the window follows the drag 1:1", WIN_X + STEP, m.window()?.x)
        m.drag(-FAR, 0f, 1f)
        assertEquals("the window stops at the source's right edge", (SRC_W - WIN_W).toFloat(), m.window()?.x)
        m.drag(FAR, 0f, 1f)
        assertEquals("the window stops at the source's left edge", 0f, m.window()?.x)
    }

    @Test
    fun resetShowsOnlyWhileTheWindowIsOffItsDefault() {
        val m = model(across())
        assertFalse("the default window shows no reset", m.moved())
        m.drag(-STEP, 0f, 1f)
        assertTrue("a moved window shows reset", m.moved())
        m.reset()
        assertFalse("reset puts the window back", m.moved())
        assertEquals(WIN_X.toFloat(), m.window()?.x)
        m.drag(-STEP, 0f, 1f)
        m.drag(STEP, 0f, 1f)
        assertFalse("a window dragged back onto its default shows no reset", m.moved())
    }

    @Test
    fun nextImageShowsOnlyWithTwoPreviews() {
        val one = model(across())
        assertFalse("one preview shows no next image", one.nexts())
        one.next()
        assertEquals(0, one.at)
        val two = model(across(), PickView(ImageBitmap(SRC_W, SRC_H), null, OTHER))
        assertTrue("two previews show next image", two.nexts())
        two.next()
        assertEquals(1, two.at)
        two.next()
        assertEquals("next image cycles", 0, two.at)
    }

    @Test
    fun aPickWhileTheStackMovesActsOnNothing() {
        val m = model(across())
        assertNull("a pick while the stack moves acts on nothing", m.pick(true))
        val still = m.pick(false)
        assertNotNull(still)
        assertEquals(0, still?.n)
        assertNull("a pick on the default window passes no window", still?.window)
        m.drag(-STEP, 0f, 1f)
        val moved = m.pick(false)
        assertEquals(IntRect(WIN_X + STEP.toInt(), 0, WIN_X + STEP.toInt() + WIN_W, SRC_H), moved?.window)
    }

    @Test
    fun aLongSourceLineIsCutAtTheWidthLessTheEdge() {
        val none = Insets(0, 0, 0, 0)
        val s = scale(Window(W, H, SDK, none, none, none, none, none), Nav.None, Surface.Page)
        val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
        val density = Density(1f)
        val d = artPickDraw(s, TextMeasurer(fonts, density, LayoutDirection.Ltr), fonts, density, null)
        val long = PickView(ImageBitmap(SRC_W, SRC_H), IntRect(WIN_X, 0, WIN_X + WIN_W, SRC_H), LONG)
        val m = model(long, PickView(ImageBitmap(SRC_W, SRC_H), null, OTHER))
        val label = d.label(LONG)
        assertTrue("premise: the source runs past the edge", d.x + label.width > d.clipX)
        val img = ImageBitmap(s.widthPx, s.heightPx)
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(img), Size(s.widthPx.toFloat(), s.heightPx.toFloat())) { pickContent(d, m) }
        val px = img.toPixelMap()
        val top = d.top(true)
        val ys = floor(top + label.inkTop).toInt()..ceil(top + label.inkBottom).toInt()
        fun lit(xs: IntRange): Int = xs.count { x -> ys.any { y -> px[x, y] != Ink.black } }
        assertTrue("premise: the source line draws", lit(d.x.toInt() until d.clipX) > 0)
        assertEquals("nothing of the source line draws past the width less the edge", 0, lit(d.clipX until s.widthPx))
    }

    @Test
    fun anEmptySectionDrawsNoHeading() {
        val v = BrowseView(listOf(A, B, C), listOf(PickTile(A, CAPTION, null), PickTile(C, CAPTION, null)), ended = true)
        val heads = browseItems(v, COLS).filterIsInstance<BrowseItem.Head>().map { it.section }
        assertEquals("a section with no tile and no line draws no heading", listOf(A, C), heads)
        val lined = BrowseView(v.sections, v.tiles, mapOf(B to LINE), ended = true)
        val items = browseItems(lined, COLS)
        assertEquals(listOf(A, B, C), items.filterIsInstance<BrowseItem.Head>().map { it.section })
        assertTrue("a section with only a line draws it under its heading", BrowseItem.Line(B, LINE) in items)
        assertEquals(NO_IMAGES, browseLine(BrowseView(listOf(A), ended = true), emptyList()))
    }

    @Test
    fun aPressedBrowseTileGlowsBesideItAndKeepsItsArt() {
        val none = Insets(0, 0, 0, 0)
        val s = scale(Window(W, H, SDK, none, none, none, none, none), Nav.None, Surface.Page)
        val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
        val density = Density(1f)
        val d = artBrowseDraw(s, TextMeasurer(fonts, density, LayoutDirection.Ltr), fonts, density, null, Ink.white, false, A)
        val g = d.grid
        assertTrue("premise: a browse row holds two tiles", g.cols >= 2)
        val art = Bitmap.createBitmap(g.tile, g.tile, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }.asImageBitmap()
        val m = ArtBrowseModel(0L, ArtBrowseId(A)).also { it.view = BrowseView(listOf(A), List(g.cols) { PickTile(A, CAPTION, art) }, ended = true) }
        val items = browseItems(m.view, g.cols)
        val row = items.indexOfFirst { it is BrowseItem.Tiles }
        val e = g.tileAt(1, d.top + items.take(row).sumOf { d.height(it) })
        fun shot(): PixelMap {
            val img = ImageBitmap(s.widthPx, s.heightPx)
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(img), Size(s.widthPx.toFloat(), s.heightPx.toFloat())) { browseContent(d, m, PRESSED_AT) }
            return img.toPixelMap()
        }
        val idle = shot()
        m.press.down(1, 0L)
        assertTrue("premise: the tile is pressed with its ring up", m.press.ring(1, PRESSED_AT) > 0f && m.press.lit(1, PRESSED_AT) > 0f)
        val pressed = shot()
        val mid = (e.y0 + e.y1) / 2
        val x = e.x0 - EDGE_IN
        assertTrue("the glow lights the gutter beside the pressed browse tile (FB-browse-glow)", pressed[x, mid].red > idle[x, mid].red)
        assertEquals("the pressed tile's own art stays as drawn", idle[(e.x0 + e.x1) / 2, mid], pressed[(e.x0 + e.x1) / 2, mid])
    }

    private companion object {
        const val W = 720
        const val H = 1280
        const val SDK = 35
        const val SRC_W = 400
        const val SRC_H = 300
        const val WIN_X = 50
        const val WIN_W = 300
        const val STEP = 20f
        const val FAR = 1000f
        const val COLS = 3
        const val PRESSED_AT = 100L
        const val EDGE_IN = 2
        const val SOURCE = "commons"
        const val OTHER = "deezer"
        const val A = "commons"
        const val B = "deezer"
        const val C = "discogs"
        const val CAPTION = "photo"
        const val LINE = "search unavailable"
        const val LONG = "commons, a photographer with a long credit name, cc by-sa 4.0, via wikimedia commons"
    }
}
