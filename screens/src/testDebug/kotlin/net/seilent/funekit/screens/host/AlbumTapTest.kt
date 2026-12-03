package net.seilent.funekit.screens.host

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import kotlinx.coroutines.runBlocking
import net.seilent.funekit.Dpi
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.Listing
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.stack.Phase
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.album.AlbumGeo
import net.seilent.funekit.screens.music.album.AlbumModel
import net.seilent.funekit.screens.music.testFake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class AlbumTapTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val a105 = Window(720, 1280, 35, none, none, none, none, none, Dpi(406.4f, 406.4f, 360, 720, 1280, 1, 720, 1280))
    private val page = scale(a105, Nav.None, Surface.Page)
    private lateinit var app: TestApp
    private val stack get() = app.stack
    private val gate get() = app.gate

    private val fake = testFake(FakeSet.Demo)
    private val music = MusicSource(fake.library, fake.player, fake.quickplay, fake.favorites, fake.playlists, fake.lyrics)

    private fun launcher() {
        app = TestApp(page, page, music, StillLevel) { SystemClock.uptimeMillis() }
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

    private var downAt = 0L

    private fun send(action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downAt = now
        val e = MotionEvent.obtain(downAt, now, action, x, y, 0).also { it.source = InputDevice.SOURCE_TOUCHSCREEN }
        rule.runOnUiThread { gate.touch(e) { rule.activity.dispatchTouchEvent(it) } }
        e.recycle()
        apply()
    }

    private fun tap(x: Float, y: Float) {
        sync()
        send(MotionEvent.ACTION_DOWN, x, y)
        ShadowSystemClock.advanceBy(Duration.ofMillis(TAP_MS))
        sync()
        send(MotionEvent.ACTION_UP, x, y)
    }

    private fun album(): AlbumModel {
        val row = runBlocking { fake.library.view().let { v -> v.page(Listing.Albums, 0, v.page(Listing.Albums, 0, 0).total).rows.first { (it.count ?: 0) >= SONGS } } }
        val screen = TestScreen.Music(MusicEntry(stack.entry(), MusicPage.Album(row.id), head = row))
        rule.runOnUiThread {
            stack.push(screen, MoveKind.T2)
            Snapshot.sendApplyNotifications()
        }
        settle()
        until("premise: the album push lands") { stack.phase == Phase.Rest }
        settle()
        val m = app.models[screen.entry] as AlbumModel
        until("premise: the album holds its rows") { m.count >= SONGS && m.geo != null }
        return m
    }

    private fun tapArt(m: AlbumModel) {
        val a = AlbumGeo(page).artRect(m.track.lift)
        tap((a.x0 + a.x1) / 2f, (a.y0 + a.y1) / 2f)
        settle()
    }

    @Test
    fun aTapOnTheArtScrollsTheTracksToTheDockedRows() {
        launcher()
        val m = album()
        val g = AlbumGeo(page)
        assertEquals("premise: the album opens at its top", 0, m.track.q)
        val docked = minOf(g.above, m.track.max)
        assertTrue("premise: the docked rows lie below the top, $docked", docked > 0)
        tapArt(m)
        assertEquals(
            "a tap on the art aims the tracks at the docked rows (funeOS player/ui/detail.cpp AlbumPage::event :1767, :1817-1820, v0.4.5)",
            docked,
            m.track.q,
        )
        assertFalse("and plays nothing", stack.armed)
        assertEquals(Phase.Rest, stack.phase)
    }

    @Test
    fun aTapOnTheArtOfAScrolledAlbumLeavesItWhereItIs() {
        launcher()
        val m = album()
        val g = AlbumGeo(page)
        val docked = minOf(g.above, m.track.max)
        assertTrue("premise: the album scrolls past its docked rows, max ${m.track.max}", m.track.max > docked)
        rule.runOnUiThread { m.lists.first().toPx(m.track.max) }
        settle()
        val q = m.track.q
        assertTrue("premise: scrolled past the docked rows, q $q", q > docked)
        tapArt(m)
        assertEquals("a tap on the art past the docked rows aims nothing (funeOS player/ui/detail.cpp AlbumPage::event :1818, v0.4.5)", q, m.track.q)
        assertFalse(stack.armed)
    }

    companion object {
        private const val SETTLE = 1000L
        private const val MAX_FRAMES = 200
        private const val TAP_MS = 50L
        private const val SONGS = 8
    }
}
