package net.seilent.funekit.kit

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.LayoutDirection
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Scale
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.quickplay.QpData
import net.seilent.funekit.kit.quickplay.QpItem
import net.seilent.funekit.kit.quickplay.QpKind
import net.seilent.funekit.kit.quickplay.QpLayout
import net.seilent.funekit.kit.quickplay.QpLook
import net.seilent.funekit.kit.quickplay.QuickplayState
import net.seilent.funekit.kit.quickplay.qpBoxes
import net.seilent.funekit.kit.quickplay.qpInk
import net.seilent.funekit.kit.quickplay.qpPanel
import net.seilent.funekit.kit.quickplay.qpTiles
import net.seilent.funekit.kit.quickplay.quickplay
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
class TileGlowTest {
    private val none = Insets(0, 0, 0, 0)
    private fun board(w: Int, h: Int) = scale(Window(w, h, 35, none, none, none, none, none), Nav.None, Surface.Home)
    private val v1 = board(240, 320)
    private val r1 = board(480, 800)
    private val a105 = board(720, 1280)
    private val t = Edges(TILE_X, TILE_Y, TILE_X + TILE, TILE_Y + TILE)

    private class Shot(val px: IntArray, val w: Int) {
        fun red(x: Int, y: Int) = px[y * w + x] shr RED and BYTE
        fun rgb(x: Int, y: Int) = px[y * w + x] and RGB
    }

