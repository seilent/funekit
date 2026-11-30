package net.seilent.funekit.kit.saver

import net.seilent.funekit.fx
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.np.NP_OPAQUE
import net.seilent.funekit.kit.np.NpParts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

class SaverInterludeTest {
    private fun cutAt(scene: SaverScene, at: Long, seed: Long = 1): SaverScenes {
        val e = a105().kit()
        e.show(0, seed)
        e.shotScene(scene, FIRST_INK)
        e.trackStart(at)
        return e
    }

    @Test
    fun aTrackChangeCutsToTheInterludeAndItsNextSceneComesFromAll15() {
        val e = a105().kit()
        val after = IntArray(SaverScene.entries.size)
        var again = false
        for (cut in SaverScene.entries) for (n in 0 until SEEDS) {
            e.land()
            e.show(0, n * SaverScene.entries.size.toLong() + cut.ordinal + 1)
            e.shotScene(cut, FIRST_INK)
            e.trackStart(CHANGE)
            assertEquals("premise: the change in $cut's scene starts the interlude at once", CHANGE, e.startAt)
            assertTrue("the cut clears $cut's lanes", e.lanes.isEmpty())
            e.npReady(CHANGE + READY)
            val at = e.nextAt()
            var t = CHANGE
            while (t <= at) {
                e.step(t)
                t += SPACED
            }
            e.step(at)
            assertEquals("the next scene after $cut starts at the interlude's end", at, e.sceneAt)
            assertEquals("the next scene after $cut is in at its start", SaverStage.Scene, e.stage(at))
            assertEquals("the interlude after $cut is over", -1L, e.startAt)
            after[e.scene.ordinal]++
            again = again || e.scene == cut
        }
        assertTrue("over 300 changes the next scene is each template at least once: ${after.toList()}", after.all { it > 0 })
        assertTrue("the next scene can be the cut one", again)
    }

    @Test
    fun theCutDrawsItsBlackFromTheGenerator() {
        val blacks = HashSet<Long>()
        for (n in 0 until SEEDS) {
            val e = a105().kit()
            e.show(0, SEED + n)
            e.shotScene(SaverScene.K, FIRST_INK)
            e.step(CHANGE)
            val r = e.rng.copy()
            e.trackStart(CHANGE)
            val black = r.uniform(ms(fx(Tok.motion_saverNpBlackMin)).toLong(), ms(fx(Tok.motion_saverNpBlackMax)).toLong())
            assertEquals("seed ${SEED + n}: the black is the generator's next draw", black, e.black)
            e.npReady(CHANGE + READY)
            assertEquals("seed ${SEED + n}: the interlude ends after the hold, the fade out and the black", e.outAt() + fadeMs + black, e.nextAt())
            blacks += black
        }
        assertTrue("the black changes with the seed: $blacks", blacks.size > 1)
    }

    @Test
    fun theInterludeZoomStartsAtTheCutOrJustBeforeALateReady() {
        val soon = cutAt(SaverScene.A, CHANGE)
        val before = soon.npZoom()
        soon.npReady(CHANGE + lightLeadMs - EARLY)
        assertEquals("the zoom starts at the cut", CHANGE, before)
        assertEquals("a ready within the light lead keeps the zoom at the cut", CHANGE, soon.npZoom())
        soon.npReady(CHANGE + LATE)
        assertEquals("a second ready changes nothing", CHANGE + lightLeadMs - EARLY, soon.lightAt)
        val late = cutAt(SaverScene.A, CHANGE)
        late.npReady(CHANGE + LATE)
        assertEquals("a late ready starts the zoom one light lead before it", CHANGE + LATE - lightLeadMs, late.npZoom())
        assertTrue("the zoom runs past the first lit frame", late.npZoom() + wakeMs > late.lightAt)
        val light = soon.lightAt
        val out = soon.outAt()
        val z0 = soon.npZoom()
        for (t in listOf(light, light + 60, light + 120, light + 249, light + 424, out - 1, out, out + 100, out + 299)) {
            val want = if (t < out) wakeParts(t - z0) else t16Parts(t - out)
            assertEquals("at $t the interlude draws the wake legs from the zoom, then the T16 parts from the out", want, soon.npParts(t))
        }
        assertEquals("the stages run cut, in, hold, out, black", listOf(SaverStage.Cut, SaverStage.In, SaverStage.Hold, SaverStage.Out, SaverStage.Black), listOf(light - 1, light, out - 1, out, out + fadeMs).map(soon::stage))
        assertEquals("no now playing outside the in, hold and out", NpParts(0, 0, 0, 0), soon.npParts(out + fadeMs))
        assertEquals("the cut draws no now playing", NpParts(0, 0, 0, 0), soon.npParts(light - 1))
    }

