package net.seilent.funekit.artist

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import net.seilent.funekit.core.Paths

class GalleryStore(private val dir: String) : SynchronizedObject() {
    private fun file(sha: String) = Paths.join(dir, "$sha.jpg")

    fun put(bytes: ByteArray): String {
        synchronized(this) {
            val sha = ArtCache.sha256(bytes)
            val f = file(sha)
            if (fs.isFile(f)) return sha
            fs.mkdirs(dir)
            syncedWrite(f, bytes, dir, {})
            return sha
        }
    }

    fun get(sha: String): ByteArray? = synchronized(this) { file(sha).takeIf { sha.isNotEmpty() && fs.isFile(it) }?.let { fs.read(it) } }

    fun has(sha: String): Boolean = synchronized(this) { sha.isNotEmpty() && fs.isFile(file(sha)) }

    fun any(): Boolean = synchronized(this) { fs.list(dir).isNotEmpty() }

    fun prune(keep: Set<String>): Int {
        synchronized(this) {
            var n = 0
            for (name in fs.list(dir)) {
                if (name.removeSuffix(".jpg") in keep && name.endsWith(".jpg")) continue
                if (fs.delete(Paths.join(dir, name))) n++
            }
            return n
        }
    }

    companion object {
        const val ID_PREFIX = "gallery:"

        fun shas(picks: List<ArtPicks.Pick>): Set<String> =
            picks.filter { it.source == Sources.GALLERY && (it.kind == ArtPicks.IMAGE || it.was == ArtPicks.IMAGE) }.map { it.sha }.filter { it.isNotEmpty() }.toSet()
    }
}
