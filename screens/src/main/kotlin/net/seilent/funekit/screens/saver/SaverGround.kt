package net.seilent.funekit.screens.saver

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.screens.music.nowplaying.NpBackdrop
import net.seilent.funekit.screens.music.nowplaying.NpLayerTo
import net.seilent.funekit.screens.music.nowplaying.NpPicture
import net.seilent.funekit.screens.music.nowplaying.npLayer
import net.seilent.funekit.screens.music.nowplaying.npShade
import net.seilent.funekit.screens.music.nowplaying.npSource
import kotlin.math.roundToInt

private class SaverSource {
    private var pic: NpPicture? = null
    private var w = 0
    private var h = 0
    private var src: Pair<IntOffset, IntSize>? = null

    fun of(p: NpPicture, w: Int, h: Int): Pair<IntOffset, IntSize>? {
        if (p !== pic || w != this.w || h != this.h) {
            pic = p
            this.w = w
            this.h = h
            src = npSource(p, w, h)
        }
        return src
    }

    fun drop() {
        pic = null
        src = null
    }
}

internal class SaverGround : NpLayerTo {
    private val sources = arrayOf(SaverSource(), SaverSource())
    private var scope: DrawScope? = null
    private var n = 0

    override fun layer(p: NpPicture, alpha: Float) {
        val d = scope ?: return
        val src = sources[n].of(p, d.size.width.roundToInt(), d.size.height.roundToInt())
        n++
        if (src != null) d.npLayer(p.image, src, alpha)
    }

    fun drop() {
        for (s in sources) s.drop()
    }

    fun DrawScope.ground(backdrop: NpBackdrop, now: Long, black: Boolean = false) {
        drawRect(if (black && backdrop.shown == null && !backdrop.fading(now)) Ink.black else Ink.bg)
        n = 0
        scope = this
        backdrop.each(now, this@SaverGround)
        scope = null
        if (n > 0) drawRect(npShade)
    }
}
