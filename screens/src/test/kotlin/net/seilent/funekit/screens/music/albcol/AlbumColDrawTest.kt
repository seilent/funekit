package net.seilent.funekit.screens.music.albcol

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.runBlocking
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.art.ArtKey
import net.seilent.funekit.kit.tileGlowReach
import net.seilent.funekit.screens.music.albcol.AlbumColGeo
import net.seilent.funekit.screens.music.albcol.AlbumColModel
import net.seilent.funekit.screens.music.albcol.AlbumColPaint
import net.seilent.funekit.screens.music.albcol.ColEntry
import net.seilent.funekit.screens.music.albcol.ColLook
import net.seilent.funekit.screens.music.albcol.albumColDraw
import net.seilent.funekit.screens.music.album.albumChrome
import net.seilent.funekit.screens.music.album.albumHeaderSide
import net.seilent.funekit.screens.music.sheet.MusicScenes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class AlbumColDrawTest {
    private val sc = MusicScenes()
    private val s = sc.pageScale(sc.a105)

    private fun model(): AlbumColModel = runBlocking {
        val m = AlbumColModel(0L, 0)
        m.geometry(AlbumColGeo(s))
        val v = sc.fake.library.view()
        m.load(v)
        m.track.count(m.count, 0)
        m.show(v, 0, m.count - 1)
        m
    }

    private fun drawn(m: AlbumColModel, e: ColEntry): Bitmap {
        val chrome = albumChrome(sc.measurer, sc.fonts, s, sc.density, null)
        val d = albumColDraw(m, s, sc.measurer, sc.fonts, sc.density, null, albumHeaderSide(sc.measurer, sc.fonts, s, sc.density, null, chrome), Ink.white, true)
        return sc.draw(sc.a105) { with(d) { row(e, ColLook(false, 0f, 0f), d.ink(e), null, "") } }
    }

    @Test
    fun theColumnTakesTheFlatGround() {
        val chrome = albumChrome(sc.measurer, sc.fonts, s, sc.density, null)
        val d = albumColDraw(model(), s, sc.measurer, sc.fonts, sc.density, null, albumHeaderSide(sc.measurer, sc.fonts, s, sc.density, null, chrome), Ink.white, true)
        assertFalse(AlbumColPaint(d, chrome, Ink.white).grounded)
    }

    @Test
    fun aCoverlessEntryDrawsTheBoxTileWithItsTitle() {
        val m = model()
        val r = (0 until m.count).first { m.row(it) != null && m.row(it)!!.art == null }
        val e = m.entry(r)
        assertTrue(e.boxed)
        val g = m.geo!!
        val chrome = albumChrome(sc.measurer, sc.fonts, s, sc.density, null)
        val d = albumColDraw(m, s, sc.measurer, sc.fonts, sc.density, null, albumHeaderSide(sc.measurer, sc.fonts, s, sc.density, null, chrome), Ink.white, true)
        assertNotNull(d.ink(e).box)
        val b = drawn(m, e)
        val inked = (0 until g.side).any { y -> (0 until g.side).any { x -> b.getPixel(x, y) != Ink.bg.toArgb() } }
        assertTrue(inked)
    }

    @Test
    fun aHiddenAlbumDrawsNeitherItsArtNorItsRing() {
        val m = model()
        val r = (0 until m.count).first { m.row(it) != null }
        val e = m.entry(r)
        val g = m.geo!!
        val shown = drawn(m, e)
        val hidden = drawn(m, e.copy(hidden = true))
        val cx = g.ringX
        val cy = g.ringDrop
        assertNotEquals(Ink.bg.toArgb(), shown.getPixel(g.side / CENTRE, g.side / CENTRE))
        for (y in 0 until g.side) for (x in 0 until g.side) assertEquals("art px $x $y", Ink.bg.toArgb(), hidden.getPixel(x, y))
        assertEquals(Ink.bg.toArgb(), hidden.getPixel(cx, cy - g.ring / CENTRE))
    }

    @Test
    fun aPressedColumnTileGlowsAroundItsArt() {
        val m = model()
        val g = m.geo!!
        val t = m.track
        fun entry(r: Int) = m.letterAt(r) < 0 && m.row(r)?.art != null
        val r = (1 until m.count).first { entry(it - 1) && entry(it) }
        for (i in listOf(r - 1, r)) m.art[ArtKey.Cover(m.row(i)!!.art!!, g.side)] = grey(g.side)
        t.at(t.topOf(r - 1))
        val chrome = albumChrome(sc.measurer, sc.fonts, s, sc.density, null)
        val paint = AlbumColPaint(albumColDraw(m, s, sc.measurer, sc.fonts, sc.density, null, albumHeaderSide(sc.measurer, sc.fonts, s, sc.density, null, chrome), Ink.white, true), chrome, Ink.white)
        fun shot() = sc.draw(sc.a105) { with(paint) { rest(PRESSED_AT, null, "col") } }
        val idle = shot()
        m.press.down(r, 0L)
        val look = m.look(r, PRESSED_AT, true)
        assertTrue("premise: the tile is pressed with its ring up", look.ring > 0f && look.lit > 0f)
        val pressed = shot()
        val top = g.rowTop(t, r)
        val above = g.rowTop(t, r - 1)
        assertTrue("premise: both tiles show", above >= g.clipTop && top + g.side <= g.bottom)
        val lit = (g.side until g.side + tileGlowReach(s)).sumOf { x -> (top until top + g.side).count { y -> pressed.getPixel(x, y) != idle.getPixel(x, y) } }
        assertTrue("the glow lights past the tile's right edge (funeOS player/ui/albcol.cpp AlbumColPage::draw_entry :241-252, v0.4.5), $lit", lit > 0)
        for (y0 in listOf(above, top)) for (y in y0 until y0 + g.side) for (x in 0 until g.side) {
            assertEquals("art px $x $y stays as drawn", idle.getPixel(x, y), pressed.getPixel(x, y))
        }
    }

    private fun columnPaint(m: AlbumColModel): AlbumColPaint {
        val chrome = albumChrome(sc.measurer, sc.fonts, s, sc.density, null)
        return AlbumColPaint(albumColDraw(m, s, sc.measurer, sc.fonts, sc.density, null, albumHeaderSide(sc.measurer, sc.fonts, s, sc.density, null, chrome), Ink.white, true), chrome, Ink.white)
    }

    @Test
    fun theRingRowOfTheColumnDrawsNoTileGlow() {
        val m = model()
        val g = m.geo!!
        val t = m.track
        val r = (0 until m.count).first { m.letterAt(it) < 0 && m.row(it) != null }
        t.at(t.topOf(r))
        val paint = columnPaint(m)
        fun shot() = sc.draw(sc.a105) { with(paint) { rest(PRESSED_AT, null, "col") } }
        val idle = shot()
        m.ringRow = r
        m.press.down(r, 0L)
        assertTrue("premise: the ring row's press is up", m.look(r, PRESSED_AT, true).ringLit > 0f)
        val pressed = shot()
        val top = g.rowTop(t, r)
        val gap = (top + g.side until minOf(g.bottom, top + g.side + tileGlowReach(s))).sumOf { y -> (0 until g.side / CENTRE).count { x -> pressed.getPixel(x, y) != idle.getPixel(x, y) } }
        assertEquals("the ring row keeps the tile's glow level at 0 (funeOS player/ui/albcol.cpp AlbumColPage::draw_entry :240-241, v0.4.5)", 0, gap)
    }

    @Test
    fun aPressedColumnLetterGlowsAroundIt() {
        val m = model()
        val g = m.geo!!
        val t = m.track
        val r = (0 until m.count).first { m.letterAt(it) >= 0 }
        t.at(t.topOf(r))
        val paint = columnPaint(m)
        fun shot() = sc.draw(sc.a105) { with(paint) { rest(PRESSED_AT, null, "col") } }
        val idle = shot()
        m.press.down(r, 0L)
        val pressed = shot()
        val top = g.rowTop(t, r)
        val l = g.letterTile()
        val x = l.x0 - EDGE_IN
        val mid = top + (l.y0 + l.y1) / CENTRE
        assertTrue("premise: the letter tile shows", top + l.y1 <= g.bottom)
        assertTrue("the glow lights left of the pressed letter tile (funeOS player/ui/albcol.cpp AlbumColPage::draw_letter :221-225, v0.4.5)", Color.red(pressed.getPixel(x, mid)) > Color.red(idle.getPixel(x, mid)))
    }

    private fun grey(n: Int): ImageBitmap = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }.asImageBitmap()

    companion object {
        private const val CENTRE = 2
        private const val PRESSED_AT = 100L
        private const val EDGE_IN = 2
    }
}
