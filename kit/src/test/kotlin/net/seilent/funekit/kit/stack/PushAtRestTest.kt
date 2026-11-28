package net.seilent.funekit.kit.stack

import net.seilent.funekit.kit.motion.MoveEnds
import net.seilent.funekit.kit.motion.MoveForms
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.motion.Overlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PushAtRestTest {
    private class Pg(val name: String) {
        override fun toString() = name
    }

    private class Pushing {
        val starts = mutableListOf<Turn<Pg>>()
        val stack = PageStack<Pg>(MoveForms(), { PageKind.Grid }, started = { starts += it }) { MoveEnds() }
            .also { it.pages.add(Pg("settings")) }
        var t = 0L

        fun names(): List<String> = stack.pages.map { it.name }

        fun step() {
            t += STEP
            stack.frame(t)
        }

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

        fun closing() {
            val o = Overlay(OverKind.Dlg)
            settled(o)
            stack.accept()
            stack.frame(t)
            assertTrue("premise: the dialog closes", o.closing)
        }
    }

    @Test
    fun aPushAskedWhileADialogClosesRunsInTheFrameTheDialogDrops() {
        val r = Pushing()
        val rescan = Pg("rescan")
        r.closing()
        r.stack.pushAtRest(rescan, MoveKind.T3)
        r.step()
        assertNotNull("premise: the dialog still closes", r.stack.overlay)
        assertTrue("nothing turns under a closing dialog", r.starts.isEmpty())
        while (r.stack.overlay != null) r.step()
        assertEquals("the push starts in the frame the dialog drops", listOf(MoveKind.T3), r.starts.map { it.kind })
        assertSame(rescan, r.starts.single().to)
        r.rest()
        assertEquals(listOf("settings", "rescan"), r.names())
    }

    @Test
    fun aPushAskedAtRestRunsAtTheNextFrame() {
        val r = Pushing()
        val rescan = Pg("rescan")
        r.stack.pushAtRest(rescan, MoveKind.T3)
        r.stack.frame(r.t)
        assertEquals(listOf(MoveKind.T3), r.starts.map { it.kind })
        assertSame(rescan, r.starts.single().to)
        r.rest()
        assertEquals(listOf("settings", "rescan"), r.names())
    }

    @Test
    fun aPushWhoseOkTurnsFalseBeforeItRunsPushesNothing() {
        val r = Pushing()
        var ok = true
        r.closing()
        r.stack.pushAtRest(Pg("rescan"), MoveKind.T3) { ok }
        r.step()
        ok = false
        while (r.stack.overlay != null) r.step()
        r.rest()
        assertTrue("nothing turns", r.starts.isEmpty())
        assertNull(r.stack.turn)
        assertEquals(listOf("settings"), r.names())
    }

    @Test
    fun aPushAskedDuringATurnRunsOnceTheTurnRests() {
        val r = Pushing()
        val eq = Pg("eq")
        val rescan = Pg("rescan")
        r.stack.push(eq, MoveKind.T3)
        r.stack.frame(r.t)
        r.stack.pushAtRest(rescan, MoveKind.T3)
        r.step()
        assertTrue("premise: the first push still turns", r.stack.phase != Phase.Rest)
        assertEquals("one turn so far", listOf(eq), r.starts.map { it.to })
        r.rest()
        assertEquals(listOf("settings", "eq", "rescan"), r.names())
        assertEquals(listOf(eq, rescan), r.starts.map { it.to })
        assertSame(eq, r.starts[1].from)
    }

    private companion object {
        const val STEP = 16L
    }
}
