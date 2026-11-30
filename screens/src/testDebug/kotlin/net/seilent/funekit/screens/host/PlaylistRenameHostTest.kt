package net.seilent.funekit.screens.host

import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.Disconnected
import net.seilent.funekit.api.Library
import net.seilent.funekit.api.LibraryView
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Page
import net.seilent.funekit.api.Playlists
import net.seilent.funekit.api.Renamed
import net.seilent.funekit.api.Row
import net.seilent.funekit.api.TrackSet
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.hub.HUB_ARTISTS
import net.seilent.funekit.screens.music.hub.HUB_PLAYLISTS
import net.seilent.funekit.screens.music.hub.HubModel
import net.seilent.funekit.screens.music.hub.HubPane
import net.seilent.funekit.screens.music.lists.PlaylistsModel
import net.seilent.funekit.screens.music.overlay.RENAME_PLAYLIST
import net.seilent.funekit.screens.music.overlay.SheetFrom
import net.seilent.funekit.screens.music.overlay.SheetKind
import net.seilent.funekit.screens.music.overlay.SheetTarget
import net.seilent.funekit.screens.music.testFake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class PlaylistRenameHostTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val page = scale(Window(W, H, SDK, none, none, none, none, none), Nav.None, Surface.Page, false)
    private val fake = testFake(FakeSet.Main)
    private val sent = mutableListOf<String>()
    private var answer: Renamed? = null
    private var fault: Exception? = null
    private var reply: CompletableDeferred<Unit>? = null
    private var pages: CompletableDeferred<Unit>? = null
    private lateinit var app: TestApp

    private inner class Held(private val v: LibraryView) : LibraryView by v {
        override suspend fun page(listing: Listing, offset: Int, count: Int): Page {
            if (listing == Listing.Playlists) pages?.await()
            return v.page(listing, offset, count)
        }
    }

    private val library = object : Library by fake.library {
        override fun view(): LibraryView = Held(fake.library.view())

        override fun view(generation: Long): LibraryView = Held(fake.library.view(generation))
    }

    private val playlists = object : Playlists by fake.playlists {
        override val renames: Boolean get() = true

        override suspend fun rename(id: Long, name: String): Renamed {
            sent += name
            fault?.let { throw it }
            val r = answer ?: fake.playlists.rename(id, name)
            reply?.await()
            return r
        }
    }

    private fun now(): Long = rule.mainClock.currentTime

    private fun apply() = rule.runOnUiThread { Snapshot.sendApplyNotifications() }

    private fun frames(n: Int) = repeat(n) {
        apply()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun settle() = frames(OPEN_FRAMES)

    private fun until(what: String, ok: () -> Boolean) {
        var n = 0
        while (!rule.runOnIdle(ok)) {
            frames(1)
            assertTrue(what, ++n < MAX_FRAMES)
        }
    }

    private fun launch(p: MusicPage): TestScreen {
        val src = MusicSource(library, fake.player, fake.quickplay, fake.favorites, playlists, fake.lyrics)
        app = TestApp(page, page, src, StillLevel) { now() }.also {
            it.compose(rule, true)
            rule.waitForIdle()
            rule.mainClock.autoAdvance = false
        }
        val sc = TestScreen.Music(MusicEntry(app.stack.entry(), p))
        rule.runOnIdle { app.stack.reset(listOf(sc)) }
        settle()
        return sc
    }

    private fun hub(lists: Int = 0): HubModel {
        if (lists > 0) runBlocking {
            val song = fake.library.view().page(Listing.Songs, 0, 1).rows.single().id
            repeat(lists) { fake.playlists.create(TrackSet.Ids(listOf(song))) }
        }
        val sc = launch(MusicPage.Hub)
        val m = rule.runOnIdle { app.models[sc.entry] as HubModel }
        rule.runOnIdle { m.select(HUB_PLAYLISTS) }
        settle()
        until("premise: the playlists pane loads") { m.panes[HUB_PLAYLISTS].map != null && m.panes[HUB_PLAYLISTS].gen >= 0 }
        return m
    }

    private fun listRow(title: String): Row = runBlocking {
        fake.library.view().let { v -> v.page(Listing.Playlists, 0, v.page(Listing.Playlists, 0, 0).total).rows.single { it.title == title } }
    }

    private fun target(r: Row, from: SheetFrom) =
        SheetTarget(SheetKind.Playlist, r.title, Listing.PlaylistTracks(r.id), fake.library.generation.value, id = r.id, songs = r.count ?: 0, writable = r.writable, pinned = false, from = from)

    private fun sheet(t: SheetTarget) {
        assertTrue("premise: the playlist sheet opens", rule.runOnIdle { app.host.openMusic(t) })
        settle()
        assertEquals("premise: the sheet is up", OverKind.Sheet, rule.runOnIdle { app.stack.overlay?.kind })
    }

    private fun pickRename() {
        val i = rule.runOnIdle { app.menu.items.indexOf(RENAME_PLAYLIST) }
        assertTrue("premise: rename playlist is on the sheet", i >= 0)
        rule.runOnIdle { if (app.menuHost.act(i)) app.stack.accept() }
        settle()
    }

    private fun entry(): TypedRun {
        val r = rule.runOnIdle { app.host.entry?.takeIf { app.stack.overlay === it.over } }
        assertNotNull("premise: the rename entry is up", r)
        return r!!
    }

    private fun rename(t: SheetTarget): TypedRun {
        sheet(t)
        pickRename()
        val r = entry()
        assertEquals("rename playlist", r.ask.title)
        assertEquals("premise: the entry holds the list's name", t.title, rule.runOnIdle { r.text })
        return r
    }

    private fun typeDone(r: TypedRun, t: String) {
        rule.runOnIdle { r.state.setTextAndPlaceCursorAtEnd(t) }
        frames(1)
        rule.onNode(hasImeAction(ImeAction.Done), useUnmergedTree = true).performImeAction()
        frames(1)
    }

    private fun rowOf(pn: HubPane, id: Long): Int {
        val m = checkNotNull(pn.map) { "premise: the pane is loaded" }
        return (0 until m.count).firstOrNull { pn.row(m.indexAt(it))?.id == id } ?: -1
    }

    private fun screenTop(pn: HubPane, row: Int): Int = pn.track.topOf(row) - pn.track.q

    private fun focusedId(pn: HubPane): Long? = pn.map?.let { m -> pn.row(m.indexAt(pn.focus.row))?.id }

    private fun toast(): Pair<String, String> = rule.runOnIdle { app.toast.artist to app.toast.title }

    @Test
    fun aRenameRenamesAndTheRowKeepsTheFocus() {
        val sc = launch(MusicPage.Playlists)
        val m = rule.runOnIdle { app.models[sc.entry] as PlaylistsModel }
        until("premise: the playlists page loads") { m.size > 0 }
        val late = listRow(LATE)
        val at = rule.runOnIdle { (0 until m.size).first { m.rows.list(it)?.id == late.id } }
        rule.runOnIdle { m.pane.focus.set(at, m.size, now(), false) }
        val r = rename(target(late, SheetFrom.Playlists))
        typeDone(r, FIRST)
        settle()
        until("the page reloads the renamed list") { m.rows.list(m.pane.focus.row)?.title == FIRST }
        assertEquals(listOf(FIRST), sent)
        assertEquals("the focus keeps the renamed list", late.id, rule.runOnIdle { m.rows.list(m.pane.focus.row)?.id })
        assertNotEquals("premise: the rename re-sorted it", at, rule.runOnIdle { m.pane.focus.row })
    }

    @Test
    fun aRenameOnThePlaylistsPivotFollowsTheList() {
        val m = hub(MANY)
        val pn = m.panes[HUB_PLAYLISTS]
        val list = listRow(COMMUTE)
        val before = rule.runOnIdle { rowOf(pn, list.id) }
        assertTrue("premise: the list shows", before >= 0)
        val y0 = rule.runOnIdle { screenTop(pn, before) }
        val r = rename(target(list, SheetFrom.Hub))
        typeDone(r, LAST)
        settle()
        until("the pane reloads with the renamed list") { pn.gen >= 0 && rowOf(pn, list.id).let { it >= 0 && pn.row(pn.map!!.indexAt(it))?.title == LAST } }
        val after = rule.runOnIdle { rowOf(pn, list.id) }
        assertTrue("premise: the rename moved the list more than a screen, $before to $after", rule.runOnIdle { pn.track.topOf(after) - pn.track.topOf(before) > pn.track.view })
        assertEquals("the focus follows the list", list.id, rule.runOnIdle { focusedId(pn) })
        assertTrue("its row keeps its place on screen", abs(rule.runOnIdle { screenTop(pn, after) } - y0) <= 1)
    }

    @Test
    fun aRevisionBeforeTheReplyStillFollowsTheList() {
        val m = hub(MANY)
        val pn = m.panes[HUB_PLAYLISTS]
        val list = listRow(COMMUTE)
        val r = rename(target(list, SheetFrom.Hub))
        reply = CompletableDeferred()
        typeDone(r, LAST)
        settle()
        until("premise: the revision's reload lands before the reply") { pn.gen >= 0 && rowOf(pn, list.id).let { it >= 0 && pn.row(pn.map!!.indexAt(it))?.title == LAST } }
        assertNotEquals("premise: no follow yet", list.id, rule.runOnIdle { focusedId(pn) })
        rule.runOnIdle { reply!!.complete(Unit) }
        settle()
        until("the reply's follow moves the focus to the list") { focusedId(pn) == list.id }
    }

    @Test
    fun aReplyDuringTheReloadFollowsTheList() {
        val m = hub(MANY)
        val pn = m.panes[HUB_PLAYLISTS]
        val list = listRow(COMMUTE)
        val r = rename(target(list, SheetFrom.Hub))
        reply = CompletableDeferred()
        pages = CompletableDeferred()
        typeDone(r, LAST)
        settle()
        assertTrue("premise: the reload is held in its read", rule.runOnIdle { pn.gen < 0 })
        rule.runOnIdle { reply!!.complete(Unit) }
        settle()
        rule.runOnIdle { pages!!.complete(Unit) }
        settle()
        until("the held reload follows the list") { pn.gen >= 0 && focusedId(pn) == list.id }
    }

    @Test
    fun aNotedFollowDropsAtAPivotChange() {
        val m = hub(MANY)
        val pn = m.panes[HUB_PLAYLISTS]
        val list = listRow(COMMUTE)
        val r = rename(target(list, SheetFrom.Hub))
        pages = CompletableDeferred()
        typeDone(r, LAST)
        settle()
        assertTrue("premise: the reload is held in its read", rule.runOnIdle { pn.gen < 0 })
        rule.runOnIdle { m.select(HUB_ARTISTS) }
        settle()
        rule.runOnIdle { pages!!.complete(Unit) }
        rule.runOnIdle { m.select(HUB_PLAYLISTS) }
        settle()
        until("premise: the pane reloads") { pn.gen >= 0 && rowOf(pn, list.id) >= 0 }
        assertNotEquals("a dropped follow moves no focus", list.id, rule.runOnIdle { focusedId(pn) })
    }

    @Test
    fun aPivotChangeDuringTheCallDropsTheFollow() {
        val m = hub(MANY)
        val pn = m.panes[HUB_PLAYLISTS]
        val list = listRow(COMMUTE)
        val r = rename(target(list, SheetFrom.Hub))
        reply = CompletableDeferred()
        typeDone(r, LAST)
        settle()
        until("premise: the revision's reload lands before the reply") { pn.gen >= 0 && rowOf(pn, list.id).let { it >= 0 && pn.row(pn.map!!.indexAt(it))?.title == LAST } }
        rule.runOnIdle { m.select(HUB_ARTISTS) }
        settle()
        rule.runOnIdle { m.select(HUB_PLAYLISTS) }
        settle()
        rule.runOnIdle { reply!!.complete(Unit) }
        settle()
        until("premise: the pane is loaded after the reply") { pn.gen >= 0 }
        assertNotEquals("a pivot change during the call drops the follow", list.id, rule.runOnIdle { focusedId(pn) })
    }

    @Test
    fun aLateStoreRefusalUnderAnotherSheetToastsAndOpensNothing() {
        launch(MusicPage.Playlists)
        answer = Renamed.NameTaken
        reply = CompletableDeferred()
        val r = rename(target(listRow(COMMUTE), SheetFrom.Playlists))
        typeDone(r, MIX)
        settle()
        assertEquals("premise: the rename is sent", listOf(MIX), sent)
        sheet(target(listRow(LATE), SheetFrom.Playlists))
        val other = rule.runOnIdle { app.stack.overlay }
        rule.runOnIdle { reply!!.complete(Unit) }
        settle()
        assertEquals("the late refusal toasts", RENAME_PLAYLIST to "name taken", toast())
        assertSame("the other sheet stays up", other, rule.runOnIdle { app.stack.overlay })
        assertNull("no entry opens", rule.runOnIdle { app.host.entry })
    }

    @Test
    fun aNameFuneosRefusesToastsAndKeepsTheField() {
        launch(MusicPage.Playlists)
        val r = rename(target(listRow(COMMUTE), SheetFrom.Playlists))
        typeDone(r, "con")
        assertEquals(RENAME_PLAYLIST to "name not allowed", toast())
        assertTrue("the field stays", rule.runOnIdle { r.live && app.stack.overlay === r.over })
        assertEquals("nothing is sent", emptyList<String>(), sent)
    }

    @Test
    fun aShownNameInAnyCaseToastsAndKeepsTheField() {
        launch(MusicPage.Playlists)
        val r = rename(target(listRow(COMMUTE), SheetFrom.Playlists))
        typeDone(r, LATE.uppercase())
        assertEquals(RENAME_PLAYLIST to "name taken", toast())
        assertTrue("the field stays", rule.runOnIdle { r.live && app.stack.overlay === r.over })
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun aStoreTakenAnswerToastsAndAsksAgainOnTheTypedName() {
        launch(MusicPage.Playlists)
        answer = Renamed.NameTaken
        val r = rename(target(listRow(COMMUTE), SheetFrom.Playlists))
        typeDone(r, MIX)
        settle()
        assertEquals(listOf(MIX), sent)
        assertEquals(RENAME_PLAYLIST to "name taken", toast())
        val again = entry()
        assertNotSame("a new entry opens", r, again)
        assertEquals("on the typed name", MIX, rule.runOnIdle { again.text })
    }

    @Test
    fun aBackDuringTheReadOpensNoEntry() {
        launch(MusicPage.Playlists)
        sheet(target(listRow(COMMUTE), SheetFrom.Playlists))
        pages = CompletableDeferred()
        pickRename()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
        rule.runOnIdle { pages!!.complete(Unit) }
        settle()
        assertNull("a back during the read opens no entry", rule.runOnIdle { app.stack.overlay })
        assertNull(rule.runOnIdle { app.host.entry })
    }

    @Test
    fun aGoneListToastsPlaylistNotRenamed() {
        launch(MusicPage.Playlists)
        answer = Renamed.Gone
        val r = rename(target(listRow(COMMUTE), SheetFrom.Playlists))
        typeDone(r, MIX)
        settle()
        assertEquals("playlist not renamed" to COMMUTE, toast())
    }

    @Test
    fun aDisconnectDuringARenameToastsNothingAndDoesNotCrash() {
        launch(MusicPage.Playlists)
        fault = Disconnected()
        val r = rename(target(listRow(COMMUTE), SheetFrom.Playlists))
        val shows = rule.runOnIdle { app.toast.shows }
        typeDone(r, MIX)
        settle()
        assertEquals(listOf(MIX), sent)
        assertEquals("no toast", shows, rule.runOnIdle { app.toast.shows })
        assertTrue("the act logs the fault", rule.runOnIdle { app.logs.any { it.startsWith("rename playlist: ") } })
    }

    @Test
    fun anUnchangedNameSendsNothing() {
        launch(MusicPage.Playlists)
        val r = rename(target(listRow(COMMUTE), SheetFrom.Playlists))
        typeDone(r, COMMUTE)
        settle()
        assertTrue("the entry closes", rule.runOnIdle { r.ended })
        assertEquals("an unchanged name sends nothing", emptyList<String>(), sent)
    }

    companion object {
        private const val W = 720
        private const val H = 1280
        private const val SDK = 35
        private const val LATE = "Late Night"
        private const val COMMUTE = "Commute"
        private const val FIRST = "Alpha Night"
        private const val LAST = "playlist 25a"
        private const val MIX = "Room Mix"
        private const val MANY = 50
        private const val OPEN_FRAMES = 30
        private const val MAX_FRAMES = 600
    }
}