    @Test
    fun theWakeLegsAndT16PartsRunOnFuneOsTimes() {
        val legs = listOf(
            Leg(SaverLeg.Lines, 32, 342, 181, 97),
            Leg(SaverLeg.Content, 49, 359, 181, 97),
            Leg(SaverLeg.Back, 86, 260, 192, 111),
            Leg(SaverLeg.Rings, 77, 161, 128, 40),
            Leg(SaverLeg.Next, 100, 410, 224, 147),
        )
        for (l in legs) {
            assertEquals("${l.g} is 0 at its start", 0, wakeLeg(l.g, l.from))
            assertEquals("${l.g} is whole at its end", NP_OPAQUE, wakeLeg(l.g, l.to))
            assertEquals("${l.g} at its half", l.half, wakeLeg(l.g, l.from + (l.to - l.from) / 2))
            assertEquals("${l.g} at its quarter", l.quarter, wakeLeg(l.g, l.from + (l.to - l.from) / QUARTERS))
        }
        assertEquals("the legs end at 410 ms", LEGS_END, legsMs)
        assertEquals("the first leg starts at 32 ms", LEGS_FIRST, legsFirst)
        assertEquals("the light leads by 75 ms", LIGHT_LEAD, lightLeadMs)
        assertEquals("the wake parts at rest are whole", NpParts(), wakeParts(REST))
        assertEquals("the status shows at the wake's end", 0, wakeParts(wakeMs - 1).status)
        for (e in listOf(0L, 17L, 34L, 60L, 119L, 190L, 230L, 250L, 300L)) {
            val p = t16Parts(e)
            val content = (NP_OPAQUE - e * NP_OPAQUE / fadeMs).toInt().coerceIn(0, NP_OPAQUE)
            val rings = (NP_OPAQUE - e * NP_OPAQUE / RINGS_FADE).toInt().coerceIn(0, NP_OPAQUE)
            assertEquals("T16 at $e cuts the title and status, keeps the artist and album, fades the rest", NpParts(content, content, rings, 0, 0, NP_OPAQUE), p)
        }
        for (e in listOf(0L, 50L, 100L, 150L, 200L, 250L, 284L, 300L, 400L)) {
            val want = 1.0 + ZOOM_GROWTH * min(e, fadeMs) / fadeMs
            assertTrue("T16 zooms the art 1.0 to 1.264 linear over 300 ms: $e", abs(t16Scale(e) / ONE.toDouble() - want) <= ZOOM_SLACK)
        }
        assertEquals("T16 ends at the saver zoom", fx(Tok.motion_saverZoom), t16Scale(fadeMs))
        assertEquals("the page zoom leads by 8 ms", ONE, t16Page(-PAGE_LEAD))
        assertEquals("the page zoom ends 8 ms early", fx(Tok.motion_npT16PageZoom), t16Page(fadeMs - PAGE_LEAD))
        assertEquals("no content takes no time to light", 0L, litFor(0))
        assertEquals("half the content is lit a third of the way into the content leg", HALF_LIT, litFor(NP_OPAQUE / 2))
    }

