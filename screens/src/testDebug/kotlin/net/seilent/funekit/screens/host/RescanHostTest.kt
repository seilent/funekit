package net.seilent.funekit.screens.host

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.Library
import net.seilent.funekit.api.ScanProgress
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.stack.Phase
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.hub.songsLabel
import net.seilent.funekit.screens.music.testFake
import net.seilent.funekit.screens.settings.HeaderLook
import net.seilent.funekit.screens.settings.RescanModel
import net.seilent.funekit.screens.settings.SCANNING
import net.seilent.funekit.screens.settings.SETTINGS
import net.seilent.funekit.screens.settings.SettingKind
import net.seilent.funekit.screens.settings.SettingPivot
import net.seilent.funekit.screens.settings.SettingRow
import net.seilent.funekit.screens.settings.SettingsId
import net.seilent.funekit.screens.settings.SettingsPage
import net.seilent.funekit.screens.settings.SettingsRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
class RescanHostTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val page = scale(Window(W, H, SDK, none, none, none, none, none), Nav.None, Surface.Page)
    private val fake = testFake(FakeSet.Demo)
    private val scan = MutableStateFlow(ScanProgress(true, 0, false, 0, TICKET, TICKET - 1, true))
    private val library = object : Library by fake.library {
        override val scan: StateFlow<ScanProgress> = this@RescanHostTest.scan
    }
    private val idle = IdleClock(0L)
    private lateinit var app: TestApp

    private class Rows : SettingsRows {
        override val pivots = mutableStateOf(listOf(SettingPivot(LIB, listOf(SettingRow(RESCAN, "rescan library", "", SettingKind.Action)))))

        override suspend fun set(key: String, value: String): Boolean = true
    }

    private fun now(): Long = rule.mainClock.currentTime

    private fun apply() = rule.runOnUiThread { Snapshot.sendApplyNotifications() }

    private fun frames(n: Int) = repeat(n) {
        apply()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun until(what: String, ok: () -> Boolean) {
        var n = 0
        while (!rule.runOnIdle(ok)) {
            frames(1)
            assertTrue(what, ++n < MAX_FRAMES)
        }
    }

    private fun rested() = until("premise: the stack rests") { app.stack.phase == Phase.Rest && !app.stack.moving }

    private fun launch() {
        val src = MusicSource(library, fake.player, fake.quickplay, fake.favorites, fake.playlists, fake.lyrics)
        app = TestApp(page, page, src, StillLevel) { now() }.also {
            it.idle = idle
            it.settingsList = listOf(SettingsPage(ID, Rows(), HeaderLook.Settings))
            it.compose(rule, root = true)
            rule.waitForIdle()
            rule.mainClock.autoAdvance = false
        }
        rule.runOnIdle { idle.resumed(true, now()) }
        rule.runOnIdle { app.stack.reset(listOf(TestScreen.Settings(app.stack.entry(), ID))) }
        frames(OPEN_FRAMES)
    }

    private fun pushed(): TestScreen.Rescan {
        val sc = rule.runOnIdle { TestScreen.Rescan(app.stack.entry(), TICKET) }
        rule.runOnIdle { app.stack.push(sc, MoveKind.T3) }
        frames(1)
        rested()
        return sc
    }

    private fun push(): TestScreen.Rescan {
        val sc = pushed()
        shot()
        frames(1)
        assertEquals("premise: the rescan page is up", sc, rule.runOnIdle { app.stack.top })
        assertTrue("premise: the page drew at rest", rule.runOnIdle { model(sc).drawn })
        return sc
    }

    private fun model(sc: TestScreen.Rescan): RescanModel = rule.runOnIdle { app.models[sc.entry] as RescanModel }

    private fun answer(good: Boolean = true) {
        rule.runOnIdle { scan.value = ScanProgress(false, FOUND, !good, 0, TICKET, TICKET, good) }
        frames(1)
    }

    private fun settings(): Boolean = rule.runOnIdle { app.stack.top is TestScreen.Settings }

    private fun failed(): Boolean = rule.runOnIdle { app.toast.artist == SCAN_FAILED }

    private fun shows(): Int = rule.runOnIdle { app.toast.shows }

    private fun hidden(on: Boolean) = rule.runOnUiThread {
        rule.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0).visibility = if (on) View.INVISIBLE else View.VISIBLE
    }

    private fun shot(): Bitmap {
        val v = rule.activity.findViewById<View>(android.R.id.content)
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(b)) }
        return b
    }

    private fun tap(o: Offset) {
        rule.onRoot().performTouchInput {
            down(o)
            up()
        }
        frames(1)
    }

    private fun popsWithT4() {
        until("the end turns") { app.stack.turn != null }
        assertEquals(MoveKind.T4, rule.runOnIdle { app.stack.turn?.kind })
        rested()
        assertTrue(settings())
    }

    @Test
    fun thePageDrawsScanningAndTheStep() {
        launch()
        rule.runOnIdle { scan.value = scan.value.copy(found = FOUND) }
        val m = model(push())
        val d = rule.runOnIdle { app.host.types.rescan.drawOf(m) }
        assertEquals(SCANNING, d.scanning.text)
        assertEquals(songsLabel(FOUND), rule.runOnIdle { m.step })
    }

    @Test
    fun theStepChangesAtMostEveryProgressStep() {
        launch()
        val m = model(push())
        rule.runOnIdle { scan.value = scan.value.copy(found = 1) }
        until("premise: the step shows the first count") { m.step == songsLabel(1) }
        val first = now()
        rule.runOnIdle { scan.value = scan.value.copy(found = 2) }
        until("the next count shows") { m.step == songsLabel(2) }
        val gap = now() - first
        assertTrue("the step waits $gap ms", gap >= Tok.motion_progress.toLong() && gap < Tok.motion_progress.toLong() + PACE_SLACK * FRAME)
    }

    @Test
    fun theEndWaitsForTheFirstFrameAtRestThenPopsWithAT4() {
        launch()
        hidden(true)
        val sc = pushed()
        answer()
        frames(OPEN_FRAMES)
        assertEquals("the page waits for its first frame at rest", sc, rule.runOnIdle { app.stack.top })
        assertFalse("premise: nothing drew it", rule.runOnIdle { model(sc).drawn })
        hidden(false)
        shot()
        popsWithT4()
        assertEquals("a good end toasts nothing", 0, shows())
    }

    @Test
    fun aNumberAnsweredAtThePushEndsAfterItsFirstFrameAtRest() {
        launch()
        answer()
        hidden(true)
        val sc = pushed()
        frames(OPEN_FRAMES)
        assertEquals("the page waits for its first frame at rest", sc, rule.runOnIdle { app.stack.top })
        hidden(false)
        shot()
        popsWithT4()
    }

    private fun background(fails: Long) {
        rule.runOnIdle { scan.value = scan.value.copy(fails = fails) }
        frames(1)
    }

    @Test
    fun aBackgroundScanThatFailsToastsScanFailed() {
        launch()
        assertFalse("premise: no toast", failed())
        background(1)
        until("a background scan failure toasts (funeOS player/ui/app.cpp App::rescan_tick :15659-15663, v0.4.5)") { app.toast.artist == SCAN_FAILED }
        assertEquals("", rule.runOnIdle { app.toast.title })
    }

    @Test
    fun aFailCountSeenAtStartToastsNothing() {
        scan.value = scan.value.copy(fails = 3)
        launch()
        frames(OPEN_FRAMES)
        assertFalse("the count at the start is the base", failed())
        assertEquals(0, shows())
    }

    @Test
    fun aBackgroundFailDuringAKitRescanToastsOnce() {
        launch()
        push()
        background(1)
        assertFalse("a kit rescan is owed, so the background fail waits", failed())
        rule.runOnIdle { scan.value = ScanProgress(false, FOUND, true, 0, TICKET, TICKET, false, fails = 1) }
        frames(1)
        popsWithT4()
        frames(OPEN_FRAMES)
        assertTrue(failed())
        assertEquals("the kit rescan's end clears it, so it toasts once (funeOS player/ui/app.cpp App::rescan_tick :15671, v0.4.5)", 1, shows())
    }

    @Test
    fun aBackgroundFailWaitsForTheStackToRest() {
        launch()
        rule.runOnIdle { app.stack.push(TestScreen.Settings(app.stack.entry(), ID), MoveKind.T3) }
        until("premise: the push starts") { app.stack.phase != Phase.Rest }
        background(1)
        assertFalse("no toast while the stack moves", failed())
        rested()
        until("the toast once the stack rests") { app.toast.artist == SCAN_FAILED }
    }

    @Test
    fun aNotGoodEndAfterABackToastsScanFailedOnce() {
        launch()
        push()
        rule.runOnIdle { app.stack.back(app.host.popKind) }
        rested()
        assertTrue("premise: back on settings", settings())
        answer(good = false)
        until("the failed scan toasts") { app.toast.artist == SCAN_FAILED }
        assertEquals("", rule.runOnIdle { app.toast.title })
        assertEquals(1, shows())
        rule.runOnIdle { scan.value = scan.value.copy(found = FOUND + 1) }
        frames(OPEN_FRAMES)
        assertEquals("the number toasts once", 1, shows())
    }

    @Test
    fun aNotGoodEndOnThePageToastsAsItPops() {
        launch()
        push()
        answer(good = false)
        popsWithT4()
        assertTrue(failed())
        assertTrue("the toast shows over settings after the pop", rule.runOnIdle { app.toast.visible(now()) })
        assertEquals(1, shows())
    }

    @Test
    fun theTopUnderTheVolumeOverlayIsRemovedWithTheOverlayKept() {
        launch()
        push()
        rule.runOnIdle { app.host.openVolume(now()) }
        until("premise: the volume overlay is up") { app.stack.overlay?.kind == OverKind.Volume }
        val o = rule.runOnIdle { app.stack.overlay }
        val snap = rule.runOnIdle { app.stack.snap }
        answer()
        until("the page goes under the overlay") { app.stack.top is TestScreen.Settings }
        assertSame("the overlay stays", o, rule.runOnIdle { app.stack.overlay })
        assertNull("no turn", rule.runOnIdle { app.stack.turn })
        assertTrue("the backdrop is the settings page, drawn again", rule.runOnIdle { app.stack.snap } > snap)
    }

    @Test
    fun aDeeperRescanPageIsRemovedAndTheTopStays() {
        launch()
        push()
        val top = rule.runOnIdle { TestScreen.Settings(app.stack.entry(), ID) }
        rule.runOnIdle { app.stack.push(top, MoveKind.T3) }
        frames(1)
        rested()
        answer()
        until("the rescan page goes") { app.stack.pages.none { it is TestScreen.Rescan } }
        assertEquals(top, rule.runOnIdle { app.stack.top })
        assertEquals(2, rule.runOnIdle { app.stack.pages.size })
        assertNull("no turn", rule.runOnIdle { app.stack.turn })
    }

    @Test
    fun aPageNotShownIsRemovedWithNoMotion() {
        launch()
        push()
        rule.runOnIdle { idle.screen(false, now()) }
        frames(1)
        answer()
        until("the page goes") { app.stack.top is TestScreen.Settings }
        assertNull("no turn", rule.runOnIdle { app.stack.turn })
    }

    @Test
    fun aFocusLossAloneKeepsTheMotion() {
        launch()
        push()
        rule.runOnIdle { idle.focus(false, now()) }
        frames(1)
        answer()
        popsWithT4()
    }

    @Test
    fun forgetRescanRemovesThePageAndToastsNothing() {
        launch()
        push()
        rule.runOnIdle { app.host.forgetRescan() }
        rested()
        assertTrue(settings())
        answer(good = false)
        frames(OPEN_FRAMES)
        assertEquals("a forgotten number toasts nothing", 0, shows())
    }

    @Test
    fun aHeaderTapGoesBackAndTheScanRunsOn() {
        launch()
        push()
        val b = rule.runOnIdle { checkNotNull(app.host.types.rescan.chrome).headerBox() }
        val x = (maxOf(b.x0, 0) + minOf(b.x1, page.widthPx)) / 2f
        tap(Offset(x, (b.y0 + b.y1) / 2f))
        rested()
        assertTrue("a header tap goes back", settings())
        answer(good = false)
        until("the scan answered after the back toasts") { app.toast.artist == SCAN_FAILED }
    }

    @Test
    fun anEdgeBackAndTheBackKeyGoBack() {
        launch()
        push()
        rule.runOnIdle { app.stack.edgeBack(app.host.popKind) }
        rested()
        assertTrue("an edge back goes back", settings())
        push()
        rule.runOnIdle { app.stack.back(true, app.host.popKind) }
        rested()
        assertTrue("the back key goes back", settings())
    }

    @Test
    fun aDownBelowTheHeaderDoesNothing() {
        launch()
        val sc = push()
        tap(Offset(page.widthPx / 2f, page.heightPx / 2f))
        frames(OPEN_FRAMES)
        assertEquals(sc, rule.runOnIdle { app.stack.top })
        assertNull(rule.runOnIdle { app.stack.overlay })
        assertNull(rule.runOnIdle { app.stack.turn })
    }

    @Test
    fun twoFramesDifferOnlyInsideTheBar() {
        launch()
        rule.runOnIdle { scan.value = scan.value.copy(found = FOUND) }
        val m = model(push())
        frames(OPEN_FRAMES)
        val d = rule.runOnIdle { app.host.types.rescan.drawOf(m) }
        val a = shot()
        frames(DOT_FRAMES)
        val b = shot()
        var inside = 0
        for (y in 0 until a.height) for (x in 0 until a.width) {
            if (a.getPixel(x, y) == b.getPixel(x, y)) continue
            assertTrue("a pixel moved outside the bar at $x, $y", x in d.barX0 until d.barX1 && y in d.barY0 until d.barY1)
            inside++
        }
        assertTrue("the dots move", inside > 0)
    }

    @Test
    fun theStepShowsThroughThePush() {
        launch()
        rule.runOnIdle { scan.value = scan.value.copy(found = FOUND) }
        val sc = rule.runOnIdle { TestScreen.Rescan(app.stack.entry(), TICKET) }
        rule.runOnIdle { app.stack.push(sc, MoveKind.T3) }
        until("premise: the push enters the page") { app.models[sc.entry] is RescanModel }
        assertTrue("premise: the push still turns", rule.runOnIdle { app.stack.phase != Phase.Rest })
        val m = model(sc)
        assertEquals("the step shows through the push", songsLabel(FOUND), rule.runOnIdle { m.step })
    }

    @Test
    fun theDotsHoldWithTheScreenOffAndResumeWhereTheyStopped() {
        launch()
        val m = model(push())
        frames(DOT_FRAMES)
        assertTrue("premise: the dots run", rule.runOnIdle { m.dots } > 0)
        rule.runOnIdle { idle.screen(false, now()) }
        frames(2)
        val off = rule.runOnIdle { m.dots }
        val offAt = now()
        frames(OFF_FRAMES)
        assertEquals("the dots hold with the screen off", off, rule.runOnIdle { m.dots })
        val span = rule.runOnIdle { (now() - offAt).also { idle.screen(true, now()) } }
        until("the dots run again") { m.dots > off }
        val grown = rule.runOnIdle { m.dots } - off
        assertTrue("the dots resume where they stopped: $grown ms after a $span ms screen off", grown < span)
    }

    private companion object {
        const val W = 720
        const val H = 1280
        const val SDK = 35
        const val LIB = "library"
        const val RESCAN = "rescan"
        const val TICKET = 3L
        const val FOUND = 1234
        const val OPEN_FRAMES = 30
        const val DOT_FRAMES = 6
        const val OFF_FRAMES = 20
        const val MAX_FRAMES = 600
        const val FRAME = 16L
        const val PACE_SLACK = 3
        const val SCAN_FAILED = "scan failed"
        val ID = SettingsId(SETTINGS)
    }
}
