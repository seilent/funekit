package net.seilent.funekit.screens.music.sheet

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlinx.coroutines.Dispatchers
import net.seilent.funekit.Nav
import net.seilent.funekit.Scale
import net.seilent.funekit.Surface
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.art.decodeArt
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.saver.SaverLay
import net.seilent.funekit.kit.saver.SaverScene
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.SaverSlot
import net.seilent.funekit.kit.saver.SaverText
import net.seilent.funekit.kit.saver.SaverTiles
import net.seilent.funekit.kit.saver.saverLanes
import net.seilent.funekit.scale
import net.seilent.funekit.screens.saver.slotArt
import net.seilent.funekit.sheet.Dev
import net.seilent.funekit.sheet.Phones
import net.seilent.funekit.sheet.Sheet
import net.seilent.funekit.sheet.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.security.MessageDigest
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SaverSlotSheetTest {
    private val sc = MusicScenes()

    private fun photo(name: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/saver/photo/$name")) { "fixture saver/photo/$name is missing" }.readBytes()

    private fun sha(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Test
    fun thePhotoFilesHashToTheirSourceLines() {
        val lines = String(photo("SOURCE")).lines().filter { it.isNotEmpty() }
        assertTrue("the source names its origin: ${lines.first()}", lines.first().startsWith("from Wikimedia Commons"))
        val rows = lines.drop(1).map { it.split(' ') }
        assertEquals(COVERS.map { "bootprint-$it.jpg" }, rows.map { it[0] })
        for (r in rows) {
            val b = photo(r[0])
            assertEquals("${r[0]} hashes to its source line", r[1], sha(b))
            assertEquals("${r[0]} has its source line's size", r[2].toInt(), b.size)
            assertTrue("${r[0]} names the thumbnail it was served as", r[3].startsWith(THUMBS) && r[3].endsWith("Apollo_11_bootprint.jpg"))
        }
    }

    private class Case(val dev: Dev, val board: String, val cover: String, val scenes: List<SaverScene>)

    private fun engine(s: Scale, art: ImageBitmap, bytes: ByteArray?, scene: SaverScene): SaverScenes {
        val e = SaverScenes(s.board, s.stdPpu, s.widthPx, s.heightPx, SaverText(sc.fonts))
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        SaverLay(e, Executor { it.run() }, tiles::ask)
        e.setTrack(TITLE, ARTIST, ALBUM, false)
        e.setPosition { 0L }
        e.setArt(art)
        if (bytes != null) e.setSlot(checkNotNull(slotArt(bytes, e.slotSide)) { "the photo decodes as a slot" }.let { SaverSlot(it.pixels, it.side) })
        e.show(0, SEED)
        e.shotScene(scene, INK)
        return e
    }

    private fun tile(c: Case, s: Scale, e: SaverScenes, scene: SaverScene, t: Long, phase: Int, after: Boolean): Tile {
        val kind = "saverslot-${c.cover}-${scene.name}-p$phase-${if (after) "after" else "before"}"
        val notes = listOf(
            "bootprint-${c.cover}.jpg (${c.cover} px thumbnail) as the shown art at the now playing art side",
            if (after) "after: the art slot of ${e.slotSide} px set, every slot tile built before the draw" else "before: no slot, the tiles cut from the shown art",
            "scene ${scene.name} pinned, drawn at $t ms with its largest tile lane at phase $phase",
        )
        val rec = if (c.board in sc.boards.values) sc.regions(c.dev, s) else null
        val block: DrawScope.() -> Unit = {
            drawRect(Ink.bg)
            drawContext.canvas.save()
            drawContext.canvas.translate(s.left.toFloat(), 0f)
            saverLanes(e, t, rec)
            drawContext.canvas.restore()
        }
        return if (rec != null) sc.tile(FOLDER, c.dev, kind, s, notes, rec, block) else sc.reviewTile(FOLDER, c.dev, "${c.board}-$kind", s, notes, block)
    }

    private fun shots(c: Case, scene: SaverScene, out: MutableList<Tile>) {
        val s = scale(c.dev.window(Nav.None), Nav.None, Surface.Saver)
        val bytes = photo("bootprint-${c.cover}.jpg")
        val g = NpLayout(scale(c.dev.window(Nav.None), Nav.None, Surface.NowPlaying))
        val art = checkNotNull(decodeArt(bytes, g.artSide)) { "the photo decodes at the art side" }.asImageBitmap()
        val before = engine(s, art, null, scene)
        val at = LongArray(PHASE_SHOTS) { -1L }
        var seen = -1L
        var t = 0L
        while (t < LIMIT_MS && at.last() < 0) {
            before.step(t)
            val p = before.tilePhase(t)
            if (p >= 0 && seen < 0) seen = t
            val i = at.indexOfFirst { it < 0 }
            if (seen >= 0 && t >= seen + SETTLE_MS && p == i) {
                at[i] = t
                out += tile(c, s, before, scene, t, p, false)
            }
            t += FRAME_MS
        }
        assertTrue("${c.board} scene ${scene.name} with bootprint-${c.cover} reaches phases 0 and 1 of its largest tile lane: ${at.toList()}", at.all { it >= 0 })
        val after = engine(s, art, bytes, scene)
        t = 0L
        for ((p, shot) in at.withIndex()) {
            while (t < shot) {
                after.step(t)
                t += FRAME_MS
            }
            after.step(shot)
            out += tile(c, s, after, scene, shot, p, true)
        }
    }

    @Test
    fun slotSheetsOfThePhotoBeforeAndAfter() {
        val cases = listOf(
            Case(sc.r1, "r1", "1920", ALL),
            Case(sc.a105, "a105", "1920", ALL),
            Case(Phones.zenfone9, "1080x2400", "1920", ALL),
            Case(sc.r1, "r1", "500", listOf(SaverScene.K, SaverScene.E)),
            Case(sc.a105, "a105", "500", listOf(SaverScene.K, SaverScene.E)),
            Case(sc.r1, "r1", "330", listOf(SaverScene.K, SaverScene.R)),
        )
        for (board in cases.map { it.board }.distinct()) {
            val tiles = mutableListOf<Tile>()
            for (c in cases.filter { it.board == board }) for (scene in c.scenes) shots(c, scene, tiles)
            sc.render.write(Sheet(FOLDER, board, listOf(SHEET_TITLE), tiles))
        }
    }

    private companion object {
        const val FOLDER = "saverslot"
        const val TITLE = "We Rode At Night"
        const val ARTIST = "Veneen"
        const val ALBUM = "Fieldwork"
        const val SEED = 1L
        const val INK = 500L
        const val FRAME_MS = 16L
        const val SETTLE_MS = 2000L
        const val LIMIT_MS = 90_000L
        const val PHASE_SHOTS = 2
        val COVERS = listOf("1920", "500", "330")
        const val THUMBS = "https://upload.wikimedia.org/wikipedia/commons/thumb/"
        val ALL = listOf(SaverScene.K, SaverScene.H, SaverScene.R, SaverScene.A, SaverScene.E)
        const val SHEET_TITLE = "The saver's tile lanes on NASA's public domain photo AS11-40-5877, hosted on Wikimedia Commons, before: cut from the shown art; after: cut from the art slot by funeOS's cut forms"
    }
}
