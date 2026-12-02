package net.seilent.funekit.screens.music.sheet

import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.kit.MenuForm
import net.seilent.funekit.screens.music.hub.HUB_SONGS
import net.seilent.funekit.screens.music.sheet.RowSheets.Companion.SHEET_OPEN
import net.seilent.funekit.screens.music.sheet.RowSheets.Companion.SHEET_SHOT
import net.seilent.funekit.sheet.Dev
import net.seilent.funekit.sheet.Sheet
import net.seilent.funekit.sheet.Tile
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class MenuScrollSheetTest {
    private val sc = MusicScenes(FakeSet.Demo)

    private fun tile(dev: Dev, kind: String, form: MenuForm): Tile {
        val h = sc.hubShot(dev, HUB_SONGS)
        val open = KNOBS_AT + SHEET_OPEN
        val ms = sc.menuShot(h.s, form, TITLE, List(ROWS) { i -> "row ${i + 1}" }, open, steps = STEPS, stepAt = open + SHEET_KNOB)
        val shot = open + SHEET_SHOT
        val rec = sc.regions(dev, h.s)
        val note = "$ROWS rows past the frame over the songs hub, $STEPS steps down from the first at ${open + SHEET_KNOB}; shot at $shot"
        return sc.tile(FOLDER, dev, kind, h.s, listOf(note), rec) {
            overPage(sc, rec, ms, h.s, shot, null, null) { pr -> with(h) { page(shot, pr) } }
        }
    }

    @Test
    fun longMenusScrolledPastTheirFrame() {
        for ((kind, form) in listOf(SHEET to MenuForm.Sheet, DIALOG to MenuForm.Dlg)) {
            val tiles = listOf(sc.r1, sc.a105).map { tile(it, kind, form) }
            sc.render.write(Sheet(FOLDER, kind, listOf("A long ${if (form == MenuForm.Sheet) "sheet" else "dialog"} scrolled past its frame, A105 and R1; funeOS's shot set has none."), tiles))
        }
    }

    companion object {
        private const val FOLDER = "menus"
        private const val SHEET = "sheet-long-scroll"
        private const val DIALOG = "dlg-long-scroll"
        private const val TITLE = "long list"
        private const val ROWS = 16
        private const val STEPS = 12
    }
}
