package net.seilent.funekit.kit.scrub

import kotlin.math.max

data class ScrubZone(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom

    fun lowest(h: Float): ScrubZone = copy(top = max(top, bottom - h))
}

class Scrub<T : Any>(private val buckets: List<T>) {
    private var index = -1

    var active = false
        private set

    val bucket: T? get() = buckets.getOrNull(index)

    fun down(x: Float, y: Float, zone: ScrubZone): Boolean {
        index = -1
        active = buckets.isNotEmpty() && zone.contains(x, y)
        return active
    }

    fun move(y: Float, band: ScrubZone): T? {
        if (!active) return null
        val i = at(buckets.size, y - band.top, band.bottom - band.top)
        if (i == index) return null
        index = i
        return buckets[i]
    }

    fun up() {
        active = false
        index = -1
    }

    companion object {
        fun at(count: Int, y: Float, height: Float): Int {
            if (count <= 1 || height <= 0f) return 0
            return (y * count / height).toInt().coerceIn(0, count - 1)
        }

        fun zone(width: Float, height: Float, edge: Float): ScrubZone = ScrubZone(width - edge, 0f, width, height)
    }
}
