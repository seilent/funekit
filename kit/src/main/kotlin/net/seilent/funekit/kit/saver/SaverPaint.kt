package net.seilent.funekit.kit.saver

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.Mark
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val TOP_ALPHA = 255
private const val TWO = 2

internal class SaverInk {
    val glyph = Paint().also {
        it.isAntiAlias = true
        it.color = Ink.white.toArgb()
    }
    val tile = Paint().also {
        it.isAntiAlias = true
        it.isFilterBitmap = true
    }
    val range = IntArray(TWO)
    val glyphs = IntArray(TWO)
    val quads = ArrayList<Quad>()
    val dst = RectF()
}

class SaverTiles(private val s: SaverScenes, work: CoroutineContext, private val onMade: () -> Unit = {}) {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(work + job)
    private val made = HashMap<SaverTile, ImageBitmap>()
    private val asked = HashSet<SaverTile>()
    private var source: ImageBitmap? = null
    private var pixels: Bitmap? = null

    init {
        s.tileSet = this
    }

    fun ask(tile: SaverTile) {
        val t = flat(tile)
        synchronized(made) {
            if (t in made || !asked.add(t)) return
        }
        scope.launch {
            val b = build(t)
            val kept = synchronized(made) { asked.remove(t).also { if (it) made[t] = b } }
            if (kept) onMade()
        }
    }

    fun drop() {
        job.cancelChildren()
        synchronized(made) {
            made.clear()
            asked.clear()
            source = null
            pixels = null
        }
    }

    internal fun of(t: SaverTile): ImageBitmap? = synchronized(made) { made[t] }

    internal fun holds(a: ImageBitmap): Boolean = synchronized(made) { made.keys.any { it.art === a } || asked.any { it.art === a } }

    internal fun retain(lanes: List<Lane>) {
        synchronized(made) {
            made.keys.retainAll { k -> lanes.any { it.tile == k } }
            asked.retainAll { k -> lanes.any { it.tile == k } }
            if (source != null && lanes.none { it.tile?.art === source }) {
                source = null
                pixels = null
            }
        }
    }

    private fun full(a: ImageBitmap): Bitmap {
        synchronized(made) { pixels?.takeIf { source === a }?.let { return it } }
        val px = IntArray(a.width * a.height)
        a.readPixels(px)
        val b = Bitmap.createBitmap(px, a.width, a.height, Bitmap.Config.ARGB_8888)
        synchronized(made) {
            source = a
            pixels = b
        }
        return b
    }

    private fun build(t: SaverTile): ImageBitmap = Bitmap.createScaledBitmap(full(t.art), max(1, t.w), max(1, t.h), true).asImageBitmap()
}

internal fun flat(t: SaverTile): SaverTile = if (t.angle == 0) t else t.copy(angle = 0)

private fun turn(angle: Int): Float = if (angle == UP) -UP.toFloat() else angle.toFloat()

private fun paintAlpha(a: Int): Int = min(a, TOP_ALPHA)

private fun seen(angle: Int, ox: Int, oy: Int, b: SaverRect, w: Float, h: Float): Boolean {
    val x0: Int
    val y0: Int
    val x1: Int
    val y1: Int
    when (angle) {
        0 -> {
            x0 = ox + b.x0
            y0 = oy + b.y0
            x1 = ox + b.x1
            y1 = oy + b.y1
        }
        UP -> {
            x0 = ox + b.y0
            y0 = oy - b.x1
            x1 = ox + b.y1
            y1 = oy - b.x0
        }
        else -> {
            val r = max(abs(b.x0), abs(b.x1)) + max(abs(b.y0), abs(b.y1))
            x0 = ox - r
            y0 = oy - r
            x1 = ox + r
            y1 = oy + r
        }
    }
    return x1 >= 0 && y1 >= 0 && x0 <= w && y0 <= h
}

private fun laneName(s: SaverScenes, i: Int): String {
    val l = s.lanes[i]
    var k = 0
    for (j in 0 until i) if (s.lanes[j].spec.scene == l.spec.scene) k++
    return "saver.${l.spec.scene.name.lowercase()}${k + 1}"
}

