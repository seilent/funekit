package net.seilent.funekit.kit.saver

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.icu.lang.UCharacter
import android.icu.lang.UCharacterEnums.ECharacterDirection
import android.icu.text.BreakIterator
import android.util.LongSparseArray
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import net.seilent.funekit.Case
import net.seilent.funekit.Fonts
import net.seilent.funekit.Weight
import net.seilent.funekit.gen.FontCover
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.cased
import java.text.Bidi
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

data class SaverStyle(val weight: Weight, val px: Int, val track64: Int, val saver: Boolean, val case: Case = Case.Upper, val serif: Boolean = false)

class RunGlyph(val face: Int, val gid: Int, val x64: Int, val dx64: Int, val dy64: Int, val byte: Int)

class GlyphRun(val g: List<RunGlyph>, val width64: Int)

class SaverRaster(val bitmap: Bitmap, val x: Int, val y: Int)

open class SaverLayout internal constructor(val text: String)

interface SaverGlyphs {
    fun run(st: SaverStyle, s: String): GlyphRun

    fun layout(st: SaverStyle, s: String): SaverLayout = SaverLayout(s)

    fun run(st: SaverStyle, l: SaverLayout, b0: Int, b1: Int): GlyphRun {
        val b = utf8(l.text)
        val e = minOf(b1, b.size)
        if (e <= b0) return GlyphRun(emptyList(), 0)
        val r = run(st, bytesOf(b, b0, e))
        return GlyphRun(r.g.map { RunGlyph(it.face, it.gid, it.x64, it.dx64, it.dy64, it.byte + b0) }, r.width64)
    }

    fun width64(st: SaverStyle, s: String): Int

    fun box(face: Int, px: Int, gid: Int): SaverRect?

    fun hbox(face: Int, px: Int, gid: Int): IntArray?

    fun vbox(face: Int, px: Int, gid: Int): IntArray?

    fun raster(face: Int, px: Int, gid: Int, angle: Int, qx: Int, qy: Int): SaverRaster? = null

    fun rasterOnce(face: Int, px: Int, gid: Int): SaverRaster? = null

    fun keep(face: Int, px: Int, gid: Int) {}

    fun sweep() {}

    fun drop() {}
}

private const val HAN = 4
private const val OTHER = 5
private const val HALF_KANA = 6
private const val HANGUL = 7
private const val HAN_PLAIN = 8
private const val OTHER_PLAIN = 9
private const val HANGUL_PLAIN = 10
private const val SERIF = 11
private const val FACE_BITS = 40
private const val PX_BITS = 24
private const val GID_MASK = (1L shl PX_BITS) - 1
private const val ANGLE_BITS = 44
private const val QX_BITS = 47
private const val QY_BITS = 49
private const val FULL_TURN = 360
private const val BASE_MASK = (1L shl ANGLE_BITS) - 1
private const val ARABIC = 0x0600
private const val ARABIC_END = 0x06FF
private const val ARABIC_SUP = 0x0750
private const val ARABIC_SUP_END = 0x077F
private const val ARABIC_EXT = 0x0870
private const val ARABIC_EXT_END = 0x08FF
private const val ARABIC_FORMS_A = 0xFB50
private const val ARABIC_FORMS_A_END = 0xFDFF
private const val ARABIC_FORMS_B = 0xFE70
private const val ARABIC_FORMS_B_END = 0xFEFF
private const val ARABIC_SYMBOLS = 0x10EFD
private const val ARABIC_SYMBOLS_END = 0x10EFF

private fun px64(v: Int): Int = ((v + SUB_HALF) shr SUB_BITS) * SUB

private class Face(val type: Lazy<Typeface>, val em: Float, val rise: Float)

private class Ink(val box: SaverRect, val h: IntArray?, val v: IntArray?)

private fun joinCp(c: Int): Boolean =
    c in ARABIC..ARABIC_END || c in ARABIC_SUP..ARABIC_SUP_END || c in ARABIC_EXT..ARABIC_EXT_END ||
        c in ARABIC_FORMS_A..ARABIC_FORMS_A_END || c in ARABIC_FORMS_B..ARABIC_FORMS_B_END || c in ARABIC_SYMBOLS..ARABIC_SYMBOLS_END

