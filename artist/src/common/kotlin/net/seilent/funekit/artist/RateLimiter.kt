package net.seilent.funekit.artist

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import net.seilent.funekit.core.Host

class RateLimiter(private val intervalMs: Long, private val clock: () -> Long = { Host.sys.monoMs() }) : SynchronizedObject() {
    private var next = Long.MIN_VALUE

    fun reserve(): Long = synchronized(this) {
        val now = clock()
        val at = maxOf(now, next)
        next = at + intervalMs
        at - now
    }

    fun backoff(ms: Long) = synchronized(this) {
        next = maxOf(next, clock() + ms)
    }

    fun acquire() {
        val wait = reserve()
        if (wait > 0) Host.sys.sleep(wait)
    }

    companion object {
        fun perMinute(n: Int, clock: () -> Long = { Host.sys.monoMs() }) = RateLimiter(60_000L / n, clock)
    }
}
