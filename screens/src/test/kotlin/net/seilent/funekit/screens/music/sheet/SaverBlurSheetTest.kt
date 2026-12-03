package net.seilent.funekit.screens.music.sheet

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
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
import net.seilent.funekit.api.Repeat
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.gen.TokBoard
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.Play
import net.seilent.funekit.kit.StatusInk
import net.seilent.funekit.kit.StatusState
import net.seilent.funekit.kit.StatusText
import net.seilent.funekit.kit.np.NP_OPAQUE
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.np.NpWakeBand
import net.seilent.funekit.kit.npStatus
import net.seilent.funekit.kit.roleStyle
import net.seilent.funekit.kit.saver.SaverLay
import net.seilent.funekit.kit.saver.SaverScene
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.SaverText
import net.seilent.funekit.kit.saver.SaverTiles
import net.seilent.funekit.kit.saver.SaverZoom
import net.seilent.funekit.kit.saver.t16Parts
import net.seilent.funekit.kit.saver.saverLanes
import net.seilent.funekit.kit.statusLine
import net.seilent.funekit.kit.word
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.hub.ART_PEAK
import net.seilent.funekit.screens.music.nowplaying.NowPlayingModel
import net.seilent.funekit.screens.music.nowplaying.NpBackdrop
import net.seilent.funekit.screens.music.nowplaying.NpInks
import net.seilent.funekit.screens.music.nowplaying.NpMeasure
import net.seilent.funekit.screens.music.nowplaying.NpPaint
import net.seilent.funekit.screens.music.nowplaying.NpPicture
import net.seilent.funekit.screens.music.nowplaying.NpShown
import net.seilent.funekit.screens.music.nowplaying.npFlat
import net.seilent.funekit.screens.saver.SaverFrames
import net.seilent.funekit.screens.saver.SaverGate
import net.seilent.funekit.screens.saver.SaverGround
import net.seilent.funekit.screens.saver.SaverRun
import net.seilent.funekit.screens.saver.iludeOps
import net.seilent.funekit.screens.saver.npZoomOps
import net.seilent.funekit.screens.saver.wakeXf
import net.seilent.funekit.sheet.Box
import net.seilent.funekit.sheet.Dev
import net.seilent.funekit.sheet.Kind
import net.seilent.funekit.sheet.Region
import net.seilent.funekit.sheet.Regions
import net.seilent.funekit.sheet.Sheet
import net.seilent.funekit.sheet.Tile
import org.junit.Assert.assertEquals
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
class SaverBlurSheetTest {
    private val sc = MusicScenes()
    private val fade = Tok.motion_saverFade.toLong()

    private class Shot(val kind: String, val seed: Long, val show: Long, val ms: Long, val blur: Boolean)

    private enum class Look { Wake, Scene, Start, Ilude }

    private class Ask(val kind: String, val look: Look, val ms: Long)

    private fun shots(board: String): List<Shot> {
        val lines = checkNotNull(javaClass.getResourceAsStream("/saver/seeds-wake-$board.txt")) { "fixture saver/seeds-wake-$board.txt is missing" }
            .bufferedReader().readLines()
        return lines.map { it.trim().split(' ') }.filter { it.size >= FIELDS }.map { f ->
            val m = checkNotNull(WAKE.matchEntire(f[0])) { "saver/seeds-wake-$board.txt names ${f[0]}, not a saverwake frame" }
            Shot(f[0], f[1].toLong(), f[2].toLong(), m.groupValues[1].toLong(), m.groupValues[2].isNotEmpty())
        }
    }

    private fun photo(s: Scale): NpPicture {
        val name = "/saver/backdrop/bd${s.widthPx}a.jpg"
        val bytes = checkNotNull(javaClass.getResourceAsStream(name)) { "fixture $name is missing" }.readBytes()
        val b = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) { "fixture $name does not decode" }
        return NpPicture(b.asImageBitmap())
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
            if (t.exclude != null) continue
            val x = ((t.box.x0 + t.box.x1) / 2).toInt().coerceIn(0, ground.width - 1)
            val y = ((t.box.y0 + t.box.y1) / 2).toInt().coerceIn(0, ground.height - 1)
            all[i] = Region(t.name, t.kind, t.box, t.window, t.band, t.color, ground.getPixel(x, y), t.alpha, t.hidden, t.exclude, t.masks, t.peakOff)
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

