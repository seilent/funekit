package net.seilent.funekit.screens.saver

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import net.seilent.funekit.Kit
import net.seilent.funekit.Scale
import net.seilent.funekit.screens.music.nowplaying.CoverBlur
import net.seilent.funekit.screens.music.nowplaying.NpPicture
import net.seilent.funekit.screens.music.nowplaying.npSource
import kotlin.coroutines.CoroutineContext

private const val OPAQUE = 0xFF000000.toInt()

internal fun saverFrame(p: NpPicture, w: Int, h: Int, s: Scale): NpPicture? {
    val (at, size) = npSource(p, w, h) ?: return null
    val px = IntArray(size.width * size.height)
    p.image.readPixels(px, at.x, at.y, size.width, size.height)
    val g = CoverBlur.cover(px, size.width, size.height, w, h, s) ?: return null
    for (i in g.px.indices) g.px[i] = g.px[i] or OPAQUE
    val raster = Kit.host.raster
    return NpPicture(raster.compose(raster.fromArgb(g.px, g.w, g.h)), whole = true)
}

internal class SaverFrames(private val onMade: () -> Unit, private val build: (NpPicture, Int, Int, Scale) -> NpPicture? = ::saverFrame) : SynchronizedObject() {
    private data class Key(val photo: NpPicture, val w: Int, val h: Int, val ppu: Float)

    private val job = SupervisorJob()
    private var asked: Key? = null
    private var held: Key? = null
    private var made: NpPicture? = null

    var asks = 0
        private set

    fun of(photo: NpPicture?): NpPicture? = synchronized(this) { made?.takeIf { photo != null && held?.photo == photo } }

    fun tick(photo: NpPicture?, w: Int, h: Int, ask: Boolean, s: Scale, work: CoroutineContext) {
        val want = photo?.let { Key(it, w, h, s.stdPpu) }
        val k = synchronized(this) {
            if (asked != null && asked != want) {
                asked = null
                job.cancelChildren()
            }
            if (held != want) {
                held = null
                made = null
            }
            if (want == null || held != null || asked == want || !ask) return
            asked = want
            asks++
            want
        }
        CoroutineScope(work + job).launch {
            val f = build(k.photo, k.w, k.h, s)
            val kept = synchronized(this@SaverFrames) {
                (asked == k).also {
                    if (it) {
                        asked = null
                        held = k
                        made = f
                    }
                }
            }
            if (kept) onMade()
        }
    }

    fun drop() {
        synchronized(this) {
            asked = null
            held = null
            made = null
        }
        job.cancelChildren()
    }
}
