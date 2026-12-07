package net.seilent.funekit.screens.saver

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.core.ArtBound
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.art.configFor
import net.seilent.funekit.kit.art.sampleOf
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.mv.MvGround
import net.seilent.funekit.kit.saver.mv.MvLabRows
import net.seilent.funekit.screens.music.MusicSource
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToLong

private const val R_SHIFT = 16
private const val G_SHIFT = 8
private const val BYTE = 0xFF
private const val R_WEIGHT = 2
private const val G_WEIGHT = 5
private const val L_BITS = 3
private const val THIRD = 3.0
private const val TWO = 2.0
private const val UNDECODABLE = "undecodable"
private const val OVER = "over the art bound"
private const val NO_COPY = "no hardware copy"

private val grid = Tok.mvGrid.toInt()

private data class GroundAsk(val ahead: Boolean, val due: Boolean, val shown: Boolean, val track: Long, val ref: ArtRef?, val pending: Boolean, val retry: Int)

private class GroundHeld {
    var key = 0L
    var set = false
    var ground: MvGround? = null
    var failed = 0L

    fun put(k: Long, g: MvGround?) {
        key = k
        ground = g
        set = true
    }

    fun clear() {
        ground = null
        set = false
    }
}

private class GroundRead(val ground: MvGround?, val why: String?)

private suspend fun groundOf(bytes: ByteArray, side: Int, frameW: Int): GroundRead {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val iw = bounds.outWidth
    val ih = bounds.outHeight
    if (min(iw, ih) <= 0 || side <= 0) return GroundRead(null, UNDECODABLE)
    if (ArtBound.refused(iw, ih, bounds.outMimeType, bytes)) return GroundRead(null, OVER)
    val c = min(iw, ih)
    val x0 = (iw / TWO - c / TWO).roundToLong().coerceIn(0L, (iw - c).toLong()).toInt()
    val y0 = (ih / THIRD - c / TWO).roundToLong().coerceIn(0L, (ih - c).toLong()).toInt()
    @Suppress("DEPRECATION")
    val region = BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
    val opts = BitmapFactory.Options().apply { inSampleSize = sampleOf(c, c, side) }
    val src = try {
        region.decodeRegion(Rect(x0, y0, x0 + c, y0 + c), opts)
    } finally {
        region.recycle()
    } ?: return GroundRead(null, UNDECODABLE)
    var soft: Bitmap? = null
    try {
        currentCoroutineContext().ensureActive()
        val s = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        soft = s
        Canvas(s).drawBitmap(src, Rect(0, 0, src.width, src.height), Rect(0, 0, side, side), Paint(Paint.FILTER_BITMAP_FLAG))
        src.recycle()
        currentCoroutineContext().ensureActive()
        val map = IntArray(grid * grid)
        val luma = IntArray(side)
        val row = IntArray(side)
        val rows = MvLabRows(side, side, frameW)
        var cell = -1
        for (y in 0 until side) {
            val r = y / rows.cell
            if (r != cell) {
                cell = r
                currentCoroutineContext().ensureActive()
            }
            s.getPixels(row, 0, side, 0, y, side, 1)
            rows.row(row, y)
            val mr = y * grid / side
            for (x in 0 until side) {
                val p = row[x]
                val l = ((p shr R_SHIFT and BYTE) * R_WEIGHT + (p shr G_SHIFT and BYTE) * G_WEIGHT + (p and BYTE)) shr L_BITS
                map[mr * grid + x * grid / side] += (if (x > 0) abs(l - luma[x - 1]) else 0) + (if (y > 0) abs(l - luma[x]) else 0)
                luma[x] = l
            }
        }
        val lab = rows.lab()
        currentCoroutineContext().ensureActive()
        val cfg = configFor(Build.VERSION.SDK_INT, true)
        if (cfg == Bitmap.Config.ARGB_8888) {
            soft = null
            return GroundRead(MvGround(s, map, lab), null)
        }
        val hard = s.copy(cfg, false) ?: return GroundRead(null, NO_COPY)
        return GroundRead(MvGround(hard, map, lab), null)
    } finally {
        if (!src.isRecycled) src.recycle()
        soft?.recycle()
    }
}

private suspend fun readGround(src: MusicSource, ref: ArtRef, side: Int, frameW: Int): GroundRead {
    val bytes = src.viewed { it.art(ref, side) }
    if (bytes == null || bytes.isEmpty()) return GroundRead(null, null)
    return groundOf(bytes, side, frameW)
}

@Composable
internal fun SaverMvGroundFeed(
    e: SaverScenes,
    frameW: Int,
    side: Int,
    src: MusicSource?,
    ahead: () -> Boolean,
    due: () -> Boolean,
    shown: () -> Boolean,
    track: () -> Long?,
    ref: () -> ArtRef?,
    pending: () -> Boolean,
    starts: () -> Int,
    log: (String) -> Unit,
) {
    val held = remember(e, side, frameW) { GroundHeld() }
    var retry by remember(e, side, frameW) { mutableIntStateOf(0) }
    LaunchedEffect(e, side, frameW) {
        var seen = starts()
        snapshotFlow { starts() }.collect { n ->
            if (n == seen) return@collect
            seen = n
            val f = held.failed
            held.failed = 0L
            if (f != 0L && !held.set && f == (track() ?: 0L)) retry++
        }
    }
    LaunchedEffect(e, side, frameW, src) {
        e.mvGround(false, 0L, false, 0L, null)
        snapshotFlow { GroundAsk(ahead(), due(), shown(), track() ?: 0L, ref(), pending(), retry) }.collectLatest { a ->
            fun push(on: Boolean) {
                e.mvGround(on, a.track, held.set, held.key, held.ground)
            }
            val asked = src != null && (a.ahead || (a.due && a.shown))
            if (!a.ahead && !a.shown) held.failed = 0L
            if (!asked) {
                if (!(a.pending && held.set && held.key == a.track)) held.clear()
                push(false)
                return@collectLatest
            }
            if (held.set && held.key != a.track) held.clear()
            if (!held.set && a.track == 0L) held.put(0L, null)
            push(true)
            if (held.set || held.failed == a.track) return@collectLatest
            val s = src ?: return@collectLatest
            val r = a.ref
            if (r == null) {
                held.put(a.track, null)
                push(true)
                return@collectLatest
            }
            val at = SystemClock.elapsedRealtime()
            val read = try {
                withContext(Dispatchers.IO) { readGround(s, r, side, frameW) }
            } catch (x: CancellationException) {
                throw x
            } catch (x: Exception) {
                GroundRead(null, x.toString())
            }
            val why = read.why
            if (why != null) {
                log("saver mv ground ${a.track} not built: $why")
                held.failed = a.track
            } else {
                read.ground?.let { log("saver mv ground ${a.track} ${it.bitmap.width}x${it.bitmap.height} built in ${SystemClock.elapsedRealtime() - at} ms") }
            }
            held.put(a.track, read.ground)
            push(true)
        }
    }
}
