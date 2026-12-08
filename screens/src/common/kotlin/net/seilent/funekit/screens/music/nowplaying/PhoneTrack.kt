package net.seilent.funekit.screens.music.nowplaying

import net.seilent.funekit.kit.art.KitImage

data class PhoneTrack(
    val app: String,
    val title: String,
    val artist: String,
    val album: String,
    val playing: Boolean,
    val paused: Boolean,
    val durationMs: Long,
    val positionMs: Long,
    val positionAt: Long,
    val speed: Float,
    val shuffle: Boolean,
    val repeat: PhoneRepeat,
    val track: Int,
    val tracks: Int,
    val art: KitImage?,
) {
    fun position(elapsedMs: Long): Long {
        if (!playing) return positionMs
        val rate = if (speed.isFinite()) speed else 1f
        val p = positionMs + ((elapsedMs - positionAt) * rate).toLong()
        return if (durationMs > 0) p.coerceIn(0L, durationMs) else maxOf(0L, p)
    }
}

enum class PhoneRepeat { Off, All, One }