    @Test
    fun aSkipWhooshesTheSceneOutAndCutsAtTheWhooshEnd() {
        val e = a105().kit()
        e.show(0, 1)
        e.shotScene(SaverScene.K, FIRST_INK)
        val key = CHANGE
        e.step(key)
        e.skip(key, KEY_WINDOW)
        assertEquals("the skip whooshes", SaverStage.Whoosh, e.stage(key + EARLY))
        assertTrue("every lane goes out from the key", e.lanes.all { it.out <= key })
        assertTrue("premise: a lane is not yet in at the key", e.lanes.any { it.t0 >= key })
        assertTrue("a lane not yet in is skipped", e.lanes.filter { it.t0 >= key }.all { it.skip })
        e.step(key + e.whoosh)
        assertEquals("the interlude starts at the whoosh's end", key + e.whoosh, e.startAt)
        assertEquals(SaverStage.Cut, e.stage(key + e.whoosh))
        e.npReady(key + e.whoosh + READY)
        assertEquals("now playing waits out the key window", -1L, e.lightAt)
        e.step(key + KEY_WINDOW)
        e.npReady(key + KEY_WINDOW)
        assertEquals("now playing lights once the key window ends", key + KEY_WINDOW, e.lightAt)
        val f = a105().kit()
        f.show(0, 1)
        f.shotScene(SaverScene.K, FIRST_INK)
        f.step(key)
        f.skip(key, KEY_WINDOW)
        f.trackStart(key + EARLY)
        assertEquals("a track change during the whoosh waits for its cut", -1L, f.startAt)
        assertEquals("a track change ends the key window", -1L, f.keyUntil)
        f.step(key + f.whoosh)
        assertEquals("the cut comes at the whoosh's end", key + f.whoosh, f.startAt)
        f.npReady(key + f.whoosh + READY)
        assertEquals("now playing lights at once after the change", key + f.whoosh + READY, f.lightAt)
        val w = a105().kit()
        w.show(0, 1)
        w.shotScene(SaverScene.K, FIRST_INK)
        val end = w.sceneEnd()
        w.step(end + EARLY)
        w.skip(end + EARLY, KEY_WINDOW)
        w.step(end + w.whoosh)
        assertEquals("a skip in the scene's own whoosh cuts at its end", end + w.whoosh, w.startAt)
        val g = a105().kit()
        g.show(0, 1)
        g.shotScene(SaverScene.K, FIRST_INK)
        val gap = g.sceneEnd() + g.whoosh + EARLY
        g.step(gap)
        assertEquals("premise: the gap", SaverStage.Gap, g.stage(gap))
        g.skip(gap, KEY_WINDOW)
        assertEquals("a skip in the gap cuts now", gap, g.startAt)
        val h = cutAt(SaverScene.K, CHANGE)
        h.npReady(CHANGE + READY)
        val hold = h.npZoom() + legsMs + EARLY
        val out = h.outAt()
        h.skip(hold, KEY_WINDOW)
        assertEquals("a skip in the hold keeps the interlude", out, h.outAt())
        assertEquals("a skip in the hold opens the key window", hold + KEY_WINDOW, h.keyUntil)
    }

    @Test
    fun aTrackStartInEachInterludeStageKeepsItsNowPlayingUp() {
        val cut = cutAt(SaverScene.K, CHANGE)
        cut.trackStart(CHANGE + READY)
        assertEquals("a change in the cut asks again", CHANGE + READY, cut.askFrom)
        assertEquals("a change in the cut keeps the cut's start", CHANGE, cut.startAt)
        val inn = cutAt(SaverScene.K, CHANGE)
        inn.npReady(CHANGE + READY)
        val light = inn.lightAt
        inn.trackStart(light + EARLY)
        assertEquals("a change in the zoom keeps its light", light, inn.lightAt)
        assertEquals("a change in the zoom asks again", light + EARLY, inn.askFrom)
        val hold = cutAt(SaverScene.K, CHANGE)
        hold.npReady(CHANGE + READY)
        hold.step(hold.askFrom + ASK_HOLD + 1)
        assertTrue("premise: the next scene is laid in the hold", hold.lanes.isNotEmpty())
        val at = hold.askFrom + ASK_HOLD + EARLY
        hold.trackStart(at)
        assertEquals("a change in the hold holds again from it", at + NP_HOLD, hold.outAt())
        assertTrue("a change in the hold drops the laid next scene", hold.lanes.isEmpty())
        assertFalse("a change in the hold lays the next scene again", hold.ilude)
        val out = cutAt(SaverScene.K, CHANGE)
        out.npReady(CHANGE + READY)
        val o = out.outAt() + fadeMs / 2
        val was = out.npParts(o).content
        val scale = t16Scale(o - out.outAt())
        out.trackStart(o)
        assertEquals("a change in the out zooms back from its scale", scale, out.fromScale)
        assertEquals("a change in the out zooms back from now", o, out.fromAt)
        assertTrue("a change in the out turns back from the content it shows: $was to ${out.npParts(o + 1).content}", abs(out.npParts(o + 1).content - was) <= CONTENT_SLACK)
        val black = cutAt(SaverScene.K, CHANGE)
        black.npReady(CHANGE + READY)
        val b = black.outAt() + fadeMs + 1
        assertEquals("premise: the black", SaverStage.Black, black.stage(b))
        black.trackStart(b)
        assertEquals("a change in the black lights one lead later", b + lightLeadMs, black.lightAt)
        assertEquals("a change in the black zooms from now", b, black.npZoom())
        assertEquals("a change in the black has no zoom to turn back", 0L, black.fromScale)
        assertEquals(SaverStage.Cut, black.stage(b))
    }

    @Test
    fun theInterludeLaysItsNextSceneAtItsAskHold() {
        val e = cutAt(SaverScene.K, CHANGE)
        e.npReady(CHANGE + READY)
        val ask = e.askFrom + ASK_HOLD
        e.step(ask - 1)
        assertTrue("no next scene before the ask hold", e.lanes.isEmpty())
        e.step(ask)
        assertTrue("the next scene is laid at the ask hold", e.lanes.isNotEmpty())
        assertEquals("it starts at the interlude's end", e.nextAt(), e.sceneAt)
        assertEquals("the interlude still shows", SaverStage.Hold, e.stage(ask))
    }

