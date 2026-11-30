package net.seilent.funekit.screens.saver

import net.seilent.funekit.gen.TokBoard
import net.seilent.funekit.kit.saver.GlyphRun
import net.seilent.funekit.kit.saver.SaverGlyphs
import net.seilent.funekit.kit.saver.SaverRect
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.SaverStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class SaverRunTest {
    private object NoGlyphs : SaverGlyphs {
        override fun run(st: SaverStyle, s: String): GlyphRun = GlyphRun(emptyList(), 0)

        override fun width64(st: SaverStyle, s: String): Int = 0

        override fun box(face: Int, px: Int, gid: Int): SaverRect? = null

        override fun hbox(face: Int, px: Int, gid: Int): IntArray? = null

        override fun vbox(face: Int, px: Int, gid: Int): IntArray? = null
    }

    private fun cut(): SaverRun {
        val e = SaverScenes(TokBoard.a105, TokBoard.a105.u, W, H, NoGlyphs)
        e.setTrack(TITLE, ARTIST, ALBUM, false)
        e.show(0, 1)
        e.trackStart(CHANGE)
        return SaverRun().also { it.scenes = e }
    }

    @Test
    fun theInterludeLightsNowPlayingOnceItsArtIsInOrAtTheCap() {
        val art = cut()
        art.npReady(CHANGE + READY, true)
        assertEquals("now playing lights the first frame its art is in", CHANGE + READY, art.scenes?.lightAt)
        val late = cut()
        assertEquals("the frame loop wakes at the cap", CHANGE + HOLD_CAP_MS, late.wakeAt(CHANGE))
        late.npReady(CHANGE + HOLD_CAP_MS - 1, false)
        assertEquals("no light before the cap with no art", -1L, late.scenes?.lightAt)
        late.npReady(CHANGE + HOLD_CAP_MS, false)
        assertEquals("the cap lights it with no art", CHANGE + HOLD_CAP_MS, late.scenes?.lightAt)
        assertEquals("once lit the cap wakes nothing", late.scenes?.wakeAt(CHANGE + HOLD_CAP_MS), late.wakeAt(CHANGE + HOLD_CAP_MS))
    }

    private companion object {
        const val W = 720
        const val H = 1280
        const val CHANGE = 5000L
        const val READY = 10L
        const val TITLE = "We Rode At Night"
        const val ARTIST = "Veneen"
        const val ALBUM = "Fieldwork"
    }
}
