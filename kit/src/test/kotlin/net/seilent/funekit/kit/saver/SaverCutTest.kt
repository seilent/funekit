package net.seilent.funekit.kit.saver

import org.junit.Assert.assertEquals
import org.junit.Test

class SaverCutTest {
    private fun cut(src: IntArray, sw: Int, sh: Int, w: Int, h: Int, sx: Int = 0, sy: Int = 0): Array<IntArray> {
        val ow = w + if (sx != 0) 1 else 0
        val oh = h + if (sy != 0) 1 else 0
        val out = Array(oh) { IntArray(ow) }
        areaInto(src, sw, sh, w, h, sx, sy) { y, row -> row.copyInto(out[y]) }
        return out
    }

    private fun gray(v: Int): Int = OPAQUE shl ALPHA_SHIFT or (v shl RED) or (v shl GREEN) or v

    private fun red(p: Int): Int = p shr RED and BYTE

    private fun alpha(p: Int): Int = p ushr ALPHA_SHIFT

    @Test
    fun anAreaCutIsTheMeanOfEachPixelsSpan() {
        val row = cut(intArrayOf(gray(0), gray(RED_MID), gray(BYTE)), 3, 1, 2, 1)[0]
        assertEquals("the first pixel spans the first whole pixel and half the second", ROW_FIRST, red(row[0]))
        assertEquals("the second pixel spans half the second and the third whole", ROW_SECOND, red(row[1]))
        val src = IntArray(SIDE * SIDE) { gray(it * STEP) }
        val got = cut(src, SIDE, SIDE, HALF_SIDE, HALF_SIDE)
        for (y in 0 until HALF_SIDE) for (x in 0 until HALF_SIDE) {
            var sum = 0
            for (k in 0 until BLOCK) sum += (y * 2 + k / 2) * SIDE * STEP + (x * 2 + k % 2) * STEP
            assertEquals("the ($x, $y) pixel is its 2x2 block's rounded mean", (sum + BLOCK / 2) / BLOCK, red(got[y][x]))
            assertEquals("the ($x, $y) pixel is opaque", OPAQUE, alpha(got[y][x]))
        }
    }

    @Test
    fun theCutFormIsFuneosByTheSlotSideTheTileAndItsTurn() {
        assertEquals(Cut.Tile, cutForm(400, 100, 100, 0, false))
        assertEquals(Cut.Tile, cutForm(90, 100, 100, 0, true))
        assertEquals(Cut.BoxArea, cutForm(200, 100, 100, 0, true))
        assertEquals(Cut.Area, cutForm(115, 100, 100, 0, true))
        assertEquals(Cut.BoxUp, cutForm(114, 100, 100, 0, true))
        assertEquals(Cut.BoxTurn, cutForm(125, 100, 100, DIAG, true))
        assertEquals(Cut.Tile, cutForm(124, 100, 100, DIAG, true))
        assertEquals(Cut.BoxArea, cutForm(202, 100, 101, 0, true))
        assertEquals(Cut.Area, cutForm(201, 100, 101, 0, true))
    }

    @Test
    fun aQuarterShiftAddsAColumnWhoseEdgesCarryTheirCoverage() {
        val row = cut(intArrayOf(gray(BYTE), gray(BYTE)), 2, 1, 2, 1, QUARTER, 0)[0]
        assertEquals("a shifted cut is a column wider", 3, row.size)
        assertEquals("the leading column covers three quarters", LEAD, alpha(row[0]))
        assertEquals("the inside column is whole", OPAQUE, alpha(row[1]))
        assertEquals("the trailing column covers a quarter", TRAIL, alpha(row[2]))
    }

    @Test
    fun theBoxesAreFuneosSides() {
        assertEquals(125 to 125, boxOf(Cut.BoxArea, 100, 100))
        assertEquals(80 to 80, boxOf(Cut.BoxUp, 100, 100))
        assertEquals(125 to 125, boxOf(Cut.BoxTurn, 100, 100))
        assertEquals(51 to 53, boxOf(Cut.BoxArea, 41, 42))
        assertEquals(null, boxOf(Cut.Area, 100, 100))
        assertEquals(null, boxOf(Cut.Tile, 100, 100))
    }

    private companion object {
        const val RED_MID = 90
        const val ROW_FIRST = 30
        const val ROW_SECOND = 200
        const val SIDE = 4
        const val HALF_SIDE = 2
        const val BLOCK = 4
        const val STEP = 13
        const val QUARTER = 16384
        const val LEAD = 191
        const val TRAIL = 64
        const val OPAQUE = 0xFF
        const val BYTE = 0xFF
        const val ALPHA_SHIFT = 24
        const val RED = 16
        const val GREEN = 8
    }
}
