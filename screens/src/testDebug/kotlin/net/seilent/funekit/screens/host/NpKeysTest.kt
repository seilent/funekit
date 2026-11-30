package net.seilent.funekit.screens.host

import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import kotlinx.coroutines.runBlocking
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Repeat
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.stack.Phase
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.hub.NOW_PLAYING
import net.seilent.funekit.screens.music.overlay.INFO
import net.seilent.funekit.screens.music.testFake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
class NpKeysTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val window = Window(W, H, SDK, none, none, none, none, none)
    private val page = scale(window, Nav.None, Surface.Page, false)
    private val np = scale(window, Nav.None, Surface.NowPlaying, false)

    private fun frames(n: Int) = repeat(n) {
        rule.runOnUiThread { Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeByFrame()
    }

    private fun until(what: String, ok: () -> Boolean) {
        var n = 0
        while (!rule.runOnIdle(ok)) {
            frames(1)
            assertTrue(what, ++n < MAX_FRAMES)
        }
    }

    private fun app(): TestApp {
        val f = testFake(FakeSet.Demo)
        val ts = runBlocking { f.library.view().page(Listing.Songs, 0, SONGS).rows.map { it.id } }
        runBlocking {
            f.player.play(ts, 0, 0)
            f.player.repeat(Repeat.All)
            f.player.shuffle(true)
        }
        val src = MusicSource(f.library, f.player, f.quickplay, f.favorites, f.playlists, f.lyrics)
        return TestApp(page, np, src, StillLevel) { rule.mainClock.currentTime }.also {
            it.compose(rule, root = true)
            rule.waitForIdle()
            rule.mainClock.autoAdvance = false
            rule.runOnIdle { it.host.resetNp(listOf(TestScreen.Music(MusicEntry(it.stack.entry(), MusicPage.Hub)))) }
            frames(OPEN_FRAMES)
            until("premise: now playing shows the playing track at rest") {
                it.music.np.shown.track != null && it.music.np.state.shuffle && it.stack.phase == Phase.Rest && it.stack.overlay == null
            }
        }
    }

    private fun open(app: TestApp): Boolean {
        val opened = rule.runOnIdle { app.host.openNpKeys() }
        frames(OPEN_FRAMES)
        return opened
    }

    @Test
    fun theKeysSheetListsFuneOsVerbsInOrderAndOpensOnlyOverSettledNowPlaying() {
        val app = app()
        app.keyArt = listOf(NpKeyVerb(BLOCK) {}, NpKeyVerb(WRONG) {})
        assertTrue(open(app))
        val fav = rule.runOnIdle { if (app.music.np.favorite) FAV_REMOVE else FAV_ADD }
        val title = rule.runOnIdle { app.music.np.shown.title }
        assertEquals(
            "the verbs in funeOS's order with the title of the local track",
            listOf<Any>(title, listOf(KEY_REPEAT + ALL, KEY_SHUFFLE + ON, fav, KEY_QUEUE, INFO, BLOCK, WRONG)),
            rule.runOnIdle { listOf(app.menu.title, app.menu.items) },
        )
        assertTrue(title.isNotEmpty() && title != NOW_PLAYING)
        assertTrue("the track's title is a name", rule.runOnIdle { app.menu.mixedTitle })
        assertEquals(OverKind.Sheet, rule.runOnIdle { app.stack.overlay?.kind })
        assertFalse("an overlay up opens no keys sheet", rule.runOnIdle { app.host.openNpKeys() })
        rule.runOnIdle { app.stack.close() }
        frames(OPEN_FRAMES)
        rule.runOnIdle { app.stack.back(app.host.popKind) }
        until("premise: the pop runs") { app.stack.phase != Phase.Rest }
        assertFalse("a moving stack opens no keys sheet", rule.runOnIdle { app.host.openNpKeys() })
        until("premise: the hub is up at rest") { app.stack.phase == Phase.Rest && app.stack.top?.let(app.host::isNp) == false }
        assertFalse("a page other than now playing opens no keys sheet", open(app))
        assertNull(rule.runOnIdle { app.stack.overlay })
    }

    @Test
    fun anArtVerbRunsTheAppsActAndClosesTheSheet() {
        val app = app()
        var blocks = 0
        app.keyArt = listOf(NpKeyVerb(BLOCK) { blocks++ })
        assertTrue(open(app))
        rule.runOnIdle {
            val i = app.menu.items.indexOf(BLOCK)
            assertTrue("premise: block image is on ${app.menu.items}", i >= 0)
            if (app.menuHost.act(i)) app.stack.accept()
        }
        frames(OPEN_FRAMES)
        assertEquals("the art verb runs the app's act once", 1, blocks)
        assertNull("the sheet closes", rule.runOnIdle { app.stack.overlay })
        assertTrue("now playing stays", rule.runOnIdle { app.stack.top?.let(app.host::isNp) == true })
    }

    private companion object {
        const val W = 720
        const val H = 1280
        const val SDK = 35
        const val SONGS = 2
        const val OPEN_FRAMES = 30
        const val MAX_FRAMES = 400
        const val BLOCK = "block image"
        const val WRONG = "wrong artist"
        const val ALL = "all"
        const val ON = "on"
    }
}
