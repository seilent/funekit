package net.seilent.funekit.kit.saver

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import kotlinx.coroutines.asCoroutineDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.management.ManagementFactory

class SaverAllocTest {
    private val mx = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean

    private fun allocated(): Long = mx.getThreadAllocatedBytes(Thread.currentThread().id)

    private fun frame(e: SaverScenes, t: Long, range: IntArray) {
        e.step(t)
        e.wakeAt(t)
        e.eventAt(t)
        for (i in e.lanes.indices) {
            val l = e.lanes[i]
            if (!e.laneIn(l, t)) continue
            e.alpha(l, t)
            e.stepsNow(l, t)
            e.laneCopyRange(l, t, range)
        }
    }

    @Test
    fun steadyFramesOfAMovingSceneAllocateNothing() {
        val e = a105().kit()
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        val range = IntArray(2)
        var t = FROM
        repeat(WARM) {
            frame(e, t, range)
            t += FRAME_MS
        }
        assertTrue("premise: lanes are in", e.lanes.any { e.laneIn(it, t) })
        val idle0 = allocated()
        val idle = allocated() - idle0
        val before = allocated()
        repeat(FRAMES) {
            frame(e, t, range)
            t += FRAME_MS
        }
        val spent = allocated() - before - idle
        assertEquals("$FRAMES steady frames allocate no bytes", 0L, spent)
    }

    private class Art : ImageBitmap {
        override val width = 4
        override val height = 4
        override val colorSpace: ColorSpace = ColorSpaces.Srgb
        override val hasAlpha = false
        override val config = ImageBitmapConfig.Argb8888

        override fun readPixels(buffer: IntArray, startX: Int, startY: Int, width: Int, height: Int, bufferOffset: Int, stride: Int) {}

        override fun prepareToDraw() {}
    }

    @Test
    fun steadyFramesWithASlotAndASwapAllocateNothing() {
        val e = a105().kit()
        e.setArt(Art())
        val tiles = SaverTiles(e, Queue().asCoroutineDispatcher())
        SaverLay(e, Queue(), tiles::ask)
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        e.setSlot(SaverSlot(IntArray(1), 1))
        val range = IntArray(2)
        var t = FROM
        repeat(WARM) {
            frame(e, t, range)
            t += FRAME_MS
        }
        assertTrue("premise: a tile lane holds a recut it waits on", e.lanes.any { it.swap != null })
        assertTrue("premise: lanes are in", e.lanes.any { e.laneIn(it, t) })
        val idle0 = allocated()
        val idle = allocated() - idle0
        val before = allocated()
        repeat(FRAMES) {
            frame(e, t, range)
            t += FRAME_MS
        }
        val spent = allocated() - before - idle
        assertEquals("$FRAMES steady frames with a slot and a recut allocate no bytes", 0L, spent)
    }

    private companion object {
        const val FROM = 6000L
        const val WARM = 120
        const val FRAMES = 30
        const val FRAME_MS = 16L
    }
}
