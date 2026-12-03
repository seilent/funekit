package net.seilent.funekit.screens.music.hub

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Scale
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.core.Section
import net.seilent.funekit.fx
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.focusAfterScroll
import net.seilent.funekit.kit.stack.PageKind
import net.seilent.funekit.kit.touch.RowTrack
import net.seilent.funekit.px
import net.seilent.funekit.scale
import net.seilent.funekit.api.Busy
import net.seilent.funekit.api.Card
import net.seilent.funekit.api.Expired
import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.LibraryCaps
import net.seilent.funekit.api.LibraryState
import net.seilent.funekit.api.LibraryView
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Page
import net.seilent.funekit.api.ScanProgress
import net.seilent.funekit.api.TrackSet
import net.seilent.funekit.fake.Fake
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.screens.music.Anchor
import net.seilent.funekit.screens.music.HUB_ALBUMS
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.hub.FAVS_CELL
import net.seilent.funekit.screens.music.hub.HUB_ARTISTS
import net.seilent.funekit.screens.music.hub.HUB_COUNT
import net.seilent.funekit.screens.music.hub.HUB_FOLDERS
import net.seilent.funekit.screens.music.hub.HUB_GENRES
import net.seilent.funekit.screens.music.hub.HUB_PLAYLISTS
import net.seilent.funekit.screens.music.hub.HUB_SONGS
import net.seilent.funekit.screens.music.hub.HubAct
import net.seilent.funekit.screens.music.hub.HubGeo
import net.seilent.funekit.screens.music.hub.HubGrid
import net.seilent.funekit.screens.music.hub.HubModel
import net.seilent.funekit.screens.music.hub.HubPane
import net.seilent.funekit.screens.music.hub.HubPick
import net.seilent.funekit.screens.music.hub.HubPlace
import net.seilent.funekit.screens.music.hub.HubPlaying
import net.seilent.funekit.screens.music.hub.LABEL_CELL
import net.seilent.funekit.screens.music.hub.LibraryMark
import net.seilent.funekit.screens.music.hub.NOW_CELL
import net.seilent.funekit.screens.music.hub.NO_CELL
import net.seilent.funekit.screens.music.hub.PATH_DOTS
import net.seilent.funekit.screens.music.hub.fitPath
import net.seilent.funekit.screens.music.hub.gridCols
import net.seilent.funekit.screens.music.hub.hubLine
import net.seilent.funekit.screens.music.hub.hubMap
import net.seilent.funekit.screens.music.hub.hubJumpScroll
import net.seilent.funekit.screens.music.hub.hubPick
import net.seilent.funekit.screens.music.hub.hubPickAtDrop
import net.seilent.funekit.screens.music.hub.hubPicked
import net.seilent.funekit.screens.music.hub.hubScrollInto
import net.seilent.funekit.screens.music.hub.letterOf
import net.seilent.funekit.screens.music.hub.rowModel
import net.seilent.funekit.screens.music.overlay.SheetKind
import net.seilent.funekit.screens.music.pivotSwitchEnd
import net.seilent.funekit.screens.music.testFake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

class HubTest {
    private val none = Insets(0, 0, 0, 0)

    private fun page(w: Int, h: Int): Scale = scale(Window(w, h, SDK, none, none, none, none, none), Nav.None, Surface.Page)

    private fun fake(set: FakeSet = FakeSet.Demo) = testFake(set)

    private fun blind(v: LibraryView): LibraryView = object : LibraryView by v {
        override suspend fun indexOf(listing: Listing, kind: Kind, id: Long): Int? = throw UnsupportedOperationException()
    }

    private fun loaded(f: Fake, pivot: Int): Pair<HubModel, LibraryView> = runBlocking {
        val m = HubModel(0L)
        m.select(pivot)
        m.cols = GRID_COLS
        val v = f.library.view()
        m.load(v, pivot)
        m.show(v, pivot, 0, WINDOW_ROWS)
        m to v
    }

    @Test
    fun theGridCellsAndRowPitchFollowTheBoard() {
        val boards = listOf(page(V1_W, V1_H) to 1, page(R1_W, R1_H) to 2, page(A105_W, A105_H) to 3)
        for ((s, k) in boards) {
            val g = HubGrid(s)
            assertEquals(GRID_COLS, g.cols)
            assertEquals(listOf(7 * k, Math.round(87.5f * k), 168 * k), (0 until GRID_COLS).map { g.x(it) })
            assertEquals(65 * k, g.tile)
            assertEquals(101 * k, g.pitch)
            assertEquals(89 * k, g.cellH)
            assertEquals(11 * k, g.drop)
            assertEquals(2 * k, g.border)
            if (k > 1) {
                assertEquals(22 * k, g.sub)
                assertEquals(24 * k, g.band)
            }
        }
    }

    @Test
    fun theV1GridTakesItsOwnCaptionPitchAndBand() {
        val g = HubGrid(page(V1_W, V1_H))
        assertEquals("caption pitch 12 u", 12, g.sub - g.drop)
        assertEquals("caption band 27 u", 27, g.band)
        val r1 = HubGrid(page(R1_W, R1_H))
        assertEquals("R1 caption pitch 11 u", 22, r1.sub - r1.drop)
        assertEquals("R1 caption band 24 u", 48, r1.band)
    }

    @Test
    fun theGridColumnsComeFromTheWidth() {
        assertEquals(3, gridCols(240f))
        assertEquals(3, gridCols(320.4f))
        assertEquals(4, gridCols(320.5f))
        assertEquals(4, gridCols(364.27f))
        assertEquals(5, gridCols(401f))
    }

    @Test
    fun aSectionMapPutsADividerBeforeEachLetterRun() {
        val m = hubMap(byteArrayOf(0, 0, 1, 1, 1, 3))
        assertEquals(9, m.count)
        assertEquals(0, letterOf(m.at(0)))
        assertEquals(0, m.at(1))
        assertTrue(m.isLetter(3))
        assertEquals(3, m.rowOf(1))
        assertEquals(7, m.rowOf(3))
        assertFalse(m.has(2))
        assertEquals(8, m.rowOfIndex(5))
        assertEquals(0..1, m.indices(0, 3))
        val g = hubMap(byteArrayOf(0, 0, 1, 1, 1, 3), 3)
        assertEquals(3, g.count)
        assertEquals(1, g.rowOf(1))
        assertEquals(0, g.colOf(1))
        assertEquals(2, g.rowOf(3))
        assertEquals(1, g.colOf(3))
        assertEquals(3, g.cells(2))
        assertEquals(5, g.at(2, 2))
        val f = hubMap(byteArrayOf(1, 1, 2, 2), 1, listOf(LABEL_CELL), 2)
        assertEquals(listOf(LABEL_CELL, -1, 0, 1, 2, 3), (0 until f.count).map { r -> f.at(r).let { if (letterOf(it) >= 0) -1 else it } })
        assertEquals(1, f.rowOf(1))
        assertFalse(f.has(2))
    }

    @Test
    fun theStatusLineTakesTheScanThenTheEmptyText() {
        assertEquals("scanning 12 songs", hubLine(HUB_ALBUMS, true, 12, 0, 0, 1L))
        assertEquals("scanning 1 song", hubLine(HUB_GENRES, true, 1, 0, 0, 1L))
        assertEquals("no albums", hubLine(HUB_ALBUMS, false, 0, 0, 0, 1L))
        assertEquals("no folders", hubLine(HUB_FOLDERS, false, 0, 0, 0, 1L))
        assertEquals("no genres", hubLine(HUB_GENRES, false, 0, 10, 0, 1L))
        assertEquals("", hubLine(HUB_ARTISTS, false, 0, 10, 0, 1L))
        assertEquals("", hubLine(HUB_PLAYLISTS, false, 0, 0, 0, 1L))
        assertEquals("", hubLine(HUB_SONGS, false, 0, -1, 0, 1L))
        assertEquals("", hubLine(HUB_SONGS, true, 4, 10, 30, 1L))
    }

    @Test
    fun aPathTooWideForTheLineKeepsItsTailAfterTheDots() {
        val w: (String) -> Int = { it.length * PEN }
        val path = "aaaaa / bb / ccc"
        assertEquals(16, path.length)
        assertEquals(path, fitPath(path, 16 * PEN, PATH_DOTS, w))
        assertEquals("... / bb / ccc", fitPath(path, 15 * PEN, PATH_DOTS, w))
        assertEquals("... / bb / ccc", fitPath(path, 14 * PEN, PATH_DOTS, w))
        assertEquals("... / ccc", fitPath(path, 13 * PEN, PATH_DOTS, w))
        assertEquals("... / ccc", fitPath(path, 9 * PEN, PATH_DOTS, w))
        assertEquals("ccc", fitPath(path, 8 * PEN, PATH_DOTS, w))
        assertEquals("ccc", fitPath(path, 2 * PEN, PATH_DOTS, w))
        assertEquals("abcdef", fitPath("abcdef", 2 * PEN, PATH_DOTS, w))
    }

