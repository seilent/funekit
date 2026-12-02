package net.seilent.funekit.screens.music.nowplaying

import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.api.Anchor
import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.PlayerState
import net.seilent.funekit.api.Row
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.sheet.MusicScenes
import net.seilent.funekit.sheet.Regions
import net.seilent.funekit.sheet.Render
import net.seilent.funekit.sheet.Sheet
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class NoOutputSheetTest {
    private val render = Render(File("build/sheets"))
    private val sc = MusicScenes()

    @Test
    fun nowPlayingWithNoAudioOutput() {
        val dev = sc.a105
        val s = scale(dev.window(Nav.None), Nav.None, Surface.NowPlaying)
        val g = NpLayout(s)
        val m = NowPlayingModel()
        m.feed(PlayerState(queueSize = 1, index = 0, track = 1L, anchor = Anchor(POS, 1000, 0, false, DUR), noOutput = true))
        m.sync(NpShown.of(listOf(Row(1, Kind.Song, "Early Frost", "Garnet", null, durationMs = DUR))), 0)
        val inks = NpInks(NpMeasure(g, sc.measurer, sc.fonts, sc.density, sc.covers), m)
        assertEquals("premise: the elapsed slot says no audio output", NO_AUDIO_OUTPUT, npTimes(g, m, AT, 0L).left)
        val regions = Regions(BOARD, dev.w, dev.h, s)
        val img = sc.draw(dev) {
            drawRect(Ink.bg)
            npPage(g, npFrame(m, g, AT, false), inks.ink(AT), inks.time(AT, 0L), null, null, sc.accent, false, false, regions)
        }
        val notes = listOf("now playing at rest with the output down: NO AUDIO OUTPUT in the elapsed slot, no remaining time (funeOS player/ui/nowplaying.cpp NowPlaying::ticks_of :1393-1395, v0.4.5)")
        val tile = render.tile(FOLDER, "$BOARD-np-nooutput-500", dev.label, notes, img, emptyList(), s.stdPpu, regions)
        render.write(Sheet(FOLDER, "nooutput", listOf("Kit now playing with no audio output (funeOS NowPlaying ticks_of, v0.4.5)."), listOf(tile)))
        render.index(FOLDER, listOf("# Kit no audio output", "", "- `nooutput/nooutput.png`: now playing at A105 with the output down"))
    }

    companion object {
        private const val FOLDER = "nooutput"
        private const val BOARD = "a105"
        private const val POS = 63000L
        private const val DUR = 211000L
        private const val AT = 500L
    }
}
