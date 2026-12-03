package net.seilent.funekit.screens.host

import net.seilent.funekit.api.PlayFails
import net.seilent.funekit.kit.Toast
import net.seilent.funekit.kit.ToastPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FailRunTest {
    private val toast = Toast()
    private val fails = FailToast()
    private val fits: (String) -> Boolean = { true }

    private fun tick(now: Long, blocked: Boolean = false, mounts: Int = 0) {
        toast.frame(ToastPlace.Top, SURFACE, now)
        fails.tick(toast, blocked, !blocked, mounts, now, fits)
        toast.frame(ToastPlace.Top, SURFACE, now)
    }

    private fun failed(seq: Int, run: Int, runN: Int, title: String = TITLE, now: Long = 0L, mounts: Int = 0) =
        fails.read(PlayFails(seq, seq, run, runN, title, true), true, mounts, toast, now)

    private fun started() = fails.read(PlayFails.NONE, true, 0, toast, 0L)

    @Test
    fun aSecondFailInTheRunRaisesTheShownCount() {
        started()
        failed(1, 1, 1)
        tick(0)
        assertEquals("Can't play $TITLE.", toast.artist)
        failed(2, 1, 2, OTHER, 500)
        tick(500)
        tick(500 + SWAP_MS)
        assertEquals("a second fail of the run raises the shown count (funeOS player/ui/app.cpp App::fail_read :22020-22038, v0.4.5)", "Can't play 2 songs.", toast.artist)
        assertTrue(toast.typed)
    }

    @Test
    fun aNewRunWhileOneShowsSplitsItsCount() {
        started()
        failed(1, 1, 1)
        tick(0)
        failed(4, 2, 2, OTHER, 500)
        tick(500)
        tick(500 + SWAP_MS)
        assertEquals("the toast takes the new run's count, the rest is owed (funeOS player/ui/app.cpp App::fail_read :22029-22031, v0.4.5)", "Can't play 2 songs.", toast.artist)
    }

    @Test
    fun aShownFailHiddenByADialogIsOwedAgain() {
        started()
        failed(1, 1, 1)
        tick(0)
        assertTrue("premise: shown", toast.visible(100))
        tick(200, blocked = true)
        assertFalse("a block hides it", toast.visible(200))
        tick(300)
        assertTrue("and owes it again before its end (funeOS player/ui/app.cpp App::fail_tick :22096-22103, v0.4.5)", toast.visible(300))
        assertEquals("Can't play $TITLE.", toast.artist)
    }

    @Test
    fun aSwapAcrossACardChangeIsDropped() {
        started()
        failed(1, 1, 1)
        tick(0)
        failed(2, 1, 2, OTHER, 500)
        tick(500, mounts = 1)
        tick(500 + SWAP_MS, mounts = 1)
        assertEquals("a swap held across a mounts change is dropped (funeOS player/ui/app.cpp App::fail_tick :22123-22128, v0.4.5)", "Can't play $TITLE.", toast.artist)
    }

    @Test
    fun aCardOutDropsAnOwedFail() {
        started()
        failed(1, 1, 1)
        tick(0, blocked = true)
        assertFalse("premise: owed under the block", toast.visible(0))
        fails.cardOut(toast, 100)
        tick(200)
        assertFalse("a card out drops what is owed (funeOS player/ui/app.cpp App::fail_card_out :22143-22155, v0.4.5)", toast.visible(200))
        assertFalse(fails.active)
    }

    @Test
    fun aFailCountSeenAtTheFirstReadToastsNothing() {
        fails.read(PlayFails(3, 3, 1, 3, TITLE, true), true, 0, toast, 0L)
        tick(0)
        assertFalse("the first read is the base", toast.visible(0))
    }

    companion object {
        private const val SURFACE = 1280
        private const val SWAP_MS = 400L
        private const val TITLE = "Night Run"
        private const val OTHER = "Cold Lake"
    }
}
