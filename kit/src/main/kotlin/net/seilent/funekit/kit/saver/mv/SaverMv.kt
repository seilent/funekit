package net.seilent.funekit.kit.saver.mv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.seilent.funekit.kit.saver.SaverGlyphs
import net.seilent.funekit.kit.saver.SaverPositionAt
import net.seilent.funekit.kit.saver.SaverWords
import java.util.concurrent.Executor
import kotlin.math.max
import kotlin.math.min

internal const val MV_SLOTS = 3

private class MvPlanJob(val w: SaverWords?) {
    var plan = MvPlan()

    @Volatile
    var done = false
}

class SaverMv(val frame: MvFrame, internal val glyphs: SaverGlyphs, private val worker: Executor) {
    var on by mutableStateOf(false)
        private set
    var pos: SaverPositionAt? = null
    internal var plan: MvPlan? = null
    internal var words: SaverWords? = null
    private var wantWords: SaverWords? = null
    private var job: MvPlanJob? = null
    internal val slots = Array(MV_SLOTS) { MvSlot() }
    private val clock = MvClock()
    private var fresh = true
    private var pushFrom = -1L
    private var seek = -1L
    private var lastPos = -1L
    internal val paints by lazy { MvPaints() }

    fun setWords(w: SaverWords?) {
        wantWords = w
    }

    fun begin() {
        on = true
        plan = null
        words = null
        job = null
        for (s in slots) s.clear()
        fresh = true
        pushFrom = -1
        seek = -1
        lastPos = -1
        clock.reset()
    }

    fun drop() {
        on = false
        plan = null
        words = null
        job = null
        for (s in slots) s.clear()
    }

    fun track(now: Long) {
        leave(now)
        lastPos = -1
        clock.reset()
        plan = null
        words = null
        job = null
        fresh = true
    }

    fun position(now: Long): Long = clock.pos(pos, now)

    fun step(now: Long) {
        if (!on) return
        val sought = clock.step(pos, now)
        val p = clock.pos(pos, now)
        if (sought) {
            leave(now)
            seek = p
        }
        lastPos = p
        val asked = job
        if (wantWords !== words && !(asked != null && asked.w === wantWords)) {
            val j = MvPlanJob(wantWords)
            job = j
            worker.execute {
                val w = j.w
                if (w != null) j.plan = mvPlan(w)
                j.done = true
            }
        }
        val ready = job
        if (ready != null && ready.done) {
            val push = !fresh && plan != null
            for (s in slots) {
                val sp = s.plan
                val begun = s.leave >= 0 || (push && sp != null && s.phrase >= 0 && s.g.isNotEmpty() && p >= 0 && p >= sp.lines[s.phrase].ms + s.lag)
                if (!begun) s.clear()
            }
            pushFrom = if (push) p else -1L
            plan = ready.plan
            words = ready.w
            job = null
            fresh = false
        }
        for (o in slots) {
            if (o.phrase < 0 || (o.plan === plan && o.leave < 0)) continue
            val op = o.plan
            if (op == null || (if (o.leave >= 0) now >= o.leave + mvOutMs else p < 0 || p >= mvOffIn(op, o.phrase) + o.lag + mvOutMs)) o.clear()
        }
        want(now)
    }

    fun keep() {
        for (s in slots) for (g in s.g) glyphs.keep(g.face, g.px, g.gid)
    }

    private fun find(k: Int): MvSlot? = slots.firstOrNull { it.phrase == k && it.plan != null && it.plan === plan && it.leave < 0 }

    private fun want(now: Long) {
        val q = max(0L, clock.pos(pos, now))
        val pl = plan ?: return
        val ws = words ?: return
        val i = mvLineAt(pl, q)
        val n = pl.lines.size
        for (k in max(0, i - 1)..min(i + 1, n - 1)) {
            val l = pl.lines[k]
            if (l.blank || (pushFrom >= 0 && l.ms <= pushFrom) || (seek >= 0 && l.ms < seek - mvOverlapMs)) continue
            if (find(k) != null) continue
            fun free(o: MvSlot): Boolean =
                o.phrase < 0 || (o.plan === pl && o.leave < 0 && o.phrase < k && q >= mvOffIn(pl, o.phrase) + o.lag + mvOutMs)
            val s = (if (free(slots[k % MV_SLOTS])) slots[k % MV_SLOTS] else null) ?: slots.firstOrNull { free(it) } ?: continue
            s.clear()
            if (!mvLay(frame, glyphs, pl, ws, s, k)) continue
            s.lag = if (seek >= 0 && l.ms <= seek) seek - l.ms else 0L
        }
    }

    private fun leave(now: Long) {
        val q = lastPos
        for (s in slots) {
            if (s.leave >= 0) continue
            var shown = false
            val sp = s.plan
            if (sp != null && s.phrase >= 0 && s.g.isNotEmpty() && q >= 0) {
                val l = sp.lines[s.phrase]
                shown = q >= l.ms + s.lag && q < mvOffIn(sp, s.phrase) + s.lag + mvOutMs
                s.cutE = q - l.ms - s.lag
                s.leave = now
            }
            if (!shown) s.clear()
        }
        seek = -1
        pushFrom = -1
    }
}
