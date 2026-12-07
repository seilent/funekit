package net.seilent.funekit.core

fun charCount(cp: Int): Int = if (cp >= 0x10000) 2 else 1

fun CharSequence.codeAt(i: Int): Int {
    val c = this[i]
    if (c.isHighSurrogate() && i + 1 < length) {
        val d = this[i + 1]
        if (d.isLowSurrogate()) return ((c.code - 0xD800) shl 10) + (d.code - 0xDC00) + 0x10000
    }
    return c.code
}

fun CharSequence.codes(): IntArray {
    val out = IntArray(length)
    var n = 0
    var i = 0
    while (i < length) {
        val cp = codeAt(i)
        out[n++] = cp
        i += charCount(cp)
    }
    return out.copyOf(n)
}

fun StringBuilder.appendCode(cp: Int): StringBuilder {
    require(cp in 0..0x10FFFF) { "Not a valid Unicode code point: 0x${cp.toUInt().toString(16).uppercase()}" }
    if (cp < 0x10000) return append(cp.toChar())
    val v = cp - 0x10000
    append((0xD800 + (v ushr 10)).toChar())
    return append((0xDC00 + (v and 0x3FF)).toChar())
}

fun codeString(cp: Int): String = StringBuilder(2).appendCode(cp).toString()

fun Byte.hex2(): String = (toInt() and 0xFF).toString(16).padStart(2, '0')

fun ByteArray.hex(): String = joinToString("") { it.hex2() }

fun hex4(code: Int): String = code.toString(16).padStart(4, '0')
