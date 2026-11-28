package net.seilent.funekit.kit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class BusyDotsTest {
    @Test
    fun theCurveEasesOutRunsLinearAndEasesIn() {
        val at = listOf(0L, 250L, 499L, 500L, 1250L, 1999L, 2000L, 2250L, 2499L).map(::busyDotAt)
        val want = listOf(0.1, 20.641158, 33.061551, 33.1, 49.6, 66.078, 66.1, 78.936383, 99.992533)
        for (i in want.indices) assertEquals("at step $i", want[i], at[i], TOLERANCE)
    }

    @Test
    fun eachDotStartsTwoHundredMsAfterTheOneBefore() {
        assertArrayEquals(intArrayOf(321, 293, 265, 223, 150), busyDots(X0, X1, 1000L))
        assertEquals(busyDotX(X0, X1, 0, 1000L), busyDotX(X0, X1, 1, 1200L))
        assertEquals(busyDotX(X0, X1, 0, 1000L), busyDotX(X0, X1, 4, 1800L))
    }

    @Test
    fun aDotPastItsRunIsAbsent() {
        assertEquals(-1, busyDotX(X0, X1, 0, 2600L))
        assertArrayEquals(intArrayOf(617, 524, 462, 434), busyDots(X0, X1, 2600L))
        assertArrayEquals(intArrayOf(), busyDots(X0, X1, 4399L))
        assertEquals("a dot before its start is absent", -1, busyDotX(X0, X1, 1, 100L))
    }

    @Test
    fun theDotsLoopEvery4400Ms() {
        assertArrayEquals(busyDots(X0, X1, 1000L), busyDots(X0, X1, 1000L + BUSY_LOOP_MS))
    }

    @Test
    fun theXRunsOverTheBarFromItsLeft() {
        assertEquals(X0, busyDotX(X0, X1, 0, 0L))
        assertEquals(X0 + 639, busyDotX(X0, X1, 0, 2499L))
        assertEquals(10 + 7, busyDotX(10, 30, 0, 750L))
    }

    private companion object {
        const val X0 = 40
        const val X1 = 680
        const val TOLERANCE = 1e-5
    }
}