    @Test
    fun anAlbumsPickWaitsForTheColumnPageAndOtherPivotsScrollInPlace() {
        assertEquals(HubPick.Defer, hubPick(HUB_ALBUMS))
        listOf(HUB_ARTISTS, HUB_PLAYLISTS, HUB_SONGS, HUB_GENRES, HUB_FOLDERS).forEach { assertEquals(HubPick.Scroll, hubPick(it)) }
        val f = fake()
        val (albums, _) = loaded(f, HUB_ALBUMS)
        hubPicked(albums, SECTION_B, 0L)
        assertEquals(0, albums.pane.focus.row)
        val (songs, v) = loaded(f, HUB_SONGS)
        hubPicked(songs, SECTION_B, 0L)
        assertEquals(SECTION_B, songs.jumpPick)
        assertEquals(0, songs.pane.focus.row)
        hubPickAtDrop(songs, 0L)
        assertEquals(-1, songs.jumpPick)
        val s = runBlocking { v.sections(Listing.Songs) }
        val dividers = s.indices.filter { it == 0 || s[it] != s[it - 1] }
        val b = dividers.indexOfFirst { s[it].toInt() == SECTION_B }
        assertTrue(b > 0)
        assertEquals(dividers[b] + b, songs.pane.focus.row)
    }

    @Test
    fun aDragThatCommitsCarriesItsOffsetOutAtThePaneSpeed() {
        val (m, _) = loaded(fake(), HUB_ARTISTS)
        m.drag(DRAG_U, 0L)
        assertEquals(Math.round(DRAG_U * PPU), m.dragX(0L, PPU))
        assertTrue(m.switchTo(m.pivot + 1, T0))
        val e = OUT_MS
        assertEquals(Math.round((DRAG_U - Tok.motion_pivotPaneSpeed * e / MS_PER_S) * PPU), m.motion.dx(T0 + e, PPU))
        assertEquals("the live pane is not shifted while the sides switch", 0, m.dragX(T0 + e, PPU))
    }

    @Test
    fun anUncommittedDragReturnsToRestOverTheStrip() {
        val (m, _) = loaded(fake(), HUB_ARTISTS)
        m.drag(DRAG_U, 0L)
        m.release(T0)
        assertEquals(Math.round(DRAG_U * PPU), m.dragX(T0, PPU))
        val end = T0 + Tok.motion_pivotStrip.toLong()
        assertEquals(0, m.dragX(end, PPU))
        assertFalse(m.motion.active(end))
        assertEquals(HUB_ARTISTS, m.pivot)
    }

    @Test
    fun theContentFormFollowsThePivot() {
        val m = HubModel(0L)
        assertEquals(PageKind.Grid, m.kind)
        for (p in listOf(HUB_ARTISTS, HUB_PLAYLISTS, HUB_SONGS, HUB_GENRES, HUB_FOLDERS)) {
            m.select(p)
            assertEquals(PageKind.Hub, m.kind)
        }
    }

    @Test
    fun eachPivotKeepsItsOwnFocus() {
        val f = fake()
        val (m, v) = loaded(f, HUB_SONGS)
        runBlocking { m.load(v, HUB_ARTISTS) }
        m.pane.setFocus(FOCUS_ROW, 0, 0L, false)
        assertTrue(m.switchTo(HUB_ARTISTS, 0L))
        assertEquals(0, m.pane.focus.row)
        assertEquals(FOCUS_ROW, m.panes[HUB_SONGS].focus.row)
        assertTrue(m.switching(1L))
        assertFalse(m.switching(pivotSwitchEnd()))
    }

    @Test
    fun aSongRowPlaysTheSongsFromItsIndexAndAPlayingTrackLightsItsRow() {
        val f = fake()
        val (m, _) = loaded(f, HUB_SONGS)
        val index = m.pane.cell(PICKED, 0)
        assertTrue(index >= 0)
        assertEquals(HubAct.Play(Listing.Songs, index), m.act(HUB_SONGS, PICKED, 0, false))
        assertEquals(HubAct.Jump(0), m.act(HUB_SONGS, 0, 0, false))
        val row = requireNotNull(m.pane.row(index))
        m.playing = HubPlaying(row.id)
        assertTrue(m.rowModel(HUB_SONGS, PICKED)?.accent == true)
        assertFalse(m.rowModel(HUB_SONGS, PICKED + 1)?.accent == true)
        val r = requireNotNull(m.rowModel(HUB_SONGS, PICKED))
        assertTrue(r.song)
        assertEquals("", r.number)
        assertTrue(m.rowModel(HUB_SONGS, 0)?.song == true)
    }

    @Test
    fun anArtistRowRingPlaysItsSongsAndTheRowItselfOpensTheArtist() {
        val f = fake()
        val (m, _) = loaded(f, HUB_ARTISTS)
        val id = m.pane.row(m.pane.cell(1, 0))!!.id
        assertEquals(HubAct.Play(Listing.ArtistTracks(id), 0), m.act(HUB_ARTISTS, 1, 0, true))
        assertEquals(HubAct.Artist(id), m.act(HUB_ARTISTS, 1, 0, false))
    }

    @Test
    fun thePlaylistsPivotLeadsWithNowPlayingAndFavorites() = runBlocking {
        val f = fake()
        val (m, v) = loaded(f, HUB_PLAYLISTS)
        assertEquals(NOW_CELL, m.pane.cell(0, 0))
        assertEquals(FAVS_CELL, m.pane.cell(1, 0))
        assertEquals(v.page(Listing.Playlists, 0, 0).total + 2, m.pane.map!!.count)
        assertEquals(HubAct.NowPlaying, m.act(HUB_PLAYLISTS, 0, 0, false))
        assertEquals(HubAct.Play(Listing.Favorites, -1), m.act(HUB_PLAYLISTS, 1, 0, false))
        assertEquals("favorites", m.rowModel(HUB_PLAYLISTS, 1)?.primary)
    }

    @Test
    fun theRowsNoSheetTargetsPlayWholeAndTheTargetsAtTheirOwnIndex() = runBlocking {
        val f = fake()
        val (lists, _) = loaded(f, HUB_PLAYLISTS)
        val list = checkNotNull(lists.pane.row(lists.pane.cell(2, 0)))
        assertEquals(Kind.Playlist, list.kind)
        assertEquals(HubAct.Play(Listing.PlaylistTracks(list.id), -1), lists.act(HUB_PLAYLISTS, 2, 0, false))
        assertEquals(HubAct.Play(Listing.Favorites, -1), lists.act(HUB_PLAYLISTS, 1, 0, false))
        val (genres, _) = loaded(f, HUB_GENRES)
        val genre = checkNotNull(genres.pane.row(genres.pane.cell(0, 0)))
        assertEquals(HubAct.Play(Listing.GenreTracks(genre.id), -1), genres.act(HUB_GENRES, 0, 0, false))
        val (songs, _) = loaded(f, HUB_SONGS)
        val index = songs.pane.cell(PICKED, 0)
        assertEquals(HubAct.Play(Listing.Songs, index), songs.act(HUB_SONGS, PICKED, 0, false))
        val (artists, _) = loaded(f, HUB_ARTISTS)
        val artist = checkNotNull(artists.pane.row(artists.pane.cell(1, 0))).id
        assertEquals(HubAct.Play(Listing.ArtistTracks(artist), 0), artists.act(HUB_ARTISTS, 1, 0, true))
    }

    @Test
    fun withOneRootTheFolderPivotOpensOnThatRootsContents() = runBlocking {
        val f = fake()
        val (m, v) = loaded(f, HUB_FOLDERS)
        val roots = v.page(Listing.Folder(0L), 0, 1)
        assertEquals(1, roots.total)
        val root = roots.rows.single()
        assertEquals(Kind.Folder, root.kind)
        assertEquals(root.id, m.folder)
        assertTrue(m.atRoot)
        assertEquals(Listing.Folder(root.id), m.pane.listing)
        assertTrue(m.path.isEmpty())
        assertFalse(m.onLabel(HUB_FOLDERS, 0))
        val inside = v.page(Listing.Folder(root.id), 0, 0).total
        assertEquals(inside, m.pane.whole!!.size)
        assertTrue((0 until m.pane.map!!.count).none { m.pane.row(m.pane.map!!.indexAt(it))?.id == root.id })
        assertFalse(m.up())
    }

    @Test
    fun withTwoRootsTheFolderPivotListsTheRoots() = runBlocking {
        val f = fake(FakeSet.Main)
        val (m, v) = loaded(f, HUB_FOLDERS)
        val roots = v.page(Listing.Folder(0L), 0, 0).total
        assertEquals(2, roots)
        assertEquals(0L, m.folder)
        assertTrue(m.atRoot)
        assertEquals(Listing.Folder(0L), m.pane.listing)
        assertEquals(roots, m.pane.whole!!.size)
        assertTrue(m.pane.whole!!.all { it.kind == Kind.Folder })
    }

