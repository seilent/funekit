package net.seilent.funekit.kit.quickplay

import java.nio.ByteBuffer
import java.security.MessageDigest

enum class QpKind { Artist, Album, Song, Genre, Folder, Playlist, App }

data class QpItem(val kind: QpKind, val id: Long, val title: String, val art: Any?)

fun qpAppId(key: String): Long = ByteBuffer.wrap(MessageDigest.getInstance("SHA-1").digest(key.toByteArray())).long

data class QpData(val playing: QpItem?, val pins: List<QpItem>, val history: List<QpItem>, val newest: List<QpItem>, val generation: Long = 0L, val paused: Boolean = false) {
    companion object {
        val EMPTY = QpData(null, emptyList(), emptyList(), emptyList())
    }
}
