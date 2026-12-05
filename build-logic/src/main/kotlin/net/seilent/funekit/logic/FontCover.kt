package net.seilent.funekit.logic

import java.io.File
import java.util.BitSet

object FontCover {
    val files = listOf(
        "selawkl.ttf", "selawk.ttf", "selawkb.ttf", "selawksl.ttf", "notosanshans_demilight.otf", "nanumgothic_bold.ttf",
        "notoserifjp.otf",
    )
    private const val NONE = 0
    private const val SELAWIK = 1
    private const val NOTO = 2
    private const val NANUM = 3
    private const val WEIGHTS = 4
    private const val LAST = 0x10FFFF
    private const val BMP = 0xFFFF
    private const val RADIX = 16
    private const val PART = 30000
    private val readable = setOf(0, 4, 6, 12, 13)
    private val android = listOf(3 to 10, 0 to 6, 0 to 4, 3 to 1, 0 to 3, 0 to 2, 0 to 1, 0 to 0)

    private class Sub(val platform: Int, val encoding: Int, val at: Int)

    private class Face(val name: String, private val data: ByteArray) {
        fun fail(why: String): Nothing = throw GenException("gen: FontCover $name: $why")

        fun u8(at: Int): Int = if (at < 0 || at >= data.size) fail("a table past the file's end") else data[at].toInt() and 0xFF

        fun u16(at: Int): Int = (u8(at) shl 8) or u8(at + 1)

        fun s16(at: Int): Int = u16(at).toShort().toInt()

        fun u32(at: Int): Long = (u16(at).toLong() shl 16) or u16(at + 2).toLong()

        fun table(tag: String): Int? {
            for (i in 0 until u16(4)) {
                val r = 12 + 16 * i
                if ((0 until 4).all { u8(r + it) == tag[it].code }) {
                    val at = u32(r + 8)
                    if (at + u32(r + 12) > data.size) fail("the $tag table runs past the file's end")
                    return at.toInt()
                }
            }
            return null
        }

        val cmap = table("cmap") ?: fail("no cmap table")

        val subs = (0 until u16(cmap + 2)).map {
            val r = cmap + 4 + 8 * it
            Sub(u16(r), u16(r + 2), cmap + u32(r + 4).toInt())
        }

        fun glyph(map: Int, cp: Int): Long = when (val format = u16(map)) {
            0 -> if (cp < u16(map + 2) - 6) u8(map + 6 + cp).toLong() else 0L
            6 -> {
                val first = u16(map + 6)
                if (cp >= first && cp < first + u16(map + 8)) u16(map + 10 + (cp - first) * 2).toLong() else 0L
            }
            4 -> four(map, cp).toLong()
            12, 13 -> groups(map, cp, format == 12)
            else -> fail("cmap format $format")
        }

        private fun four(map: Int, cp: Int): Int {
            if (cp > BMP) return 0
            val segs = u16(map + 6) shr 1
            var range = u16(map + 8) shr 1
            var selector = u16(map + 10)
            val shift = u16(map + 12) shr 1
            val ends = map + 14
            var search = ends
            if (cp >= u16(search + shift * 2)) search += shift * 2
            search -= 2
            while (selector != 0) {
                range = range shr 1
                if (cp > u16(search + range * 2)) search += range * 2
                selector--
            }
            search += 2
            val item = ((search - ends) shr 1) and BMP
            val start = u16(map + 14 + segs * 2 + 2 + 2 * item)
            if (cp < start || cp > u16(ends + 2 * item)) return 0
            val offset = u16(map + 14 + segs * 6 + 2 + 2 * item)
            val delta = s16(map + 14 + segs * 4 + 2 + 2 * item)
            if (offset == 0) return (cp + delta) and BMP
            if (delta != 0) fail("a cmap format 4 segment with both idRangeOffset and idDelta, which stb and HarfBuzz read differently")
            return u16(offset + (cp - start) * 2 + map + 14 + segs * 6 + 2 + 2 * item)
        }

        private fun groups(map: Int, cp: Int, twelve: Boolean): Long {
            var low = 0L
            var high = u32(map + 12)
            while (low < high) {
                val mid = low + ((high - low) shr 1)
                val at = map + 16 + (mid * 12).toInt()
                val first = u32(at)
                when {
                    cp < first -> high = mid
                    cp > u32(at + 4) -> low = mid + 1
                    else -> return if (twelve) u32(at + 8) + cp - first else u32(at + 8)
                }
            }
            return 0L
        }

        fun cover(map: Int): BitSet {
            val format = u16(map)
            if (format !in readable) fail("cmap format $format")
            val out = BitSet(LAST + 1)
            for (cp in 0..(if (format == 4) BMP else LAST)) if (glyph(map, cp) != 0L) out.set(cp)
            return out
        }

        fun stbPick(): Sub = subs.lastOrNull { (it.platform == 3 && (it.encoding == 1 || it.encoding == 10)) || it.platform == 0 }
            ?: fail("no Unicode cmap subtable")

        fun androidPick(): Sub? = android.firstNotNullOfOrNull { (p, e) -> subs.firstOrNull { it.platform == p && it.encoding == e } }

        val stb = stbPick()
        val covered: BitSet = cover(stb.at).also { set ->
            val a = androidPick()
            if (a != null && a.at != stb.at && cover(a.at) != set) {
                fail("stb's (${stb.platform}, ${stb.encoding}) and Android's (${a.platform}, ${a.encoding}) subtables map different code points")
            }
        }

