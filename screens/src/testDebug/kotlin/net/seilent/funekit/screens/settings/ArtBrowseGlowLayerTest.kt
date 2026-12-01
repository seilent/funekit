package net.seilent.funekit.screens.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.kit.Accent
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.Swipes
import net.seilent.funekit.kit.touch.arbiter
import net.seilent.funekit.scale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class ArtBrowseGlowLayerTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val s = scale(Window(720, 1280, 35, none, none, none, none, none, null), Nav.None, Surface.Page)

    private fun frames(n: Int) {
        repeat(n) { rule.mainClock.advanceTimeByFrame() }
        rule.waitForIdle()
    }

    private fun shot(): Bitmap {
        val v = rule.activity.findViewById<View>(android.R.id.content)
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(b)) }
        return b
    }

    private fun red(b: Bitmap, x: Int, y: Int) = Color.red(b.getPixel(x, y))

    private fun browse(): Pair<ArtBrowseModel, Edges> {
        val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
        val density = Density(1f)
        val draw = artBrowseDraw(s, TextMeasurer(fonts, density, LayoutDirection.Ltr), fonts, density, null, Accent.color(Accent.defaultHue, true), false, HEADER)
        val g = draw.grid
        assertTrue("premise: a browse row holds two tiles", g.cols >= 2)
        val art = Bitmap.createBitmap(g.tile, g.tile, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }.asImageBitmap()
        val view = BrowseView(listOf(SECTION), List(g.cols) { PickTile(SECTION, CAPTION, art) }, ended = true)
        val items = browseItems(view, g.cols)
        val row = items.indexOfFirst { it is BrowseItem.Tiles }
        val tile = g.tileAt(1, draw.top + items.take(row).sumOf { draw.height(it) })
        val m = ArtBrowseModel(0L, ArtBrowseId(HEADER))
        rule.setContent {
            val a = remember { Arbiter(s) }
            Box(Modifier.fillMaxSize().arbiter(a, Swipes(edges = false, bottom = false, turn = false, acts = { false }, onSwipe = { _, _ -> }))) {
                ArtBrowseLayer(
                    m, draw, view, a, emptyList(), { rule.mainClock.currentTime },
                    live = true, visible = true, frozen = false, onBack = {}, onTap = {}, onSearch = {},
                )
            }
        }
        rule.mainClock.autoAdvance = false
        frames(SETTLE_FRAMES)
        return m to tile
    }

    @Test
    fun aHeldBrowseTileAtRestGlowsInTheListOverlay() {
        val (m, e) = browse()
        val x = e.x0 - EDGE_IN
        val mid = (e.y0 + e.y1) / 2
        val cx = (e.x0 + e.x1) / 2
        val before = shot()
        rule.runOnIdle {
            m.press.down(1, rule.mainClock.currentTime)
            m.poke()
        }
        frames(GLOW_FRAMES)
        val after = shot()
        assertTrue("the rest overlay glows beside the held browse tile (FB-browse-glow)", red(after, x, mid) > red(before, x, mid) + LIFT)
        assertEquals("the held tile's own art stays as drawn", before.getPixel(cx, mid), after.getPixel(cx, mid))
    }

    private companion object {
        const val HEADER = "Ash Lantern"
        const val SECTION = "commons"
        const val CAPTION = "photo"
        const val SETTLE_FRAMES = 120
        const val GLOW_FRAMES = 30
        const val EDGE_IN = 2
        const val LIFT = 20
    }
}
