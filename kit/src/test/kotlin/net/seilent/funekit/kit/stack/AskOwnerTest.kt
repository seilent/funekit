package net.seilent.funekit.kit.stack

import net.seilent.funekit.kit.motion.MoveEnds
import net.seilent.funekit.kit.motion.MoveForms
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.motion.Overlay
import net.seilent.funekit.kit.overlay.VolumeHud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AskOwnerTest {
    private fun stack(vararg pages: String): PageStack<String> = PageStack<String>(MoveForms(), { PageKind.Hub }) { MoveEnds() }.also { it.pages.addAll(pages) }

    private fun settled(s: PageStack<String>, o: Overlay): Long {
        s.open(o)
        s.frame(0)
        s.frame(SETTLE)
        assertFalse("premise: the overlay is settled", o.closing || o.moving(SETTLE))
        return SETTLE
    }

    private fun plate(at: Long): Pair<Overlay, VolumeHud> {
        val hud = VolumeHud()
        hud.show(at, LEVEL, true, ARTIST, TITLE)
        return Overlay(OverKind.Volume, hud) to hud
    }

    @Test
    fun anAcceptForASheetLeavesTheEntryItsPickOpened() {
        val s = stack(HUB)
        val sheet = Overlay(OverKind.Sheet)
        val t = settled(s, sheet)
        val keyboard = Overlay(OverKind.Keyboard)
        s.accept()
        s.open(keyboard)
        s.accept()
        s.frame(t + STEP)
        assertSame("the entry the pick opened is up", keyboard, s.overlay)
        assertFalse("and not closing", keyboard.closing)
    }

    @Test
    fun aCloseForASheetLeavesTheEntryOpenedAfterIt() {
        val s = stack(HUB)
        val sheet = Overlay(OverKind.Sheet)
        val t = settled(s, sheet)
        val keyboard = Overlay(OverKind.Keyboard)
        s.accept()
        s.open(keyboard)
        s.close()
        s.frame(t + STEP)
        assertSame("the entry opened after the sheet's close is up", keyboard, s.overlay)
        assertFalse("and not closing", keyboard.closing)
    }

    @Test
    fun aCloseWhileAnOpenIsQueuedClosesThatOverlay() {
        val s = stack(HUB)
        val sheet = Overlay(OverKind.Sheet)
        s.open(sheet)
        s.close()
        s.frame(0)
        assertTrue("the close asked with the sheet queued closes it", sheet.closing)
        assertNull("closed before it drew, it leaves in that frame", s.overlay)
    }

    @Test
    fun aCutForAJumpGridLeavesThePlateOpenedAfterIt() {
        val s = stack(HUB)
        val grid = Overlay(OverKind.Jump)
        val t = settled(s, grid)
        val (plate, hud) = plate(t)
        s.accept()
        s.open(plate)
        s.cut()
        s.frame(t + STEP)
        assertSame("the plate opened after the grid's cut is up", plate, s.overlay)
        assertFalse("and not closing", hud.closing(t + STEP))
    }

    @Test
    fun aCutPushForASheetLeavesThePlateAndPushesNothing() {
        val s = stack(HUB)
        val sheet = Overlay(OverKind.Sheet)
        val t = settled(s, sheet)
        val (plate, hud) = plate(t)
        s.accept()
        s.open(plate)
        s.cutPush(ALBUM, MoveKind.T3)
        s.frame(t + STEP)
        assertSame("the plate opened after the sheet's cut push is up", plate, s.overlay)
        assertFalse("and not closing", hud.closing(t + STEP))
        assertNull("no push starts", s.turn)
        assertEquals("the pages stay", listOf(HUB), s.pages.toList())
    }

    private companion object {
        const val STEP = 16L
        const val SETTLE = 2000L
        const val HUB = "hub"
        const val ALBUM = "album"
        const val LEVEL = 50
        const val ARTIST = "artist"
        const val TITLE = "title"
    }
}
