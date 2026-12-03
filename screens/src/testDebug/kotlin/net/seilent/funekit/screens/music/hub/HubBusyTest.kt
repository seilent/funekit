package net.seilent.funekit.screens.music.hub

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.rememberTextMeasurer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.Busy
import net.seilent.funekit.api.Card
import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.Library
import net.seilent.funekit.api.LibraryState
import net.seilent.funekit.api.LibraryView
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Row
import net.seilent.funekit.fake.Fake
import net.seilent.funekit.kit.Accent
import net.seilent.funekit.kit.focusAfterScroll
import net.seilent.funekit.kit.rememberChrome
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.Swipes
import net.seilent.funekit.kit.touch.arbiter
import net.seilent.funekit.px
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.Anchor
import net.seilent.funekit.screens.music.HUB_ALBUMS
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.pivots
import net.seilent.funekit.screens.music.testFake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class HubBusyTest {
    @get:Rule
    val rule = createComposeRule()

    private val none = Insets(0, 0, 0, 0)
    private val s = scale(Window(720, 1280, 35, none, none, none, none, none, null), Nav.None, Surface.Page)
    private val scheduler = TestCoroutineScheduler()

    private fun settle() {
        repeat(SETTLE_FRAMES) { rule.mainClock.advanceTimeByFrame() }
        rule.waitForIdle()
    }

    private class Rig(val f: Fake, val m: HubModel, val row: Row?) {
        var asks = 0
    }

    private fun rescan(r: Rig) {
        runBlocking { r.f.library.rescan() }
        scheduler.advanceUntilIdle()
    }

    private fun dropBefore(r: Rig, fewest: Boolean = false) {
        val v = r.f.library.view()
        val own = runBlocking { v.trackIds(requireNotNull(r.row).id)?.album }
        val albums = runBlocking { v.page(Listing.Songs, 0, FAR_ROW).rows.map { requireNotNull(v.trackIds(it.id)?.album) } }.filter { it != own }
        r.f.dropAtRescan(if (fewest) albums.groupingBy { it }.eachCount().minBy { it.value }.key else albums.first())
    }

    private fun movedTo(r: Rig): Int = requireNotNull(runBlocking { r.f.library.view().indexOf(Listing.Songs, Kind.Song, requireNotNull(r.row).id) })

    private fun frame() {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    private fun compose(
        premise: Boolean = true,
        pivot: Int = HUB_SONGS,
        restore: Boolean = true,
        far: Int = FAR_ROW,
        saved: (Int) -> Int = { SAVED_INDEX },
        off: Float = 0f,
        ask: suspend Rig.(Int) -> Unit = { if (it == 1) throw Busy() },
    ): Rig {
        val f = testFake(scheduler = scheduler)
        val shelf = if (pivot == HUB_ALBUMS) Listing.Albums else Listing.Songs
        val row = if (restore) runBlocking { f.library.view().page(shelf, far, 1).rows.single() } else null
        val r = Rig(f, HubModel(0L), row)
        fun busyOnce(v: LibraryView): LibraryView = object : LibraryView by v {
            override suspend fun indexOf(listing: Listing, kind: Kind, id: Long): Int? {
                if (id == r.row?.id) r.ask(++r.asks)
                return v.indexOf(listing, kind, id)
            }
        }
        val library = object : Library by f.library {
            override val state: StateFlow<LibraryState> get() = f.library.state

            override fun view(): LibraryView = busyOnce(f.library.view())

            override fun view(generation: Long): LibraryView = busyOnce(f.library.view(generation))
        }
        val src = MusicSource(library, f.player, f.quickplay, f.favorites, f.playlists, f.lyrics)
        r.m.select(pivot)
        if (row != null) r.m.anchor = Anchor(row.kind, row.id, off, saved(runBlocking { f.library.view().page(shelf, 0, 0).total }))
        rule.setContent {
            val a = remember { Arbiter(s) }
            val chrome = rememberChrome(s, "music", MusicPage.Hub.pivots)
            val measurer = rememberTextMeasurer()
            val fonts = LocalFontFamilyResolver.current
            val density = LocalDensity.current
            val draw = remember { hubDraw(r.m, s, measurer, fonts, density, null, Accent.color(Accent.defaultHue, true), true, chrome) }
            Box(Modifier.fillMaxSize().arbiter(a, Swipes(edges = false, bottom = false, turn = false, acts = { false }, onSwipe = { _, _ -> }))) {
                HubLayer(
                    r.m, draw, chrome, src, a, emptyList(), { rule.mainClock.currentTime },
                    live = true, visible = true, frozen = false, hideFocus = false, snap = 0, onBack = {}, onJump = {},
                )
            }
        }
        rule.mainClock.autoAdvance = false
        settle()
        if (!premise) return r
        val pn = r.m.pane
        assertEquals(1, r.asks)
        assertEquals(pn.map!!.rowOfIndex(SAVED_INDEX), pn.track.first)
        assertTrue("premise: the busy restore keeps its anchor", pn.pending != null)
        return r
    }

    private fun carded(card: Card): Rig {
        val r = compose(premise = false, ask = {})
        rule.runOnIdle {
            r.f.card(card)
            r.m.card = card
        }
        settle()
        return r
    }

    @Test
    fun aCardOutShowsNoCard() {
        val m = carded(Card.Out).m
        assertEquals("no card", m.line(m.pivot))
        assertNull("the rows go with the line", hubThumbAt(m, HubGeo(s), m.pivot, 0))
        assertNull(m.target(m.pivot, m.pane.track.first, 0))
    }

    @Test
    fun aCardErrorShowsCardError() {
        val m = carded(Card.Error).m
        assertEquals("card error", m.line(m.pivot))
        assertNull(m.target(m.pivot, m.pane.track.first, 0))
    }

    @Test
    fun aHeldCardShowsNoLine() {
        val m = carded(Card.Held).m
        assertEquals("", m.line(m.pivot))
        assertNotNull("the rows stay: the song row the list opens on", m.target(m.pivot, m.pane.track.first, 0))
    }

    @Test
    fun aDragAfterABusyRestoreDropsTheAnchorAndNoLaterChangeLandsTheList() {
        val r = compose()
        val pn = r.m.pane
        rule.onRoot().performTouchInput { swipeUp() }
        settle()
        assertEquals(null, pn.pending)
        val q = pn.track.q
        assertTrue("premise: the drag moved the list", q != pn.heldAt)
        r.f.card(Card.Held)
        settle()
        r.f.card(Card.Present)
        settle()
        assertEquals(1, r.asks)
        assertEquals(q, pn.track.q)
    }

    @Test
    fun aLibraryChangeAfterABusyRestoreLandsTheUnmovedListOnTheAnchor() {
        val r = compose()
        val pn = r.m.pane
        r.f.card(Card.Held)
        settle()
        assertEquals(2, r.asks)
        assertEquals(pn.map!!.rowOfIndex(FAR_ROW), pn.track.first)
        assertEquals(null, pn.pending)
    }

    @Test
    fun aLibraryChangeDuringTheBusyRestoreStillAsksAgain() {
        val r = compose(premise = false) {
            if (it == 1) {
                f.card(Card.Held)
                throw Busy()
            }
        }
        val pn = r.m.pane
        assertEquals(2, r.asks)
        assertEquals(pn.map!!.rowOfIndex(FAR_ROW), pn.track.first)
        assertEquals(null, pn.pending)
    }

    @Test
    fun aSecondBusyAskWaitsForTheNextChangeAndATapAsksNothing() {
        val r = compose { if (it <= 2) throw Busy() }
        val pn = r.m.pane
        r.f.card(Card.Held)
        settle()
        assertEquals(2, r.asks)
        assertTrue(pn.pending != null)
        rule.onRoot().performTouchInput { down(center) }
        frame()
        rule.onRoot().performTouchInput { up() }
        settle()
        assertEquals(2, r.asks)
        assertTrue(pn.pending != null)
        r.f.card(Card.Present)
        settle()
        assertEquals(3, r.asks)
        assertEquals(pn.map!!.rowOfIndex(FAR_ROW), pn.track.first)
        assertEquals(null, pn.pending)
    }

    @Test
    fun anAnswerThatLandsWhileTheListIsPressedPlacesNothingAndKeepsTheAnchor() {
        val gate = CompletableDeferred<Unit>()
        val r = compose {
            if (it == 1) throw Busy()
            if (it == 2) gate.await()
        }
        val pn = r.m.pane
        val saved = pn.map!!.rowOfIndex(SAVED_INDEX)
        r.f.card(Card.Held)
        settle()
        assertEquals(2, r.asks)
        rule.onRoot().performTouchInput { down(center) }
        frame()
        gate.complete(Unit)
        frame()
        assertEquals(saved, pn.track.first)
        assertTrue(pn.pending != null)
        rule.onRoot().performTouchInput { up() }
        settle()
        assertEquals(2, r.asks)
        r.f.card(Card.Present)
        settle()
        assertEquals(3, r.asks)
        assertEquals(pn.map!!.rowOfIndex(FAR_ROW), pn.track.first)
        assertEquals(null, pn.pending)
    }

    @Test
    fun anAnswerThatLandsAfterASwipeHasRestedPlacesNothingAndDropsTheAnchor() {
        val gate = CompletableDeferred<Unit>()
        val r = compose {
            if (it == 1) throw Busy()
            if (it == 2) gate.await()
        }
        val pn = r.m.pane
        r.f.card(Card.Held)
        settle()
        assertEquals(2, r.asks)
        rule.onRoot().performTouchInput { swipeUp() }
        settle()
        val rest = pn.track.first
        assertTrue("premise: the swipe moved the list", rest != pn.map!!.rowOfIndex(SAVED_INDEX))
        gate.complete(Unit)
        settle()
        assertEquals(rest, pn.track.first)
        assertEquals(null, pn.pending)
        assertEquals(2, r.asks)
    }

    @Test
    fun aRescanKeepsTheAlbumsGridOnItsTopRowWithItsLetterTile() {
        val r = compose(premise = false, pivot = HUB_ALBUMS, restore = false, ask = {})
        val pn = r.m.pane
        val gen = pn.gen
        assertTrue("premise: the grid opens on a letter tile", pn.map!!.isLetter(0, 0))
        assertEquals("premise: the grid at the top", 0, pn.track.q)
        assertEquals("premise: the focus on the letter tile", 0 to 0, pn.focus.row to pn.col)
        assertTrue("premise: the grid runs past the view", pn.track.max > 0)
        rescan(r)
        settle()
        assertTrue("premise: a new generation", pn.gen > gen)
        assertEquals("the grid stays at the top $KEEP", 0, pn.track.q)
        assertEquals("its top row stays row 0 $KEEP", 0, pn.track.first)
        assertEquals("the focus stays on the letter tile $KEEP", 0 to 0, pn.focus.row to pn.col)
    }

    @Test
    fun aRescanKeepsAScrolledGridWhereItWasWithItsFocusBelowTheTopRow() {
        val r = compose(premise = false, pivot = HUB_ALBUMS, restore = false, ask = {})
        val pn = r.m.pane
        val t = pn.track
        rule.runOnIdle {
            r.m.lists[r.m.pivot].toPx(t.topOf(GRID_TOP) + t.pitch / 3)
            pn.setFocus(GRID_TOP + 1, 1, rule.mainClock.currentTime, false)
        }
        settle()
        val q = t.q
        val gen = pn.gen
        assertEquals("premise: the grid holds its place", t.topOf(GRID_TOP) + t.pitch / 3, q)
        assertEquals("premise: the focus holds", GRID_TOP + 1 to 1, pn.focus.row to pn.col)
        assertTrue("premise: the focused cell is an album", pn.map!!.indexAt(GRID_TOP + 1, 1) >= 0)
        rescan(r)
        settle()
        assertTrue("premise: a new generation", pn.gen > gen)
        assertEquals("the grid keeps its place $KEEP", q, t.q)
        assertEquals("the focus stays $KEEP", GRID_TOP + 1 to 1, pn.focus.row to pn.col)
    }

    private fun readHeld(gate: CompletableDeferred<Unit>): Rig {
        val r = compose(premise = false) { if (it == 2) gate.await() }
        val v = r.f.library.view()
        val song = requireNotNull(r.row)
        val drop = runBlocking { requireNotNull(v.trackIds(v.page(Listing.Songs, 0, 1).rows.single().id)?.album) }
        assertTrue("premise: the dropped album does not hold the song", drop != runBlocking { v.trackIds(song.id)?.album })
        r.f.dropAtRescan(drop)
        rescan(r)
        settle()
        assertEquals("premise: the migration's read is in flight", 2, r.asks)
        return r
    }

    @Test
    fun aDragHeldThroughAMigrationsAnswerKeepsTheListUnderTheFinger() {
        val gate = CompletableDeferred<Unit>()
        val r = readHeld(gate)
        val pn = r.m.pane
        val t = pn.track
        val q0 = t.q
        val row = pn.focus.row
        assertEquals("premise: the focused row sits at the view top", t.topOf(row), q0)
        val step = t.pitch / 2
        val y = HubGeo(s).top + (t.topOf(row + 1) - t.topOf(row)) / 2f
        rule.onRoot().performTouchInput { down(Offset(centerX, y)) }
        frame()
        repeat(DRAG_STEPS) {
            rule.onRoot().performTouchInput { moveBy(Offset(0f, step.toFloat())) }
            frame()
        }
        val held = t.q
        assertTrue("premise: the finger moved the list and holds it", held < q0 && r.m.lists[r.m.pivot].pressed)
        assertEquals("premise: the finger went down on the focused row, so the focus stays on that row", row, pn.focus.row)
        val total = runBlocking { r.f.library.view().page(Listing.Songs, 0, 0).total }
        assertTrue("premise: the songs count still reads the old generation", r.m.songs != total)
        gate.complete(Unit)
        frame()
        assertEquals("premise: the answer landed (the layer sets the songs count after its place)", total, r.m.songs)
        assertEquals("an answer that lands under the finger leaves the list where the finger has it", held, t.q)
        rule.onRoot().performTouchInput { up() }
        settle()
    }

    @Test
    fun aListMovedDuringAMigrationsReadKeepsTheSongWhereTheMoveLeftIt() {
        val gate = CompletableDeferred<Unit>()
        val r = readHeld(gate)
        val pn = r.m.pane
        val t = pn.track
        val row = pn.focus.row
        rule.runOnIdle { r.m.lists[r.m.pivot].toPx(t.topOf(row) - t.pitch / 4) }
        settle()
        val off = t.q - t.topOf(row)
        assertEquals("premise: the move kept the focus on the song", row, pn.focus.row)
        assertTrue("premise: the move shifted the list", off != 0)
        gate.complete(Unit)
        settle()
        val n = requireNotNull(runBlocking { r.f.library.view().indexOf(Listing.Songs, Kind.Song, requireNotNull(r.row).id) })
        val to = pn.map!!.rowOfIndex(n)
        assertTrue("premise: the song moved up", n < FAR_ROW)
        assertEquals("the song keeps the screen offset the move left it at $KEEP", off, t.q - t.topOf(to))
    }

    @Test
    fun aTapDuringAMigrationsReadKeepsItsFocus() {
        val gate = CompletableDeferred<Unit>()
        val r = readHeld(gate)
        val pn = r.m.pane
        rule.onRoot().performTouchInput { down(center) }
        frame()
        rule.onRoot().performTouchInput { up() }
        frame()
        val tapped = pn.down
        assertEquals("premise: the tap moved the focus", tapped, pn.focus.row)
        gate.complete(Unit)
        settle()
        assertEquals("a focus the user moved during the read stands", tapped, pn.focus.row)
    }

    @Test
    fun aRestoredSongHoldsTheFocusAndARescanKeepsItWhereItWas() {
        val r = compose(premise = false, ask = {})
        val pn = r.m.pane
        val song = requireNotNull(r.row)
        val row = pn.map!!.rowOfIndex(FAR_ROW)
        assertEquals("premise: the restore lands the song", row, pn.track.first)
        assertEquals("the restore focuses the song (funeOS player/ui/detail.cpp AlbumPage::restore :1155-1163, v0.4.5)", row to 0, pn.focus.row to pn.col)
        val off = pn.track.q - pn.track.topOf(row)
        val v = r.f.library.view()
        val drop = runBlocking { requireNotNull(v.trackIds(v.page(Listing.Songs, 0, 1).rows.single().id)?.album) }
        assertTrue("premise: the dropped album does not hold the song", drop != runBlocking { v.trackIds(song.id)?.album })
        r.f.dropAtRescan(drop)
        val gen = pn.gen
        rescan(r)
        settle()
        assertTrue("premise: a new generation", pn.gen > gen)
        val n = requireNotNull(runBlocking { r.f.library.view().indexOf(Listing.Songs, Kind.Song, song.id) })
        assertTrue("premise: the song moved up", n < FAR_ROW)
        val to = pn.map!!.rowOfIndex(n)
        assertEquals("the song's row keeps its place $KEEP", off, pn.track.q - pn.track.topOf(to))
        assertEquals("the focus moves with the song $KEEP", to to 0, pn.focus.row to pn.col)
    }

    @Test
    fun aBusyMigrationLandsTheFocusedSongWhereTheFocusWasAndMovesTheFocusWithIt() {
        val r = compose(premise = false) { if (it == 2) throw Busy() }
        val pn = r.m.pane
        val t = pn.track
        val row = pn.map!!.rowOfIndex(FAR_ROW)
        assertEquals("premise: the restore lands the song", row, t.first)
        assertEquals("premise: the focus on it", row to 0, pn.focus.row to pn.col)
        val half = t.pitch / 2
        rule.runOnIdle { r.m.lists[r.m.pivot].toPx(t.topOf(row) - half) }
        settle()
        dropBefore(r)
        rescan(r)
        settle()
        assertEquals("premise: the migration asks once", 2, r.asks)
        assertTrue("premise: the busy migration keeps its anchor", pn.pending != null)
        assertEquals("premise: the focus on the stand-in", FAR_ROW, pn.cell(pn.focus.row, pn.col))
        val n = movedTo(r)
        assertTrue("premise: the song moved", n != FAR_ROW)
        r.f.card(Card.Held)
        settle()
        assertEquals(3, r.asks)
        assertNull(pn.pending)
        val map = pn.map!!
        assertEquals("the focus moves with the song (funeOS player/ui/list.cpp ListView::reset_model :92-112, v0.4.5)", map.rowOfIndex(n) to map.colOfIndex(n), pn.focus.row to pn.col)
        assertTrue("the song lands where the focus was", abs(t.q - t.topOf(pn.focus.row) + half) <= 1)
    }

    @Test
    fun aBusyMigrationWhoseFocusMovedDuringTheAskLandsTheSongAndKeepsThatFocus() {
        val r = compose(premise = false) { if (it == 2) throw Busy() }
        val pn = r.m.pane
        val t = pn.track
        val row = pn.map!!.rowOfIndex(FAR_ROW)
        assertEquals("premise: the restore lands the song", row, t.first)
        val half = t.pitch / 2
        rule.runOnIdle { r.m.lists[r.m.pivot].toPx(t.topOf(row) - half) }
        settle()
        dropBefore(r, fewest = true)
        rescan(r)
        settle()
        assertEquals("premise: the migration asks once", 2, r.asks)
        assertTrue("premise: the busy migration keeps its anchor", pn.pending != null)
        val standIn = pn.focus.row
        assertEquals("premise: the focus on the stand-in", FAR_ROW, pn.cell(standIn, pn.col))
        val n = movedTo(r)
        assertTrue("premise: the song moved", n != FAR_ROW)
        rule.runOnIdle { pn.setFocus(standIn + 1, 0, rule.mainClock.currentTime, false) }
        val map = pn.map!!
        val landed = t.topOf(map.rowOfIndex(n)) - half
        assertTrue("premise: the row below the stand-in lies whole in the view the land places", t.topOf(standIn + 1) >= landed && t.topOf(standIn + 2) <= landed + t.view)
        r.f.card(Card.Held)
        settle()
        assertEquals(3, r.asks)
        assertNull(pn.pending)
        assertTrue("the song lands where the focus was", abs(t.q - t.topOf(map.rowOfIndex(n)) + half) <= 1)
        assertEquals("a focus moved during the ask stays (funeOS player/ui/list.cpp ListView::focus_after_scroll :259-276, v0.4.5)", standIn + 1 to 0, pn.focus.row to pn.col)
    }

    @Test
    fun aBusyRestoreWithNoSavedIndexFocusesItsSongWhenTheRetryLandsIt() {
        val off = -2f * HubGeo(s).pitch(HUB_SONGS) / s.ppu
        val r = compose(premise = false, saved = { -1 }, off = off)
        val pn = r.m.pane
        assertEquals(1, r.asks)
        assertTrue("premise: the busy restore keeps its anchor", pn.pending != null)
        assertEquals("premise: the restore placed nothing", 0, pn.track.q)
        assertEquals("premise: the focus at the top", 0 to 0, pn.focus.row to pn.col)
        assertTrue("premise: the focus on a letter", pn.map!!.isLetter(0))
        r.f.card(Card.Held)
        settle()
        assertEquals(2, r.asks)
        assertNull(pn.pending)
        val to = pn.map!!.rowOfIndex(FAR_ROW)
        assertEquals("the song lands two rows below the view top", pn.track.topOf(to) + px(off, s.ppu), pn.track.q)
        assertEquals("an anchor with no stand-in takes the focus to its song (funeOS player/ui/detail.cpp AlbumPage::restore :1155-1163, v0.4.5)", to to 0, pn.focus.row to pn.col)
    }

    @Test
    fun aBusyRestorePastTheTotalFocusesItsSongWhenTheRetryLandsIt() {
        val r = compose(premise = false, saved = { it + FAR_ROW })
        val pn = r.m.pane
        assertEquals(1, r.asks)
        assertTrue("premise: the busy restore keeps its anchor", pn.pending != null)
        assertEquals("premise: the focus on the last song's row, the stand-in", pn.map!!.count - 1, pn.focus.row)
        r.f.card(Card.Held)
        settle()
        assertEquals(2, r.asks)
        assertNull(pn.pending)
        val to = pn.map!!.rowOfIndex(FAR_ROW)
        assertEquals("the retry lands the song", to, pn.track.first)
        assertEquals("the focus moves with it from the stand-in (funeOS player/ui/detail.cpp AlbumPage::restore :1155-1163, v0.4.5)", to to 0, pn.focus.row to pn.col)
    }

    @Test
    fun aTapDuringABusyAskKeepsTheFocusInViewWhenTheRetryLands() {
        val r = compose()
        val pn = r.m.pane
        rule.onRoot().performTouchInput { down(center) }
        frame()
        rule.onRoot().performTouchInput { up() }
        settle()
        val a = requireNotNull(pn.pending)
        assertEquals("premise: the tap asks nothing", 1, r.asks)
        assertEquals("premise: the focus on the tapped row", pn.down, pn.focus.row)
        assertTrue("premise: the focus off the stand-in", pn.cell(pn.focus.row, pn.col) != a.index)
        r.f.card(Card.Held)
        settle()
        assertEquals(2, r.asks)
        assertEquals(pn.map!!.rowOfIndex(FAR_ROW), pn.track.first)
        assertEquals("the focus stays whole in view (funeOS player/ui/list.cpp ListView::focus_after_scroll :259-276, v0.4.5)", pn.focus.row, focusAfterScroll(pn.focus.row, pn.track))
    }

    @Test
    fun aBusyRestoreOnTheAlbumsGridFocusesTheCellsOfItsStandInAndItsAlbum() {
        val v = testFake().library.view()
        val total = runBlocking { v.page(Listing.Albums, 0, 0).total }
        val grid = hubMap(runBlocking { v.sections(Listing.Albums) }, HubGrid(s).cols)
        val geo = HubGeo(s)
        val shown = geo.view / geo.pitch(HUB_ALBUMS)
        val album = (0 until total).first { grid.rowOfIndex(it) > shown && grid.colOfIndex(it) != 0 }
        val stand = (0 until total).first { grid.colOfIndex(it) != 0 && grid.rowOfIndex(it) != grid.rowOfIndex(album) }
        val r = compose(premise = false, pivot = HUB_ALBUMS, far = album, saved = { stand })
        val pn = r.m.pane
        val map = pn.map!!
        assertEquals(1, r.asks)
        assertTrue("premise: the busy restore keeps its anchor", pn.pending != null)
        assertTrue("premise: both cells sit off column 0 on two rows", map.colOfIndex(album) != 0 && map.colOfIndex(stand) != 0 && map.rowOfIndex(album) != map.rowOfIndex(stand))
        assertEquals("the restore focuses its stand-in's cell (funeOS player/ui/detail.cpp AlbumPage::restore :1155-1163, v0.4.5)", map.rowOfIndex(stand) to map.colOfIndex(stand), pn.focus.row to pn.col)
        r.f.card(Card.Held)
        settle()
        assertEquals(2, r.asks)
        assertEquals("the retry focuses its album's cell", map.rowOfIndex(album) to map.colOfIndex(album), pn.focus.row to pn.col)
    }

    private companion object {
        const val FAR_ROW = 800
        const val SAVED_INDEX = 3
        const val SETTLE_FRAMES = 120
        const val GRID_TOP = 3
        const val DRAG_STEPS = 3
        const val KEEP = "(funeOS player/ui/list.cpp ListView::reset_model :92-112, v0.4.5)"
    }
}