    private fun DrawScope.wakeBands(p: NpPaint, g: NpLayout, z: SaverZoom, now: Long, rec: Regions) {
        with(p) {
            for (b in NpWakeBand.entries) {
                val k = wakeXf(g, z, b, now)
                val r = checkNotNull(g.wakeBands[b]) { "the layout holds the $b band" }
                fun x(v: Int) = v * k.k + k.x * (1 - k.k)
                fun y(v: Int) = v * k.k + k.y * (1 - k.k)
                rec.clip(x(r.x0), y(r.y0), x(r.x1), y(r.y1)) { npBandZoom(b, z.alpha(b, now) / NP_OPAQUE.toFloat(), { wakeXf(it, z, b, now) }, now, rec) }
            }
        }
        val k = wakeXf(g, z, NpWakeBand.Art, now)
        rec.zoom(k.k, k.x, k.y) { rec.fade(z.alpha(NpWakeBand.Art, now) / NP_OPAQUE.toFloat()) { artAndBar(g, rec) } }
    }

    private fun artAndBar(g: NpLayout, rec: Regions) {
        val cover = Edges(g.artX, g.artY, g.artX + g.artSide, g.artY + g.artSide)
        val bar = Edges(g.bar.x0, g.bar.y0, g.bar.x1, g.bar.y1)
        val times = checkNotNull(g.wakeBands[NpWakeBand.Times]) { "the layout holds the times band" }.let { Edges(it.x0, it.y0, it.x1, it.y1) }
        rec.edges(NP_ART, Kind.Art, cover, Color(COVER_BOTTOM), 1f, masks = listOf(bar))
        rec.edges(NP_BAR, Kind.Bar, bar, Ink.white, Tok.npBarTrack, masks = listOf(cover, times))
    }

    private inner class Rig(dev: Dev, val blur: Boolean, seed: Long, val show: Long, pin: SaverScene? = null, staged: Boolean = false) {
        val s = scale(dev.window(Nav.None), Nav.None, Surface.Saver)
        val npS = scale(dev.window(Nav.None), Nav.None, Surface.NowPlaying)
        val g = NpLayout(npS)
        val m = NowPlayingModel()
        val art = shotCover(g.artSide)
        val paint: NpPaint
        val backdrop = NpBackdrop().also { it.size(s.widthPx, s.heightPx) }
        val pic = photo(s)
        val e = SaverScenes(s.board, s.stdPpu, s.widthPx, s.heightPx, SaverText(sc.fonts))
        val ground = SaverGround(s.board === TokBoard.v1 || s.board === TokBoard.r1)
        val store = SaverFrames(onMade = {})
        val run = SaverRun()
        var t = show

        init {
            runBlocking {
                val v = sc.fake.library.view()
                val a = v.page(Listing.Albums, ALBUM, 1).rows.first()
                val rows = v.page(Listing.AlbumTracks(a.id), 0, 1).rows
                val track = rows.first()
                m.feed(PlayerState(queueSize = rows.size, index = 0, track = track.id, playing = true, anchor = Anchor(0, RATE, 0, false, track.durationMs ?: 0L), repeat = Repeat.All))
                m.sync(NpShown.of(rows), 0L)
                m.favorite = true
                m.resetFocus(0L)
            }
            val row = status(npS)
            paint = NpPaint(g, m, listOf(npFlat(g) to NpInks(NpMeasure(g, sc.measurer, sc.fonts, sc.density, sc.covers), m)), { art }, sc.accent, hideFocus = { false }, status = { row })
            backdrop.set(pic, 0L, cut = true)
            val tiles = SaverTiles(e, Dispatchers.Unconfined)
            SaverLay(e, Executor { it.run() }, tiles::ask)
            e.setTrack(TITLE, ARTIST, ALBUM_TITLE, false)
            e.setPosition { 0L }
            e.setArt(art)
            run.scenes = e
            run.ground = ground
            run.store = store
            run.photo = { backdrop.shown?.takeIf { !it.whole } }
            run.gate = mutableStateOf(SaverGate(blur = blur))
            store.tick(pic, s.widthPx, s.heightPx, true, npS, Dispatchers.Unconfined)
            run.show(show, seed, staged, true)
            if (pin != null) e.shotScene(pin, show + PIN_INK)
            frame()
        }

        fun frame() {
            ground.feed(e, t, backdrop, store.of(backdrop.shown), blur, run.t16At >= 0 && e.progress(t) < 1f)
            e.step(t)
            ground.step(e, t, false)
            m.stepTo(t)
        }

        fun to(at: Long) {
            while (t + FRAME_MS < at) {
                t += FRAME_MS
                frame()
            }
            t = at
            frame()
        }
    }

