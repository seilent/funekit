package net.seilent.funekit.kit.stack

import net.seilent.funekit.kit.motion.MoveEnds
import net.seilent.funekit.kit.motion.MoveForms
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.motion.Overlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RemoveTest {
    private class Pg(val name: String) {
        override fun toString() = name
    }

    private class Removing(vararg names: String) {
        val pg = names.map(::Pg)
        val drops = mutableListOf<Pg>()
        val starts = mutableListOf<Turn<Pg>>()
        val shown = mutableListOf<Pg>()
        val stack = PageStack<Pg>(MoveForms(), { PageKind.Grid }, drop = { drops += it }, started = { starts += it }, dropped = { p, _ -> shown += p }) { MoveEnds() }
            .also { it.pages.add(pg[0]) }
        val kind: (Turn<Pg>) -> MoveKind = { MoveKind.T4 }
        var t = 0L

        init {
            for (p in pg.drop(1)) {
                stack.push(p, MoveKind.T3)
                rest()
            }
            starts.clear()
        }

        operator fun get(name: String): Pg = pg.first { it.name == name }

        fun names(): List<String> = stack.pages.map { it.name }

        fun rest() {
            stack.frame(t)
            while (stack.phase != Phase.Rest) {
                t += STEP
                stack.frame(t)
            }
            t += STEP
        }

        fun settled(o: Overlay) {
            stack.open(o)
            stack.frame(t)
            t += o.dur().toLong()
            stack.frame(t)
            t += STEP
        }
    }

    @Test
    fun aDeeperPageIsErasedAndTheTopStays() {
        val r = Removing("settings", "rescan", "eq")
        val snap = r.stack.snap
        r.stack.remove(r["rescan"], still = false, popKind = r.kind)
        r.rest()
        assertEquals(listOf("settings", "eq"), r.names())
        assertEquals(listOf(r["rescan"]), r.drops)
        assertTrue("an erase starts no turn", r.starts.isEmpty())
        assertEquals("the top is not redrawn", snap, r.stack.snap)
    }

    @Test
    fun theTopUnderAnOverlayIsErasedAtOnceWithTheOverlayKeptAndTheBackdropRedrawn() {
        val r = Removing("settings", "rescan")
        val o = Overlay(OverKind.Sheet)
        r.settled(o)
        val snap = r.stack.snap
        r.stack.remove(r["rescan"], still = false, popKind = r.kind)
        r.stack.frame(r.t)
        assertEquals(listOf("settings"), r.names())
        assertSame("the overlay stays over the page under", o, r.stack.overlay)
        assertTrue("no motion", r.starts.isEmpty())
        assertTrue("the backdrop is drawn again", r.stack.snap > snap)
        assertTrue("the page under shows when the overlay drops, not before", r.shown.isEmpty())
    }

    @Test
    fun aStillRemovalOfTheTopErasesItWithNoMotion() {
        val r = Removing("settings", "rescan")
        r.stack.remove(r["rescan"], still = true, popKind = r.kind)
        r.rest()
        assertEquals(listOf("settings"), r.names())
        assertTrue("no motion", r.starts.isEmpty())
        assertEquals(listOf(r["rescan"]), r.drops)
        assertEquals("the page under shows", listOf(r["settings"]), r.shown)
    }

    @Test
    fun theTopWithNoOverlayIsPoppedWithThePopKind() {
        val r = Removing("settings", "rescan")
        r.stack.remove(r["rescan"], still = false, popKind = r.kind)
        r.rest()
        assertEquals(listOf("settings"), r.names())
        assertEquals(listOf(MoveKind.T4), r.starts.map { it.kind })
        assertSame(r["rescan"], r.starts.single().from)
        assertTrue(r.starts.single().popping)
    }

    @Test
    fun aPageNotInTheStackChangesNothing() {
        val r = Removing("settings", "rescan")
        r.stack.remove(Pg("rescan"), still = false, popKind = r.kind)
        r.rest()
        assertEquals(listOf("settings", "rescan"), r.names())
        assertTrue(r.starts.isEmpty())
        assertTrue(r.drops.isEmpty())
    }

    @Test
    fun aRemovalAskedDuringATurnRunsAtRest() {
        val r = Removing("settings")
        val rescan = Pg("rescan")
        r.stack.push(rescan, MoveKind.T3)
        r.stack.frame(r.t)
        while (rescan !in r.stack.pages) {
            r.t += STEP
            r.stack.frame(r.t)
        }
        r.stack.remove(rescan, still = true, popKind = r.kind)
        r.t += STEP
        r.stack.frame(r.t)
        assertTrue("premise: the push still turns", r.stack.phase != Phase.Rest)
        assertEquals(listOf("settings", "rescan"), r.names())
        r.rest()
        assertEquals(listOf("settings"), r.names())
        assertEquals("only the push turned", listOf(MoveKind.T3), r.starts.map { it.kind })
    }

    private companion object {
        const val STEP = 16L
    }
}
