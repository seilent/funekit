package net.seilent.funekit.core

import kotlin.math.floor

fun roundHalfUp(f: Float): Int = floor(f.toDouble() + 0.5).toInt()

fun pad2(n: Long): String = n.toString().padStart(2, '0')

fun msToNanos(ms: Long): Long = when {
    ms > Long.MAX_VALUE / 1_000_000 -> Long.MAX_VALUE
    ms < -(Long.MAX_VALUE / 1_000_000) -> Long.MIN_VALUE
    else -> ms * 1_000_000
}

fun nanosToMs(ns: Long): Long = ns / 1_000_000

fun decimalHalfUp(u: Float, m: Float): Long {
    val a = Decimal(u.toString())
    val b = Decimal(m.toString())
    val p = IntArray(a.digits.size + b.digits.size)
    for (i in a.digits.indices) {
        for (j in b.digits.indices) p[i + j] += a.digits[i] * b.digits[j]
    }
    for (k in 0 until p.size - 1) {
        p[k + 1] += p[k] / 10
        p[k] %= 10
    }
    val scale = a.scale + b.scale
    var v = 0L
    for (k in p.size - 1 downTo maxOf(scale, 0)) {
        val d = p[k]
        if (v < (Long.MIN_VALUE + d) / 10) throw ArithmeticException("Overflow")
        v = v * 10 - d
    }
    if (scale > 0 && scale - 1 < p.size && p[scale - 1] >= 5) {
        if (v == Long.MIN_VALUE) throw ArithmeticException("Overflow")
        v--
    }
    if (v != 0L) {
        for (k in 0 until -scale) {
            if (v < Long.MIN_VALUE / 10) throw ArithmeticException("Overflow")
            v *= 10
        }
    }
    if (a.negative == b.negative) {
        if (v == Long.MIN_VALUE) throw ArithmeticException("Overflow")
        return -v
    }
    return v
}

private class Decimal(text: String) {
    val negative: Boolean
    val digits: IntArray
    val scale: Int

    init {
        var i = 0
        negative = text.startsWith('-')
        if (text.startsWith('-') || text.startsWith('+')) i++
        val out = ArrayList<Int>()
        var fraction = 0
        var point = false
        while (i < text.length && text[i] != 'E' && text[i] != 'e') {
            val c = text[i]
            when {
                c in '0'..'9' -> {
                    out.add(c - '0')
                    if (point) fraction++
                }
                c == '.' && !point -> point = true
                else -> throw NumberFormatException("Not a decimal: $text")
            }
            i++
        }
        if (out.isEmpty()) throw NumberFormatException("Not a decimal: $text")
        val exponent = if (i < text.length) text.substring(i + 1).toInt() else 0
        digits = IntArray(out.size) { out[out.size - 1 - it] }
        scale = fraction - exponent
    }
}
