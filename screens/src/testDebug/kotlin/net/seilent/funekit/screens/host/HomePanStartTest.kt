package net.seilent.funekit.screens.host

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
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
import net.seilent.funekit.kit.quickplay.QpData
import net.seilent.funekit.kit.quickplay.QpItem
import net.seilent.funekit.kit.quickplay.QpKind
import net.seilent.funekit.kit.quickplay.QuickplayState
import net.seilent.funekit.kit.quickplay.menuPeek
import net.seilent.funekit.scale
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
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class HomePanStartTest {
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
    private lateinit var rig: TestHome
    private val state: HomeState get() = checkNotNull(rig.state)

    private fun source(data: QpData) = object : QpSource {
        override val changes: Flow<Any> = flowOf(Unit)

        override suspend fun load(tiles: Int): QpData = data

        override suspend fun art(ref: ArtRef, maxSide: Int): ByteArray? = null

        override suspend fun play(item: QpItem): Boolean = false
    }

    private fun sync() {
        if (rule.mainClock.currentTime < SystemClock.uptimeMillis()) rule.mainClock.advanceTimeBy(SystemClock.uptimeMillis() - rule.mainClock.currentTime)
        val d = rule.mainClock.currentTime - SystemClock.uptimeMillis()
        if (d > 0) ShadowSystemClock.advanceBy(Duration.ofMillis(d))
    }

    private fun frames(ms: Long) {
        val end = rule.mainClock.currentTime + ms
        while (rule.mainClock.currentTime < end) {
            rule.runOnUiThread { Snapshot.sendApplyNotifications() }
            rule.mainClock.advanceTimeByFrame()
            sync()
        }
    }

    private fun settle() {
        rule.runOnUiThread { Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeBy(SETTLE, ignoreFrameDuration = true)
        frames(1L)
    }

    private fun front(): QuickplayState {
        val ids = runBlocking { fake.library.view().page(Listing.Songs, 0, TILES).rows.map { it.id } }
        rig = TestHome(home, entries, source(QpData(null, ids.mapIndexed { k, id -> QpItem(QpKind.Song, id, "t$k", null) }, emptyList(), emptyList(), 1L)))
        app = TestApp(scale(a105, Nav.None, Surface.Page), scale(a105, Nav.None, Surface.NowPlaying), music, StillLevel) { SystemClock.uptimeMillis() }
        app.homeHost = rig
        app.compose(rule, root = true)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        settle()
        rule.runOnUiThread { state.show(true) }
        settle()
        settle()
        val qp = state.quickplay
        assertTrue("premise: quickplay is in front", qp.pan.front && qp.pan.still)
        return qp
    }

    private fun now(): Long {
        sync()
        return SystemClock.uptimeMillis()
    }

    private fun held(qp: QuickplayState) {
        val t = now()
        rule.runOnUiThread { qp.down(TILE, t) }
        frames(Tok.motion_pressGlow.toLong() + HOLD)
        assertTrue("premise: the tile press is held", qp.press.held)
        assertEquals("premise: the held tile is lit", 1f, qp.press.lit(TILE, now()), 0f)
    }

    @Test
    fun aShowPanDropsAHeldTilePress() {
        val qp = front()
        held(qp)
        rule.runOnUiThread { state.show(false) }
        val t = now()
        assertTrue("premise: the show pan runs", qp.pan.moving(t))
        assertFalse("the show pan drops the held press (funeOS player/ui/app.cpp show_quickplay :2117, v0.4.5)", qp.press.held)
        assertEquals(0f, qp.press.lit(TILE, t), 0f)
        assertEquals(1f, qp.press.scale(TILE, t), 0f)
    }

    @Test
    fun aShowPanKeepsAReleasedTilePressFading() {
        val qp = front()
        held(qp)
        val up = now()
        rule.runOnUiThread { qp.cancel(up) }
        frames(FRAME)
        val t = now()
        val lit = qp.press.lit(TILE, t)
        assertFalse("premise: the cancelled press is released", qp.press.held)
        assertTrue("premise: the released press is still fading at $lit", lit > 0f && lit < 1f)
        rule.runOnUiThread { state.show(false) }
        assertEquals("a released press keeps its fade through the show pan (funeOS player/core/press.h drop :105-109, v0.4.5)", lit, qp.press.lit(TILE, t), 0f)
    }

    @Test
    fun aDragPanStartKeepsTheTilePress() {
        val qp = front()
        held(qp)
        val peek = menuPeek(home, state.qpLayout.panelPx)
        val down = Offset((peek.x0 + peek.x1) / 2f, (peek.y0 + peek.y1) / 2f)
        var began = false
        rule.runOnUiThread { began = state.homePan(app.stack).begin(down.x - DRAG, down.x, down) }
        assertTrue("premise: the drag pan starts from the menu peek", began)
        assertTrue("a drag pan start keeps the held tile press", qp.press.held)
        assertEquals(1f, qp.press.lit(TILE, now()), 0f)
    }

    companion object {
        private const val SETTLE = 1000L
        private const val HOLD = 300L
        private const val FRAME = 16L
        private const val TILES = 3
        private const val TILE = 1
        private const val DRAG = 40f
    }
}
