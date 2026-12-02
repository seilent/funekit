package net.seilent.funekit.screens.music.hub

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.rememberTextMeasurer
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Accent
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.rememberChrome
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.Swipes
import net.seilent.funekit.kit.touch.arbiter
import net.seilent.funekit.px
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.HUB_ALBUMS
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.pivots
import net.seilent.funekit.screens.music.testFake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class HubGlowLayerTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val s = scale(Window(720, 1280, 35, none, none, none, none, none, null), Nav.None, Surface.Page)
    private val geo = HubGeo(s)
    private var frozen by mutableStateOf(false)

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

    private fun hub(): HubModel {
        val f = testFake()
        val src = MusicSource(f.library, f.player, f.quickplay, f.favorites, f.playlists, f.lyrics)
        val m = HubModel(0L)
        m.select(HUB_ALBUMS)
        rule.setContent {
            val a = remember { Arbiter(s) }
            val chrome = rememberChrome(s, "music", MusicPage.Hub.pivots)
            val measurer = rememberTextMeasurer()
            val fonts = LocalFontFamilyResolver.current
            val density = LocalDensity.current
            val draw = remember { hubDraw(m, s, measurer, fonts, density, null, Accent.color(Accent.defaultHue, true), true, chrome) }
            Box(Modifier.fillMaxSize().arbiter(a, Swipes(edges = false, bottom = false, turn = false, acts = { false }, onSwipe = { _, _ -> }))) {
                HubLayer(
                    m, draw, chrome, src, a, emptyList(), { rule.mainClock.currentTime },
                    live = true, visible = true, frozen = frozen, hideFocus = false, snap = 0, onBack = {}, onJump = {},
                )
            }
        }
        rule.mainClock.autoAdvance = false
        frames(SETTLE_FRAMES)
        var waited = 0
        while (album(m) == null && waited++ < WAIT_FRAMES) frames(1)
        return m
    }

    private fun album(m: HubModel): Pair<Int, Int>? {
        val map = m.pane.map ?: return null
        val t = m.pane.track
        for (r in 0 until map.count) {
            if (!m.gridRow(HUB_ALBUMS, r)) continue
            val e = geo.grid.tileAt(0, geo.top + t.topOf(r) - t.q)
            if (e.y1 + tileReach() > geo.bottom) return null
            val k = (0 until map.cells(r)).firstOrNull { m.cellAt(r, it)?.letter == -1 } ?: continue
            return r to k
        }
        return null
    }

    private fun tileReach() = px(s.board.tileGlowDilate, s.stdPpu) + px(s.board.tileGlow, s.stdPpu)

    private fun tile(m: HubModel, r: Int, k: Int): Edges = geo.grid.tileAt(k, geo.top + m.pane.track.topOf(r) - m.pane.track.q)

    private fun press(m: HubModel, r: Int, k: Int) {
        rule.runOnIdle {
            m.pane.press.down(m.pane.item(r, k), rule.mainClock.currentTime)
            m.poke()
        }
        frames(GLOW_FRAMES)
    }

    private fun held(m: HubModel): Pair<Int, Int> {
        val at = album(m)
        assertTrue("premise: the albums grid shows a tile with room for its glow", at != null)
        return at!!
    }

    @Test
    fun aHeldTileAtRestGlowsInTheHubOverlay() {
        val m = hub()
        val (r, k) = held(m)
        val e = tile(m, r, k)
        val x = e.x0 - EDGE_IN
        val mid = (e.y0 + e.y1) / 2
        val before = shot()
        press(m, r, k)
        val after = shot()
        assertTrue("the rest overlay glows beside the held tile (funeOS player/ui/hub.cpp Hub::draw_grid_row :976-987, :1172, v0.4.5)", red(after, x, mid) > red(before, x, mid) + LIFT)
    }

    @Test
    fun aPulledListCarriesTheGlowWithItsTile() {
        val m = hub()
        val (r, k) = held(m)
        val e = tile(m, r, k)
        val g = geo.grid
        val gutter = (g.x(0) + g.tile + g.x(1)) / 2f
        rule.onRoot().performTouchInput {
            down(Offset(gutter, (e.y0 + e.y1) / 2f))
            repeat(DRAG_STEPS) { moveBy(Offset(0f, DRAG_STEP)) }
        }
        frames(DRAG_FRAMES)
        val cap = px(Tok.motion_overscrollCap, s.stdPpu)
        assertEquals("premise: the list hangs at its pull cap", cap.toFloat(), abs(rule.runOnIdle { m.lists[m.pivot].over }), 1f)
        val pulled = shot()
        press(m, r, k)
        val lit = shot()
        rule.onRoot().performTouchInput { up() }
        val x = (e.x0 + e.x1) / 2
        val y = e.y0 + cap - EDGE_IN
        assertTrue("the glow moves with the pulled tile, just above its top", red(lit, x, y) > red(pulled, x, y) + LIFT)
    }

    @Test
    fun aCoveredHubKeepsTheGlowItShowedAtTheCover() {
        val m = hub()
        val (r, k) = held(m)
        val e = tile(m, r, k)
        val x = e.x0 - EDGE_IN
        val mid = (e.y0 + e.y1) / 2
        val before = shot()
        press(m, r, k)
        val lit = shot()
        assertTrue("premise: the held tile glows", red(lit, x, mid) > red(before, x, mid) + LIFT)
        rule.runOnIdle { frozen = true }
        rule.waitForIdle()
        frames(1)
        rule.runOnIdle {
            m.pane.press.tap(rule.mainClock.currentTime)
            m.poke()
        }
        frames(GLOW_FRAMES)
        assertEquals("a covered hub draws the still taken at its cover, which a hold takes after its reset_presses (funeOS player/ui/app.cpp App::long_press :17052, App::snapshot_page :8690-8701, v0.4.5)", lit.getPixel(x, mid), shot().getPixel(x, mid))
    }

    private companion object {
        const val SETTLE_FRAMES = 120
        const val WAIT_FRAMES = 240
        const val GLOW_FRAMES = 30
        const val DRAG_STEPS = 10
        const val DRAG_STEP = 30f
        const val DRAG_FRAMES = 4
        const val EDGE_IN = 2
        const val LIFT = 20
    }
}
