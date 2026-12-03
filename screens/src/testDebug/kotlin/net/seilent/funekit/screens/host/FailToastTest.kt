package net.seilent.funekit.screens.host

import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import kotlinx.coroutines.runBlocking
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.Listing
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.motion.Overlay
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class FailToastTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val window = Window(W, H, SDK, none, none, none, none, none)
    private val page = scale(window, Nav.None, Surface.Page)
    private val np = scale(window, Nav.None, Surface.NowPlaying)
    private val fake = testFake(FakeSet.Main)
    private val music = MusicSource(fake.library, fake.player, fake.quickplay, fake.favorites, fake.playlists, fake.lyrics)
    private lateinit var app: TestApp
    private val stack get() = app.stack

    private fun launch() {
        app = TestApp(page, np, music, StillLevel) { rule.mainClock.currentTime }
        app.compose(rule, false)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        frames(OPEN_FRAMES)
        rule.runOnIdle { stack.reset(listOf(TestScreen.Music(MusicEntry(stack.entry(), MusicPage.Hub)))) }
        frames(OPEN_FRAMES)
    }

    private fun apply() = rule.runOnUiThread { Snapshot.sendApplyNotifications() }

    private fun frames(n: Int) = repeat(n) {
        apply()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun idle(ms: Long) {
        apply()
        rule.mainClock.advanceTimeBy(ms)
        frames(OPEN_FRAMES)
    }

    private fun id(title: String): Long = runBlocking {
        val v = fake.library.view()
        v.page(Listing.Songs, 0, v.page(Listing.Songs, 0, 0).total).rows.first { it.title == title }.id
    }

    private fun playBroken() {
        runBlocking { fake.player.play(listOf(id(BROKEN), id(NEXT)), 0, 0) }
        frames(OPEN_FRAMES)
    }

    private fun toast(): Pair<String, Boolean> = rule.runOnIdle { app.toast.artist to app.toast.visible(rule.mainClock.currentTime) }

    private fun over(kind: OverKind): Overlay {
        val o = Overlay(kind)
        rule.runOnIdle { stack.open(o) }
        frames(OPEN_FRAMES)
        return o
    }

    @Test
    fun aBrokenTrackToastsCantPlayItsTitleOnOneLine() {
        launch()
        playBroken()
        assertEquals("(funeOS player/ui/app.cpp App::fail_show :22063-22073, fail_text :22003-22008, v0.4.5)", "Can't play $BROKEN." to true, toast())
        assertTrue("one line", rule.runOnIdle { app.toast.typed })
    }

    @Test
    fun theNextSongsTrackToastWaitsForTheFailToast() {
        launch()
        runBlocking { fake.player.play(listOf(id(FIRST)), 0, 0) }
        idle(Tok.motion_toastHold.toLong() + TOAST_OUT)
        playBroken()
        assertEquals("premise: the fail toast shows", "Can't play $BROKEN." to true, toast())
        assertFalse("the next song's track toast waits (funeOS player/ui/app.cpp App::track_toast_tick :22166, v0.4.5)", rule.runOnIdle { app.toast.isTrack })
        idle(Tok.motion_toastHold.toLong() + TOAST_OUT)
        assertTrue("then shows once the fail toast has gone", rule.runOnIdle { app.toast.isTrack && app.toast.visible(rule.mainClock.currentTime) })
    }

    @Test
    fun aFailUnderADialogWaitsForItToClose() {
        launch()
        over(OverKind.Dlg)
        playBroken()
        assertFalse("no fail toast under a dialog (funeOS player/ui/app.cpp App::fail_blocked :22075-22079, v0.4.5)", toast().second)
        rule.runOnIdle { stack.close() }
        frames(OPEN_FRAMES)
        assertEquals("the fail shows once the dialog closes", "Can't play $BROKEN." to true, toast())
    }

    @Test
    fun aFailUnderTheVolumePlateWaitsForItToClose() {
        launch()
        over(OverKind.Volume)
        playBroken()
        assertFalse("no fail toast under the volume plate (funeOS player/ui/app.cpp App::fail_blocked :22077, v0.4.5)", toast().second)
        rule.runOnIdle { stack.close() }
        frames(OPEN_FRAMES)
        assertEquals("Can't play $BROKEN." to true, toast())
    }

    companion object {
        private const val W = 720
        private const val H = 1280
        private const val SDK = 35
        private const val OPEN_FRAMES = 30
        private const val TOAST_OUT = 400L
        private const val BROKEN = "Worn Groove"
        private const val NEXT = "Velvet Rope"
        private const val FIRST = "Rust and Velvet"
    }
}
