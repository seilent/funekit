package net.seilent.funekit.core

object ArtBound {
    const val JPEG = "image/jpeg"
    const val PNG = "image/png"
    const val WEBP = "image/webp"
    private const val INTERLACE_AT = 28L
    private const val BYTE = 0xff
    private const val RIFF_HEAD = 12L
    private const val CHUNK_HEAD = 8
    private const val TAG = 4
    private const val BITS = 8
    private const val LOSSY = "VP8 "
    private const val LOSSLESS = "VP8L"
    private const val ALPHA = "ALPH"
    private const val FRAME = "ANMF"
    val REGIONS = setOf(JPEG, PNG, WEBP)

    fun sample(m: Int, side: Int): Int {
        var s = 1
        while (m / (s shl 1) >= side) s = s shl 1
        return s
    }

    fun most(side: Int): Long = (side.toLong() shl 1) * (side.toLong() shl 1)

    fun pixels(w: Int, h: Int, s: Int): Long = ((w - 1L + s) / s) * ((h - 1L + s) / s)

    fun long(w: Int, h: Int): Boolean = w.toLong() * h > most(minOf(w, h))

    fun interlaced(mime: String?, at: (Long) -> Int): Boolean = mime == PNG && at(INTERLACE_AT) > 0

    fun progressive(mime: String?, at: (Long) -> Int): Boolean {
        if (mime != JPEG || at(0) != BYTE || at(1) != 0xd8) return false
        var i = 2L
        while (true) {
            val c = at(i)
            if (c < 0) return false
            if (c != BYTE) {
                i++
                continue
            }
            val m = at(i + 1)
            when {
                m == BYTE -> i++
                m == 0 || m == 0x01 || m in 0xd0..0xd7 -> i += 2
                m < 0 || m == 0xd9 || m == 0xda -> return false
                m in 0xc0..0xcf && m != 0xc4 && m != 0xc8 && m != 0xcc -> return m == 0xc2 || m == 0xca
                else -> {
                    val hi = at(i + 2)
                    val lo = at(i + 3)
                    if (hi < 0 || lo < 0 || (hi shl 8 or lo) < 2) return false
                    i += 2 + (hi shl 8 or lo)
                }
            }
        }
    }

    fun held(mime: String?, at: (Long) -> Int): Boolean = interlaced(mime, at) || progressive(mime, at) || (mime == WEBP && whole(at))

    fun refused(w: Int, h: Int, mime: String?, at: (Long) -> Int): Boolean = long(w, h) && (mime !in REGIONS || held(mime, at))

    fun refused(w: Int, h: Int, mime: String?, bytes: ByteArray): Boolean = refused(w, h, mime) { if (it < bytes.size) bytes[it.toInt()].toInt() and BYTE else -1 }

    private fun whole(at: (Long) -> Int): Boolean {
        var pos = RIFF_HEAD
        val head = IntArray(CHUNK_HEAD)
        while (true) {
            for (i in 0 until CHUNK_HEAD) head[i] = at(pos + i)
            if (head.any { it < 0 }) return true
            when (CharArray(TAG) { Char(head[it]) }.concatToString()) {
                LOSSY -> return false
                LOSSLESS, ALPHA, FRAME -> return true
            }
            var size = 0L
            for (i in CHUNK_HEAD - 1 downTo TAG) size = size shl BITS or head[i].toLong()
            pos += CHUNK_HEAD + size + (size and 1L)
        }
    }
}
