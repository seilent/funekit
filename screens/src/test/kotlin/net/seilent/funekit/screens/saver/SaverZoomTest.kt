package net.seilent.funekit.screens.saver

import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.fxU
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.motion.Part
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.np.NpWakeBand
import net.seilent.funekit.kit.saver.SaverStage
import net.seilent.funekit.kit.saver.SaverZoom
import net.seilent.funekit.kit.saver.t16Page
import net.seilent.funekit.kit.saver.t16Parts
import net.seilent.funekit.kit.saver.t16Scale
import net.seilent.funekit.px
import net.seilent.funekit.scale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SaverZoomTest {
    private val none = Insets(0, 0, 0, 0)
    private val g = NpLayout(scale(Window(W, H, SDK, none, none, none, none, none, null), Nav.None, Surface.NowPlaying, false))

    @Test
    fun aWakeZoomsEachBandAboutFuneOsPoints() {
        val z = SaverZoom(T0, SaverStage.Scene, T0)
        val title = wakeXf(g, z, NpWakeBand.Title, T0)
        assertEquals("the title zooms about its wake point", px(Tok.npWakeTitleX, g.p).toFloat() to px(g.s.board.npTitleY + Tok.npWakeTitleDrop, g.p).toFloat(), title.x to title.y)
        val art = wakeXf(g, z, NpWakeBand.Art, T0)
        assertEquals("the art zooms about the screen middle at the art's center", (g.s.widthPx / HALVES).toFloat() to g.artY + g.artSide / HALVES.toFloat(), art.x to art.y)
        val top = wakeXf(g, z, NpWakeBand.Top, T0)
        assertEquals("the back ring zooms about its wake point", Tok.npWakeBackX * g.p to Tok.npWakeBackY * g.p, top.x to top.y)
        assertEquals("the page leads the art by the zoom lead", fxU(z.scale(NpWakeBand.Top, T0 + Tok.motion_npZoomLead.toLong())), top.k)
        val text = wakeXf(g, z, NpWakeBand.Text, T0)
        assertEquals("the page zooms about the screen middle a drop under the art's center", (g.s.widthPx / HALVES).toFloat() to g.artY + g.artSide / HALVES.toFloat() + Tok.npWakePageDrop * g.p, text.x to text.y)
    }

    @Test
    fun aWakeBackZoomsAboutTheT16Points() {
        val z = SaverZoom(T0, SaverStage.Out, -1, t16Parts(FADE_MID), t16Scale(FADE_MID), t16Page(FADE_MID))
        val top = wakeXf(g, z, NpWakeBand.Top, T0)
        assertEquals("the back ring zooms back about its T16 point", Tok.npT16BackX * g.p to Tok.npT16BackY * g.p, top.x to top.y)
        assertEquals("a zoom back takes no lead", fxU(z.scale(NpWakeBand.Top, T0)), top.k)
        val text = wakeXf(g, z, NpWakeBand.Text, T0)
        assertEquals("the page zooms back about the art's center a T16 drop under it", g.artX + g.artSide / HALVES.toFloat() to g.artY + g.artSide / HALVES.toFloat() + Tok.npT16PageDrop * g.p, text.x to text.y)
    }

    @Test
    fun theStagedShowZoomsTheArtAboutTheScreenMiddleAndTheRestAboutTheArt() {
        for (part in listOf(Part.NpIn, Part.NpBar)) {
            val z = t16Xf(g, part, FADE_MID)
            assertEquals("$part zooms by the saver zoom", fxU(t16Scale(FADE_MID)), z.k)
            assertEquals("$part zooms about the screen middle at the art's center", (g.s.widthPx / HALVES).toFloat() to g.artY + g.artSide / HALVES.toFloat(), z.x to z.y)
        }
        val title = t16Xf(g, Part.NpTitle, FADE_MID)
        assertEquals("the page zooms by the page zoom", fxU(t16Page(FADE_MID)), title.k)
        assertEquals("the page zooms about the art's center a T16 drop under it", g.artX + g.artSide / HALVES.toFloat() to g.artY + g.artSide / HALVES.toFloat() + Tok.npT16PageDrop * g.p, title.x to title.y)
        val ring = t16Xf(g, Part.NpRing, FADE_MID)
        assertEquals("the back ring zooms by the page zoom about its T16 point", Triple(fxU(t16Page(FADE_MID)), Tok.npT16BackX * g.p, Tok.npT16BackY * g.p), Triple(ring.k, ring.x, ring.y))
    }

    private companion object {
        const val W = 720
        const val H = 1280
        const val SDK = 35
        const val T0 = 10_000L
        const val FADE_MID = 150L
        const val HALVES = 2
    }
}
