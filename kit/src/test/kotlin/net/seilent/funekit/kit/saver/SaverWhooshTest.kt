package net.seilent.funekit.kit.saver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SaverWhooshTest {
    @Test
    fun aWhooshOutEndsTheSceneNowAndTheNextSceneTakesTheNewTrackAfterItsGap() {
        val e = a105().kit()
        e.show(0, 1)
        e.shotScene(SaverScene.K, 0)
        val mid = e.sceneAt + (e.sceneEnd() - e.sceneAt) / HALF
        e.step(mid)
        e.setTrack("Wooing", "Veneen", "Yule", false)
        assertEquals("We Rode At Night", e.title)
        e.whooshOut(mid)
        assertEquals(mid, e.sceneEnd())
        assertEquals(SaverStage.Whoosh, e.stage(mid))
        assertTrue("every lane goes out by the cut", e.lanes.all { it.out <= mid })
        assertTrue("a lane not yet in is skipped", e.lanes.filter { it.t0 >= mid }.all { it.skip })
        assertTrue("the next scene draws from all 15", e.afterChange)
        val at = e.nextAt()
        e.step(at)
        assertEquals("Wooing", e.title)
        assertEquals(at, e.sceneAt)
        assertTrue(e.sceneEnd() > at)
    }

    @Test
    fun aTrackChangeBeforeFirstInkOrInTheGapRelaysTheBegunSceneWithTheNewTrack() {
        val lead = a105().kit()
        lead.pinNext(SaverScene.K)
        lead.show(0, 1)
        val at = lead.sceneAt
        assertTrue("premise: the first scene starts after the show", at > 0)
        lead.setTrack("Wooing", "Veneen", "Yule", false)
        lead.whooshOut(0)
        assertRelaid("the lead in", lead, SaverScene.K, at)
        val gap = a105().kit()
        gap.show(0, 1)
        gap.shotScene(SaverScene.K, 0)
        val out = gap.sceneEnd() + gap.whoosh
        gap.step(out)
        val next = gap.scene
        val nextAt = gap.sceneAt
        assertTrue("premise: the next scene is begun one gap ahead", nextAt > out)
        gap.setTrack("Wooing", "Veneen", "Yule", false)
        gap.whooshOut(out)
        assertRelaid("the gap", gap, next, nextAt)
        val end = gap.sceneEnd()
        gap.whooshOut(end)
        assertEquals("a whoosh out at the scene end changes nothing", end, gap.sceneEnd())
    }

    private fun assertRelaid(what: String, e: SaverScenes, scene: SaverScene, at: Long) {
        assertEquals("$what keeps its scene", scene, e.scene)
        assertEquals("$what keeps its start", at, e.sceneAt)
        assertEquals("$what takes the new title", "Wooing", e.title)
        assertFalse("$what is the change's own scene, so the one after it draws as after any scene", e.afterChange)
        val albums = e.lanes.filter { it.spec.src == Src.Album && it.t.g.isNotEmpty() }
        if (scene == SaverScene.K) assertTrue("$what: premise, scene K has an album lane", albums.isNotEmpty())
        assertTrue("$what lays its lanes with the new album: ${albums.map { it.t.s }}", albums.all { "Yule" in it.t.s && "Fieldwork" !in it.t.s })
    }

    @Test
    fun theLayAheadStartsItsLeadBeforeTheDueTime() {
        val e = a105().kit()
        assertEquals(DUE - LEAD_MS, SaverLay(e, Queue()).aheadFrom(DUE))
    }

    private companion object {
        const val HALF = 2
        const val DUE = 20000L
    }
}
