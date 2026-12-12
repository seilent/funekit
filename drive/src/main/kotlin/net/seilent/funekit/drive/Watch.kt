package net.seilent.funekit.drive

import android.util.JsonWriter
import android.view.Choreographer
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.Hit
import net.seilent.funekit.kit.touch.TouchPhase
import net.seilent.funekit.kit.touch.TouchWatch
import kotlin.math.abs

private const val KEEP = 64
private const val NEAR_PX = 2f
private const val MISSED = "missed"
private const val UP = "up"
private const val CANCEL = "cancel"

internal class Seen(val held: Boolean, val last: Long, val returned: Long)

internal class Aimed(val seq: Int, val at: Offset, val expect: String) {
    var down: String? = null
    var downAt = 0L
    var end: String? = null
    var endAt = 0L
    var atDown: Seen? = null
    var atEnd: Seen? = null
    val done = CompletableDeferred<Unit>()
}

internal object Watch : TouchWatch {
    var downs = 0
        private set
    var lastSeq = 0
        private set
    private var armed: Aimed? = null
    private val aims = LinkedHashMap<Int, Aimed>()
    private val live = HashMap<Long, Aimed>()

    fun hook(a: Arbiter?) {
        if (a != null && a.watch !== this) a.watch = this
    }

    fun unhook(a: Arbiter?) {
        if (a?.watch === this) a.watch = null
    }

    fun arm(seq: Int, at: Offset, expect: String) {
        armed?.done?.complete(Unit)
        val r = Aimed(seq, at, expect)
        armed = r
        aims[seq] = r
        lastSeq = seq
        while (aims.size > KEEP) aims.remove(aims.keys.first())
    }

    fun ended(seq: Int): Boolean = aims[seq]?.end != null || seq <= lastSeq && seq !in aims

    override fun seen(phase: TouchPhase, hit: Hit?, at: Offset, downAt: Long, uptime: Long) {
        val list = if (hit == null) Drive.bound?.host?.arbiter?.listName(at) else null
        Trace.add(phase.name.lowercase(), hitWord(hit, list), uptime)
        when (phase) {
            TouchPhase.Down -> {
                downs++
                val r = armed ?: return
                if (abs(at.x - r.at.x) > NEAR_PX || abs(at.y - r.at.y) > NEAR_PX) return
                armed = null
                val s = hitWord(hit, list)
                r.down = if (s == r.expect || hit == null) s else "$MISSED ${hitId(hit)}"
                r.downAt = downAt
                live[downAt] = r
                later { r.atDown = seen() }
            }
            TouchPhase.Up, TouchPhase.Cancel -> {
                val r = live.remove(downAt) ?: return
                r.end = if (phase == TouchPhase.Up) UP else CANCEL
                r.endAt = uptime
                later {
                    r.atEnd = seen()
                    r.done.complete(Unit)
                }
            }
        }
    }

    private fun later(f: () -> Unit) = Choreographer.getInstance().postFrameCallback { f() }

    private fun seen(): Seen? = Drive.bound?.host?.idle?.let { Seen(it.held, it.last, it.returned) }

    suspend fun resolved(c: Call, words: String): String {
        val t = words.split(' ').filter { it.isNotEmpty() }
        val seq = t.getOrNull(0)?.toIntOrNull() ?: throw Refusal("$UNKNOWN seq")
        val bound = t.getOrNull(1)?.toLongOrNull() ?: throw Refusal("$UNKNOWN bound")
        if (bound > MAX_WAIT) throw Refusal(BAD_BOUND)
        val r = aims[seq] ?: throw Refusal("$UNKNOWN seq $seq")
        withTimeoutOrNull(bound) { r.done.await() }
        if (armed === r) armed = null
        return json {
            name("seq").value(seq)
            name("down").value(r.down ?: NONE)
            name("downAt").value(r.downAt)
            name("end").value(r.end ?: NONE)
            name("endAt").value(r.endAt)
            name("atDown")
            seenJson(r.atDown)
            name("atEnd")
            seenJson(r.atEnd)
            epoch(c)
        }
    }

    private fun JsonWriter.seenJson(s: Seen?) {
        if (s == null) {
            nullValue()
            return
        }
        beginObject()
        name("held").value(s.held)
        name("last").value(s.last)
        uptime("returned", s.returned)
        endObject()
    }
}
