package net.seilent.funekit.screens.saver

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SaverSlotTest {
    private fun bitmap(w: Int, h: Int, color: (Int, Int) -> Int = { _, _ -> GRAY }): Bitmap =
        Bitmap.createBitmap(IntArray(w * h) { color(it % w, it / w) }, w, h, Bitmap.Config.ARGB_8888)

    private fun png(b: Bitmap): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, QUALITY, it) }.toByteArray()

    @Test
    fun theSlotDecodesTheCoverAtTheSlotSideAndNeverAbove() {
        val square = png(bitmap(COVER, COVER))
        assertEquals("a cover under the slot side keeps its own side", COVER, slotArt(square, SLOT_A105)?.side)
        assertEquals("a cover over the slot side is cut at the slot side", SLOT_R1, slotArt(square, SLOT_R1)?.side)
        val wide = bitmap(COVER, SHORT) { x, _ -> if (x < (COVER - SHORT) / 2 || x >= (COVER + SHORT) / 2) RED else GRAY }
        val s = requireNotNull(slotArt(png(wide), SLOT_A105)) { "a wide cover decodes" }
        assertEquals("a wide cover's slot is its shorter side", SHORT, s.side)
        assertEquals("a wide cover's slot is its center crop", SHORT * SHORT, s.pixels.count { it == GRAY })
        assertEquals("bytes that are no picture give no slot", null, slotArt(ByteArray(SHORT) { it.toByte() }, SLOT_R1))
    }

    @Test
    fun thePhoneSlotIsItsCenterCropAtTheSlotSide() {
        assertEquals("a large session picture is cut at the slot side", SLOT_R1, phoneSlot(bitmap(PHONE_W, PHONE_H), SLOT_R1).side)
        assertEquals("a small session picture keeps its own side", SMALL, phoneSlot(bitmap(SMALL, SMALL), SLOT_R1).side)
    }

    @Test
    fun thePhoneSlotNeverRecyclesTheSessionBitmap() {
        val b = bitmap(SMALL, SMALL)
        phoneSlot(b, SLOT_R1)
        assertFalse("the session bitmap is not recycled", b.isRecycled)
    }

    @Test
    fun aCoverWithAlphaGivesAnOpaqueSlot() {
        val half = bitmap(SMALL, SMALL) { x, _ -> if (x < SMALL / 2) CLEAR else GRAY }
        val s = requireNotNull(slotArt(png(half), SLOT_R1)) { "the cover decodes" }
        assertTrue("every slot pixel is opaque", s.pixels.all { it ushr ALPHA_SHIFT == OPAQUE })
        for (y in 0 until s.side) assertEquals("the transparent half reads black at row $y", BLACK, s.pixels[y * s.side])
    }

    private companion object {
        const val COVER = 600
        const val SHORT = 400
        const val SLOT_A105 = 824
        const val SLOT_R1 = 515
        const val PHONE_W = 1000
        const val PHONE_H = 800
        const val SMALL = 300
        const val QUALITY = 100
        const val GRAY = -0x7f7f80
        const val RED = -0x10000
        const val CLEAR = 0
        const val BLACK = -0x1000000
        const val OPAQUE = 0xFF
        const val ALPHA_SHIFT = 24
    }
}
