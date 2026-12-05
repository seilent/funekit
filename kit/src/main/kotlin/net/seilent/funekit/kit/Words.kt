package net.seilent.funekit.kit

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.icu.text.BreakIterator
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.isSpecified
import net.seilent.funekit.Fonts
import net.seilent.funekit.Role
import net.seilent.funekit.gen.FontCover
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.saver.hanCp
import java.text.Bidi
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

class WordRun(val layout: TextLayoutResult, val x: Float, val dx: Float, val dy: Float = 0f)

class Word(
    val text: String,
    val runs: List<WordRun>,
    val width: Float,
    val inkLeft: Float,
    val inkRight: Float,
    val inkTop: Float,
    val inkBottom: Float,
) {
    val inked: Boolean get() = inkRight > inkLeft && inkBottom > inkTop

    companion object {
        val none = Word("", emptyList(), 0f, 0f, 0f, 0f, 0f)
    }
}

private const val HALF = 2f
private const val EDGE_PROBE = "x"
private const val ALM = 0x061C
private const val CGJ = 0x034F
private const val BOM = 0xFEFF
private const val ZWSP = 0x200B
private const val LRM = 0x200E
private const val RLM = 0x200F
private const val LRE = 0x202A
private const val RLO = 0x202E
private const val WJ = 0x2060
private const val INVISIBLE_PLUS = 0x2064
private const val LRI = 0x2066
private const val PDI = 0x2069
private const val VS1 = 0xFE00
private const val VS16 = 0xFE0F
private const val VS17 = 0xE0100
private const val VS256 = 0xE01EF
private const val ARABIC = 0x0600
private const val ARABIC_END = 0x06FF
private const val ARABIC_SUPPLEMENT = 0x0750
private const val ARABIC_SUPPLEMENT_END = 0x077F
private const val ARABIC_EXTENDED = 0x0870
private const val ARABIC_EXTENDED_END = 0x08FF
private const val ARABIC_FORMS_A = 0xFB50
private const val ARABIC_FORMS_A_END = 0xFDFF
private const val ARABIC_FORMS_B = 0xFE70
private const val ARABIC_FORMS_B_END = 0xFEFF
private const val ARABIC_EXTENDED_C = 0x10EFD
private const val ARABIC_EXTENDED_C_END = 0x10EFF

private val shifts = HashMap<List<Any?>, Float>()

private fun glyphPaint(style: TextStyle, fonts: FontFamily.Resolver, d: Density): Paint {
    val face = fonts.resolve(style.fontFamily, style.fontWeight ?: FontWeight.Normal, FontStyle.Normal, FontSynthesis.None).value as Typeface
    val size = with(d) { style.fontSize.toPx() }
    val track = if (style.letterSpacing.isSpecified) with(d) { style.letterSpacing.toPx() } else 0f
    return Paint().also {
        it.isAntiAlias = true
        it.isLinearText = true
        it.isSubpixelText = true
        it.typeface = face
        it.textSize = size
        it.letterSpacing = track / size
    }
}

private fun inkOf(p: Paint, s: String): RectF {
    val path = Path()
    p.getTextPath(s, 0, s.length, 0f, 0f, path)
    return RectF().also { path.computeBounds(it, true) }
}

