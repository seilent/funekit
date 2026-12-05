package net.seilent.funekit.kit.saver.mv

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import net.seilent.funekit.fx
import net.seilent.funekit.fxProgress
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.saver.A256
import net.seilent.funekit.kit.saver.SaverGlyphs
import net.seilent.funekit.kit.saver.SaverPositionAt
import net.seilent.funekit.kit.saver.SaverRect
import net.seilent.funekit.kit.saver.SaverWords
import net.seilent.funekit.kit.saver.alpha256
import net.seilent.funekit.kit.saver.ms
import java.util.concurrent.Executor
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

internal const val MV_SLOTS = 3
private const val TWO = 2L
private const val THIRDS = 3L
private const val A_BITS = 8

private val full = A256.toInt()
private val fadeMs = ms(fx(Tok.motion_backdropFade)).toLong()
private val halfMs = fadeMs / TWO
private val flashUp = max(1L, ms(fx(Tok.motion_mvFlashUp)).toLong())
private val flashHold = ms(fx(Tok.motion_mvFlashHold)).toLong()
private val flashDown = max(1L, ms(fx(Tok.motion_mvFlashDown)).toLong())
private val cutMs = ms(fx(Tok.motion_mvCut)).toLong()
private val openMs = ms(fx(Tok.motion_mvOpen)).toLong()
private val flashPeak = alpha256(fx(Tok.mvFlash)).toLong()
private val cardFadeMs = ms(fx(Tok.motion_mvCardFade)).toLong()

private val noMap = IntArray(0)

class MvGround(val bitmap: Bitmap, val map: IntArray, val lab: MvLab)

private class MvPlanJob(val w: SaverWords?) {
    var plan = MvPlan()

    @Volatile
    var done = false
}