private fun tailDir(d: Int): Boolean =
    d == ECharacterDirection.WHITE_SPACE_NEUTRAL || d == ECharacterDirection.BOUNDARY_NEUTRAL ||
        d == ECharacterDirection.FIRST_STRONG_ISOLATE.toInt() || d == ECharacterDirection.LEFT_TO_RIGHT_ISOLATE.toInt() ||
        d == ECharacterDirection.RIGHT_TO_LEFT_ISOLATE.toInt() || d == ECharacterDirection.POP_DIRECTIONAL_ISOLATE.toInt()

private fun sepDir(d: Int): Boolean = d == ECharacterDirection.SEGMENT_SEPARATOR || d == ECharacterDirection.BLOCK_SEPARATOR

private fun rtlDir(d: Int): Boolean =
    d == ECharacterDirection.RIGHT_TO_LEFT || d == ECharacterDirection.RIGHT_TO_LEFT_ARABIC || d == ECharacterDirection.ARABIC_NUMBER ||
        d == ECharacterDirection.RIGHT_TO_LEFT_EMBEDDING || d == ECharacterDirection.RIGHT_TO_LEFT_OVERRIDE ||
        d == ECharacterDirection.RIGHT_TO_LEFT_ISOLATE.toInt()

private fun plainLtr(s: String): Boolean {
    var i = 0
    while (i < s.length) {
        val c = s.codePointAt(i)
        if (rtlDir(UCharacter.getDirection(c))) return false
        i += Character.charCount(c)
    }
    return true
}

private class Shaped(
    text: String,
    val t: String,
    val starts: IntArray,
    val bytes: IntArray,
    val face: IntArray,
    val adv: FloatArray,
    val level: ByteArray,
    val join: BooleanArray,
    val tail: BooleanArray,
    val sep: BooleanArray,
    val base: Byte,
) : SaverLayout(text) {
    fun end(k: Int): Int = if (k + 1 < starts.size) starts[k + 1] else t.length
}

class SaverText(fonts: FontFamily.Resolver, private val hanMinPx: Float) : SaverGlyphs {
    private val lock = Any()
    private val cjk = lazy { fonts.resolve(Fonts.cjk, FontWeight.Normal, FontStyle.Normal, FontSynthesis.None).value as Typeface }
    private val hangul = lazy { fonts.resolve(Fonts.hangul, FontWeight.Normal, FontStyle.Normal, FontSynthesis.None).value as Typeface }
    private val serif = lazy { fonts.resolve(Fonts.serif, FontWeight.Normal, FontStyle.Normal, FontSynthesis.None).value as Typeface }
    private val faces = Weight.entries.map {
        Face(lazyOf(fonts.resolve(Fonts.selawik, Fonts.weight(it), FontStyle.Normal, FontSynthesis.None).value as Typeface), 1f, 0f)
    } + listOf(
        Face(cjk, Tok.fontHanEm * Tok.saverCjkEm, Tok.fontHanRise * Tok.saverCjkEm + Tok.saverCjkRise),
        Face(cjk, Tok.saverCjkEm, Tok.saverCjkRise),
        Face(cjk, Tok.saverCjkEm, Tok.saverHalfRise),
        Face(hangul, Tok.saverHangulEm, Tok.saverHangulRise),
        Face(cjk, Tok.fontHanEm, Tok.fontHanRise),
        Face(cjk, 1f, 0f),
        Face(hangul, 1f, 0f),
        Face(serif, 1f, 0f),
    )
    private val paints = HashMap<Long, Paint>()
    private val widths = HashMap<Long, Float>()
    private val ids = HashMap<String, Int>()
    private val texts = ArrayList<String>()
    private val inks = HashMap<Long, Ink>()
    private val paths = LongSparseArray<Path>()
    private val rasters = LongSparseArray<SaverRaster>()
    private val kept = HashSet<Long>()
    private val drawn = Any()
    private val bounds = RectF()

