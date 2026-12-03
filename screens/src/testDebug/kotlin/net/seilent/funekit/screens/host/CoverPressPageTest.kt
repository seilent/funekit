package net.seilent.funekit.screens.host

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.runBlocking
import net.seilent.funekit.Dpi
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.Listing
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.MenuForm
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.px
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.HUB_ALBUMS
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.albcol.AlbumColGeo
import net.seilent.funekit.screens.music.albcol.AlbumColModel
import net.seilent.funekit.screens.music.artist.ARTIST_ALBUMS
import net.seilent.funekit.screens.music.artist.ArtistModel
import net.seilent.funekit.screens.music.hub.HubGeo
import net.seilent.funekit.screens.music.hub.HubModel
import net.seilent.funekit.screens.music.hub.cellAt
import net.seilent.funekit.screens.music.testFake
import net.seilent.funekit.screens.settings.ArtBrowseId
import net.seilent.funekit.screens.settings.ArtBrowseModel
import net.seilent.funekit.screens.settings.BrowseItem
import net.seilent.funekit.screens.settings.BrowseView
import net.seilent.funekit.screens.settings.PickTile
import net.seilent.funekit.screens.settings.SettingSheet
import net.seilent.funekit.screens.settings.browseItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
class CoverPressPageTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val a105 = Window(720, 1280, 35, none, none, none, none, none, Dpi(406.4f, 406.4f, 360, 720, 1280, 1, 720, 1280))
    private val page = scale(a105, Nav.None, Surface.Page)
    private val fake = testFake(FakeSet.Demo)
    private val music = MusicSource(fake.library, fake.player, fake.quickplay, fake.favorites, fake.playlists, fake.lyrics)
    private lateinit var app: TestApp
    private val stack get() = app.stack

    private fun launch(screen: (Long) -> TestScreen): TestScreen {
        app = TestApp(page, page, music, StillLevel) { rule.mainClock.currentTime }
        app.compose(rule, root = true)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val sc = screen(stack.entry())
        rule.runOnUiThread { stack.reset(listOf(sc)) }
        settle()
        return sc
    }

    private fun apply() = rule.runOnUiThread { Snapshot.sendApplyNotifications() }

    private fun frame() {
        apply()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun settle() {
        apply()
        rule.mainClock.advanceTimeBy(SETTLE, ignoreFrameDuration = true)
        apply()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun until(what: String, ok: () -> Boolean) {
        var n = 0
        while (!ok()) {
            frame()
            assertTrue(what, ++n < MAX_FRAMES)
        }
    }

    private fun shot(): Bitmap {
        val v = rule.activity.findViewById<View>(android.R.id.content)
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(b)) }
        return b
    }

    private fun red(b: Bitmap, x: Int, y: Int) = Color.red(b.getPixel(x, y))

    private fun opened(y: Int): Bitmap {
        until("premise: the sheet opens") { stack.overlay?.kind == OverKind.Sheet && app.menu.panelTop >= 0 }
        val o = requireNotNull(stack.overlay)
        val m = app.menu
        val top = m.panelTop + Math.round(o.sheet(stack.clock).dy * (m.bottomPx - m.panelTop))
        assertTrue("premise: the compared pixels lie above the sheet's panel in the shot frame, $y against $top", y < top)
        return shot()
    }

    private fun close() {
        rule.runOnUiThread { stack.close() }
        settle()
        assertNull("premise: the sheet closed", stack.overlay)
    }

    private fun runA(at: Offset, x: Int, y: Int): Bitmap {
        val rest = shot()
        rule.onRoot().performTouchInput { down(at) }
        repeat(PRESS_FRAMES) { frame() }
        val lit = shot()
        assertTrue("premise: the press shows at the compared pixel, ${red(lit, x, y)} against ${red(rest, x, y)}", red(lit, x, y) > red(rest, x, y) + LIFT)
        val a = opened(y)
        rule.onRoot().performTouchInput { up() }
        close()
        return a
    }

    private fun runB(at: Offset, y: Int): Bitmap {
        shot()
        rule.onRoot().performTouchInput { down(at) }
        val b = opened(y)
        rule.onRoot().performTouchInput { up() }
        close()
        return b
    }

    private fun runC(y: Int): Bitmap {
        rule.runOnUiThread { app.host.openSheet(SettingSheet(MenuForm.Sheet, "sheet", listOf("one", "two"))) { true } }
        val c = opened(y)
        close()
        return c
    }

    private fun tileReach() = px(page.board.tileGlowDilate, page.stdPpu) + px(page.board.tileGlow, page.stdPpu)

    @Test
    fun aHubAlbumTileHeldIntoItsSheetDrawsNoGlowUnderTheSheet() {
        val sc = launch { TestScreen.Music(MusicEntry(it, MusicPage.Hub)) }
        val m = app.models[sc.entry] as HubModel
        until("premise: the ALBUMS window lands") { m.pivot == HUB_ALBUMS && m.ready && (m.pane.map?.count ?: 0) > 0 }
        val geo = HubGeo(page)
        val g = geo.grid
        val r = (0 until FIRST_ROWS).first { m.gridRow(HUB_ALBUMS, it) }
        val rowTop = geo.top + m.pane.track.topOf(r) - m.pane.track.q
        val k = (0 until g.cols).first { m.cellAt(r, it)?.letter == -1 }
        val c = if (k == 0) g.cols - 1 else 0
        assertTrue("premise: the row holds the control tile", (m.pane.map?.cells(r) ?: 0) > c)
        val e = g.tileAt(k, rowTop)
        val x = e.x0 - g.border - EDGE_IN
        val y = (e.y0 + e.y1) / 2
        val xc = g.tileAt(c, rowTop).x0 - g.border - EDGE_IN
        val reach = tileReach()
        assertTrue("premise: the control lies out of the held tile's glow reach", x >= 0 && (xc < e.x0 - reach || xc >= e.x1 + reach))
        val at = Offset((e.x0 + e.x1) / 2f, y.toFloat())
        val a = runA(at, x, y)
        val b = runB(at, y)
        assertTrue("a hub album tile held into its sheet draws no glow under the sheet (funeOS player/ui/app.cpp App::long_press :17052, App::reset_presses :16721-16738, v0.4.5): ${red(a, x, y)} against ${red(a, xc, y)}", abs(red(a, x, y) - red(a, xc, y)) < LIFT)
        assertEquals("the page under the sheet is its still at the cover, drawn while pressed or not (funeOS player/ui/app.cpp App::snapshot_page :8690-8701, v0.4.5)", b.getPixel(x, y), a.getPixel(x, y))
    }

    @Test
    fun anArtistAlbumTileHeldIntoItsSheetDrawsNoGlowUnderTheSheet() {
        val (artist, album) = runBlocking {
            val v = fake.library.view()
            val a = v.page(Listing.Artists, 0, v.page(Listing.Artists, 0, 0).total).rows.first { v.page(Listing.ArtistAlbums(it.id), 0, 1).rows.isNotEmpty() }
            a.id to v.page(Listing.ArtistAlbums(a.id), 0, 1).rows.first().id
        }
        val sc = launch { TestScreen.Music(MusicEntry(it, MusicPage.Artist(artist))) }
        val m = app.models[sc.entry] as ArtistModel
        until("premise: the artist page shows its albums") { m.pivot == ARTIST_ALBUMS && m.geo != null && m.albumRow(album) >= 0 }
        val g = requireNotNull(m.geo)
        val top = g.rowTop(m.panes[ARTIST_ALBUMS].track, m.albumRow(album))
        val x = g.artX - px(Tok.focus_border, page.stdPpu) - EDGE_IN
        val y = top + g.side / 2
        val at = Offset(g.artX + g.side / 2f, y.toFloat())
        val c = runC(y)
        val a = runA(at, x, y)
        val b = runB(at, y)
        assertTrue("an artist album tile held into its sheet draws no glow under the sheet, as a sheet opened with no press (funeOS player/ui/app.cpp App::long_press :17052, App::reset_presses :16721-16738, v0.4.5): ${red(a, x, y)} against ${red(c, x, y)}", abs(red(a, x, y) - red(c, x, y)) < LIFT)
        assertEquals("the page under the sheet is its still at the cover, drawn while pressed or not (funeOS player/ui/app.cpp App::snapshot_page :8690-8701, v0.4.5)", b.getPixel(x, y), a.getPixel(x, y))
    }

    @Test
    fun anAlbumColumnTileHeldIntoItsSheetDrawsNoGlowUnderTheSheet() {
        val letter = runBlocking { fake.library.view().sections(Listing.Albums) }.first().toInt()
        val sc = launch { TestScreen.Music(MusicEntry(it, MusicPage.AlbumCol(letter))) }
        val m = app.models[sc.entry] as AlbumColModel
        until("premise: the column window lands") { m.ready && m.count > 0 }
        val r = (0 until m.count).first { m.entry(it).row != null && !m.entry(it).hidden }
        val g = AlbumColGeo(page)
        val top = g.rowTop(m.track, r)
        val x = g.side + px(Tok.albcolTextGap, page.stdPpu) / 2
        val y = top + g.side / 2
        assertTrue("premise: the tile lies on the screen", top + g.side <= page.heightPx)
        val at = Offset(g.side / 2f, y.toFloat())
        val c = runC(y)
        val a = runA(at, x, y)
        val b = runB(at, y)
        assertTrue("an album column tile held into its sheet draws no glow under the sheet, as a sheet opened with no press (funeOS player/ui/app.cpp App::long_press :17052, App::reset_presses :16721-16738, v0.4.5): ${red(a, x, y)} against ${red(c, x, y)}", abs(red(a, x, y) - red(c, x, y)) < LIFT)
        assertEquals("the page under the sheet is its still at the cover, drawn while pressed or not (funeOS player/ui/app.cpp App::snapshot_page :8690-8701, v0.4.5)", b.getPixel(x, y), a.getPixel(x, y))
    }

    @Test
    fun aBrowseTileHeldAcrossASheetOpenDrawsNoGlowUnderTheSheet() {
        val sc = launch { TestScreen.ArtBrowse(it, BROWSE_ID) }
        val m = app.models[sc.entry] as ArtBrowseModel
        val d = rule.runOnUiThread { app.host.types.artBrowse.drawOf(m) }
        val g = d.grid
        assertTrue("premise: a browse row holds two tiles", g.cols >= 2)
        val art = Bitmap.createBitmap(g.tile, g.tile, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }.asImageBitmap()
        val view = BrowseView(listOf(SECTION), List(g.cols) { PickTile(SECTION, CAPTION, art) }, ended = true)
        rule.runOnUiThread { app.browseView.value = view }
        settle()
        val items = browseItems(view, g.cols)
        val row = items.indexOfFirst { it is BrowseItem.Tiles }
        val rowTop = d.top + items.take(row).sumOf { d.height(it) }
        val e = g.tileAt(1, rowTop)
        val x = e.x0 - EDGE_IN
        val y = (e.y0 + e.y1) / 2
        val xc = g.tileAt(0, rowTop).x0 - EDGE_IN
        assertTrue("premise: the control lies out of the held tile's glow reach", xc >= 0 && xc < e.x0 - tileReach())
        val at = Offset((e.x0 + e.x1) / 2f, y.toFloat())
        val plain = { app.host.openSheet(SettingSheet(MenuForm.Sheet, "sheet", listOf("one", "two"))) { true } }
        val rest = shot()
        rule.onRoot().performTouchInput { down(at) }
        repeat(PRESS_FRAMES) { frame() }
        val lit = shot()
        assertTrue("premise: the press shows at the compared pixel, ${red(lit, x, y)} against ${red(rest, x, y)}", red(lit, x, y) > red(rest, x, y) + LIFT)
        rule.runOnUiThread { plain() }
        val a = opened(y)
        rule.onRoot().performTouchInput { up() }
        close()
        shot()
        rule.onRoot().performTouchInput { down(at) }
        repeat(PRESS_FRAMES) { frame() }
        rule.runOnUiThread { plain() }
        val b = opened(y)
        rule.onRoot().performTouchInput { up() }
        close()
        assertTrue("a browse tile held across a sheet open draws no glow under the sheet, as every open's cut drops a held press (funeOS player/ui/app.cpp App::begin_overlay :8800, App::take_touch :16568-16594, v0.4.5): ${red(a, x, y)} against ${red(a, xc, y)}", abs(red(a, x, y) - red(a, xc, y)) < LIFT)
        assertEquals("the page under the sheet is its still at the cover, drawn while pressed or not (funeOS player/ui/app.cpp App::snapshot_page :8690-8701, v0.4.5)", b.getPixel(x, y), a.getPixel(x, y))
    }

    private companion object {
        const val SETTLE = 1000L
        const val MAX_FRAMES = 200
        const val PRESS_FRAMES = 8
        const val FIRST_ROWS = 3
        const val EDGE_IN = 2
        const val LIFT = 20
        const val SECTION = "commons"
        const val CAPTION = "photo"
        val BROWSE_ID = ArtBrowseId("Ash Lantern")
    }
}
