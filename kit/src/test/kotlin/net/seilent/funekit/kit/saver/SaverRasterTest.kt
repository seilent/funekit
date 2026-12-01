package net.seilent.funekit.kit.saver

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import net.seilent.funekit.Weight
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.management.ManagementFactory
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SaverRasterTest {
    private val text = SaverText(createFontFamilyResolver(RuntimeEnvironment.getApplication()))
    private val mx = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean

    private fun allocated(): Long = mx.getThreadAllocatedBytes(Thread.currentThread().id)

    private class Asks(private val t: SaverText) : SaverGlyphs by t {
        val phases = ArrayList<Pair<Int, Int>>()

        override fun raster(face: Int, px: Int, gid: Int, angle: Int, qx: Int, qy: Int): SaverRaster? {
            phases += qx to qy
            return t.raster(face, px, gid, angle, qx, qy)
        }
    }

    private class Mass(val x: Double, val y: Double, val sum: Double)

    private fun mass(r: SaverRaster, lit: Boolean = false): Mass {
        val b = r.bitmap
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        var sum = 0.0
        var sx = 0.0
        var sy = 0.0
        for (i in px.indices) {
            val cover = (px[i] ushr ALPHA_SHIFT).toDouble()
            val a = if (lit) cover * (px[i] shr RED and BYTE) / BYTE else cover
            sum += a
            sx += a * (r.x + i % b.width + HALF)
            sy += a * (r.y + i / b.width + HALF)
        }
        return Mass(sx / sum, sy / sum, sum)
    }

    private fun stripes(side: Int): ImageBitmap {
        val px = IntArray(side * side) { if (it % side / STRIPE % 2 == 0) WHITE else BLACK }
        return Bitmap.createBitmap(px, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    private fun corner(side: Int): ImageBitmap {
        val px = IntArray(side * side) { if (it % side < side / 2 && it / side < side / 2) WHITE else BLACK }
        return Bitmap.createBitmap(px, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    private fun pixels(b: Bitmap): IntArray = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    private fun jump(b: Bitmap, from: Int, to: Int): Int {
        val row = IntArray(b.width)
        b.getPixels(row, 0, b.width, 0, b.height / 2, b.width, 1)
        var most = 0
        for (x in from until to) most = maxOf(most, abs((row[x] shr RED and BYTE) - (row[x - 1] shr RED and BYTE)))
        return most
    }

    private fun draw(e: SaverScenes, now: Long): IntArray {
        val img = ImageBitmap(e.widthPx, e.heightPx)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(e.widthPx.toFloat(), e.heightPx.toFloat())) { saverLanes(e, now, null) }
        val px = IntArray(e.widthPx * e.heightPx)
        img.readPixels(px)
        return px
    }

    private fun only(e: SaverScenes, l: Lane) {
        for (o in e.lanes) if (o !== l) o.skip = true
    }

    @Test
    fun aGlyphRasterIsItsCoverageTurnedAndMovedByItsPhase() {
        val g = text.run(SaverStyle(Weight.Regular, PX, 0, false), GLYPH).g.first()
        for (angle in listOf(0, UP, DIAG, -DIAG)) {
            val flat = mass(requireNotNull(text.raster(g.face, PX, g.gid, 0, 0, 0)) { "premise: the glyph has a raster" })
            val base = mass(requireNotNull(text.raster(g.face, PX, g.gid, angle, 0, 0)))
            val t = Math.toRadians(turn(angle).toDouble())
            val wx = flat.x * cos(t) - flat.y * sin(t)
            val wy = flat.x * sin(t) + flat.y * cos(t)
            assertTrue("the $angle raster is the glyph turned about its origin: (${base.x}, ${base.y}) against ($wx, $wy)", abs(base.x - wx) < TURN_SLACK && abs(base.y - wy) < TURN_SLACK)
            assertTrue("the $angle raster keeps the glyph's coverage", abs(base.sum - flat.sum) < flat.sum * COVER_SHARE)
            for ((qx, qy) in listOf(1 to 0, 2 to 1, 3 to 3)) {
                val m = mass(requireNotNull(text.raster(g.face, PX, g.gid, angle, qx, qy)))
                assertTrue(
                    "the $angle raster at phase ($qx, $qy) moves by its quarter px: (${m.x - base.x}, ${m.y - base.y})",
                    abs(m.x - base.x - qx / PHASES.toDouble()) < PHASE_SLACK && abs(m.y - base.y - qy / PHASES.toDouble()) < PHASE_SLACK,
                )
            }
        }
    }

    @Test
    fun theDrawAsksEachGlyphAtItsStepsPhase() {
        for ((angle, scene) in listOf(0 to SaverScene.K, -DIAG to SaverScene.A)) {
            val asks = Asks(text)
            val e = a105(asks).kit()
            e.show(0, 1)
            e.shotScene(scene, 0)
            val l = requireNotNull(e.lanes.firstOrNull { it.spec.angle == angle && it.spec.src != Src.Art && it.spec.src != Src.Time && it.spec.src2 != Src.Time && !it.skip }) { "premise: scene $scene has a $angle text lane" }
            only(e, l)
            val seen = HashSet<Pair<Int, Int>>()
            var t = e.sceneAt
            while (t < e.sceneEnd() && seen.size < PHASES) {
                e.step(t)
                if (e.laneIn(l, t)) {
                    asks.phases.clear()
                    draw(e, t)
                    val f = e.fineOf(l, t)
                    val want = wrap(f.x, PHASES) to wrap(f.y, PHASES)
                    if (asks.phases.isNotEmpty()) {
                        assertTrue("the $angle lane of $scene asks every glyph at $t at its step's phase $want: ${asks.phases.toSet()}", asks.phases.all { it == want })
                        seen += want
                    }
                }
                t += STEP
            }
            assertTrue("premise: the $angle lane of $scene draws at more than one phase: $seen", seen.size > 1)
        }
    }

    @Test
    fun theLayWarmsTheLaidScenesRastersSoItsFirstDrawBuildsNone() {
        val e = a105(text).kit()
        val q = Queue()
        val lay = SaverLay(e, q)
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        e.step(e.sceneEnd() - LEAD_MS)
        q.drain()
        val laid = requireNotNull(lay.laidLanes()) { "premise: the lay laid the next scene" }
        var asked = 0
        for (l in laid) {
            if (l.skip || l.spec.src == Src.Art) continue
            for (j in 0 until PHASES) for (g in l.t.g) {
                if (g.box.empty) continue
                asked++
                assertTrue("the laid ${l.spec.scene} lane's glyph ${g.gid} has its raster at phase $j", text.hasRaster(g.face, l.t.st.px, g.gid, l.spec.angle, wrap(j * l.dir.x, PHASES), wrap(j * l.dir.y, PHASES)))
            }
        }
        assertTrue("premise: the laid scene has glyphs", asked > 0)
        e.step(e.nextAt())
        assertEquals("premise: the next scene comes from the lay", 1, lay.takes)
        var t = e.sceneAt
        while (t < e.sceneEnd() && e.lanes.none { it.spec.src != Src.Art && !it.skip && e.laneIn(it, t) }) {
            e.step(t)
            t += STEP
        }
        e.step(t)
        val n = text.rasterCount()
        draw(e, t)
        assertEquals("the laid scene's first draw at $t builds no raster", n, text.rasterCount())
    }

    @Test
    fun aBuiltRasterAndTileAreReadWithNoAllocation() {
        val g = text.run(SaverStyle(Weight.Regular, PX, 0, false), GLYPH).g.first()
        requireNotNull(text.raster(g.face, PX, g.gid, DIAG, 1, 1)) { "premise: the glyph has a raster" }
        val e = a105(text).kit()
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        val t = SaverTile(stripes(SIDE * 2), SIDE, SIDE, 0, 1, 0)
        tiles.ask(t)
        requireNotNull(tiles.of(t, 1)) { "premise: the tile has its phases" }
        repeat(WARM) {
            text.raster(g.face, PX, g.gid, DIAG, 1, 1)
            tiles.of(t, it % PHASES)
        }
        val idle0 = allocated()
        val idle = allocated() - idle0
        val before = allocated()
        repeat(READS) {
            text.raster(g.face, PX, g.gid, DIAG, 1, 1)
            tiles.of(t, it % PHASES)
        }
        assertEquals("$READS raster and tile reads allocate no bytes", 0L, allocated() - before - idle)
    }

    @Test
    fun aLaySupersededBeforeItsWarmWarmsNoRaster() {
        val asks = Asks(text)
        val e = a105(asks).kit()
        val q = Queue()
        val lay = SaverLay(e, q)
        lay.ahead(DUE - ASK, DUE)
        lay.ahead(DUE, DUE + ASK)
        assertEquals("premise: both lays are queued", 2, q.jobs.size)
        q.jobs.removeAt(0).run()
        assertTrue("the superseded lay warms no raster: ${asks.phases.size} asks", asks.phases.isEmpty())
        q.jobs.removeAt(0).run()
        assertTrue("premise: the asked lay warms its rasters", asks.phases.isNotEmpty())
    }

    @Test
    fun aLandStopsTheLaysWarm() {
        val asks = Asks(text)
        val e = a105(asks).kit()
        val q = Queue()
        val lay = SaverLay(e, q)
        lay.ahead(DUE - ASK, DUE)
        assertEquals("premise: the lay is queued", 1, q.jobs.size)
        e.land()
        q.drain()
        assertTrue("a lay asked before a land warms no raster: ${asks.phases.size} asks", asks.phases.isEmpty())
        assertEquals("a lay asked before a land lays nothing", null, lay.laidLanes())
    }

    @Test
    fun aTilePhaseIsOnePassOfTheArtAtItsShift() {
        val art = stripes(SIDE * 2)
        val src = art.asAndroidBitmap()
        val e = a105(text).kit()
        for ((dx, dy) in listOf(1 to 0, -1 to 0, 0 to 1)) {
            val tiles = SaverTiles(e, Dispatchers.Unconfined)
            val t = SaverTile(art, SIDE, SIDE, 0, dx, dy)
            tiles.ask(t)
            for (j in 0 until PHASES) {
                val r = requireNotNull(tiles.of(t, j)) { "the ($dx, $dy) tile has its phase $j" }
                val qx = wrap(j * dx, PHASES)
                val qy = wrap(j * dy, PHASES)
                val w = SIDE + if (qx != 0) 1 else 0
                val h = SIDE + if (qy != 0) 1 else 0
                assertEquals("the ($dx, $dy) phase $j starts at the pen's column", 0, r.x)
                assertEquals("the ($dx, $dy) phase $j starts the tile's height above the pen", -SIDE, r.y)
                assertEquals("the ($dx, $dy) phase $j is the tile's width plus a column when shifted", w, r.bitmap.width)
                assertEquals("the ($dx, $dy) phase $j is the tile's height plus a row when shifted", h, r.bitmap.height)
                val ref = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val sx = qx / PHASES.toFloat()
                val sy = qy / PHASES.toFloat()
                android.graphics.Canvas(ref).drawBitmap(src, null, RectF(sx, sy, SIDE + sx, SIDE + sy), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                assertArrayEquals("the ($dx, $dy) phase $j is one filtered pass of the art at its shift", pixels(ref), pixels(r.bitmap))
            }
        }
    }

    private fun premultiplied(p: Int): Double = (p shr RED and BYTE) * (p ushr ALPHA_SHIFT) / BYTE.toDouble()

    @Test
    fun anAreaPhaseIsTheAreaCutAtItsShift() {
        val slot = SaverSlot(IntArray(AREA_SLOT * AREA_SLOT) { if (it % AREA_SLOT / STRIPE % 2 == 0) WHITE else BLACK }, AREA_SLOT)
        assertEquals("premise: a slot half again its tile is an area cut", Cut.Area, cutForm(AREA_SLOT, SIDE, SIDE, 0, true))
        val e = a105(text).kit()
        for ((dx, dy) in listOf(1 to 0, -1 to 0, 0 to 1)) {
            val tiles = SaverTiles(e, Dispatchers.Unconfined)
            val t = SaverTile(null, SIDE, SIDE, 0, dx, dy, slot)
            tiles.ask(t)
            for (j in 0 until PHASES) {
                val r = requireNotNull(tiles.of(t, j)) { "the ($dx, $dy) slot tile has its phase $j" }
                val qx = wrap(j * dx, PHASES)
                val qy = wrap(j * dy, PHASES)
                val w = SIDE + if (qx != 0) 1 else 0
                val h = SIDE + if (qy != 0) 1 else 0
                assertEquals("the ($dx, $dy) phase $j starts at the pen's column", 0, r.x)
                assertEquals("the ($dx, $dy) phase $j starts the tile's height above the pen", -SIDE, r.y)
                assertEquals("the ($dx, $dy) phase $j is the tile's width plus a column when shifted", w, r.bitmap.width)
                assertEquals("the ($dx, $dy) phase $j is the tile's height plus a row when shifted", h, r.bitmap.height)
                val want = IntArray(w * h)
                areaInto(requireNotNull(slot.pixels), AREA_SLOT, AREA_SLOT, SIDE, SIDE, (qx * ONE / PHASES).toInt(), (qy * ONE / PHASES).toInt()) { y, row -> row.copyInto(want, y * w) }
                val got = pixels(r.bitmap)
                for (i in want.indices) {
                    val at = "(${i % w}, ${i / w})"
                    assertTrue("the ($dx, $dy) phase $j pixel $at covers as the area cut: ${want[i] ushr ALPHA_SHIFT} against ${got[i] ushr ALPHA_SHIFT}", abs((want[i] ushr ALPHA_SHIFT) - (got[i] ushr ALPHA_SHIFT)) <= TOL)
                    assertTrue("the ($dx, $dy) phase $j pixel $at is the area cut's red", abs(premultiplied(want[i]) - premultiplied(got[i])) <= TOL)
                }
            }
        }
    }

    @Test
    fun aTurnedTileIsASquareAboutTheArtsCenterBesideThePenAsFuneos() {
        val art = corner(SIDE * 2)
        val e = a105(text).kit()
        for ((angle, beside) in listOf(DIAG to (AT_45_X to AT_45_Y), -DIAG to (AT_MINUS_45_X to AT_MINUS_45_Y))) {
            val dy = if (angle > 0) 1 else -1
            val tiles = SaverTiles(e, Dispatchers.Unconfined)
            val t = SaverTile(art, SIDE, SIDE, angle, 1, dy)
            tiles.ask(t)
            for (j in 0 until PHASES) {
                val r = requireNotNull(tiles.of(t, j)) { "the $angle tile has its phase $j" }
                val qx = wrap(j, PHASES)
                val qy = wrap(j * dy, PHASES)
                assertEquals("the $angle phase $j is a $SQUARE px square plus a column when shifted", SQUARE + if (qx != 0) 1 else 0, r.bitmap.width)
                assertEquals("the $angle phase $j is a $SQUARE px square plus a row when shifted", SQUARE + if (qy != 0) 1 else 0, r.bitmap.height)
                assertEquals("the $angle phase $j square sits at funeOS's column", beside.first, r.x)
                assertEquals("the $angle phase $j square sits at funeOS's row", beside.second, r.y)
                val m = mass(r)
                val cx = beside.first + SQUARE_MID + qx / PHASES.toDouble()
                val cy = beside.second + SQUARE_MID + qy / PHASES.toDouble()
                assertTrue("the $angle phase $j art centers in its square at its quarter px: (${m.x}, ${m.y}) against ($cx, $cy)", abs(m.x - cx) < CENTER_SLACK && abs(m.y - cy) < CENTER_SLACK)
                assertTrue("the $angle phase $j covers the tile's area", abs(m.sum - SIDE * SIDE * BYTE) < SIDE * SIDE * BYTE * COVER_SHARE)
                val lit = mass(r, true)
                val ux = if (angle > 0) 0.0 else -QUARTER_OFF
                val uy = if (angle > 0) -QUARTER_OFF else 0.0
                assertTrue("the $angle phase $j turns the art's top left quarter to (${lit.x - m.x}, ${lit.y - m.y}), want ($ux, $uy)", abs(lit.x - m.x - ux) < QUARTER_SLACK && abs(lit.y - m.y - uy) < QUARTER_SLACK)
            }
        }
    }

    @Test
    fun theQuarterPhasesKeepTheEdgesTheTwoPassFormSoftens() {
        val art = stripes(SIDE * 2)
        val e = a105(text).kit()
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        val t = SaverTile(art, SIDE, SIDE, 0, 1, 0)
        tiles.ask(t)
        val scaled = Bitmap.createScaledBitmap(art.asAndroidBitmap(), SIDE, SIDE, true)
        for (j in listOf(1, 3)) {
            val r = requireNotNull(tiles.of(t, j)).bitmap
            val two = Bitmap.createBitmap(SIDE + 1, SIDE, Bitmap.Config.ARGB_8888)
            val sx = j / PHASES.toFloat()
            android.graphics.Canvas(two).drawBitmap(scaled, null, RectF(sx, 0f, SIDE + sx, SIDE.toFloat()), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            val one = jump(r, 2, SIDE - 1)
            val soft = jump(two, 2, SIDE - 1)
            assertTrue("premise: the two pass form softens phase $j's edges ($soft)", soft <= SOFT)
            assertTrue("phase $j keeps its stripes' edges ($one against the two pass form's $soft)", one >= SHARP)
        }
    }

    @Test
    fun aTileLaneDrawsTheArtAtItsQuarterPixelPen() {
        val art = stripes(SIDE * 2)
        val e = a105(text).kit()
        e.setArt(art)
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        SaverLay(e, Queue(), tiles::ask)
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        val l = e.lanes.first { it.spec.src == Src.Art && it.spec.angle == 0 && !it.skip }
        only(e, l)
        var t = e.sceneAt
        while (t < e.sceneEnd() && !(e.laneIn(l, t) && e.alpha(l, t) >= A256)) {
            e.step(t)
            t += STEP
        }
        while (t < e.sceneEnd() && wrap(e.fineOf(l, t).x, PHASES) != PHASES - 1) {
            e.step(t)
            t++
        }
        e.step(t)
        assertTrue("premise: the tile lane comes in opaque at its three quarter px phase", t < e.sceneEnd() && e.laneIn(l, t) && e.alpha(l, t) >= A256)
        val px = draw(e, t)
        val tile = requireNotNull(l.tile)
        val f = e.fineOf(l, t)
        val fx = f.x / PHASES.toFloat()
        val fy = f.y / PHASES.toFloat()
        val ref = Bitmap.createBitmap(e.widthPx, e.heightPx, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(ref).drawBitmap(art.asAndroidBitmap(), null, RectF(fx, fy - tile.h, fx + tile.w, fy), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        val want = pixels(ref)
        var read = 0
        for (i in want.indices) {
            val a = want[i] ushr ALPHA_SHIFT
            if (a == 0 && px[i] ushr ALPHA_SHIFT == 0) continue
            read++
            assertTrue("the pixel (${i % e.widthPx}, ${i / e.widthPx}) covers as the art at ($fx, $fy): $a against ${px[i] ushr ALPHA_SHIFT}", abs(a - (px[i] ushr ALPHA_SHIFT)) <= TOL)
            if (a == BYTE) assertTrue("the pixel (${i % e.widthPx}, ${i / e.widthPx}) is the art at ($fx, $fy)", abs((want[i] shr RED and BYTE) - (px[i] shr RED and BYTE)) <= TOL)
        }
        assertTrue("premise: the tile is on the canvas", read > 0)
    }

    private companion object {
        const val PX = 96
        const val GLYPH = "R"
        const val SIDE = 40
        const val AREA_SLOT = 60
        const val SQUARE = 57
        const val SQUARE_MID = 28.5
        const val AT_45_X = 0
        const val AT_45_Y = -28
        const val AT_MINUS_45_X = -28
        const val AT_MINUS_45_Y = -56
        const val QUARTER_OFF = 14.142
        const val CENTER_SLACK = 0.1
        const val QUARTER_SLACK = 0.5
        const val DUE = 20000L
        const val ASK = 1000L
        const val TOL = 1
        const val WARM = 200
        const val READS = 1000
        const val STRIPE = 4
        const val STEP = 50L
        const val HALF = 0.5
        const val TURN_SLACK = 0.15
        const val PHASE_SLACK = 0.08
        const val COVER_SHARE = 0.02
        const val SHARP = 250
        const val SOFT = 200
        const val ALPHA_SHIFT = 24
        const val RED = 16
        const val BYTE = 0xFF
        const val WHITE = -1
        const val BLACK = -0x1000000
    }
}
