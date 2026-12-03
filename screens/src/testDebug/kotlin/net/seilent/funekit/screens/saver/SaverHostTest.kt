package net.seilent.funekit.screens.saver

import android.graphics.Bitmap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.api.Library
import net.seilent.funekit.api.LibraryView
import net.seilent.funekit.api.Listing
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.motion.Overlay
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.SaverSlot
import net.seilent.funekit.kit.saver.SaverStage
import net.seilent.funekit.kit.saver.t16Parts
import net.seilent.funekit.scale
import net.seilent.funekit.screens.host.IdleClock
import net.seilent.funekit.screens.host.PhoneSession
import net.seilent.funekit.screens.host.MusicEntry
import net.seilent.funekit.screens.host.StillLevel
import net.seilent.funekit.screens.host.TestApp
import net.seilent.funekit.screens.host.TestScreen
import net.seilent.funekit.screens.host.npHasTrack
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.nowplaying.CoverBlur
import net.seilent.funekit.screens.music.nowplaying.NpPicture
import net.seilent.funekit.screens.music.nowplaying.PhoneRepeat
import net.seilent.funekit.screens.music.nowplaying.PhoneTrack
import net.seilent.funekit.screens.music.testFake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class SaverHostTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val window = Window(W, H, SDK, none, none, none, none, none)
    private val page = scale(window, Nav.None, Surface.Page)
    private val np = scale(window, Nav.None, Surface.NowPlaying)
    private val scheduler = TestCoroutineScheduler()
    private val fake = testFake(FakeSet.Demo, scheduler)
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

    private fun longSong(): Int {
        val i = runBlocking { fake.library.view().page(Listing.Songs, 0, SONGS).rows.indexOfFirst { (it.durationMs ?: 0L) >= LONG_TRACK_MS } }
        assertTrue("premise: the songs hold a long track", i >= 0)
        return i
    }

    private fun launch(clock: IdleClock? = idle, g: SaverGate = SaverGate(), song: Int = 0, lib: Library = fake.library, work: CoroutineContext? = null) {
        runBlocking { fake.player.play(Listing.Songs, fake.library.generation.value, song, 0) }
        gate.value = g
        val src = MusicSource(lib, fake.player, fake.quickplay, fake.favorites, fake.playlists, fake.lyrics)
        app = TestApp(page, np, src, StillLevel) { now() }.also {
            it.idle = clock
            it.saverGate = gate
            if (work != null) it.music.np.workContext = work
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

    private fun asks(): Int = rule.runOnIdle { app.host.saver.store?.asks ?: 0 }

    private fun held(p: NpPicture): NpPicture? = rule.runOnIdle { app.host.saver.store?.of(p) }

    private fun shows(p: NpPicture) {
        rule.runOnIdle { app.backdropFlow.value = p }
        idleFor(BACKDROP_MS)
        until("premise: the picture shows and its fade ran out") { app.host.npBackdrop.shown === p && !app.host.npBackdrop.fading(now()) }
    }

    private fun photo(): NpPicture = NpPicture(ImageBitmap(PHOTO_W, PHOTO_H)).also(::shows)

    private fun key(action: Int, code: Int, repeat: Int = 0): Boolean = rule.runOnIdle { app.host.saverKey(KeyEvent(0L, now(), action, code, repeat)) }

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
        assertTrue("volume keeps it", shown() && !rule.runOnIdle { app.host.saver.hiding })
        assertTrue("a key wakes and is eaten", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue("a key wakes it into now playing", rule.runOnIdle { app.host.saver.zoom != null && !app.host.saver.up })
        assertTrue("its up is eaten with its down", key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse("a second up is not eaten", key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        idleFor(WAKE_MS)
        until("the wake ends") { app.host.saver.zoom == null }
    }

    @Test
    fun aNextTapWhooshesTheSceneOutAndSkipsWithTheSaverUp() {
        launch()
        showNow()
        idleFor(FADE_MS_STAGED)
        val e = rule.runOnIdle { checkNotNull(app.host.saver.scenes) }
        until("premise: a scene runs") { e.stage(now()) == SaverStage.Scene }
        val was = fake.player.state.value.track
        assertTrue("next is eaten", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT))
        assertEquals("the scene runs on until the tap ends", SaverStage.Scene, rule.runOnIdle { e.stage(now()) })
        assertTrue("its up is eaten", key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_NEXT))
        assertEquals("the tap whooshes the scene out", SaverStage.Whoosh, rule.runOnIdle { e.stage(now()) })
        assertTrue("the tap opens the key window", rule.runOnIdle { e.keyUntil > now() })
        until("the tap skips the track") { fake.player.state.value.track != was }
        assertTrue("the saver stays", shown())
    }

    @Test
    fun aHeldNextSeeksWithTheSaverUpUntilItsUp() {
        launch(song = longSong())
        showNow()
        idleFor(FADE_MS_STAGED)
        val was = fake.player.state.value.track
        assertTrue("next is eaten", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT))
        assertTrue("its repeat is eaten", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT, 1))
        until("the held key seeks") { app.host.seekOn }
        frames(PLATE_FRAMES)
        assertTrue("the saver stays through the seek", shown())
        assertNull("the seek opens no plate over the saver", rule.runOnIdle { app.stack.overlay })
        assertTrue("its up is eaten", key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_NEXT))
        until("the seek ends with the key") { !app.host.seekOn }
        assertEquals("a held key skips no track", was, fake.player.state.value.track)
        assertTrue("the saver stays after it", shown())
    }

    @Test
    fun fastForwardSeeksWithTheSaverUpUntilItsUp() {
        launch(song = longSong())
        showNow()
        idleFor(FADE_MS_STAGED)
        assertTrue("fast forward is eaten", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
        until("fast forward seeks") { app.host.seekOn }
        frames(PLATE_FRAMES)
        assertTrue("the saver stays through the seek", shown())
        assertNull("the seek opens no plate over the saver", rule.runOnIdle { app.stack.overlay })
        assertTrue("its up is eaten", key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
        until("the seek ends with the key") { !app.host.seekOn }
        assertTrue("the saver stays after it", shown())
    }

    @Test
    fun backByTheDispatcherWakesKeepsNowPlayingAndCountsABack() {
        launch()
        showNow()
        val backs = rule.runOnIdle { app.stack.backs }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        frames(1)
        assertEquals("Back counts one back", backs + 1, rule.runOnIdle { app.stack.backs })
        assertTrue("Back wakes the saver into now playing", rule.runOnIdle { app.host.saver.zoom != null && !app.host.saver.up })
        idleFor(WAKE_MS)
        until("the wake ends") { app.host.saver.zoom == null }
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
        assertTrue("a down wakes it and holds the gesture", rule.runOnIdle { app.host.saver.zoom != null && app.host.saver.waking })
        idleFor(WAKE_MS)
        until("the wake ends under the finger") { app.host.saver.zoom == null }
        rule.onRoot().performTouchInput { up() }
        frames(1)
        assertFalse("the up ends the waking gesture", rule.runOnIdle { app.host.saver.waking })
        assertTrue("the tap played or paused nothing", rule.runOnIdle { fake.player.state.value.playing })
    }

    @Test
    fun inputDuringTheWakeLandsItAndGoesOn() {
        launch()
        showNow()
        assertTrue("the waking key is eaten", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue("premise: the key wakes it into now playing", rule.runOnIdle { app.host.saver.zoom != null })
        frames(1)
        assertFalse("a key in the wake goes on", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue("and lands it", rule.runOnIdle { app.host.saver.zoom == null && !app.host.saver.full })
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT)
        showNow()
        idleFor(FADE_MS_STAGED)
        until("the staged show ends") { app.host.saver.t16At < 0 }
        assertTrue("the waking key is eaten", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("premise: a wake from a scene", rule.runOnIdle { app.host.saver.zoom?.stage.let { it != null && it != SaverStage.In && it != SaverStage.Hold && it != SaverStage.Out } })
        frames(1)
        rule.onRoot().performTouchInput { down(Offset(width / 2f, height / ART_THIRD)) }
        frames(1)
        assertTrue("a down in the wake's first 66 ms lands it", rule.runOnIdle { app.host.saver.zoom == null })
        assertFalse("and is eaten", rule.runOnIdle { app.music.np.touching() })
        rule.onRoot().performTouchInput { up() }
        frames(1)
        showNow()
        idleFor(FADE_MS_STAGED)
        until("the staged show ends again") { app.host.saver.t16At < 0 }
        assertTrue("the waking key is eaten", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        frames(EAT_FRAMES)
        assertTrue("premise: the wake runs past its eat window", rule.runOnIdle { app.host.saver.zoom != null })
        rule.onRoot().performTouchInput { down(Offset(width / 2f, height / ART_THIRD)) }
        frames(1)
        assertTrue("a later down lands it", rule.runOnIdle { app.host.saver.zoom == null })
        assertTrue("and reaches now playing", rule.runOnIdle { app.music.np.touching() })
        rule.onRoot().performTouchInput { up() }
        frames(1)
    }

    @Test
    fun saverOffFadesItOutAndInputDuringTheFadeLandsIt() {
        launch()
        showNow()
        rule.runOnIdle { gate.value = SaverGate(mode = SaverMode.Off) }
        frames(1)
        assertTrue("saver off fades it out", rule.runOnIdle { app.host.saver.hiding && app.host.saver.zoom == null })
        assertFalse("a key in the fade out goes on", key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        assertFalse("and lands it", shown())
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT)
        rule.runOnIdle { gate.value = SaverGate() }
        showNow()
        rule.runOnIdle { gate.value = SaverGate(mode = SaverMode.Off) }
        frames(1)
        assertTrue("premise: the fade out runs", rule.runOnIdle { app.host.saver.hiding && app.host.saver.zoom == null })
        rule.onRoot().performTouchInput { down(Offset(width / 2f, height / ART_THIRD)) }
        frames(1)
        assertFalse("a down in the fade out lands it", shown())
        assertTrue("and reaches now playing", rule.runOnIdle { app.music.np.touching() })
        rule.onRoot().performTouchInput { up() }
        frames(1)
    }

    @Test
    fun aStagedShowZoomsNowPlayingOutAndAWakeInItTurnsBack() {
        launch()
        showNow()
        val t16 = rule.runOnIdle { app.host.saver.t16At }
        assertTrue("the show from now playing is staged", t16 >= 0)
        assertTrue("now playing is covered from the staged show's start", rule.runOnIdle { app.host.saver.full })
        idleFor(FADE_MS_STAGED)
        frames(1)
        assertEquals("the staged show ends with its fade", -1L, rule.runOnIdle { app.host.saver.t16At })
        assertTrue("the saver is up after it", shown())
        rule.runOnIdle { app.host.saverLand() }
        showNow()
        val at = rule.runOnIdle { app.host.saver.t16At }
        idleFor(T16_HALF)
        rule.onRoot().performTouchInput { down(center) }
        frames(1)
        val w = rule.runOnIdle { checkNotNull(app.host.saver.zoom) { "premise: the touch wakes it into now playing" } }
        assertEquals("a wake in the staged show turns back from its out", SaverStage.Out, w.stage)
        assertEquals("from the parts it shows", t16Parts(w.t0 - at), w.from)
        assertEquals("the turn back ends with a fade", w.t0 + FADE_MS_STAGED, w.end())
        rule.onRoot().performTouchInput { up() }
        frames(1)
    }

    @Test
    fun aWakeOnNowPlayingZoomsIntoItAndEndsWithItsLegs() {
        launch()
        showNow()
        idleFor(FADE_MS_STAGED)
        until("the staged show ends") { app.host.saver.t16At < 0 }
        rule.onRoot().performTouchInput { down(center) }
        frames(1)
        val w = rule.runOnIdle { checkNotNull(app.host.saver.zoom) { "premise: the touch wakes it into now playing" } }
        assertTrue("the saver lands at the wake", !rule.runOnIdle { app.host.saver.up })
        assertTrue("its frames still show while the wake draws", shown())
        assertTrue("now playing stays covered while the wake draws", rule.runOnIdle { app.host.saver.full })
        assertEquals("a wake from a scene zooms in from its touch", w.t0, w.zoomAt)
        rule.onRoot().performTouchInput { up() }
        idleFor(w.end() - rule.runOnIdle { now() } - EARLY_MS)
        assertTrue("the wake still draws before its end", rule.runOnIdle { app.host.saver.zoom != null })
        until("the wake ends with its legs") { app.host.saver.zoom == null }
        assertFalse("now playing shows after the wake", rule.runOnIdle { app.host.saver.full })
        assertFalse("and no saver frame shows", shown())
        showNow()
        rule.onRoot().performTouchInput { down(center) }
        frames(1)
        rule.onRoot().performTouchInput { up() }
        assertTrue("premise: a second wake runs", rule.runOnIdle { app.host.saver.zoom != null })
        rule.runOnIdle { app.stack.push(TestScreen.Music(MusicEntry(app.stack.entry(), MusicPage.Hub)), MoveKind.T3) }
        frames(2)
        assertTrue("a turn off now playing lands the wake", rule.runOnIdle { app.host.saver.zoom == null })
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
        assertTrue("and wakes the saver", rule.runOnIdle { app.host.saver.zoom != null && !app.host.saver.up })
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
        rule.runOnIdle { app.page = scale(Window(W, H - NAV_CUT, SDK, none, none, none, none, none), Nav.None, Surface.Page) }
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
    fun aWakeInTheInterludeKeepsItsZoomAndOneInItsHoldLandsAtOnce() {
        launch()
        showNow()
        idleFor(FADE_MS)
        until("the fade lands") { app.host.saver.full }
        val e = rule.runOnIdle { checkNotNull(app.host.saver.scenes) }
        until("premise: a scene runs") { e.stage(now()) == SaverStage.Scene }
        runBlocking { fake.player.next() }
        until("now playing lights in the interlude") { e.startAt >= 0 && e.lightAt >= e.startAt }
        val zoom = rule.runOnIdle { e.npZoom() }
        rule.onRoot().performTouchInput { down(center) }
        frames(1)
        val w = rule.runOnIdle { checkNotNull(app.host.saver.zoom) { "premise: a touch in the zoom wakes it into now playing" } }
        assertEquals("a wake in the interlude's zoom keeps its stage", SaverStage.In, w.stage)
        assertEquals("and its zoom", zoom, w.zoomAt)
        rule.onRoot().performTouchInput { up() }
        idleFor(WAKE_MS)
        until("the wake ends") { app.host.saver.zoom == null }
        showNow()
        idleFor(FADE_MS)
        until("the fade lands again") { app.host.saver.full }
        until("premise: a scene runs again") { e.stage(now()) == SaverStage.Scene }
        runBlocking { fake.player.next() }
        until("now playing lights in the second interlude") { e.startAt >= 0 && e.lightAt >= e.startAt }
        idleFor(WAKE_MS + LATE_MS)
        assertEquals("premise: the interlude holds", SaverStage.Hold, rule.runOnIdle { e.stage(now()) })
        rule.onRoot().performTouchInput { down(center) }
        assertTrue("a wake in the hold at rest lands at once", rule.runOnIdle { app.host.saver.zoom == null && !app.host.saverShown && !app.host.saver.full })
        rule.onRoot().performTouchInput { up() }
        frames(1)
    }

    @Test
    fun noClockShowsNoSaverAndHoldsNoScreen() {
        launch(clock = null, g = SaverGate(keepOn = KeepOn(KeepCharge.Any), plugged = PLUGGED_USB))
        idleFor(LONG_MS)
        assertFalse("no clock, no saver", shown())
        assertFalse(rule.runOnIdle { app.host.keepScreenOn })
    }

    private class Arts(private val l: Library) : Library by l {
        @Volatile
        var side = -1
        val reads = AtomicInteger()
        @Volatile
        var answer: (ByteArray?) -> ByteArray? = { it }
        @Volatile
        var hold: CompletableDeferred<Unit>? = null

        override fun view(): LibraryView = Seen(l.view())

        override fun view(generation: Long): LibraryView = Seen(l.view(generation))

        private inner class Seen(private val v: LibraryView) : LibraryView by v {
            override suspend fun art(ref: ArtRef, maxSide: Int): ByteArray? {
                val got = v.art(ref, maxSide)
                if (maxSide != side) return got
                reads.incrementAndGet()
                hold?.await()
                return answer(got)
            }
        }
    }

    private fun scenes(): SaverScenes = rule.runOnIdle { checkNotNull(app.host.saver.scenes) }

    private fun slotLaunch(song: Int = 0): Arts {
        val arts = Arts(fake.library)
        launch(song = song, lib = arts)
        arts.side = scenes().slotSide
        return arts
    }

    private fun slotLines(): List<String> = rule.runOnIdle { app.logs.filter { it.startsWith("saver slot") } }

    private fun rescan() {
        val gen = fake.library.generation.value
        val track = fake.player.state.value.track
        runBlocking { fake.library.rescan() }
        scheduler.runCurrent()
        assertEquals("premise: the rescan moves the generation one step", gen + 1, fake.library.generation.value)
        assertEquals("premise: the rescan keeps the track", track, fake.player.state.value.track)
    }

    private fun slot(): SaverSlot? = rule.runOnIdle { app.host.saver.slot }

    private fun failed(): Boolean = rule.runOnIdle { app.host.saver.slotFailed }

    private fun lands(what: String, ok: () -> Boolean) {
        frames(2)
        rule.waitUntil(what, WAIT_MS) { rule.runOnIdle(ok) }
    }

    private fun slotted(arts: Arts, n: Int) = lands("the slot read $n lands") { arts.reads.get() >= n && app.host.saver.slot != null }

    private fun nextTrack() {
        val was = rule.runOnIdle { app.music.np.shown.track }
        runBlocking { fake.player.next() }
        until("premise: the next track shows") { app.music.np.shown.track != was }
    }

    @Test
    fun theSlotIsReadAtTheSlotSideALeadBeforeTheStart() {
        val arts = slotLaunch()
        val from = stamped()
        toDue(from, LEAD_MS + EARLY_MS)
        frames(1)
        assertEquals("no slot read before a lead ahead of the start", 0, arts.reads.get())
        idleFor(EARLY_MS * 2)
        slotted(arts, 1)
        assertTrue("the read lands within the lead, before the show", rule.runOnIdle { now() } < from + START_MS && !app.host.saverShown)
        assertEquals("one slot read at the slot side", 1, arts.reads.get())
        toDue(from, 0)
        until("the saver shows") { app.host.saverShown }
        assertNotNull("the shown saver keeps the slot", slot())
        assertEquals("still one slot read", 1, arts.reads.get())
    }

    @Test
    fun aSlotReadWithinTheLeadLandsBeforeTheShow() {
        val arts = slotLaunch()
        val from = stamped()
        toDue(from, LEAD_MS - EARLY_MS)
        slotted(arts, 1)
        assertFalse("premise: the read lands before the show", shown())
        val read = slot()
        toDue(from, 0)
        until("the saver shows") { app.host.saverShown }
        assertSame("the show starts with the slot read in its lead", read, slot())
    }

    @Test
    fun aLandDropsTheSlotAndTheNextShowReadsItAgain() {
        val arts = slotLaunch()
        showNow()
        slotted(arts, 1)
        rule.runOnIdle { app.host.saver.land(now()) }
        until("the land drops the slot") { app.host.saver.slot == null }
        showNow()
        slotted(arts, 2)
        assertEquals("the next show reads the slot again", 2, arts.reads.get())
    }

    @Test
    fun aTrackChangeWhileShownReadsTheNewTracksSlot() {
        val arts = slotLaunch()
        showNow()
        slotted(arts, 1)
        val first = slot()
        nextTrack()
        lands("the new track's slot is read") { arts.reads.get() >= 2 && app.host.saver.slot != null && app.host.saver.slot !== first }
    }

    @Test
    fun anInputWithinTheLeadDropsTheSlot() {
        val arts = slotLaunch()
        val from = stamped()
        toDue(from, LEAD_MS - EARLY_MS)
        slotted(arts, 1)
        rule.runOnIdle { idle.touch(MotionEvent.ACTION_DOWN, now()) }
        until("a finger down within the lead drops the slot") { app.host.saver.slot == null }
        assertFalse("the held saver is not due soon", rule.runOnIdle { app.host.saver.soon })
        rule.runOnIdle { idle.touch(MotionEvent.ACTION_UP, now()) }
        frames(READ_FRAMES)
        assertFalse("the input moves the due time past the lead", rule.runOnIdle { app.host.saver.soon })
        assertNull(slot())
    }

    @Test
    fun aCancelledArmWithinTheLeadDropsTheSlot() {
        val arts = slotLaunch()
        val from = stamped()
        toDue(from, LEAD_MS - EARLY_MS)
        slotted(arts, 1)
        assertTrue("premise: the saver is due soon", rule.runOnIdle { app.host.saver.soon })
        rule.runOnIdle { app.saverGate = null }
        frames(READ_FRAMES)
        assertFalse("the cancelled arm is not due soon", rule.runOnIdle { app.host.saver.soon })
        assertNull("its scenes and their slot are gone", rule.runOnIdle { app.host.saver.scenes })
    }

    @Test
    fun aTrackWithNoCoverMakesNoReadAndNoLine() {
        val i = runBlocking { fake.library.view().page(Listing.Songs, 0, ALL_SONGS).rows.indexOfFirst { it.art == null } }
        assertTrue("premise: the songs hold a track with no cover", i >= 0)
        val arts = slotLaunch(i)
        showNow()
        frames(READ_FRAMES)
        assertEquals("a track with no cover is not read", 0, arts.reads.get())
        assertEquals("and logs no slot line", emptyList<String>(), slotLines())
        assertNull(slot())
    }

    @Test
    fun aMissingPictureCutsTheShownArtAndLogsNothing() {
        val arts = slotLaunch()
        arts.answer = { null }
        showNow()
        lands("the slot is read") { arts.reads.get() >= 1 }
        frames(READ_FRAMES)
        assertEquals("a missing picture logs no slot line", emptyList<String>(), slotLines())
        assertNull("no slot", slot())
        assertFalse("and no failed mark, so the lanes cut the shown art", failed())
    }

    @Test
    fun aThrownSlotReadLogsItsLineAndMarksItsKeyUntilItChanges() {
        val arts = slotLaunch()
        arts.answer = { throw IOException("card read") }
        showNow()
        lands("the failed read is marked") { app.host.saver.slotFailed }
        frames(READ_FRAMES)
        assertEquals("one read", 1, arts.reads.get())
        assertEquals("one failed line", 1, slotLines().count { "failed" in it })
        nextTrack()
        lands("the next track reads again") { arts.reads.get() >= 2 }
    }

    @Test
    fun anUndecodableCoverLogsItsLineAndMarksItsKey() {
        val arts = slotLaunch()
        arts.answer = { ByteArray(JUNK) { b -> b.toByte() } }
        showNow()
        lands("the undecodable read is marked") { app.host.saver.slotFailed }
        assertTrue("its line names the cover undecodable", slotLines().any { "failed: undecodable" in it })
    }

    @Test
    fun thePhoneVariantsSlotIsItsBitmapAndReadsNoLibrary() {
        val arts = slotLaunch()
        val art = Bitmap.createBitmap(PHONE_ART, PHONE_ART, Bitmap.Config.ARGB_8888)
        val track = PhoneTrack("Radio", "Wooing", "Veneen", "Yule", true, false, LONG_TRACK_MS, 0L, 0L, 1f, false, PhoneRepeat.Off, 0, 0, art)
        runBlocking { fake.player.pause() }
        rule.runOnIdle { app.phone.value = PhoneSession(track, {}) {} }
        frames(OPEN_FRAMES)
        assertTrue("premise: the session shows as the variant", rule.runOnIdle { app.music.np.variant })
        showNow()
        lands("the phone slot is set") { app.host.saver.slot != null }
        assertEquals("the phone slot is the session picture's side", PHONE_ART, slot()?.side)
        assertEquals("the variant reads no library slot", 0, arts.reads.get())
    }

    @Test
    fun aRescanWhileShownReadsTheSlotAgainAndKeepsItMeanwhile() {
        val arts = slotLaunch()
        showNow()
        slotted(arts, 1)
        val hold = CompletableDeferred<Unit>()
        arts.hold = hold
        rescan()
        lands("the rescan reads the slot again") { arts.reads.get() >= 2 }
        assertNotNull("the slot is held while the read is out", slot())
        hold.complete(Unit)
        lands("the held read lands") { slotLines().size >= 2 }
        assertNotNull(slot())
    }

    @Test
    fun aRescanWithAnUnchangedCoverKeepsTheSlotsIdentity() {
        val arts = slotLaunch()
        showNow()
        slotted(arts, 1)
        val first = slot()
        rescan()
        lands("the rescan reads the slot again") { arts.reads.get() >= 2 && slotLines().size >= 2 }
        assertSame("an equal read keeps the slot, so no lane recuts", first, slot())
    }

    @Test
    fun theStagedShowLaysThePhotoBeforeItsFirstFrame() {
        launch()
        val p = photo()
        toDue(stamped(), 0)
        until("premise: the saver shows") { app.host.saverShown }
        val t16 = rule.runOnIdle { app.host.saver.t16At }
        assertTrue("premise: the show is staged", t16 >= 0)
        assertSame("the show lays the photo before the first frame", p, rule.runOnIdle { app.host.saver.ground?.laidGround })
        assertEquals("the first frame draws at the show time", t16, rule.runOnIdle { app.host.saver.tick })
    }

    @Test
    fun leavingCompositionDropsTheFrame() {
        launch(g = SaverGate(blur = true), work = Dispatchers.Unconfined)
        val p = photo()
        showNow()
        val store = checkNotNull(rule.runOnIdle { app.host.saver.store }) { "premise: the host holds its store" }
        assertNotNull("premise: the show holds the photo's frame", rule.runOnIdle { store.of(p) })
        rule.runOnIdle { app.hosted = false }
        frames(1)
        assertNull("premise: the host left composition", rule.runOnIdle { app.host.saver.store })
        assertNull("leaving composition drops the frame", rule.runOnIdle { store.of(p) })
    }

    @Test
    fun theFrameIsAskedHalfASecondBeforeTheDueTimeAndHeldBeforeIt() {
        launch(g = SaverGate(blur = true), work = Dispatchers.Unconfined)
        val p = photo()
        val from = stamped()
        toDue(from, GROUND_LEAD_MS + EARLY_MS)
        assertEquals("no frame is asked ${GROUND_LEAD_MS + EARLY_MS} ms before the due time", 0, asks())
        toDue(from, GROUND_LEAD_MS - EARLY_MS)
        assertFalse("premise: the saver is not up before its due time", shown())
        assertEquals("the frame is asked once at the lead", 1, asks())
        assertNotNull("and held ${GROUND_LEAD_MS - EARLY_MS} ms before the due time", held(p))
    }

    @Test
    fun noFrameIsAskedOrSetAsTheSourceWhileNoPhotoShows() {
        launch(g = SaverGate(blur = true), work = Dispatchers.Unconfined)
        shows(NpPicture(ImageBitmap(PHOTO_W, PHOTO_H), whole = true))
        showNow()
        frames(READ_FRAMES)
        assertEquals("no frame is asked with the cover shown", 0, asks())
        assertNull("and none is laid", rule.runOnIdle { app.host.saver.ground?.frame })
        rule.runOnIdle { app.backdropFlow.value = null }
        idleFor(BACKDROP_MS)
        until("premise: no picture shows") { app.host.npBackdrop.shown == null }
        frames(READ_FRAMES)
        assertEquals("nor with no picture", 0, asks())
        assertNull("and none is laid", rule.runOnIdle { app.host.saver.ground?.frame })
    }

    @Test
    fun aFoldOrPostureChangeRebuildsTheFrame() {
        launch(g = SaverGate(blur = true), work = Dispatchers.Unconfined)
        val p = photo()
        showNow()
        val first = checkNotNull(held(p)) { "premise: the show holds the photo's frame" }
        val folded = scale(Window(W, H - NAV_CUT, SDK, none, none, none, none, none), Nav.None, Surface.NowPlaying)
        rule.runOnIdle { app.np = folded }
        frames(2)
        assertFalse("premise: the window change lands the saver", shown())
        assertNull("the window change drops the old window's frame", held(p))
        showNow()
        val next = checkNotNull(held(p)) { "the next show holds a frame" }
        assertNotSame("the frame is built again", first, next)
        assertEquals("for the new window", CoverBlur.grid(folded.widthPx, folded.heightPx)[1], next.image.height)
    }

    @Test
    fun blurOffOrSaverOffDropsTheFrame() {
        launch(g = SaverGate(blur = true), work = Dispatchers.Unconfined)
        val p = photo()
        showNow()
        assertNotNull("premise: the show holds the photo's frame", held(p))
        rule.runOnIdle { gate.value = SaverGate(blur = false) }
        frames(2)
        assertNull("SAVER BLUR off drops the frame", held(p))
        rule.runOnIdle { gate.value = SaverGate(blur = true) }
        frames(2)
        assertNotNull("SAVER BLUR on asks it again while shown", held(p))
        rule.runOnIdle { app.host.saver.land(now()) }
        frames(2)
        assertNotNull("a land keeps the frame", held(p))
        rule.runOnIdle { gate.value = SaverGate(mode = SaverMode.Off, blur = true) }
        frames(2)
        assertNull("SAVER OFF drops the frame", held(p))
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
        const val SONGS = 40
        const val LONG_TRACK_MS = 60_000L
        const val NAV_CUT = 48
        const val CLOSE_FRAMES = 40
        const val ART_THIRD = 3f
        const val STILL_MS = 3_000L
        const val QUIET_MS = 50_000L
        const val QUIET_TIMEOUT_MS = 60_000L
        const val PLUGGED_USB = 2
        const val SAVER_HZ_ASKED = 60f
        val FADE_MS = Tok.motion_saver.toLong()
        val FADE_MS_STAGED = Tok.motion_saverFade.toLong()
        val WAKE_MS = Tok.motion_npWake.toLong()
        val T16_HALF = Tok.motion_saverFade.toLong() / 2
        const val EAT_FRAMES = 6
        const val PLATE_FRAMES = 3
        const val LATE_MS = 200L
        const val LEAD_MS = 1_500L
        const val READ_FRAMES = 20
        const val ALL_SONGS = 1000
        const val JUNK = 64
        const val PHONE_ART = 300
        const val PHOTO_W = 48
        const val PHOTO_H = 80
        val BACKDROP_MS = Tok.motion_backdropFade.toLong()
    }
}