    @Test
    fun aFolderEntersWithItsPathLineAndUpReturnsToTheFolderItCameFrom() = runBlocking {
        val f = fake()
        val (m, v) = loaded(f, HUB_FOLDERS)
        val base = m.folder
        val map = m.pane.map!!
        val row = (0 until map.count).first { m.pane.row(map.indexAt(it))?.kind == Kind.Folder }
        val folder = m.pane.row(map.indexAt(row))!!
        val act = m.act(HUB_FOLDERS, row, 0, false)
        assertEquals(HubAct.Enter(folder.id, folder.title), act)
        m.enter(folder.id, folder.title)
        m.load(v, HUB_FOLDERS)
        assertEquals(listOf(folder.title), m.path)
        assertEquals(LABEL_CELL, m.pane.cell(0, 0))
        assertTrue(m.onLabel(HUB_FOLDERS, 0))
        assertEquals(0, m.settleFolder(VIEW, PITCH, 0L))
        assertEquals(1, m.pane.focus.row)
        assertTrue(m.up())
        assertEquals(base, m.folder)
        m.load(v, HUB_FOLDERS)
        m.settleFolder(VIEW, PITCH, 0L)
        assertEquals(row, m.pane.focus.row)
        assertFalse(m.up())
    }

    private fun dividedRow(s: ByteArray, index: Int): Int = index + (0..index).count { it == 0 || s[it] != s[it - 1] }

    private fun placed(pn: HubPane, to: HubPlace?): Int {
        pn.track.count(pn.map!!.count, to?.row ?: pn.track.first)
        if (to != null) pn.track.at(to.q)
        return pn.track.q
    }

    @Test
    fun aNewGenerationKeepsTheAnchorRowWhenTheAnchorSurvives() = runBlocking {
        val f = fake(FakeSet.Main)
        val (m, v) = loaded(f, HUB_ARTISTS)
        val gone = f.library.roots.value.last().uri
        val total = v.page(Listing.Artists, 0, 0).total
        val artists = v.page(Listing.Artists, 0, total).rows
        f.library.removeRoot(gone)
        val v2 = f.library.view()
        assertTrue(v2.generation > v.generation)
        val old = (total / 2 until total).first { v2.indexOf(Listing.Artists, artists[it].kind, artists[it].id) != null }
        val r = artists[old]
        val first = dividedRow(v.sections(Listing.Artists), old)
        m.show(v, HUB_ARTISTS, first, first + WINDOW_ROWS)
        assertEquals(r.id, m.pane.row(m.pane.map!!.indexAt(first))?.id)
        m.panes[HUB_ARTISTS].setFocus(first, 0, 0L, false)
        val to = m.migrate(v2, HUB_ARTISTS, PPU)?.row
        val now = requireNotNull(v2.indexOf(Listing.Artists, r.kind, r.id))
        assertEquals(dividedRow(v2.sections(Listing.Artists), now), to)
        assertEquals(v2.generation, m.panes[HUB_ARTISTS].gen)
    }

    @Test
    fun aNewGenerationWhoseFocusedRowIsGoneKeepsTheScrollAndClampsTheFocus() = runBlocking {
        val keep = "a gone key keeps the scroll and clamps the focus (funeOS player/ui/list.cpp ListView::reset_model :102-104, v0.4.5)"
        val f = fake(FakeSet.Main)
        val (m, v) = loaded(f, HUB_SONGS)
        val pn = m.pane
        val total = v.page(Listing.Songs, 0, 0).total
        val songs = v.page(Listing.Songs, 0, total).rows
        val sections = v.sections(Listing.Songs)
        f.library.removeRoot(f.library.roots.value.last().uri)
        val v2 = f.library.view()
        val left = v2.page(Listing.Songs, 0, 0).total
        assertTrue(left < total)
        val now = v2.sections(Listing.Songs)
        val old = (0 until left).first { sections[it].toInt() in PQRS && dividedRow(sections, it) != dividedRow(now, it) && v2.indexOf(Listing.Songs, songs[it].kind, songs[it].id) == null }
        val r = dividedRow(sections, old)
        m.show(v, HUB_SONGS, r, r + WINDOW_ROWS)
        assertEquals(songs[old].id, pn.row(pn.map!!.indexAt(r))?.id)
        pn.track.resize(PITCH, VIEW)
        pn.track.count(pn.map!!.count, 0)
        pn.setFocus(r, 0, 0L, false)
        pn.track.at(pn.track.topOf(r) - PITCH / 3)
        val q = pn.track.q
        val clamp = pn.track.topOf(dividedRow(now, old)) + q - pn.track.topOf(r)
        val end = pn.track.topOf(hubMap(now).count) - VIEW
        assertTrue("premise: the keep and the old index's row place the list apart in the new scroll range", q != clamp && q in 0..end && clamp in 0..end)
        val to = m.migrate(v2, HUB_SONGS, PPU)
        assertEquals("$keep: the list stays where it was", q, placed(pn, to))
        assertEquals(keep, HubPlace(r, q), to)
        assertEquals(keep, r, pn.focus.row)
        assertEquals(null, pn.pending)

        val scheduler = TestCoroutineScheduler()
        val g = testFake(FakeSet.Main, scheduler)
        val (fm, fv) = loaded(g, HUB_FOLDERS)
        val fp = fm.pane
        val roots = fp.map!!
        val root = requireNotNull(fp.row(roots.indexAt((0 until roots.count).first { fp.row(roots.indexAt(it))?.kind == Kind.Folder })))
        fm.enter(root.id, root.title)
        fm.load(fv, HUB_FOLDERS)
        val map = fp.map!!
        val fr = (2 until map.count - 1).first { fp.row(map.indexAt(it)) != null && fp.row(map.indexAt(it - 1)) != null && map.isLetter(it + 1) }
        val i = map.indexAt(fr)
        val folder = requireNotNull(fp.row(i))
        val albums = fv.page(Listing.Albums, 0, fv.page(Listing.Albums, 0, 0).total).rows
        g.dropAtRescan(albums.first { it.title == folder.title }.id)
        fp.track.resize(PITCH, VIEW)
        fp.track.count(map.count, 0)
        assertTrue("premise: the folder list runs past the view", fp.track.max > 0)
        fp.setFocus(fr, 0, 0L, false)
        fp.track.at(fp.track.topOf(fr) - PITCH / 3)
        val fq = fp.track.q
        g.library.rescan()
        scheduler.advanceUntilIdle()
        val nv = g.library.view()
        val listing = Listing.Folder(root.id)
        val rows = nv.page(listing, 0, nv.page(listing, 0, 0).total).rows
        val after = hubMap(nv.sections(listing), 1, listOf(LABEL_CELL))
        val fclamp = fp.track.topOf(after.rowOfIndex(i)) + fq - fp.track.topOf(fr)
        val fend = fp.track.topOf(after.count) - VIEW
        assertTrue("premise: the folder is gone", rows.none { it.id == folder.id })
        assertTrue("premise: the keep and the old index's row place the list apart in the new scroll range", fq != fclamp && fq in 0..fend && fclamp in 0..fend)
        val fto = fm.migrate(nv, HUB_FOLDERS, PPU)
        assertEquals("$keep: the list stays where it was", fq, placed(fp, fto))
        assertEquals(keep, HubPlace(fr, fq), fto)
        assertEquals(keep, fr, fp.focus.row)
        assertEquals(null, fp.pending)

        val es = TestCoroutineScheduler()
        val e = testFake(FakeSet.Main, es)
        val (em, _) = loaded(e, HUB_SONGS)
        val ep = em.pane
        val emap = ep.map!!
        val er = emap.count - 1
        em.show(e.library.view(), HUB_SONGS, er - WINDOW_ROWS, er)
        ep.track.resize(PITCH, VIEW)
        ep.track.count(emap.count, 0)
        ep.setFocus(er, 0, 0L, false)
        ep.track.toRow(er)
        val uris = e.library.roots.value.map { it.uri }
        for (u in uris) e.library.removeRoot(u)
        placed(ep, em.migrate(e.library.view(), HUB_SONGS, PPU))
        assertEquals("premise: the pane is empty", 0, ep.map!!.count)
        e.library.addRoot(uris.first())
        es.advanceUntilIdle()
        val back = em.migrate(e.library.view(), HUB_SONGS, PPU)
        assertTrue("premise: the pane fills again", ep.map!!.count > 0)
        assertEquals("the refilled list shows its top", 0, placed(ep, back))
        assertEquals("with the focus at the top, set when the pane emptied (funeOS player/ui/list.cpp ListView::clamp_focus :66-68, v0.4.5)", 0 to 0, ep.focus.row to ep.col)
        assertEquals("and in view", ep.focus.row, focusAfterScroll(ep.focus.row, ep.track))
    }

