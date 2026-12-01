package net.seilent.funekit.kit.home

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Roles
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.glyphInks
import net.seilent.funekit.kit.pen64
import net.seilent.funekit.kit.penPx
import net.seilent.funekit.kit.rolePx
import net.seilent.funekit.kit.roleStyle
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.word
import net.seilent.funekit.px
import net.seilent.funekit.scale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy

private const val ALPHA_SHIFT = 24
private const val GROW = 3

private class Entry(override val word: String, override val sub: String) : HomeEntry

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class HomeDropTest {
    private val none = Insets(0, 0, 0, 0)
    private val s = scale(Window(720, 1280, 35, none, none, none, none, none), Nav.None, Surface.Home)
    private val sp = s.stdPpu
    private val density = Density(1f)
    private val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
    private val m = TextMeasurer(fonts, density, LayoutDirection.Ltr)
    private val x = penPx(pen64(Tok.homeTextX, sp))
    private val sx = x + penPx(pen64(Tok.homeSubtitleX, sp))

    private fun dropPx(u: Float): Int = px(u + Tok.capHeight * Roles.homeSubtitle.size, sp)

    private fun base(i: Int): Int = px(homeBaseline(i), sp)

    private fun draw(block: DrawScope.() -> Unit): IntArray {
        val w = s.widthPx
        val h = s.heightPx
        val img = ImageBitmap(w, h)
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(img), Size(w.toFloat(), h.toFloat()), block)
        return IntArray(w * h).also { img.readPixels(it) }
    }

    private fun inked(p: IntArray): List<Pair<Int, Int>> = p.indices.filter { p[it] ushr ALPHA_SHIFT > 0 }.map { it % s.widthPx to it / s.widthPx }

    private fun tailIn(ink: HomeInk, i: Int, wide: Boolean): Boolean {
        val sub = inked(draw { word(ink.subs[i], sx, (base(i) + dropPx(Tok.homeSubtitleDrop)).toFloat(), Ink.white, 1f) })
        val top = sub.minOf { it.second }
        val cols = sub.minOf { it.first }..sub.maxOf { it.first }
        val name = inked(draw { word(ink.names[i], x, base(i).toFloat(), Ink.white, 1f) }).filter { it.second >= top }
        return name.any { wide || it.first in cols }
    }

    private fun subBases(ink: HomeInk): Map<String, Float> {
        val out = HashMap<String, Float>()
        val rec = Proxy.newProxyInstance(DrawRecord::class.java.classLoader, arrayOf(DrawRecord::class.java)) { _, f, a ->
            if (f.name == "word" || f.name.startsWith("word-")) out[a[0] as String] = a[3] as Float
            null
        } as DrawRecord
        val geo = HomeGeo(s, ink.keys.size)
        val menu = HomeMenu(ink.keys.size)
        draw { homeMenu(ink, menu, geo, menu.restAt(0L, false), null, 0f, rec) }
        return out
    }

    @Test
    fun aLabelWithATailUnderItsSubtitleDropsTheSubtitle() {
        val ink = homeInk(m, fonts, s, density, listOf(Entry("aqua", "saved playlists"), Entry("music", "saved playlists")))
        assertTrue("the q's tail sits under the subtitle's ink", tailIn(ink, 0, false))
        assertEquals(Tok.homeSubtitleTailDrop, ink.drops[0], 0f)
        assertEquals(Tok.homeSubtitleDrop, ink.drops[1], 0f)
        val drawn = subBases(ink)
        assertEquals((base(0) + dropPx(Tok.homeSubtitleTailDrop)).toFloat(), drawn.getValue("home.sub0"), 0f)
        assertEquals((base(1) + dropPx(Tok.homeSubtitleDrop)).toFloat(), drawn.getValue("home.sub1"), 0f)
    }

    @Test
    fun aTailPastTheSubtitlesInkKeepsTheSubtitleDrop() {
        val ink = homeInk(m, fonts, s, density, listOf(Entry("early", "new")))
        assertTrue("the y's tail reaches below the subtitle's ink top", tailIn(ink, 0, true))
        assertFalse("the y's tail lies past the subtitle's ink", tailIn(ink, 0, false))
        assertEquals(Tok.homeSubtitleDrop, ink.drops[0], 0f)
        assertEquals((base(0) + dropPx(Tok.homeSubtitleDrop)).toFloat(), subBases(ink).getValue("home.sub0"), 0f)
    }

    @Test
    fun anEmptySubtitleKeepsTheSubtitleDrop() {
        val label = "ņara"
        val ink = homeInk(m, fonts, s, density, listOf(Entry(label, "")))
        val style = roleStyle(Roles.homeItem, s, density, Ink.white, ppu = sp)
        val boxes = glyphInks(label, Roles.homeItem, style, fonts, density, s.board.fontHanMinPx)
        val at = penPx(pen64(Tok.homeSubtitleX, sp))
        assertTrue("the comma below the n reaches past an empty subtitle's baseline across the subtitle x", boxes.any { it.left < at && it.right > at && it.bottom > dropPx(Tok.homeSubtitleDrop) })
        assertEquals(Tok.homeSubtitleDrop, ink.drops[0], 0f)
    }

    @Test
    fun theItemRectReachesTheDroppedSubtitlesDescent() {
        val ink = homeInk(m, fonts, s, density, listOf(Entry("aqua", "saved playlists"), Entry("early", "new")))
        val descent = Metrics.descent(rolePx(Roles.homeSubtitle, s, sp))
        assertEquals(base(0) + dropPx(Tok.homeSubtitleTailDrop) + descent + GROW, ink.rect(0).y1)
        assertEquals(base(1) + dropPx(Tok.homeSubtitleDrop) + descent + GROW, ink.rect(1).y1)
    }
}
