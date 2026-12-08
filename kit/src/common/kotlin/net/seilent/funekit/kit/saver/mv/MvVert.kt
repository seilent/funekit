package net.seilent.funekit.kit.saver.mv

import net.seilent.funekit.CharDir
import net.seilent.funekit.Kit
import net.seilent.funekit.core.charCount
import net.seilent.funekit.core.codeAt
import net.seilent.funekit.gen.Vert
import net.seilent.funekit.kit.bidiIgnorable
import net.seilent.funekit.kit.saver.SUB
import net.seilent.funekit.kit.saver.SUB_BITS
import net.seilent.funekit.kit.saver.SUB_HALF
import net.seilent.funekit.kit.saver.SaverGlyphs
import net.seilent.funekit.kit.saver.SaverRect
import net.seilent.funekit.kit.saver.SaverStyle
import kotlin.math.max

private const val TWO = 2
private const val FAR_BIT = 40
private const val JAMO = 0x1100
private const val JAMO_END = 0x11FF
private const val COMPAT_JAMO = 0x3130
private const val COMPAT_JAMO_END = 0x318F
private const val HANGUL = 0xAC00
private const val HANGUL_END = 0xD7AF

internal class MvVG(val face: Int, val angle: Int, val gid: Int, val byte: Int, val col: Int, val x64: Int, val y64: Int, val box: SaverRect)

internal class MvCol(val x64: Int, val b: Int, val e: Int, val len64: Int)

internal class SaverVertical(val st: SaverStyle, val g: List<MvVG>, val cols: List<MvCol>, val width64: Int, val height64: Int, val fits: Boolean)

internal fun mvVerticalText(s: String): Boolean {
    var cjk = false
    var rtl = false
    var i = 0
    while (i < s.length) {
        val c = s.codeAt(i)
        if (c in JAMO..JAMO_END || c in COMPAT_JAMO..COMPAT_JAMO_END || c in HANGUL..HANGUL_END) return false
        val k = Vert.script(c)
        cjk = cjk || k == Vert.HAN || k == Vert.HIRA || k == Vert.KATA
        val d = Kit.host.text.direction(c)
        if ((d == CharDir.RIGHT_TO_LEFT || d == CharDir.RIGHT_TO_LEFT_ARABIC) && !bidiIgnorable(c)) rtl = true
        i += charCount(c)
    }
    return cjk && !rtl
}

private fun phrase(a: Int, b: Int): Boolean = a != Vert.OTHER && b != Vert.OTHER && a != b && b != Vert.HIRA

internal fun mvVertical(glyphs: SaverGlyphs, st: SaverStyle, s: String, max64: Int, pitch64: Int): SaverVertical {
    val u = glyphs.units(st, s)
    val units = u.units
    val em = st.px * SUB
    fun span(a0: Int, b0: Int): Long {
        var a = a0
        var b = b0
        while (a < b && units[a].blank) a++
        while (b > a && units[b - 1].blank) b--
        var t = 0L
        for (k in a until b) t += units[k].len + (if (k > a) st.track64 else 0)
        return t
    }
    var cut = units.size
    if (max64 > 0 && span(0, units.size) > max64) {
        var best = Long.MAX_VALUE
        for (k in 1 until units.size) {
            val a = units[k - 1]
            val b = units[k]
            if ((!b.blank && Vert.sticks(b.c0)) || (!a.blank && Vert.opens(a.c1))) continue
            val l1 = span(0, k)
            val l2 = span(k, units.size)
            val most = max(l1, l2)
            if (l1 == 0L || l2 == 0L) continue
            val kind = if (a.blank || b.blank || Vert.closes(a.c1) || Vert.opens(b.c0)) 0 else if (phrase(a.s1, b.s0)) 1 else TWO
            val cost = most + kind.toLong() * TWO * em + (if (most > max64) 1L shl FAR_BIT else 0L)
            if (cost < best) {
                best = cost
                cut = k
            }
        }
    }
    val ncol = if (units.isEmpty()) 0 else if (cut < units.size) TWO else 1
    val width64 = if (ncol > 0) em + (ncol - 1) * pitch64 else 0
    val cols = ArrayList<MvCol>(ncol)
    val col = IntArray(u.g.size)
    val dx = IntArray(u.g.size)
    val dy = IntArray(u.g.size)
    var height64 = 0
    for (c in 0 until ncol) {
        var a = if (c > 0) cut else 0
        var b = if (c > 0) units.size else cut
        while (a < b && units[a].blank) a++
        while (b > a && units[b - 1].blank) b--
        val x64 = width64 - em / TWO - c * pitch64
        var pen = 0
        for (k in a until b) {
            if (k > a) pen += st.track64
            for (q in units[k].g0 until units[k].g1) {
                col[q] = c
                dx[q] = x64
                dy[q] = pen
            }
            pen += units[k].len
        }
        cols += MvCol(x64, if (a < b) units[a].b else 0, if (a < b) units[b - 1].e else 0, pen)
        height64 = max(height64, pen)
    }
    val g = ArrayList<MvVG>(u.g.size)
    for ((q, o) in u.g.withIndex()) {
        val x64 = o.x64 + dx[q]
        val y64 = o.y64 + dy[q]
        val b = glyphs.box(o.face, st.px, o.gid)
        val x = (x64 + SUB_HALF) shr SUB_BITS
        val y = (y64 + SUB_HALF) shr SUB_BITS
        val box = if (b == null || b.empty) SaverRect.NONE
        else if (o.angle != 0) SaverRect(x - b.y1, y + b.x0, x - b.y0, y + b.x1)
        else SaverRect(x + b.x0, y + b.y0, x + b.x1, y + b.y1)
        g += MvVG(o.face, o.angle, o.gid, o.byte, col[q], x64, y64, box)
    }
    return SaverVertical(st, g, cols, width64, height64, max64 <= 0 || height64 <= max64)
}
