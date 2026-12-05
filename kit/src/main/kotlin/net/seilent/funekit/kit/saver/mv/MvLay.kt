package net.seilent.funekit.kit.saver.mv

import net.seilent.funekit.Case
import net.seilent.funekit.Weight
import net.seilent.funekit.fx
import net.seilent.funekit.fxMul
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.gen.TokBoard
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.saver.BITS
import net.seilent.funekit.kit.saver.GlyphRun
import net.seilent.funekit.kit.saver.ONE
import net.seilent.funekit.kit.saver.PARA_MAX
import net.seilent.funekit.kit.saver.SUB
import net.seilent.funekit.kit.saver.SUB_HALF
import net.seilent.funekit.kit.saver.SUB_BITS
import net.seilent.funekit.kit.saver.SaverGlyphs
import net.seilent.funekit.kit.saver.SaverRect
import net.seilent.funekit.kit.saver.SaverStyle
import net.seilent.funekit.kit.saver.SaverWords
import net.seilent.funekit.kit.saver.Utf8Next
import net.seilent.funekit.kit.saver.blankCp
import net.seilent.funekit.kit.saver.bytesOf
import net.seilent.funekit.kit.saver.cjkCp
import net.seilent.funekit.kit.saver.cjkStop
import net.seilent.funekit.kit.saver.fxTextPx
import net.seilent.funekit.kit.saver.fxToPx
import net.seilent.funekit.kit.saver.markCp
import net.seilent.funekit.kit.saver.phraseCp
import net.seilent.funekit.kit.saver.rnd
import net.seilent.funekit.kit.saver.rtl
import net.seilent.funekit.kit.saver.stopCp
import net.seilent.funekit.kit.saver.utf8
import net.seilent.funekit.kit.saver.utf8Next
import kotlin.math.max

private const val SMALL_ROWS = 2
private const val TWO = 2
private const val DOTS = "…"

private val bottomMargin = fx(Tok.saverBottomMargin)
private val chorusU = fx(Tok.mvChorus)
private val lyricU = fx(Tok.mvLyric)
private val subU = fx(Tok.mvSub)
private val bigMaxU = fx(Tok.mvBigMax)
private val stepU = fx(Tok.mvStep)
private val bigBand = fx(Tok.mvBigBand)
private val bigRows = (fx(Tok.mvBigRows) shr BITS).toInt()
private val widen = fx(Tok.mvWiden)
private val bigY = fx(Tok.mvBigY)
private val smallY = fx(Tok.mvSmallY)

class MvFrame(val x: Int, val y: Int, val w: Int, val h: Int, val ppu: Float, val board: TokBoard.Board) {
    private val ppu64 = fx(ppu)
    private val minText = fx(board.minTextPx)

    internal fun px(u: Long): Int = rnd(fxToPx(u, ppu64))

    internal fun textPx(u: Long): Int = fxTextPx(u, ppu64, minText)

    internal fun small(u: Long): Boolean = fxToPx(u, ppu64) > minText
}

internal class MvRow(val b: Int, val run: GlyphRun)

internal class MvGlyph(
    val face: Int,
    val gid: Int,
    val byte: Int,
    val px: Int,
    val ox: Int,
    val oy: Int,
    val box: SaverRect,
    val run: Int,
    val sub: Boolean,
) {
    var at = 0L
}

internal class MvSlot {
    var phrase = -1
    var plan: MvPlan? = null
    val g = ArrayList<MvGlyph>()
    var x = 0
    var y = 0
    var ink = SaverRect.NONE
    var glyphs = SaverRect.NONE
    var px = 0
    var kind = MvKind.Small
    var rows = 0
    var cut = false
    var reveal = 0L
    var widen = false
    var lag = 0L
    var leave = -1L
    var cutE = 0L

    fun clear() {
        phrase = -1
        plan = null
        g.clear()
        x = 0
        y = 0
        ink = SaverRect.NONE
        glyphs = SaverRect.NONE
        px = 0
        kind = MvKind.Small
        rows = 0
        cut = false
        reveal = 0
        widen = false
        lag = 0
        leave = -1
        cutE = 0
    }
}

private fun pitchOf(px: Int): Int = Metrics.ascent(px) + Metrics.descent(px)

private fun style(px: Int): SaverStyle = SaverStyle(Weight.Light, px, 0, false, Case.Mixed)

private fun trimmed(b: ByteArray, b0: Int, b1: Int): IntArray {
    var a = b0
    var z = b1
    while (a < z && (b[a].toInt() and BYTE) <= SPACE) a++
    while (z > a && (b[z - 1].toInt() and BYTE) <= SPACE) z--
    return intArrayOf(a, z)
}

private const val BYTE = 0xFF
private const val SPACE = 0x20

