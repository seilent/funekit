package net.seilent.funekit.kit.saver

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import net.seilent.funekit.fx
import net.seilent.funekit.gen.TokBoard
import net.seilent.funekit.gen.TokFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SaverTileTest {
    private val due = 20000L

    @Test
    fun aLaneAsksItsTileWithinALeadOfItsStart() {
        val asks = ArrayList<Pair<Long, SaverTile>>()
        var clock = 0L
        val q = Queue()
        val e = a105().kit()
        e.setArt(ImageBitmap(4, 4))
        val lay = SaverLay(e, q) { asks += clock to it }
        e.pinNext(SaverScene.K)
        clock = due - 1000
        lay.ahead(clock, due)
        q.drain()
        assertTrue("the lay asks no tile", asks.isEmpty())
        clock = due
        e.show(due, due)
        assertEquals(1, lay.takes)
        val tiles = e.lanes.filter { it.spec.src == Src.Art && !it.skip }
        assertTrue(tiles.isNotEmpty())
        while (clock < e.sceneEnd() && tiles.any { !it.job }) {
            e.step(clock)
            clock += STEP
        }
        assertEquals(tiles.size, asks.size)
        for (l in tiles) {
            val at = asks.first { it.second == l.tile }.first
            assertTrue(l.job)
            assertTrue("the ${l.spec.size} lane asks its tile at $at, within a lead of its start ${e.laneOn(l)}", at >= e.laneOn(l) - LEAD_MS && at < e.laneOn(l))
            assertEquals(e.px(l.spec.size), l.tile?.w)
            assertEquals(if (l.spec.tall != 0L) e.px(l.spec.tall) else e.px(l.spec.size), l.tile?.h)
        }
        val turned = a105().kit()
        turned.setArt(ImageBitmap(4, 4))
        val seen = ArrayList<SaverTile>()
        SaverLay(turned, q) { seen += it }
        turned.show(0, 1)
        turned.shotScene(SaverScene.B, 0)
        assertTrue(seen.any { it.angle == DIAG } && seen.any { it.angle == -DIAG })
    }

    @Test
    fun anAbsentArtSkipsItsTileLaneAtItsTime() {
        val e = a105().kit()
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        val tiles = e.lanes.filter { it.spec.src == Src.Art && !it.skip }
        assertTrue(tiles.isNotEmpty())
        for (l in tiles) {
            e.step(maxOf(l.t0, e.laneOn(l)))
            assertTrue(l.skip)
        }
        val late = a105().kit()
        val asks = ArrayList<SaverTile>()
        SaverLay(late, Queue()) { asks += it }
        late.show(0, 1)
        late.shotScene(SaverScene.K, 0)
        late.setArt(ImageBitmap(4, 4))
        val lane = late.lanes.first { it.spec.src == Src.Art && !it.skip }
        late.step(maxOf(lane.t0, late.laneOn(lane)))
        assertTrue(lane.job && !lane.skip && asks.isNotEmpty())
    }

    private fun slot(): SaverSlot = SaverSlot(IntArray(SLOT * SLOT) { BLACK }, SLOT)

    private fun artLanes(e: SaverScenes): List<Lane> = e.lanes.filter { it.spec.src == Src.Art && !it.skip }

    @Test
    fun aTileTakesTheShownArtUntilTheSlotIsSetAndTheSlotAfter() {
        val e = a105().kit()
        val art = ImageBitmap(4, 4)
        e.setArt(art)
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        val k3 = e.lanes.first { it.spec.src == Src.Art && it.spec.size == fx(TokBoard.a105.saverTileK3) }
        assertTrue("K3's tile is cut from the shown art", k3.tile?.art === art && k3.tile?.slot == null)
        val s = slot()
        e.setSlot(s)
        e.shotScene(SaverScene.K, SCENE_MS)
        val lanes = artLanes(e)
        assertTrue("premise: the next scene has tile lanes", lanes.isNotEmpty())
        for (l in lanes) assertTrue("the next scene's ${l.spec.size} tile is cut from the slot", l.tile?.slot === s && l.tile?.art == null)
    }

    @Test
    fun aSlotBeforeALaneStartsRecutsItOneLaneAtATime() {
        val e = a105().kit()
        e.setArt(ImageBitmap(4, 4))
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        SaverLay(e, Queue(), tiles::ask)
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        val lanes = artLanes(e)
        assertEquals("premise: scene K has two tile lanes", 2, lanes.size)
        assertTrue("premise: neither has started", lanes.all { e.sceneAt < e.laneOn(it) })
        val s = slot()
        e.setSlot(s)
        var t = e.sceneAt
        e.step(t)
        assertEquals("one lane asks its recut from the slot", 1, lanes.count { it.swap != null })
        val first = lanes.first { it.swap != null }
        val second = lanes.first { it !== first }
        assertTrue("the other lane keeps its art cut meanwhile", second.tile?.art != null && second.swap == null)
        t += STEP
        e.step(t)
        assertTrue("once built the recut is the lane's tile", first.tile?.slot === s && first.swap == null)
        t += STEP
        e.step(t)
        assertTrue("then the next lane asks its recut", second.swap?.slot === s)
        val on = a105().kit()
        on.setArt(ImageBitmap(4, 4))
        val onTiles = SaverTiles(on, Dispatchers.Unconfined)
        SaverLay(on, Queue(), onTiles::ask)
        on.show(0, 1)
        on.shotScene(SaverScene.K, 0)
        val early = artLanes(on).minBy { on.laneOn(it) }
        val late = artLanes(on).first { it !== early }
        on.step(on.laneOn(early))
        assertTrue("premise: the first lane is on with its art cut", early.took)
        on.setSlot(s)
        on.step(on.laneOn(early) + STEP)
        assertTrue("a lane already on keeps its art cut", early.tile?.art != null && early.swap == null)
        assertTrue("the lane not yet on asks its recut", late.swap?.slot === s)
    }

    @Test
    fun aSlotSetBeforeTheShowCutsTheFirstScenesTilesFromIt() {
        val e = a105().kit()
        e.setArt(ImageBitmap(4, 4))
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        val q = Queue()
        val lay = SaverLay(e, q, tiles::ask)
        e.pinNext(SaverScene.K)
        lay.ahead(due - LEAD_MS, due)
        q.drain()
        val s = slot()
        e.setSlot(s)
        e.show(due, due)
        assertEquals("premise: the first scene comes from the lay", 1, lay.takes)
        var t = due
        while (t < e.sceneEnd()) {
            e.step(t)
            t += STEP
        }
        val lanes = artLanes(e)
        assertTrue("premise: scene K has tile lanes", lanes.isNotEmpty())
        assertEquals("no lane swaps", 0, e.swaps)
        for (l in lanes) assertTrue("the first scene's ${l.spec.size} tile is cut from the slot", l.tile?.slot === s)
    }

    @Test
    fun aReplacedSlotLetsGoOfItsPixelsAndItsBuiltTilesStay() {
        val e = a105().kit()
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        SaverLay(e, Queue(), tiles::ask)
        val first = slot()
        e.setSlot(first)
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        val l = artLanes(e).first()
        val cut = requireNotNull(l.tile)
        assertTrue("premise: the lane's slot cut is built", cut.slot === first && tiles.of(cut, 0) != null)
        e.setSlot(slot())
        assertEquals("the replaced slot holds no pixels", null, first.pixels)
        assertTrue("the cut built from it stays", tiles.of(cut, 0) != null)
    }

    @Test
    fun aSwapNotBuiltByItsLanesStartIsDroppedAndTheLaneKeepsItsCut() {
        val e = a105().kit()
        e.setArt(ImageBitmap(4, 4))
        val work = Queue()
        val tiles = SaverTiles(e, work.asCoroutineDispatcher())
        SaverLay(e, Queue(), tiles::ask)
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        work.drain()
        e.setSlot(slot())
        e.step(e.sceneAt)
        val l = artLanes(e).first { it.swap != null }
        val cut = requireNotNull(l.tile)
        val swap = requireNotNull(l.swap)
        assertTrue("premise: the art cut is built and the recut is not", tiles.of(cut, 0) != null && tiles.of(swap, 0) == null)
        e.step(e.laneOn(l))
        assertTrue("at its start the lane takes its cut for good", l.took)
        assertEquals("the unbuilt recut is dropped", null, l.swap)
        work.drain()
        assertEquals("the recut's build lands in no map", null, tiles.of(swap, 0))
        e.step(e.laneOn(l) + STEP)
        assertTrue("the lane keeps its art cut", l.tile === cut)
    }

    @Test
    fun theSlotSideIsFiveQuartersOfK3AndK3IsTheLargestLaneTile() {
        val engines = listOf(
            "v1" to SaverScenes(TokBoard.v1, TokBoard.v1.u, V1_W, V1_H, BoxFont()),
            "r1" to SaverScenes(TokBoard.r1, TokBoard.r1.u, R1_W, R1_H, BoxFont()),
            "a105" to a105(),
            "1080x2400" to SaverScenes(TokFit.at(FIT_H / FIT_PPU, FIT_PPU), FIT_PPU, FIT_W, FIT_H.toInt(), BoxFont()),
        )
        for ((name, e) in engines) {
            val k3 = e.px(fx(e.board.saverTileK3))
            assertEquals("the $name slot side is 5 / 4 of K3's $k3 px rounded up", (k3 * 5 + 3) / 4, e.slotSide)
            for (sp in e.specs) if (sp.src == Src.Art) {
                assertTrue("the $name ${sp.scene} tile of ${e.px(sp.size)} px is at most K3's $k3", e.px(sp.size) <= k3)
                assertTrue("the $name ${sp.scene} tile of ${e.px(sp.tall)} px tall is at most K3's $k3", e.px(sp.tall) <= k3)
            }
        }
    }

    @Test
    fun aFailedSlotSkipsTheTileLanesItWouldFeed() {
        val e = a105().kit()
        e.setArt(ImageBitmap(4, 4))
        e.setSlot(null, failed = true)
        val asks = ArrayList<SaverTile>()
        SaverLay(e, Queue()) { asks += it }
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        val lanes = artLanes(e)
        assertTrue("premise: scene K has tile lanes", lanes.isNotEmpty())
        for (l in lanes) {
            e.step(maxOf(l.t0, e.laneOn(l)))
            assertTrue("the failed slot's ${l.spec.size} lane skips", l.skip)
        }
        assertTrue("no tile is asked: $asks", asks.isEmpty())
    }

    private companion object {
        const val SLOT = 8
        const val BLACK = -0x1000000
        const val STEP = 16L
        const val SCENE_MS = 100_000L
        const val V1_W = 240
        const val V1_H = 320
        const val R1_W = 480
        const val R1_H = 800
        const val FIT_W = 1080
        const val FIT_H = 2400f
        const val FIT_PPU = 4.5f
    }
}
