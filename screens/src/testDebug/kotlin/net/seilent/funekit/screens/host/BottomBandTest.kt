package net.seilent.funekit.screens.host

import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.Row
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.touch.Swipe
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.nowplaying.NowPlayingModel
import net.seilent.funekit.screens.music.nowplaying.NpShown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class BottomBandTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val window = Window(W, H, SDK, none, none, none, none, none)
    private val page = scale(window, Nav.None, Surface.Page)
    private val np = scale(window, Nav.None, Surface.NowPlaying)
    private val song = Row(1, Kind.Song, "Early Frost", "Garnet", null, durationMs = 180000)

    private fun frames(n: Int) = repeat(n) {
        rule.runOnUiThread { Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeByFrame()
    }

    private fun app(atNp: Boolean, lyrics: Boolean = false): TestApp =
        TestApp(page, np, null, StillLevel) { rule.mainClock.currentTime }.also {
            it.lyricsOn = lyrics
            it.compose(rule, root = true)
            rule.waitForIdle()
            rule.mainClock.autoAdvance = false
            if (atNp) {
                rule.runOnIdle {
                    val m = it.music.np
                    m.sync(NpShown.of(listOf(song)), 0)
                    if (lyrics) {
                        m.lyrics.begin(1)
                        m.lyrics.load(1, "[00:01.00]one\n[00:02.00]two", 0)
                        m.lyrics.wanted(true)
                        m.lyrics.open(1, false)
                    }
                    it.host.resetNp(listOf(TestScreen.Music(MusicEntry(it.stack.entry(), MusicPage.Hub))))
                }
            }
            frames(OPEN_FRAMES)
        }

    private fun rest(app: TestApp) {
        var n = 0
        frames(2)
        while (rule.runOnIdle { app.stack.moving }) {
            frames(1)
            assertTrue("the stack comes to rest", ++n < MAX_FRAMES)
        }
    }

    private fun topPage(app: TestApp): MusicPage? = rule.runOnIdle { (app.stack.top as? TestScreen.Music)?.music?.page }

    private fun bandAt(): Offset = Offset(W / 2f, H - (Tok.gesture_bottom * np.stdPpu) / 2f)

    @Test
    fun aSwipeUpFromTheBandOpensTheQueue() {
        val app = app(atNp = true)
        assertTrue("premise: now playing is on top", rule.runOnIdle { app.stack.top?.let(app.host::isNp) == true })
        rule.runOnIdle { app.host.skip(Swipe.Up) }
        rest(app)
        assertEquals("a swipe up from the band opens the queue (funeOS player/ui/app.cpp App::swipe_act :40723-40727, v0.4.5)", MusicPage.Queue, topPage(app))
    }

    @Test
    fun aSwipeUpFromTheBandWithLyricsShownOpensNothing() {
        val app = app(atNp = true, lyrics = true)
        assertTrue("premise: the lyrics show", rule.runOnIdle { app.music.np.lyricsShown() })
        assertTrue(rule.runOnIdle { app.host.npLyricsShown })
        rule.runOnIdle { app.host.skip(Swipe.Up) }
        rest(app)
        assertEquals("no queue opens over the lyrics (funeOS player/ui/app.cpp App::swipe_act :40726, v0.4.5)", MusicPage.NowPlaying, topPage(app))
    }

    @Test
    fun aSwipeUpOffNowPlayingOpensNothing() {
        val app = app(atNp = false)
        assertFalse("premise: now playing is not on top", rule.runOnIdle { app.stack.top?.let(app.host::isNp) == true })
        val under = topPage(app)
        rule.runOnIdle { app.host.skip(Swipe.Up) }
        rest(app)
        assertEquals("off now playing the up opens nothing (funeOS player/ui/app.cpp App::swipe_act :40723, v0.4.5)", under, topPage(app))
    }

    private fun volumeDown(app: TestApp): OverKind? {
        rule.runOnIdle { app.host.openVolume(rule.mainClock.currentTime) }
        frames(OPEN_FRAMES)
        assertEquals("premise: the hud is up", OverKind.Volume, rule.runOnIdle { app.stack.overlay?.kind })
        rule.onRoot().performTouchInput { down(bandAt()) }
        frames(OPEN_FRAMES)
        val kind = rule.runOnIdle { app.stack.overlay?.kind }
        rule.onRoot().performTouchInput { up() }
        frames(OPEN_FRAMES)
        return kind
    }

    @Test
    fun aVolumeTouchInTheBottomBandActsWhenTheBandIsReleased() {
        val app = app(atNp = true)
        assertNull("premise: a reserved band passes the touch and cuts the hud", volumeDown(app))
        app.bottomBandOn = false
        assertEquals("a released band keeps the touch on the hud (funeOS player/ui/hud.cpp VolumeHud::event :466, app.cpp App::vol_touch :18717, v0.4.5)", OverKind.Volume, volumeDown(app))
    }

    private fun slideArmed(app: TestApp): Boolean {
        rule.onRoot().performTouchInput { down(bandAt()) }
        frames(DOWN_FRAMES)
        val armed = rule.runOnIdle { app.music.np.slide.armed }
        rule.onRoot().performTouchInput { up() }
        frames(OPEN_FRAMES)
        return armed
    }

    @Test
    fun aNowPlayingSlideArmsInTheReleasedBand() {
        val app = app(atNp = true)
        assertFalse("premise: a reserved band arms no slide", slideArmed(app))
        app.bottomBandOn = false
        assertTrue("a released band arms the slide (funeOS player/ui/nowplaying.cpp NowPlaying::event :2620-2621, app.cpp App::handle :21167, v0.4.5)", slideArmed(app))
    }

    @Test
    fun theRingRowReachesTheBottomWhenTheBandIsReleased() {
        val g = NpLayout(np)
        val m = NowPlayingModel()
        m.sync(NpShown.of(listOf(song)), 0)
        val y = g.s.stdH - Tok.gesture_bottom / 2
        assertTrue("premise: the ring row reaches into the band", 2 * g.ringYU - g.titleBottomU > y)
        assertEquals("premise: a reserved band keeps the ring row out of it", -1, m.ringAt(g, g.ringCxU(1), y))
        m.bottomBand = false
        assertEquals("a released band lets the ring row reach the bottom (funeOS player/ui/nowplaying.cpp NowPlaying::ring_hit :2256-2263, v0.4.5)", 1, m.ringAt(g, g.ringCxU(1), y))
    }

    companion object {
        private const val W = 720
        private const val H = 1280
        private const val SDK = 35
        private const val OPEN_FRAMES = 40
        private const val MAX_FRAMES = 200
        private const val DOWN_FRAMES = 2
    }
}
