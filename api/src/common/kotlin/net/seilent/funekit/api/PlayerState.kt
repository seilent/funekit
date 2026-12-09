package net.seilent.funekit.api

import net.seilent.funekit.api.engine.Format
import net.seilent.funekit.api.engine.Output

data class Anchor(
    val frame: Long,
    val rate: Int,
    val elapsedNanos: Long,
    val running: Boolean,
    val durationMs: Long,
    val speedPct: Int = 100,
) {
    init {
        require(speedPct >= 1) { "speed $speedPct" }
    }

    fun ms(nowElapsedNanos: Long): Long {
        if (rate <= 0) return 0
        val base = frame / rate * NANOS + frame % rate * NANOS / rate
        val wall = if (running) (nowElapsedNanos - elapsedNanos).coerceAtLeast(0) else 0
        val run = wall / PERCENT * speedPct + wall % PERCENT * speedPct / PERCENT
        val ms = ((base + run) / MILLI).coerceAtLeast(0)
        return if (durationMs > 0) ms.coerceAtMost(durationMs) else ms
    }

    companion object {
        private const val NANOS = 1_000_000_000L
        private const val MILLI = 1_000_000L
        private const val PERCENT = 100
        val NONE = Anchor(0, 0, 0, false, 0)
    }
}

data class PlayFails(
    val seq: Int = 0,
    val cardSeq: Int = 0,
    val run: Int = 0,
    val runN: Int = 0,
    val title: String = "",
    val card: Boolean = false,
) {
    companion object {
        val NONE = PlayFails()
    }
}

data class PlayerState(
    val queueSize: Int = 0,
    val queueRevision: Long = 0,
    val index: Int = -1,
    val track: Long? = null,
    val origin: Listing? = null,
    val playing: Boolean = false,
    val anchor: Anchor = Anchor.NONE,
    val shuffle: Boolean = false,
    val repeat: Repeat = Repeat.Off,
    val route: Output = Output.System,
    val resampled: Boolean = false,
    val input: Format? = null,
    val output: Format? = null,
    val xruns: Long = 0,
    val book: Boolean = false,
    val sleepAtNanos: Long? = null,
    val sleepEnd: Boolean = false,
    val service: Long? = null,
    val fails: PlayFails = PlayFails.NONE,
    val noOutput: Boolean = false,
    val starts: Int = 0,
    val stretch: Boolean = false,
    val bookRestMs: Long? = null,
) {
    val durationMs: Long get() = anchor.durationMs

    fun sleepLeftMs(nowElapsedNanos: Long): Long = when {
        sleepAtNanos != null -> ((sleepAtNanos - nowElapsedNanos) / MILLI).coerceAtLeast(0)
        sleepEnd -> (durationMs - anchor.ms(nowElapsedNanos)).coerceAtLeast(0) * PERCENT / anchor.speedPct
        else -> 0
    }

    private companion object {
        const val MILLI = 1_000_000L
        const val PERCENT = 100
    }
}
