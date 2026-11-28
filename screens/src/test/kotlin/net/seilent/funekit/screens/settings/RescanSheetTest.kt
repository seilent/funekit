package net.seilent.funekit.screens.settings

import net.seilent.funekit.Roles
import net.seilent.funekit.kit.chrome
import net.seilent.funekit.kit.chromeOf
import net.seilent.funekit.kit.groundBands
import net.seilent.funekit.kit.pageGround
import net.seilent.funekit.screens.music.sheet.MusicScenes
import net.seilent.funekit.screens.music.sheet.reviewTile
import net.seilent.funekit.sheet.Sheet
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RescanSheetTest {
    private val sc = MusicScenes()

    @Test
    fun rescanPageForReview() {
        val tiles = listOf(sc.v1, sc.r1, sc.a105).map { dev ->
            val s = sc.pageScale(dev)
            val m = RescanModel(0L, RescanId()).also {
                it.frame(0L, FOUND)
                it.frame(AT, FOUND)
            }
            val d = rescanDraw(s, sc.measurer, sc.fonts, sc.density, sc.covers, sc.accent)
            val c = settingsChrome(chromeOf(sc.measurer, sc.fonts, s, sc.density, RESCAN_HEADER, emptyList(), sc.covers, Roles.settingsItem.case, Roles.settingsItem.weight), HeaderLook.Page)
            val bands = groundBands(s.heightPx, false)
            sc.reviewTile(FOLDER, dev, "rescan-page-${sc.boards.getValue(dev)}", s, listOf("the rescan page $AT ms in with $FOUND songs found (funeOS player/ui/app.cpp render_rescan :14397-14408, v0.4.4)")) {
                pageGround(bands, sc.accent)
                rescanContent(d, m.step, m.dots)
                chrome(c, AT)
            }
        }
        sc.render.write(Sheet(FOLDER, "rescan-page", listOf("The rescan page, review only: the funeOS reference set holds no rescan render."), tiles))
    }

    private companion object {
        const val FOLDER = "rescan"
        const val FOUND = 1234
        const val AT = 500L
    }
}
