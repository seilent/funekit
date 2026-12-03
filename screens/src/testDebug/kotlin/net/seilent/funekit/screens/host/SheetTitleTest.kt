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
import net.seilent.funekit.kit.MenuForm
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.overlay.ADD_TO_PLAYLIST
import net.seilent.funekit.screens.music.overlay.DELETE
import net.seilent.funekit.screens.music.overlay.DeleteDone
import net.seilent.funekit.screens.music.overlay.ExtraSheet
import net.seilent.funekit.screens.music.overlay.GO_TO_ARTIST
import net.seilent.funekit.screens.music.overlay.INFO
import net.seilent.funekit.screens.music.overlay.SheetDelete
import net.seilent.funekit.screens.music.overlay.SheetExtra
import net.seilent.funekit.screens.music.overlay.SheetFrom
import net.seilent.funekit.screens.music.overlay.SheetKind
import net.seilent.funekit.screens.music.overlay.SheetTarget
import net.seilent.funekit.screens.music.testFake
import net.seilent.funekit.screens.settings.SettingSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class SheetTitleTest {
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

    private fun on(p: MusicPage) {
        rule.runOnIdle { stack.reset(listOf(TestScreen.Music(MusicEntry(stack.entry(), p)))) }
        frames(OPEN_FRAMES)
    }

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

    private fun mixed(): Boolean = rule.runOnIdle { app.menu.mixedTitle }

    private fun title(): String = rule.runOnIdle { app.menu.title }

    private fun close() {
        rule.runOnIdle { stack.close() }
        frames(OPEN_FRAMES)
    }

    private fun songTarget(title: String): SheetTarget {
        val r = rows(Listing.Songs).first { it.title == title }
        return SheetTarget(SheetKind.Song, r.title, Listing.Songs, gen(), 0, r.id, ApiKind.Song, r.id, from = SheetFrom.Hub, pinned = false)
    }

    @Test
    fun aLibrarySheetKeepsTheNamesCase() {
        launch()
        on(MusicPage.Hub)
        val a = rows(Listing.Albums).first { it.title.any(Char::isUpperCase) }
        sheet(SheetTarget(SheetKind.Album, a.title, Listing.AlbumTracks(a.id), gen(), pin = ApiKind.Album, id = a.id, from = SheetFrom.Hub, pinned = false))
        assertEquals("premise: the album sheet shows", a.title, title())
        assertTrue("a library sheet draws its title as written (funeOS player/ui/app.cpp App::library_sheet :15920, App::open_sheet :16408-16409, player/ui/overlay.cpp Menu::render :179-180, v0.4.5)", mixed())
    }

    @Test
    fun theInfoPickerAndArtistSheetsOfASongKeepItsCase() {
        launch()
        on(MusicPage.Hub)
        val t = songTarget(FROST)
        sheet(t)
        assertTrue("the song sheet", mixed())
        pick(INFO)
        until("premise: the info sheet swaps in") { app.menu.items.none { it == INFO } && app.menu.title == t.title }
        assertTrue("the info sheet (funeOS player/ui/app.cpp App::open_info :18351, v0.4.5)", mixed())
        close()
        sheet(t)
        pick(ADD_TO_PLAYLIST)
        assertEquals("premise: the picker swapped in", t.title, title())
        assertTrue("the picker (funeOS player/ui/app.cpp App::open_picker :18374, v0.4.5)", mixed())
        close()
        sheet(t)
        pick(GO_TO_ARTIST)
        assertEquals("premise: the artist picker of a song with two artists swapped in", listOf(ASTER, BROOK), rule.runOnIdle { app.menu.items })
        assertTrue("the artist picker (funeOS player/ui/app.cpp App::open_track_artists :17949, v0.4.5)", mixed())
    }

    @Test
    fun anAppSheetOpenedFromAnArtistSheetKeepsTheArtistsCase() {
        launch()
        app.extras = { t -> if (t.kind == SheetKind.Artist) listOf(SheetExtra(PICK) { ExtraSheet(t.title, listOf(ONE, TWO)) { true } }) else emptyList() }
        on(MusicPage.Hub)
        val a = rows(Listing.Artists).first { it.title.any(Char::isUpperCase) }
        sheet(SheetTarget(SheetKind.Artist, a.title, Listing.ArtistTracks(a.id), gen(), pin = ApiKind.Artist, id = a.id, from = SheetFrom.Hub, pinned = false))
        pick(PICK)
        assertEquals("premise: the app sheet swapped in", listOf(ONE, TWO), rule.runOnIdle { app.menu.items })
        assertEquals("premise: titled with the artist's name", a.title, title())
        assertTrue("an app sheet off a library sheet keeps the name's case (funeOS player/ui/app.cpp App::open_artists :16327-16332, player/ui/overlay.cpp Menu::render :179-180, v0.4.5)", mixed())
    }

    @Test
    fun aValueSheetAndADeleteAskKeepTheLowerTitle() {
        launch()
        on(MusicPage.Hub)
        assertNotNull("premise: the value sheet opens", rule.runOnIdle { app.host.openSheet(SettingSheet(MenuForm.Sheet, VALUE, listOf(ONE, TWO)), { true }) })
        frames(OPEN_FRAMES)
        assertFalse("a value sheet draws its title lower (funeOS player/ui/app.cpp App::value_menu :14550-14564, v0.4.5)", mixed())
        close()
        app.deletes = { SheetDelete(0, null) { DeleteDone.Done } }
        sheet(songTarget(FROST))
        pick(DELETE)
        assertEquals("premise: the delete ask is up", OverKind.Dlg, rule.runOnIdle { stack.overlay?.kind })
        assertFalse("a dialog draws its title lower (funeOS player/ui/app.cpp App::open_dialog :8868-8875, v0.4.5)", mixed())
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
        private const val VALUE = "Sleep Timer"
        private const val ONE = "off"
        private const val TWO = "30 min"
        private const val PICK = "pick image"
    }
}
