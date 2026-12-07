package net.seilent.funekit.core

class ByteBuilder(cap: Int = 32) {
    var bytes: ByteArray = ByteArray(maxOf(cap, 1))
        private set
    private var count = 0

    fun size(): Int = count

    fun write(b: Int) {
        room(1)
        bytes[count++] = b.toByte()
    }

    fun write(b: ByteArray, off: Int = 0, len: Int = b.size) {
        if (off < 0 || len < 0 || off + len > b.size) throw IndexOutOfBoundsException("off $off len $len size ${b.size}")
        room(len)
        b.copyInto(bytes, count, off, off + len)
        count += len
    }

    fun writeInt(v: Int) {
        write(v ushr 24)
        write(v ushr 16)
        write(v ushr 8)
        write(v)
    }

    fun reset() {
        count = 0
    }

    fun toByteArray(): ByteArray = bytes.copyOf(count)

    private fun room(n: Int) {
        if (count + n <= bytes.size) return
        var next = bytes.size shl 1
        if (next - (count + n) < 0) next = count + n
        bytes = bytes.copyOf(next)
    }
}