    @Test
    fun aNewGenerationOnAnUnindexedSongsPaneKeepsTheOldIndexClampedToTheNewTotal() = runBlocking {
        val f = fake(FakeSet.Main)
        val (m, v) = loaded(f, HUB_SONGS)
        val total = v.page(Listing.Songs, 0, 0).total
        val songs = v.page(Listing.Songs, 0, total).rows
        val sections = v.sections(Listing.Songs)
        f.library.removeRoot(f.library.roots.value.last().uri)
        val v2 = f.library.view()
        val left = v2.page(Listing.Songs, 0, 0).total
        assertTrue("premise: the root change drops songs", left < total)
        val now = v2.sections(Listing.Songs)
        val old = (0 until left).first { sections[it].toInt() in PQRS && dividedRow(sections, it) != dividedRow(now, it) && v2.indexOf(Listing.Songs, songs[it].kind, songs[it].id) != null }
        val r = dividedRow(sections, old)
        m.show(v, HUB_SONGS, r, r + WINDOW_ROWS)
        val pn = m.pane
        pn.track.resize(PITCH, VIEW)
        pn.track.count(pn.map!!.count, 0)
        pn.setFocus(r, 0, 0L, false)
        pn.track.at(pn.track.topOf(r) - PITCH / 3)
        val q = pn.track.q
        val d = q - pn.track.topOf(r)
        val s = dividedRow(now, old)
        val end = pn.track.topOf(hubMap(now).count) - VIEW
        assertTrue("premise: the old index's row moves and both places sit in the new scroll range", s != r && q in 0..end && pn.track.topOf(s) + d in 0..end)
        val to = m.migrate(blind(v2), HUB_SONGS, PPU, caps = LibraryCaps(unindexed = setOf(Listing.Songs::class)))
        assertEquals("the list lands on the old index's row", pn.track.topOf(s) + d, placed(pn, to))
        assertEquals(HubPlace(s, pn.track.topOf(s) + d), to)
    }

    @Test
    fun aNewGenerationOnTheFoldersPaneFindsTheMovedRowWithNoIndexOf() = runBlocking {
        val scheduler = TestCoroutineScheduler()
        val f = testFake(FakeSet.Main, scheduler)
        val g = f.library.generation.value
        f.library.addRoot(EXTRA_ROOT)
        scheduler.advanceUntilIdle()
        assertTrue(f.library.generation.value > g)
        val (m, _) = loaded(f, HUB_FOLDERS)
        val old = requireNotNull(m.pane.whole)
        assertEquals(3, old.size)
        val kept = old[1]
        val first = m.pane.map!!.rowOfIndex(1)
        m.pane.setFocus(first, 0, 0L, false)
        f.library.removeRoot(f.library.roots.value.first().uri)
        val to = m.migrate(blind(f.library.view()), HUB_FOLDERS, PPU)?.row
        assertEquals(0, requireNotNull(m.pane.whole).indexOfFirst { it.id == kept.id })
        assertEquals(m.pane.map!!.rowOfIndex(0), to)
    }

    @Test
    fun aNewGenerationKeepsTheAlbumsGridOnItsTopRowUnderItsFocusedLetterTile() = runBlocking {
        val scheduler = TestCoroutineScheduler()
        val f = testFake(FakeSet.Main, scheduler)
        val (m, v) = loaded(f, HUB_ALBUMS)
        val pn = m.pane
        pn.track.resize(PITCH, VIEW)
        pn.track.count(pn.map!!.count, 0)
        assertTrue("premise: the grid opens on a letter tile", pn.map!!.isLetter(0, 0))
        assertEquals("premise: the focus on it", 0 to 0, pn.focus.row to pn.col)
        f.library.rescan()
        scheduler.advanceUntilIdle()
        assertTrue("premise: a new generation", f.library.generation.value > v.generation)
        val place = m.migrate(f.library.view(), HUB_ALBUMS, PPU)
        assertEquals("the grid stays at the top", 0, placed(pn, place))
        assertEquals("the grid keeps its top row (funeOS player/ui/list.cpp ListView::reset_model :92-112, player/ui/hub.cpp Hub::build :696, v0.4.5)", HubPlace(0, 0), place)
        assertEquals("the focus stays on the letter tile", 0 to 0, pn.focus.row to pn.col)
    }

    @Test
    fun aNewGenerationKeepsALetterOrLeadRowAtTheTopOfAListPane() = runBlocking {
        for (pivot in listOf(HUB_ARTISTS, HUB_SONGS, HUB_PLAYLISTS, HUB_FOLDERS)) {
            val scheduler = TestCoroutineScheduler()
            val f = testFake(FakeSet.Main, scheduler)
            val (m, v) = loaded(f, pivot)
            val pn = m.pane
            if (pivot == HUB_FOLDERS) {
                val map = pn.map!!
                val row = (0 until map.count).first { pn.row(map.indexAt(it))?.kind == Kind.Folder }
                val folder = pn.row(map.indexAt(row))!!
                m.enter(folder.id, folder.title)
                m.load(v, HUB_FOLDERS)
            }
            val lead = pivot == HUB_PLAYLISTS || pivot == HUB_FOLDERS
            pn.track.resize(PITCH, if (lead) 2 * PITCH else VIEW)
            pn.track.count(pn.map!!.count, 0)
            when (pivot) {
                HUB_PLAYLISTS -> assertEquals("premise: pivot $pivot opens on NOW PLAYING", NOW_CELL, pn.cell(0, 0))
                HUB_FOLDERS -> assertEquals("premise: pivot $pivot opens on the folder label", LABEL_CELL, pn.cell(0, 0))
                else -> assertTrue("premise: pivot $pivot opens on a letter row", pn.map!!.isLetter(0))
            }
            if (lead) assertTrue("premise: pivot $pivot runs past the view", pn.track.max > 0)
            assertEquals("premise: pivot $pivot focused at the top", 0 to 0, pn.focus.row to pn.col)
            assertEquals("premise: pivot $pivot at the top", 0, pn.track.q)
            f.library.rescan()
            scheduler.advanceUntilIdle()
            assertTrue("premise: a new generation", f.library.generation.value > v.generation)
            val place = m.migrate(f.library.view(), pivot, PPU)
            assertEquals("pivot $pivot stays at the top", 0, placed(pn, place))
            val form = if (lead) "list.cpp ListView::reset_model :102-104" else "list.cpp ListView::reset_model :92-112, player/ui/hub.cpp Hub::build :696"
            assertEquals("pivot $pivot keeps its top row (funeOS player/ui/$form, v0.4.5)", HubPlace(0, 0), place)
            assertEquals("pivot $pivot keeps its focus", 0 to 0, pn.focus.row to pn.col)
        }
    }

    @Test
    fun aNewGenerationMovesTheFocusWithItsAlbumAndKeepsItsRowWhereItWas() = runBlocking {
        val f = fake(FakeSet.Main)
        val (m, _) = loaded(f, HUB_ALBUMS)
        val pn = m.pane
        val old = pn.map!!
        pn.track.resize(PITCH, VIEW)
        pn.track.count(old.count, 0)
        f.library.removeRoot(f.library.roots.value.last().uri)
        val v2 = f.library.view()
        val now = hubMap(v2.sections(Listing.Albums), GRID_COLS)
        val cells = (FOCUS_ROW until old.count).flatMap { r -> (0 until old.cells(r)).map { r to it } }
        val (r, c) = cells.first { (row, col) ->
            val at = pn.row(old.indexAt(row, col))?.let { v2.indexOf(Listing.Albums, it.kind, it.id) }
            at != null && (now.rowOfIndex(at) != row || now.colOfIndex(at) != col) && now.colOfIndex(at) != 0
        }
        val album = requireNotNull(pn.row(old.indexAt(r, c)))
        val n = requireNotNull(v2.indexOf(Listing.Albums, album.kind, album.id))
        val r2 = now.rowOfIndex(n)
        pn.setFocus(r, c, 0L, false)
        pn.track.at(pn.track.topOf(r - 1) + PITCH / 3)
        val d = pn.track.q - pn.track.topOf(r)
        assertEquals("premise: the focused row sits two thirds of a row below the view top", -2 * PITCH / 3, d)
        val end = pn.track.topOf(now.count) - VIEW
        assertTrue("premise: the album's new row and the old top sit in the new scroll range", pn.track.topOf(r2) + d in 0..end && pn.track.q in 0..end)
        val place = m.migrate(v2, HUB_ALBUMS, PPU)
        assertEquals("the focus moves with its album (funeOS player/ui/list.cpp ListView::reset_model :92-112, v0.4.5)", r2 to now.colOfIndex(n), pn.focus.row to pn.col)
        assertEquals("the list keeps the album's row where it was", pn.track.topOf(r2) + d, placed(pn, place))
        assertEquals("the album's row keeps its place on the screen", HubPlace(r2, pn.track.topOf(r2) + d), place)
    }

