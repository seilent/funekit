package net.seilent.funekit.kit.touch

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect

enum class TouchPhase { Down, Up, Cancel }

fun interface TouchWatch {
    fun seen(phase: TouchPhase, hit: Hit?, at: Offset, downAt: Long, uptime: Long)
}

class Part(val name: String, val rect: Rect)

class Hit(val target: String, val row: Int, val part: String?, val layer: Int, val rank: Int)

class Target(val name: String, val kind: String, val layer: Int, val rank: Int, val rect: Rect, val hit: Boolean) {
    companion object {
        const val TAP = "tap"
        const val LIST = "list"
        const val ROW = "row"
        const val PART = "part"
    }
}
