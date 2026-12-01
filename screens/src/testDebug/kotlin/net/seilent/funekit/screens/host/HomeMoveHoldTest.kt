package net.seilent.funekit.screens.host

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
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
import net.seilent.funekit.kit.home.HomeEntry
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.HomeMove
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.sheet.MusicScenes
import net.seilent.funekit.screens.music.testFake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.lang.reflect.Proxy
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class HomeMoveHoldTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private data class Entry(override val word: String, override val sub: String) : HomeEntry

    private val none = Insets(0, 0, 0, 0)
    private val a105 = Window(720, 1280, 35, none, none, none, none, none, Dpi(406.4f, 406.4f, 360, 720, 1280, 1, 720, 1280))
    private val home = scale(a105, Nav.None, Surface.Home)
    private val entries = listOf(Entry("music", "albums artists"), Entry("playlists", "now playing saved"), Entry("history", "recent new"))
    private val fake = testFake(FakeSet.Demo)
    private val music = MusicSource(fake.library, fake.player, fake.quickplay, fake.favorites, fake.playlists, fake.lyrics)
    private lateinit var app: TestApp

    private fun sync() {
        if (rule.mainClock.currentTime < SystemClock.uptimeMillis()) rule.mainClock.advanceTimeBy(SystemClock.uptimeMillis() - rule.mainClock.currentTime)
        val d = rule.mainClock.currentTime - SystemClock.uptimeMillis()
        if (d > 0) ShadowSystemClock.advanceBy(Duration.ofMillis(d))
    }

    private fun frame() {
        rule.runOnUiThread { Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeByFrame()
        sync()
    }

    private fun settle() {
        rule.runOnUiThread { Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeBy(SETTLE, ignoreFrameDuration = true)
        frame()
    }

    private fun ringAlphas(draw: (DrawRecord) -> Unit): List<Float> {
        val out = ArrayList<Float>()
        val rec = Proxy.newProxyInstance(DrawRecord::class.java.classLoader, arrayOf(DrawRecord::class.java)) { _, f, a ->
            if ((f.name == "ring" || f.name.startsWith("ring-")) && a[0] == "home.ring") out += a[3] as Float
            (a?.lastOrNull() as? Function0<*>)?.invoke()
            null
        } as DrawRecord
        draw(rec)
        return out
    }

    @Test
    fun aPageMoveDrawsTheHomeRingAtFullWhileATrackIsLoaded() {
        val id = runBlocking { fake.library.view().page(Listing.Songs, 0, 1).rows.first().id }
        runBlocking { fake.player.play(listOf(id), 0, 0) }
        val rig = TestHome(home, entries, null)
        app = TestApp(scale(a105, Nav.None, Surface.Page), scale(a105, Nav.None, Surface.NowPlaying), music, StillLevel) { SystemClock.uptimeMillis() }
        app.homeHost = rig
        app.compose(rule, root = true)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        settle()
        assertNotNull("premise: a track is loaded", app.host.feed)
        rule.runOnUiThread { app.host.openNp(npOpenForm(true, false)) }
        var n = 0
        while (app.stack.turn?.kind != MoveKind.T7) {
            frame()
            assertTrue("the open starts T7", ++n < MAX_FRAMES)
        }
        val side = checkNotNull(app.movePaint.ctx.home) { "the T7 from home carries its home side" }
        sync()
        val now = SystemClock.uptimeMillis()
        val sc = MusicScenes()
        val drawn = ringAlphas { rec ->
            sc.draw(sc.a105) { with(side.paint) { home(HomeMove(1f, -1, 0f, Roles.homeSubtitle.alpha, side.off), now, rec) } }
        }
        assertEquals("the move's home ring draws at alpha.full with a track loaded (funeOS player/ui/app.cpp ring_level :659, ring_alpha :661, v0.4.5)", listOf(Tok.alpha_full), drawn)
    }

    companion object {
        private const val SETTLE = 1000L
        private const val MAX_FRAMES = 200
    }
}