    @Test
    fun aNewGenerationMovesTheFocusWithItsLetterTileAndKeepsTheScrollWhenItsSectionGoes() = runBlocking {
        val f = fake(FakeSet.Main)
        val (m, _) = loaded(f, HUB_ALBUMS)
        val pn = m.pane
        val old = pn.map!!
        pn.track.resize(PITCH, VIEW)
        pn.track.count(old.count, 0)
        f.library.removeRoot(f.library.roots.value.last().uri)
        val v2 = f.library.view()
        val now = hubMap(v2.sections(Listing.Albums), GRID_COLS)
        val moved = (0 until Section.count).first { old.has(it) && old.rowOf(it) > 0 && now.has(it) && (now.rowOf(it) != old.rowOf(it) || now.colOf(it) != old.colOf(it)) && now.colOf(it) != 0 }
        val r = old.rowOf(moved)
        pn.setFocus(r, old.colOf(moved), 0L, false)
        pn.track.at(pn.track.topOf(r) - PITCH / 3)
        val d = pn.track.q - pn.track.topOf(r)
        assertEquals("premise: the letter tile's row sits a third of a row below the view top", -PITCH / 3, d)
        val to = now.rowOf(moved)
        val end = pn.track.topOf(now.count) - VIEW
        assertTrue("premise: the letter tile's new row and the old top sit in the new scroll range", pn.track.topOf(to) + d in 0..end && pn.track.q in 0..end)
        val place = m.migrate(v2, HUB_ALBUMS, PPU)
        assertEquals("the focus moves with its letter tile (funeOS player/ui/hub.cpp Hub::build :696, kLetterKey :23, v0.4.5)", to to now.colOf(moved), pn.focus.row to pn.col)
        assertEquals("the list keeps the letter tile's row where it was", pn.track.topOf(to) + d, placed(pn, place))
        assertEquals("the letter tile's row keeps its place on the screen", HubPlace(to, pn.track.topOf(to) + d), place)

        val scheduler = TestCoroutineScheduler()
        val g = testFake(FakeSet.Main, scheduler)
        val (gm, gv) = loaded(g, HUB_ALBUMS)
        val gp = gm.pane
        val map = gp.map!!
        gp.track.resize(PITCH, VIEW)
        gp.track.count(map.count, 0)
        val total = gv.page(Listing.Albums, 0, 0).total
        val albums = gv.page(Listing.Albums, 0, total).rows
        val sections = gv.sections(Listing.Albums)
        val gone = (0 until Section.count).filter { map.has(it) && map.rowOf(it) > 0 }.minBy { l -> sections.count { it.toInt() == l } }
        for (i in albums.indices) if (sections[i].toInt() == gone) g.dropAtRescan(albums[i].id)
        val gr = map.rowOf(gone)
        gp.setFocus(gr, map.colOf(gone), 0L, false)
        gp.track.at(gp.track.topOf(gr) - PITCH / 3)
        val q = gp.track.q
        g.library.rescan()
        scheduler.advanceUntilIdle()
        val nv = g.library.view()
        assertFalse("premise: the section is gone", hubMap(nv.sections(Listing.Albums), GRID_COLS).has(gone))
        val kept = gm.migrate(nv, HUB_ALBUMS, PPU)
        val last = gp.map!!.count - 1
        assertEquals("a gone section leaves the list where it was", q, placed(gp, kept))
        assertEquals("a gone section keeps the scroll and clamps the focus (funeOS player/ui/list.cpp ListView::reset_model :102-104, v0.4.5)", HubPlace(min(gr, last), q), kept)
        assertEquals(min(gr, last), gp.focus.row)
    }

    @Test
    fun aBusyMigrationTakesTheClampedStandInAtTheFocusedRowsOffset() = runBlocking {
        val f = fake(FakeSet.Main)
        val (m, v) = loaded(f, HUB_SONGS)
        val pn = m.pane
        val total = v.page(Listing.Songs, 0, 0).total
        val songs = v.page(Listing.Songs, 0, total).rows
        val sections = v.sections(Listing.Songs)
        f.library.removeRoot(f.library.roots.value.last().uri)
        val v2 = f.library.view()
        val left = v2.page(Listing.Songs, 0, 0).total
        val now = v2.sections(Listing.Songs)
        val old = (0 until left).first { sections[it].toInt() in PQRS && dividedRow(sections, it) != dividedRow(now, it) && v2.indexOf(Listing.Songs, songs[it].kind, songs[it].id) != null }
        val r = dividedRow(sections, old)
        m.show(v, HUB_SONGS, r, r + WINDOW_ROWS)
        pn.track.resize(PITCH, VIEW)
        pn.track.count(pn.map!!.count, 0)
        pn.setFocus(r, 0, 0L, false)
        pn.track.at(pn.track.topOf(r) - PITCH / 3)
        val q = pn.track.q
        val d = q - pn.track.topOf(r)
        assertTrue("premise: the focused row sits off the view top", d != 0)
        val s = dividedRow(now, old)
        val end = pn.track.topOf(hubMap(now).count) - VIEW
        assertTrue("premise: the stand-in sits on another row and both places sit in the new scroll range", s != r && q in 0..end && pn.track.topOf(s) + d in 0..end)
        val busy = object : LibraryView by v2 {
            override suspend fun indexOf(listing: Listing, kind: Kind, id: Long): Int? = throw Busy()
        }
        val place = m.migrate(busy, HUB_SONGS, PPU)
        assertEquals("the list lands the stand-in at the focused row's offset", pn.track.topOf(s) + d, placed(pn, place))
        assertEquals("the stand-in takes the focused row's place", HubPlace(s, pn.track.topOf(s) + d), place)
        assertEquals("the focus goes to the stand-in", s to 0, pn.focus.row to pn.col)
        assertEquals("the anchor keeps the song and its row's offset", Anchor(Kind.Song, songs[old].id, d / PPU, old), pn.pending)

        val e = fake(FakeSet.DemoNoPlaylists)
        val one = TrackSet.Ids(listOf(e.library.view().page(Listing.Songs, 0, 1).rows.single().id))
        repeat(MADE_LISTS) { e.playlists.create(one) }
        val (lm, lv) = loaded(e, HUB_PLAYLISTS)
        val lp = lm.pane
        lp.track.resize(PITCH, 2 * PITCH)
        lp.track.count(lp.map!!.count, 0)
        assertTrue("premise: the lists run past the view", lp.track.max > 0)
        lp.setFocus(2, 0, 0L, false)
        lp.track.toRow(2)
        assertTrue("premise: row 2 holds a loaded list", lp.row(lp.cell(2, 0)) != null)
        for (l in lv.page(Listing.Playlists, 0, MADE_LISTS).rows) e.playlists.delete(l.id)
        val lq = lp.track.q
        val emptied = object : LibraryView by e.library.view() {
            override suspend fun indexOf(listing: Listing, kind: Kind, id: Long): Int? = throw Busy()
        }
        val lto = lm.migrate(emptied, HUB_PLAYLISTS, PPU)
        assertEquals("a stand-in with no row clamps the focus to FAVORITES", 1, lp.focus.row)
        assertEquals("a stand-in with no row keeps the scroll and clamps the focus (funeOS player/ui/list.cpp ListView::reset_model :102-104, v0.4.5)", HubPlace(1, lq), lto)
    }

    @Test
    fun aNewGenerationOnAScrolledListRereadsOnlyItsLastShownRows() = runBlocking {
        val scheduler = TestCoroutineScheduler()
        val f = testFake(FakeSet.Demo, scheduler)
        val (m, v) = loaded(f, HUB_SONGS)
        val pn = m.pane
        for (row in WINDOW_ROWS..FAR_ROW step WINDOW_ROWS) m.show(v, HUB_SONGS, row, row + WINDOW_ROWS)
        assertEquals("premise: the scrolled window still starts at row 0", 0, requireNotNull(pn.paging.window).offset)
        val map = pn.map!!
        val letter = (FAR_ROW downTo 0).first { map.isLetter(it) }
        pn.track.resize(PITCH, VIEW)
        pn.track.count(map.count, 0)
        pn.track.at(pn.track.topOf(letter) - PITCH / 3)
        pn.setFocus(letter, 0, 0L, false)
        f.library.rescan()
        scheduler.advanceUntilIdle()
        val nv = f.library.view()
        m.migrate(nv, HUB_SONGS, PPU)
        val w = requireNotNull(pn.paging.window)
        assertEquals("premise: the window is read at the new generation", nv.generation, w.generation)
        assertTrue("a pane whose focus holds no item rereads only the rows it last asked for, not every row it showed", w.offset > 0)
    }

    @Test
    fun aRegridKeepsTheFocusOnItsAlbum() = runBlocking {
        val (m, _) = loaded(fake(FakeSet.Main), HUB_ALBUMS)
        val pn = m.pane
        val old = pn.map!!
        val (r, c) = (FOCUS_ROW until old.count).flatMap { row -> (0 until old.cells(row)).map { row to it } }.first { (row, col) -> old.indexAt(row, col) >= 0 }
        val i = old.indexAt(r, c)
        pn.setFocus(r, c, 0L, false)
        m.regrid(GRID_COLS + 1)
        val map = pn.map!!
        assertTrue("premise: the album changes cell", map.rowOfIndex(i) != r || map.colOfIndex(i) != c)
        assertEquals("the focus stays on its album when the grid takes another column count", i, pn.cell(pn.focus.row, pn.col))
    }

