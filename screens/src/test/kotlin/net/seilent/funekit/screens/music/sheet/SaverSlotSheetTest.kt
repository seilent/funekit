package net.seilent.funekit.screens.music.sheet

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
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
import net.seilent.funekit.kit.saver.SaverStage
import net.seilent.funekit.kit.saver.SaverText
import net.seilent.funekit.kit.saver.SaverTiles
import net.seilent.funekit.kit.saver.saverLanes
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.Mark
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
import java.lang.reflect.Proxy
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

    private class Probe : android.graphics.Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)) {
        var last: Bitmap? = null

        override fun drawBitmap(bitmap: Bitmap, left: Float, top: Float, paint: Paint?) {
            last = bitmap
        }
    }

    private class Seen(val lane: String, val box: Rect, val raster: Bitmap?)

    private class Shot(val lane: String, val t0: Long, val t1: Long)

    private class Plan(val steps: List<Long>, val shots: List<Shot>)

    private fun seen(e: SaverScenes, s: Scale, t: Long): List<Seen> {
        val p = Probe()
        val out = ArrayList<Seen>()
        val rec = Proxy.newProxyInstance(DrawRecord::class.java.classLoader, arrayOf(DrawRecord::class.java)) { _, m, a ->
            if ((m.name == "box" || m.name.startsWith("box-")) && a[1] == Mark.Glyph && a[3] as Float >= 1f) {
                out += Seen((a[0] as String).removePrefix(LANE_PREFIX).uppercase(), a[2] as Rect, p.last)
            }
            null
        } as DrawRecord
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(p), Size(s.widthPx.toFloat(), s.heightPx.toFloat())) { saverLanes(e, t, rec) }
        return out
    }

    private fun visible(b: Rect, s: Scale): Float {
        val area = b.width * b.height
        if (area <= 0f) return 0f
        val w = minOf(b.right, s.widthPx.toFloat()) - maxOf(b.left, 0f)
        val h = minOf(b.bottom, s.heightPx.toFloat()) - maxOf(b.top, 0f)
        return if (w <= 0f || h <= 0f) 0f else w * h / area
    }

    private fun plan(s: Scale, art: ImageBitmap, scene: SaverScene): Plan {
        val scan = engine(s, art, null, scene)
        val most = HashMap<String, Float>()
        val first = HashMap<String, Long>()
        var t = 0L
        var began = false
        while (t < LIMIT_MS) {
            scan.step(t)
            if (scan.stage(t) == SaverStage.Scene) began = true else if (began) break
            for (v in seen(scan, s, t)) {
                val f = visible(v.box, s)
                if (f > (most[v.lane] ?: 0f) + EPS) {
                    most[v.lane] = f
                    first[v.lane] = t
                }
            }
            t += FRAME_MS
        }
        assertEquals("scene ${scene.name} draws its tile lanes ${LANES.getValue(scene)}", LANES.getValue(scene).toSet(), first.keys)
        val e = engine(s, art, null, scene)
        val steps = ArrayList<Long>()
        val shots = ArrayList<Shot>()
        t = 0L
        for ((lane, from) in first.entries.sortedBy { it.value }) {
            while (t < from) {
                e.step(t)
                steps += t
                t += FRAME_MS
            }
            val cycle = ArrayList<Pair<Long, Bitmap>>()
            var shot: Shot? = null
            val end = t + WINDOW_MS
            while (t < end && shot == null) {
                e.step(t)
                steps += t
                val r = seen(e, s, t).firstOrNull { it.lane == lane }?.raster
                if (r != null && (cycle.isEmpty() || cycle.last().second !== r)) cycle += t to r
                val rasters = cycle.map { it.second }.distinct()
                if (rasters.size == PHASES) {
                    val flat = rasters.minBy { it.width * it.height }
                    val i = cycle.indexOfFirst { it.second === flat }
                    if (i + 1 < cycle.size) shot = Shot(lane, cycle[i].first, cycle[i + 1].first)
                }
                t++
            }
            shots += checkNotNull(shot) { "${s.board} scene ${scene.name} lane $lane passes its four phase rasters within $WINDOW_MS ms of $from ms: ${cycle.size} seen" }
        }
        return Plan(steps, shots)
    }

    private fun tile(c: Case, s: Scale, e: SaverScenes, scene: SaverScene, lane: String, t: Long, phase: Int, after: Boolean): Tile {
        val kind = "saverslot-${c.cover}-$lane-p$phase-${if (after) "after" else "before"}"
        val notes = listOf(
            "bootprint-${c.cover}.jpg (${c.cover} px thumbnail) as the shown art at the now playing art side",
            if (after) "after: the art slot of ${e.slotSide} px set, every slot tile built before the draw" else "before: no slot, the tiles cut from the shown art",
            "scene ${scene.name} pinned, drawn at $t ms, lane $lane at its most visible first frames, phase $phase",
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

    private fun shots(c: Case, scene: SaverScene, plans: MutableMap<Pair<String, SaverScene>, Plan>, out: MutableList<Tile>) {
        val s = scale(c.dev.window(Nav.None), Nav.None, Surface.Saver)
        val bytes = photo("bootprint-${c.cover}.jpg")
        val g = NpLayout(scale(c.dev.window(Nav.None), Nav.None, Surface.NowPlaying))
        val art = checkNotNull(decodeArt(bytes, g.artSide)) { "the photo decodes at the art side" }.asImageBitmap()
        val p = plans.getOrPut(c.board to scene) { plan(s, art, scene) }
        for (after in listOf(false, true)) {
            val e = engine(s, art, if (after) bytes else null, scene)
            for (t in p.steps) {
                e.step(t)
                for (shot in p.shots) {
                    if (t == shot.t0) out += tile(c, s, e, scene, shot.lane, t, 0, after)
                    if (t == shot.t1) out += tile(c, s, e, scene, shot.lane, t, 1, after)
                }
            }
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
        val plans = HashMap<Pair<String, SaverScene>, Plan>()
        for (board in cases.map { it.board }.distinct()) {
            val tiles = mutableListOf<Tile>()
            for (c in cases.filter { it.board == board }) for (scene in c.scenes) shots(c, scene, plans, tiles)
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
        const val LIMIT_MS = 90_000L
        const val WINDOW_MS = 2000L
        const val PHASES = 4
        const val EPS = 0.001f
        const val LANE_PREFIX = "saver."
        val LANES = mapOf(
            SaverScene.K to listOf("K3", "K6"),
            SaverScene.H to listOf("H1", "H7"),
            SaverScene.R to listOf("R4"),
            SaverScene.A to listOf("A5"),
            SaverScene.E to listOf("E5"),
        )
        val COVERS = listOf("1920", "500", "330")
        const val THUMBS = "https://upload.wikimedia.org/wikipedia/commons/thumb/"
        val ALL = listOf(SaverScene.K, SaverScene.H, SaverScene.R, SaverScene.A, SaverScene.E)
        const val SHEET_TITLE = "The saver's tile lanes on NASA's public domain photo AS11-40-5877, hosted on Wikimedia Commons, before: cut from the shown art; after: cut from the art slot by funeOS's cut forms"
    }
}
