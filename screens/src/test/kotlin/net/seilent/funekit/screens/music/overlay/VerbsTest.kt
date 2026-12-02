package net.seilent.funekit.screens.music.overlay

import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.Listing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VerbsTest {
    private fun queue(slot: Int, cur: Int = 2, size: Int = 6) = SheetTarget(SheetKind.Queue, "row", Listing.Queue, slot = slot, cur = cur, size = size)

    @Test
    fun aSongSheetShowsItsBuiltItemsInFuneOsOrder() {
        val t = SheetTarget(SheetKind.Song, "song", Listing.Songs, pin = Kind.Song, id = 3, from = SheetFrom.Hub)
        assertEquals(listOf(PLAY, PLAY_NEXT, ADD, ADD_TO_PLAYLIST, PIN, INFO, GO_TO_ALBUM), sheetItems(t, false))
        assertEquals(listOf(PLAY, PLAY_NEXT, ADD, ADD_TO_PLAYLIST, UNPIN_QP, INFO, GO_TO_ALBUM), sheetItems(t, true))
        assertEquals(listOf(PLAY, PLAY_NEXT, ADD, ADD_TO_PLAYLIST, PIN, INFO, GO_TO_ALBUM), sheetItems(t.copy(from = SheetFrom.History), false))
        assertTrue("delete" !in sheetItems(t, false))
    }

    @Test
    fun aSongSheetGoesToArtistAfterGoToAlbumWhenItHasAnArtistToGoTo() {
        val t = SheetTarget(SheetKind.Song, "s", Listing.Search("q", Kind.Song), track = 1L, pin = Kind.Song, id = 1L, from = SheetFrom.Search)
        for (f in SheetFrom.entries) {
            val want = listOfNotNull(PLAY, PLAY_NEXT, ADD, ADD_TO_PLAYLIST, PIN, INFO, GO_TO_ALBUM.takeIf { f != SheetFrom.Album }, GO_TO_ARTIST)
            assertEquals("from $f (funeOS player/ui/app.cpp App::sheet_target :16165-16170, v0.4.5)", want, sheetItems(t.copy(from = f), false, goArtist = true))
            assertFalse("from $f with no artist to go to", GO_TO_ARTIST in sheetItems(t.copy(from = f), false))
        }
        assertFalse(GO_TO_ARTIST in sheetItems(t.copy(kind = SheetKind.Album), false, goArtist = true))
    }

    @Test
    fun aSongSheetFromTheAlbumPageHasNoGoToAlbum() {
        val t = SheetTarget(SheetKind.Song, "song", Listing.AlbumTracks(2), pin = Kind.Song, id = 3, from = SheetFrom.Album)
        assertEquals(listOf(PLAY, PLAY_NEXT, ADD, ADD_TO_PLAYLIST, PIN, INFO), sheetItems(t, false))
    }

    @Test
    fun albumArtistGenreAndFolderSheetsFollowTheirTargets() {
        assertEquals(listOf(PLAY, PLAY_NEXT, ADD, SHUFFLE, ADD_TO_PLAYLIST, PIN), sheetItems(SheetTarget(SheetKind.Album, "a"), false))
        assertEquals(listOf(PLAY, PLAY_NEXT, ADD, SHUFFLE, ADD_TO_PLAYLIST, UNPIN_QP), sheetItems(SheetTarget(SheetKind.Artist, "a"), true))
        assertEquals(listOf(PLAY, PLAY_NEXT, ADD, SHUFFLE, ADD_TO_PLAYLIST), sheetItems(SheetTarget(SheetKind.Folder, "f"), false))
    }

    @Test
    fun aGenreSheetShuffles() {
        assertEquals(
            "play, play next, add to now playing, shuffle, add to playlist (funeOS player/ui/app.cpp App::sheet_target :16096-16106, v0.4.5)",
            listOf(PLAY, PLAY_NEXT, ADD, SHUFFLE, ADD_TO_PLAYLIST),
            sheetItems(SheetTarget(SheetKind.Genre, "g", Listing.GenreTracks(1)), false),
        )
    }

    @Test
    fun aHistoryAlbumSheetOpensItsAlbumAfterShuffle() {
        val album = SheetTarget(SheetKind.Album, "a", Listing.AlbumTracks(2), pin = Kind.Album, id = 2, from = SheetFrom.History)
        assertEquals(
            "open album follows shuffle on a history album (funeOS player/ui/app.cpp App::sheet_target :16156-16164, v0.4.5)",
            listOf(PLAY, PLAY_NEXT, ADD, SHUFFLE, OPEN_ALBUM, ADD_TO_PLAYLIST, PIN),
            sheetItems(album, false),
        )
        for (f in SheetFrom.entries - SheetFrom.History) assertFalse("an album from $f", OPEN_ALBUM in sheetItems(album.copy(from = f), false))
        assertFalse("a history artist", OPEN_ALBUM in sheetItems(album.copy(kind = SheetKind.Artist, pin = Kind.Artist), false))
        assertFalse("a history song", OPEN_ALBUM in sheetItems(album.copy(kind = SheetKind.Song, track = 2L, pin = Kind.Song), false))
        assertThrows("open album is a kit word", IllegalArgumentException::class.java) { sheetWords(album, false, false, listOf(SheetExtra(OPEN_ALBUM) { null })) }
    }

    @Test
    fun playlistSheetsPlayWithSongsOpenAndDeleteOnlyAWritableList() {
        val songs = listOf(PLAY, PLAY_NEXT, ADD, ADD_TO_PLAYLIST, SHUFFLE)
        assertEquals("(funeOS player/ui/app.cpp App::list_sheet :16375-16381, v0.4.5)", songs + OPEN_PLAYLIST, sheetItems(SheetTarget(SheetKind.Favorites, "favorites", songs = 3), false))
        assertEquals(songs + listOf(OPEN_PLAYLIST, DELETE_PLAYLIST), sheetItems(SheetTarget(SheetKind.Playlist, "p", songs = 2, writable = true), false))
        assertEquals(listOf(OPEN_PLAYLIST, DELETE_PLAYLIST), sheetItems(SheetTarget(SheetKind.Playlist, "p", writable = true), false))
        assertEquals(listOf(OPEN_PLAYLIST), sheetItems(SheetTarget(SheetKind.Playlist, "p"), false))
        assertEquals(listOf(OPEN_PLAYLIST), sheetItems(SheetTarget(SheetKind.Favorites, "favorites", writable = true), false))
    }

    @Test
    fun aWritablePlaylistListsRenameBeforeDeleteWhenItsSourceRenames() {
        val list = SheetTarget(SheetKind.Playlist, "p", songs = 2, writable = true)
        val songs = listOf(PLAY, PLAY_NEXT, ADD, ADD_TO_PLAYLIST, SHUFFLE)
        assertEquals(songs + listOf(OPEN_PLAYLIST, RENAME_PLAYLIST, DELETE_PLAYLIST), sheetItems(list, false, renames = true))
        assertEquals("a source with no rename lists none", songs + listOf(OPEN_PLAYLIST, DELETE_PLAYLIST), sheetItems(list, false))
        assertEquals("a list not writable takes no rename", listOf(OPEN_PLAYLIST), sheetItems(SheetTarget(SheetKind.Playlist, "p"), false, renames = true))
        assertEquals("favorites takes no rename", listOf(OPEN_PLAYLIST), sheetItems(SheetTarget(SheetKind.Favorites, "favorites", writable = true), false, renames = true))
        assertEquals(sheetItems(list, false, renames = true), sheetWords(list, false, false, emptyList(), renames = true))
        assertThrows("rename playlist is a kit word", IllegalArgumentException::class.java) { sheetWords(list, false, false, listOf(SheetExtra(RENAME_PLAYLIST) { null })) }
    }

    @Test
    fun anEntrySheetPlaysAddsAndPinsTheSongAndEditsOnlyAWritableList() {
        fun entry(slot: Int, writable: Boolean) = SheetTarget(SheetKind.Entry, "e", Listing.PlaylistTracks(1), 0L, slot, 5L, Kind.Song, 5L, slot = slot, size = 4, writable = writable)
        val verbs = listOf(PLAY, PLAY_NEXT, ADD, ADD_TO_PLAYLIST, PIN)
        val goes = listOf(INFO, GO_TO_ALBUM, GO_TO_ARTIST)
        val why = "(funeOS player/ui/app.cpp App::sheet_target :16066-16080, v0.4.5)"
        assertEquals(why, verbs + listOf(REMOVE, MOVE_DOWN) + goes, sheetItems(entry(0, true), false))
        assertEquals(verbs + listOf(REMOVE, MOVE_UP, MOVE_DOWN) + goes, sheetItems(entry(1, true), false))
        assertEquals(verbs + listOf(REMOVE, MOVE_UP) + goes, sheetItems(entry(3, true), false))
        assertEquals("a list that is not writable takes no edits", verbs + goes, sheetItems(entry(1, false), false))
        assertEquals("a pinned song unpins", listOf(PLAY, PLAY_NEXT, ADD, ADD_TO_PLAYLIST, UNPIN_QP) + goes, sheetItems(entry(1, false), true))
        assertEquals("no pin with Quickplay off", listOf(PLAY, PLAY_NEXT, ADD, ADD_TO_PLAYLIST) + goes, sheetItems(entry(1, false), false, pins = false))
        assertEquals("a song with no album takes no go to album", verbs + listOf(INFO, GO_TO_ARTIST), sheetItems(entry(1, false), false, goAlbum = false))
    }

    @Test
    fun theQuickplayTileSheetHasNoPlay() {
        assertEquals(listOf(UNPIN, PLAY_NEXT, ADD), sheetItems(SheetTarget(SheetKind.Tile, "t", pin = Kind.Album, id = 1), true))
        assertEquals(listOf(PIN, PLAY_NEXT, ADD), sheetItems(SheetTarget(SheetKind.Tile, "t", pin = Kind.Album, id = 1), false))
    }

    @Test
    fun queueRowsOfferPlayNextAwayFromTheCurrentSlotAndMovesInsideTheQueue() {
        assertEquals(listOf(REMOVE, MOVE_UP, MOVE_DOWN, INFO), sheetItems(queue(2), false))
        assertEquals(listOf(REMOVE, MOVE_UP, MOVE_DOWN, INFO), sheetItems(queue(3), false))
        assertEquals(listOf(REMOVE, PLAY_NEXT, MOVE_DOWN, INFO), sheetItems(queue(0), false))
        assertEquals(listOf(REMOVE, PLAY_NEXT, MOVE_UP, INFO), sheetItems(queue(5), false))
        assertEquals(listOf(REMOVE, PLAY_NEXT, MOVE_UP, MOVE_DOWN), sheetItems(queue(4).copy(library = false), false))
    }

    private val pickImage = SheetExtra("pick image") { null }

    @Test
    fun deleteIsTheLastKitWordOnSongAndAlbumSheetsAndTheExtrasFollow() {
        val song = SheetTarget(SheetKind.Song, "song", Listing.Songs, track = 3L, pin = Kind.Song, id = 3, from = SheetFrom.Hub)
        for (t in listOf(song, song.copy(from = SheetFrom.Album), song.copy(listing = Listing.Search("q", Kind.Song), from = SheetFrom.Search))) {
            assertEquals("from ${t.from}", sheetItems(t, false) + DELETE, sheetWords(t, false, true, emptyList()))
            assertEquals("from ${t.from}", sheetItems(t, true) + DELETE + "pick image", sheetWords(t, true, true, listOf(pickImage)))
            assertEquals("from ${t.from}, no delete", sheetItems(t, false), sheetWords(t, false, false, emptyList()))
        }
        val album = SheetTarget(SheetKind.Album, "album", Listing.AlbumTracks(2), pin = Kind.Album, id = 2, from = SheetFrom.Hub)
        assertEquals(listOf(PLAY, PLAY_NEXT, ADD, SHUFFLE, ADD_TO_PLAYLIST, PIN, DELETE), sheetWords(album, false, true, emptyList()))
        assertEquals(listOf(PLAY, PLAY_NEXT, ADD, SHUFFLE, ADD_TO_PLAYLIST, PIN, DELETE, "pick image"), sheetWords(album, false, true, listOf(pickImage)))
        assertEquals(listOf(PLAY, PLAY_NEXT, ADD, SHUFFLE, ADD_TO_PLAYLIST, PIN, "pick image"), sheetWords(album, false, false, listOf(pickImage)))
    }

    @Test
    fun noOtherSheetKindTakesDelete() {
        val targets = listOf(
            SheetTarget(SheetKind.Artist, "a"),
            SheetTarget(SheetKind.Genre, "g"),
            SheetTarget(SheetKind.Folder, "f"),
            SheetTarget(SheetKind.Playlist, "p", songs = 2, writable = true),
            SheetTarget(SheetKind.Favorites, "favorites", songs = 3),
            SheetTarget(SheetKind.Tile, "t", pin = Kind.Album, id = 1),
            queue(2),
            SheetTarget(SheetKind.Entry, "e", Listing.PlaylistTracks(1), slot = 1, size = 4, writable = true),
        )
        for (t in targets) assertEquals("${t.kind}", sheetItems(t, false), sheetWords(t, false, true, emptyList()))
    }

    @Test
    fun anExtraWordThatAnyKitSheetShowsIsRefused() {
        val artist = SheetTarget(SheetKind.Artist, "a")
        for (w in listOf(PLAY, DELETE, REMOVE)) {
            assertThrows("$w on an artist sheet", IllegalArgumentException::class.java) { sheetWords(artist, false, false, listOf(SheetExtra(w) { null })) }
        }
        val album = SheetTarget(SheetKind.Album, "album", pin = Kind.Album, id = 2)
        assertThrows(IllegalArgumentException::class.java) { sheetWords(album, false, true, listOf(SheetExtra(UNPIN_QP) { null })) }
        assertEquals(sheetItems(artist, false) + "pick image", sheetWords(artist, false, false, listOf(pickImage)))
    }
}