    private fun wakeTile(dev: Dev, shot: Shot): Tile {
        val r = Rig(dev, shot.blur, shot.seed, shot.show)
        val tap = shot.show + fade + TAP_MS
        val t = tap + shot.ms
        r.to(minOf(t, tap))
        val z = if (shot.ms >= 0) {
            r.run.wake(tap, true)
            checkNotNull(r.run.zoom) { "${shot.kind}: the tap wakes the saver into its zoom" }
        } else {
            null
        }
        if (z == null) r.to(t)
        val rested = z != null && t >= z.end()
        val rec = sc.regions(dev, r.npS, listOf(GROUND to GROUND_WHY) + if (rested && dev == sc.v1) listOf(NP_RING0_GLYPH to V1_RING_GLYPH, NP_RING1_GLYPH to V1_RING_GLYPH) else emptyList())
        rec.residual = z != null
        rec.residualWhy = if (z == null) GROUND_WHY else NP_WAKE
        val notes = listOf("seed ${shot.seed}, shown at ${shot.show} ms, the tap at ${fade + TAP_MS} ms after it, drawn ${shot.ms} ms from the tap", if (shot.blur) BLUR_ROW else PHOTO_ROW, if (z == null) "$LANES; the scene began at ${r.e.sceneStart} ms" else if (rested) RESTED else ZOOMED, ONE_TRACK)
        val under = sc.draw(dev) {
            if (z == null) {
                with(r.ground) { ground(r.e, t) }
            } else {
                drawRect(Ink.bg)
                with(r.ground) { wake(r.e, r.backdrop, t, r.run.wakeGround, z.alpha(NpWakeBand.Art, t)) }
            }
        }
        return sc.tile(FOLDER, dev, shot.kind, r.s, notes, rec) {
            if (z == null) {
                with(r.ground) { ground(r.e, t) }
                drawContext.canvas.save()
                drawContext.canvas.translate(r.s.left.toFloat(), 0f)
                saverLanes(r.e, t, rec)
                drawContext.canvas.restore()
                tileArt(rec)
            } else {
                drawRect(Ink.bg)
                with(r.ground) { wake(r.e, r.backdrop, t, r.run.wakeGround, z.alpha(NpWakeBand.Art, t)) }
                if (rested) {
                    with(r.paint) { rest(t, rec, NP) }
                    artAndBar(r.g, rec)
                } else {
                    wakeBands(r.paint, r.g, z, t, rec)
                }
            }
            rec.edges(GROUND, Kind.Art, Edges(0, 0, r.s.widthPx, r.s.heightPx), Ink.bg, 1f)
            onGround(rec, under)
        }
    }

    private fun askTile(dev: Dev, a: Ask, seed: Long, show: Long): Tile {
        val r = Rig(dev, true, seed, show, if (a.look == Look.Scene) SaverScene.K else null, a.look == Look.Start)
        val next = show + ILUDE_NEXT
        val t = when (a.look) {
            Look.Scene -> show + PIN_INK + a.ms
            Look.Start -> show + a.ms
            else -> next + a.ms
        }
        if (a.look == Look.Ilude) {
            r.to(next)
            r.e.setTrack(NEXT_TITLE, ARTIST, ALBUM_TITLE, false)
            r.e.trackStart(next)
            r.e.npReady(next)
        }
        r.to(t)
        val notes = listOf("seed $seed, shown at $show ms, drawn at ${t - show} ms after the show", ASKED, BLUR_ROW)
        return sc.tile(FOLDER, dev, a.kind, r.s, notes, sc.regions(dev, r.npS)) {
            if (a.look == Look.Start) {
                with(r.ground) { staged(r.backdrop, t, show, true, true) }
                npZoomOps(r.paint, t16Parts(t - show), t - show, t)
                return@tile
            }
            with(r.ground) { ground(r.e, t) }
            if (!iludeOps(r.paint, r.e, r.e.stage(t), t, null)) {
                drawContext.canvas.save()
                drawContext.canvas.translate(r.s.left.toFloat(), 0f)
                saverLanes(r.e, t, null)
                drawContext.canvas.restore()
            }
        }
    }