    @Test
    fun theInterludeTimesAreWakeEvents() {
        val e = cutAt(SaverScene.K, CHANGE)
        assertEquals("the cut waits for now playing", -1L, e.wakeAt(CHANGE))
        e.npReady(CHANGE + READY)
        val seen = ArrayList<Long>()
        var t = CHANGE + READY
        repeat(STAGES) {
            t = e.wakeAt(t)
            seen += t
        }
        assertEquals(
            "the zoom's end, the ask hold, the out, the black and the next scene",
            listOf(e.npZoom() + legsMs, e.askFrom + ASK_HOLD, e.outAt(), e.outAt() + fadeMs, e.nextAt()),
            seen,
        )
    }

    @Test
    fun theInterludesNextSceneLaidAheadEqualsTheOneLaidAtItsTime() {
        val q = Queue()
        val e = a105().kit()
        val lay = SaverLay(e, q)
        val plain = a105().kit()
        for (s in listOf(e, plain)) {
            s.show(0, SEED)
            s.shotScene(SaverScene.K, FIRST_INK)
            s.trackStart(CHANGE)
            s.npReady(CHANGE + READY)
            s.step(CHANGE + READY)
        }
        assertEquals("the hold asks the lay for the next scene", 1, q.jobs.size)
        q.drain()
        val at = e.askFrom + ASK_HOLD
        e.step(at)
        plain.step(at)
        assertEquals("the next scene comes from the lay", 1, lay.takes)
        assertEquals(plain.probeDump(), e.probeDump())
        e.step(e.nextAt())
        plain.step(plain.nextAt())
        assertEquals(plain.probeDump(), e.probeDump())
        val moved = a105().kit()
        val again = SaverLay(moved, q)
        val twin = a105().kit()
        for (s in listOf(moved, twin)) {
            s.show(0, SEED)
            s.shotScene(SaverScene.K, FIRST_INK)
            s.trackStart(CHANGE)
            s.npReady(CHANGE + READY)
            s.step(CHANGE + READY)
        }
        q.drain()
        val h = moved.npZoom() + legsMs + EARLY
        for (s in listOf(moved, twin)) {
            s.trackStart(h)
            s.step(h + 1)
        }
        q.drain()
        moved.step(moved.askFrom + ASK_HOLD)
        twin.step(twin.askFrom + ASK_HOLD)
        assertEquals("a change in the hold drops the first lay and takes the one asked after it", 1, again.takes)
        assertEquals(twin.probeDump(), moved.probeDump())
        for (n in 0 until SEEDS) {
            val back = a105().kit()
            val later = SaverLay(back, q)
            val plainBack = a105().kit()
            for (s in listOf(back, plainBack)) {
                s.show(0, SEED + n)
                s.shotScene(SaverScene.K, FIRST_INK)
                s.trackStart(CHANGE)
                s.npReady(CHANGE + READY)
                s.step(CHANGE + READY)
            }
            q.drain()
            for (s in listOf(back, plainBack)) s.step(s.askFrom + ASK_HOLD)
            assertEquals("premise: the first next scene comes from the lay", 1, later.takes)
            val o = back.outAt() + fadeMs / 2
            for (s in listOf(back, plainBack)) {
                s.trackStart(o)
                s.step(o + 1)
            }
            q.drain()
            for (s in listOf(back, plainBack)) s.step(s.askFrom + ASK_HOLD)
            assertEquals("a change in the out after a laid scene lays the next from all 15 again", 2, later.takes)
            assertEquals("seed ${SEED + n}", plainBack.probeDump(), back.probeDump())
        }
    }

    private class Leg(val g: SaverLeg, val from: Long, val to: Long, val half: Int, val quarter: Int)

    private companion object {
        const val FIRST_INK = 1000L
        const val CHANGE = 5000L
        const val READY = 10L
        const val SPACED = 64L
        const val SEEDS = 20
        const val EARLY = 50L
        const val LATE = 400L
        const val KEY_WINDOW = 1500L
        const val ASK_HOLD = 3000L
        const val NP_HOLD = 5468L
        const val STAGES = 5
        const val SEED = 7L
        const val QUARTERS = 4
        const val LEGS_END = 410L
        const val LEGS_FIRST = 32L
        const val LIGHT_LEAD = 75L
        const val REST = 5000L
        const val RINGS_FADE = 230L
        const val ZOOM_GROWTH = 0.264
        const val ZOOM_SLACK = 0.002
        const val PAGE_LEAD = 8L
        const val HALF_LIT = 152L
        const val CONTENT_SLACK = 2
    }
}
