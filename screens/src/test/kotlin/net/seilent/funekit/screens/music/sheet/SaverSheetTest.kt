package net.seilent.funekit.screens.music.sheet

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import net.seilent.funekit.Fonts
import net.seilent.funekit.Nav
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.Surface
import net.seilent.funekit.api.Anchor
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.PlayerState
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.gen.TokBoard
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.Play
import net.seilent.funekit.kit.StatusInk
import net.seilent.funekit.kit.StatusState
import net.seilent.funekit.kit.StatusText
import net.seilent.funekit.kit.art.decodeArt
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.saver.SaverLay
import net.seilent.funekit.kit.saver.SaverScene
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.SaverText
import net.seilent.funekit.kit.saver.SaverTiles
import net.seilent.funekit.kit.npStatus
import net.seilent.funekit.kit.roleStyle
import net.seilent.funekit.kit.saver.saverLanes
import net.seilent.funekit.kit.statusLine
import net.seilent.funekit.kit.word
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.hub.ART_PEAK
import net.seilent.funekit.screens.music.nowplaying.CoverBlur
import net.seilent.funekit.screens.music.nowplaying.NowPlayingModel
import net.seilent.funekit.screens.music.nowplaying.NpBackdrop
import net.seilent.funekit.screens.music.nowplaying.NpInks
import net.seilent.funekit.screens.music.nowplaying.NpMeasure
import net.seilent.funekit.screens.music.nowplaying.NpPaint
import net.seilent.funekit.screens.music.nowplaying.NpPicture
import net.seilent.funekit.screens.music.nowplaying.NpShown
import net.seilent.funekit.screens.music.nowplaying.npFlat
import net.seilent.funekit.screens.saver.SaverGround
import net.seilent.funekit.screens.saver.iludeOps
import net.seilent.funekit.screens.saver.iludeRests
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
        val g = NpLayout(scale(dev.window(Nav.None), Nav.None, Surface.NowPlaying))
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

    private fun iludeAt(kind: String): Long? {
        val p = kind.split('-')
        return if (p.size == TEMPLATE_PARTS && p[1] == ILUDE) p[2].toLongOrNull() else null
    }

    private fun status(s: Scale): StatusInk {
        val box = npStatus(s)
        val line = statusLine(s, box)
        val style = roleStyle(Roles.time, s, sc.density, Ink.white, Tok.alpha_full).merge(Fonts.style(Roles.time, line.textPx, sc.density, Roles.time.tracking * s.ppu))
        fun w(t: String) = sc.measurer.word(t, Roles.time, style, sc.fonts, sc.density, null, s.board.fontHanMinPx)
        return StatusInk(StatusState(CLOCK, BATTERY, false, Play.Playing, false, -1, -1), StatusText(w(CLOCK), w("$BATTERY%"), null), line, s, box)
    }

    private fun shotCover(side: Int): ImageBitmap {
        val b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(b).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, side.toFloat(), COVER_TOP, COVER_BOTTOM, Shader.TileMode.CLAMP) })
        return b.asImageBitmap()
    }

    private fun onGround(r: Regions, ground: Bitmap) {
        val all = r.regions as MutableList<Region>
        for ((i, t) in all.withIndex()) {
            val x = ((t.box.x0 + t.box.x1) / 2).toInt().coerceIn(0, ground.width - 1)
            val y = ((t.box.y0 + t.box.y1) / 2).toInt().coerceIn(0, ground.height - 1)
            all[i] = Region(t.name, t.kind, t.box, t.window, t.band, t.color, ground.getPixel(x, y), t.alpha, t.hidden, t.exclude, t.masks, t.peakOff)
        }
    }

    private fun interlude(dev: Dev, shot: Shot, ms: Long): Tile {
        val s = scale(dev.window(Nav.None), Nav.None, Surface.Saver)
        val npS = scale(dev.window(Nav.None), Nav.None, Surface.NowPlaying)
        val g = NpLayout(npS)
        val m = NowPlayingModel()
        runBlocking {
            val v = sc.fake.library.view()
            val a = v.page(Listing.Albums, ILUDE_ALBUM, 1).rows.first()
            val rows = v.page(Listing.AlbumTracks(a.id), 1, 1 + g.nextTracks).rows
            val track = rows.first()
            m.feed(PlayerState(queueSize = rows.size, index = 0, track = track.id, playing = true, anchor = Anchor(0, RATE, 0, false, track.durationMs ?: 0L)))
            m.sync(NpShown.of(rows), 0L)
            m.resetFocus(0L)
        }
        val art = shotCover(g.artSide)
        val row = status(npS)
        val paint = NpPaint(g, m, listOf(npFlat(g) to NpInks(NpMeasure(g, sc.measurer, sc.fonts, sc.density, sc.covers), m)), { art }, sc.accent, hideFocus = { false }, status = { row })
        val backdrop = NpBackdrop()
        val blur = checkNotNull(CoverBlur.image(art, npS.widthPx, npS.heightPx, npS)) { "premise: the cover blurs at ${npS.widthPx}x${npS.heightPx}" }
        backdrop.set(NpPicture(blur, whole = true), 0L, cut = true)
        val e = SaverScenes(s.board, s.stdPpu, s.widthPx, s.heightPx, SaverText(sc.fonts))
        val tiles = SaverTiles(e, Dispatchers.Unconfined)
        SaverLay(e, Executor { it.run() }, tiles::ask)
        e.setTrack(TITLE, ARTIST, ALBUM_TITLE, false)
        e.setPosition { 0L }
        e.setArt(art)
        e.show(shot.show, shot.seed)
        val next = shot.show + ILUDE_NEXT
        val t = next + ms
        val ground = SaverGround(s.board === TokBoard.v1 || s.board === TokBoard.r1)
        fun step(at: Long) {
            ground.feed(e, at, backdrop, null, false, false)
            e.step(at)
            ground.step(e, at, false)
            m.stepTo(at)
        }
        var k = shot.show
        var started = false
        while (k < t) {
            if (k >= next && !started) {
                started = true
                e.setTrack(NEXT_TITLE, ARTIST, ALBUM_TITLE, false)
                e.trackStart(next)
                e.npReady(next)
            }
            step(k)
            k += FRAME_MS
        }
        step(t)
        require(e.npShown(t) && iludeRests(e, t)) { "${shot.kind}: the interlude shows now playing at rest $ms ms after the next track" }
        val rec = sc.regions(dev, npS, if (dev == sc.v1) listOf(NP_RING0_GLYPH to V1_RING_GLYPH, NP_RING1_GLYPH to V1_RING_GLYPH) else emptyList())
        rec.residual = true
        rec.residualWhy = NP_REST
        val notes = listOf("seed ${shot.seed}, the next track at $ILUDE_NEXT ms after the show, drawn $ms ms after it", ILUDE_GROUND)
        val under = sc.draw(dev) { with(ground) { ground(e, t) } }
        val bar = Edges(g.bar.x0, g.bar.y0, g.bar.x1, g.bar.y1)
        return sc.tile(FOLDER, dev, shot.kind, s, notes, rec) {
            with(ground) { ground(e, t) }
            iludeOps(paint, e, e.stage(t), t, rec)
            val cover = Edges(g.artX, g.artY, g.artX + g.artSide, g.artY + g.artSide)
            val times = rec.regions.filter { it.name == NP_TIME_LEFT || it.name == NP_TIME_RIGHT }.map { Edges(floor(it.box.x0).toInt(), floor(it.box.y0).toInt(), ceil(it.box.x1).toInt(), ceil(it.box.y1).toInt()) }
            rec.edges(NP_ART, Kind.Art, cover, Color(COVER_BOTTOM), 1f, masks = listOf(bar))
            rec.edges(NP_BAR, Kind.Bar, bar, Ink.white, Tok.npBarTrack, masks = listOf(cover) + times)
            onGround(rec, under)
        }
    }

    private fun tile(dev: Dev, shot: Shot, art: ImageBitmap?): Tile? {
        iludeAt(shot.kind)?.let { return interlude(dev, shot, it) }
        val scene = template(shot.kind)
        val ms = if (scene != null) TEMPLATE_INK + TEMPLATE_MS else at(shot.kind) ?: return null
        val s = scale(dev.window(Nav.None), Nav.None, Surface.Saver)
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
        const val ILUDE = "interlude"
        const val ILUDE_ALBUM = 4
        const val ILUDE_NEXT = 1000L
        const val RATE = 48000
        const val NP_ART = "np.art"
        const val NP_BAR = "np.bar"
        const val NP_TIME_LEFT = "np.time.left"
        const val NP_TIME_RIGHT = "np.time.right"
        const val NP_RING0_GLYPH = "np.ring0.glyph"
        const val NP_RING1_GLYPH = "np.ring1.glyph"
        const val V1_RING_GLYPH = "at V1 the shuffle and repeat glyph boxes reach the ring's hole, so the glyph window, one px past the box, takes the ring stroke's ink in both images"
        const val COVER_TOP = 0xFF3050A0.toInt()
        const val COVER_BOTTOM = 0xFFE0A030.toInt()
        const val CLOCK = "13:51"
        const val BATTERY = 80
        const val MIN_KINDS = 20
        const val TITLE = "0 Long Title That Runs Past The Right Edge Of Its Row"
        const val ARTIST = "An Artist Name Long Enough To Clip At The Right Edge"
        const val ALBUM_TITLE = "0 Long Album Title Clipped At The Tile Width"
        const val CJK = "吹野多ミハル"
        const val ACCENT = "ÉLODIE ÅBERG"
        const val QJ = "Quinn Jaqueline"
        const val NEXT_TITLE = "1 Next Title Long Enough To Clip At The Right Edge"
        const val SHEET_TITLE = "The saver kinds of funeOS v0.4.5's shot list, the generator kinds at their recorded seeds and the templates pinned"
        const val GROUND = "ground color.bg; the shot library's strings at position 0"
        const val ILUDE_GROUND = "art: the shot library's cover600.jpg, a #3050a0 to #e0a030 vertical gradient (funeOS v0.4.5 player/dev/pb-walklib.sh:20); ground: its cover blur laid at the cut and drawn on the interlude's content leg under now playing at rest, as saver_np_ops draws it; each region's ref is the ground at its center"
        const val NP_REST = "now playing at rest shows only its status row, back ring, art, bar, rings, mark and text lines over the cover blur, idle and with its focus shown as funeOS np_source draws it, so every funeOS mark outside them is a difference"
        const val PHOTO = "funeOS draws its photo backdrop under the lanes; the kit sheet draws color.bg, so only the lane regions are read"
    }
}
