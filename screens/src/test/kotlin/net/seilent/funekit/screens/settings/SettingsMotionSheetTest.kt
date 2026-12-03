package net.seilent.funekit.screens.settings

import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.kit.stack.Phase
import net.seilent.funekit.screens.music.sheet.MusicScenes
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
class SettingsMotionSheetTest {
    private val sc = MusicScenes(FakeSet.Demo)

    private fun scene(dev: Dev, kind: String, from: Long, ms: List<Int>, back: Boolean): List<Tile> {
        val rig = SettingsMoveRig(sc, dev)
        rig.start(OPEN, FOCUS)
        val acts = mutableListOf<Pair<Long, () -> Unit>>(SELECT to { rig.push() })
        if (back) acts += BACK to { rig.back() }
        val out = ArrayList<Tile>()
        for (m in ms) {
            val at = from + m
            rig.run(at, acts)
            val rest = rig.st.phase == Phase.Rest
            val rec = sc.regions(dev, rig.s).also {
                it.residual = rest
                it.residualWhy = if (rest) PAGE_LOUD else MOVE_QUIET
            }
            val turn = rig.st.turn?.kind?.let { if (rest) "" else ", in its $it at ${at - (rig.st.turn?.at ?: at)} ms" } ?: ""
            out += sc.tile(FOLDER, dev, "$kind-$m-settings-accentoff", rig.s, listOf("$NOTE; shot at $at$turn"), rec) {
                with(rig) { world(at, rec) }
            }
        }
        return out
    }

    @Test
    fun funeOsSettingsMoves() {
        val boards = listOf(sc.v1, sc.a105)
        sc.render.write(Sheet(FOLDER, "t3", listOf("T3 from the settings EQ row into the EQ page, the row word into the header (funeOS t3, select at 3920)."), boards.flatMap { scene(it, "t3", SELECT, T3, false) } + scene(sc.r1, "t3", SELECT, listOf(R1_T3), false)))
        sc.render.write(Sheet(FOLDER, "t4", listOf("T4 from the EQ page back onto the settings EQ row, the header word onto the row (funeOS t4, back at 5920)."), boards.flatMap { scene(it, "t4", BACK, T4, true) }))
        sc.render.index(
            FOLDER,
            listOf(
                "# Kit settings moves",
                "",
                "- `settings-moves/t3.png`: T3 from the EFFECTS pivot's EQ row into the EQ page at V1, A105 and R1, the funeOS driver `t3:MS:settings`",
                "- `settings-moves/t4.png`: T4 from the EQ page back onto the EQ row at V1 and A105, the funeOS driver `t4:MS:settings`",
                "- Gated: the settings list thumb where it draws and the rest frame's residual; the morph word, the header words and the rows are text (reported)",
            ),
        )
    }

    companion object {
        private const val FOLDER = "settings-moves"
        private const val OPEN = 1720L
        private const val FOCUS = 3520L
        private const val SELECT = 3920L
        private const val BACK = 5920L
        private const val R1_T3 = 100
        private val T3 = listOf(0, 33, 67, 100, 117, 167, 200, 233, 267, 383, 400)
        private val T4 = listOf(0, 17, 50, 117, 183, 200, 300, 333, 350, 517)
        private const val NOTE = "settings on its EFFECTS pivot with the EQ row focused, then the EQ page on its headphones pivot"
        private const val PAGE_LOUD = "the settings page at rest shows only its header, pivots, rows and list thumb on the plain ground"
        private const val MOVE_QUIET = "a move frame: the moving layers are kit parts that record their own regions and funeOS ink between them is part of the move"
    }
}
