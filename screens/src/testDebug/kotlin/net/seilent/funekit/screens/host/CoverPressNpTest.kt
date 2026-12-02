package net.seilent.funekit.screens.host

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.runBlocking
import net.seilent.funekit.Dpi
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Roles
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.Listing
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.MenuForm
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.penFloor
import net.seilent.funekit.kit.rolePx
import net.seilent.funekit.px
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.testFake
import net.seilent.funekit.screens.settings.SettingSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
class CoverPressNpTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val a105 = Window(720, 1280, 35, none, none, none, none, none, Dpi(406.4f, 406.4f, 360, 720, 1280, 1, 720, 1280))
    private val page = scale(a105, Nav.None, Surface.Page)
    private val np = scale(a105, Nav.None, Surface.NowPlaying)
    private val g = NpLayout(np)
    private val dx = np.left - page.left
    private lateinit var app: TestApp
    private val stack get() = app.stack

    private fun launch() {
        val f = testFake(FakeSet.Demo)
        val ts = runBlocking { f.library.view().page(Listing.Songs, 0, SONGS).rows.map { it.id } }
        runBlocking { f.player.play(ts, 0, 0) }
        val src = MusicSource(f.library, f.player, f.quickplay, f.favorites, f.playlists, f.lyrics)
        app = TestApp(page, np, src, StillLevel) { rule.mainClock.currentTime }
        app.compose(rule, root = true)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { app.host.resetNp(listOf(TestScreen.Music(MusicEntry(stack.entry(), MusicPage.Hub)))) }
        settle()
        assertTrue("premise: now playing is the top", stack.top?.let(app.host::isNp) == true)
    }

    private fun apply() = rule.runOnUiThread { Snapshot.sendApplyNotifications() }

    private fun frame() {
        apply()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun settle() {
        apply()
        rule.mainClock.advanceTimeBy(SETTLE, ignoreFrameDuration = true)
        apply()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun until(what: String, ok: () -> Boolean) {
        var n = 0
        while (!ok()) {
            frame()
            assertTrue(what, ++n < MAX_FRAMES)
        }
    }

    private fun shot(): Bitmap {
        val v = rule.activity.findViewById<View>(android.R.id.content)
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(b)) }
        return b
    }

    private fun red(b: Bitmap, x: Int, y: Int) = Color.red(b.getPixel(x, y))

    private fun opened(y: Int): Bitmap {
        until("premise: the sheet opens") { stack.overlay?.kind == OverKind.Sheet && app.menu.panelTop >= 0 }
        val o = requireNotNull(stack.overlay)
        val m = app.menu
        val top = m.panelTop + Math.round(o.sheet(stack.clock).dy * (m.bottomPx - m.panelTop))
        assertTrue("premise: the compared pixels lie above the sheet's panel in the shot frame, $y against $top", y < top)
        return shot()
    }

    private fun close() {
        rule.runOnUiThread { stack.close() }
        settle()
        assertNull("premise: the sheet closed", stack.overlay)
    }

    private val plain: () -> Unit = { app.host.openSheet(SettingSheet(MenuForm.Sheet, "sheet", listOf("one", "two"))) { true } }

    private fun pressed(press: () -> Unit, draw: Boolean): Pair<Bitmap, Bitmap?> {
        val rest = shot()
        press()
        repeat(PRESS_FRAMES) { frame() }
        return rest to if (draw) shot() else null
    }

    private fun under(open: (() -> Unit)?, y: Int): Bitmap {
        if (open != null) rule.runOnUiThread(open)
        val b = opened(y)
        rule.onRoot().performTouchInput { up() }
        close()
        return b
    }

    private fun runC(y: Int): Bitmap {
        rule.runOnUiThread(plain)
        val c = opened(y)
        close()
        return c
    }

    private fun widest(rest: Bitmap, lit: Bitmap, xs: IntRange, y: Int): Int {
        val x = xs.maxBy { abs(red(lit, it, y) - red(rest, it, y)) }
        assertTrue("premise: the press shows at the compared pixel, ${red(lit, x, y)} against ${red(rest, x, y)}", abs(red(lit, x, y) - red(rest, x, y)) > LIFT)
        return x
    }

    @Test
    fun aNowPlayingTitleHeldIntoItsInfoSheetDrawsNoGlowUnderTheSheet() {
        launch()
        val x = penFloor(g.textX64) + dx - EDGE_IN
        val y = g.titleY - Metrics.ascent(rolePx(Roles.npViewTitle, np)) / THIRD
        val at = Offset((Tok.npTextX + TITLE_DX) * np.ppu + dx, (np.board.npTitleY - TITLE_DY) * np.ppu)
        val c = runC(y)
        val press: () -> Unit = { rule.onRoot().performTouchInput { down(at) } }
        val (rest, shown) = pressed(press, true)
        val lit = requireNotNull(shown)
        assertTrue("premise: the held title glows beside its ink, ${red(lit, x, y)} against ${red(rest, x, y)}", red(lit, x, y) > red(rest, x, y) + LIFT)
        val a = under(null, y)
        pressed(press, false)
        val b = under(null, y)
        assertTrue("now playing's title held into its sheet draws no glow under the sheet (funeOS player/ui/app.cpp App::pressed_item :16485-16486, App::long_press :17076, player/ui/nowplaying.h NowPlaying::cancel_touch :601-617, v0.4.5): ${red(a, x, y)} against ${red(c, x, y)}", abs(red(a, x, y) - red(c, x, y)) < LIFT)
        assertEquals("the page under the sheet is its still at the cover, drawn while pressed or not (funeOS player/ui/app.cpp App::snapshot_page :8690-8701, v0.4.5)", b.getPixel(x, y), a.getPixel(x, y))
    }

    @Test
    fun aSeekMarkHeldAcrossASheetOpenDrawsAtRestUnderTheSheet() {
        launch()
        rule.runOnUiThread { app.music.np.mark = true }
        settle()
        val y = g.markY
        val at = Offset((g.markX + dx).toFloat(), y.toFloat())
        val c = runC(y)
        val press: () -> Unit = { rule.onRoot().performTouchInput { down(at) } }
        val (rest, shown) = pressed(press, true)
        val x = widest(rest, requireNotNull(shown), g.markX + dx until g.markX + dx + g.ringD, y)
        val a = under(plain, y)
        pressed(press, false)
        val b = under(plain, y)
        assertTrue("now playing's mark held across a sheet open draws at rest under the sheet (funeOS player/ui/app.cpp App::take_touch :16603, player/ui/nowplaying.h NowPlaying::cancel_touch :603-604, v0.4.5): ${red(a, x, y)} against ${red(c, x, y)}", abs(red(a, x, y) - red(c, x, y)) < LIFT)
        assertEquals("the page under the sheet is its still at the cover, drawn while pressed or not (funeOS player/ui/app.cpp App::snapshot_page :8690-8701, v0.4.5)", b.getPixel(x, y), a.getPixel(x, y))
    }

    @Test
    fun aSlideDraggedAcrossASheetOpenDrawsTheCoverAtRestUnderTheSheet() {
        launch()
        val y = g.artY + g.artSide / 2
        val at = Offset(g.artX + g.artSide / 2f + dx, y.toFloat())
        val c = runC(y)
        val drag = px(Tok.touchSlop, np.stdPpu) + px(SLIDE_PAST, np.stdPpu)
        val press: () -> Unit = {
            rule.onRoot().performTouchInput {
                down(at)
                repeat(STEPS) { moveBy(Offset(drag.toFloat() / STEPS, 0f)) }
            }
        }
        val (rest, shown) = pressed(press, true)
        val x = widest(rest, requireNotNull(shown), g.artX + dx until g.artX + dx + g.artSide, y)
        val a = under(plain, y)
        pressed(press, false)
        val b = under(plain, y)
        assertTrue("now playing's slide dragged across a sheet open draws the cover at rest under the sheet (funeOS player/ui/app.cpp App::take_touch :16603, player/ui/nowplaying.h NowPlaying::cancel_touch :613-616, v0.4.5): ${red(a, x, y)} against ${red(c, x, y)}", abs(red(a, x, y) - red(c, x, y)) < LIFT)
        assertEquals("the page under the sheet is its still at the cover, drawn while dragged or not (funeOS player/ui/app.cpp App::snapshot_page :8690-8701, v0.4.5)", b.getPixel(x, y), a.getPixel(x, y))
    }

    private companion object {
        const val SONGS = 2
        const val SETTLE = 1000L
        const val MAX_FRAMES = 200
        const val PRESS_FRAMES = 8
        const val EDGE_IN = 2
        const val THIRD = 3
        const val LIFT = 20
        const val TITLE_DX = 20f
        const val TITLE_DY = 4f
        const val SLIDE_PAST = 30f
        const val STEPS = 6
    }
}
