package net.seilent.funekit.kit.saver

import kotlin.math.roundToLong
import kotlin.math.sqrt

private const val UNIT = 1 shl 30
internal const val DEFAULT_SEED = 5489

internal interface SaverRandom {
    fun seed(s: Int)
    fun next(): Long
    fun uniform(lo: Long, hi: Long): Long
    fun copy(): SaverRandom
}

internal fun SaverRandom.triangular(lo: Long, mode: Long, hi: Long): Long {
    val a = ms(lo).toDouble()
    val c = ms(mode).toDouble()
    val b = ms(hi).toDouble()
    if (b <= a) return ms(lo).toLong()
    val u = uniform(0, UNIT - 1L).toDouble() / UNIT.toDouble()
    val f = (c - a) / (b - a)
    val x = if (u < f) a + sqrt(u * (b - a) * (c - a)) else b - sqrt((1 - u) * (b - a) * (b - c))
    return lround(x)
}

internal fun lround(x: Double): Long = if (x >= 0) x.roundToLong() else if (x.isNaN()) 0L else -(-x).roundToLong()
