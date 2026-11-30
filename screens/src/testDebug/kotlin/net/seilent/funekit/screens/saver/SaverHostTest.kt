package net.seilent.funekit.screens.saver

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.runBlocking
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.Listing
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.motion.Overlay
import net.seilent.funekit.kit.saver.SaverStage
import net.seilent.funekit.scale
import net.seilent.funekit.screens.host.IdleClock
import net.seilent.funekit.screens.host.MusicEntry
import net.seilent.funekit.screens.host.StillLevel
import net.seilent.funekit.screens.host.TestApp
import net.seilent.funekit.screens.host.TestScreen
import net.seilent.funekit.screens.host.npHasTrack
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.testFake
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
class SaverHostTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val window = Window(W, H, SDK, none, none, none, none, none)
    private val page = scale(window, Nav.None, Surface.Page, false)
    private val np = scale(window, Nav.None, Surface.NowPlaying, false)
    private val fake = testFake(FakeSet.Demo)
    private val idle = IdleClock(0L)
    private val gate = mutableStateOf(SaverGate())
    private lateinit var app: TestApp

    private fun now(): Long = rule.mainClock.currentTime

    private fun apply() = rule.runOnUiThread { Snapshot.sendApplyNotifications() }

    private fun frames(n: Int) = repeat(n) {
        apply()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun idleFor(ms: Long) {
        apply()
        rule.mainClock.advanceTimeBy(ms)
        apply()
    }

    private fun launch(clock: IdleClock? = idle, g: SaverGate = SaverGate()) {
        runBlocking { fake.player.play(Listing.Songs, fake.library.generation.value, 0, 0) }
        gate.value = g
        val src = MusicSource(fake.library, fake.player, fake.quickplay, fake.favorites, fake.playlists, fake.lyrics)
        app = TestApp(page, np, src, StillLevel) { now() }.also {
            it.idle = clock
            it.saverGate = gate
            it.compose(rule, true)
            rule.waitForIdle()
            rule.mainClock.autoAdvance = false
        }
        rule.runOnIdle { app.stack.reset(listOf(TestScreen.Music(MusicEntry(app.stack.entry(), MusicPage.NowPlaying)))) }
        frames(OPEN_FRAMES)
        until("premise: the queue's track shows") { npHasTrack(app.music.np) }
        rule.runOnIdle { clock?.resumed(true, now()) }
        frames(1)
    }

    private fun until(what: String, ok: () -> Boolean) {
        var n = 0
        while (!rule.runOnIdle(ok)) {
            frames(1)
            assertTrue(what, ++n < MAX_FRAMES)
        }
    }

    private fun shown(): Boolean = rule.runOnIdle { app.host.saverShown }

    private fun stamped(): Long = rule.runOnIdle {
        idle.stamp(now())
        idle.last
    }

    private fun toDue(from: Long, early: Long) = idleFor(from + START_MS - rule.runOnIdle { now() } - early)

    private fun showNow() {
        toDue(stamped(), 0)
        until("premise: the saver shows") { app.host.saverShown }
        frames(1)
    }

    private fun key(action: Int, code: Int): Boolean = rule.runOnIdle { app.host.saverKey(KeyEvent(0L, now(), action, code, 0)) }

    @Test
    fun theSaverShowsTenSecondsAfterTheLastInputOnNowPlayingWhilePlaying() {
        launch()
        val from = stamped()
        toDue(from, EARLY_MS)
        assertFalse("no saver before its 10 s", shown())
        idleFor(EARLY_MS * 2)
        until("the saver shows at its due time") { app.host.saverShown }
        idleFor(FADE_MS)
        until("the fade lands and now playing is no longer drawn") { app.host.saver.full }
    }

    @Test
    fun saverOffAndChargeUnpluggedRefuseTheStartAndChargePluggedShowsIt() {
        launch(g = SaverGate(SaverMode.Off))
        idleFor(LONG_MS)
        assertFalse("SAVER OFF shows none", shown())
        rule.runOnIdle { gate.value = SaverGate(SaverMode.Charge, 0) }
        idleFor(LONG_MS)
        assertFalse("CHARGE unplugged shows none", shown())
        rule.runOnIdle { gate.value = SaverGate(SaverMode.Charge, PLUGGED_USB) }
        until("CHARGE plugged shows it") { app.host.saverShown }
    }

    @Test
    fun aPauseAnAwayWindowAndAHeldFingerEachRefuseTheStartAndEachEndRestartsTheTenSeconds() {
        launch()
        runBlocking { fake.player.pause() }
        idleFor(LONG_MS)
        assertFalse("paused shows none", shown())
        runBlocking { fake.player.resume() }
        until("premise: it plays again") { fake.player.state.value.playing }
        val played = rule.runOnIdle { now() }
        toDue(played, EARLY_MS)
        assertFalse("a play start waits its 10 s", shown())
        idleFor(EARLY_MS * 2)
        until("it shows 10 s after the play start") { app.host.saverShown }
        rule.runOnIdle { app.host.saverLand() }
        rule.runOnIdle { idle.resumed(false, now()) }
        idleFor(LONG_MS)
        assertFalse("away shows none", shown())
        val back = rule.runOnIdle {
            idle.resumed(true, now())
            now()
        }
        toDue(back, EARLY_MS)
        assertFalse("a resume restarts the 10 s", shown())
        rule.runOnIdle { idle.touch(MotionEvent.ACTION_DOWN, now()) }
        idleFor(LONG_MS)
        assertFalse("a held finger shows none", shown())
        val up = rule.runOnIdle {
            idle.touch(MotionEvent.ACTION_UP, now())
            now()
        }
        toDue(up, -EARLY_MS)
        until("it shows 10 s after the up") { app.host.saverShown }
    }

    @Test
    fun aPlayStartTheWindowDidNotSeeLeavesTheTimeoutRuleOnTheLastInput() {
        launch(g = SaverGate(offAfterMs = QUIET_TIMEOUT_MS))
        runBlocking { fake.player.pause() }
        val last = stamped()
        idleFor(QUIET_MS)
        runBlocking { fake.player.resume() }
        idleFor(LONG_MS)
        assertFalse("the timeout due at the play start's 10 s refuses it", shown())
        assertEquals("the play start stamps no input", last, rule.runOnIdle { idle.last })
    }

    @Test
    fun theScreenOffRuleRefusesASaverTheTimeoutWouldCutAndReadsTheLastInput() {
        launch(g = SaverGate(offAfterMs = START_MS))
        idleFor(LONG_MS)
        assertFalse("a timeout at the due time refuses it", shown())
        rule.runOnIdle { gate.value = SaverGate(offAfterMs = START_MS + EARLY_MS) }
        val from = stamped()
        toDue(from, -EARLY_MS)
        until("a timeout past the due time lets it show") { app.host.saverShown }
    }

    @Test
    fun thePowerRowsKeepTheScreenOnAndLiftTheScreenOffRefusal() {
        launch(g = SaverGate(offAfterMs = START_MS, plugged = PLUGGED_USB, keepOn = KeepOn(KeepCharge.Any)))
        assertTrue("the power rows keep the screen on", rule.runOnIdle { app.host.keepScreenOn })
        idleFor(START_MS)
        until("the kept screen lifts the refusal") { app.host.saverShown }
        rule.runOnIdle { gate.value = SaverGate(plugged = PLUGGED_USB, keepOn = KeepOn(KeepCharge.Ac)) }
        assertFalse("an AC row on USB keeps nothing", rule.runOnIdle { app.host.keepScreenOn })
        rule.runOnIdle { gate.value = SaverGate(keepOn = KeepOn(playing = true)) }
        assertTrue("on while playing holds on now playing", rule.runOnIdle { app.host.keepScreenOn })
    }

    @Test
    fun volumeKeysKeepItAndAnyOtherKeyWakesItWithItsUpEaten() {
        launch()
        showNow()
        assertFalse("a volume down passes", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN))
        assertFalse("its up passes", key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN))
        assertFalse("next passes", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT))
        assertTrue("volume and next keep it", shown() && !rule.runOnIdle { app.host.saver.hiding })
        assertTrue("a key wakes and is eaten", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue("a key wakes it", rule.runOnIdle { app.host.saver.hiding })
        assertTrue("its up is eaten with its down", key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse("a second up is not eaten", key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        idleFor(FADE_MS)
        until("the fade out ends") { !app.host.saverShown }
    }

    @Test
    fun backByTheDispatcherWakesKeepsNowPlayingAndCountsABack() {
        launch()
        showNow()
        val backs = rule.runOnIdle { app.stack.backs }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        frames(1)
        assertEquals("Back counts one back", backs + 1, rule.runOnIdle { app.stack.backs })
        assertTrue("Back wakes the saver", rule.runOnIdle { app.host.saver.hiding })
        idleFor(FADE_MS)
        until("the fade out ends") { !app.host.saverShown }
        assertTrue("now playing stays on top", rule.runOnIdle { app.stack.top?.let(app.host::isNp) == true })
    }

    @Test
    fun aLandEndsItAtOnceAndNoSaverShowsForTenSecondsAfter() {
        launch()
        showNow()
        assertEquals("60 Hz is asked while shown", SAVER_HZ_ASKED, rule.runOnIdle { rule.activity.window.attributes.preferredRefreshRate })
        val at = rule.runOnIdle {
            app.host.saverLand()
            now()
        }
        frames(1)
        assertFalse("a land ends it at once", shown())
        assertEquals("60 Hz is no longer asked", 0f, rule.runOnIdle { rule.activity.window.attributes.preferredRefreshRate })
        toDue(at, EARLY_MS)
        assertFalse("no saver within 10 s of its land", shown())
        idleFor(EARLY_MS * 2)
        until("it shows again 10 s after the land") { app.host.saverShown }
    }

    @Test
    fun aTouchWakesItAndItsGestureReachesNoPage() {
        launch()
        showNow()
        rule.onRoot().performTouchInput { down(center) }
        frames(1)
        assertTrue("a down wakes it and holds the gesture", rule.runOnIdle { app.host.saver.hiding && app.host.saver.waking })
        idleFor(FADE_MS)
        until("the fade out ends under the finger") { !app.host.saverShown }
        rule.onRoot().performTouchInput { up() }
        frames(1)
        assertFalse("the up ends the waking gesture", rule.runOnIdle { app.host.saver.waking })
        assertTrue("the tap played or paused nothing", rule.runOnIdle { fake.player.state.value.playing })
    }

    @Test
    fun inputDuringTheFadeOutLandsItAndGoesOn() {
        launch()
        showNow()
        assertTrue("the waking key is eaten", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue("a key wakes the saver", rule.runOnIdle { app.host.saver.hiding })
        frames(1)
        assertFalse("a key in the fade out goes on", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        assertFalse("and lands it", shown())
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT)
        showNow()
        assertTrue("the waking key is eaten", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        frames(1)
        assertTrue("premise: the fade out runs", rule.runOnIdle { app.host.saver.hiding })
        rule.onRoot().performTouchInput { down(Offset(width / 2f, height / ART_THIRD)) }
        frames(1)
        assertFalse("a down in the fade out lands it", shown())
        assertTrue("and reaches now playing", rule.runOnIdle { app.music.np.touching() })
        rule.onRoot().performTouchInput { up() }
        frames(1)
    }

    @Test
    fun aDownOnTheVolumePlateClosesThePlateAndWakesTheSaver() {
        launch()
        showNow()
        rule.runOnIdle { app.host.volPress(1) }
        until("premise: the plate opens") { app.stack.overlay?.kind == OverKind.Volume && app.host.hud.visible(now()) }
        assertTrue("the plate keeps the saver", shown() && !rule.runOnIdle { app.host.saver.hiding })
        assertFalse("a key with the plate up goes to the plate", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse("and keeps the saver", rule.runOnIdle { app.host.saver.hiding })
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        rule.onRoot().performTouchInput { down(center) }
        frames(2)
        assertNull("the down closes the plate within two frames", rule.runOnIdle { app.stack.overlay })
        assertTrue("and wakes the saver", rule.runOnIdle { app.host.saver.hiding })
        rule.onRoot().performTouchInput { up() }
        frames(1)
    }

    @Test
    fun aFocusLossKeepsTheSaverAndStopsItsFramesUntilTheGain() {
        launch()
        showNow()
        idleFor(FADE_MS)
        until("the fade lands") { app.host.saver.full }
        rule.runOnIdle { idle.focus(false, now()) }
        frames(2)
        val t0 = rule.runOnIdle { app.host.saver.tick }
        idleFor(STILL_MS)
        assertEquals("no frame steps while the focus is away", t0, rule.runOnIdle { app.host.saver.tick })
        assertTrue("the saver stays", shown())
        rule.runOnIdle { idle.focus(true, now()) }
        until("the focus gain starts its frames again") { app.host.saver.tick > t0 }
    }

    @Test
    fun aTurnOffNowPlayingLandsIt() {
        launch()
        showNow()
        rule.runOnIdle { app.stack.push(TestScreen.Music(MusicEntry(app.stack.entry(), MusicPage.Hub)), MoveKind.T3) }
        frames(2)
        assertFalse("a turn off now playing lands it", shown())
    }

    @Test
    fun anOverlayOpeningLandsIt() {
        launch()
        showNow()
        rule.runOnIdle { app.stack.open(Overlay(OverKind.Jump)) }
        frames(2)
        assertFalse("an overlay other than the plate lands it", shown())
    }

    @Test
    fun aScaleChangeLandsIt() {
        launch()
        showNow()
        rule.runOnIdle { app.page = scale(Window(W, H - NAV_CUT, SDK, none, none, none, none, none), Nav.None, Surface.Page, false) }
        frames(2)
        assertFalse("a scale change lands it", shown())
    }

    @Test
    fun anOverlayHeldPastTheDueTimeRefusesTheStartAndItsCloseShowsItAtOnce() {
        launch()
        val o = Overlay(OverKind.Jump)
        rule.runOnIdle { app.stack.open(o) }
        until("premise: the overlay is up") { app.stack.overlay === o }
        idleFor(LONG_MS)
        assertFalse("an open overlay refuses the start", shown())
        assertEquals("no saver showed under it", Long.MIN_VALUE, rule.runOnIdle { app.host.saver.landedAt })
        rule.runOnIdle { app.stack.close() }
        var n = 0
        while (!shown() && n < CLOSE_FRAMES) {
            frames(1)
            n++
        }
        assertTrue("its close shows the saver at once, within $CLOSE_FRAMES frames", shown())
    }

    @Test
    fun nowPlayingOffTopAndTheLyricsViewEachRefuseTheStart() {
        launch()
        rule.runOnIdle { app.stack.reset(listOf(TestScreen.Music(MusicEntry(app.stack.entry(), MusicPage.Hub)))) }
        stamped()
        idleFor(LONG_MS)
        assertFalse("a page on top refuses it", shown())
        assertEquals("no saver showed under the page", Long.MIN_VALUE, rule.runOnIdle { app.host.saver.landedAt })
        val timed = checkNotNull(fake.lyricTrack(TIMED)) { "premise: the demo set has its $TIMED lyrics track" }
        rule.runOnIdle { app.lyricsOn = true }
        until("premise: the host takes the lyrics view") { app.music.np.lyricsView }
        runBlocking { fake.player.play(listOf(timed), 0, 0) }
        stamped()
        rule.runOnIdle { app.stack.reset(listOf(TestScreen.Music(MusicEntry(app.stack.entry(), MusicPage.NowPlaying)))) }
        frames(OPEN_FRAMES)
        rule.waitUntil(WAIT_MS) { rule.runOnIdle { app.music.np.shown.track == timed && app.music.np.lyrics.timed(timed, false) } }
        rule.runOnIdle { app.music.np.lyrics.wanted(true) }
        until("premise: the lyrics view shows on the timed track") { app.music.np.shown.track == timed && app.music.np.lyricsShown() }
        assertFalse("premise: no saver is up when the lyrics view shows", shown())
        stamped()
        idleFor(LONG_MS)
        assertTrue("premise: the lyrics view still shows", rule.runOnIdle { app.music.np.lyricsShown() })
        assertFalse("the lyrics view refuses it", shown())
        assertEquals("no saver showed over the lyrics view", Long.MIN_VALUE, rule.runOnIdle { app.host.saver.landedAt })
    }

    @Test
    fun aSeekRampThatOutlivesItsKeyAndThePlateRefusesTheStartAndItsEndShowsItAtOnce() {
        launch()
        rule.runOnIdle { app.host.seekKey(-1) { true } }
        until("premise: the key seek opens the plate") { app.stack.overlay?.kind == OverKind.Volume }
        rule.runOnIdle { app.stack.close() }
        until("premise: the plate closes") { app.stack.overlay == null }
        assertTrue("premise: the ramp outlives the plate", rule.runOnIdle { app.host.seekOn })
        stamped()
        idleFor(LONG_MS)
        assertTrue("premise: the ramp runs past the due time with no key held", rule.runOnIdle { app.host.seekOn && !idle.held })
        assertFalse("a seek ramp refuses the start", shown())
        assertEquals("no saver showed under the ramp", Long.MIN_VALUE, rule.runOnIdle { app.host.saver.landedAt })
        rule.runOnIdle { app.host.seekStop() }
        var n = 0
        while (!shown() && n < CLOSE_FRAMES) {
            frames(1)
            n++
        }
        assertTrue("the ramp's end shows the saver at once, within $CLOSE_FRAMES frames", shown())
    }

    @Test
    fun aFullSaverHidesNowPlayingAndThePlatesStrip() {
        launch()
        assertTrue("premise: the strip shows on now playing", rule.runOnIdle { app.host.npStripShown() })
        showNow()
        assertFalse("no strip over the saver", rule.runOnIdle { app.host.npStripShown() })
        idleFor(FADE_MS)
        until("the fade lands") { app.host.saver.full }
        assertTrue("now playing is not drawn under a full saver", rule.runOnIdle { app.host.npCovered })
        rule.runOnIdle { app.host.saverLand() }
        frames(1)
        assertFalse("a land uncovers now playing", rule.runOnIdle { app.host.npCovered })
        assertTrue("and the strip shows again", rule.runOnIdle { app.host.npStripShown() })
    }

    private fun composeView(): View = ((rule.activity.findViewById<ViewGroup>(android.R.id.content)).getChildAt(0) as ViewGroup).getChildAt(0)

    @Test
    fun theKeepRuleHoldsTheWindowOnAndItsDisposeLetsGo() {
        launch(g = SaverGate(plugged = PLUGGED_USB, keepOn = KeepOn(KeepCharge.Any)))
        frames(1)
        assertTrue("the kept screen holds the window on", rule.runOnIdle { composeView().keepScreenOn })
        rule.runOnIdle { gate.value = SaverGate() }
        frames(1)
        assertFalse("no keep, no hold", rule.runOnIdle { composeView().keepScreenOn })
        rule.runOnIdle { gate.value = SaverGate(plugged = PLUGGED_USB, keepOn = KeepOn(KeepCharge.Any)) }
        frames(1)
        assertTrue("the kept screen holds the window on again", rule.runOnIdle { composeView().keepScreenOn })
        rule.runOnIdle { app.hosted = false }
        frames(1)
        assertFalse("leaving composition lets the window go", rule.runOnIdle { composeView().keepScreenOn })
    }

    @Test
    fun aTrackChangeWhileShownCutsToTheInterludeAndLightsNowPlayingOnceItsArtIsIn() {
        launch()
        showNow()
        idleFor(FADE_MS)
        until("the fade lands") { app.host.saver.full }
        val e = rule.runOnIdle { checkNotNull(app.host.saver.scenes) }
        until("premise: a scene runs") { e.stage(now()) == SaverStage.Scene }
        runBlocking { fake.player.next() }
        until("the change cuts to the interlude") { e.startAt >= 0 }
        val ask = rule.runOnIdle { e.askFrom }
        frames(1)
        rule.waitUntil("the next track's art read, relaunched by the frame after the change, lands", WAIT_MS) { rule.runOnIdle { app.music.np.artFor == app.music.np.shown.track } }
        until("now playing lights") { e.lightAt >= 0 }
        val light = rule.runOnIdle { e.lightAt }
        assertTrue("now playing lights at the first frame its art is in, before the cap: $ask to $light", light >= ask && light < ask + HOLD_CAP_MS)
        assertTrue("the saver stays", shown())
    }

    @Test
    fun noClockShowsNoSaverAndHoldsNoScreen() {
        launch(clock = null, g = SaverGate(keepOn = KeepOn(KeepCharge.Any), plugged = PLUGGED_USB))
        idleFor(LONG_MS)
        assertFalse("no clock, no saver", shown())
        assertFalse(rule.runOnIdle { app.host.keepScreenOn })
    }

    private companion object {
        const val W = 720
        const val H = 1280
        const val SDK = 35
        const val OPEN_FRAMES = 30
        const val MAX_FRAMES = 600
        const val EARLY_MS = 32L
        const val LONG_MS = 15_000L
        const val TIMED = "short"
        const val WAIT_MS = 5_000L
        const val NAV_CUT = 48
        const val CLOSE_FRAMES = 40
        const val ART_THIRD = 3f
        const val STILL_MS = 3_000L
        const val QUIET_MS = 50_000L
        const val QUIET_TIMEOUT_MS = 60_000L
        const val PLUGGED_USB = 2
        const val SAVER_HZ_ASKED = 60f
        val FADE_MS = Tok.motion_saver.toLong()
    }
}
