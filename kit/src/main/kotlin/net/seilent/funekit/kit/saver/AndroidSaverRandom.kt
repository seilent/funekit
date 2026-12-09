package net.seilent.funekit.kit.saver

import org.apache.commons.rng.UniformRandomProvider
import org.hipparchus.random.MersenneTwister

internal class AndroidSaverRandom(from0: Int, owed0: Int = 0) : SaverRandom {
    private var from = from0
    private var owed = owed0
    private var used = 0
    private val mt = MersenneTwister(from0)
    private val draws = object : UniformRandomProvider {
        override fun nextInt(): Int = word().toInt()

        override fun nextLong(): Long = throw UnsupportedOperationException()
    }

    private fun word(): Long {
        if (owed > 0) {
            repeat(owed) { mt.nextInt() }
            used += owed
            owed = 0
        }
        used++
        return mt.nextInt().toUInt().toLong()
    }

    override fun seed(s: Int) {
        mt.setSeed(s)
        from = s
        owed = 0
        used = 0
    }

    override fun next(): Long = word()

    override fun uniform(lo: Long, hi: Long): Long = lo + draws.nextInt((hi - lo + 1).toInt())

    override fun copy(): SaverRandom = AndroidSaverRandom(from, used + owed)
}