private fun ltr(t: String): Boolean = !Bidi.requiresBidi(t.toCharArray(), 0, t.length) || Bidi(t, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight()

private fun inkOf(p: Paint, s: String, rtl: Boolean, c: String): RectF {
    if (rtl) return inkOf(p, RLM.toChar() + s)
    if (ltr(s)) return inkOf(p, s)
    val mark = inkOf(p, LRM.toChar() + c).left - inkOf(p, c).left
    return inkOf(p, LRM.toChar() + s).also { it.offset(-mark, 0f) }
}

private class Lead(val c: String, val before: Int)

private fun inked(p: Paint, t: String, start: Int, end: Int, backward: Boolean, before: Int): Lead? {
    var i = if (backward) end else start
    var n = before
    while (if (backward) i > start else i < end) {
        val cp = if (backward) t.codePointBefore(i) else t.codePointAt(i)
        val size = Character.charCount(cp)
        val at = if (backward) i - size else i
        val c = t.substring(at, at + size)
        if (!inkOf(p, c).isEmpty) return Lead(c, n)
        if (!bidiIgnorable(cp)) n++
        i = if (backward) at else at + size
    }
    return null
}

private fun leftInked(p: Paint, t: String, base: Int): Lead? {
    if (base != Bidi.DIRECTION_RIGHT_TO_LEFT && !Bidi.requiresBidi(t.toCharArray(), 0, t.length)) return inked(p, t, 0, t.length, false, 0)
    val bidi = Bidi(t, base)
    val order = Array<Any>(bidi.runCount) { it }
    Bidi.reorderVisually(ByteArray(bidi.runCount) { bidi.getRunLevel(it).toByte() }, 0, order, 0, order.size)
    var before = 0
    for (k in order) {
        val i = k as Int
        val s = bidi.getRunStart(i)
        val e = bidi.getRunLimit(i)
        inked(p, t, s, e, (bidi.getRunLevel(i) and 1) == 1, before)?.let { return it }
        before += tracked(t, s, e)
    }
    return null
}

private val edges = HashMap<Typeface?, Boolean>()

private fun advance(p: Paint, t: String, start: Int, end: Int, rtl: Boolean): Float = p.getRunAdvance(t, start, end, start, end, rtl, end)

private fun spacedAtEnds(p: Paint): Boolean = edges.getOrPut(p.typeface) {
    val probe = Paint(p).also { it.letterSpacing = 1f }
    val flat = Paint(p).also { it.letterSpacing = 0f }
    abs(probe.measureText(EDGE_PROBE) - flat.measureText(EDGE_PROBE)) >= probe.textSize / HALF
}

private fun shiftOf(p: Paint, c: String): Float {
    if (p.letterSpacing == 0f) return 0f
    val key = listOf(p.typeface, p.textSize, p.letterSpacing, c)
    return shifts.getOrPut(key) { inkOf(p, c).left - inkOf(Paint(p).also { it.letterSpacing = 0f }, c).left }
}

fun bidiIgnorable(cp: Int): Boolean = cp == ALM || cp == CGJ || cp == BOM || cp in ZWSP..RLM || cp in LRE..RLO ||
    cp in WJ..INVISIBLE_PLUS || cp in LRI..PDI || cp in VS1..VS16 || cp in VS17..VS256

private fun tracked(t: String, start: Int, end: Int): Int {
    var n = 0
    var i = start
    while (i < end) {
        val cp = t.codePointAt(i)
        if (!bidiIgnorable(cp)) n++
        i += Character.charCount(cp)
    }
    return n
}

private fun joinedArabic(cp: Int): Boolean = cp in ARABIC..ARABIC_END || cp in ARABIC_SUPPLEMENT..ARABIC_SUPPLEMENT_END ||
    cp in ARABIC_EXTENDED..ARABIC_EXTENDED_END || cp in ARABIC_FORMS_A..ARABIC_FORMS_A_END || cp in ARABIC_FORMS_B..ARABIC_FORMS_B_END ||
    cp in ARABIC_EXTENDED_C..ARABIC_EXTENDED_C_END

private fun scriptOf(t: String, start: Int, end: Int): Character.UnicodeScript? {
    var i = start
    while (i < end) {
        val cp = t.codePointAt(i)
        if (joinedArabic(cp)) return Character.UnicodeScript.ARABIC
        val s = Character.UnicodeScript.of(cp)
        if (s != Character.UnicodeScript.INHERITED) return s
        i += Character.charCount(cp)
    }
    return null
}

private class ScriptRun(val start: Int, val end: Int, val script: Character.UnicodeScript?)

private fun scriptRuns(t: String, start: Int, end: Int): List<ScriptRun> {
    val b = clusterBreaks.get().also { it.setText(t.substring(start, end)) }
    val out = ArrayList<ScriptRun>()
    var from = start
    var script: Character.UnicodeScript? = null
    var at = b.first()
    var next = b.next()
    while (next != BreakIterator.DONE) {
        val s = scriptOf(t, start + at, start + next)
        if (s != null) {
            if (script != null && s != script) {
                out += ScriptRun(from, start + at, script)
                from = start + at
            }
            script = s
        }
        at = next
        next = b.next()
    }
    out += ScriptRun(from, end, script)
    return out
}

private val spacedScripts = HashMap<Pair<Typeface?, Character.UnicodeScript?>, Boolean>()

private fun spacedRuns(p: Paint, flat: Paint, track: Float, t: String, start: Int, end: Int, rtl: Boolean): List<ScriptRun> {
    if (track == 0f) return emptyList()
    return scriptRuns(t, start, end).filter { r ->
        tracked(t, r.start, r.end) > 0 && r.script != Character.UnicodeScript.ARABIC && spacedScripts.getOrPut(Pair(p.typeface, r.script)) {
            abs(advance(p, t, r.start, r.end, rtl) - advance(flat, t, r.start, r.end, rtl)) >= abs(track) / HALF
        }
    }
}

private fun reportedTracks(p: Paint, flat: Paint, track: Float, t: String, rtl: Boolean): Int =
    if (track == 0f) 0 else ((advance(p, t, 0, t.length, rtl) - advance(flat, t, 0, t.length, rtl)) / track).roundToInt()

private fun width64Of(p: Paint, flat: Paint, track: Float, t: String, start: Int, end: Int, rtl: Boolean): Float =
    advance(flat, t, start, end, rtl) + spacedRuns(p, flat, track, t, start, end, rtl).sumOf { tracked(t, it.start, it.end) } * track

private fun flatOf(p: Paint): Paint = Paint(p).also { it.letterSpacing = 0f }

private enum class Cjk { None, Han, Noto, Korean, Blank }

private class Piece(val start: Int, val end: Int, val covered: Boolean, val rtl: Boolean, val cjk: Cjk = Cjk.None) {
    val han: Boolean get() = cjk == Cjk.Han
    val blank: Boolean get() = cjk == Cjk.Blank
}

private fun hanOn(p: Paint, minPx: Float): Boolean = p.textSize >= minPx

private fun blankCp(cp: Int): Boolean = when (Character.getType(cp)) {
    Character.CONTROL.toInt(), Character.LINE_SEPARATOR.toInt(), Character.PARAGRAPH_SEPARATOR.toInt() -> true
    else -> false
}

private fun cjkOf(cp: Int, hanOn: Boolean): Cjk = when {
    blankCp(cp) || bidiIgnorable(cp) -> Cjk.Blank
    else -> when (FontCover.face(cp)) {
        FontCover.NOTO -> if (hanOn && hanCp(cp)) Cjk.Han else Cjk.Noto
        FontCover.NANUM -> Cjk.Korean
        else -> Cjk.None
    }
}

private fun cjkIn(t: String): Boolean {
    var i = 0
    while (i < t.length) {
        val cp = t.codePointAt(i)
        val f = FontCover.face(cp)
        if (f == FontCover.NOTO || f == FontCover.NANUM || blankCp(cp)) return true
        i += Character.charCount(cp)
    }
    return false
}

private fun cjkSplit(t: String, pieces: List<Piece>, hanOn: Boolean): List<Piece> = pieces.flatMap { r ->
    val out = ArrayList<Piece>()
    val b = clusterBreaks.get().also { it.setText(t.substring(r.start, r.end)) }
    var at = b.first()
    var next = b.next()
    while (next != BreakIterator.DONE) {
        val k = cjkOf(t.codePointAt(r.start + at), hanOn)
        val last = out.lastOrNull()
        if (last != null && last.cjk == k && k != Cjk.Han) out[out.lastIndex] = Piece(last.start, r.start + next, r.covered, r.rtl, k)
        else out += Piece(r.start + at, r.start + next, r.covered, r.rtl, k)
        at = next
        next = b.next()
    }
    out
}

private fun blankAdvance(t: String, r: Piece, size: Float, track: Float): Float {
    var w = 0f
    var i = r.start
    while (i < r.end) {
        val cp = t.codePointAt(i)
        if (!bidiIgnorable(cp) && FontCover.face(cp) != FontCover.NONE) w += FontCover.controlEm(cp) * size + track
        i += Character.charCount(cp)
    }
    return w
}

private fun hanPaint(p: Paint): Paint = Paint(p).also {
    it.textSize = p.textSize * Tok.fontHanEm
    it.letterSpacing = p.letterSpacing * p.textSize / it.textSize
}

private fun hanRise(p: Paint): Float = Tok.fontHanRise * p.textSize

private fun visual(t: String, runs: List<CoverRun>, base: Int): List<Piece> {
    if (base != Bidi.DIRECTION_RIGHT_TO_LEFT && !Bidi.requiresBidi(t.toCharArray(), 0, t.length)) return runs.map { Piece(it.start, it.end, it.covered, false) }
    val bidi = Bidi(t, base)
    val pieces = ArrayList<Piece>()
    val levels = ArrayList<Byte>()
    for (r in runs) {
        var i = r.start
        while (i < r.end) {
            val level = bidi.getLevelAt(i)
            var j = i + 1
            while (j < r.end && bidi.getLevelAt(j) == level) j++
            pieces += Piece(i, j, r.covered, (level and 1) == 1)
            levels += level.toByte()
            i = j
        }
    }
    val order = Array<Any>(pieces.size) { pieces[it] }
    Bidi.reorderVisually(levels.toByteArray(), 0, order, 0, order.size)
    return order.map { it as Piece }
}

private fun whole(t: String, base: Int): List<Piece> = visual(t, listOf(CoverRun(0, t.length, true)), base)

private class Paints(val paint: Paint, val regular: Paint, style: TextStyle, fonts: FontFamily.Resolver, density: Density) {
    val flat = flatOf(paint)
    val flatRegular = if (regular === paint) flat else flatOf(regular)
    val cjk by lazy { glyphPaint(style.copy(fontFamily = Fonts.cjk), fonts, density) }
    val han by lazy { hanPaint(cjk) }
    val hangul by lazy { glyphPaint(style.copy(fontFamily = Fonts.hangul), fonts, density) }
    val flatCjk by lazy { flatOf(cjk) }
    val flatHan by lazy { flatOf(han) }
    val flatHangul by lazy { flatOf(hangul) }

    fun paintFor(r: Piece): Paint = when (r.cjk) {
        Cjk.Han -> han
        Cjk.Noto -> cjk
        Cjk.Korean -> hangul
        Cjk.None, Cjk.Blank -> if (r.covered) paint else regular
    }

    fun flatFor(r: Piece): Paint = when (r.cjk) {
        Cjk.Han -> flatHan
        Cjk.Noto -> flatCjk
        Cjk.Korean -> flatHangul
        Cjk.None, Cjk.Blank -> if (r.covered) flat else flatRegular
    }
}

private fun widthOf(pieces: List<Piece>, t: String, ps: Paints, track: Float): Float = pieces.fold(0f) { w, r ->
    if (r.blank) return@fold w + blankAdvance(t, r, ps.paint.textSize, track)
    val full = width64Of(ps.paintFor(r), ps.flatFor(r), track, t, r.start, r.end, r.rtl)
    if (!r.han) return@fold w + full
    val adv = advance(ps.flatFor(r), t, r.start, r.end, r.rtl)
    w.roundToInt() + adv.roundToInt() + full - adv
}

private fun shown(t: String, pieces: List<Piece>, ps: Paints, hanMinPx: Float): List<Piece> = if (cjkIn(t)) cjkSplit(t, pieces, hanOn(ps.paint, hanMinPx)) else pieces

fun textWidth(role: Role, style: TextStyle, fonts: FontFamily.Resolver, density: Density, covers: Covers?, hanMinPx: Float, base: Int = Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT): (String) -> Float {
    val paint = glyphPaint(style, fonts, density)
    val track = paint.letterSpacing * paint.textSize
    val cover = if (style.fontWeight == FontWeight.Normal) null else covers?.at(style.fontWeight)
    if (cover == null) {
        val ps = Paints(paint, paint, style, fonts, density)
        return { cased(it, role).let { t -> widthOf(shown(t, whole(t, base), ps, hanMinPx), t, ps, track) } }
    }
    val ps = Paints(paint, glyphPaint(style.copy(fontWeight = FontWeight.Normal), fonts, density), style, fonts, density)
    return { s ->
        val t = cased(s, role)
        widthOf(shown(t, visual(t, cover.runs(t), base), ps, hanMinPx), t, ps, track)
    }
}

fun TextMeasurer.word(
    text: String,
    role: Role,
    style: TextStyle,
    fonts: FontFamily.Resolver,
    density: Density,
    covers: Covers?,
    hanMinPx: Float,
    base: Int = Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT,
): Word {
    val t = cased(text, role)
    if (t.isEmpty()) return Word.none
    val lacked = if (style.fontWeight == FontWeight.Normal) null else covers?.at(style.fontWeight)?.runs(t)?.takeIf { r -> r.any { !it.covered } }
    val fixed = base == Bidi.DIRECTION_LEFT_TO_RIGHT || base == Bidi.DIRECTION_RIGHT_TO_LEFT
    val paint = glyphPaint(style, fonts, density)
    val track = paint.letterSpacing * paint.textSize
    val regularStyle = style.copy(fontWeight = FontWeight.Normal)
    val ps = Paints(paint, if (lacked == null) paint else glyphPaint(regularStyle, fonts, density), style, fonts, density)
    val split = cjkIn(t)
    val levels = if (lacked == null) shown(t, whole(t, base), ps, hanMinPx) else emptyList()
    val one = lacked == null && !split
    val pieces = when {
        lacked != null -> shown(t, visual(t, lacked, base), ps, hanMinPx)
        split -> levels
        else -> listOf(Piece(0, t.length, true, base == Bidi.DIRECTION_RIGHT_TO_LEFT))
    }
    val rise = hanRise(paint)
    val out = ArrayList<WordRun>(pieces.size)
    var pen = 0f
    var ink: RectF? = null
    for ((i, r) in pieces.withIndex()) {
        if (r.blank) {
            pen += blankAdvance(t, r, paint.textSize, track)
            continue
        }
        if (r.han) pen = pen.roundToInt().toFloat()
        val p = ps.paintFor(r)
        val part = t.substring(r.start, r.end)
        val face = when (r.cjk) {
            Cjk.Han -> style.copy(fontFamily = Fonts.cjk, fontSize = style.fontSize * Tok.fontHanEm)
            Cjk.Noto -> style.copy(fontFamily = Fonts.cjk)
            Cjk.Korean -> style.copy(fontFamily = Fonts.hangul)
            Cjk.None, Cjk.Blank -> if (r.covered) style else regularStyle
        }
        val dy = if (r.han) -rise else 0f
        val own = one && !fixed
        val st = if (own) face.copy(textDirection = TextDirection.ContentOrLtr) else face.copy(textDirection = if (r.rtl) TextDirection.Rtl else TextDirection.Ltr)
        val fp = ps.flatFor(r)
        val adv = if (one) levels.fold(0f) { w, q -> w + advance(fp, t, q.start, q.end, q.rtl) } else advance(fp, part, 0, part.length, r.rtl)
        val room = floor(adv + abs(track)).toInt() + 1
        val layout = measure(part, st, softWrap = false, maxLines = 1, constraints = Constraints.fitPrioritizingWidth(minWidth = room, maxWidth = Constraints.Infinity, minHeight = 0, maxHeight = Constraints.Infinity), density = density, fontFamilyResolver = fonts)
        val lead = leftInked(p, part, if (own) base else if (r.rtl) Bidi.DIRECTION_RIGHT_TO_LEFT else Bidi.DIRECTION_LEFT_TO_RIGHT)
        var dx = 0f
        if (lead != null) {
            val b = if (own) inkOf(p, part) else inkOf(p, part, r.rtl, lead.c)
            if (spacedAtEnds(p)) dx = (if (own) inkOf(fp, part) else inkOf(fp, part, r.rtl, lead.c)).left - b.left + lead.before * track
            val at = RectF(pen + b.left + dx, b.top + dy, pen + b.right + dx, b.bottom + dy)
            ink = ink?.also { it.union(at) } ?: at
        }
        out += WordRun(layout, pen, dx - layout.getLineLeft(0), dy)
        if (i < pieces.lastIndex) pen += (if (r.han) adv.roundToInt().toFloat() else adv) + reportedTracks(p, fp, track, part, r.rtl) * track
    }
    val width = widthOf(if (lacked == null) levels else pieces, t, ps, track)
    val b = ink ?: return Word(t, out, width, 0f, width, 0f, 0f)
    return Word(t, out, width, b.left, b.right, b.top, b.bottom)
}

internal fun glyphInks(text: String, role: Role, style: TextStyle, fonts: FontFamily.Resolver, density: Density, hanMinPx: Float): List<RectF> {
    val t = cased(text, role)
    val paint = glyphPaint(style, fonts, density)
    val track = paint.letterSpacing * paint.textSize
    val ps = Paints(paint, paint, style, fonts, density)
    val pieces = shown(t, whole(t, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT), ps, hanMinPx)
    val rise = hanRise(paint)
    val out = ArrayList<RectF>()
    var pen = 0f
    for ((i, r) in pieces.withIndex()) {
        if (r.blank) {
            pen += blankAdvance(t, r, paint.textSize, track)
            continue
        }
        if (r.han) pen = pen.roundToInt().toFloat()
        val p = ps.paintFor(r)
        val part = t.substring(r.start, r.end)
        val n = part.length
        val full = p.getRunAdvance(part, 0, n, 0, n, r.rtl, n)
        val dy = if (r.han) -rise else 0f
        val b = clusterBreaks.get().also { it.setText(part) }
        var at = b.first()
        var next = b.next()
        while (next != BreakIterator.DONE) {
            val c = part.substring(at, next)
            val g = inkOf(p, c)
            if (!g.isEmpty) {
                val x = pen - shiftOf(p, c) + if (r.rtl) full - p.getRunAdvance(part, 0, n, 0, n, true, next) else p.getRunAdvance(part, 0, n, 0, n, false, at)
                out += RectF(x + g.left, g.top + dy, x + g.right, g.bottom + dy)
            }
            at = next
            next = b.next()
        }
        if (i < pieces.lastIndex) {
            val fp = ps.flatFor(r)
            val adv = advance(fp, part, 0, n, r.rtl)
            pen += (if (r.han) adv.roundToInt().toFloat() else adv) + reportedTracks(p, fp, track, part, r.rtl) * track
        }
    }
    return out
}

fun DrawScope.word(w: Word, x: Float, baseline: Float, color: Color, alpha: Float) {
    for (r in w.runs) drawText(r.layout, color, Offset(x + r.x + r.dx, baseline - r.layout.firstBaseline + r.dy), alpha)
}
