package net.seilent.funekit.screens.host

import androidx.activity.ComponentActivity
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
import net.seilent.funekit.api.TrackSet
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.kit.motion.MorphKind
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.stack.Phase
import net.seilent.funekit.kit.stack.Turn
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.hub.HUB_PLAYLISTS
import net.seilent.funekit.screens.music.hub.HubAct
import net.seilent.funekit.screens.music.hub.HubGeo
import net.seilent.funekit.screens.music.hub.HubModel
import net.seilent.funekit.screens.music.lists.PlaylistsGeo
import net.seilent.funekit.screens.music.lists.PlaylistsModel
import net.seilent.funekit.screens.music.overlay.OPEN_PLAYLIST
import net.seilent.funekit.screens.music.overlay.SheetTarget
import net.seilent.funekit.screens.music.testFake
import org.junit.Assert.assertEquals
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
class ListRowPushTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val page = scale(Window(W, H, SDK, none, none, none, none, none), Nav.None, Surface.Page)
    private val fake = testFake(FakeSet.Main)
    private lateinit var app: TestApp

    private fun frames(n: Int) = repeat(n) {
        rule.runOnUiThread { Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeByFrame()
    }

    private fun until(what: String, ok: () -> Boolean) {
        var n = 0
        while (!rule.runOnIdle(ok)) {
            frames(1)
            assertTrue(what, ++n < MAX_FRAMES)
        }
    }

    private fun emptyListNamed(name: String): Long = runBlocking {
        val song = fake.library.view().page(Listing.Songs, 0, 1).rows.single().id
        val id = checkNotNull(fake.playlists.create(TrackSet.Ids(listOf(song))))
        fake.playlists.rename(id, name)
        fake.playlists.remove(id, 0, fake.library.view().page(Listing.PlaylistTracks(id), 0, 1).revision)
        id
    }

    private fun launch(p: MusicPage): TestScreen {
        val src = MusicSource(fake.library, fake.player, fake.quickplay, fake.favorites, fake.playlists, fake.lyrics)
        app = TestApp(page, page, src, StillLevel) { rule.mainClock.currentTime }.also {
            it.compose(rule, true)
            rule.waitForIdle()
            rule.mainClock.autoAdvance = false
        }
        val sc = TestScreen.Music(MusicEntry(app.stack.entry(), p))
        rule.runOnIdle { app.stack.reset(listOf(sc)) }
        frames(OPEN_FRAMES)
        return sc
    }

    private fun tapAt(y: Float): Turn<TestScreen> {
        rule.onRoot().performTouchInput {
            down(Offset(page.widthPx / 2f, y))
            up()
        }
        until("premise: the tap pushes the list") { app.stack.phase != Phase.Rest }
        return rule.runOnIdle { checkNotNull(app.stack.turn) }
    }

    private fun openPlaylist(t: SheetTarget): Turn<TestScreen> {
        assertTrue("premise: the list's sheet opens", rule.runOnIdle { app.host.openMusic(t) })
        until("premise: the sheet is up") { app.stack.overlay?.kind == OverKind.Sheet }
        frames(OPEN_FRAMES)
        rule.runOnIdle {
            val i = app.menu.items.indexOf(OPEN_PLAYLIST)
            assertTrue("premise: open playlist is on ${app.menu.items}", i >= 0)
            if (app.menuHost.act(i)) app.stack.accept()
        }
        until("premise: open playlist pushes the list") { app.stack.phase != Phase.Rest }
        return rule.runOnIdle { checkNotNull(app.stack.turn) }
    }

    private fun pushesTheList(t: Turn<TestScreen>, id: Long) {
        assertEquals(MoveKind.T3, t.kind)
        assertEquals("premise: the tapped row's list opens", MusicPage.ListView(Listing.PlaylistTracks(id)), (t.to as TestScreen.Music).music.page)
    }

    private fun hubTap(id: Long, sheet: Boolean = false): Pair<Int, Turn<TestScreen>> {
        val sc = launch(MusicPage.Hub)
        val m = rule.runOnIdle { app.models[sc.entry] as HubModel }
        rule.runOnIdle { m.select(HUB_PLAYLISTS) }
        frames(OPEN_FRAMES)
        val pn = m.panes[HUB_PLAYLISTS]
        until("premise: the playlists pane loads") { pn.map != null && pn.gen >= 0 }
        val r = rule.runOnIdle { (0 until pn.map!!.count).first { pn.row(pn.map!!.indexAt(it))?.id == id } }
        assertTrue("premise: a list with no songs opens its page", rule.runOnIdle { m.act(HUB_PLAYLISTS, r, 0, false) } is HubAct.OpenList)
        val g = HubGeo(page)
        val top = rule.runOnIdle { g.top + pn.track.topOf(r) - pn.track.q }
        val h = rule.runOnIdle { pn.track.topOf(r + 1) - pn.track.topOf(r) }
        assertTrue("premise: the row is whole in view", top >= g.top && top + h <= g.bottom)
        val t = if (sheet) {
            rule.runOnIdle { pn.setFocus(r, 0, rule.mainClock.currentTime, false) }
            openPlaylist(rule.runOnIdle { checkNotNull(m.target(HUB_PLAYLISTS, r, 0)) })
        } else {
            tapAt(top + h / 2f)
        }
        pushesTheList(t, id)
        return r to t
    }

    private fun playlistsTap(id: Long, sheet: Boolean = false): Pair<Int, Turn<TestScreen>> {
        val sc = launch(MusicPage.Playlists)
        val m = rule.runOnIdle { app.models[sc.entry] as PlaylistsModel }
        until("premise: the playlists page loads") { m.size > 0 }
        val r = rule.runOnIdle { (0 until m.size).first { m.rows.list(it)?.id == id } }
        assertTrue("premise: a list with no songs opens its page", rule.runOnIdle { m.act(r) } is HubAct.OpenList)
        val g = PlaylistsGeo(page)
        val top = rule.runOnIdle { g.top + r * g.pitch - m.track.q }
        assertTrue("premise: the row is whole in view", top >= g.top && top + g.pitch <= g.bottom)
        val t = if (sheet) {
            rule.runOnIdle { m.pane.focus.set(r, m.size, rule.mainClock.currentTime, false) }
            openPlaylist(rule.runOnIdle { checkNotNull(m.target(r)) })
        } else {
            tapAt(top + g.pitch / 2f)
        }
        pushesTheList(t, id)
        return r to t
    }

    @Test
    fun aHubPlaylistRowWithNoRowWordZoomsAboutTheMiddle() {
        val (_, t) = hubTap(emptyListNamed(LONG))
        assertEquals("a row whose title runs past the row keeps no row", -1, t.row)
        assertEquals("so the pivot push zooms about the middle", page.heightPx / 2f, rule.runOnIdle { app.movePaint.ctx.ends.tapY }, 0f)
    }

    @Test
    fun aHubPlaylistRowWhoseTitleFitsPushesItsRowInTheRowForm() {
        val (r, t) = hubTap(emptyListNamed(SHORT))
        assertEquals("a row whose title fits keeps its row (funeOS player/ui/app.cpp App::stack_entry_for :7312-7313, v0.4.5)", r, t.row)
        assertEquals("so the push morphs the row's title into the list's header", MorphKind.Row, rule.runOnIdle { app.movePaint.ctx.ends.morphKind })
    }

    @Test
    fun aPlaylistsPageRowWithNoRowWordPushesNoRow() {
        val (_, t) = playlistsTap(emptyListNamed(LONG))
        assertEquals("a row whose title runs past the row keeps no row", -1, t.row)
    }

    @Test
    fun aPlaylistsPageRowWhoseTitleFitsPushesItsRowInTheRowForm() {
        val (r, t) = playlistsTap(emptyListNamed(SHORT))
        assertEquals("a row whose title fits keeps its row (funeOS player/ui/app.cpp App::stack_entry_for :7312-7313, v0.4.5)", r, t.row)
        assertEquals("so the push morphs the row's title into the list's header", MorphKind.Row, rule.runOnIdle { app.movePaint.ctx.ends.morphKind })
    }

    @Test
    fun aHubSheetOpenPlaylistOfARowWithNoRowWordZoomsAboutTheMiddle() {
        val (_, t) = hubTap(emptyListNamed(LONG), sheet = true)
        assertEquals("the sheet's push keeps the focused row only with its row word (funeOS player/ui/app.cpp App::accept_menu :17763-17766, App::stack_entry_for :7312-7315, v0.4.5)", -1, t.row)
        assertEquals("so the pivot push zooms about the middle", page.heightPx / 2f, rule.runOnIdle { app.movePaint.ctx.ends.tapY }, 0f)
    }

    @Test
    fun aHubSheetOpenPlaylistOfARowWhoseTitleFitsPushesItsRowInTheRowForm() {
        val (r, t) = hubTap(emptyListNamed(SHORT), sheet = true)
        assertEquals("the sheet's push keeps the focused row with its row word", r, t.row)
        assertEquals(MorphKind.Row, rule.runOnIdle { app.movePaint.ctx.ends.morphKind })
    }

    @Test
    fun aPlaylistsSheetOpenPlaylistOfARowWithNoRowWordPushesNoRow() {
        val (_, t) = playlistsTap(emptyListNamed(LONG), sheet = true)
        assertEquals("the sheet's push keeps the focused row only with its row word (funeOS player/ui/app.cpp App::accept_menu :17763-17766, App::stack_entry_for :7312-7315, v0.4.5)", -1, t.row)
    }

    @Test
    fun aPlaylistsSheetOpenPlaylistOfARowWhoseTitleFitsPushesItsRowInTheRowForm() {
        val (r, t) = playlistsTap(emptyListNamed(SHORT), sheet = true)
        assertEquals("the sheet's push keeps the focused row with its row word", r, t.row)
        assertEquals(MorphKind.Row, rule.runOnIdle { app.movePaint.ctx.ends.morphKind })
    }

    companion object {
        private const val W = 720
        private const val H = 1280
        private const val SDK = 35
        private const val OPEN_FRAMES = 30
        private const val MAX_FRAMES = 600
        private const val LONG = "Aaa a playlist whose name runs on past the right edge of its row"
        private const val SHORT = "Aaa night"
    }
}