class SaverMv(val frame: MvFrame, internal val glyphs: SaverGlyphs, private val worker: Executor) {
    var on by mutableStateOf(false)
        private set
    var pos: SaverPositionAt? = null
    var running: (() -> Boolean)? = null
    var freed: (() -> Unit)? = null
    var log: ((String) -> Unit)? = null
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
    internal val camera = MvCamera(frame.w, frame.h)
    var ground: MvGround? = null
        private set
    var groundKey = 0L
        private set
    private var laid = false
    private var awaiting = false
    internal var walk = MvWalk(IntArray(0), IntArray(0))
        private set
    private var dipAt = -1L
    private var upAt = -1L
    private var landAt = -1L
    private var openAt = -1L
    private var inAt = -1L
    private var haltAt = -1L
    private var turnAt = -1L
    private var turnMix = -1
    private val turnE = MvExpo()
    private var turnK = full
    private val turnPose = MvPose()
    private val lastPose = MvPose()
    internal var mixing = false
        private set
    internal var froze = false
        private set
    internal var lastMix = -1
        private set
    private var lastK = full
    private val lastE = MvExpo()
    private var shownLead = 0L
    private var oldPivot = -1L
    private var oldOpen = -1L
    private var oldLead = 0L
    private var oldLanded = -1L
    private var oldSeeks = 0
    private var oldGen = 0
    private var oldOk = false
    private var oldEnd = -1L
    private var oldClosed = -1L
    internal val oldPose = MvPose()
    private var nextAt = -1L
    internal val nextPose = MvPose()
    private var seeks = 0
    private var planGen = 0
    private val mixAt = MvMixAt()
    internal var effects: MvFx? = null
        private set
    private val lab: MvLab? get() = ground?.lab
    private val scratch = MvScratch()
    private val onePose = arrayListOf(MvPose())
    private val shown = ArrayList<SaverRect>(MV_SLOTS)
    private val viewPose = MvPose()
    private val viewMap = IntArray(mvBands * mvBands)
    internal var title = ""
    internal var artist = ""
    internal var card = MvSlot()
        private set
    internal var cardOld = MvSlot()
        private set
    private var cardTitle: String? = null
    private var cardArtist: String? = null
    internal var cardAt = -1L
        private set
    private var cardReadyAt = -1L
    internal var cardWas = 0
        private set
    private var cardLab: MvLab? = null
    private val cardPose = MvPose()
    internal var restAt = -1L
        private set
    val resting: Boolean get() = restAt >= 0
    internal val restFrom = MvPose()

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
        haltAt = -1
        oldLead = 0
        shownLead = 0
        turnAt = -1
        inAt = -1
        openAt = -1
        landAt = if (laid) 0L else -1L
        awaiting = !laid
        restAt = -1
        dropCards()
        clock.reset()
        if (effects == null) {
            val j = MvFx(frame)
            effects = j
            worker.execute { j.build() }
        }
    }

    fun drop() {
        on = false
        plan = null
        words = null
        job = null
        for (s in slots) s.clear()
        turnAt = -1
        inAt = -1
        dropCards()
        effects?.drop()
        effects = null
        if (restAt >= 0) return
        dipAt = -1
        upAt = -1
        dropGround()
    }

    fun track(now: Long) {
        turnMix = if (mixing) lastMix else -1
        turnE.set(lastE.gain, lastE.lift)
        turnK = lastK
        turnPose.set(if (froze) nextPose else lastPose)
        if (mixing) oldClosed = oldPivot
        oldLead = 0
        shownLead = 0
        turnAt = now
        inAt = now
        openAt = now
        walk.landed = if (laid && dipAt < 0) 0L else -1L
        landAt = if (walk.landed < 0) -1L else now
        leave(now)
        cardSwap(now, max(0L, lastPos))
        cardTitle = null
        awaiting = true
        lastPos = -1
        haltAt = -1
        clock.reset()
        plan = null
        words = null
        job = null
        fresh = true
    }

    fun position(now: Long): Long = clock.pos(pos, now)

    internal fun fits(g: MvGround): Boolean = g.bitmap.width == frame.h && g.lab.cell == mvLabCell(frame.w)

    internal fun ground(g: MvGround?, key: Long, now: Long, up: Boolean) {
        if (g != null && !fits(g)) return
        if (laid && key == groundKey && g === ground) return
        if (laid && key == groundKey && ground != null && g != null) {
            ground = g
            val landed = walk.landed
            walk = mvWalk(g.map, frame.h)
            walk.landed = landed
            return
        }
        upAt = if (!up) -1L else if (dipAt >= 0) max(now, dipAt + halfMs) else now
        dipAt = -1
        ground = g
        walk = mvWalk(g?.map ?: noMap, frame.h)
        walk.landed = max(0L, position(now))
        landAt = now
        turnAt = -1
        groundKey = key
        laid = true
        awaiting = false
        val p = position(now)
        val pl = plan
        for (s in slots) {
            if (pl == null || s.plan !== pl || s.leave >= 0 || s.phrase < 0) continue
            val l = pl.lines[s.phrase]
            val from = if (l.pair >= 0 && l.pair < s.phrase) pl.lines[l.pair].ms else l.ms
            if (p < from + s.lag) s.clear()
        }
    }

    internal fun dip(now: Long, up: Boolean) {
        if (up) {
            if (dipAt < 0) dipAt = now - (full - groundA(now)) * halfMs / full
            upAt = -1
            walk.landed = -1
            landAt = -1
            return
        }
        dropGround()
    }

    internal fun dropGround() {
        if (!laid && ground == null) return
        ground = null
        laid = false
        groundKey = 0
    }

    internal fun rest(now: Long) {
        pose(now, restFrom)
        restAt = now
    }

    internal fun restEnd() {
        if (restAt < 0) return
        restAt = -1
        if (on) return
        dipAt = -1
        upAt = -1
        dropGround()
    }

    internal fun groundA(now: Long): Int = when {
        upAt >= 0 -> if (halfMs > 0) ((now - upAt) * full / halfMs).coerceIn(0L, A256).toInt() else full
        dipAt >= 0 -> if (halfMs > 0) full - ((now - dipAt) * full / halfMs).coerceIn(0L, A256).toInt() else 0
        else -> full
    }

    internal fun cardIn(now: Long): Int {
        val half = max(1L, halfMs)
        return if (inAt < 0) full else ((now - inAt - half).coerceIn(0L, half) * full / half).toInt()
    }

    private fun calm(now: Long): Int = if (haltAt < 0) full else (full - full * (now - haltAt).coerceIn(0L, flashDown) / flashDown).toInt()

    private fun lift(): Long = if (openAt < 0 || landAt < 0) -1L else max(openAt + openMs, landAt)

    internal fun cardOn(now: Long): Int {
        val l = lift()
        return if (l < 0 || now < l) full else (full - full * min(now - l, flashDown) / flashDown).toInt()
    }

    internal fun open(p: MvPlan, pos: Long, inA: Int, onA: Int): Int {
        if (p.first < 0 || p.lines[p.first].ms < flashUp + flashHold || pos < 0) return 0
        val l = p.lines[p.first]
        val lead = if (l.cut) l.ms - max(1L, cutMs / THIRDS) else l.ms
        val lift = min(max(openMs, if (walk.landed < 0) lead else walk.landed), lead)
        val drop = l.cut && lift == lead
        val a = if (pos < lift) flashPeak else if (!drop && pos < lift + flashDown) flashPeak - flashPeak * (pos - lift) / flashDown else 0L
        return (min(a, flashPeak * onA / full) * inA / full).toInt()
    }

    internal fun cardUp(now: Long, pos: Long): Boolean {
        val p = plan ?: return false
        return pos >= 0 && open(p, pos, cardIn(now), cardOn(now)) >= flashPeak && pos < max(openMs, walk.landed)
    }

    internal fun pose(now: Long, o: MvPose) {
        if (turnAt >= 0) {
            o.set(turnPose)
            return
        }
        val p = position(now)
        camera.pose(if (p >= 0) plan else null, walk, max(0L, p), o)
    }

    internal fun expoAt(now: Long, a: Int, out: MvExpo) {
        val p = position(now)
        val k = calm(now) * a shr A_BITS
        if (turnAt >= 0) {
            val d = ((full - (now - turnAt) * full / max(1L, halfMs)).coerceIn(0L, A256) * (if (turnK > 0) min(full, k * full / turnK) else 0) shr A_BITS).toInt()
            out.set(full + (turnE.gain - full) * d / full, turnE.lift * d / full)
            return
        }
        val pl = plan
        if (pl == null || p < 0) {
            out.set(full, 0)
            return
        }
        mvExpo(pl, p, k, out)
    }

    private fun mixStep(now: Long, a: Int) {
        val was = mixing
        mixing = false
        froze = false
        lastMix = -1
        lastK = full
        lastE.set(full, 0)
        shownLead = 0
        val p = position(now)
        if (ground == null || cardUp(now, p)) return
        expoAt(now, a, lastE)
        lastK = calm(now) * a shr A_BITS
        val lead = oldLead + if (haltAt >= 0 && was) max(0L, now - max(haltAt, oldOpen)) else 0L
        val pl = plan
        var mix = if (pl != null && turnAt < 0) mvShotMix(pl, p + lead, mixAt) else -1
        var pivot = if (pl != null && turnAt < 0) mixAt.pivot else -1L
        val next = if (pl != null && turnAt < 0) mixAt.next else -1L
        val until = if (pl != null && turnAt < 0) mixAt.until else -1L
        var carry = false
        if (lead > 0 && turnAt < 0 && pivot != oldPivot) {
            carry = mix >= 0 && oldPivot >= 0 && pivot > oldPivot && pivot < oldEnd
            oldClosed = oldPivot
            if (!carry) mix = -1
        }
        if (turnAt >= 0 && turnMix >= 0) {
            mix = turnMix + ((full - turnMix) * (now - turnAt).coerceIn(0L, max(1L, fadeMs)) / max(1L, fadeMs)).toInt()
            pivot = oldPivot
        }
        if (mix >= 0 && turnAt < 0 && pl != null && (pivot != oldPivot || walk.landed != oldLanded || planGen != oldGen || seeks != oldSeeks)) {
            if (planGen != oldGen || seeks != oldSeeks) oldClosed = -1
            oldPivot = pivot
            oldOpen = now
            oldLead = if (carry) lead else 0L
            oldLanded = walk.landed
            oldSeeks = seeks
            oldGen = planGen
            oldOk = groundA(now) >= full
            camera.pose(pl, walk, pivot - 1, oldPose)
            nextAt = -1
        }
        if (mix >= 0 && turnAt < 0 && (!oldOk || pivot == oldClosed)) mix = -1
        if (mix >= 0 && turnAt < 0) oldEnd = until
        val fr = mix > 0 && next >= 0 && turnAt < 0 && pl != null
        if (fr && next != nextAt && pl != null) {
            nextAt = next
            camera.pose(pl, walk, next - 1, nextPose)
        }
        if (mix < 0) oldLead = 0
        mixing = mix >= 0
        froze = fr
        lastMix = mix
        shownLead = if (mix >= 0 && turnAt < 0) lead else 0L
    }

    fun step(now: Long, a: Int = full) {
        if (!on) return
        if (openAt < 0) openAt = now
        val sought = clock.step(pos, now)
        val raw = clock.lastRaw
        if (dipAt >= 0 && now >= dipAt + halfMs) {
            val held = ground != null
            dropGround()
            if (held) freed?.invoke()
        }
        if (upAt >= 0 && now >= upAt + halfMs) upAt = -1
        if (turnAt >= 0 && now >= turnAt + fadeMs) turnAt = -1
        val p = clock.pos(pos, now)
        if (sought) {
            leave(now)
            seek = p
            seeks++
            oldLead = 0
            shownLead = 0
        }
        lastPos = p
        val run = running
        val stopped = raw >= 0 && run != null && !run()
        if (!stopped && !sought && turnAt < 0 && haltAt >= 0 && mixing) oldLead = shownLead
        haltAt = if (!stopped) -1L else if (haltAt < 0) now else haltAt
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
            planGen++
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
        mixStep(now, a)
        pose(now, lastPose)
    }

    fun keep() {
        for (s in slots) for (g in s.g) glyphs.keep(g.face, g.px, g.gid)
        for (g in card.g) glyphs.keep(g.face, g.px, g.gid)
    }

    private fun find(k: Int): MvSlot? = slots.firstOrNull { it.phrase == k && it.plan != null && it.plan === plan && it.leave < 0 }

    private fun dropCards() {
        card.clear()
        cardOld.clear()
        cardTitle = null
        cardArtist = null
        cardAt = -1
        cardReadyAt = -1
    }

    internal fun cardA(pos: Long): Int {
        val p = plan
        if (p == null || p.first < 0) return if (job != null || pos <= 0) full else 0
        val first = p.lines[p.first].ms
        val tail = mvOffIn(p, p.last) + mvOutMs
        return if (pos < tail) full - alpha256(fxProgress(pos - first, cardFadeMs)) else alpha256(fxProgress(pos - tail, cardFadeMs))
    }

    internal fun cardFade(now: Long): Int = when {
        cardAt < 0 -> full
        cardReadyAt < 0 -> 0
        else -> alpha256(fxProgress(now - max(cardAt, cardReadyAt), max(1L, cardFadeMs)))
    }

    private fun cardSwap(now: Long, pos: Long) {
        cardWas = if (card.ready) min(cardA(pos), cardFade(now)) else 0
        val o = cardOld
        o.clear()
        cardOld = card
        card = o
        cardAt = now
        cardReadyAt = -1
    }

    private fun boxes(s: MvSlot, run: Int): List<SaverRect> {
        val v = ArrayList<SaverRect>(s.g.size)
        for (g in s.g) if (run < 0 || g.run == run) v += SaverRect(g.box.x0 + s.x, g.box.y0 + s.y, g.box.x1 + s.x, g.box.y1 + s.y)
        if (v.isEmpty()) v += s.ink
        return v
    }

    private fun cardPick(run: Int, ps: MvPose): MvPick {
        onePose[0].set(ps)
        return mvPick(frame, lab, boxes(card, run), onePose, emptyList(), 1, Ink.bg.toArgb(), scratch)
    }

    private fun rings(s: MvSlot) {
        val p = s.pick ?: return
        val low = s.lower ?: p
        for (j in listOfNotNull(s.job, s.wide)) {
            j.ring0 = p.ring0
            j.ring1 = p.ring1
            j.low0 = low.ring0
            j.low1 = low.ring1
            j.shade = max(1, ceil(p.ring1).toInt())
        }
    }

    private fun hold(s: MvSlot) {
        val j = s.job ?: return
        if (s.posted || s.pick == null) return
        s.posted = true
        val w = s.wide
        val k = s.phrase
        worker.execute {
            val ok = mvBuild(j, glyphs)
            j.done = true
            if (!ok) log?.invoke("saver mv atlas $k not built: a glyph has no raster")
            if (w != null) {
                if (!mvBuild(w, glyphs)) log?.invoke("saver mv atlas $k wide not built: a glyph has no raster")
                w.done = true
            }
        }
    }

    private fun ready(s: MvSlot) {
        if (s.posted && !s.ready && s.job?.done == true) s.ready = true
    }

    private fun wantCard(now: Long, q: Long) {
        val same = cardTitle == title && cardArtist == artist
        var flip = false
        val j = lab
        val up = card.pick
        val low = card.lower
        if (up != null && low != null && j != null && j !== cardLab) {
            cardLab = j
            cardPose.set(if (mixing && lastMix < full / TWO) oldPose else if (froze) nextPose else lastPose)
            flip = cardPick(0, cardPose).dark != up.dark || cardPick(1, cardPose).dark != low.dark
        }
        if (!same || (card.job != null && flip)) {
            if (card.job != null) cardSwap(now, q)
            cardTitle = title
            cardArtist = artist
            card.clear()
            if (mvLayCard(frame, glyphs, title, artist, card)) {
                card.pick = cardPick(0, lastPose)
                card.lower = cardPick(1, lastPose)
                cardLab = lab
                rings(card)
            }
        }
        hold(card)
        for (s in slots) ready(s)
        ready(card)
        if (card.ready && cardReadyAt < 0) cardReadyAt = now
        if (card.job != null && !card.ready && cardAt < 0 && cardA(q) > 0) cardAt = now
        if (cardAt >= 0 && cardReadyAt >= 0 && now >= max(cardAt, cardReadyAt) + cardFadeMs) {
            cardOld.clear()
            cardAt = -1
        }
    }

    private fun want(now: Long) {
        val q = max(0L, clock.pos(pos, now))
        wantCard(now, q)
        val pl = plan ?: return
        val ws = words ?: return
        val i = mvLineAt(pl, q)
        val n = pl.lines.size
        for (s in slots) if (s.plan != null && s.phrase >= 0 && s.leave < 0 && (s.plan !== pl || s.phrase < i - 1)) hold(s)
        for (k in max(0, i - 1)..min(i + 1, n - 1)) {
            val l = pl.lines[k]
            if (l.blank || (pushFrom >= 0 && l.ms <= pushFrom) || (seek >= 0 && l.ms < seek - mvOverlapMs)) continue
            var s = find(k)
            if (s == null) {
                if (awaiting && l.ms - q >= mvOverlapMs) continue
                fun free(o: MvSlot): Boolean =
                    o.phrase < 0 || (o.plan === pl && o.leave < 0 && o.phrase < k && q >= mvOffIn(pl, o.phrase) + o.lag + mvOutMs)
                val o = (if (free(slots[k % MV_SLOTS])) slots[k % MV_SLOTS] else null) ?: slots.firstOrNull { free(it) } ?: continue
                o.clear()
                shown.clear()
                for (r in slots) {
                    if (r === o || r.phrase < 0 || r.leave >= 0 || r.ink.empty) continue
                    val rp = r.plan ?: continue
                    if (rp === pl && r.phrase >= k - TWO.toInt() && r.phrase < k && mvOffIn(pl, r.phrase) > l.ms) shown += r.ink
                    if (rp !== pl && mvOffIn(rp, r.phrase) + r.lag > l.ms) shown += r.ink
                }
                camera.pose(pl, walk, l.ms, viewPose)
                val v = mvView(frame, ground?.map ?: noMap, viewPose, viewMap, scratch.uv)
                if (!mvLay(frame, glyphs, pl, ws, o, k, v, shown)) continue
                o.lag = if (seek >= 0 && l.ms <= seek) seek - l.ms else 0L
                takePick(pl, o)
                s = o
            }
            hold(s)
        }
        for (s in slots) {
            val sp = s.plan ?: continue
            val j = s.job ?: continue
            if (s.phrase < 0 || s.leave >= 0) continue
            val at = sp.lines[s.phrase].ms + s.lag
            if (!j.done && q >= at + s.wait) s.wait = q - at
            if (s.ready && s.inAt < 0 && q >= at + s.wait) {
                s.inAt = now
                s.inPos = q
            } else if (s.inPos >= 0 && q != s.inPos) {
                s.lift = max(0L, now - s.inAt - (q - at - s.wait))
                s.inPos = -1
            }
        }
    }

    private fun takePick(pl: MvPlan, s: MvSlot) {
        val n = mvPath(pl, s, walk, camera, lastPose, scratch)
        s.pick = mvPick(frame, lab, boxes(s, -1), scratch.poses, scratch.ex, n, Ink.bg.toArgb(), scratch)
        s.lower = s.pick
        rings(s)
    }

    private fun leave(now: Long) {
        val q = lastPos
        for (s in slots) {
            if (s.leave >= 0) continue
            var shown = false
            val sp = s.plan
            val j = s.job
            if (sp != null && s.phrase >= 0 && j != null && q >= 0) {
                val l = sp.lines[s.phrase]
                shown = j.done && q >= l.ms + s.lag && q < mvOffIn(sp, s.phrase) + s.lag + mvOutMs
                s.cutE = q - l.ms - s.lag
                s.leave = now
            }
            if (!shown) s.clear()
        }
        seek = -1
        pushFrom = -1
    }
}
