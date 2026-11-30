package net.seilent.funekit.screens.saver

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.screens.music.nowplaying.NpBackdrop
import net.seilent.funekit.screens.music.nowplaying.NpFocus
import net.seilent.funekit.screens.music.nowplaying.NpPicture
import net.seilent.funekit.screens.music.nowplaying.npBackdrop
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SaverGroundTest {
    private val fade = Tok.motion_backdropFade.toLong()

    private fun bands(w: Int, h: Int): ImageBitmap = ImageBitmap(w, h).also { img ->
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(w.toFloat(), h.toFloat())) {
            for (x in 0 until w) drawRect(if (x % BAND < BAND / 2) Ink.white else Ink.black, Offset(x.toFloat(), 0f), Size(1f, h.toFloat()))
        }
    }

    private fun paint(block: DrawScope.() -> Unit): IntArray {
        val img = ImageBitmap(SIDE, SIDE)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(SIDE.toFloat(), SIDE.toFloat()), block)
        val px = IntArray(SIDE * SIDE)
        img.readPixels(px)
        return px
    }

    private fun same(what: String, d: NpBackdrop, g: SaverGround, now: Long) {
        val want = paint {
            drawRect(Ink.bg)
            npBackdrop(d.layers(now), 0f)
        }
        val got = paint { with(g) { ground(d, now) } }
        assertArrayEquals("$what: the saver ground paints as the now playing backdrop", want, got)
    }

    @Test
    fun theGroundPaintsTheBackdropThroughItsFadesAndAtRest() {
        val d = NpBackdrop()
        d.size(SIDE, SIDE)
        val g = SaverGround()
        same("no picture", d, g, 0)
        val wide = NpPicture(bands(WIDE, SIDE), NpFocus(1f, 0.5f))
        d.set(wide, 0)
        same("the first picture fading in", d, g, fade / 2)
        val tall = NpPicture(bands(SIDE, WIDE))
        d.set(tall, fade / 2)
        assertTrue("premise: a held frame fades under the next picture", d.layers(fade).let { it.size == 2 && it[0].picture.whole })
        same("a held frame under the next picture", d, g, fade)
        same("a held frame under the next picture, later", d, g, fade + fade / 4)
        d.stepTo(fade / 2 + fade)
        same("the picture at rest", d, g, fade / 2 + fade)
        d.set(null, 2 * fade)
        same("the picture fading out", d, g, 2 * fade + fade / 2)
        g.drop()
        same("after a drop", d, g, 2 * fade + fade / 2)
    }

    @Test
    fun theInterludeGroundsOnBlackWithNoPictureAndOnItsPictureWithOne() {
        val d = NpBackdrop()
        d.size(SIDE, SIDE)
        val g = SaverGround()
        val black = paint { with(g) { ground(d, 0, true) } }
        assertEquals("the interlude with no picture is black", listOf(Ink.black.toArgb()), black.distinct())
        val bg = paint { with(g) { ground(d, 0) } }
        assertEquals("a scene with no picture is color.bg", listOf(Ink.bg.toArgb()), bg.distinct())
        d.set(NpPicture(bands(SIDE, SIDE)), 0)
        assertArrayEquals("the interlude over a picture fading in grounds as a scene", paint { with(g) { ground(d, fade / 2) } }, paint { with(g) { ground(d, fade / 2, true) } })
    }

    private companion object {
        const val SIDE = 24
        const val WIDE = 60
        const val BAND = 6
    }
}
