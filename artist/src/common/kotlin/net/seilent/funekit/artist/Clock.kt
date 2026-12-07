package net.seilent.funekit.artist

import kotlinx.io.IOException
import net.seilent.funekit.core.Host
import net.seilent.funekit.core.Waiter

interface Clock {
    fun now(): Long

    fun park(until: Long)

    fun condition(): Cond

    companion object {
        val SYSTEM: Clock = object : Clock {
            override fun now() = Host.sys.monoMs()

            override fun park(until: Long) {
                while (true) {
                    val left = until - now()
                    if (left <= 0) return
                    Host.sys.sleep(left)
                }
            }

            override fun condition(): Cond = WaiterCond(Host.sys.waiter())
        }
    }
}

interface Cond {
    fun await(run: HttpRun?, until: Long?, ready: () -> Boolean)

    fun signalAll()
}

private class WaiterCond(private val waiter: Waiter) : Cond {
    override fun await(run: HttpRun?, until: Long?, ready: () -> Boolean) {
        run?.enter(this)
        try {
            var cancelled = false
            waiter.await(until) {
                when {
                    ready() -> true
                    run?.cancelled == true -> {
                        cancelled = true
                        true
                    }
                    else -> false
                }
            }
            if (cancelled) throw IOException("cancelled")
        } finally {
            run?.leave(this)
        }
    }

    override fun signalAll() = waiter.signalAll()
}
