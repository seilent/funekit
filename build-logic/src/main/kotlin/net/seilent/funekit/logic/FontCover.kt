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
    private const val SINGLE = 1
    private const val LIGATURE = 4
    private const val EXTENSION = 7
    private const val COMPONENTS = 2
    private const val NO_FEATURE = 0xFFFF
    private const val HANI = "hani"
    private const val DFLT = "DFLT"
    private const val VERT = "vert, vrt2 or vkna"
    private val vertical = setOf("vert", "vrt2", "vkna")
    private val defaults = setOf("rvrn", "ccmp", "locl", "rlig")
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

        private fun need(tag: String): Int = table(tag) ?: fail("no $tag table")

        fun hheaAscender(): Int = s16(need("hhea") + 4)

        fun hheaDescender(): Int = s16(need("hhea") + 6)

        fun typoAscender(): Int = s16(need("OS/2") + 68)

        fun typoDescender(): Int = s16(need("OS/2") + 70)

        private fun tag(at: Int): String = String(CharArray(4) { u8(at + it).toChar() })

        private fun covers(at: Int, gid: Int): Int {
            when (u16(at)) {
                1 -> {
                    for (k in 0 until u16(at + 2)) if (u16(at + 4 + 2 * k) == gid) return k
                    return -1
                }
                2 -> {
                    for (k in 0 until u16(at + 2)) {
                        val r = at + 4 + 6 * k
                        if (gid in u16(r)..u16(r + 2)) return u16(r + 4) + gid - u16(r)
                    }
                    return -1
                }
                else -> fail("GSUB coverage format ${u16(at)}")
            }
        }

        private fun single(sub: Int, gid: Int): Int? {
            val k = covers(sub + u16(sub + 2), gid)
            if (k < 0) return null
            return when (u16(sub)) {
                1 -> (gid + s16(sub + 4)) and BMP
                2 -> u16(sub + 6 + 2 * k)
                else -> fail("GSUB single substitution format ${u16(sub)}")
            }
        }

        private fun lookup(at: Int): List<Int> {
            val type = u16(at)
            val subs = (0 until u16(at + 4)).map { at + u16(at + 6 + 2 * it) }
            if (type == SINGLE) return subs
            if (type != EXTENSION) fail("GSUB lookup type $type under $VERT")
            return subs.map {
                if (u16(it + 2) != SINGLE) fail("GSUB extension lookup type ${u16(it + 2)} under $VERT")
                it + u32(it + 4).toInt()
            }
        }

        fun alts(): List<Int> {
            val gsub = table("GSUB") ?: return emptyList()
            val scripts = gsub + u16(gsub + 4)
            val features = gsub + u16(gsub + 6)
            val lookups = gsub + u16(gsub + 8)
            fun picked(ls: Int): List<Int> {
                val req = u16(ls + 2)
                val idx = (0 until u16(ls + 4)).map { u16(ls + 6 + 2 * it) } + (if (req != NO_FEATURE) listOf(req) else emptyList())
                val out = sortedSetOf<Int>()
                for (i in idx) {
                    val r = features + 2 + 6 * i
                    if (tag(r) !in vertical) continue
                    val f = features + u16(r + 4)
                    for (k in 0 until u16(f + 2)) out += u16(f + 4 + 2 * k)
                }
                return out.toList()
            }
            val sets = LinkedHashMap<String, List<Int>>()
            val at = HashMap<String, Int>()
            for (k in 0 until u16(scripts)) {
                val r = scripts + 2 + 6 * k
                val st = tag(r)
                val sc = scripts + u16(r + 4)
                if (u16(sc) != 0) {
                    sets["$st default"] = picked(sc + u16(sc))
                    at["$st default"] = sc + u16(sc)
                }
                for (m in 0 until u16(sc + 2)) {
                    val lr = sc + 4 + 6 * m
                    sets["$st ${tag(lr)}"] = picked(sc + u16(lr + 4))
                }
            }
            val use = sets["$HANI default"] ?: sets["$DFLT default"] ?: emptyList()
            for ((w, l) in sets) if (l != use) fail("GSUB $w lists other $VERT lookups than $HANI's default")
            val ls = at["$HANI default"] ?: at["$DFLT default"]
            if (ls != null) {
                val req = u16(ls + 2)
                if (req != NO_FEATURE && tag(features + 2 + 6 * req) !in vertical) {
                    fail("GSUB the chosen language system's required feature ${tag(features + 2 + 6 * req)} is not $VERT")
                }
                val idx = (0 until u16(ls + 4)).map { u16(ls + 6 + 2 * it) } + (if (req != NO_FEATURE) listOf(req) else emptyList())
                for (i in idx) {
                    val r = features + 2 + 6 * i
                    if (tag(r) !in defaults) continue
                    val f = features + u16(r + 4)
                    for (k in 0 until u16(f + 2)) {
                        val lk = lookups + u16(lookups + 2 + 2 * u16(f + 4 + 2 * k))
                        val type = u16(lk)
                        for (m in 0 until u16(lk + 4)) {
                            val st = lk + u16(lk + 6 + 2 * m)
                            val t = if (type == EXTENSION) u16(st + 2) else type
                            val sub = if (type == EXTENSION) st + u32(st + 4).toInt() else st
                            if (t != LIGATURE) fail("GSUB ${tag(r)} holds a lookup of type $t in the chosen language system")
                            for (n in 0 until u16(sub + 4)) {
                                val set = sub + u16(sub + 6 + 2 * n)
                                for (q in 0 until u16(set)) {
                                    if (u16(set + u16(set + 2 + 2 * q) + 2) < COMPONENTS) {
                                        fail("GSUB ${tag(r)} holds a ligature of one component in the chosen language system")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val chain = use.map { lookup(lookups + u16(lookups + 2 + 2 * it)) }
            val out = ArrayList<Int>()
            var cp = covered.nextSetBit(0)
            while (cp >= 0) {
                val g0 = glyph(stb.at, cp).toInt()
                var g = g0
                for (subs in chain) for (sub in subs) {
                    val to = single(sub, g) ?: continue
                    g = to
                    break
                }
                if (g != g0) out += cp
                cp = covered.nextSetBit(cp + 1)
            }
            return out
        }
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
        files.forEachIndexed { k, n -> o.append("    const val FILE_${n.substringBefore('.').uppercase()} = $k\n") }
        packed(o, "starts", "ints", starts)
        packed(o, "ends", "ints", ends)
        packed(o, "faces", "bytes", owners)
        packed(o, "serifStarts", "ints", serifStarts)
        packed(o, "serifEnds", "ints", serifEnds)
        packed(o, "controls", "ints", controls)
        packed(o, "advances", "ints", advances)
        packed(o, "units", "ints", units)
        packed(o, "upems", "ints", faces.map { it.units() })
        packed(o, "hheaAscenders", "ints", faces.map { it.hheaAscender() })
        packed(o, "hheaDescenders", "ints", faces.map { it.hheaDescender() })
        packed(o, "typoAscenders", "ints", faces.map { it.typoAscender() })
        packed(o, "typoDescenders", "ints", faces.map { it.typoDescender() })
        val alts = faces.map { it.alts() }
        o.append("    private val alts = arrayOf(\n")
        for (a in alts) {
            val text = a.joinToString(",") { Integer.toString(it, RADIX) }
            o.append("        ints(").append(text.chunked(PART).joinToString(", ") { "\"$it\"" }).append("),\n")
        }
        o.append("    )\n")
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
            |        val i = find(controls, cp)
            |        return if (i < 0) 0f else advances[i].toFloat() / units[i]
            |    }
            |
            |    fun upem(file: Int): Int = upems[file]
            |
            |    fun hheaAscender(file: Int): Int = hheaAscenders[file]
            |
            |    fun hheaDescender(file: Int): Int = hheaDescenders[file]
            |
            |    fun typoAscender(file: Int): Int = typoAscenders[file]
            |
            |    fun typoDescender(file: Int): Int = typoDescenders[file]
            |
            |    fun alt(file: Int, cp: Int): Boolean = find(alts[file], cp) >= 0
            |
            |    private fun find(a: IntArray, v: Int): Int {
            |        var lo = 0
            |        var hi = a.size - 1
            |        while (lo <= hi) {
            |            val mid = (lo + hi) ushr 1
            |            when {
            |                a[mid] < v -> lo = mid + 1
            |                a[mid] > v -> hi = mid - 1
            |                else -> return mid
            |            }
            |        }
            |        return -(lo + 1)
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