private fun record(s: SaverScenes, i: Int, now: Long, rec: DrawRecord, kind: Mark, a: Int, q: ArrayList<Quad>) {
    s.quadsOf(s.lanes[i], now, q)
    if (q.isEmpty()) return
    var x0 = Int.MAX_VALUE
    var y0 = Int.MAX_VALUE
    var x1 = Int.MIN_VALUE
    var y1 = Int.MIN_VALUE
    for (k in q) for (c in k.p) {
        x0 = min(x0, c.x)
        y0 = min(y0, c.y)
        x1 = max(x1, c.x)
        y1 = max(y1, c.y)
    }
    val sub = SUB.toFloat()
    rec.box(laneName(s, i), kind, Rect(x0 / sub, y0 / sub, x1 / sub, y1 / sub), a / A256.toFloat())
}

fun DrawScope.saverLanes(s: SaverScenes, now: Long, rec: DrawRecord?) {
    val ink = s.ink
    val text = s.glyphs
    for (pass in 0..1) {
        val tiles = pass == 1
        for (i in s.lanes.indices) {
            val l = s.lanes[i]
            if ((l.spec.src == Src.Art) != tiles || !s.laneIn(l, now)) continue
            val a = s.alpha(l, now)
            if (a <= 0) continue
            val k = s.stepsNow(l, now)
            val fx4 = l.rest.x * PHASES + k * l.dir.x
            val fy4 = l.rest.y * PHASES + k * l.dir.y
            val px = fdiv(fx4, PHASES)
            val py = fdiv(fy4, PHASES)
            val fx = (fx4 - px * PHASES) / PHASES.toFloat()
            val fy = (fy4 - py * PHASES) / PHASES.toFloat()
            val angle = l.spec.angle
            if (tiles) {
                val t = l.tile ?: continue
                val bits = s.tileSet?.of(t) ?: continue
                val top = l.t.top
                val w = l.t.ink1
                drawIntoCanvas { c ->
                    val nc = c.nativeCanvas
                    ink.tile.alpha = paintAlpha(a)
                    nc.save()
                    nc.translate(px + fx, py + fy)
                    if (turned(angle)) {
                        nc.rotate(angle.toFloat())
                        nc.drawBitmap(bits.asAndroidBitmap(), 0f, top.toFloat(), ink.tile)
                    } else {
                        ink.dst.set(0f, top.toFloat(), w.toFloat(), 0f)
                        nc.drawBitmap(bits.asAndroidBitmap(), null, ink.dst, ink.tile)
                    }
                    nc.restore()
                }
                if (rec != null) record(s, i, now, rec, Mark.Glyph, a, ink.quads)
                continue
            }
            s.laneCopyRange(l, now, ink.range)
            val textPx = l.t.st.px
            val sign = if (l.spec.speed >= 0) 1 else -1
            drawIntoCanvas { c ->
                val nc = c.nativeCanvas
                ink.glyph.alpha = paintAlpha(a)
                for (copy in ink.range[0]..ink.range[1]) {
                    s.laneCopyGlyphs(l, copy, l.t.g, ink.glyphs)
                    val off = sign * s.laneCopyOff(l, copy).toInt()
                    for (j in ink.glyphs[0] until ink.glyphs[1]) {
                        val g = l.t.g[j]
                        if (g.box.empty) continue
                        val path = text.path(g.face, textPx, g.gid) ?: continue
                        val u = g.ox - off
                        val v = g.oy
                        val ox: Int
                        val oy: Int
                        when (angle) {
                            0 -> {
                                ox = px + u
                                oy = py + v
                            }
                            UP -> {
                                ox = px + v
                                oy = py - u
                            }
                            DIAG -> {
                                ox = px + rnd((u - v).toLong() * R)
                                oy = py + rnd((u + v).toLong() * R)
                            }
                            else -> {
                                ox = px + rnd((u + v).toLong() * R)
                                oy = py + rnd((v - u).toLong() * R)
                            }
                        }
                        if (!seen(angle, ox, oy, g.box, size.width, size.height)) continue
                        nc.save()
                        nc.translate(ox + fx, oy + fy)
                        nc.rotate(turn(angle))
                        nc.drawPath(path, ink.glyph)
                        nc.restore()
                    }
                }
            }
            if (rec != null) record(s, i, now, rec, Mark.Text, a, ink.quads)
        }
    }
}
