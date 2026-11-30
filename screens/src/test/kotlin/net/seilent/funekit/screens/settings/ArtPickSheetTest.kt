package net.seilent.funekit.screens.settings

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.chrome
import net.seilent.funekit.kit.groundBands
import net.seilent.funekit.kit.pageGround
import net.seilent.funekit.screens.music.sheet.MusicScenes
import net.seilent.funekit.screens.music.sheet.reviewTile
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
class ArtPickSheetTest {
    private val sc = MusicScenes()
    private val devs = listOf(sc.v1, sc.r1, sc.a105)

    private fun photo(w: Int, h: Int): ImageBitmap {
        val img = ImageBitmap(w, h)
        CanvasDrawScope().draw(sc.density, LayoutDirection.Ltr, Canvas(img), Size(w.toFloat(), h.toFloat())) {
            drawRect(Ink.tile)
            drawRect(Ink.border, Offset(0f, h * BAND), Size(w.toFloat(), h * BAND))
            drawRect(Ink.white, Offset(w * FACE_X, h * FACE_Y), Size(w * FACE_W, h * FACE_W))
        }
        return img
    }

    private fun browse(header: String, v: BrowseView, focus: Int, name: String, notes: List<String>, query: (Dev) -> String? = { null }): List<Tile> = devs.map { dev ->
        val s = sc.pageScale(dev)
        val d = artBrowseDraw(s, sc.measurer, sc.fonts, sc.density, sc.covers, sc.accent, false, header)
        val m = ArtBrowseModel(0L, ArtBrowseId(header)).also {
            it.view = v
            query(dev)?.let { q ->
                it.openField()
                it.typed(q)
                it.done()
            }
            if (focus >= 0) it.tapped(focus)
        }
        val bands = groundBands(s.heightPx, false)
        sc.reviewTile(FOLDER, dev, "$name-${sc.boards.getValue(dev)}", s, notes) {
            pageGround(bands, sc.accent)
            browseContent(d, m, AT)
            browseField(d, m.shownQuery())
            chrome(d.chrome, AT)
        }
    }

    private fun pick(views: List<PickView>, moved: Float, name: String, notes: List<String>): List<Tile> = devs.map { dev ->
        val s = sc.pageScale(dev)
        val d = artPickDraw(s, sc.measurer, sc.fonts, sc.density, sc.covers)
        val m = ArtPickModel(0L, ArtPickId).also { it.views = views }
        if (moved != 0f) m.drag(moved, 0f, 1f)
        sc.reviewTile(FOLDER, dev, "$name-${sc.boards.getValue(dev)}", s, notes) { pickContent(d, m) }
    }

    @Test
    fun browsePageForReview() {
        val img = photo(TILE_PX, TILE_PX)
        val tiles = CAPTIONS.mapIndexed { i, c -> PickTile(COMMONS, c, img.takeIf { i % MISSING != 1 }) } + PickTile(FANART, CAPTIONS[0], img)
        val full = BrowseView(listOf(COMMONS, DEEZER, DISCOGS, FANART), tiles, mapOf(DISCOGS to UNAVAILABLE), ended = false)
        val all = browse(
            LONG_ARTIST, full, 1, "browse-page",
            listOf(
                "seven commons tiles with long captions, two with no image yet, the second focused; deezer empty (no heading);",
                "discogs with its line only; one fanart.tv tile; the browse still running (funeCOMP ArtPick.kt:408-422, FB-browse-head);",
                "a typed search committed in the field, a long one on V1 (FB-browse-field)",
            ),
        ) { dev -> if (dev == sc.v1) LONG_QUERY else QUERY }
        val loading = browse(ARTIST, BrowseView(listOf(COMMONS, DEEZER)), -1, "browse-loading", listOf("no tile yet while the browse runs (funeCOMP ArtPick.kt:459-466)"))
        val none = browse(ARTIST, BrowseView(listOf(COMMONS, DEEZER), ended = true), -1, "browse-none", listOf("no tile after the browse ends (funeCOMP ArtPick.kt:459-466)"))
        sc.render.write(Sheet(FOLDER, "browse", listOf("The artist photo browse page, review only: the funeOS reference set holds no browse render."), all + loading + none))
    }

    @Test
    fun pickPageForReview() {
        val wide = photo(SRC_W, SRC_H)
        val window = IntRect(WIN_X, 0, WIN_X + WIN_W, SRC_H)
        val one = pick(listOf(PickView(wide, window, COMMONS)), 0f, "pick-one", listOf("one preview on its default window: pick only (funeCOMP ArtPick.kt:366-404, FB-pick-x)"))
        val two = pick(
            listOf(PickView(wide, window, LONG_SOURCE), PickView(photo(SRC_H, SRC_H), null, DEEZER)), -MOVE, "pick-two",
            listOf("two previews, the window moved: a long source line cut at the width less edge, next image and reset (FB-pick-next, FB-pick-reset, FB-pick-drag)"),
        )
        val whole = pick(listOf(PickView(photo(SRC_H, SRC_W), null, COMMONS)), 0f, "pick-whole", listOf("one preview with no window, the whole image fitted"))
        sc.render.write(Sheet(FOLDER, "pick", listOf("The artist photo pick page, review only: the funeOS reference set holds no pick render."), one + two + whole))
    }

    private companion object {
        const val FOLDER = "artpick"
        const val AT = 500L
        const val TILE_PX = 130
        const val SRC_W = 800
        const val SRC_H = 600
        const val WIN_X = 200
        const val WIN_W = 450
        const val MOVE = 120f
        const val MISSING = 3
        const val BAND = 0.6f
        const val FACE_X = 0.4f
        const val FACE_Y = 0.2f
        const val FACE_W = 0.2f
        const val ARTIST = "Cobalt Rooms"
        const val QUERY = "cobalt rooms live"
        const val LONG_QUERY = "cobalt rooms live at the old harbour cinema hall, the second night"
        const val LONG_ARTIST = "The Cobalt Rooms and the Late Night Harbour Orchestra"
        const val COMMONS = "commons"
        const val DEEZER = "deezer"
        const val DISCOGS = "discogs"
        const val FANART = "fanart.tv"
        const val UNAVAILABLE = "search unavailable"
        const val LONG_SOURCE = "commons, a photographer with a long credit name, cc by-sa 4.0"
        val CAPTIONS = listOf(
            "Cobalt Rooms at the summer harbour festival",
            "Cobalt Rooms",
            "Cobalt Rooms live in the old cinema hall, second night",
            "Promo",
            "Cobalt Rooms (band)",
            "Cobalt Rooms on stage with the strings",
            "Cobalt Rooms 2019",
        )
    }
}