    private fun shot(s: Scale, draw: DrawScope.() -> Unit): Shot {
        val img = ImageBitmap(W, H)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(W.toFloat(), H.toFloat())) {
            drawRect(Ink.bg, Offset.Zero, size)
            draw()
        }
        val px = IntArray(W * H)
        img.readPixels(px)
        return Shot(px, W)
    }

    private fun art(side: Int): ImageBitmap = Bitmap.createBitmap(IntArray(side * side) { ART }, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()

    private fun DrawScope.artAt(e: Edges) = drawImage(art(e.w), dstOffset = IntOffset(e.x0, e.y0), dstSize = IntSize(e.w, e.h))

    private val bg = BG

    @Test
    fun aPressedArtTileGlowsOutsideItAndKeepsItsArt() {
        val g = shot(a105) {
            artAt(t)
            tileGlows(listOf(tileGlowOf(t, false, 1f, a105)), emptyList(), a105)
        }
        for (y in t.y0 until t.y1 step STEP) for (x in t.x0 until t.x1 step STEP) assertEquals("no glow on the art at $x $y", ART and RGB, g.rgb(x, y))
        assertEquals(ART and RGB, g.rgb(t.x1 - 1, t.y1 - 1))
        val r = tileGlowReach(a105)
        val mid = (t.y0 + t.y1) / 2
        assertTrue("the glow lights the edge outside the tile (funeOS player/ui/rows.cpp paint_press_glow :1189-1234, v0.4.5)", g.red(t.x0 - 1, mid) > bg)
        assertEquals("nothing past the reach", bg, g.red(t.x0 - r - 1, mid))
        assertEquals(bg, g.red(t.x1 + r, mid))
    }

    @Test
    fun aPressedBoxTileGlowsDownToItsBoxLineInnerEdge() {
        val hole = px(Tok.boxInset + Tok.boxLine / 2, a105.stdPpu)
        val g = shot(a105) { tileGlows(listOf(tileGlowOf(t, true, 1f, a105)), emptyList(), a105) }
        val mid = (t.y0 + t.y1) / 2
        assertTrue("the glow reaches inside the tile to the box line's inner edge (funeOS player/ui/rows.cpp tile_glow :1127-1132, v0.4.5)", g.red(t.x0 + hole - 1, mid) > bg)
        assertEquals("and stops there", bg, g.red(t.x0 + hole, mid))
        assertEquals(bg, g.red(t.x1 - hole - 1, mid))
    }

    @Test
    fun aPressedLetterTileGlowsToItsBorderInnerEdge() {
        val bw = px(Tok.letterTileBorder, a105.stdPpu)
        val g = shot(a105) { tileGlows(listOf(letterGlowOf(t, bw, 1f)), emptyList(), a105) }
        val mid = (t.y0 + t.y1) / 2
        assertTrue("the glow covers the border (funeOS player/ui/hub.cpp Hub::draw_grid_row :965-966, v0.4.5)", g.red(t.x0 + bw - 1, mid) > bg)
        assertEquals("and nothing inside it", bg, g.red(t.x0 + bw, mid))
    }

    @Test
    fun aTileGlowSkipsTheNeighbouringArtTile() {
        val n = Edges(t.x1 + GAP, t.y0, t.x1 + GAP + TILE, t.y1)
        val rest = shot(a105) { artAt(n) }
        val g = shot(a105) {
            artAt(n)
            tileGlows(listOf(tileGlowOf(t, true, 1f, a105)), listOf(n), a105)
        }
        val mid = (t.y0 + t.y1) / 2
        for (y in n.y0 until n.y1 step STEP) for (x in n.x0 until n.x0 + tileGlowReach(a105)) assertEquals("the neighbour's art at $x $y", rest.rgb(x, y), g.rgb(x, y))
        assertTrue("the gutter between them glows (funeOS player/ui/rows.cpp paint_press_glow :1189-1234, v0.4.5)", g.red(t.x1 + GAP / 2, mid) > bg)
    }

    @Test
    fun theTileGlowTakesTheBoardsAlphaAndReach() {
        assertEquals("V1 reach 5 + 7 u at 1 px per u", 12, tileGlowReach(v1))
        assertEquals("R1 reach 5 + 6 u at 2 px per u", 22, tileGlowReach(r1))
        assertEquals("A105 reach 6 + 6 u at 3 px per u", 36, tileGlowReach(a105))
        for ((s, alpha) in listOf(v1 to 1f, r1 to 0.9f, a105 to 1f)) {
            assertEquals("premise: ppu ${s.stdPpu} alpha", alpha, s.board.tileGlowAlpha, 0f)
            val tile = Edges(TILE_X, TILE_Y, TILE_X + TILE, TILE_Y + TILE)
            val g = shot(s) { tileGlows(listOf(tileGlowOf(tile, false, 1f, s)), emptyList(), s) }
            val d = px(s.board.tileGlowDilate, s.stdPpu)
            val m = requireNotNull(GlowCache.tile(TILE, TILE, 0, 0, d, px(s.board.tileGlow, s.stdPpu)))
            val cov = IntArray(m.image.width * m.image.height).also { m.image.readPixels(it) }
            val r = tileGlowReach(s)
            val mid = (tile.y0 + tile.y1) / 2
            for (x in tile.x0 - r until tile.x0) {
                val c = cov[(mid - tile.y0 + r) * m.image.width + x - tile.x0 + r] ushr ALPHA and BYTE
                val want = bg + (BYTE - bg) * alpha * c / BYTE
                assertTrue("ppu ${s.stdPpu} at $x: want $want got ${g.red(x, mid)} (funeOS player/ui/rows.cpp draw_press_glow :1184-1187, v0.4.5)", abs(want - g.red(x, mid)) <= TOL)
            }
        }
    }

    @Test
    fun anOutsideCallerDrawsTheSameGlowAsAKitTile() {
        val holes = listOf(Edges(t.x1 + GAP, t.y0, t.x1 + GAP + TILE, t.y1))
        val kit = shot(a105) { tileGlows(listOf(tileGlowOf(t, false, LEVEL, a105)), holes, a105) }
        val outside = shot(a105) { tileGlow(t, false, holes, LEVEL, a105) }
        assertTrue("premise: the glow draws", (0 until W * H).any { kit.px[it] and RGB != BG * GRAY })
        for (i in 0 until W * H) assertEquals("pixel $i", kit.px[i], outside.px[i])
    }

    private val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
    private val measurer = TextMeasurer(fonts, Density(1f), LayoutDirection.Ltr)

    private fun qpShot(panel: Boolean, lit: Float, ring: Float, tile: Int): Pair<Shot, QpLayout> {
        val s = v1
        val l = QpLayout(s, qpTiles(QpData(null, List(QP_TILES) { QpItem(QpKind.Album, it.toLong(), "t$it", null) }, emptyList(), emptyList())), 1)
        val ink = qpInk(measurer, fonts, s, Density(1f))
        val st = QuickplayState()
        val boxes = qpBoxes(measurer, fonts, l, Density(1f), null)
        val look = QpLook(-1, List(l.count) { false }, 0, false, List(l.count) { if (it == tile) lit else 0f }, List(l.count) { if (it == tile) ring else 0f })
        return shot(s) { if (panel) qpPanel(l, ink, st, boxes, 1f, 1f, true, look, 0L) else quickplay(l, ink, st, boxes, 0L, look, true) } to l
    }

    @Test
    fun aCutRingDropsTheTileGlowAtOnce() {
        val (lit, l) = qpShot(false, 1f, 1f, 0)
        val r = l.rect(0, 0L)
        val mid = (r.y0 + r.y1) / 2
        assertTrue("premise: a lit tile with its ring glows", lit.red(r.x0 - 2, mid) > bg)
        val (cut, _) = qpShot(false, 1f, 0f, 0)
        assertEquals("with the ring cut the glow is gone in the same frame (funeOS player/ui/quickplay.cpp Quickplay::render_at :506-507, v0.4.5)", bg, cut.red(r.x0 - 2, mid))
    }

    @Test
    fun aPressedRightColumnTileGlowsPastThePanelInThePan() {
        val (g, l) = qpShot(true, 1f, 1f, 1)
        val r = l.rect(1, 0L)
        val mid = (r.y0 + r.y1) / 2
        assertEquals("premise: the right column tile ends at the panel edge", l.panelPx, r.x1)
        assertTrue("the glow draws past the panel edge (funeOS player/ui/app.cpp App::pan_qp :1717-1727, v0.4.5)", g.red(l.panelPx + 1, mid) > bg)
        assertEquals("and stops at the reach", bg, g.red(l.panelPx + tileGlowReach(v1), mid))
    }

    private companion object {
        const val QP_TILES = 4
        const val W = 720
        const val H = 720
        const val TILE = 150
        const val TILE_X = 200
        const val TILE_Y = 200
        const val GAP = 6
        const val STEP = 7
        const val ART = 0xFF3050A0.toInt()
        const val RGB = 0xFFFFFF
        const val BYTE = 0xFF
        const val RED = 16
        const val ALPHA = 24
        const val GRAY = 0x010101
        const val BG = 0x11
        const val TOL = 2
        const val LEVEL = 0.6f
    }
}