    @Test
    fun saverWakeFramesWithAndWithoutBlurAtFuneOsSeriesTimesOnEveryBoard() {
        for ((dev, board) in sc.boards) {
            val shots = shots(board)
            assertEquals("$board's seeds fixture names the $WAKE_NAMES wake frames, blur and photo", WAKE_NAMES, shots.size)
            val first = shots.first()
            val tiles = shots.map { wakeTile(dev, it) } + ASKS.map { askTile(dev, it, first.seed, first.show) }
            sc.render.write(Sheet(FOLDER, board, listOf(SHEET_TITLE), tiles))
        }
    }

    private companion object {
        const val FOLDER = "saverblur"
        const val FIELDS = 3
        const val WAKE_NAMES = 16
        const val ALBUM = 1
        const val RATE = 48000
        const val FRAME_MS = 16L
        const val NP = "saver.np"
        const val NP_ART = "np.art"
        const val NP_BAR = "np.bar"
        const val NP_RING0_GLYPH = "np.ring0.glyph"
        const val NP_RING1_GLYPH = "np.ring1.glyph"
        const val V1_RING_GLYPH = "at V1 the shuffle and repeat glyph boxes reach the ring's hole, so the glyph window, one px past the box, takes the ring stroke's ink in both images"
        const val TAP_MS = 5000L
        const val PIN_INK = 500L
        const val ILUDE_NEXT = 1000L
        const val GROUND = "saver.ground"
        const val COVER_TOP = 0xFF3050A0.toInt()
        const val COVER_BOTTOM = 0xFFE0A030.toInt()
        const val CLOCK = "13:51"
        const val BATTERY = 80
        const val TITLE = "0 Long Title That Runs Past The Right Edge Of Its Row"
        const val ARTIST = "An Artist Name Long Enough To Clip At The Right Edge"
        const val ALBUM_TITLE = "0 Long Album Title Clipped At The Tile Width"
        const val NEXT_TITLE = "1 Next Title Long Enough To Clip At The Right Edge"
        const val SHEET_TITLE = "The saver wake with SAVER BLUR on and off over the shot's photo, at funeOS v0.4.5's series times, and the asked blur kinds (review only)"
        const val GROUND_WHY = "the laid ground is a photo or its blurred frame, no flat ground, so it is read side by side and not gated"
        const val BLUR_ROW = "SAVER BLUR on: the photo's blurred frame laid under the saver and the wake"
        const val PHOTO_ROW = "SAVER BLUR off: the photo laid sharp, the blur row's control"
        const val ASKED = "no funeOS reference in the set; review only"
        const val NP_WAKE = "the wake zoom and now playing at rest draw only their parts, the art and the bar over the laid ground, so every funeOS mark outside them is a difference"
        const val LANES = "the scene's lanes over the laid ground"
        const val ZOOMED = "the wake zoom's bands, each recorded once under its own band"
        const val RESTED = "past the zoom's end at motion.npWake the saver has landed and now playing rests with its status row"
        const val ONE_TRACK = "one track queue, repeat all, the heart on, the track at its start (no bar fill), as funeOS's shot library plays it; the strings and times stay the fake's"
        val WAKE = Regex("^saverwake-(-?[0-9]+)-photo(-blur)?-accentoff$")
        val ASKS = listOf(
            Ask("saver-k-650-photo-blur-accentoff", Look.Scene, 650L),
            Ask("saver-150-photo-blur-accentoff", Look.Start, 150L),
            Ask("saver-interlude-234-photo-blur-accentoff", Look.Ilude, 234L),
            Ask("saver-interlude-5850-photo-blur-accentoff", Look.Ilude, 5850L),
        )
    }
}