    private fun key(face: Int, px: Int, gid: Int): Long = (face.toLong() shl FACE_BITS) or (px.toLong() shl PX_BITS) or gid.toLong()

    private fun paint(face: Int, px: Int): Paint = paints.getOrPut(key(face, px, 0)) {
        val f = faces[face]
        Paint().also {
            it.isAntiAlias = true
            it.isLinearText = true
            it.isSubpixelText = true
            it.typeface = f.type.value
            it.textSize = px * f.em
        }
    }

    private fun faceOf(st: SaverStyle, c: Int): Int = if (st.serif && FontCover.serif(c)) SERIF else when (FontCover.face(c)) {
        FontCover.NOTO -> when {
            st.px < hanMinPx -> OTHER_PLAIN
            st.saver -> when {
                hanCp(c) -> HAN
                halfKanaCp(c) -> HALF_KANA
                cjkCp(c) -> OTHER
                else -> OTHER_PLAIN
            }
            hanCp(c) -> HAN_PLAIN
            else -> OTHER_PLAIN
        }
        FontCover.NANUM -> if (st.px >= hanMinPx && st.saver && hangulCp(c)) HANGUL else HANGUL_PLAIN
        else -> st.weight.ordinal
    }

    private fun shape(st: SaverStyle, s: String): Shaped {
        val up = cased(s, st.case)
        val bidi = if (plainLtr(up)) null else Bidi(up, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT)
        val lv = bidi?.let { b -> ByteArray(up.length) { b.getLevelAt(it).toByte() } } ?: ByteArray(up.length)
        val t = if (bidi == null) up else buildString(up.length) {
            var i = 0
            while (i < up.length) {
                val c = up.codePointAt(i)
                appendCodePoint(if (lv[i].toInt() and 1 == 1) UCharacter.getMirror(c) else c)
                i += Character.charCount(c)
            }
        }
        val bi = BreakIterator.getCharacterInstance()
        bi.setText(up)
        val at = ArrayList<Int>()
        var b = bi.first()
        while (b != BreakIterator.DONE && b < up.length) {
            at += b
            b = bi.next()
        }
        val n = at.size
        val starts = at.toIntArray()
        val bytes = IntArray(n + 1)
        for (k in 0 until n) bytes[k + 1] = bytes[k] + utf8(up.substring(starts[k], if (k + 1 < n) starts[k + 1] else up.length)).size
        val face = IntArray(n) { k -> faceOf(st, t.codePointAt(starts[k])) }
        val level = ByteArray(n) { k -> lv[starts[k]] }
        val dir = IntArray(n) { k -> UCharacter.getDirection(up.codePointAt(starts[k])) }
        val adv = FloatArray(n)
        var k = 0
        while (k < n) {
            var e = k + 1
            while (e < n && face[e] == face[k] && level[e] == level[k]) e++
            val a = starts[k]
            val z = if (e < n) starts[e] else t.length
            val p = paint(face[k], st.px)
            val rtl = level[k].toInt() and 1 == 1
            var x = 0f
            for (j in k until e) {
                val to = p.getRunAdvance(t, a, z, a, z, rtl, if (j + 1 < n) starts[j + 1] else t.length)
                adv[j] = to - x
                x = to
            }
            k = e
        }
        return Shaped(
            s, t, starts, bytes, face, adv, level, BooleanArray(n) { joinCp(up.codePointAt(starts[it])) },
            BooleanArray(n) { tailDir(dir[it]) }, BooleanArray(n) { sepDir(dir[it]) }, bidi?.baseLevel?.toByte() ?: 0.toByte(),
        )
    }

    private fun scaled(face: Int): Boolean = faces[face].em != 1f

    private fun adv64(face: Int, adv: Float): Int = if (scaled(face)) px64((adv * SUB).roundToInt()) else (adv * SUB).toInt()

    override fun layout(st: SaverStyle, s: String): SaverLayout = synchronized(lock) { shape(st, s) }

