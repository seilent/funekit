package net.seilent.funekit.screens.host

import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import kotlinx.coroutines.runBlocking
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.Kind as ApiKind
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Row
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.kit.stack.Phase
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.hub.FAVORITES
import net.seilent.funekit.screens.music.lists.favsTarget
import net.seilent.funekit.screens.music.lists.listTarget
import net.seilent.funekit.screens.music.overlay.ADD_TO_PLAYLIST
import net.seilent.funekit.screens.music.overlay.GO_TO_ARTIST
import net.seilent.funekit.screens.music.overlay.NEW_PLAYLIST
import net.seilent.funekit.screens.music.overlay.SheetFrom
import net.seilent.funekit.screens.music.overlay.SheetKind
import net.seilent.funekit.screens.music.overlay.SheetTarget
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class SheetVerbsHostTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val window = Window(W, H, SDK, none, none, none, none, none)
    private val page = scale(window, Nav.None, Surface.Page)
    private val np = scale(window, Nav.None, Surface.NowPlaying)
    private val fake = testFake(FakeSet.Demo)
    private val music = MusicSource(fake.library, fake.player, fake.quickplay, fake.favorites, fake.playlists, fake.lyrics)
    private lateinit var app: TestApp
    private val stack get() = app.stack

    private fun launch() {
        app = TestApp(page, np, music, StillLevel) { rule.mainClock.currentTime }
        app.compose(rule, false)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        frames(OPEN_FRAMES)
    }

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

    private fun rows(l: Listing): List<Row> = runBlocking {
        val v = fake.library.view()
        v.page(l, 0, v.page(l, 0, 0).total).rows
    }

    private fun gen(): Long = fake.library.generation.value

    private fun artist(name: String): Row = rows(Listing.Artists).first { it.title == name }

    private fun on(p: MusicPage) {
        rule.runOnIdle { stack.reset(listOf(TestScreen.Music(MusicEntry(stack.entry(), p)))) }
        frames(OPEN_FRAMES)
    }

    private fun top(): MusicPage? = rule.runOnIdle { (stack.top as? TestScreen.Music)?.music?.page }

    private fun sheet(t: SheetTarget) {
        assertTrue("premise: the sheet opens", rule.runOnIdle { app.host.openMusic(t) })
        frames(OPEN_FRAMES)
    }

    private fun pick(word: String) {
        rule.runOnIdle {
            val i = app.menu.items.indexOf(word)
            assertTrue("premise: $word is on ${app.menu.items}", i >= 0)
            if (app.menuHost.act(i)) stack.accept()
        }
        frames(OPEN_FRAMES)
    }

    private fun artistSong(artist: Row, title: String): SheetTarget {
        val r = rows(Listing.ArtistTracks(artist.id)).first { it.title == title }
        return SheetTarget(SheetKind.Song, r.title, Listing.ArtistTracks(artist.id), gen(), 0, r.id, ApiKind.Song, r.id, from = SheetFrom.Artist, pinned = false)
    }

    @Test
    fun aSongOnItsArtistsPageGoesOnlyToItsOtherArtist() {
        launch()
        val aster = artist(ASTER)
        val brook = artist(BROOK)
        on(MusicPage.Artist(aster.id))
        sheet(artistSong(aster, FROST))
        assertTrue("a song with another artist offers go to artist", GO_TO_ARTIST in rule.runOnIdle { app.menu.items })
        pick(GO_TO_ARTIST)
        until("the go pushes the other artist with no picker (funeOS player/ui/app.cpp App::go_targets :17926-17933, App::sheet_push :32266-32272, v0.4.5)") {
            stack.phase == Phase.Rest && stack.overlay == null && top() == MusicPage.Artist(brook.id)
        }
        val garnet = artist(GARNET)
        on(MusicPage.Artist(garnet.id))
        sheet(artistSong(garnet, VESSEL))
        assertFalse("a song of the open artist alone offers no go to artist", GO_TO_ARTIST in rule.runOnIdle { app.menu.items })
    }

    @Test
    fun thePickerLeavesOutTheSheetsOwnList() {
        launch()
        on(MusicPage.Hub)
        val lists = rows(Listing.Playlists)
        val drive = lists.first { it.title == DRIVE }
        sheet(listTarget(drive, gen(), SheetFrom.Hub))
        pick(ADD_TO_PLAYLIST)
        val others = lists.filter { it.writable && it.id != drive.id }.map { it.title }
        assertEquals(
            "the picker of a list's sheet leaves the list out (funeOS player/ui/app.cpp App::open_picker :18358-18371, v0.4.5)",
            listOf(NEW_PLAYLIST, FAVORITES) + others,
            rule.runOnIdle { app.menu.items },
        )
        rule.runOnIdle { stack.close() }
        frames(OPEN_FRAMES)
        val favs = rows(Listing.Favorites).size
        assertTrue("premise: the favorites hold songs", favs > 0)
        sheet(favsTarget(favs, gen(), SheetFrom.Hub))
        pick(ADD_TO_PLAYLIST)
        assertEquals("the picker of the favorites sheet leaves favorites out", listOf(NEW_PLAYLIST) + lists.filter { it.writable }.map { it.title }, rule.runOnIdle { app.menu.items })
    }

    companion object {
        private const val W = 720
        private const val H = 1280
        private const val SDK = 35
        private const val OPEN_FRAMES = 30
        private const val MAX_FRAMES = 400
        private const val ASTER = "Aster"
        private const val BROOK = "Brook"
        private const val FROST = "Early Frost"
        private const val GARNET = "Garnet"
        private const val VESSEL = "Vessel Two"
        private const val DRIVE = "Night Drive"
    }
}
