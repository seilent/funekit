package net.seilent.funekit.screens.saver

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.nowplaying.NpPicture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SaverFramesTest {
    private val none = Insets(0, 0, 0, 0)
    private val s = scale(Window(W, H, SDK, none, none, none, none, none), Nav.None, Surface.NowPlaying)

    @Test
    fun aLandedFrameCallsOnMadeOnceAndABuildCancelledBeforeItStartsNever() {
        var made = 0
        val f = SaverFrames(onMade = { made++ })
        val held = StandardTestDispatcher()
        val stale = NpPicture(ImageBitmap(PHOTO_W, PHOTO_H))
        val shown = NpPicture(ImageBitmap(PHOTO_W, PHOTO_H))
        f.tick(stale, SIDE, SIDE, true, s, held)
        f.tick(shown, SIDE, SIDE, true, s, held)
        assertEquals("premise: both builds are queued, none landed", 0, made)
        held.scheduler.advanceUntilIdle()
        assertEquals("the landed frame calls onMade once and the build cancelled before it started never", 1, made)
        assertNull("the superseded photo holds no frame", f.of(stale))
        assertNotNull("the shown photo holds its frame", f.of(shown))
        f.tick(shown, SIDE, SIDE, true, s, held)
        held.scheduler.advanceUntilIdle()
        assertEquals("a held frame is asked no more and pokes no more", 1, made)
        assertEquals("two asks in all", 2, f.asks)
    }

    @Test
    fun aBuildSupersededWhileItRunsNeverLands() {
        var made = 0
        val stale = NpPicture(ImageBitmap(PHOTO_W, PHOTO_H))
        val shown = NpPicture(ImageBitmap(PHOTO_W, PHOTO_H))
        lateinit var f: SaverFrames
        f = SaverFrames(onMade = { made++ }) { p, w, h, sc ->
            if (p === stale) f.tick(shown, SIDE, SIDE, true, s, Dispatchers.Unconfined)
            saverFrame(p, w, h, sc)
        }
        f.tick(stale, SIDE, SIDE, true, s, Dispatchers.Unconfined)
        assertEquals("only the frame asked last lands, once", 1, made)
        assertNull("the build superseded while it ran holds no frame", f.of(stale))
        assertNotNull("the photo asked while it ran holds its frame", f.of(shown))
    }

    @Test
    fun aScaleChangeAtTheSameWindowBuildsTheFrameAgain() {
        val f = SaverFrames(onMade = {})
        val p = NpPicture(ImageBitmap(PHOTO_W, PHOTO_H))
        f.tick(p, SIDE, SIDE, true, s, Dispatchers.Unconfined)
        val first = checkNotNull(f.of(p)) { "premise: the frame is built" }
        val other = scale(Window(R1_W, R1_H, SDK, none, none, none, none, none), Nav.None, Surface.NowPlaying)
        assertNotEquals("premise: the other scale has another stdPpu", s.stdPpu, other.stdPpu)
        f.tick(p, SIDE, SIDE, true, other, Dispatchers.Unconfined)
        assertEquals("a new blur radius at the same window asks the frame again", 2, f.asks)
        assertNotSame("and holds the new build", first, f.of(p))
    }

    @Test
    fun aDroppedStoreLandsNoBuildAndPokesNothing() {
        var made = 0
        var builds = 0
        val f = SaverFrames(onMade = { made++ }) { p, w, h, sc ->
            builds++
            saverFrame(p, w, h, sc)
        }
        val held = StandardTestDispatcher()
        val p = NpPicture(ImageBitmap(PHOTO_W, PHOTO_H))
        f.tick(p, SIDE, SIDE, true, s, held)
        f.drop()
        held.scheduler.advanceUntilIdle()
        assertEquals("a store dropped with its host cancels its queued build", 0, builds)
        assertEquals("and pokes nothing", 0, made)
        assertNull("and holds no frame", f.of(p))
    }

    private companion object {
        const val W = 720
        const val H = 1280
        const val SDK = 35
        const val SIDE = 24
        const val PHOTO_W = 48
        const val PHOTO_H = 80
        const val R1_W = 480
        const val R1_H = 800
    }
}
