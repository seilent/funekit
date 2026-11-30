package net.seilent.funekit.kit.saver

import net.seilent.funekit.fx
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.np.NP_OPAQUE
import net.seilent.funekit.kit.np.NpParts
import net.seilent.funekit.kit.np.NpWakeBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SaverWakeTest {
    @Test
    fun eachWakeBandTakesItsFuneOsLeg() {
        assertEquals(
            listOf(SaverLeg.Back, SaverLeg.Lines, SaverLeg.Content, SaverLeg.Content, SaverLeg.Content, SaverLeg.Next, SaverLeg.Rings),
            NpWakeBand.entries.map(::legOf),
        )
    }

    @Test
    fun aWakeFromASceneRunsTheLegsFromItsTouchAndZoomsInFromTheWakeScales() {
        val w = SaverZoom(T0, SaverStage.Scene, T0)
        assertEquals("the back ring starts at 86 ms", 0, w.alpha(NpWakeBand.Top, T0 + BACK_FROM))
        assertEquals("the back ring is whole at 260 ms", NP_OPAQUE, w.alpha(NpWakeBand.Top, T0 + BACK_TO))
        assertEquals("the art takes the content leg", wakeLeg(SaverLeg.Content, MID), w.alpha(NpWakeBand.Art, T0 + MID))
        assertEquals("the art zooms from the wake scale", fx(Tok.motion_npWakeScale), w.scale(NpWakeBand.Art, T0))
        assertEquals("the title zooms from the title scale", fx(Tok.motion_npWakeTitleScale), w.scale(NpWakeBand.Title, T0))
        assertEquals("the art is half way at 205 ms, ease out", ART_HALF, w.scale(NpWakeBand.Art, T0 + HALF_WAKE))
        assertEquals("the title is half way at 205 ms, ease out", TITLE_HALF, w.scale(NpWakeBand.Next, T0 + HALF_WAKE))
        assertEquals("the zoom lands at 410 ms", ONE, w.scale(NpWakeBand.Top, T0 + WAKE))
        assertEquals("the wake ends with its legs", T0 + WAKE, w.end())
        assertFalse("a wake from a scene zooms forward", w.back)
    }

    @Test
    fun aWakeFromAnOutTurnsBackFromThePartsItShows() {
        val e = FADE_MID
        val from = t16Parts(e)
        val w = SaverZoom(T0, SaverStage.Out, -1, from, t16Scale(e), t16Page(e))
        assertEquals("the art turns back from its content", from.content, w.alpha(NpWakeBand.Art, T0))
        assertEquals("the title turns back from its cut", from.title, w.alpha(NpWakeBand.Title, T0))
        assertEquals("the back ring turns back from its own", from.back, w.alpha(NpWakeBand.Top, T0))
        assertEquals("the rings turn back from their own", from.rings, w.alpha(NpWakeBand.Rings, T0))
        assertEquals("each part comes up linearly over the fade", from.content + NP_OPAQUE / 2, w.alpha(NpWakeBand.Art, T0 + FADE_MID))
        assertEquals("no part goes past whole", NP_OPAQUE, w.alpha(NpWakeBand.Art, T0 + FADE))
        assertEquals("the art zooms back from its scale", t16Scale(e), w.scale(NpWakeBand.Art, T0))
        assertEquals("the page zooms back from its own scale", t16Page(e), w.scale(NpWakeBand.Text, T0))
        assertEquals("the zoom back lands with the fade", ONE, w.scale(NpWakeBand.Art, T0 + FADE))
        assertEquals("the wake from an out ends with the fade", T0 + FADE, w.end())
        assertTrue("a wake from an out zooms back", w.back)
    }

    @Test
    fun aWakeInTheInterludesZoomKeepsItsLegsAndItsTurn() {
        val zoom = T0 - LATE
        val held = SaverZoom(T0, SaverStage.Hold, zoom)
        assertEquals("the legs run on from the interlude's zoom", wakeLeg(SaverLeg.Next, LATE), held.alpha(NpWakeBand.Next, T0))
        assertEquals("the wake ends with the zoom's legs", zoom + WAKE, held.end())
        val turned = SaverZoom(T0, SaverStage.In, zoom, fromScale = t16Scale(FADE_MID), fromPage = t16Page(FADE_MID), fromAt = T0 - EARLY)
        assertEquals("a turned zoom ends a wake after its turn", T0 - EARLY + WAKE, turned.end())
        assertEquals("the page turns from its own scale", t16Page(FADE_MID), turned.scale(NpWakeBand.Text, T0 - EARLY))
        assertEquals("the title zooms from its legs' zoom", fx(Tok.motion_npWakeTitleScale), turned.scale(NpWakeBand.Title, zoom))
        assertTrue("a turned zoom is a zoom back", turned.back)
    }

    private companion object {
        const val T0 = 10_000L
        const val BACK_FROM = 86L
        const val BACK_TO = 260L
        const val MID = 204L
        const val HALF_WAKE = 205L
        const val WAKE = 410L
        const val FADE = 300L
        const val FADE_MID = 150L
        const val LATE = 120L
        const val EARLY = 50L
        const val ART_HALF = 72876L
        const val TITLE_HALF = 74974L
    }
}