    @Test
    fun aPlayFromAPaneOfAnExpiredGenerationIsDropped() = runBlocking {
        var now = 0L
        val f = testFake(FakeSet.Main) { now }
        val src = MusicSource(f.library, f.player, f.quickplay, f.favorites, f.playlists, f.lyrics)
        val (m, v) = loaded(f, HUB_SONGS)
        val act = m.act(HUB_SONGS, PICKED, 0, false) as HubAct.Play
        f.library.removeRoot(f.library.roots.value.last().uri)
        assertTrue(f.library.generation.value > v.generation)
        now += LEASE_MS * NANOS_PER_MS
        assertTrue(runCatching { m.play(act, src) }.exceptionOrNull() is Expired)
        assertEquals(null, f.player.state.value.track)
    }

    @Test
    fun aWindowAtThePaneGenerationReadsThatSnapshot() = runBlocking {
        val f = fake(FakeSet.Main)
        val (m, v) = loaded(f, HUB_SONGS)
        val total = v.page(Listing.Songs, 0, 0).total
        f.library.removeRoot(f.library.roots.value.last().uri)
        assertTrue(f.library.view().page(Listing.Songs, 0, 0).total < total)
        val far = m.pane.map!!.count - WINDOW_ROWS
        m.show(f.library.view(m.pane.gen), HUB_SONGS, far, far + WINDOW_ROWS)
        val w = requireNotNull(m.pane.paging.window)
        assertEquals(v.generation, w.generation)
        assertEquals(total, w.total)
    }

    @Test
    fun pnGenIsSetWithTheMap() = runBlocking {
        val f = fake()
        for (p in listOf(HUB_ALBUMS, HUB_SONGS, HUB_PLAYLISTS, HUB_FOLDERS)) {
            val m = HubModel(0L).also { it.select(p) }
            assertEquals(-1L, m.pane.gen)
            val v = f.library.view()
            m.load(v, p)
            assertTrue(m.pane.map != null)
            assertEquals(v.generation, m.pane.gen)
        }
    }

    @Test
    fun thumbStripsReadAtMostTwiceTheSlots() = runBlocking {
        val f = fake()
        val (m, v) = loaded(f, HUB_ARTISTS)
        val asked = ArrayList<Int>()
        val counted = object : LibraryView by v {
            override suspend fun page(listing: Listing, offset: Int, count: Int): Page {
                if (listing is Listing.ArtistAlbums) asked += count
                return v.page(listing, offset, count)
            }
        }
        m.thumbs(counted, HUB_ARTISTS, 0, WINDOW_ROWS, MOST)
        assertTrue(asked.isNotEmpty())
        assertTrue(asked.all { it == MOST })
        assertTrue(m.pane.thumbs.values.all { it.size <= MOST })
    }

    @Test
    fun aScanWithNoReadyGenerationShowsTheScanLine() {
        val m = HubModel(0L)
        m.generation = 0L
        m.scanning = true
        m.found = FOUND
        m.songs = SONGS_BEFORE
        assertEquals("scanning $FOUND songs", hubLine(HUB_ALBUMS, m.scanning, m.found, m.songs, 0, m.generation))
        assertEquals("", hubLine(HUB_ALBUMS, m.scanning, m.found, m.songs, 0, 1L))
    }

    @Test
    fun noLineBeforeTheFirstReadyGenerationWithNoScan() {
        val m = HubModel(0L)
        m.generation = 0L
        assertEquals(-1, m.songs)
        for (p in 0 until HUB_COUNT) assertEquals("", hubLine(p, false, 0, m.songs, m.panes[p].map?.count ?: 0, m.generation))
    }

    @Test
    fun aTapScrollsItsRowIntoTheView() {
        assertEquals(0, hubScrollInto(0, PITCH, 0, VIEW))
        assertEquals(0, hubScrollInto(0, PITCH, PITCH, VIEW))
        assertEquals(PITCH * 2, hubScrollInto(PITCH * 2, PITCH, PITCH * 3, VIEW))
        assertEquals(PITCH * 8 - VIEW, hubScrollInto(PITCH * 7, PITCH, 0, VIEW))
        assertEquals(PITCH, hubScrollInto(PITCH * 2, PITCH, PITCH, VIEW))
        assertEquals(Section.count, m0().avail().size)
    }

    private fun m0() = HubModel(0L)

    private fun item(m: HubModel, p: Int, kind: Kind? = null): Int {
        val pn = m.panes[p]
        val map = checkNotNull(pn.map)
        return (0 until map.count).first { r ->
            val v = pn.cell(r, 0)
            v >= 0 && v != NO_CELL && letterOf(v) < 0 && (kind == null || pn.row(v)?.kind == kind)
        }
    }

    @Test
    fun eachPivotGivesItsSheetTargetAndDividersAndTheScanLineGiveNone() {
        val f = fake()
        val (artists, _) = loaded(f, HUB_ARTISTS)
        val ar = item(artists, HUB_ARTISTS)
        val at = checkNotNull(artists.target(HUB_ARTISTS, ar, 0))
        assertEquals(SheetKind.Artist, at.kind)
        assertEquals(Kind.Artist, at.pin)
        assertTrue(at.listing is Listing.ArtistTracks)
        val dividers = (0 until checkNotNull(artists.pane.map).count).filter { letterOf(artists.pane.cell(it, 0)) >= 0 }
        assertTrue(dividers.isNotEmpty())
        assertEquals(null, artists.target(HUB_ARTISTS, dividers.first(), 0))
        val (albums, _) = loaded(f, HUB_ALBUMS)
        val cell = (0 until checkNotNull(albums.pane.map).count).firstNotNullOf { r -> (0 until GRID_COLS).firstOrNull { c -> albums.pane.cell(r, c).let { it >= 0 && it != NO_CELL && letterOf(it) < 0 } }?.let { r to it } }
        assertEquals(SheetKind.Album, albums.target(HUB_ALBUMS, cell.first, cell.second)?.kind)
        val (songs, _) = loaded(f, HUB_SONGS)
        val sr = item(songs, HUB_SONGS)
        val st = checkNotNull(songs.target(HUB_SONGS, sr, 0))
        assertEquals(SheetKind.Song, st.kind)
        assertEquals(songs.pane.cell(sr, 0), st.start)
        assertEquals(Listing.Songs, st.listing)
        val (genres, _) = loaded(f, HUB_GENRES)
        assertEquals(SheetKind.Genre, genres.target(HUB_GENRES, item(genres, HUB_GENRES), 0)?.kind)
        val (lists, _) = loaded(f, HUB_PLAYLISTS)
        assertEquals(null, lists.target(HUB_PLAYLISTS, 0, 0))
        val fav = checkNotNull(lists.target(HUB_PLAYLISTS, 1, 0))
        assertEquals(SheetKind.Favorites, fav.kind)
        assertEquals(lists.pane.favorites, fav.songs)
        val (folders, fv) = loaded(f, HUB_FOLDERS)
        val fr = item(folders, HUB_FOLDERS, Kind.Folder)
        val ft = checkNotNull(folders.target(HUB_FOLDERS, fr, 0))
        assertEquals(SheetKind.Folder, ft.kind)
        var row = checkNotNull(folders.pane.row(folders.pane.cell(fr, 0)))
        while (true) {
            folders.enter(row.id, row.title)
            runBlocking { folders.load(fv, HUB_FOLDERS) }
            val rows = checkNotNull(folders.pane.whole)
            if (rows.any { it.kind == Kind.Song }) break
            row = rows.first { it.kind == Kind.Folder }
        }
        assertEquals(null, folders.target(HUB_FOLDERS, 0, 0))
        val song = checkNotNull(folders.target(HUB_FOLDERS, item(folders, HUB_FOLDERS, Kind.Song), 0))
        assertEquals(SheetKind.Song, song.kind)
        assertEquals(Listing.FolderTracks(row.id), song.listing)
        songs.scanning = true
        songs.songs = 0
        songs.generation = 1L
        assertEquals(null, songs.target(HUB_SONGS, sr, 0))
    }

    private fun relisted(m: HubModel, f: Fake) = runBlocking {
        val r = f.playlists.revision.value to f.favorites.revision.value
        m.revisions = r
        val pn = m.panes[HUB_PLAYLISTS]
        m.revised(r.first, r.second)
        if (pn.gen < 0) {
            val v = f.library.view()
            m.migrate(v, HUB_PLAYLISTS, PPU)
            m.show(v, HUB_PLAYLISTS, 0, WINDOW_ROWS)
        }
    }

    @Test
    fun aDeletedPlaylistLeavesThePlaylistsPaneAtItsNextLoad() {
        val f = fake(FakeSet.Main)
        runBlocking {
            val song = TrackSet.Ids(listOf(f.library.view().page(Listing.Songs, 0, 1).rows.single().id))
            f.playlists.create(song)
            f.playlists.create(song)
        }
        val (m, _) = loaded(f, HUB_PLAYLISTS)
        m.revisions = f.playlists.revision.value to f.favorites.revision.value
        runBlocking { m.load(f.library.view(), HUB_PLAYLISTS) }
        m.revisions.let { assertEquals(it.first, m.panes[HUB_PLAYLISTS].lists) }
        val before = checkNotNull(m.pane.map).count
        assertEquals("premise: the focus on NOW PLAYING", NOW_CELL, m.pane.cell(m.pane.focus.row, m.pane.col))
        val lists = runBlocking { f.library.view().page(Listing.Playlists, 0, 10).rows }
        assertEquals(5, lists.size)
        runBlocking { f.playlists.delete(lists[3].id) }
        relisted(m, f)
        val map = checkNotNull(m.pane.map)
        assertEquals(before - 1, map.count)
        val last = runBlocking { f.library.view().page(Listing.Playlists, 0, 10).rows.last() }
        assertEquals(last.id, m.pane.row(m.pane.cell(map.count - 1, 0))?.id)
    }

