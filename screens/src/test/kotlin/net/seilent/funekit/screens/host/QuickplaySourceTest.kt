package net.seilent.funekit.screens.host

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Player
import net.seilent.funekit.api.Refused
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.kit.quickplay.QpItem
import net.seilent.funekit.kit.quickplay.QpKind
import net.seilent.funekit.screens.music.testFake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickplaySourceTest {
    private val f = testFake(FakeSet.Demo)
    private val src = ApiQuickplay(f.library, f.player, f.quickplay)

    private fun playFirst() = runBlocking { f.player.play(Listing.Songs, f.library.view().generation, 0, 0) }

    private suspend fun stalePinPlaysNothing(kind: QpKind) {
        val main = testFake(FakeSet.Main)
        val (gone, stay) = main.library.roots.value
        val v = main.library.view()
        fun tracks(id: Long): Listing = if (kind == QpKind.Artist) Listing.ArtistTracks(id) else Listing.AlbumTracks(id)
        main.player.play(Listing.FolderTracks(stay.id), v.generation, 0, 0)
        val kept = v.page(Listing.FolderTracks(stay.id), 0, Int.MAX_VALUE).rows.map { it.id }.toSet()
        val rows = v.page(if (kind == QpKind.Artist) Listing.Artists else Listing.Albums, 0, Int.MAX_VALUE).rows
        val pin = rows.first { r -> v.page(tracks(r.id), 0, Int.MAX_VALUE).rows.none { it.id in kept } }
        val item = QpItem(kind, pin.id, pin.title, pin.art)
        main.library.removeRoot(gone.uri)
        assertEquals("premise: the pin has no tracks at the generation the play reads", 0, main.library.view().page(tracks(pin.id), 0, 0).total)
        val was = main.player.state.value
        assertTrue("premise: a queue under the root that stays plays", was.playing && was.queueSize == kept.size)
        val played = ApiQuickplay(main.library, main.player, main.quickplay).play(item)
        val st = main.player.state.value
        assertEquals("the queue stays", was.queueSize, st.queueSize)
        assertEquals(was.index, st.index)
        assertEquals(was.track, st.track)
        assertEquals(was.origin, st.origin)
        assertFalse("nothing plays", played)
    }

    @Test
    fun aPausedPlayingTileReadsPausedAndATapResumesIt() {
        playFirst()
        runBlocking { f.player.pause() }
        val d = runBlocking { src.load(TILES) }
        assertNotNull("the playing tile is there", d.playing)
        assertTrue("a paused track reads paused", d.paused)
        runBlocking { src.resume() }
        assertTrue("the tap resumes the queue", f.player.state.value.playing)
        assertFalse("a playing track reads playing", runBlocking { src.load(TILES) }.paused)
    }

    @Test
    fun aResumeWithNothingQueuedOrAlreadyPlayingChangesNothing() {
        runBlocking { src.resume() }
        assertNull(f.player.state.value.track)
        assertFalse(f.player.state.value.playing)
        assertFalse("no playing tile reads paused", runBlocking { src.load(TILES) }.paused)
        playFirst()
        val track = f.player.state.value.track
        runBlocking { src.resume() }
        assertTrue(f.player.state.value.playing)
        assertTrue(track == f.player.state.value.track)
    }

    @Test
    fun aPauseAloneChangesTheQuickplayData() {
        playFirst()
        val v0 = runBlocking { src.changes.first() }
        runBlocking { f.player.pause() }
        val v1 = runBlocking { withTimeout(WAIT_MS) { src.changes.first { it != v0 } } }
        assertTrue(v1 != v0)
    }

    @Test
    fun everyKindButServiceHasItsQuickplayKind() {
        for (k in Kind.entries - Kind.Service) assertEquals(k, k.qp().api())
        assertTrue(runCatching { Kind.Service.qp() }.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun anArtistPinPlaysTheArtistsTracksByItsListing() = runBlocking {
        val main = testFake(FakeSet.Main)
        var idPlays = 0
        val player = object : Player by main.player {
            override suspend fun play(ids: List<Long>, index: Int, posMs: Long) {
                idPlays++
                if (ids.size > LINK_IDS) throw Refused()
                main.player.play(ids, index, posMs)
            }
        }
        val v = main.library.view()
        val a = v.page(Listing.Artists, 0, 1).rows.single()
        val tracks = v.page(Listing.ArtistTracks(a.id), 0, Int.MAX_VALUE).rows.map { it.id }
        assertTrue(ApiQuickplay(main.library, player, main.quickplay).play(QpItem(QpKind.Artist, a.id, a.title, a.art)))
        val st = main.player.state.value
        assertEquals("ids plays", 0, idPlays)
        assertEquals(Listing.ArtistTracks(a.id), st.origin)
        assertEquals(tracks, main.library.view().page(Listing.Queue, 0, Int.MAX_VALUE).rows.map { it.id })
        assertEquals(0, st.index)
    }

    @Test
    fun anArtistPinWithNoTracksPlaysNothingAndKeepsTheQueue() = runBlocking { stalePinPlaysNothing(QpKind.Artist) }

    @Test
    fun anAlbumPinWithNoTracksPlaysNothingAndKeepsTheQueue() = runBlocking { stalePinPlaysNothing(QpKind.Album) }

    companion object {
        private const val TILES = 8
        private const val WAIT_MS = 1_000L
        private const val LINK_IDS = 500
    }
}
