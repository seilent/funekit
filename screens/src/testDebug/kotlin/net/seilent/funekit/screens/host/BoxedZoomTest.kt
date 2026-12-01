package net.seilent.funekit.screens.host

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import kotlinx.coroutines.runBlocking
import net.seilent.funekit.Dpi
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Row
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.kit.art.ArtKey
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.stack.Phase
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.album.AlbumModel
import net.seilent.funekit.screens.music.artist.ARTIST_ALBUMS
import net.seilent.funekit.screens.music.artist.ArtistModel
import net.seilent.funekit.screens.music.testFake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class BoxedZoomTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val a105 = Window(720, 1280, 35, none, none, none, none, none, Dpi(406.4f, 406.4f, 360, 720, 1280, 1, 720, 1280))
    private val page = scale(a105, Nav.None, Surface.Page)
    private lateinit var app: TestApp
    private val stack get() = app.stack
    private val gate get() = app.gate

    private val fake = testFake(FakeSet.Demo, trackRefs = true)
    private val music = MusicSource(fake.library, fake.player, fake.quickplay, fake.favorites, fake.playlists, fake.lyrics)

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

    private var downAt = 0L

    private fun send(action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downAt = now
        val e = MotionEvent.obtain(downAt, now, action, x, y, 0).also { it.source = InputDevice.SOURCE_TOUCHSCREEN }
        rule.runOnUiThread { gate.touch(e) { rule.activity.dispatchTouchEvent(it) } }
        e.recycle()
        apply()
    }

    private fun step(ms: Long) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(ms))
        sync()
    }

    private fun artistOf(artist: String, album: String): Pair<ArtistModel, Row> {
        val (id, row) = runBlocking {
            val v = fake.library.view()
            val a = v.page(Listing.Artists, 0, v.page(Listing.Artists, 0, 0).total).rows.first { it.title == artist }
            val l = Listing.ArtistAlbums(a.id)
            a.id to v.page(l, 0, v.page(l, 0, 0).total).rows.first { it.title == album }
        }
        assertTrue("premise: the album row carries a ref", row.art != null)
        val screen = TestScreen.Music(MusicEntry(stack.entry(), MusicPage.Artist(id)))
        rule.runOnUiThread {
            stack.push(screen, MoveKind.T2)
            Snapshot.sendApplyNotifications()
        }
        until("premise: the artist page lands") { stack.phase == Phase.Rest && stack.top == screen }
        val m = app.models[screen.entry] as ArtistModel
        until("premise: the artist page shows its albums") { m.pivot == ARTIST_ALBUMS && m.geo != null && m.albumRow(row.id) >= 0 }
        return m to row
    }

    private fun tapArt(m: ArtistModel, album: Long) {
        val g = requireNotNull(m.geo)
        val top = g.rowTop(m.panes[ARTIST_ALBUMS].track, m.albumRow(album))
        val x = g.artX + g.side / 2f
        val y = top + g.side / 2f
        sync()
        send(MotionEvent.ACTION_DOWN, x, y)
        step(TAP_MS)
        send(MotionEvent.ACTION_UP, x, y)
    }

    private fun pushed(album: Long): AlbumModel {
        until("premise: the tap pushes the album") { stack.turn?.to?.page == MusicPage.Album(album) && stack.phase != Phase.Rest }
        return app.models[requireNotNull(stack.turn?.to).entry] as AlbumModel
    }

    private fun back(): MoveKind? {
        until("premise: the album page lands") { stack.phase == Phase.Rest }
        rule.runOnUiThread { stack.back(app.host.popKind) }
        until("premise: the pop starts") { stack.phase != Phase.Rest }
        return stack.turn?.kind
    }

    private fun AlbumModel.loaded(row: Row, picture: Boolean): Boolean {
        val k = ArtKey.Cover(requireNotNull(row.art), geo?.large ?: return false)
        return k in art && (art[k] != null) == picture
    }

    @Test
    fun aCoverlessAlbumWithARefZoomsFromItsArtistRowAndFadesBack() {
        launcher()
        val (m, row) = artistOf(NO_PICTURE_ARTIST, NO_PICTURE_ALBUM)
        val side = requireNotNull(m.geo).side
        val k = ArtKey.Cover(requireNotNull(row.art), side)
        untilLoaded("premise: the row's load answers null") { k in m.art && m.art[k] == null }
        tapArt(m, row.id)
        val am = pushed(row.id)
        assertEquals("a row the artist page drew boxed zooms in", MoveKind.T3z, stack.turn?.kind)
        untilLoaded("premise: the album page's load of its head answers null") { am.loaded(row, false) }
        until("premise: the album page lands") { stack.phase == Phase.Rest }
        rule.runOnUiThread { m.art.remove(k) }
        assertNull("premise: the artist page has no answer, so the T4z is the album page's", m.boxed(row))
        assertEquals("an album page that drew its head boxed fades back", MoveKind.T4z, back())
    }

    @Test
    fun aCoveredAlbumWithARefStillFliesItsTile() {
        launcher()
        val (m, row) = artistOf(PICTURE_ARTIST, PICTURE_ALBUM)
        val side = requireNotNull(m.geo).side
        val k = ArtKey.Cover(requireNotNull(row.art), side)
        untilLoaded("premise: the row's picture loads") { m.art[k] != null }
        tapArt(m, row.id)
        val am = pushed(row.id)
        assertEquals("a row drawn with its picture flies its tile", MoveKind.T3a, stack.turn?.kind)
        untilLoaded("premise: the album page loads its head's picture") { am.loaded(row, true) }
        assertEquals("the album flies its tile back", MoveKind.T4a, back())
    }

    companion object {
        private const val SETTLE = 1000L
        private const val MAX_FRAMES = 200
        private const val TAP_MS = 50L
        private const val WAIT_MS = 5_000L
        private const val NO_PICTURE_ARTIST = "Dorian"
        private const val NO_PICTURE_ALBUM = "Lineage"
        private const val PICTURE_ARTIST = "Elara"
        private const val PICTURE_ALBUM = "Axioms"
    }
}