    override fun run(st: SaverStyle, s: String): GlyphRun = synchronized(lock) {
        val sh = shape(st, s)
        place(st, sh, 0, sh.bytes[sh.starts.size])
    }

    override fun run(st: SaverStyle, l: SaverLayout, b0: Int, b1: Int): GlyphRun = synchronized(lock) {
        val sh = l as Shaped
        place(st, sh, b0, b1)
    }

    private fun gid(text: String): Int = ids.getOrPut(text) { texts.size.also { texts += text } }

    private fun place(st: SaverStyle, sh: Shaped, b0: Int, b1: Int): GlyphRun {
        val t = sh.t
        var k0 = 0
        while (k0 < sh.starts.size && sh.bytes[k0] < b0) k0++
        var k1 = k0
        while (k1 < sh.starts.size && sh.bytes[k1] < b1) k1++
        val lv = sh.level.copyOfRange(k0, k1)
        var tail = true
        for (k in k1 - 1 downTo k0) {
            if (sh.sep[k]) {
                lv[k - k0] = sh.base
                tail = true
            } else if (tail && sh.tail[k]) {
                lv[k - k0] = sh.base
            } else {
                tail = false
            }
        }
        val first = ArrayList<Int>()
        val last = ArrayList<Int>()
        var k = k0
        while (k < k1) {
            var e = k + 1
            if (sh.join[k]) while (e < k1 && sh.join[e] && sh.level[e] == sh.level[k] && sh.face[e] == sh.face[k]) e++
            first += k
            last += e
            k = e
        }
        if (first.isEmpty()) return GlyphRun(emptyList(), 0)
        val levels = ByteArray(first.size) { lv[first[it] - k0] }
        val order = Array(levels.size) { it }
        Bidi.reorderVisually(levels, 0, order, 0, order.size)
        val out = ArrayList<RunGlyph>(order.size)
        var pen = 0
        var track = 0
        var x = 0
        var w = 0
        for (j in order.indices) {
            val a = first[order[j]]
            val z = last[order[j]]
            val f = sh.face[a]
            val text = t.substring(sh.starts[a], sh.end(z - 1))
            val gid = gid(text)
            if (j > 0) track += st.track64
            w = if (sh.join[a]) adv64(f, joined(f, st.px, gid, text, sh.level[a].toInt() and 1 == 1)) else adv64(f, sh.adv[a])
            if (scaled(f)) pen = px64(pen + track) - track
            x = pen + track
            out += RunGlyph(f, gid, x, 0, 0, sh.bytes[a])
            pen += w
        }
        return GlyphRun(out, x + w)
    }

    private fun joined(face: Int, px: Int, gid: Int, text: String, rtl: Boolean): Float =
        widths.getOrPut(key(face, px, gid)) { paint(face, px).getRunAdvance(text, 0, text.length, 0, text.length, rtl, text.length) }

    override fun width64(st: SaverStyle, s: String): Int = synchronized(lock) {
        val sh = shape(st, s)
        var pen = 0
        for (j in sh.face.indices) {
            if (scaled(sh.face[j])) pen = px64(pen)
            pen += adv64(sh.face[j], sh.adv[j]) + st.track64
        }
        pen
    }

    private fun rasterKey(face: Int, px: Int, gid: Int, angle: Int, qx: Int, qy: Int): Long =
        key(face, px, gid) or ((wrap(angle, FULL_TURN) / DIAG).toLong() shl ANGLE_BITS) or (qx.toLong() shl QX_BITS) or (qy.toLong() shl QY_BITS)

    private fun pathOf(face: Int, px: Int, gid: Int): Path? {
        val k = key(face, px, gid)
        synchronized(drawn) { paths[k] }?.let { return it }
        ink(face, px, gid)
        return synchronized(drawn) { paths[k] }
    }

    override fun raster(face: Int, px: Int, gid: Int, angle: Int, qx: Int, qy: Int): SaverRaster? {
        val k = rasterKey(face, px, gid, angle, qx, qy)
        synchronized(drawn) { rasters[k] }?.let { return it }
        val r = draw(face, px, gid, angle, qx, qy) ?: return null
        synchronized(drawn) { rasters.put(k, r) }
        return r
    }

