package net.seilent.funekit.screens.music.nowplaying

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import net.seilent.funekit.Fonts
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Roles
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.gen.TokBoard
import net.seilent.funekit.kit.Chrome
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.Word
import net.seilent.funekit.kit.roleStyle
import net.seilent.funekit.kit.word
import net.seilent.funekit.api.PlayerState
import net.seilent.funekit.px
import net.seilent.funekit.kit.StatusText
import net.seilent.funekit.kit.StatusState
import net.seilent.funekit.kit.statusRow
import net.seilent.funekit.kit.statusLine
import net.seilent.funekit.kit.StatusInk
import net.seilent.funekit.kit.Play
import net.seilent.funekit.kit.npStatus
import net.seilent.funekit.kit.motion.MoveForms
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.motion.NpForm
import net.seilent.funekit.kit.motion.Part
import net.seilent.funekit.kit.motion.PageMove
import net.seilent.funekit.kit.motion.Prop
import net.seilent.funekit.kit.motion.npInk
import net.seilent.funekit.kit.np.NP_OPAQUE
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.np.NpWakeBand
import net.seilent.funekit.kit.saver.SaverStage
import net.seilent.funekit.kit.saver.SaverZoom
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.HomeMove
import net.seilent.funekit.kit.stack.HomePaint
import net.seilent.funekit.kit.stack.HomeSide
import net.seilent.funekit.kit.stack.MovePaint
import net.seilent.funekit.kit.stack.PageKind
import net.seilent.funekit.kit.stack.PagePaint
import net.seilent.funekit.kit.stack.PageSide
import net.seilent.funekit.kit.stack.Turn
import net.seilent.funekit.scale
import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.Row
import net.seilent.funekit.screens.posture.Fold
import net.seilent.funekit.screens.saver.wakeOps
import net.seilent.funekit.screens.saver.wakeXf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class NpMoveTest {
    private val none = Insets(0, 0, 0, 0)
    private val s = scale(Window(720, 1280, 35, none, none, none, none, none, null), Nav.None, Surface.NowPlaying)
    private val forms = MoveForms.board(TokBoard.a105).copy(leaveFade = true)

    private class Fill(val c: Color) : PagePaint {
        override val chrome: Chrome? = null
        override val header: Word? = null
        override val item = -1
        override val grounded = false
        override val kind = PageKind.Plain
        override val top = 0
        override val bottom = 1280
        override val count = 0

        override fun rowY(i: Int) = 0

        override fun DrawScope.ground(leave: Float, arrive: Float) = Unit

        override fun DrawScope.row(i: Int, y: Int, now: Long, rec: DrawRecord?, name: String) = Unit

        override fun DrawScope.rest(now: Long, rec: DrawRecord?, name: String) = drawRect(c, Offset.Zero, size)
    }

    private class Home(private val pane: Edges?) : HomePaint {
        override val quickplay = false

        override fun peekAlpha(at: Long) = 0f

        override fun baseline(item: Int) = 0f

        override fun DrawScope.peek(alpha: Float, now: Long, rec: DrawRecord?) = Unit

        override fun DrawScope.home(look: HomeMove, now: Long, rec: DrawRecord?) = drawRect(Color.White, Offset.Zero, size)

        override fun frontPane() = pane

        override fun DrawScope.front(now: Long) = drawRect(Color.Green, Offset.Zero, size)
    }

    private class Run(val move: PageMove, val paint: MovePaint)

    private fun run(k: MoveKind, form: NpForm, home: HomePaint): Run {
        val move = PageMove()
        val paint = MovePaint(move)
        paint.npForm = form
        val np = PageSide(s, Fill(Color.Red))
        val t = if (k == MoveKind.T7) Turn(k, null, "np", false) else Turn<String>(k, "np", null, true)
        val e = paint.ends(t, HomeSide(s, home, 0f), if (k == MoveKind.T8) np else null, if (k == MoveKind.T7) np else null, forms)
        move.start(k, 0, e, forms)
        return Run(move, paint)
    }

    private fun draw(r: Run, now: Long): Bitmap {
        val img = ImageBitmap(720, 1280)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(720f, 1280f)) {
            drawRect(Color.Black, Offset.Zero, size)
            with(r.paint) { drawMove(now, null) }
        }
        return img.asAndroidBitmap()
    }

    private fun Bitmap.red(x: Int, y: Int) = (getPixel(x, y) shr 16) and 0xFF

    private fun Bitmap.green(x: Int, y: Int) = (getPixel(x, y) shr 8) and 0xFF

    private fun Bitmap.blue(x: Int, y: Int) = getPixel(x, y) and 0xFF

    private fun boxDiffer(a: Bitmap, b: Bitmap, box: Edges): Int = (maxOf(0, box.y0) until box.y1).sumOf { y ->
        (maxOf(0, box.x0) until box.x1).count { x ->
            Math.abs(a.red(x, y) - b.red(x, y)) > LAND_DELTA || Math.abs(a.green(x, y) - b.green(x, y)) > LAND_DELTA || Math.abs(a.blue(x, y) - b.blue(x, y)) > LAND_DELTA
        }
    }

    @Test
    fun theRingFormTurnsNowPlayingInAfterTheDark() {
        val r = run(MoveKind.T7, NpForm.Ring, Home(null))
        val b = draw(r, 1000)
        assertEquals(255, b.red(360, 640))
        assertEquals(0, b.blue(360, 640))
    }

    @Test
    fun theFrontFormDrawsThePaneAndThenItsTurnedCopyInsteadOfNowPlaying() {
        val r = run(MoveKind.T7, NpForm.Front, Home(Edges(0, 0, 720, 1280)))
        assertEquals(255, draw(r, 0).green(360, 640))
        val turned = draw(r, 200)
        assertTrue((0 until 720 step 40).any { turned.green(it, 640) > 0 })
        assertEquals(0, turned.red(360, 640))
    }

    @Test
    fun t8TurnsNowPlayingOutThenBringsHomeUnderIn() {
        val r = run(MoveKind.T8, NpForm.Page, Home(null))
        assertTrue((0 until 720 step 40).any { draw(r, 100).let { b -> b.red(it, 640) > 0 && b.blue(it, 640) == 0 } })
        val gone = draw(r, 200)
        assertEquals(0, gone.red(360, 640))
        val home = draw(r, 900)
        assertEquals(255, home.blue(360, 640))
    }

    @Test
    fun t8FrontBringsTheQuickplayFrontInNotHome() {
        val r = run(MoveKind.T8, NpForm.Front, Home(Edges(0, 0, 720, 1280)))
        val b = draw(r, 900)
        assertEquals(255, b.green(360, 640))
        assertEquals(0, b.blue(360, 640))
    }

    @Test
    fun theRestDrawsTheFocusedRingOnlyWhenTheFocusIsShown() {
        val g = NpLayout(s)
        val density = Density(1f)
        val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
        val m = NowPlayingModel()
        m.sync(NpShown.of(listOf(Row(1, Kind.Song, "Song", "Artist", null, durationMs = 180000))), 0)
        m.down(g, g.ringCxU(1), g.ringYU, 0)
        m.tap(g, 10)
        assertEquals(1, m.ring)
        assertTrue(!m.titleFocus)
        val now = 1000L
        assertEquals(0f, m.press[1].look(now.toFloat()), 0f)
        val inks = NpInks(NpMeasure(g, TextMeasurer(fonts, density, LayoutDirection.Ltr), fonts, density, null), m)
        fun rest(hide: Boolean): Bitmap {
            val paint = NpPaint(g, m, listOf(npFlat(g) to inks), { null }, Color.Red, { hide })
            val img = ImageBitmap(720, 1280)
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(img), Size(720f, 1280f)) {
                drawRect(Color.Black, Offset.Zero, size)
                with(paint) { rest(now, null, "np") }
            }
            return img.asAndroidBitmap()
        }
        val r = g.ringD / 2f - (g.ringStroke + g.ringStrokeFocused) / 2f
        val x = Math.round(g.ringCx(1) - r - 0.5f)
        val y = g.ringCy
        val shown = rest(false)
        val hidden = rest(true)
        assertTrue("the focused stroke inks $x, $y", shown.green(x, y) > 0)
        assertEquals("the idle stroke leaves $x, $y", 0, hidden.green(x, y))
        assertNotEquals(shown.getPixel(x, y), hidden.getPixel(x, y))
    }

    @Test
    fun theMoveDrawsEachPartOfASplitPageInItsOwnHalf() {
        val w = Window(1080, 2520, 35, none, none, none, none, none, null)
        val flat = NpLayout(scale(w, Nav.None, Surface.NowPlaying))
        val split = NpSplit.of(w, Nav.None, Fold(1260, 1260), 0)
        assertNotNull(split)
        val density = Density(1f)
        val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
        val m = NowPlayingModel()
        m.sync(NpShown.of(listOf(Row(1, Kind.Song, "Song", "Artist", null, durationMs = 180000))), 0)
        val halves = split!!.halves.map { h -> h to NpInks(NpMeasure(h.g, TextMeasurer(fonts, density, LayoutDirection.Ltr), fonts, density, null), m) }
        val paint = NpPaint(flat, m, halves, { null }, Color.Red)
        val parts = listOf(
            Part.NpStatus, Part.NpArtist, Part.NpAlbum, Part.NpIn, Part.NpBar, Part.NpTimeL, Part.NpTimeR, Part.NpTitle, Part.NpNext,
            Part.NpShuffle, Part.NpRings, Part.NpRing,
        )
        val now = 1000L
        fun frame(block: DrawScope.() -> Unit): Bitmap {
            val img = ImageBitmap(1080, 2520)
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(img), Size(1080f, 2520f)) {
                drawRect(Color.Black, Offset.Zero, size)
                block()
            }
            return img.asAndroidBitmap()
        }
        val rest = frame { with(paint) { rest(now, null, "np") } }
        val moved = frame { with(paint) { for (p in parts) npPart(p, now, null) } }
        val low = split.lower
        val x = low.x + low.g.ringCx(0) - low.g.ringD / 2 + low.g.ringStroke / 2
        val y = low.y - low.dy + low.g.ringCy
        assertTrue("the lower ring inks $x, $y at rest", rest.red(x, y) > 0)
        assertEquals("the moved lower ring at $x, $y", rest.getPixel(x, y), moved.getPixel(x, y))
        val fx = flat.ringCx(0) - flat.ringD / 2 + flat.ringStroke / 2
        assertEquals("nothing at the flat ring place $fx, ${flat.ringCy}", rest.getPixel(fx, flat.ringCy), moved.getPixel(fx, flat.ringCy))
        val up = split.upper
        val ring = paint.npRing()
        assertEquals(up.x + up.g.ringRect.x0, ring.x0)
        assertEquals(up.y + up.g.ringRect.y0, ring.y0)
    }

    @Test
    fun theStillBackRingOfASplitPageDrawsWholeInItsUpperHalf() {
        val w = Window(1080, 2520, 35, none, none, none, none, none, null)
        val flat = NpLayout(scale(w, Nav.None, Surface.NowPlaying))
        val split = NpSplit.of(w, Nav.None, Fold(1260, 1260), 0)
        assertNotNull(split)
        val density = Density(1f)
        val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
        val m = NowPlayingModel()
        m.sync(NpShown.of(listOf(Row(1, Kind.Song, "Song", "Artist", null, durationMs = 180000))), 0)
        val halves = split!!.halves.map { h -> h to NpInks(NpMeasure(h.g, TextMeasurer(fonts, density, LayoutDirection.Ltr), fonts, density, null), m) }
        val paint = NpPaint(flat, m, halves, { null }, Color.Red)
        val up = split.upper
        val g = up.g
        val pad = maxOf(-g.ringRect.x0, -g.ringRect.y0)
        val ox = pad + up.x
        val oy = pad + up.y - up.dy
        val img = ImageBitmap(ox + g.ringRect.x1, oy + g.ringRect.y1)
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(img), Size(img.width.toFloat(), img.height.toFloat())) {
            drawRect(Color.Black, Offset.Zero, size)
            translate(pad.toFloat(), pad.toFloat()) { with(paint) { npStillRing(REST_MS, null) } }
        }
        val b = img.asAndroidBitmap()
        val arc = (g.backSize - g.backStroke) / 2
        val left = g.backCx - arc
        val top = g.backCy - arc
        assertTrue("premise: the arc points $left and $top lie left of and above the upper half's origin", left < 0 && top < 0)
        val why = "the split page's upper ring is the same whole layer as the flat page's, uncut by its half (funeOS player/ui/app.cpp App::np_ring_render :34779-34801, v0.4.5; funeOS player/ui/app.cpp App::np_ops :35571-35594, v0.4.5)"
        assertEquals("the split page's still ring's top arc at local y $top is white: $why", 255.0, b.red(ox + g.backCx, oy + top).toDouble(), INK_DELTA)
        assertEquals("the split page's still ring's left arc at local x $left is white: $why", 255.0, b.red(ox + left, oy + g.backCy).toDouble(), INK_DELTA)
    }

    private fun statusInk(battery: Int): StatusInk {
        val box = npStatus(s)
        val line = statusLine(s, box)
        val density = Density(1f)
        val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
        val style = roleStyle(Roles.time, s, density, Ink.white, Tok.alpha_full).merge(Fonts.style(Roles.time, line.textPx, density, Roles.time.tracking * s.ppu))
        val percent = TextMeasurer(fonts, density, LayoutDirection.Ltr).word("$battery%", Roles.time, style, fonts, density, null, s.board.fontHanMinPx)
        return StatusInk(StatusState("", battery, false, Play.Playing, false, -1, -1), StatusText(null, percent, null), line, s, box)
    }

    private fun npPaint(status: StatusInk?, accentOff: Boolean = false): NpPaint {
        val g = NpLayout(s)
        val density = Density(1f)
        val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
        val m = NowPlayingModel()
        m.feed(PlayerState(queueSize = 1, index = 0, track = 1, playing = true))
        m.sync(NpShown.of(listOf(Row(1, Kind.Song, "Song", "Artist", null, durationMs = 180000))), 0)
        m.resetFocus(0)
        val inks = NpInks(NpMeasure(g, TextMeasurer(fonts, density, LayoutDirection.Ltr), fonts, density, null), m)
        return NpPaint(g, m, listOf(npFlat(g) to inks), { null }, Color.Red, status = { status }, accentOff = accentOff)
    }

    private fun npRun(k: MoveKind, paint: PagePaint): Run {
        val move = PageMove()
        val mp = MovePaint(move)
        mp.npForm = NpForm.Page
        val np = PageSide(s, paint)
        val page = PageSide(s, Fill(Color.Blue))
        val t = if (k == MoveKind.T7) Turn(k, "page", "np", false) else Turn(k, "np", "page", true)
        val e = mp.ends(t, HomeSide(s, Home(null), 0f), if (k == MoveKind.T7) page else np, if (k == MoveKind.T7) np else page, forms)
        move.start(k, 0, e, forms)
        return Run(move, mp)
    }

    private fun band(b: Bitmap): List<Int> {
        val box = npStatus(s)
        val x0 = px(box.left, s.ppu)
        return (px(box.top, s.ppu) until px(box.top + box.height, s.ppu)).flatMap { y -> (x0 until s.widthPx).map { x -> b.getPixel(x, y) } }
    }

    private fun drawWith(r: Run, now: Long, over: DrawScope.() -> Unit): Bitmap {
        val img = ImageBitmap(720, 1280)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(720f, 1280f)) {
            drawRect(Color.Black, Offset.Zero, size)
            with(r.paint) { drawMove(now, null) }
            over()
        }
        return img.asAndroidBitmap()
    }

    @Test
    fun theStatusRowStepsInOnTheNowPlayingPlaneAtTheT7StatusStep() {
        val ink = statusInk(HALF_BATTERY)
        val rowed = npRun(MoveKind.T7, npPaint(ink))
        val bare = npRun(MoveKind.T7, npPaint(null))
        assertEquals("no status row before the step", band(draw(bare, STEP_MS - 1)), band(draw(rowed, STEP_MS - 1)))
        assertNotEquals("the status row at the step", band(draw(bare, STEP_MS)), band(draw(rowed, STEP_MS)))
        assertEquals("at rest the band is the row drawn alone", band(drawWith(bare, REST_MS) { statusRow(ink, Color.Red, false, 1f) }), band(draw(rowed, REST_MS)))
    }

    @Test
    fun aT8DrawsNoStatusRowInAnyFrame() {
        val ink = statusInk(HALF_BATTERY)
        val rowed = npRun(MoveKind.T8, npPaint(ink))
        val bare = npRun(MoveKind.T8, npPaint(null))
        assertNotEquals("premise: the ink draws in the band", band(draw(bare, 0L)), band(drawWith(bare, 0L) { statusRow(ink, Color.Red, false, 1f) }))
        val end = rowed.move.endAt
        for (t in (0L..end step FRAME_MS) + end) {
            assertEquals("no status row at $t (funeOS player/ui/pagemove.cpp PageMove::t8_legs :780, player/ui/app.cpp App::np_ops :35601-35605, v0.4.5)", band(draw(bare, t)), band(draw(rowed, t)))
        }
    }

    @Test
    fun aT8BackRingDrawsUnpressedWithItsFocusShown() {
        val g = NpLayout(s)
        val density = Density(1f)
        val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
        val m = NowPlayingModel()
        m.feed(PlayerState(queueSize = 1, index = 0, track = 1, playing = true))
        m.sync(NpShown.of(listOf(Row(1, Kind.Song, "Song", "Artist", null, durationMs = 180000))), 0)
        val inks = NpInks(NpMeasure(g, TextMeasurer(fonts, density, LayoutDirection.Ltr), fonts, density, null), m)
        val paint = NpPaint(g, m, listOf(npFlat(g) to inks), { null }, Color.Red, { true })
        m.down(g, 1f, 1f, 900L)
        fun disc(block: DrawScope.() -> Unit): Int {
            val img = ImageBitmap(720, 1280)
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(img), Size(720f, 1280f), block)
            return img.asAndroidBitmap().getPixel(g.backCx, g.backCy + g.backSize / 2 - g.backStroke - 2) ushr 24
        }
        assertTrue("premise: the held back ring draws its press disc", disc { with(paint) { npPart(Part.NpRing, 1000L, null) } } > 0)
        assertEquals("the T8 ring draws no press over a held back", 0, disc { with(paint) { npStillRing(1000L, null) } })
        fun backs(block: DrawScope.(DrawRecord) -> Unit): List<Float> {
            val out = ArrayList<Float>()
            val rec = Proxy.newProxyInstance(DrawRecord::class.java.classLoader, arrayOf(DrawRecord::class.java)) { _, f, a ->
                if ((f.name == "ring" || f.name.startsWith("ring-")) && a[0] == "np.back") out += a[3] as Float
                (a?.lastOrNull() as? Function0<*>)?.invoke()
                null
            } as DrawRecord
            val img = ImageBitmap(720, 1280)
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(img), Size(720f, 1280f)) { block(rec) }
            return out
        }
        assertEquals("premise: the live ring with the focus hidden draws at alpha.mid", listOf(Tok.alpha_mid), backs { rec -> with(paint) { npPart(Part.NpRing, 1000L, rec) } })
        assertEquals("the T8 ring draws unpressed with its focus shown (funeOS player/ui/app.cpp np_ring_render :34779-34801, v0.4.5)", listOf(Tok.alpha_full), backs { rec -> with(paint) { npStillRing(1000L, rec) } })
    }

    @Test
    fun theStillBackRingDrawsWholeWhereItsRectLeavesTheScreen() {
        val g = NpLayout(s)
        val paint = npPaint(null)
        val pad = maxOf(-g.ringRect.x0, -g.ringRect.y0)
        val img = ImageBitmap(pad + g.ringRect.x1, pad + g.ringRect.y1)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(img.width.toFloat(), img.height.toFloat())) {
            drawRect(Color.Black, Offset.Zero, size)
            translate(pad.toFloat(), pad.toFloat()) { with(paint) { npStillRing(REST_MS, null) } }
        }
        val b = img.asAndroidBitmap()
        val arc = (g.backSize - g.backStroke) / 2
        val left = g.backCx - arc
        val top = g.backCy - arc
        val full = g.backCx + (g.backSize - g.backStroke - g.backStrokeIdle) / 2
        assertTrue("premise: the arc points $left and $top lie left of and above the page origin", left < 0 && top < 0)
        val why = "funeOS draws the ring at x 0, y 0 of its own s by s layer with hide_focus false, so its clip is the layer and its stroke and alpha are full (funeOS player/ui/app.cpp App::np_ring_render :34784-34800, v0.4.5; funeOS player/ui/detail.cpp back_ring_clip :124-129, v0.4.5; funeOS player/ui/detail.cpp draw_back_ring :131-143, v0.4.5)"
        assertEquals("the still ring's left arc at local x $left is white: $why", 255.0, b.red(pad + left, pad + g.backCy).toDouble(), INK_DELTA)
        assertEquals("the still ring's top arc at local y $top is white: $why", 255.0, b.red(pad + g.backCx, pad + top).toDouble(), INK_DELTA)
        assertEquals("the still ring's full stroke at local x $full is white: $why", 255.0, b.red(pad + full, pad + g.backCy).toDouble(), INK_DELTA)
    }

    @Test
    fun theRestCutsTheBackRingAtTheScreenOrigin() {
        val g = NpLayout(s)
        val paint = npPaint(null)
        val pad = maxOf(-g.ringRect.x0, -g.ringRect.y0)
        fun shot(block: DrawScope.() -> Unit): Bitmap {
            val img = ImageBitmap(pad + g.ringRect.x1, pad + g.ringRect.y1)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(img.width.toFloat(), img.height.toFloat())) {
                drawRect(Color.Black, Offset.Zero, size)
                translate(pad.toFloat(), pad.toFloat()) { block() }
            }
            return img.asAndroidBitmap()
        }
        val x = pad + g.backCx - (g.backSize - g.backStroke) / 2
        val y = pad + g.backCy
        val rx = pad + g.backCx + (g.backSize - g.backStrokeIdle) / 2
        assertTrue("premise: the still ring inks its left arc at $x, $y", shot { with(paint) { npStillRing(REST_MS, null) } }.red(x, y) > 0)
        val drawn = shot { with(paint) { rest(REST_MS, null, "np") } }
        assertTrue("premise: the rest draws its back ring, its right arc inks at $rx, $y", drawn.red(rx, y) > 0)
        assertEquals("the rest cuts the back ring at the screen origin, as funeOS draws kNpBackRing at its own x and y inside back_ring_clip (funeOS player/ui/nowplaying.cpp NowPlaying::render :1678, v0.4.5; funeOS player/ui/detail.cpp back_ring_clip :124-129, v0.4.5)", 0, drawn.red(x, y))
    }

    @Test
    fun aT7DrawsTheBackRingAsItsWholeStillLayer() {
        val g = NpLayout(s)
        val paint = npPaint(null)
        val r = npRun(MoveKind.T7, paint)
        val at = npInk() + T7_RING_MS
        val v = r.move
        assertEquals("premise: the ring is unturned at $at", 0f, v.at(Part.NpRing, Prop.R, at), 0f)
        val a = v.at(Part.NpRing, Prop.A, at)
        assertTrue("premise: the ring alpha $a at $at is above alpha.mid", a > Tok.alpha_mid)
        val ring = paint.npRing()
        val cx = ((ring.x0 + ring.x1) / 2).toFloat()
        val cy = ((ring.y0 + ring.y1) / 2).toFloat()
        val k = v.at(Part.NpRing, Prop.S, at)
        val dx = v.at(Part.NpRing, Prop.X, at)
        val dy = v.at(Part.NpRing, Prop.Y, at)
        fun screen(lx: Int, ly: Int) = Pair((cx + dx + k * (lx + 0.5f - cx)).toInt(), (cy + dy + k * (ly + 0.5f - cy)).toInt())
        val left = g.backCx - (g.backSize - g.backStroke) / 2
        assertTrue("premise: the arc point $left lies left of the page origin", left < 0)
        val (lx, ly) = screen(left, g.backCy)
        val (fx, fy) = screen(g.backCx + (g.backSize - g.backStroke - g.backStrokeIdle) / 2, g.backCy)
        val b = draw(r, at)
        val ink = Math.round(255 * a).toDouble()
        val why = "(funeOS player/ui/app.cpp App::np_ring_render :34779-34801, v0.4.5; funeOS player/ui/app.cpp App::np_ops :35571-35594, :35685, v0.4.5; funeOS player/ui/detail.cpp draw_back_ring :131-143, v0.4.5)"
        for ((name, c) in listOf("red" to b.red(lx, ly), "green" to b.green(lx, ly), "blue" to b.blue(lx, ly))) {
            assertEquals("the T7 back ring's left arc at $lx, $ly is the whole still layer, white at full alpha ($name) $why", ink, c.toDouble(), INK_DELTA)
        }
        for ((name, c) in listOf("red" to b.red(fx, fy), "green" to b.green(fx, fy), "blue" to b.blue(fx, fy))) {
            assertEquals("the T7 back ring's full stroke at $fx, $fy is the still layer's, white at full alpha ($name) $why", ink, c.toDouble(), INK_DELTA)
        }
    }

    @Test
    fun aT7OnASplitPageLandsOnTheBackRingItsLastFrameDrew() {
        val w = Window(1080, 2520, 35, none, none, none, none, none, null)
        val ws = scale(w, Nav.None, Surface.NowPlaying)
        val split = NpSplit.of(w, Nav.None, Fold(1260, 1260), 0)
        assertNotNull(split)
        val density = Density(1f)
        val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
        val m = NowPlayingModel()
        m.feed(PlayerState(queueSize = 1, index = 0, track = 1, playing = true))
        m.sync(NpShown.of(listOf(Row(1, Kind.Song, "Song", "Artist", null, durationMs = 180000))), 0)
        m.resetFocus(0)
        var hide = true
        val halves = split!!.halves.map { h -> h to NpInks(NpMeasure(h.g, TextMeasurer(fonts, density, LayoutDirection.Ltr), fonts, density, null), m) }
        val paint = NpPaint(NpLayout(ws), m, halves, { null }, Color.Red, { hide })
        val wf = MoveForms.board(ws.board).copy(leaveFade = true)
        val move = PageMove()
        val mp = MovePaint(move)
        mp.npForm = NpForm.Page
        val e = mp.ends(Turn(MoveKind.T7, "page", "np", false), HomeSide(ws, Home(null), 0f), PageSide(ws, Fill(Color.Blue)), PageSide(ws, paint), wf)
        move.start(MoveKind.T7, 0, e, wf)
        val last = move.endAt - 1
        for ((q, v) in listOf(Prop.A to 1f, Prop.S to 1f, Prop.X to 0f, Prop.Y to 0f, Prop.R to 0f)) {
            assertEquals("premise: the ring's $q is at rest at $last", v, move.at(Part.NpRing, q, last), REST_DELTA)
        }
        fun shot(block: DrawScope.() -> Unit): Bitmap {
            val img = ImageBitmap(ws.widthPx, ws.heightPx)
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(img), Size(ws.widthPx.toFloat(), ws.heightPx.toFloat())) {
                drawRect(Color.Black, Offset.Zero, size)
                block()
            }
            return img.asAndroidBitmap()
        }
        val moved = shot { with(mp) { drawMove(last, null) } }
        val up = split.upper
        val left = up.x + up.g.backCx - (up.g.backSize - up.g.backStroke) / 2
        val cy = up.y - up.dy + up.g.backCy
        assertTrue("premise: the T7's last frame inks the ring's left arc at $left, $cy, left of the upper half's x ${up.x}", left < up.x && moved.red(left, cy) > 0)
        hide = false
        val atRest = shot { with(paint) { rest(move.endAt, null, "np") } }
        val layer = shot { npBackRings(split.halves, npBackLook(m, move.endAt, false), 1f) }
        val ring = paint.npRing()
        fun differ(b: Bitmap): Int = boxDiffer(b, moved, ring)
        val why = "a split half's back ring is cut only where the window cuts it, at rest as in its moves, so the landing changes no pixel of the ring"
        assertEquals("the page's rest draws the ring's box ${ring.x0}, ${ring.y0}, ${ring.x1}, ${ring.y1} as the T7's last frame: $why", 0, differ(atRest))
        assertEquals("the layer's rest ring draws the ring's box as the T7's last frame: $why", 0, differ(layer))
    }

    @Test
    fun aWakeIntoASplitPageEndsOnTheBackRingItsRestDraws() {
        val w = Window(1080, 2520, 35, none, none, none, none, none, null)
        val ws = scale(w, Nav.None, Surface.NowPlaying)
        val split = NpSplit.of(w, Nav.None, Fold(1260, 1260), 0)
        assertNotNull(split)
        val density = Density(1f)
        val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
        val m = NowPlayingModel()
        m.feed(PlayerState(queueSize = 1, index = 0, track = 1, playing = true))
        m.sync(NpShown.of(listOf(Row(1, Kind.Song, "Song", "Artist", null, durationMs = 180000))), 0)
        m.resetFocus(0)
        val halves = split!!.halves.map { h -> h to NpInks(NpMeasure(h.g, TextMeasurer(fonts, density, LayoutDirection.Ltr), fonts, density, null), m) }
        val paint = NpPaint(NpLayout(ws), m, halves, { null }, Color.Red, { false })
        val z = SaverZoom(WAKE_AT, SaverStage.Scene, WAKE_AT)
        val last = z.end() - 1
        val up = split.upper
        assertEquals("premise: the Top band is opaque at $last", NP_OPAQUE, z.alpha(NpWakeBand.Top, last))
        assertEquals("premise: the Top band is unzoomed at $last", 1f, wakeXf(up.g, z, NpWakeBand.Top, last).k, 0f)
        fun shot(block: DrawScope.() -> Unit): Bitmap {
            val img = ImageBitmap(ws.widthPx, ws.heightPx)
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(img), Size(ws.widthPx.toFloat(), ws.heightPx.toFloat())) {
                drawRect(Color.Black, Offset.Zero, size)
                block()
            }
            return img.asAndroidBitmap()
        }
        val woken = shot { wakeOps(paint, z, last) }
        val atRest = shot { with(paint) { rest(z.end(), null, "np") } }
        val left = up.x + up.g.backCx - (up.g.backSize - up.g.backStroke) / 2
        val cy = up.y - up.dy + up.g.backCy
        assertTrue("premise: the rest inks the ring's left arc at $left, $cy, left of the upper half's x ${up.x}", left < up.x && atRest.red(left, cy) > 0)
        val ring = paint.npRing()
        val strip = Edges(ring.x0, ring.y0, up.x, ring.y1)
        assertEquals("the wake's last frame draws the ring's crescent ${strip.x0}, ${strip.y0}, ${strip.x1}, ${strip.y1}, left of the half, as the rest: a split half's back ring is cut only where the window cuts it, the wake's Top band cutting it below and right alone", 0, boxDiffer(woken, atRest, strip))
    }

    @Test
    fun aTapOnTheSplitRingLeftOfItsHalfIsTheBackAct() {
        val w = Window(1080, 2520, 35, none, none, none, none, none, null)
        val split = NpSplit.of(w, Nav.None, Fold(1260, 1260), 0)
        assertNotNull(split)
        val m = NowPlayingModel()
        m.feed(PlayerState(queueSize = 1, index = 0, track = 1, playing = true))
        m.sync(NpShown.of(listOf(Row(1, Kind.Song, "Song", "Artist", null, durationMs = 180000))), 0)
        m.resetFocus(0)
        val up = split!!.upper
        val y = (up.y - up.dy + up.g.backCy).toFloat()
        assertTrue("premise: $CRESCENT_X, $y lies left of the upper half's x ${up.x} inside its ring rect", CRESCENT_X < up.x && CRESCENT_X >= up.x + up.g.ringRect.x0)
        val acts = mutableListOf<NpAct>()
        val touch = NpTouch(m, split.halves, { acts += it }, { })
        touch.press()
        touch.at(CRESCENT_X, y, REST_MS)
        touch.tap(REST_MS + FRAME_MS)
        assertEquals("a tap on the ring's crescent left of its half is the back act: the ring takes its whole rect as it draws", listOf(NpAct.Back), acts)
    }

    @Test
    fun aLowBatteryWithTheAccentOnDrawsTheOutline() {
        val ink = statusInk(LOW_BATTERY)
        val on = npRun(MoveKind.T7, npPaint(ink))
        val off = npRun(MoveKind.T7, npPaint(ink, accentOff = true))
        assertNotEquals("the accent on draws the low battery in the accent", band(draw(off, REST_MS)), band(draw(on, REST_MS)))
    }

    private companion object {
        const val HALF_BATTERY = 50
        const val LOW_BATTERY = 5
        const val STEP_MS = 617L
        const val REST_MS = 1000L
        const val FRAME_MS = 16L
        const val INK_DELTA = 2.0
        const val T7_RING_MS = 200L
        const val REST_DELTA = 1e-4f
        const val LAND_DELTA = 8
        const val WAKE_AT = 1000L
        const val CRESCENT_X = 60f
    }
}
