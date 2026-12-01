package net.seilent.funekit.kit.saver

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.Mark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.management.ManagementFactory
import java.lang.reflect.Proxy
import kotlin.math.abs
import kotlin.math.hypot

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SaverPaintTest {
    private val text = SaverText(createFontFamilyResolver(RuntimeEnvironment.getApplication()))

    private fun art(): ImageBitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.RED) }.asImageBitmap()

    private fun recorder(out: MutableList<Pair<String, Mark>>): DrawRecord =
        Proxy.newProxyInstance(DrawRecord::class.java.classLoader, arrayOf(DrawRecord::class.java)) { _, m, a ->
            if (m.name == "box" || m.name.startsWith("box-")) out += (a[0] as String) to (a[1] as Mark)
            null
        } as DrawRecord

    private fun draw(e: SaverScenes, now: Long, rec: DrawRecord?): ImageBitmap {
        val img = ImageBitmap(e.widthPx, e.heightPx)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(e.widthPx.toFloat(), e.heightPx.toFloat())) { saverLanes(e, now, rec) }
        return img
    }

    private fun inside(e: SaverScenes, l: Lane, t: Long): Boolean {
        val q = ArrayList<Quad>()
        e.quadsOf(l, t, q)
        val xs = q.flatMap { k -> k.p.map { it.x / SUB } }
        val ys = q.flatMap { k -> k.p.map { it.y / SUB } }
        if (xs.isEmpty()) return false
        return minOf(xs.max(), e.widthPx) - maxOf(xs.min(), 0) >= INSIDE && minOf(ys.max(), e.heightPx) - maxOf(ys.min(), 0) >= INSIDE
    }

    private fun both(e: SaverScenes): Long {
        var t = e.sceneAt
        while (t < e.sceneEnd()) {
            e.step(t)
            if (e.lanes.any { it.spec.src == Src.Art && e.laneIn(it, t) && inside(e, it, t) } && e.lanes.any { it.spec.src != Src.Art && e.laneIn(it, t) }) return t
            t += STEP
        }
        error("scene ${e.scene} has no time with a tile lane and a text lane in")
    }

    @Test
    fun textLanesDrawWhiteGlyphByGlyphAndTilesDrawAfterThem() {
        val e = a105(text).kit()
        e.setArt(art())
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        SaverLay(e, Queue(), tiles::ask)
        e.pinNext(SaverScene.K)
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        val t = both(e)
        val got = ArrayList<Pair<String, Mark>>()
        val img = draw(e, t, recorder(got))
        val kinds = got.map { it.second }
        assertTrue("a text lane and a tile lane each record a region at $t: $got", Mark.Text in kinds && Mark.Glyph in kinds)
        assertEquals("every text lane draws before the first tile", kinds.lastIndexOf(Mark.Text) + 1, kinds.indexOf(Mark.Glyph))
        assertEquals("glyphs paint white", Ink.white.toArgb(), e.ink.glyph.color or (0xFF shl ALPHA_SHIFT))
        val px = IntArray(e.widthPx * e.heightPx)
        img.readPixels(px)
        assertTrue("a glyph lands white", px.any { it ushr ALPHA_SHIFT != 0 && it and 0xFFFFFF == 0xFFFFFF })
        assertTrue("a tile lands its art", px.any { it ushr ALPHA_SHIFT == OPAQUE && it and 0xFFFFFF == 0xFF0000 })
    }

    @Test
    fun anAbsentArtSkipsItsTileLaneInThePaint() {
        val e = a105(text).kit()
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        SaverLay(e, Queue(), tiles::ask)
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        var t = e.sceneAt
        val got = ArrayList<Pair<String, Mark>>()
        while (t < e.sceneEnd()) {
            e.step(t)
            draw(e, t, recorder(got))
            t += STEP
        }
        assertTrue("the text lanes record their regions", got.any { it.second == Mark.Text })
        assertFalse("a tile lane with no art records nothing: $got", got.any { it.second == Mark.Glyph })
    }

    @Test
    fun aTileIsBuiltFromTheArtsPixelsAtItsLaneSize() {
        val e = a105(text).kit()
        e.setArt(art())
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        SaverLay(e, Queue(), tiles::ask)
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        val l = e.lanes.first { it.spec.src == Src.Art && !it.skip }
        val tile = requireNotNull(e.tile(l)) { "a tile lane with art has a tile" }
        val b = requireNotNull(tiles.of(tile, 0)) { "an asked tile is built" }.bitmap
        assertEquals("the tile is its lane's width", tile.w, b.width)
        assertEquals("the tile is its lane's height", tile.h, b.height)
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        assertTrue("the tile holds the art's pixels", px.all { it and 0xFFFFFF == 0xFF0000 })
        val n = tiles.builds
        tiles.ask(tile)
        assertEquals("an asked tile is not built again", n, tiles.builds)
        tiles.drop()
        assertEquals("a drop clears the tiles", null, tiles.of(tile, 0))
    }

    @Test
    fun aSceneBeginKeepsOnlyTheTilesOfItsOwnLanesAcrossTrackChanges() {
        val e = a105(text).kit()
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        SaverLay(e, Queue(), tiles::ask)
        val arts = List(ARTS) { art() }
        e.setArt(arts[0])
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        assertTrue("premise: scene K asks its tiles", tiles.holds(arts[0]))
        for (k in 1 until ARTS) {
            e.setArt(arts[k])
            e.shotScene(SaverScene.K, k * SCENE_MS)
        }
        assertFalse("no tile of an art two tracks back", tiles.holds(arts[0]))
        assertFalse("no tile of the last art", tiles.holds(arts[1]))
        assertTrue("the scene's own tiles stay", tiles.holds(arts[ARTS - 1]))
    }

    @Test
    fun aSceneTakenFromTheLayKeepsOnlyItsOwnTiles() {
        val e = a105(text).kit()
        val q = Queue()
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        val lay = SaverLay(e, q, tiles::ask)
        val old = art()
        e.setArt(old)
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        assertTrue("premise: scene K asks its tiles", tiles.holds(old))
        val new = art()
        e.setArt(new)
        e.pinNext(SaverScene.K)
        e.step(e.sceneEnd() - LEAD_MS)
        q.drain()
        assertFalse("premise: the laid scene asks no tile", tiles.holds(new))
        e.step(e.nextAt())
        assertEquals("premise: the next scene comes from the lay", 1, lay.takes)
        assertFalse("no tile of the last scene's art stays", tiles.holds(old))
        assertTrue("the taken scene asks its tiles of the new art within a lead of their lanes", tiles.holds(new))
    }

    @Test
    fun aSceneBeginKeepsOnlyTheGlyphsOfItsOwnLanes() {
        val e = a105(text).kit()
        e.setTrack(GONE, GONE, GONE, false)
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        assertTrue("premise: scene K inks the first track's glyphs", text.holds(GONE))
        val mid = e.sceneAt + (e.sceneEnd() - e.sceneAt) / HALVES
        e.step(mid)
        draw(e, mid, null)
        assertTrue("premise: scene K's draw builds its glyph rasters", text.rasterCount() > 0)
        e.setTrack("Wooing", "Veneen", "Yule", false)
        assertTrue("premise: a new track waits for the next scene", text.holds(GONE))
        e.step(e.nextAt())
        assertTrue("premise: the next scene lays the new track", e.lanes.any { !it.skip && 'E' in it.t.s.uppercase() })
        assertTrue("the next scene's glyphs stay", text.holds("E"))
        assertFalse("no glyph of the last track's strings stays", text.holds(GONE))
    }

    @Test
    fun anInterludeCutFreesTheScenesTilesAndGlyphs() {
        val e = a105(text).kit()
        val red = art()
        e.setArt(red)
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        val q = Queue()
        val lay = SaverLay(e, q, tiles::ask)
        e.setTrack(GONE, GONE, GONE, false)
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        val late = e.sceneEnd() - LAY_LEAD
        e.step(late)
        q.drain()
        draw(e, late, null)
        assertTrue("premise: the next scene is laid", lay.laidLanes() != null)
        assertTrue("premise: scene K holds its tiles", tiles.holds(red))
        assertTrue("premise: scene K holds its glyph rasters", text.rasterCount() > 0)
        e.trackStart(late)
        assertTrue("the cut clears the lanes", e.lanes.isEmpty())
        assertFalse("the cut frees the tiles", tiles.holds(red))
        assertFalse("the cut frees the glyphs", text.holds(GONE))
        assertEquals("the cut frees the glyph rasters", 0, text.rasterCount())
    }

    private fun only(e: SaverScenes, l: Lane) {
        for (o in e.lanes) if (o !== l) o.skip = true
    }

    private fun centered(e: SaverScenes, k: Quad): Boolean {
        val x = k.p.sumOf { it.x } / (k.p.size * SUB)
        val y = k.p.sumOf { it.y } / (k.p.size * SUB)
        return x in INSIDE..e.widthPx - INSIDE && y in INSIDE..e.heightPx - INSIDE
    }

    private fun covers(k: Quad, x: Float, y: Float): Boolean {
        for (i in k.p.indices) {
            val a = k.p[i]
            val b = k.p[(i + 1) % k.p.size]
            val ax = a.x / SUB.toFloat()
            val ay = a.y / SUB.toFloat()
            val ex = b.x / SUB.toFloat() - ax
            val ey = b.y / SUB.toFloat() - ay
            val len = hypot(ex, ey)
            if (len > 0f && (ex * (y - ay) - ey * (x - ax)) / len < -SLACK) return false
        }
        return true
    }

    private fun inkedInQuads(e: SaverScenes, l: Lane, what: String) {
        val q = ArrayList<Quad>()
        var t = e.sceneAt
        while (t < e.sceneEnd()) {
            e.step(t)
            if (e.laneIn(l, t) && e.alpha(l, t) >= A256) {
                e.quadsOf(l, t, q)
                if (q.any { centered(e, it) }) break
            }
            t += STEP
        }
        assertTrue("premise: $what comes in opaque with a quad centered on the canvas", t < e.sceneEnd())
        only(e, l)
        e.quadsOf(l, t, q)
        val img = draw(e, t, null)
        val px = IntArray(e.widthPx * e.heightPx)
        img.readPixels(px)
        var inked = 0
        var out = 0
        for (i in px.indices) {
            if (px[i] ushr ALPHA_SHIFT == 0) continue
            val x = i % e.widthPx + HALF_PX
            val y = i / e.widthPx + HALF_PX
            inked++
            if (q.none { covers(it, x, y) }) out++
        }
        assertTrue("$what inks pixels at $t", inked > 0)
        assertEquals("$what inks only inside the quads of its ${q.size} glyphs at $t, of $inked inked pixels", 0, out)
    }

    @Test
    fun turnedTextAndTileLanesInkInsideTheirQuads() {
        val text0: (Lane) -> Boolean = { it.spec.src != Src.Art && it.spec.src != Src.Time && it.spec.src2 != Src.Time }
        val tile0: (Lane) -> Boolean = { it.spec.src == Src.Art }
        for ((angle, kind) in listOf(UP to text0, DIAG to text0, -DIAG to text0, DIAG to tile0, -DIAG to tile0)) {
            val probe = a105(text)
            val scene = probe.specs.first { it.angle == angle && kind(Lane(it)) }.scene
            val e = a105(text).kit()
            e.setArt(art())
            val tiles = SaverTiles(e, Dispatchers.Unconfined)
            SaverLay(e, Queue(), tiles::ask)
            e.show(0, 1)
            e.shotScene(scene, 0)
            val l = e.lanes.first { it.spec.angle == angle && kind(it) && !it.skip }
            inkedInQuads(e, l, "the $angle ${if (kind === tile0) "tile" else "text"} lane of $scene")
        }
    }

    private val mx = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean

    private fun allocated(): Long = mx.getThreadAllocatedBytes(Thread.currentThread().id)

    private fun checker(side: Int): SaverSlot = SaverSlot(IntArray(side * side) { if ((it % side + it / side) % 2 == 0) WHITE else BLACK }, side)

    private fun pixels(b: Bitmap): IntArray = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    private fun filtered(src: Bitmap, w: Int, h: Int): IntArray {
        val ref = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(ref).drawBitmap(src, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return pixels(ref)
    }

    private fun near(what: String, want: IntArray, got: IntArray) {
        assertEquals("$what: the size", want.size, got.size)
        for (i in want.indices) for (sh in listOf(ALPHA_SHIFT, RED_SHIFT)) {
            val a = want[i] ushr sh and OPAQUE
            val b = got[i] ushr sh and OPAQUE
            assertTrue("$what: pixel $i channel $sh is $b, want $a", abs(a - b) <= TOL)
        }
    }

    @Test
    fun aSlotTileIsCutByItsFormFromTheSlotsPixels() {
        val slot = checker(CHECKER)
        assertEquals("premise: a slot three times its tile is boxed first", Cut.BoxArea, cutForm(CHECKER, LANE, LANE, 0, true))
        val tiles = SaverTiles(a105(text).kit(), Dispatchers.Unconfined)
        val t = SaverTile(null, LANE, LANE, 0, 1, 0, slot)
        tiles.ask(t)
        var read = 0
        for (j in 0 until PHASES) {
            val px = pixels(requireNotNull(tiles.of(t, j)) { "the slot tile has its phase $j" }.bitmap)
            for (p in px) {
                if (p ushr ALPHA_SHIFT != OPAQUE) continue
                read++
                val red = p shr RED_SHIFT and OPAQUE
                assertTrue("the phase $j inside pixel is the checker's area mean, red $red", red in MEAN_LO..MEAN_HI)
            }
        }
        assertTrue("premise: the phases have inside pixels", read >= PHASES * LANE * (LANE - 1))
    }

    @Test
    fun aBoxUpSlotIsShrunkToFourFifthsThenCutByTheFilteredPass() {
        val slot = checker(BOXUP_SLOT)
        assertEquals("premise: a slot under 23 / 20 of its tile is a BoxUp cut", Cut.BoxUp, cutForm(BOXUP_SLOT, BOXUP_LANE, BOXUP_LANE, 0, true))
        val (bw, bh) = requireNotNull(boxOf(Cut.BoxUp, BOXUP_LANE, BOXUP_LANE))
        assertEquals("premise: the BoxUp box is four fifths of the lane", BOXUP_BOX, bw)
        val box = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        areaInto(requireNotNull(slot.pixels), BOXUP_SLOT, BOXUP_SLOT, bw, bh, 0, 0) { y, row -> box.setPixels(row, 0, bw, 0, y, bw, 1) }
        val tiles = SaverTiles(a105(text).kit(), Dispatchers.Unconfined)
        val t = SaverTile(null, BOXUP_LANE, BOXUP_LANE, 0, 1, 0, slot)
        tiles.ask(t)
        val r = requireNotNull(tiles.of(t, 0)) { "the BoxUp tile has its phase 0" }
        near("the BoxUp phase 0 is one filtered pass of its box", filtered(box, BOXUP_LANE, BOXUP_LANE), pixels(r.bitmap))
    }

    @Test
    fun aSlotSmallerThanItsLaneIsCutByTheFilteredPass() {
        val slot = checker(SMALL_SLOT)
        assertEquals("premise: a slot under its lane is a Tile cut", Cut.Tile, cutForm(SMALL_SLOT, LANE, LANE, 0, true))
        val tiles = SaverTiles(a105(text).kit(), Dispatchers.Unconfined)
        val t = SaverTile(null, LANE, LANE, 0, 1, 0, slot)
        tiles.ask(t)
        for (j in 0 until PHASES) {
            val r = requireNotNull(tiles.of(t, j)) { "the small slot's tile has its phase $j" }
            assertEquals("the phase $j is the lane's height", LANE, r.bitmap.height)
        }
        val src = Bitmap.createBitmap(requireNotNull(slot.pixels), SMALL_SLOT, SMALL_SLOT, Bitmap.Config.ARGB_8888)
        near("the small slot's phase 0 is one filtered pass of the slot", filtered(src, LANE, LANE), pixels(requireNotNull(tiles.of(t, 0)).bitmap))
    }

    @Test
    fun aSecondSlotBuildAllocatesLessThanTheSlotsArray() {
        val row = IntArray(LANE + 1)
        repeat(2) { Bitmap.createBitmap(LANE + 1, LANE, Bitmap.Config.ARGB_8888).setPixels(row, 0, LANE + 1, 0, 0, LANE + 1, 1) }
        val raster0 = allocated()
        val b = Bitmap.createBitmap(LANE + 1, LANE, Bitmap.Config.ARGB_8888)
        for (y in 0 until LANE) b.setPixels(row, 0, LANE + 1, 0, y, LANE + 1, 1)
        val raster = allocated() - raster0
        assertTrue("premise: a phase raster's bitmap and rows allocate $raster bytes on the thread, under its pixels", raster < (LANE + 1L) * LANE * ARGB)
        val slot = checker(CHECKER)
        val tiles = SaverTiles(a105(text).kit(), Dispatchers.Unconfined)
        val first = SaverTile(null, LANE, LANE, 0, 1, 0, slot)
        tiles.ask(first)
        requireNotNull(tiles.of(first, 0)) { "premise: the first slot tile is built" }
        val second = SaverTile(null, LANE, LANE, 0, -1, 0, slot)
        val before = allocated()
        tiles.ask(second)
        val spent = allocated() - before
        requireNotNull(tiles.of(second, 0)) { "premise: the second slot tile is built" }
        assertTrue("the second slot build allocates $spent bytes, under the slot array's", spent < CHECKER.toLong() * CHECKER * ARGB)
    }

    private fun artLanes(e: SaverScenes): List<Lane> = e.lanes.filter { it.spec.src == Src.Art && !it.skip }

    private fun held(e: SaverScenes, t: SaverTile): Boolean = e.lanes.any { it.tile == t || it.swap == t }

    @Test
    fun aSwapThatMovesInFreesTheOldCut() {
        val e = a105(text).kit()
        e.setArt(art())
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        SaverLay(e, Queue(), tiles::ask)
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        e.setSlot(checker(SMALL_SLOT))
        e.step(e.sceneAt)
        val l = artLanes(e).first { it.swap != null }
        val old = requireNotNull(l.tile)
        assertTrue("premise: the old cut is built", tiles.of(old, 0) != null)
        assertFalse("premise: no other lane holds the old cut", e.lanes.any { it !== l && (it.tile == old || it.swap == old) })
        e.step(e.sceneAt + SWAP_STEP)
        assertTrue("premise: the recut moved in", l.tile?.slot != null)
        assertEquals("the old cut is freed", null, tiles.of(old, 0))
    }

    @Test
    fun aSwapInSceneMKeepsTheCutItsSiblingHolds() {
        val e = a105(text).kit()
        e.setArt(art())
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        SaverLay(e, Queue(), tiles::ask)
        e.show(0, 1)
        e.shotScene(SaverScene.M, 0)
        val lanes = artLanes(e).sortedBy { e.laneOn(it) }
        assertEquals("premise: scene M has two tile lanes", 2, lanes.size)
        val (m5, m6) = lanes
        assertEquals("premise: M5 and M6 share their art cut", m5.tile, m6.tile)
        val at = e.laneOn(m5)
        e.step(at)
        assertTrue("premise: M5 is on with the art cut", m5.took)
        e.setSlot(checker(SMALL_SLOT))
        e.step(at + SWAP_STEP)
        e.step(at + SWAP_STEP * 2)
        assertTrue("premise: M6's recut moved in", m6.tile?.slot != null)
        assertTrue("M5 keeps the raster of the cut it shares", tiles.of(requireNotNull(m5.tile), 0) != null)
    }

    @Test
    fun aTookReleaseLeavesAnotherLanesPendingBuild() {
        val e = a105(text).kit()
        e.setArt(art())
        val work = Queue()
        val tiles = SaverTiles(e, work.asCoroutineDispatcher())
        SaverLay(e, Queue(), tiles::ask)
        e.show(0, 1)
        e.shotScene(SaverScene.M, 0)
        work.drain()
        e.setSlot(checker(SMALL_SLOT))
        e.step(e.sceneAt)
        val m5 = artLanes(e).first { it.swap != null }
        val m6 = artLanes(e).first { it !== m5 }
        val swap = requireNotNull(m5.swap)
        m6.tile = swap
        assertEquals("premise: M6's tile is M5's unbuilt recut", null, tiles.of(swap, 0))
        e.step(e.laneOn(m5))
        assertTrue("premise: M5 is taken with its recut unbuilt", m5.took && m5.swap == null)
        work.drain()
        assertTrue("once the build ends M6 draws", tiles.of(swap, 0) != null)
    }

    @Test
    fun releaseDropsAnUnbuiltSwapsAskWhenNoLaneHoldsIt() {
        val e = a105(text).kit()
        e.setArt(art())
        val work = Queue()
        val tiles = SaverTiles(e, work.asCoroutineDispatcher())
        SaverLay(e, Queue(), tiles::ask)
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        work.drain()
        e.setSlot(checker(SMALL_SLOT))
        e.step(e.sceneAt)
        val l = artLanes(e).first { it.swap != null }
        val swap = requireNotNull(l.swap)
        e.step(e.laneOn(l))
        assertTrue("premise: the lane is taken and no lane holds its recut", l.took && !held(e, swap))
        work.drain()
        assertEquals("the recut's build lands in no map", null, tiles.of(swap, 0))
        tiles.ask(swap)
        work.drain()
        assertTrue("no asked entry is left, so a new ask builds it", tiles.of(swap, 0) != null)
    }

    private companion object {
        const val LAY_LEAD = 1000L
        const val STEP = 50L
        const val ARTS = 3
        const val SCENE_MS = 100_000L
        const val SLACK = 3
        const val INSIDE = 8
        const val HALF_PX = 0.5f
        const val GONE = "Q"
        const val HALVES = 2
        const val OPAQUE = 0xFF
        const val ALPHA_SHIFT = 24
        const val RED_SHIFT = 16
        const val WHITE = -1
        const val BLACK = -0x1000000
        const val CHECKER = 120
        const val LANE = 40
        const val MEAN_LO = 100
        const val MEAN_HI = 156
        const val BOXUP_SLOT = 110
        const val BOXUP_LANE = 100
        const val BOXUP_BOX = 80
        const val SMALL_SLOT = 30
        const val TOL = 1
        const val ARGB = 4
        const val SWAP_STEP = 16L
    }
}