    override fun rasterOnce(face: Int, px: Int, gid: Int): SaverRaster? = draw(face, px, gid, 0, 0, 0)

    private fun draw(face: Int, px: Int, gid: Int, angle: Int, qx: Int, qy: Int): SaverRaster? {
        val path = pathOf(face, px, gid) ?: return null
        val m = Matrix()
        m.setRotate(turn(angle))
        m.postTranslate(qx / PHASES.toFloat(), qy / PHASES.toFloat())
        val p = Path()
        path.transform(m, p)
        val b = RectF()
        p.computeBounds(b, true)
        if (b.width() <= 0f || b.height() <= 0f) return null
        val x = floor(b.left).toInt()
        val y = floor(b.top).toInt()
        val bits = Bitmap.createBitmap(ceil(b.right).toInt() - x, ceil(b.bottom).toInt() - y, Bitmap.Config.ALPHA_8)
        val c = Canvas(bits)
        c.translate(-x.toFloat(), -y.toFloat())
        c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG))
        return SaverRaster(bits, x, y)
    }

    internal fun hasRaster(face: Int, px: Int, gid: Int, angle: Int, qx: Int, qy: Int): Boolean =
        synchronized(drawn) { rasters[rasterKey(face, px, gid, angle, qx, qy)] != null }

    internal fun rasterCount(): Int = synchronized(drawn) { rasters.size() }

    override fun keep(face: Int, px: Int, gid: Int) {
        synchronized(lock) { kept += key(face, px, gid) }
    }

    override fun sweep() {
        synchronized(lock) {
            inks.keys.retainAll(kept)
            widths.keys.retainAll(kept)
            synchronized(drawn) {
                for (i in paths.size() - 1 downTo 0) if (paths.keyAt(i) !in kept) paths.removeAt(i)
                for (i in rasters.size() - 1 downTo 0) if ((rasters.keyAt(i) and BASE_MASK) !in kept) rasters.removeAt(i)
            }
            kept.clear()
        }
    }

    internal fun holds(text: String): Boolean {
        synchronized(lock) {
            val gid = ids[text] ?: return false
            if (inks.keys.any { (it and GID_MASK).toInt() == gid }) return true
            synchronized(drawn) {
                for (i in 0 until rasters.size()) if ((rasters.keyAt(i) and GID_MASK).toInt() == gid) return true
            }
            return false
        }
    }

    override fun drop() {
        synchronized(lock) {
            inks.clear()
            widths.clear()
            synchronized(drawn) {
                paths.clear()
                rasters.clear()
            }
            kept.clear()
        }
    }

    private fun ink(face: Int, px: Int, gid: Int): Ink = synchronized(lock) {
        inks.getOrPut(key(face, px, gid)) {
            val text = texts[gid]
            val rise = faces[face].rise * px
            val path = Path()
            paint(face, px).getTextPath(text, 0, text.length, 0f, -rise, path)
            path.computeBounds(bounds, true)
            synchronized(drawn) { paths.put(key(face, px, gid), path) }
            val box = if (bounds.width() <= 0f || bounds.height() <= 0f) SaverRect.NONE
            else SaverRect(floor(bounds.left).toInt(), floor(bounds.top).toInt(), ceil(bounds.right).toInt(), ceil(bounds.bottom).toInt())
            val h = if (bounds.right > bounds.left) intArrayOf((bounds.left * SUB).roundToInt(), (bounds.right * SUB).roundToInt()) else null
            val v = if (bounds.bottom > bounds.top) intArrayOf((bounds.top * SUB).roundToInt() - 1, (bounds.bottom * SUB).roundToInt() + 1) else null
            Ink(box, h, v)
        }
    }

    override fun box(face: Int, px: Int, gid: Int): SaverRect = ink(face, px, gid).box

    override fun hbox(face: Int, px: Int, gid: Int): IntArray? = ink(face, px, gid).h

    override fun vbox(face: Int, px: Int, gid: Int): IntArray? = ink(face, px, gid).v
}
