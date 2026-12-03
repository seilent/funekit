package net.seilent.funekit.screens.saver

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.fxProgress
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.gen.TokBoard
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.np.NP_OPAQUE
import net.seilent.funekit.kit.np.NpWakeBand
import net.seilent.funekit.kit.saver.GlyphRun
import net.seilent.funekit.kit.saver.SaverGlyphs
import net.seilent.funekit.kit.saver.SaverLeg
import net.seilent.funekit.kit.saver.SaverRect
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.SaverStage
import net.seilent.funekit.kit.saver.SaverStyle
import net.seilent.funekit.kit.saver.t16Parts
import net.seilent.funekit.kit.saver.wakeLeg
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.nowplaying.CoverBlur
import net.seilent.funekit.screens.music.nowplaying.NpBackdrop
import net.seilent.funekit.screens.music.nowplaying.NpFocus
import net.seilent.funekit.screens.music.nowplaying.NpLayer
import net.seilent.funekit.screens.music.nowplaying.NpPicture
import net.seilent.funekit.screens.music.nowplaying.npBackdrop
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SaverGroundTest {
    private val backdropFade = Tok.motion_backdropFade.toLong()
    private val fade = Tok.motion_saverFade.toLong()
    private val contentDelay = Tok.motion_npWakeContentDelay.toLong()
    private val contentMs = Tok.motion_npWakeContent.toLong()

    private object NoGlyphs : SaverGlyphs {
        override fun run(st: SaverStyle, s: String): GlyphRun = GlyphRun(emptyList(), 0)

        override fun width64(st: SaverStyle, s: String): Int = 0

        override fun box(face: Int, px: Int, gid: Int): SaverRect? = null

        override fun hbox(face: Int, px: Int, gid: Int): IntArray? = null

        override fun vbox(face: Int, px: Int, gid: Int): IntArray? = null
    }

    private inner class Rig(val blur: Boolean = false, val staged: Boolean = false, board: TokBoard.Board = TokBoard.a105) {
        val e = SaverScenes(board, board.u, SIDE, SIDE, NoGlyphs).also { it.setTrack(TITLE, ARTIST, ALBUM, false) }
        val d = NpBackdrop().also { it.size(SIDE, SIDE) }
        val g = SaverGround(board === TokBoard.v1 || board === TokBoard.r1)
        val run = SaverRun().also {
            it.scenes = e
            it.ground = g
            it.photo = { d.shown?.takeIf { p -> !p.whole } }
            it.gate = mutableStateOf(SaverGate(blur = blur))
        }
        var made: NpPicture? = null
        var t = START

        fun frame() {
            g.feed(e, t, d, made, blur, run.t16At >= 0 && e.progress(t) < 1f)
            e.step(t)
            g.step(e, t, false)
        }

        fun show() {
            run.show(t, SEED, staged, d.shown?.whole == false)
            frame()
        }

        fun to(at: Long) {
            while (t + FRAME_MS <= at) {
                t += FRAME_MS
                frame()
            }
            if (t < at) {
                t = at
                frame()
            }
        }

        fun until(what: String, ok: () -> Boolean) {
            var n = 0
            while (!ok()) {
                t += FRAME_MS
                frame()
                assertTrue(what, ++n < MAX_FRAMES)
            }
        }

        fun stage(): SaverStage = e.stage(t)

        fun scene(what: String) = until(what) { stage() == SaverStage.Scene }

        fun nextScene(what: String) {
            val at = e.sceneStart
            until(what) { e.sceneStart != at && stage() == SaverStage.Scene }
        }

        fun cut() {
            e.trackStart(t)
            frame()
            assertEquals("premise: the track change cuts to the interlude", SaverStage.Cut, stage())
        }

        fun ready() {
            e.npReady(t)
            frame()
        }

        fun paint(): IntArray = paint { with(g) { ground(e, t) } }
    }

    private fun image(w: Int, h: Int, block: DrawScope.() -> Unit): ImageBitmap = ImageBitmap(w, h).also { img ->
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(w.toFloat(), h.toFloat()), block)
    }

    private fun bands(w: Int, h: Int): ImageBitmap = image(w, h) {
        for (x in 0 until w) drawRect(if (x % BAND < BAND / 2) Ink.white else Ink.black, Offset(x.toFloat(), 0f), Size(1f, h.toFloat()))
    }

    private fun ramp(w: Int, h: Int): ImageBitmap = image(w, h) {
        for (y in 0 until h) drawRect(Color(y * LEVELS / h, LEVELS - y * LEVELS / h, y * LEVELS / h / 2), Offset(0f, y.toFloat()), Size(w.toFloat(), 1f))
    }

    private fun solid(c: Color, w: Int = SIDE, h: Int = SIDE): ImageBitmap = image(w, h) { drawRect(c) }

    private fun photo(c: Color) = NpPicture(solid(c))

    private fun built(c: Color) = NpPicture(solid(c, GRID, GRID), whole = true)

    private fun paint(block: DrawScope.() -> Unit): IntArray {
        val px = IntArray(SIDE * SIDE)
        image(SIDE, SIDE, block).readPixels(px)
        return px
    }

    private fun shaded(p: NpPicture): IntArray = paint { npBackdrop(listOf(NpLayer(p, 1f)), 0f) }

    private fun fill(c: Color): IntArray = IntArray(SIDE * SIDE) { c.toArgb() }

    private fun mixed(under: IntArray, over: IntArray, a: Int): IntArray = IntArray(under.size) { i ->
        var v = 0xFF shl ALPHA
        for (s in intArrayOf(SHIFT_R, SHIFT_G, 0)) {
            val u = under[i] shr s and BYTE
            val o = over[i] shr s and BYTE
            v = v or ((u + (o - u) * a / NP_OPAQUE.toFloat()).roundToInt() shl s)
        }
        v
    }

    private fun near(what: String, want: IntArray, got: IntArray) {
        for (i in want.indices) for (s in intArrayOf(SHIFT_R, SHIFT_G, 0)) {
            val d = abs((want[i] shr s and BYTE) - (got[i] shr s and BYTE))
            assertTrue("$what: pixel $i channel $s is off by $d", d <= TOL)
        }
    }

    private fun legA(e: Long): Int = ((fxProgress(e, backdropFade) * NP_OPAQUE + ONE / 2) / ONE).toInt()

    @Test
    fun aSharpGroundDrawsItsLatchedPictureUnderTheShadeAndHoldsItThroughABackdropFade() {
        val r = Rig()
        val wide = NpPicture(bands(WIDE, SIDE), NpFocus(0f, 0.5f))
        r.d.set(wide, r.t, cut = true)
        r.show()
        assertArrayEquals("the show lays the picture through its crop under the shade", shaded(wide), r.paint())
        r.scene("premise: the first scene runs")
        val first = r.e.sceneStart
        val tall = NpPicture(ramp(SIDE, WIDE))
        r.d.set(tall, r.t)
        r.to(r.t + backdropFade / 2)
        assertTrue("premise: the backdrop fades to the next picture in the same scene", r.d.fading(r.t) && r.e.sceneStart == first)
        assertArrayEquals("the laid ground holds its picture through the backdrop's fade", shaded(wide), r.paint())
        r.nextScene("premise: the next scene runs")
        assertArrayEquals("the next scene latches the second picture of another aspect, drawn through its own crop", shaded(tall), r.paint())
    }

    @Test
    fun theInterludeGroundsOnBlackWithNoPictureAndOnItsLaidPictureOnItsLegWithOne() {
        val none = Rig()
        none.show()
        none.scene("premise: the first scene runs")
        none.cut()
        assertEquals("the interlude with no picture is black", listOf(Ink.black.toArgb()), none.paint().distinct())
        val r = Rig()
        val p = NpPicture(bands(SIDE, SIDE))
        r.d.set(p, r.t, cut = true)
        r.show()
        r.scene("premise: the first scene runs")
        r.cut()
        assertEquals("the cut's own frame is black while the a105 lays the picture in its two bands", listOf(Ink.black.toArgb()), r.paint().distinct())
        r.to(r.t + FRAME_MS)
        assertEquals("the laid picture waits at alpha 0 on color.bg through the cut", listOf(Ink.bg.toArgb()), r.paint().distinct())
        val v1 = Rig(board = TokBoard.v1)
        v1.d.set(p, v1.t, cut = true)
        v1.show()
        v1.scene("premise: the first scene runs on the v1")
        v1.cut()
        assertEquals("the v1 skips the lay on the cut's own frame, so it is black", listOf(Ink.black.toArgb()), v1.paint().distinct())
        v1.to(v1.t + FRAME_MS)
        assertEquals("and lays the picture the next frame, at alpha 0 on color.bg", listOf(Ink.bg.toArgb()), v1.paint().distinct())
        r.ready()
        val z = r.e.npZoom()
        r.to(z + contentDelay + contentMs / 2)
        assertEquals("premise: now playing comes in", SaverStage.In, r.stage())
        near("the laid picture comes in on the content leg", mixed(fill(Ink.bg), shaded(p), wakeLeg(SaverLeg.Content, r.t - z)), r.paint())
        r.to(z + contentDelay + contentMs)
        assertArrayEquals("the leg ends on the laid picture", shaded(p), r.paint())
    }

    @Test
    fun aCutBetweenFramesLeavesTheV1sNextFrameBlack() {
        val v1 = Rig(board = TokBoard.v1)
        val p = NpPicture(bands(SIDE, SIDE))
        v1.d.set(p, v1.t, cut = true)
        v1.show()
        v1.scene("premise: the first scene runs on the v1")
        v1.e.trackStart(v1.t)
        v1.t += FRAME_MS
        v1.frame()
        assertEquals("premise: the frame after the cut is in the cut", SaverStage.Cut, v1.stage())
        assertEquals("the v1 skips the lay on the first frame after a cut made between frames, so it is black", listOf(Ink.black.toArgb()), v1.paint().distinct())
        v1.to(v1.t + FRAME_MS)
        assertEquals("and lays the picture the frame after, at alpha 0 on color.bg", listOf(Ink.bg.toArgb()), v1.paint().distinct())
    }

    @Test
    fun theShowLaysThePictureAtOnceAndAPictureChangeMidSceneCutsInAtTheNextSceneStart() {
        val r = Rig()
        val red = photo(RED)
        val blue = photo(BLUE)
        r.d.set(red, r.t, cut = true)
        r.show()
        assertEquals("premise: the show starts in the gap before its first scene", SaverStage.Gap, r.stage())
        assertArrayEquals("the show lays the picture at once, at full alpha", shaded(red), r.paint())
        r.scene("premise: the first scene runs")
        r.d.set(blue, r.t, cut = true)
        r.frame()
        assertArrayEquals("a picture change mid scene holds the laid picture", shaded(red), r.paint())
        val first = r.e.sceneStart
        r.until("premise: the scene ends") { r.stage() != SaverStage.Scene }
        assertArrayEquals("the laid picture holds past the scene's end", shaded(red), r.paint())
        r.until("premise: the next scene starts") { r.e.sceneStart != first && r.stage() == SaverStage.Scene }
        assertArrayEquals("the new picture lays at the next scene's start", shaded(blue), r.paint())
    }

    @Test
    fun theStagedShowDrawsTheLaidPhotoWholeAndALaidCoverAtOneLessContentUnderTheParts() {
        val r = Rig(staged = true)
        val p = photo(RED)
        r.d.set(p, r.t, cut = true)
        r.show()
        val t16 = r.run.t16At
        assertTrue("premise: the show is staged", t16 >= 0)
        assertArrayEquals("the staged show draws the laid photo whole at its start", shaded(p), paint { with(r.g) { staged(r.d, t16, t16, false, r.run.t16Photo) } })
        r.to(t16 + fade / 2)
        assertArrayEquals("and halfway through", shaded(p), paint { with(r.g) { staged(r.d, r.t, t16, false, r.run.t16Photo) } })
        val c = Rig(staged = true)
        val cover = NpPicture(solid(BLUE), whole = true)
        c.d.set(cover, c.t, cut = true)
        c.show()
        val at = c.run.t16At
        assertFalse("premise: a cover is no photo at the show", c.run.t16Photo)
        assertEquals("a laid cover is color.bg at the staged show's start", listOf(Ink.bg.toArgb()), paint { with(c.g) { staged(c.d, at, at, false, c.run.t16Photo) } }.distinct())
        c.to(at + fade / 2)
        val a = NP_OPAQUE - t16Parts(c.t - at).content
        near("a laid cover draws at one less now playing's content", mixed(fill(Ink.bg), shaded(cover), a), paint { with(c.g) { staged(c.d, c.t, at, false, c.run.t16Photo) } })
    }

    @Test
    fun theWakeKeepsTheLaidPhotoUnderTheBandsAndDrawsColorBgOnceACoverShows() {
        val r = Rig()
        val p = photo(RED)
        r.d.set(p, r.t, cut = true)
        r.show()
        r.scene("premise: the first scene runs")
        r.run.wake(r.t, true)
        val z = checkNotNull(r.run.zoom)
        assertTrue("the wake keeps the laid photo", r.run.wakeGround.keep)
        assertArrayEquals("the wake draws the laid photo under the bands", shaded(p), paint { drawRect(Ink.bg); with(r.g) { wake(r.e, r.d, r.t, r.run.wakeGround, z.alpha(NpWakeBand.Art, r.t)) } })
        val c = Rig()
        c.d.set(p, c.t, cut = true)
        c.show()
        c.scene("premise: the first scene runs")
        c.d.set(NpPicture(solid(BLUE), whole = true), c.t, cut = true)
        c.frame()
        assertArrayEquals("premise: the cover shown mid scene leaves the photo latched", shaded(p), c.paint())
        c.run.wake(c.t, true)
        val w = checkNotNull(c.run.zoom)
        assertFalse("with a cover shown the wake keeps no ground", c.run.wakeGround.keep)
        assertEquals("the wake draws color.bg under the bands", listOf(Ink.bg.toArgb()), paint { drawRect(Ink.bg); with(c.g) { wake(c.e, c.d, c.t, c.run.wakeGround, w.alpha(NpWakeBand.Art, c.t)) } }.distinct())
    }

    @Test
    fun saverBlurLaysThePhotosFrameAndBlurOffLaysThePhotoSharp() {
        val p = photo(RED)
        val f = built(BLUE)
        val on = Rig(blur = true)
        on.made = f
        on.d.set(p, on.t, cut = true)
        on.show()
        assertArrayEquals("SAVER BLUR on lays the photo's frame", shaded(f), on.paint())
        val off = Rig()
        off.made = f
        off.d.set(p, off.t, cut = true)
        off.show()
        assertArrayEquals("SAVER BLUR off lays the photo sharp", shaded(p), off.paint())
    }

    @Test
    fun saverBlurLeavesTheCoverBlurAndNoPictureSharp() {
        val f = built(BLUE)
        val cover = NpPicture(solid(RED), whole = true)
        val r = Rig(blur = true)
        r.made = f
        r.d.set(cover, r.t, cut = true)
        r.show()
        assertArrayEquals("the cover blur takes no frame", shaded(cover), r.paint())
        val none = Rig(blur = true)
        none.made = f
        none.show()
        assertEquals("no picture takes no frame", listOf(Ink.bg.toArgb()), none.paint().distinct())
    }

    @Test
    fun theShowWithNoFrameDrawsColorBgAndAFrameLandingLaterLaysAtOnceWithNoLeg() {
        val r = Rig(blur = true)
        r.d.set(photo(RED), r.t, cut = true)
        r.show()
        assertEquals("the show with no frame draws color.bg", listOf(Ink.bg.toArgb()), r.paint().distinct())
        r.to(r.t + FRAME_MS * LATE_FRAMES)
        assertEquals("premise: the show's gap still runs", SaverStage.Gap, r.stage())
        assertEquals("color.bg holds until the frame lands", listOf(Ink.bg.toArgb()), r.paint().distinct())
        val f = built(BLUE)
        r.made = f
        r.frame()
        assertArrayEquals("the frame landing lays at once at full alpha", shaded(f), r.paint())
    }

    @Test
    fun aNewFrameMidSceneHoldsTheLaidGroundAndCutsInAtTheNextSceneStart() {
        val r = Rig(blur = true)
        val f1 = built(RED)
        val f2 = built(BLUE)
        r.made = f1
        r.d.set(photo(GREEN), r.t, cut = true)
        r.show()
        r.scene("premise: the first scene runs")
        r.nextScene("premise: the second scene runs")
        assertArrayEquals("premise: the second scene's first step finds the same frame", shaded(f1), r.paint())
        r.to(r.t + FRAME_MS)
        r.d.set(photo(RED), r.t, cut = true)
        r.made = f2
        r.frame()
        assertArrayEquals("a new frame mid scene holds the laid ground", shaded(f1), r.paint())
        r.nextScene("premise: the third scene runs")
        assertArrayEquals("the new frame lays at the next scene's start", shaded(f2), r.paint())
    }

    @Test
    fun aPhotoLeavingMidSceneDropsTheStoresFrameAndTheLaidFrameHoldsToTheNextLatch() {
        val r = Rig(blur = true)
        val f = built(BLUE)
        val cover = NpPicture(solid(RED), whole = true)
        r.made = f
        r.d.set(photo(GREEN), r.t, cut = true)
        r.show()
        r.scene("premise: the first scene runs")
        r.d.set(cover, r.t, cut = true)
        r.made = null
        r.frame()
        assertArrayEquals("the laid frame holds when its photo leaves", shaded(f), r.paint())
        r.nextScene("premise: the next scene runs")
        assertArrayEquals("the next latch lays the sharp source", shaded(cover), r.paint())
    }

    @Test
    fun aTrackChangeDrawsTheSharpPhotoThroughTheInterludeAndCrossfadesTheFrameInAtBlack() {
        val r = Rig(blur = true)
        val p = photo(RED)
        val f = built(BLUE)
        r.made = f
        r.d.set(p, r.t, cut = true)
        r.show()
        r.scene("premise: the first scene runs")
        r.cut()
        r.ready()
        r.until("premise: now playing holds") { r.stage() == SaverStage.Hold }
        assertTrue("premise: the content leg ended", r.t >= r.e.npZoom() + contentDelay + contentMs)
        assertArrayEquals("the interlude draws the sharp photo", shaded(p), r.paint())
        r.until("premise: the interlude goes black") { r.stage() == SaverStage.Black }
        val at = r.t
        r.to(at + fade / 2 + FRAME_MS)
        assertEquals("premise: still black", SaverStage.Black, r.stage())
        val k = ((r.t - at) * NP_OPAQUE / fade).toInt()
        near("at Black the frame crossfades in over the sharp photo", mixed(shaded(p), shaded(f), k), r.paint())
        r.to(at + fade)
        assertArrayEquals("the pair ends on the frame", shaded(f), r.paint())
    }

    @Test
    fun aFrameLatePastTheInterludeHoldsTheSharpPhotoAndCrossfadesWhenItLands() {
        val r = Rig(blur = true)
        val p = photo(RED)
        r.d.set(p, r.t, cut = true)
        r.show()
        r.scene("premise: the first scene runs")
        r.cut()
        r.ready()
        r.until("premise: the interlude ends") { r.e.startAt < 0 }
        assertArrayEquals("past the interlude with no frame the sharp photo holds", shaded(p), r.paint())
        val f = built(BLUE)
        r.made = f
        r.frame()
        val at = r.t
        assertArrayEquals("the late frame starts its crossfade under the sharp photo", shaded(p), r.paint())
        r.to(at + fade / 2)
        near("the late frame crossfades in over the sharp photo", mixed(shaded(p), shaded(f), ((r.t - at) * NP_OPAQUE / fade).toInt()), r.paint())
        r.to(at + fade)
        assertArrayEquals("the pair ends on the frame", shaded(f), r.paint())
    }

    @Test
    fun theInterludesFirstLayFollowsTheContentLegOrLandsOverTheBackdropFade() {
        val r = Rig()
        r.d.set(photo(RED), r.t, cut = true)
        r.show()
        r.scene("premise: the first scene runs")
        r.cut()
        assertEquals("premise: the cut's own frame lays nothing yet", listOf(Ink.black.toArgb()), r.paint().distinct())
        r.to(r.t + FRAME_MS)
        assertEquals("the first lay after the cut takes the content leg, alpha 0 in the cut", listOf(Ink.bg.toArgb()), r.paint().distinct())
        val late = Rig()
        late.show()
        late.scene("premise: the first scene runs")
        late.cut()
        late.ready()
        late.to(late.e.npZoom() + contentDelay)
        val p = photo(BLUE)
        late.d.set(p, late.t, cut = true)
        late.frame()
        late.to(late.t + FRAME_MS)
        val at = late.t
        assertEquals("a first lay past the content delay lands at alpha 0", listOf(Ink.bg.toArgb()), late.paint().distinct())
        late.to(at + backdropFade / 2)
        near("and comes in over motion.backdropFade", mixed(fill(Ink.bg), shaded(p), legA(late.t - at)), late.paint())
        late.to(at + backdropFade)
        assertArrayEquals("the landing ends on the laid picture", shaded(p), late.paint())
    }

    @Test
    fun theStagedShowBlendsTheFrameInAsNowPlayingsContentFades() {
        val r = Rig(blur = true, staged = true)
        val p = photo(RED)
        val f = built(BLUE)
        r.made = f
        r.d.set(p, r.t, cut = true)
        r.show()
        val t16 = r.run.t16At
        assertTrue("premise: the show is staged", t16 >= 0)
        val bd = paint { npBackdrop(r.d.layers(t16), 0f) }
        assertArrayEquals("the staged show starts on now playing's backdrop", bd, paint { with(r.g) { staged(r.d, t16, t16, true, true) } })
        r.to(t16 + fade / 2)
        val a = NP_OPAQUE - t16Parts(r.t - t16).content
        near("the laid frame comes in as the content fades", mixed(bd, shaded(f), a), paint { with(r.g) { staged(r.d, r.t, t16, true, true) } })
    }

    @Test
    fun theWakeBlendsTheFrameOutAsTheArtComesInAndKeepsTheLaidGroundThroughTheZoom() {
        val r = Rig(blur = true)
        val p = NpPicture(bands(SIDE, SIDE))
        val store = SaverFrames(onMade = {})
        store.tick(p, SIDE, SIDE, true, npScale(), Dispatchers.Unconfined)
        val f = checkNotNull(store.of(p)) { "premise: the store builds the photo's frame inline" }
        r.run.store = store
        r.made = f
        r.d.set(p, r.t, cut = true)
        r.show()
        r.scene("premise: the first scene runs")
        assertArrayEquals("premise: the frame is laid", shaded(f), r.paint())
        r.run.wake(r.t, true)
        val z = checkNotNull(r.run.zoom)
        assertTrue("the wake keeps the laid frame, blurred", r.run.wakeGround.keep && r.run.wakeGround.blur)
        fun wake(at: Long) = paint { drawRect(Ink.bg); with(r.g) { wake(r.e, r.d, at, r.run.wakeGround, z.alpha(NpWakeBand.Art, at)) } }
        assertArrayEquals("the zoom starts on the frame", shaded(f), wake(z.t0))
        assertArrayEquals("the art in, the frame is out and the sharp photo shows", shaded(p), wake(z.end()))
    }

    @Test
    fun aPictureLandingInTheShowsGapWaitsForTheSecondScene() {
        val r = Rig()
        val red = photo(RED)
        val blue = photo(BLUE)
        r.d.set(red, r.t, cut = true)
        r.show()
        r.to(r.t + FRAME_MS)
        assertEquals("premise: the show's gap runs", SaverStage.Gap, r.stage())
        r.d.set(blue, r.t, cut = true)
        r.frame()
        r.scene("premise: the first scene runs")
        assertArrayEquals("the show marks its scene latched, so the first Scene step keeps the laid picture", shaded(red), r.paint())
        r.nextScene("premise: the second scene runs")
        assertArrayEquals("the new picture lays at the second scene", shaded(blue), r.paint())
    }

    @Test
    fun aFrameLandingDuringTheStagedShowWaitsForItsFadeToEnd() {
        val r = Rig(blur = true, staged = true)
        val f = built(BLUE)
        r.d.set(photo(RED), r.t, cut = true)
        r.show()
        val t16 = r.run.t16At
        assertTrue("premise: the show is staged", t16 >= 0)
        r.to(t16 + fade / 4)
        r.made = f
        r.frame()
        r.to(t16 + fade / 2)
        val bd = paint { npBackdrop(r.d.layers(r.t), 0f) }
        val a = NP_OPAQUE - t16Parts(r.t - t16).content
        near("a frame landing in the staged show is not laid, so color.bg comes in at one less content", mixed(bd, fill(Ink.bg), a), paint { with(r.g) { staged(r.d, r.t, t16, true, true) } })
        r.to(t16 + fade + FRAME_MS)
        assertArrayEquals("the frame lays once the show's fade ends", shaded(f), r.paint())
    }

    @Test
    fun anUnlaidFrameTheStoreNoLongerHoldsIsDroppedBeforeTheNextLatch() {
        val r = Rig(blur = true)
        val f1 = built(RED)
        val f2 = built(BLUE)
        r.made = f1
        r.d.set(photo(GREEN), r.t, cut = true)
        r.show()
        r.scene("premise: the first scene runs")
        r.d.set(photo(RED), r.t, cut = true)
        r.made = f2
        r.frame()
        assertArrayEquals("premise: the second photo's frame waits for the latch", shaded(f1), r.paint())
        r.d.set(photo(BLUE), r.t, cut = true)
        r.made = null
        r.frame()
        assertArrayEquals("the laid frame holds while the third photo has no frame", shaded(f1), r.paint())
        r.nextScene("premise: the next scene runs")
        assertEquals("the latch lays no frame the store dropped, so color.bg shows until the third photo's frame lands", listOf(Ink.bg.toArgb()), r.paint().distinct())
    }

    @Test
    fun theFrameIsTheCoverBlurOfThePhotosWindowCropAtAnOffCenterFocus() {
        val img = ramp(SIDE, WIDE)
        val p = NpPicture(img, NpFocus(0.5f, 0f))
        val s = npScale()
        val f = checkNotNull(saverFrame(p, SIDE, SIDE, s))
        assertTrue("the frame is whole", f.whole)
        fun grid(y0: Int): IntArray {
            val px = IntArray(SIDE * SIDE)
            img.readPixels(px, 0, y0, SIDE, SIDE)
            val g = checkNotNull(CoverBlur.cover(px, SIDE, SIDE, SIDE, SIDE, s))
            return IntArray(g.px.size) { g.px[it] or (0xFF shl ALPHA) }
        }
        val got = IntArray(f.image.width * f.image.height)
        f.image.readPixels(got)
        val top = grid(0)
        assertFalse("premise: the center crop blurs to another grid", top.contentEquals(grid((WIDE - SIDE) / 2)))
        assertArrayEquals("the frame is the cover blur of the focus crop", top, got)
    }

    private fun npScale() = scale(Window(W, H, SDK, NONE, NONE, NONE, NONE, NONE), Nav.None, Surface.NowPlaying)

    private companion object {
        const val SIDE = 24
        const val WIDE = 60
        const val BAND = 6
        const val GRID = 6
        const val LEVELS = 255
        const val START = 1000L
        const val SEED = 7L
        const val FRAME_MS = 16L
        const val MAX_FRAMES = 20_000
        const val LATE_FRAMES = 3
        const val TOL = 3
        const val ALPHA = 24
        const val SHIFT_R = 16
        const val SHIFT_G = 8
        const val BYTE = 0xFF
        const val ONE = 65536L
        const val W = 720
        const val H = 1280
        const val SDK = 35
        const val TITLE = "We Rode At Night"
        const val ARTIST = "Veneen"
        const val ALBUM = "Fieldwork"
        val NONE = Insets(0, 0, 0, 0)
        val RED = Color(0xFFC03020)
        val BLUE = Color(0xFF2040C0)
        val GREEN = Color(0xFF30A040)
    }
}