internal fun bidiPieces(b: ByteArray): List<IntArray> {
    val out = ArrayList<IntArray>()
    var start = 0
    val o = Utf8Next(0, 0)
    while (b.size - start > PARA_MAX) {
        var p = start
        var at = 0
        var edge = 0
        var space = 0
        while (at <= PARA_MAX) {
            if (at > 0) edge = at
            if (at > 0 && b[p] == ' '.code.toByte()) space = at
            utf8Next(b, p, o)
            p = o.at
            at = p - start
        }
        val cut = if (space != 0) space else edge
        out += intArrayOf(start, start + cut)
        start += if (space != 0) cut + 1 else cut
    }
    if (out.isEmpty() || start < b.size) out += intArrayOf(start, b.size)
    return out
}

private inline fun partition(n: Int, holds: (Int) -> Boolean): Int {
    var lo = 0
    var hi = n
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (holds(mid)) lo = mid + 1 else hi = mid
    }
    return lo
}

internal fun mvRows(glyphs: SaverGlyphs, st: SaverStyle, s: String, width: Int, out: ArrayList<MvRow>): Boolean {
    out.clear()
    val b = utf8(s)
    val wide = width.toLong() * SUB
    fun row(b0: Int, b1: Int): Boolean {
        val k = trimmed(b, b0, b1)
        out += MvRow(k[0], glyphs.run(st, bytesOf(b, k[0], k[1])))
        return out.last().run.width64 <= wide
    }
    if (b.size <= PARA_MAX) {
        val all = glyphs.run(st, s)
        if (all.width64 <= wide) {
            out += MvRow(0, all)
            return true
        }
        val cut = mvCut(s)
        var fit = row(0, cut)
        fit = row(cut, b.size) && fit
        if (fit) return fit
        out.clear()
    }
    val bidi = rtl(s)
    var fit = true
    val o = Utf8Next(0, 0)
    val any = ArrayList<Int>()
    val edge = ArrayList<Int>()
    for (piece in bidiPieces(b)) {
        val p0 = piece[0]
        val pe = piece[1]
        val all = glyphs.run(st, bytesOf(b, p0, pe))
        val at = all.g.map { (p0 + it.byte) to it.x64 }.sortedWith(compareBy<Pair<Int, Int>>({ it.first }, { it.second }))
        fun xAt(q: Int): Int {
            val i = partition(at.size) { at[it].first < q }
            return if (i == at.size) all.width64 else at[i].second
        }
        fun holds(b0: Int, q: Int): Boolean {
            if (!bidi) return xAt(q) - xAt(b0) <= wide
            val k = trimmed(b, b0, q)
            return glyphs.run(st, bytesOf(b, k[0], k[1])).width64 <= wide
        }
        var b0 = p0
        while (b0 < pe) {
            any.clear()
            edge.clear()
            var prev = 0
            var next = 0
            var prevCjk = false
            var p = b0
            while (p <= pe) {
                val q = p
                if (p == pe) {
                    any += q
                    edge += q
                    break
                }
                utf8Next(b, p, o)
                p = o.at
                val c = o.cp
                val cjk = cjkCp(c)
                if (q > b0 && !blankCp(c) && !markCp(c)) {
                    any += q
                    if (blankCp(prev) || phraseCp(prev) || cjkStop(prev) || stopCp(prev) || cjk != prevCjk) edge += q
                }
                if (q == b0) next = p
                prev = c
                prevCjk = cjk
            }
            val start = b0
            val inAt = partition(any.size) { holds(start, any[it]) }
            var b1 = max(next, b0 + 1)
            if (inAt > 0) {
                b1 = any[inAt - 1]
                val e = partition(edge.size) { edge[it] <= any[inAt - 1] }
                if (e > 0) b1 = edge[e - 1]
            }
            fit = row(b0, b1) && fit
            b0 = b1
            while (b0 < pe && (b[b0].toInt() and BYTE) <= SPACE) b0++
        }
    }
    return fit
}

internal fun mvDots(glyphs: SaverGlyphs, st: SaverStyle, t: String, width: Int): GlyphRun {
    val b = utf8(t)
    val at = ArrayList<Int>()
    val o = Utf8Next(0, 0)
    var p = 0
    while (p < b.size) {
        val q = p
        utf8Next(b, p, o)
        p = o.at
        if (q > 0 && !blankCp(o.cp) && !markCp(o.cp)) at += q
    }
    fun dots(q: Int): String {
        val k = trimmed(b, 0, q)
        return bytesOf(b, k[0], k[1]) + DOTS
    }
    val inAt = partition(at.size) { glyphs.run(st, dots(at[it])).width64 <= width.toLong() * SUB }
    return glyphs.run(st, dots(if (inAt == 0) 0 else at[inAt - 1]))
}

private fun fit(x: Int, lo: Int, hi: Int): Int = if (lo > hi) (lo + hi) / TWO else x.coerceIn(lo, hi)

private fun ofLine(w: SaverWords, k: Int): String = if (k >= 0 && k < w.lines.size) w.lines[k] else ""