        fun advance(cp: Int): Int {
            val hhea = table("hhea") ?: fail("no hhea table")
            val hmtx = table("hmtx") ?: fail("no hmtx table")
            val n = u16(hhea + 34)
            val gid = glyph(stb.at, cp).toInt()
            return s16(hmtx + 4 * (if (gid < n) gid else n - 1))
        }

        fun units(): Int = u16((table("head") ?: fail("no head table")) + 18)
    }

    private fun hex(v: Int) = "0x" + Integer.toHexString(v).uppercase()

    private fun packed(o: StringBuilder, name: String, read: String, values: List<Int>) {
        val text = values.joinToString(",") { Integer.toString(it, RADIX) }
        o.append("    private val $name = $read(\n")
        for (part in text.chunked(PART)) o.append("        \"").append(part).append("\",\n")
        o.append("    )\n")
    }

    fun kt(inputs: List<File>): String {
        if (inputs.map { it.name } != files) throw GenException("gen: FontCover inputs are ${inputs.map { it.name }}, want $files")
        val faces = inputs.map { Face(it.name, it.readBytes()) }
        val selawik = faces.take(WEIGHTS)
        if (selawik.any { it.covered != selawik[0].covered }) selawik[0].fail("the Selawik weights cover different code points")
        val order = listOf(SELAWIK to selawik[0], NOTO to faces[WEIGHTS], NANUM to faces[WEIGHTS + 1])
        fun of(cp: Int): Int = order.firstOrNull { it.second.covered[cp] }?.first ?: NONE
        val starts = ArrayList<Int>()
        val ends = ArrayList<Int>()
        val owners = ArrayList<Int>()
        for (cp in 0..LAST) {
            val f = of(cp)
            if (f == NONE) continue
            if (ends.isNotEmpty() && ends.last() == cp - 1 && owners.last() == f) ends[ends.lastIndex] = cp
            else {
                starts += cp
                ends += cp
                owners += f
            }
        }
        val serif = faces[WEIGHTS + 2].covered
        val serifStarts = ArrayList<Int>()
        val serifEnds = ArrayList<Int>()
        for (cp in 0..LAST) {
            if (!serif[cp]) continue
            if (serifEnds.isNotEmpty() && serifEnds.last() == cp - 1) serifEnds[serifEnds.lastIndex] = cp
            else {
                serifStarts += cp
                serifEnds += cp
            }
        }
        val controls = ArrayList<Int>()
        val advances = ArrayList<Int>()
        val units = ArrayList<Int>()
        for (cp in 0..LAST) {
            if (Character.getType(cp) != Character.CONTROL.toInt()) continue
            val f = of(cp)
            if (f == NONE) continue
            val face = order.first { it.first == f }.second
            if (f == SELAWIK && selawik.any { it.advance(cp) != face.advance(cp) }) face.fail("the Selawik weights give ${hex(cp)} different advances")
            controls += cp
            advances += face.advance(cp)
            units += face.units()
        }
        val o = StringBuilder("package ${Gen.pkg}\n\nobject FontCover {\n")
        o.append("    const val NONE = $NONE\n    const val SELAWIK = $SELAWIK\n    const val NOTO = $NOTO\n    const val NANUM = $NANUM\n")
        packed(o, "starts", "ints", starts)
        packed(o, "ends", "ints", ends)
        packed(o, "faces", "bytes", owners)
        packed(o, "serifStarts", "ints", serifStarts)
        packed(o, "serifEnds", "ints", serifEnds)
        packed(o, "controls", "ints", controls)
        packed(o, "advances", "ints", advances)
        packed(o, "units", "ints", units)
        o.append(
            """
            |
            |    fun face(cp: Int): Int {
            |        var lo = 0
            |        var hi = starts.size - 1
            |        while (lo <= hi) {
            |            val mid = (lo + hi) ushr 1
            |            when {
            |                cp < starts[mid] -> hi = mid - 1
            |                cp > ends[mid] -> lo = mid + 1
            |                else -> return faces[mid].toInt()
            |            }
            |        }
            |        return NONE
            |    }
            |
            |    fun serif(cp: Int): Boolean {
            |        var lo = 0
            |        var hi = serifStarts.size - 1
            |        while (lo <= hi) {
            |            val mid = (lo + hi) ushr 1
            |            when {
            |                cp < serifStarts[mid] -> hi = mid - 1
            |                cp > serifEnds[mid] -> lo = mid + 1
            |                else -> return true
            |            }
            |        }
            |        return false
            |    }
            |
            |    fun controlEm(cp: Int): Float {
            |        val i = controls.binarySearch(cp)
            |        return if (i < 0) 0f else advances[i].toFloat() / units[i]
            |    }
            |
            |    private fun ints(vararg parts: String): IntArray {
            |        val text = parts.joinToString("")
            |        if (text.isEmpty()) return IntArray(0)
            |        val v = text.split(',')
            |        return IntArray(v.size) { v[it].toInt($RADIX) }
            |    }
            |
            |    private fun bytes(vararg parts: String): ByteArray {
            |        val v = ints(*parts)
            |        return ByteArray(v.size) { v[it].toByte() }
            |    }
            |}
            |
            """.trimMargin(),
        )
        return o.toString()
    }
}