    @Test
    fun theFavoritesRowFollowsTheHeart() {
        val f = fake(FakeSet.Main)
        runBlocking {
            for (r in f.library.view().page(Listing.Favorites, 0, 100).rows) f.favorites.toggle(r.id)
        }
        val (m, _) = loaded(f, HUB_PLAYLISTS)
        relisted(m, f)
        val open = "empty favorites open their page (funeOS player/ui/app.cpp App::hub_select :7707, :7710-7711, v0.4.5)"
        assertEquals(open, HubAct.OpenList(m.target(HUB_PLAYLISTS, 1, 0)!!), m.act(HUB_PLAYLISTS, 1, 0, false))
        val song = runBlocking { f.library.view().page(Listing.Songs, 0, 1).rows.single() }
        runBlocking { f.favorites.toggle(song.id) }
        relisted(m, f)
        assertEquals(1, m.panes[HUB_PLAYLISTS].favorites)
        assertEquals(HubAct.Play(Listing.Favorites, -1), m.act(HUB_PLAYLISTS, 1, 0, false))
        runBlocking { f.favorites.toggle(song.id) }
        relisted(m, f)
        assertEquals(open, HubAct.OpenList(m.target(HUB_PLAYLISTS, 1, 0)!!), m.act(HUB_PLAYLISTS, 1, 0, false))
    }

    @Test
    fun aHubIsReadyOnceItsPaneHoldsItsFirstShownRow() = runBlocking {
        val f = fake()
        val v = f.library.view()
        val m = HubModel(0L)
        m.select(HUB_SONGS)
        assertFalse(m.ready)
        m.load(v, HUB_SONGS)
        assertFalse(m.ready)
        m.show(v, HUB_SONGS, 0, WINDOW_ROWS)
        assertTrue(m.ready)
        val pn = m.pane
        val count = pn.map!!.count
        pn.track.resize(PITCH, VIEW)
        pn.track.count(count, 0)
        pn.track.at(FAR_ROW * PITCH)
        assertEquals(FAR_ROW, pn.track.first)
        assertFalse(m.ready)
        m.show(v, HUB_SONGS, FAR_ROW, FAR_ROW + WINDOW_ROWS)
        assertTrue(m.ready)
        val e = HubModel(0L)
        e.select(HUB_SONGS)
        val ev = fake(FakeSet.Empty).library.view()
        assertFalse(e.ready)
        e.load(ev, HUB_SONGS)
        assertEquals(0, e.pane.map!!.count)
        assertTrue(e.ready)
    }

    @Test
    fun aPressOnARowScrolledOutOfTheListKeepsNoFrame() {
        val (m, _) = songsOn(page(R1_W, R1_H))
        val pn = m.pane
        pn.press.down(pn.item(0, 0), PRESS_AT)
        pn.track.at(pn.track.topOf(FAR_ROW))
        assertTrue("premise: the press still moves", pn.press.stale(PRESS_AT + PRESS_STEP))
        assertFalse(m.animating(PRESS_AT + PRESS_STEP))
        pn.track.at(0)
        assertTrue(m.animating(PRESS_AT + PRESS_STEP))
    }

    private fun songsOn(s: Scale): Pair<HubModel, LibraryView> {
        val (m, v) = loaded(fake(), HUB_SONGS)
        val pn = m.pane
        pn.track.resize(HubGeo(s).spec(HUB_SONGS))
        pn.track.count(pn.map!!.count, 0)
        pn.ppu = s.ppu
        return m to v
    }

    @Test
    fun onlyTheSongsPaneTakesThe16Dot16Pitch() {
        val g = HubGeo(page(R1_W, R1_H))
        for (p in 0 until HUB_COUNT) assertEquals("pivot $p", p != HUB_SONGS, g.spec(p).whole)
        assertTrue("FOLDERS settles on its whole px pitch", g.spec(HUB_FOLDERS).whole)
    }

    @Test
    fun anR1SongsTapTakesTheRowOfThe16Dot16Pitch() {
        val (m, _) = songsOn(page(R1_W, R1_H))
        val t = m.pane.track
        assertEquals(1, t.tapRow(R1_ROW1_LAST))
        assertEquals(2, t.tapRow(R1_ROW1_LAST + 1))
    }

    @Test
    fun anAnchorAtA16Dot16OffsetRestoresItsPlace() = runBlocking {
        val s = page(R1_W, R1_H)
        val (m, v) = songsOn(s)
        val t = m.pane.track
        t.at(ANCHOR_Q)
        m.show(v, HUB_SONGS, t.drawFirst, t.rowAt(ANCHOR_Q + t.view - 1))
        val a = requireNotNull(m.anchorAt(HUB_SONGS, t, s.ppu))
        val i = requireNotNull(v.indexOf(Listing.Songs, a.kind, a.id))
        assertEquals(i, a.index)
        val row = m.pane.map!!.rowOfIndex(i)
        assertEquals(ANCHOR_Q, t.topOf(row) + px(a.off, s.ppu))
    }

    @Test
    fun aRestoreOnAnUnindexedPaneTakesTheSavedIndexClampedToTheTotal() = runBlocking {
        val f = fake()
        val caps = LibraryCaps(unindexed = setOf(Listing.Songs::class))
        val total = f.library.view().page(Listing.Songs, 0, 0).total
        assertTrue("premise: the songs pane holds FAR_ROW", FAR_ROW < total)
        for ((saved, want) in listOf(FAR_ROW to FAR_ROW, total + FAR_ROW to total - 1, -1 to null)) {
            val (m, v) = loaded(f, HUB_SONGS)
            m.anchor = Anchor(Kind.Song, -1, 0f, saved)
            assertEquals("$saved", want?.let { m.pane.map!!.rowOfIndex(it) }, m.restoreRow(blind(v), HUB_SONGS, caps))
        }
    }

    @Test
    fun aBusyRestoreTakesTheSavedIndexThenTheAnchorWhenAskedAgain() = runBlocking {
        val (m, v) = loaded(fake(), HUB_SONGS)
        val song = v.page(Listing.Songs, FAR_ROW, 1).rows.single()
        var asks = 0
        val once = object : LibraryView by v {
            override suspend fun indexOf(listing: Listing, kind: Kind, id: Long): Int? = if (++asks == 1) throw Busy() else v.indexOf(listing, kind, id)
        }
        val a = Anchor(Kind.Song, song.id, 0f, SAVED_INDEX)
        m.anchor = a
        val map = m.pane.map!!
        assertEquals(map.rowOfIndex(SAVED_INDEX), m.restoreRow(once, HUB_SONGS))
        assertEquals("the restore focuses the row it restores (funeOS player/ui/detail.cpp AlbumPage::restore :1155-1163, v0.4.5)", map.rowOfIndex(SAVED_INDEX), m.pane.focus.row)
        assertEquals(a, m.pane.pending)
        m.hold(HUB_SONGS)
        assertEquals(map.rowOfIndex(FAR_ROW), m.retry(once, HUB_SONGS))
        assertEquals(2, asks)
    }

    @Test
    fun aBusyIndexEveryTimeKeepsTheClampedRowAndAsksOncePerRetry() = runBlocking {
        val (m, v) = loaded(fake(), HUB_SONGS)
        var asks = 0
        val busy = object : LibraryView by v {
            override suspend fun indexOf(listing: Listing, kind: Kind, id: Long): Int? {
                asks++
                throw Busy()
            }
        }
        val first = m.pane.map!!.rowOfIndex(SAVED_INDEX)
        m.pane.setFocus(first, 0, 0L, false)
        assertEquals(first, m.migrate(busy, HUB_SONGS, PPU)?.row)
        m.hold(HUB_SONGS)
        assertEquals(1, asks)
        val a = requireNotNull(m.pane.pending)
        assertEquals(v.page(Listing.Songs, SAVED_INDEX, 1).rows.single().id, a.id)
        repeat(MOST) { n ->
            assertEquals(null, m.retry(busy, HUB_SONGS))
            assertEquals(n + 2, asks)
            assertEquals(a, m.pane.pending)
        }
    }