internal fun mvLay(f: MvFrame, glyphs: SaverGlyphs, p: MvPlan, w: SaverWords, s: MvSlot, phrase: Int): Boolean {
    s.phrase = phrase
    s.plan = p
    val l = p.lines[phrase]
    val m = f.px(bottomMargin)
    val span = f.h - TWO * m
    val width = f.w - TWO * m
    val kind = l.kind
    var st = style(f.textPx(if (kind == MvKind.Big) chorusU else lyricU))
    val ss = style(f.textPx(subU))
    val main = ofLine(w, l.main)
    val sub = if (l.sub >= 0) ofLine(w, l.sub) else ""
    val sizes = ArrayList<Long>()
    if (kind == MvKind.Big) {
        var z = bigMaxU
        while (z >= chorusU) {
            sizes += z
            z -= stepU
        }
    }
    val big = sizes.size
    var z = lyricU
    while (z > subU) {
        sizes += z
        z -= stepU
    }
    sizes += subU
    z = subU
    while (f.small(z)) {
        z -= stepU
        sizes += z
    }
    val sp = pitchOf(ss.px)
    val room = span - (if (sub.isEmpty()) 0 else sp)
    val rows = ArrayList<MvRow>()
    var cut = false
    val band = rnd(fxMul(bigBand, f.h.toLong() shl BITS)) - (span - room)
    val across = if (kind == MvKind.Small) (width.toLong() * ONE / (ONE + widen)).toInt() else width
    fun layRows(wide: Int) {
        var held = false
        cut = false
        var k = 0
        while (!held && k < sizes.size) {
            st = style(f.textPx(sizes[k]))
            val tall = if (mvRows(glyphs, st, main, wide, rows)) rows.size * pitchOf(st.px) else Int.MAX_VALUE
            held = if (k < big) rows.size <= bigRows && tall <= band else tall <= room
            k++
        }
        val keep = max(1, room / pitchOf(st.px))
        if (!held && rows.size > keep) {
            while (rows.size > keep) rows.removeAt(rows.size - 1)
            val last = rows.removeAt(rows.size - 1)
            rows += MvRow(last.b, mvDots(glyphs, st, bytesOf(utf8(main), last.b, utf8(main).size), wide))
            cut = true
        }
    }
    layRows(across)
    var narrow = true
    if (kind == MvKind.Small && rows.size > SMALL_ROWS && across < width) {
        layRows(width)
        narrow = false
    }
    val pitch = pitchOf(st.px)
    val g = s.g
    g.clear()
    class Laid(val row: MvRow, val st: SaverStyle, val base: Int, val id: Int, val part: Boolean)
    val laid = ArrayList<Laid>()
    val asc = Metrics.ascent(st.px)
    for (r in rows.indices) laid += Laid(rows[r], st, asc + r * pitch, r, false)
    if (sub.isNotEmpty()) laid += Laid(MvRow(0, glyphs.run(ss, sub)), ss, rows.size * pitch + Metrics.ascent(ss.px), rows.size, true)
    var wide = 0
    for (r in laid) wide = max(wide, (r.row.run.width64 + SUB - 1) / SUB)
    for (r in laid) {
        val x0 = (wide - (r.row.run.width64 + SUB - 1) / SUB) / TWO
        for (q in r.row.run.g) {
            val b = glyphs.box(q.face, r.st.px, q.gid) ?: continue
            if (b.empty) continue
            val ox = x0 + ((q.x64 + q.dx64 + SUB_HALF) shr SUB_BITS)
            val oy = r.base + (q.dy64 shr SUB_BITS)
            g += MvGlyph(q.face, q.gid, r.row.b + q.byte, r.st.px, ox, oy, SaverRect(ox + b.x0, oy + b.y0, ox + b.x1, oy + b.y1), r.id, r.part)
        }
    }
    s.px = st.px
    s.kind = kind
    s.rows = rows.size
    s.cut = cut
    if (g.isEmpty()) return false
    val order = g.sortedWith(compareBy<MvGlyph>({ it.run }, { it.ox }))
    g.clear()
    g.addAll(order)
    var ink = g[0].box
    for (q in g) ink = ink.unite(q.box)
    val mainBytes = g.filter { !it.sub }.map { it.byte }.toIntArray()
    val subBytes = g.filter { it.sub }.map { it.byte }.toIntArray()
    val at0 = mvStagger(w, l, kind, l.main, mainBytes, p.dense, p.median)
    val at1 = mvStagger(w, l, l.kind, l.sub, subBytes, p.dense, p.median)
    var k0 = 0
    var k1 = 0
    var last = 0L
    for (q in g) {
        q.at = if (q.sub) at1[k1++] else at0[k0++]
        last = max(last, q.at)
    }
    s.reveal = mvReveal(kind, last)
    val still = kind == MvKind.Small && (s.rows > SMALL_ROWS || !narrow)
    s.widen = kind == MvKind.Small && !still
    val cx = (f.w - ink.x0 - ink.x1) / TWO
    val y0 = rnd(fxMul(if (kind == MvKind.Big) bigY else smallY, f.h.toLong() shl BITS)) - (ink.y0 + ink.y1) / TWO
    s.x = fit(cx, m - ink.x0, f.w - m - ink.x1)
    s.y = fit(y0, m - ink.y0, f.h - m - ink.y1)
    s.ink = SaverRect(ink.x0 + s.x, ink.y0 + s.y, ink.x1 + s.x, ink.y1 + s.y)
    s.glyphs = s.ink
    return true
}
