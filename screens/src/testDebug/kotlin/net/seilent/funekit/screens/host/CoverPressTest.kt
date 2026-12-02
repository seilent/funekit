package net.seilent.funekit.screens.host

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import net.seilent.funekit.Dpi
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.api.Listing
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.home.HomeEntry
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.quickplay.QpData
import net.seilent.funekit.kit.quickplay.QpItem
import net.seilent.funekit.kit.quickplay.QpKind
import net.seilent.funekit.kit.quickplay.QpLayout
import net.seilent.funekit.kit.quickplay.peekHit
import net.seilent.funekit.kit.quickplay.qpTiles
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.overlay.SheetFrom
import net.seilent.funekit.screens.music.overlay.SheetKind
import net.seilent.funekit.screens.music.overlay.SheetTarget
import net.seilent.funekit.screens.music.testFake
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class CoverPressTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private data class Entry(override val word: String, override val sub: String) : HomeEntry

    private val none = Insets(0, 0, 0, 0)
    private val a105 = Window(720, 1280, 35, none, none, none, none, none, Dpi(406.4f, 406.4f, 360, 720, 1280, 1, 720, 1280))
    private val home = scale(a105, Nav.None, Surface.Home)
    private val page = scale(a105, Nav.None, Surface.Page)
    private val np = scale(a105, Nav.None, Surface.NowPlaying)
    private val entries = listOf(Entry("music", "albums artists"), Entry("settings", "output library"))
    private val fake = testFake(FakeSet.Demo)
    private val music = MusicSource(fake.library, fake.player, fake.quickplay, fake.favorites, fake.playlists, fake.lyrics)
    private lateinit var app: TestApp
    private lateinit var rig: TestHome
    private val stack get() = app.stack

    private fun qpSource(data: QpData) = object : QpSource {
        override val changes: Flow<Any> = flowOf(Unit)

        override suspend fun load(tiles: Int): QpData = data

        override suspend fun art(ref: ArtRef, maxSide: Int): ByteArray? = null

        override suspend fun play(item: QpItem): Boolean = false
    }

    private fun launcher(qp: QpSource) {
        rig = TestHome(home, entries, qp)
        app = TestApp(page, np, music, StillLevel) { SystemClock.uptimeMillis() }
        app.homeHost = rig
        app.compose(rule, root = true)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        settle()
    }

    private fun apply() = rule.runOnUiThread { Snapshot.sendApplyNotifications() }

    private fun sync() {
        if (rule.mainClock.currentTime < SystemClock.uptimeMillis()) rule.mainClock.advanceTimeBy(SystemClock.uptimeMillis() - rule.mainClock.currentTime)
        val d = rule.mainClock.currentTime - SystemClock.uptimeMillis()
        if (d > 0) ShadowSystemClock.advanceBy(Duration.ofMillis(d))
    }

    private fun frame() {
        apply()
        rule.mainClock.advanceTimeByFrame()
        sync()
    }

    private fun until(what: String, ok: () -> Boolean) {
        var n = 0
        while (!ok()) {
            frame()
            assertTrue(what, ++n < MAX_FRAMES)
        }
    }

    private fun settle() {
        apply()
        rule.mainClock.advanceTimeBy(SETTLE, ignoreFrameDuration = true)
        apply()
        rule.mainClock.advanceTimeByFrame()
        sync()
    }

    private fun send(action: Int, x: Float, y: Float, down: Long) {
        val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0).also { it.source = InputDevice.SOURCE_TOUCHSCREEN }
        app.gate.touch(e) { rule.activity.dispatchTouchEvent(it) }
        e.recycle()
    }

    private fun tap(x: Float, y: Float) {
        sync()
        val d = SystemClock.uptimeMillis()
        send(MotionEvent.ACTION_DOWN, x, y, d)
        ShadowSystemClock.advanceBy(Duration.ofMillis(TAP_MS))
        send(MotionEvent.ACTION_UP, x, y, d)
        apply()
    }

    private fun shot(): Bitmap {
        val v = rule.activity.findViewById<View>(android.R.id.content)
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(b)) }
        return b
    }

    private fun red(b: Bitmap, x: Int, y: Int) = Color.red(b.getPixel(x, y))

    private fun opened(y: Int): Bitmap {
        until("premise: the sheet opens") { stack.overlay?.kind == OverKind.Sheet }
        assertTrue("premise: the compared pixels lie above the sheet's panel", y < app.menu.panelTop)
        return shot()
    }

    @Test
    fun aQuickplayTileHeldIntoItsSheetDrawsItAtRestUnderTheSheet() {
        val data = QpData(null, ALBUMS.mapIndexed { k, t -> QpItem(QpKind.Album, k.toLong(), t, null) }, emptyList(), emptyList(), 1L)
        launcher(qpSource(data))
        val peek = peekHit(home)
        tap((peek.x0 + peek.x1) / 2f, (peek.y0 + peek.y1) / 2f)
        settle()
        settle()
        val pan = checkNotNull(rig.state).quickplay.pan
        assertTrue("premise: quickplay is in front", pan.front && pan.still)
        val r = QpLayout(home, qpTiles(data), 0).rect(0, 0L)
        val x = r.x0 - EDGE_IN
        val y = (r.y0 + r.y1) / 2
        val tile = data.pins.first()
        rule.runOnUiThread {
            app.host.openMusic(SheetTarget(SheetKind.Tile, tile.title, Listing.AlbumTracks(tile.id), fake.library.generation.value, pin = tile.kind.api(), id = tile.id, pinned = true, from = SheetFrom.Tile))
        }
        val plain = red(opened(y), x, y)
        rule.runOnUiThread { stack.close() }
        settle()
        assertNull("premise: the plain open closed", stack.overlay)
        val rest = shot()
        val downAt = rule.mainClock.currentTime
        rule.onRoot().performTouchInput { down(Offset((r.x0 + r.x1) / 2f, y.toFloat())) }
        repeat(PRESS_FRAMES) { frame() }
        val lit = shot()
        assertTrue("premise: the pressed tile glows beside its edge", red(lit, x, y) > red(rest, x, y) + LIFT)
        val held = red(opened(y), x, y)
        assertTrue("premise: the shot falls inside the press fade", rule.mainClock.currentTime - downAt - Tok.input_keyHoldMs.toLong() < Tok.motion_press.toLong())
        assertTrue("the tile held into its sheet draws at rest under the sheet, as a sheet opened with no press (funeOS player/ui/app.cpp App::long_press :17052, player/ui/quickplay.h Quickplay::reset_presses :171, v0.4.5): $held against $plain", abs(held - plain) < LIFT)
        rule.onRoot().performTouchInput { up() }
        settle()
    }

    private companion object {
        val ALBUMS = listOf("Clusters", "Den", "Early Frost")
        const val SETTLE = 1000L
        const val MAX_FRAMES = 200
        const val TAP_MS = 50L
        const val PRESS_FRAMES = 8
        const val EDGE_IN = 2
        const val LIFT = 20
    }
}