    @Test
    fun aNewGenerationDropsTheBusyAnchor() = runBlocking {
        val (m, v) = loaded(fake(), HUB_SONGS)
        var asks = 0
        val busy = object : LibraryView by v {
            override suspend fun indexOf(listing: Listing, kind: Kind, id: Long): Int? {
                asks++
                throw Busy()
            }
        }
        m.pane.setFocus(m.pane.map!!.rowOfIndex(SAVED_INDEX), 0, 0L, false)
        m.migrate(busy, HUB_SONGS, PPU)
        m.hold(HUB_SONGS)
        assertTrue(m.pane.pending != null)
        val next = object : LibraryView by v {
            override val generation: Long = v.generation + 1

            override suspend fun indexOf(listing: Listing, kind: Kind, id: Long): Int? {
                asks++
                return v.indexOf(listing, kind, id)
            }
        }
        assertEquals(null, m.retry(next, HUB_SONGS))
        assertEquals(1, asks)
        assertEquals(null, m.pane.pending)
    }

    @Test
    fun aRetryAnsweringNullDropsTheAnchor() = runBlocking {
        val (m, v) = loaded(fake(), HUB_SONGS)
        var asks = 0
        val gone = object : LibraryView by v {
            override suspend fun indexOf(listing: Listing, kind: Kind, id: Long): Int? {
                if (++asks == 1) throw Busy()
                return null
            }
        }
        m.pane.setFocus(m.pane.map!!.rowOfIndex(SAVED_INDEX), 0, 0L, false)
        m.migrate(gone, HUB_SONGS, PPU)
        m.hold(HUB_SONGS)
        assertTrue(m.pane.pending != null)
        assertEquals(null, m.retry(gone, HUB_SONGS))
        assertEquals(2, asks)
        assertEquals(null, m.pane.pending)
    }

    @Test
    fun aRetryWhoseAnchorChangedDuringTheAskPlacesNothing() = runBlocking {
        val (m, v) = loaded(fake(), HUB_SONGS)
        var asks = 0
        val other = Anchor(Kind.Song, -1, 0f, 0)
        val swap = object : LibraryView by v {
            override suspend fun indexOf(listing: Listing, kind: Kind, id: Long): Int? {
                if (++asks == 1) throw Busy()
                m.pane.pending = other
                return v.indexOf(listing, kind, id)
            }
        }
        m.pane.setFocus(m.pane.map!!.rowOfIndex(SAVED_INDEX), 0, 0L, false)
        m.migrate(swap, HUB_SONGS, PPU)
        m.hold(HUB_SONGS)
        assertEquals(null, m.retry(swap, HUB_SONGS))
        assertEquals(2, asks)
        assertEquals(other, m.pane.pending)
    }

    @Test
    fun aScanCountChangeIsNoLibraryChange() {
        val state = LibraryState()
        assertEquals(LibraryMark(state, ScanProgress(true, 1, false)), LibraryMark(state, ScanProgress(true, FOUND, false)))
        assertTrue(LibraryMark(state, ScanProgress(true, 1, false)) != LibraryMark(state, ScanProgress(false, 1, false)))
        assertTrue(LibraryMark(state, ScanProgress(false, 1, false)) != LibraryMark(state, ScanProgress(false, 1, true)))
        assertTrue(LibraryMark(state, ScanProgress(false, 1, false)) != LibraryMark(LibraryState(Card.Held), ScanProgress(false, 1, false)))
    }

    @Test
    fun aSongsPaneOnThe16Dot16PitchIsReadyOnceItsWindowHoldsTheRowAtItsOffset() = runBlocking {
        val v = fake().library.view()
        val m = HubModel(0L)
        m.select(HUB_SONGS)
        m.load(v, HUB_SONGS)
        val t = m.pane.track
        t.resize(HubGeo(page(R1_W, R1_H)).spec(HUB_SONGS))
        t.count(m.pane.map!!.count, 0)
        t.at(t.topOf(FAR_ROW))
        assertEquals(FAR_ROW, t.first)
        assertFalse(m.ready)
        m.show(v, HUB_SONGS, FAR_ROW, FAR_ROW + WINDOW_ROWS)
        assertTrue(m.ready)
    }

    @Test
    fun afterAScrollOnThe16Dot16PitchTheFocusTakesTheFirstWholeRow() {
        val (m, _) = songsOn(page(R1_W, R1_H))
        val pn = m.pane
        pn.setFocus(0, 0, 0L, false)
        pn.track.at(pn.track.topOf(FAR_ROW))
        pn.afterScroll(PRESS_AT)
        assertEquals(FAR_ROW, pn.focus.row)
    }

    @Test
    fun aSongsTrackKeepsIts16Dot16PitchThroughARescaleAndBack() {
        val a105 = page(A105_W, A105_H)
        val r1 = page(R1_W, R1_H)
        val t = RowTrack(1, 0)
        t.resize(HubGeo(a105).spec(HUB_SONGS))
        t.rescale(a105.ppu, r1.ppu, HubGeo(r1).spec(HUB_SONGS))
        assertEquals(fx(SONG_U), t.pitch64)
        assertFalse(t.whole)
        t.rescale(r1.ppu, a105.ppu, HubGeo(a105).spec(HUB_SONGS))
        assertEquals(fx(SONG_U), t.pitch64)
        assertFalse(t.whole)
    }

    @Test
    fun aFolderUpOnItsRowSpecSettlesOnTheTrackTops() = runBlocking {
        val g = HubGeo(page(R1_W, R1_H))
        val (m, v) = loaded(fake(), HUB_FOLDERS)
        val pn = m.pane
        val t = pn.track
        t.resize(g.spec(HUB_FOLDERS))
        assertTrue("premise: FOLDERS keeps a whole px track", t.whole)
        val pitch = g.pitch(HUB_FOLDERS)
        fun base(): Int {
            val map = pn.map!!
            t.count(map.count, 0)
            return (0 until map.count).first { it >= FOLDER_ROW && pn.row(map.indexAt(it))?.kind == Kind.Folder }
        }
        suspend fun into(row: Int, q: Int) {
            val f = pn.row(pn.map!!.indexAt(row))!!
            pn.setFocus(row, 0, 0L, false)
            t.at(q)
            m.enter(f.id, f.title)
            m.load(v, HUB_FOLDERS)
            t.count(pn.map!!.count, 0)
            val lead = m.settleFolder(t.view, pitch, 0L)
            assertEquals(1, pn.focus.row)
            assertEquals(maxOf(0, t.topOf(2) - t.view), lead)
            assertTrue(m.up())
            m.load(v, HUB_FOLDERS)
        }
        val row = base()
        assertEquals(row * pitch, t.topOf(row))
        val shown = t.topOf(row) - pitch
        into(row, shown)
        assertEquals(row, base())
        assertEquals("the kept offset holds the row whole", shown, m.settleFolder(t.view, pitch, 0L))
        assertEquals(row, pn.focus.row)
        t.at(shown)
        assertTrue(t.topOf(row) >= t.q && t.topOf(row + 1) <= t.q + t.view)
        into(row, 0)
        base()
        assertEquals("the least scroll that shows the row", t.topOf(row + 1) - t.view, m.settleFolder(t.view, pitch, 0L))
        assertEquals(row, pn.focus.row)
    }

    @Test
    fun aJumpAimOnTheSongsPaneEndsAtItsDividerTopLessTheRest() {
        val s = page(R1_W, R1_H)
        val (m, _) = songsOn(s)
        val map = m.pane.map!!
        val t = m.pane.track
        val section = (0 until Section.count).first { map.has(it) && map.rowOf(it) >= JUMP_ROW }
        val row = map.rowOf(section)
        hubJumpScroll(m, section, 0L)
        val want = (t.topOf(row) - px(Tok.motion_jumpScrollRest, s.ppu)).coerceIn(0, t.max)
        assertTrue("aim ${m.aim}, want $want", abs(m.aim - want) <= 1)
    }

    companion object {
        private const val PRESS_AT = 10_000L
        private const val R1_ROW1_LAST = 212f
        private const val ANCHOR_Q = 1000
        private const val SONG_U = 53.2f
        private const val JUMP_ROW = 100
        private const val PRESS_STEP = 10L
        private const val SDK = 35
        private const val LEASE_MS = 60_000L
        private const val DRAG_U = 30f
        private const val PPU = 3f
        private const val T0 = 1_000L
        private const val OUT_MS = 100L
        private const val MS_PER_S = 1000f
        private const val GRID_COLS = 3
        private const val WINDOW_ROWS = 20
        private const val V1_W = 240
        private const val V1_H = 320
        private const val R1_W = 480
        private const val R1_H = 800
        private const val A105_W = 720
        private const val A105_H = 1280
        private const val PEN = 64
        private const val SECTION_B = 2
        private const val FOCUS_ROW = 5
        private const val PICKED = 3
        private const val VIEW = 920
        private const val PITCH = 120
        private const val NANOS_PER_MS = 1_000_000L
        private const val MOST = 3
        private const val FOUND = 12
        private const val SONGS_BEFORE = 30
        private const val FAR_ROW = 800
        private const val SAVED_INDEX = 3
        private const val EXTRA_ROOT = "content://com.android.externalstorage.documents/tree/primary%3AExtra"
        private const val FOLDER_ROW = 20
        private const val MADE_LISTS = 3
        private val PQRS = Section.key("p").letter..Section.key("s").letter
    }
}
