package net.seilent.funekit.screens.music.sheet

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.api.Listing
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.art.decodeArt
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.saver.SaverLay
import net.seilent.funekit.kit.saver.SaverScene
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.SaverText
import net.seilent.funekit.kit.saver.SaverTiles
import net.seilent.funekit.kit.saver.saverLanes
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.hub.ART_PEAK
import net.seilent.funekit.sheet.Box
import net.seilent.funekit.sheet.Dev
import net.seilent.funekit.sheet.Kind
import net.seilent.funekit.sheet.Region
import net.seilent.funekit.sheet.Regions
import net.seilent.funekit.sheet.Sheet
import net.seilent.funekit.sheet.Tile
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.Executor
import kotlin.math.ceil
import kotlin.math.floor

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SaverSheetTest {
    private val sc = MusicScenes()

    private class Shot(val kind: String, val seed: Long, val show: Long)

    private fun shots(board: String): List<Shot> {
        val lines = checkNotNull(javaClass.getResourceAsStream("/saver/seeds-$board.txt")) { "fixture saver/seeds-$board.txt is missing" }
            .bufferedReader().readLines()
        return lines.map { it.trim().split(' ') }.filter { it.size >= FIELDS }.map { Shot(it[0], it[1].toLong(), it[2].toLong()) }
    }

    private fun art(dev: Dev): ImageBitmap? = runBlocking {
        val g = NpLayout(scale(dev.window(Nav.None), Nav.None, Surface.NowPlaying, false))
        val v = sc.fake.library.view()
        val a = v.page(Listing.Albums, ALBUM, 1).rows.first()
        val track = v.page(Listing.AlbumTracks(a.id), 0, 1).rows.first()
        track.art?.let { v.art(it, g.artSide) }?.let { decodeArt(it, g.artSide) }?.asImageBitmap()
    }

    private fun artist(kind: String): String = when {
        kind.endsWith("-cjk") -> CJK
        kind.endsWith("-accent") -> ACCENT
        kind.endsWith("-qj") -> QJ
        else -> ARTIST
    }

    private fun template(kind: String): SaverScene? {
        val p = kind.split('-')
        if (p.size != TEMPLATE_PARTS || p[2] != TEMPLATE_MS.toString()) return null
        return SaverScene.entries.firstOrNull { it.name.equals(p[1], ignoreCase = true) }
    }

    private fun at(kind: String): Long? = kind.split('-').getOrNull(1)?.toLongOrNull()

    private fun tile(dev: Dev, shot: Shot, art: ImageBitmap?): Tile? {
        val scene = template(shot.kind)
        val ms = if (scene != null) TEMPLATE_INK + TEMPLATE_MS else at(shot.kind) ?: return null
        val s = scale(dev.window(Nav.None), Nav.None, Surface.Saver, false)
        val e = SaverScenes(s.board, s.stdPpu, s.widthPx, s.heightPx, SaverText(sc.fonts))
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        SaverLay(e, Executor { it.run() }, tiles::ask)
        e.setTrack(TITLE, artist(shot.kind), ALBUM_TITLE, false)
        e.setPosition { 0L }
        e.setArt(art)
        e.show(shot.show, shot.seed)
        if (scene != null) e.shotScene(scene, shot.show + TEMPLATE_INK)
        val t = shot.show + ms
        var k = shot.show
        while (k < t) {
            e.step(k)
            k += FRAME_MS
        }
        e.step(t)
        val rec = sc.regions(dev, s)
        if (shot.kind.endsWith("-photo")) {
            rec.residual = false
            rec.residualWhy = PHOTO
        }
        val notes = listOf(if (scene != null) "$scene pinned, first ink at 500 ms, drawn at 5500 ms" else "seed ${shot.seed}, drawn $ms ms after the show", GROUND)
        return sc.tile(FOLDER, dev, shot.kind, s, notes, rec) {
            drawRect(Ink.bg)
            drawContext.canvas.save()
            drawContext.canvas.translate(s.left.toFloat(), 0f)
            saverLanes(e, t, rec)
            drawContext.canvas.restore()
            tileArt(rec)
        }
    }

    private fun tileArt(r: Regions) {
        val all = r.regions as MutableList<Region>
        for ((i, t) in all.withIndex()) {
            if (t.kind != Kind.Glyph) continue
            val whole = Box(floor(t.box.x0), floor(t.box.y0), ceil(t.box.x1), ceil(t.box.y1))
            val crossed = all.filter { it !== t && it.window.hits(t.window) }.flatMap { o -> o.window.and(t.window).minus(whole).filterNot { it.empty } }
            all[i] = Region(t.name, Kind.Art, t.box, t.window, t.band, t.color, t.ref, t.alpha, t.hidden, t.exclude, t.masks + crossed, ART_PEAK)
        }
    }

    @Test
    fun saverKindsAtFuneOsShotTimesOnEveryBoard() {
        for ((dev, board) in sc.boards) {
            val art = art(dev)
            val tiles = shots(board).mapNotNull { tile(dev, it, art) }
            assertTrue("$board renders the saver kinds of its seeds fixture", tiles.size >= MIN_KINDS)
            sc.render.write(Sheet(FOLDER, board, listOf(SHEET_TITLE), tiles))
        }
    }

    companion object {
        const val FOLDER = "saver"
        const val FIELDS = 5
        const val ALBUM = 1
        const val TEMPLATE_PARTS = 3
        const val TEMPLATE_MS = 5000L
        const val TEMPLATE_INK = 500L
        const val FRAME_MS = 16L
        const val MIN_KINDS = 20
        const val TITLE = "0 Long Title That Runs Past The Right Edge Of Its Row"
        const val ARTIST = "An Artist Name Long Enough To Clip At The Right Edge"
        const val ALBUM_TITLE = "0 Long Album Title Clipped At The Tile Width"
        const val CJK = "吹野多ミハル"
        const val ACCENT = "ÉLODIE ÅBERG"
        const val QJ = "Quinn Jaqueline"
        const val SHEET_TITLE = "The saver kinds of funeOS v0.4.4's shot list, the generator kinds at their recorded seeds and the templates pinned"
        const val GROUND = "ground color.bg; the shot library's strings at position 0"
        const val PHOTO = "funeOS draws its photo backdrop under the lanes; the kit sheet draws color.bg, so only the lane regions are read"
    }
}
