package net.seilent.funekit.fake

import net.seilent.funekit.core.ByteBuilder
import net.seilent.funekit.core.Host

internal object Placeholder {
    const val SIDE = 8
    private val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    fun png(seed: Long, side: Int = SIDE): ByteArray {
        val gray = (seed * 37 % 200 + 28).toInt()
        val raw = ByteBuilder()
        repeat(side) {
            raw.write(0)
            repeat(side) { raw.write(gray) }
        }
        val pixels = Host.sys.deflate(raw.toByteArray())
        val header = ByteBuilder().apply {
            writeInt(side)
            writeInt(side)
            write(8)
            write(0)
            write(0)
            write(0)
            write(0)
        }.toByteArray()
        val out = ByteBuilder()
        out.write(SIGNATURE)
        chunk(out, "IHDR", header)
        chunk(out, "IDAT", pixels)
        chunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun chunk(out: ByteBuilder, type: String, data: ByteArray) {
        val name = type.encodeToByteArray()
        val named = name + data
        out.writeInt(data.size)
        out.write(name)
        out.write(data)
        out.writeInt(Host.sys.crc32(named, 0, named.size).toInt())
    }
}
