package net.seilent.funekit.screens.music.lists

import androidx.compose.ui.graphics.drawscope.DrawScope
import net.seilent.funekit.api.Card
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.touch.RowSpec
import net.seilent.funekit.screens.music.sheet.MusicScenes
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class HistoryDrawTest {
    private val sc = MusicScenes()
    private val dev = sc.a105
    private val s = sc.pageScale(dev)

    private fun lines(block: DrawScope.(DrawRecord) -> Unit): List<String> {
        val names = ArrayList<String>()
        val rec = Proxy.newProxyInstance(DrawRecord::class.java.classLoader, arrayOf(DrawRecord::class.java)) { _, f, a ->
            if (f.name == "word" || f.name.startsWith("word-")) names += a[0] as String
            (a?.lastOrNull() as? Function0<*>)?.invoke()
            null
        } as DrawRecord
        sc.draw(dev) { block(rec) }
        return names
    }

    @Test
    fun aCardLineDrawsThroughAHistoryPivotSwitch() {
        val m = HistoryModel(0L).also { m -> m.panes.forEach { it.geometry(RowSpec(PITCH, VIEW)) } }
        m.card = Card.Error
        val d = historyDraw(m, s, sc.measurer, sc.fonts, sc.density, sc.covers, sc.accent, false)
        assertTrue("premise: the card line shows on both pivots", m.empty(HISTORY_RECENT) != null && m.empty(HISTORY_NEW) != null)
        assertTrue("premise: the switch starts", m.switchTo(HISTORY_NEW, SWITCH_AT))
        var t = SWITCH_AT + FRAME_MS
        var seen = 0
        while (m.switching(t)) {
            for (k in listOf(HISTORY_RECENT, HISTORY_NEW)) {
                val at = t
                val drawn = lines { rec -> with(d) { content(k, at, true, rec, "history") } }
                assertTrue("pane $k draws the card line at $at (funeOS player/ui/hub.cpp pivot_rows :1400-1416, v0.4.5)", "history.empty" in drawn)
            }
            seen++
            t += FRAME_MS * SWITCH_STEP
        }
        assertTrue("premise: the switch ran frames", seen > 1)
    }

    private companion object {
        const val PITCH = 120
        const val VIEW = 920
        const val SWITCH_AT = 5000L
        const val FRAME_MS = 16L
        const val SWITCH_STEP = 4
    }
}
