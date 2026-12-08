package net.seilent.funekit.kit

import kotlin.math.exp

const val BUSY_DOTS = 5
const val BUSY_LOOP_MS = 4400L
const val BUSY_DOT_U = 2
private const val STAGGER_MS = 200L
private const val END_MS = 2500L
private const val EASE_MS = 500.0
private const val LINE_END_MS = 2000.0
private const val LINE_MS = 1500.0
private const val START = 0.1
private const val LEG = 33.0
private const val MID = 33.1
private const val LATE = 66.1
private const val LAST = 34.0
private const val SPAN = 100.0

private fun easeIn(t: Double): Double = (exp(t) - 1) / (exp(1.0) - 1)

fun busyDotAt(ms: Long): Double {
    val t = ms.toDouble()
    return when {
        t < EASE_MS -> START + LEG * (1 - easeIn(1 - t / EASE_MS))
        t < LINE_END_MS -> MID + LEG * (t - EASE_MS) / LINE_MS
        else -> LATE + LAST * easeIn((t - LINE_END_MS) / EASE_MS)
    }
}

fun busyDotX(x0: Int, x1: Int, dot: Int, t: Long): Int {
    val lt = t % BUSY_LOOP_MS - dot * STAGGER_MS
    if (lt < 0 || lt >= END_MS) return -1
    return x0 + ((busyDotAt(lt) - START) * (x1 - x0) / SPAN).toInt()
}

fun busyDots(x0: Int, x1: Int, t: Long): IntArray = (0 until BUSY_DOTS).map { busyDotX(x0, x1, it, t) }.filter { it >= 0 }.toIntArray()
