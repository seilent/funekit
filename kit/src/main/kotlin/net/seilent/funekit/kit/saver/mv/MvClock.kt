package net.seilent.funekit.kit.saver.mv

import net.seilent.funekit.kit.saver.SaverPositionAt
import net.seilent.funekit.kit.saver.WORD_SLACK_MS
import kotlin.math.max
import kotlin.math.min

private const val RATE = 1024L
private const val GAIN = 4L
private const val REACH = 256L
private const val TWO = 2L

internal class MvClock {
    private var at = -1L
    private var pos = 0L
    private var top = 0L
    private var rate = RATE
    private var run = false
    private var step = 0L
    var lastRaw = -1L
        private set
    var lastNow = -1L
        private set

    fun reset() {
        at = -1
        step = 0
        lastRaw = -1
        lastNow = -1
    }

    fun raw(p: SaverPositionAt?, now: Long): Long = p?.at(now) ?: -1L

    fun pos(p: SaverPositionAt?, now: Long): Long {
        if (at < 0) return raw(p, now)
        val ahead = if (run) min((now - at) * rate / RATE, top - pos) else 0L
        return pos + max(0L, ahead)
    }

    fun step(p: SaverPositionAt?, now: Long): Boolean {
        val raw = raw(p, now)
        val est = pos(p, now)
        if (raw < 0 || p == null) {
            at = -1
            step = 0
            run = false
        } else {
            val running = p.at(now + 1) > raw
            val d = if (lastRaw >= 0) raw - lastRaw else 0L
            if (!running) step = 0 else if (d > 0 && d <= WORD_SLACK_MS) step = d
            val err = raw + step / TWO - est
            val snap = at < 0 || err > WORD_SLACK_MS || err < -WORD_SLACK_MS || (!running && est < raw)
            pos = if (snap) raw else est
            at = now
            top = raw + WORD_SLACK_MS
            rate = if (snap || !running) RATE else RATE + (err * GAIN).coerceIn(-REACH, REACH)
            run = running
        }
        val seek = raw >= 0 && lastRaw >= 0 && lastNow >= 0 &&
            (raw < lastRaw - WORD_SLACK_MS || raw > lastRaw + (now - lastNow) + WORD_SLACK_MS)
        if (seek) pos = raw
        lastRaw = raw
        lastNow = now
        return seek
    }
}
