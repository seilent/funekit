package net.seilent.funekit.screens.host

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import kotlinx.coroutines.test.TestCoroutineScheduler
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.testFake
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class JumpLeadHostTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val window = Window(W, H, SDK, none, none, none, none, none)
    private val fake = testFake(FakeSet.Demo, TestCoroutineScheduler())
    private val music = MusicSource(fake.library, fake.player, fake.quickplay, fake.favorites, fake.playlists, fake.lyrics)

    private fun content(): View = rule.activity.findViewById(android.R.id.content)

    private fun frames(n: Int) = repeat(n) {
        rule.runOnUiThread { Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeByFrame()
    }

    @Test
    fun aDisplayRateGivesItsPeriodAndNoRateTheDefault() {
        assertEquals("90 Hz leads by 11 ms (funeOS player/ui/app.h App::jump_lead :2903, v0.4.5)", PERIOD_90HZ, displayLead(HZ_90))
        assertEquals("60 Hz leads by 17 ms", PERIOD_DEFAULT, displayLead(HZ_60))
        for (hz in listOf(null, 0f, -1f)) assertEquals("rate $hz is no rate: the default 16666667 ns period (funeOS player/ui/app.h :4215, the presenters' 16667 us in gfx/present.h :218, :502, v0.4.5)", PERIOD_DEFAULT, displayLead(hz))
    }

    @Test
    fun theHostsJumpGridLeadsByItsViewsDisplayPeriod() {
        val app = TestApp(scale(window, Nav.None, Surface.Page), scale(window, Nav.None, Surface.NowPlaying), music, StillLevel) { rule.mainClock.currentTime }
        app.compose(rule, false)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        frames(OPEN_FRAMES)
        rule.runOnIdle { shadowOf(content().display).setRefreshRate(HZ_90) }
        val rate = rule.runOnIdle { content().display?.refreshRate }
        assertEquals("premise: the host's view reports the set rate", HZ_90, rate ?: -1f, RATE_TOL)
        val hub = TestScreen.Music(MusicEntry(app.stack.entry(), MusicPage.Hub, null))
        rule.runOnIdle { app.stack.reset(listOf(hub)) }
        frames(OPEN_FRAMES)
        rule.runOnIdle { app.host.openJump(hub) }
        frames(OPEN_FRAMES)
        val o = rule.runOnIdle { app.stack.overlay }
        assertEquals("premise: the jump grid is up", OverKind.Jump, o?.kind)
        assertEquals("at 90 Hz the host's jump grid leads its open and close by 11 ms (funeOS player/ui/app.h App::jump_lead :2903, v0.4.5)", PERIOD_90HZ, o!!.lead)
    }

    private companion object {
        const val W = 720
        const val H = 1280
        const val SDK = 35
        const val OPEN_FRAMES = 30
        const val HZ_90 = 90f
        const val HZ_60 = 60f
        const val PERIOD_90HZ = 11L
        const val PERIOD_DEFAULT = 17L
        const val RATE_TOL = 0.01f
    }
}
