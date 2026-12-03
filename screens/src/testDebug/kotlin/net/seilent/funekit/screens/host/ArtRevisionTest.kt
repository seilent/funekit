package net.seilent.funekit.screens.host

import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import net.seilent.funekit.Dpi
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Row
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.kit.art.Art
import net.seilent.funekit.kit.art.ArtKey
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.stack.Phase
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.HUB_ALBUMS
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.albcol.AlbumColGeo
import net.seilent.funekit.screens.music.albcol.AlbumColModel
import net.seilent.funekit.screens.music.album.AlbumGeo
import net.seilent.funekit.screens.music.album.AlbumModel
import net.seilent.funekit.screens.music.artist.ARTIST_ALBUMS
import net.seilent.funekit.screens.music.artist.ArtistGeo
import net.seilent.funekit.screens.music.artist.ArtistModel
import net.seilent.funekit.screens.music.hub.HUB_ARTISTS
import net.seilent.funekit.screens.music.hub.HubGeo
import net.seilent.funekit.screens.music.hub.HubModel
import net.seilent.funekit.screens.music.hub.cellAt
import net.seilent.funekit.screens.music.hub.hubShown
import net.seilent.funekit.screens.music.hub.letterOf
import net.seilent.funekit.screens.music.testFake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.io.ByteArrayOutputStream
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class ArtRevisionTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val a105 = Window(720, 1280, 35, none, none, none, none, none, Dpi(406.4f, 406.4f, 360, 720, 1280, 1, 720, 1280))
    private val page = scale(a105, Nav.None, Surface.Page)
    private lateinit var app: TestApp
    private val stack get() = app.stack

    private val scheduler = TestCoroutineScheduler()
    private val fake = testFake(FakeSet.Demo, scheduler)
    private val gate = RefGate(emptyMap(), png())
    private val music = MusicSource(gate.library(fake.library), fake.player, fake.quickplay, fake.favorites, fake.playlists, fake.lyrics)

    private fun png(): ByteArray {
        val b = Bitmap.createBitmap(PNG_SIDE, PNG_SIDE, Bitmap.Config.ARGB_8888)
        b.eraseColor(Color.BLUE)
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun clearArt() {
        val art = Art.get(RuntimeEnvironment.getApplication())
        for (k in art.keys()) art.remove(k)
    }

    private fun launcher() {
        app = TestApp(page, page, music, StillLevel) { SystemClock.uptimeMillis() }
        app.compose(rule, root = true)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        settle()
    }

    private fun apply() = rule.runOnUiThread { Snapshot.sendApplyNotifications() }

    private fun sync() {
        if (rule.mainClock.currentTime < SystemClock.uptimeMillis()) rule.mainClock.advanceTimeBy(SystemClock.uptimeMillis() - rule.mainClock.currentTime)
        val d = rule.mainClock.currentTime - SystemClock.uptimeMillis()
        if (d > 0) ShadowSystemClock.advanceBy(Duration.ofMillis(d))
    }

    private fun frame() {
        apply()
        rule.mainClock.advanceTimeByFrame()
        sync()
    }

    private fun until(what: String, ok: () -> Boolean) {
        var n = 0
        while (!ok()) {
            frame()
            assertTrue(what, ++n < MAX_FRAMES)
        }
    }

    private fun untilLoaded(what: String, ok: () -> Boolean) {
        rule.waitUntil(what, WAIT_MS) {
            frame()
            rule.runOnUiThread { ok() }
        }
    }

    private fun settle() {
        apply()
        rule.mainClock.advanceTimeBy(SETTLE, ignoreFrameDuration = true)
        apply()
        rule.mainClock.advanceTimeByFrame()
        sync()
    }

    private fun open(to: MusicPage, head: Row? = null): Long {
        val screen = TestScreen.Music(MusicEntry(stack.entry(), to, head = head))
        rule.runOnUiThread {
            stack.push(screen, MoveKind.T2)
            Snapshot.sendApplyNotifications()
        }
        until("premise: the page lands") { stack.phase == Phase.Rest && stack.top == screen }
        return screen.entry
    }

    private fun albums(): List<Row> = runBlocking {
        val v = fake.library.view()
        v.page(Listing.Albums, 0, v.page(Listing.Albums, 0, 0).total).rows
    }

    private fun headRow(): Row = albums().first { it.art != null }

    private fun artistRow(artist: String, album: String): Pair<Long, Row> = runBlocking {
        val v = fake.library.view()
        val a = v.page(Listing.Artists, 0, v.page(Listing.Artists, 0, 0).total).rows.first { it.title == artist }
        val l = Listing.ArtistAlbums(a.id)
        a.id to v.page(l, 0, v.page(l, 0, 0).total).rows.first { it.title == album }
    }

    private fun refusedOnce(ref: ArtRef, side: Int, loaded: () -> Boolean) {
        untilLoaded("premise: the page's last walk waits on the refused key") { loaded() && gate.waiting(ref, side) == 1 }
        settle()
        untilLoaded("premise: the page's last walk still waits on the refused key") { loaded() && gate.waiting(ref, side) == 1 }
        val n = gate.refusals(ref, side)
        gate.release(ref, side)
        untilLoaded("premise: the key is refused") { gate.refusals(ref, side) > n }
    }

    private fun gap(ref: ArtRef, side: Int, answered: () -> Boolean) {
        val n = gate.asks(ref, side).size
        repeat(GAP_SETTLES) { settle() }
        assertFalse("premise: no answer lands with no step", rule.runOnUiThread { answered() })
        assertEquals("premise: no ask with no step", n, gate.asks(ref, side).size)
    }

    private fun HubModel.tiles(geo: HubGeo): List<ArtRef>? {
        val map = panes[HUB_ALBUMS].map ?: return null
        val rows = hubShown(this, geo, HUB_ALBUMS) ?: return null
        val cells = rows.flatMap { r -> (0 until map.cells(r)).map { cellAt(r, it) } }
        if (cells.any { it == null }) return null
        return cells.mapNotNull { it?.ref }
    }

    private fun HubModel.stored(geo: HubGeo, side: Int, but: ArtRef? = null): Boolean =
        tiles(geo)?.all { it == but || ArtKey.Cover(it, side) in art } == true

    private fun HubModel.thumbsRead(geo: HubGeo): Boolean {
        val pn = panes[HUB_ARTISTS]
        val map = pn.map ?: return false
        val t = pn.track
        return (t.drawFirst..minOf(map.count - 1, t.rowAt(t.q + geo.view - 1))).all { r ->
            val c = pn.cell(r, 0)
            letterOf(c) >= 0 || pn.row(c)?.id?.let { it in pn.thumbs } == true
        }
    }

    @Test
    fun aGridTileRefusedDrawsAtTheNextArtStepAndNoOtherTileIsAskedAgain() {
        clearArt()
        val albums = albums()
        launcher()
        val m = app.models[open(MusicPage.Hub)] as HubModel
        val geo = HubGeo(page)
        val side = geo.grid.tile
        val pn = m.panes[HUB_ALBUMS]
        untilLoaded("premise: the first window's tiles load") { m.stored(geo, side) }
        var refused: ArtRef? = null
        rule.runOnUiThread {
            m.lists[HUB_ALBUMS].toRow(checkNotNull(hubShown(m, geo, HUB_ALBUMS)).last + 1)
            val last = checkNotNull(hubShown(m, geo, HUB_ALBUMS)).last
            val cells = (0 until checkNotNull(pn.map).cells(last)).map { pn.cell(last, it) }
            refused = cells.lastOrNull { albums.getOrNull(it)?.art != null }?.let { albums[it].art }
            refused?.let {
                gate.refuse(it, side)
                gate.hold(it, side)
            }
            Snapshot.sendApplyNotifications()
        }
        val ref = checkNotNull(refused) { "premise: the new walk's last row holds a tile with a ref" }
        val k = ArtKey.Cover(ref, side)
        refusedOnce(ref, side) { m.stored(geo, side, but = ref) }
        gate.lift(ref, side)
        gap(ref, side) { k in m.art }
        clearArt()
        val before = gate.counts()
        val asked = gate.asks(ref, side).size
        gate.step()
        untilLoaded("R draws at the step") { m.art[k] != null }
        assertEquals("R is asked once more", asked + 1, gate.asks(ref, side).size)
        assertEquals("no other key is asked again", 0, gate.counts().count { (key, n) -> key != (ref to side) && n != (before[key] ?: 0) })
    }

    @Test
    fun anArtistStripThumbRefusedDrawsAtTheNextArtStep() {
        clearArt()
        val ref = runBlocking {
            val v = fake.library.view()
            v.page(Listing.Artists, 0, PICK).rows.firstNotNullOf { a -> v.page(Listing.ArtistAlbums(a.id), 0, 1).rows.firstOrNull()?.art }
        }
        val geo = HubGeo(page)
        val side = geo.thumb
        gate.refuse(ref, side)
        gate.hold(ref, side)
        launcher()
        val m = app.models[open(MusicPage.Hub)] as HubModel
        rule.runOnUiThread {
            m.select(HUB_ARTISTS)
            Snapshot.sendApplyNotifications()
        }
        val k = ArtKey.Cover(ref, side)
        refusedOnce(ref, side) { m.pivot == HUB_ARTISTS && m.thumbsRead(geo) }
        gate.lift(ref, side)
        gap(ref, side) { k in m.art }
        val asked = gate.asks(ref, side).size
        gate.step()
        untilLoaded("the strip thumb draws at the step") { m.art[k] != null }
        assertEquals("the strip thumb is asked once more", asked + 1, gate.asks(ref, side).size)
    }

    @Test
    fun anAlbumHeadRefusedAtTheGridSizeDrawsAtTheNextArtStepAndItsLargeLoadIsAskedOnce() {
        clearArt()
        val head = headRow()
        val ref = checkNotNull(head.art)
        val geo = AlbumGeo(page)
        gate.refuse(ref, geo.grid)
        gate.hold(ref, geo.grid)
        launcher()
        val m = app.models[open(MusicPage.Album(head.id), head)] as AlbumModel
        val large = ArtKey.Cover(ref, geo.large)
        val grid = ArtKey.Cover(ref, geo.grid)
        refusedOnce(ref, geo.grid) { m.loads > 0 && large in m.art }
        gate.lift(ref, geo.grid)
        gap(ref, geo.grid) { grid in m.art }
        clearArt()
        val big = gate.asks(ref, geo.large).size
        val asked = gate.asks(ref, geo.grid).size
        gate.step()
        untilLoaded("the grid load draws at the step") { m.art[grid] != null }
        assertNotNull("the large load stays stored", m.art[large])
        assertEquals("the grid load is asked once more", asked + 1, gate.asks(ref, geo.grid).size)
        assertEquals("the large load is not asked again", 0, gate.asks(ref, geo.large).size - big)
    }

    @Test
    fun anArtistAlbumRowRefusedDrawsAtTheNextArtStep() {
        clearArt()
        val (id, row) = artistRow(PICTURE_ARTIST, PICTURE_ALBUM)
        val ref = checkNotNull(row.art)
        val side = ArtistGeo(page).side
        gate.refuse(ref, side)
        gate.hold(ref, side)
        launcher()
        val m = app.models[open(MusicPage.Artist(id))] as ArtistModel
        val k = ArtKey.Cover(ref, side)
        refusedOnce(ref, side) { m.pivot == ARTIST_ALBUMS && m.geo != null && m.albumRow(row.id) >= 0 }
        gate.lift(ref, side)
        gap(ref, side) { k in m.art }
        val asked = gate.asks(ref, side).size
        gate.step()
        untilLoaded("the row draws at the step") { m.art[k] != null }
        assertEquals("the row is asked once more", asked + 1, gate.asks(ref, side).size)
    }

    @Test
    fun anAlbumColumnTileRefusedDrawsAtTheNextArtStep() {
        clearArt()
        val (letter, ref) = runBlocking {
            val v = fake.library.view()
            v.sections(Listing.Albums).first().toInt() to v.page(Listing.Albums, 0, PICK).rows.firstNotNullOf { it.art }
        }
        val side = AlbumColGeo(page).side
        gate.refuse(ref, side)
        gate.hold(ref, side)
        launcher()
        val m = app.models[open(MusicPage.AlbumCol(letter))] as AlbumColModel
        val k = ArtKey.Cover(ref, side)
        refusedOnce(ref, side) { m.ready && (0 until m.count).any { m.row(it)?.art == ref } }
        gate.lift(ref, side)
        gap(ref, side) { k in m.art }
        val asked = gate.asks(ref, side).size
        gate.step()
        untilLoaded("the tile draws at the step") { m.art[k] != null }
        assertEquals("the tile is asked once more", asked + 1, gate.asks(ref, side).size)
    }

    @Test
    fun aRefusedRowThatAnswersNoPictureIsBoxedAtTheNextArtStep() {
        clearArt()
        val (id, row) = artistRow(PICTURE_ARTIST, PICTURE_ALBUM)
        val ref = checkNotNull(row.art)
        val side = ArtistGeo(page).side
        gate.refuse(ref, side)
        gate.hold(ref, side)
        launcher()
        val m = app.models[open(MusicPage.Artist(id))] as ArtistModel
        refusedOnce(ref, side) { m.pivot == ARTIST_ALBUMS && m.geo != null && m.albumRow(row.id) >= 0 }
        gate.none(ref, side)
        gate.lift(ref, side)
        gap(ref, side) { ArtKey.Cover(ref, side) in m.art }
        gate.step()
        untilLoaded("the row is boxed at the step") { m.boxed(ref, side) == true }
    }

    @Test
    fun aStepDuringAHeadWalkHeldOnItsGridLoadKeepsThatLoadAndWalksAgainAtItsEnd() {
        clearArt()
        val head = headRow()
        val ref = checkNotNull(head.art)
        val geo = AlbumGeo(page)
        gate.refuse(ref, geo.large)
        gate.hold(ref, geo.grid)
        launcher()
        val m = app.models[open(MusicPage.Album(head.id), head)] as AlbumModel
        untilLoaded("premise: the walk is refused at the large load and waits in the grid load") {
            gate.asks(ref, geo.large).size == 1 && gate.waiting(ref, geo.grid) == 1
        }
        gate.step()
        var n = 0
        while (gate.asks(ref, geo.grid).size < 2 && n++ < STEP_SETTLES) settle()
        gate.lift(ref, geo.large)
        gate.release(ref, geo.grid)
        untilLoaded("premise: the grid load is stored") { ArtKey.Cover(ref, geo.grid) in m.art }
        assertEquals("the held grid load is asked once", 1, gate.asks(ref, geo.grid).size)
        untilLoaded("the large load draws after the grid load ends") { m.art[ArtKey.Cover(ref, geo.large)] != null }
    }

    @Test
    fun anAlbumHeadRefusedAtOneLoadDrawsAtThePagesNextLoad() {
        clearArt()
        val head = headRow()
        val ref = checkNotNull(head.art)
        val geo = AlbumGeo(page)
        gate.refuse(ref, geo.large)
        gate.hold(ref, geo.large)
        launcher()
        val m = app.models[open(MusicPage.Album(head.id), head)] as AlbumModel
        val k = ArtKey.Cover(ref, geo.large)
        refusedOnce(ref, geo.large) { m.loads > 0 }
        gate.lift(ref, geo.large)
        gap(ref, geo.large) { k in m.art }
        val was = fake.library.generation.value
        runBlocking { fake.library.rescan() }
        scheduler.advanceUntilIdle()
        val now = fake.library.generation.value
        assertTrue("premise: the rescan moves the generation", now > was)
        untilLoaded("the head draws at the page's next load") { m.art[k] != null }
        assertEquals("the head is asked at the new generation", now, gate.asks(ref, geo.large).last())
    }

    @Test
    fun anAlbumHeadAskedBeforeThePagesFirstLoadDrawsAtThatLoad() {
        clearArt()
        val head = headRow()
        val ref = checkNotNull(head.art)
        val geo = AlbumGeo(page)
        val tracks = Listing.AlbumTracks(head.id)
        gate.stale = { it != fake.library.generation.value }
        gate.holdPage(tracks)
        launcher()
        val m = app.models[open(MusicPage.Album(head.id), head)] as AlbumModel
        until("premise: the page is composed with its head and geometry") { m.head != null && m.geo != null }
        settle()
        gate.releasePage(tracks)
        val k = ArtKey.Cover(ref, geo.large)
        untilLoaded("the head draws at the page's first load") { m.art[k] != null }
        assertEquals("the head is asked once", 1, gate.asks(ref, geo.large).size)
        assertEquals("the head is asked at the page's generation", m.gen, gate.asks(ref, geo.large).single())
    }

    companion object {
        private const val SETTLE = 1000L
        private const val MAX_FRAMES = 200
        private const val WAIT_MS = 5_000L
        private const val GAP_SETTLES = 3
        private const val STEP_SETTLES = 5
        private const val PNG_SIDE = 64
        private const val PICK = 3
        private const val PICTURE_ARTIST = "Elara"
        private const val PICTURE_ALBUM = "Axioms"
    }
}
