package net.seilent.funekit.artist

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.io.IOException
import net.seilent.funekit.core.Paths
import net.seilent.funekit.core.PlayEntry
import net.seilent.funekit.core.Zone

data class Listen(
    val startS: Long,
    val artist: String,
    val title: String,
    val album: String? = null,
    val durationS: Long? = null,
    val id: Long = 0,
    val albumArtist: String? = null,
    val trackNo: Int? = null,
    val mbids: List<String> = emptyList(),
    val exposed: Boolean = false,
    val z: Int? = null,
    val sentTo: Int = 0,
) {
    fun line() = listOf(
        V2, id.toString(), startS.toString(), durationS?.toString() ?: "", clean(artist), clean(title), clean(album ?: ""),
        clean(albumArtist ?: ""), trackNo?.toString() ?: "", mbids.joinToString(";") { clean(it) },
    ).joinToString("\t")

    fun marker() = "$MARK\t$id\t${z ?: ""}"

    fun sentMarker() = "$SENT_MARK\t$id\t$sentTo"

    companion object {
        private const val V2 = "v2"
        const val MARK = "x"
        const val SENT_MARK = "s"
        internal const val U8 = 0xFF
        private val UUID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
        const val FUTURE_S = 600L

        internal fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

        fun parse(line: String): Listen? {
            val f = line.split('\t')
            if (f.size == 6) {
                return Listen(
                    f[1].toLongOrNull() ?: return null,
                    f[3],
                    f[4],
                    f[5].ifEmpty { null },
                    f[2].toLongOrNull(),
                    f[0].toLongOrNull() ?: return null,
                )
            }
            if (f.size != 10 || f[0] != V2) return null
            return Listen(
                f[2].toLongOrNull() ?: return null,
                f[4],
                f[5],
                f[6].ifEmpty { null },
                f[3].toLongOrNull(),
                f[1].toLongOrNull() ?: return null,
                f[7].ifEmpty { null },
                f[8].toIntOrNull(),
                f[9].split(';').filter { it.isNotEmpty() },
            )
        }

        fun mbids(ids: List<String>): List<String> = if (ids.all { UUID.matches(it) }) ids else emptyList()

        fun startS(localS: Long, zoneS: Int?, zone: Zone): Long =
            if (zoneS != null) localS - zoneS else zone.localToEpochS(localS)

        fun of(e: PlayEntry, zone: Zone): Listen? {
            if (e.liveSeen == true) return null
            val local = e.startLocalS ?: return null
            val artist = (e.artist?.takeIf { it.isNotBlank() } ?: e.artists.joinToString(", ")).trim()
            val title = e.title?.trim().orEmpty()
            if (artist.isEmpty() || title.isEmpty()) return null
            val start = startS(local, e.zoneS, zone)
            val exposed = e.exposed == true
            return Listen(
                start,
                artist,
                title,
                e.album?.trim()?.ifEmpty { null },
                e.durationMs?.let { it / 1000 },
                albumArtist = e.albumArtist?.trim()?.ifEmpty { null },
                trackNo = e.trackNo?.takeIf { it > 0 },
                mbids = mbids(e.mbids),
                exposed = exposed,
                z = if (exposed) (local - start).toInt() else null,
                sentTo = (e.sentTo ?: 0) and U8,
            )
        }
    }
}

class ScrobbleQueue(private val dir: String, private val dirSync: (String) -> Unit = {}) : SynchronizedObject() {
    private var next = 1L
    private val lines = ArrayList<Listen>()
    private val dap = LinkedHashMap<Long, Long>()

    init {
        fs.mkdirs(dir)
        val f = Paths.join(dir, QUEUE)
        if (fs.isFile(f)) {
            val all = readLines(f)
            all.firstOrNull()?.takeIf { it.startsWith("next\t") }?.removePrefix("next\t")?.toLongOrNull()?.let { next = it }
            for (l in all.drop(1)) {
                if (l.startsWith("$DAP\t")) {
                    val p = l.split('\t')
                    val log = p.getOrNull(1)?.let { runCatching { it.toULong(16).toLong() }.getOrNull() }
                    val seq = p.getOrNull(2)?.toLongOrNull()
                    if (p.size == 3 && log != null && seq != null) dap[log] = seq
                    continue
                }
                if (l.startsWith("${Listen.MARK}\t")) {
                    val p = l.split('\t')
                    val id = p.getOrNull(1)?.toLongOrNull()
                    val at = lines.indexOfLast { it.id == id }
                    if (p.size <= 3 && at >= 0) lines[at] = lines[at].copy(exposed = true, z = p.getOrNull(2)?.toIntOrNull())
                    continue
                }
                if (l.startsWith("${Listen.SENT_MARK}\t")) {
                    val p = l.split('\t')
                    val id = p.getOrNull(1)?.toLongOrNull()
                    val bits = p.getOrNull(2)?.toIntOrNull()
                    val at = lines.indexOfLast { it.id == id }
                    if (p.size == 3 && bits != null && bits >= 0 && at >= 0) lines[at] = lines[at].copy(sentTo = lines[at].sentTo or (bits and Listen.U8))
                    continue
                }
                Listen.parse(l)?.let { lines += it }
            }
            lines.lastOrNull()?.let { next = maxOf(next, it.id + 1) }
        }
    }

    val size: Int get() = synchronized(this) { lines.size }

    fun add(l: Listen, enabled: Set<String>): Listen? {
        synchronized(this) {
            if (enabled.isEmpty()) return null
            enabled.forEach { cursor(it) }
            val e = l.copy(id = next)
            commit {
                next++
                lines += e
            }
            return e
        }
    }

    fun logSeq(log: Long): Long? = synchronized(this) { dap[log] }

    fun addLog(log: Long, entries: List<PlayEntry>, enabled: Set<String>, zone: Zone, nowS: Long, note: (String) -> Unit = {}): Long? {
        synchronized(this) {
            if (enabled.isEmpty() || entries.isEmpty()) return null
            enabled.forEach { cursor(it) }
            val at = dap[log] ?: 0L
            val fresh = entries.filter { it.seq > at }
            val upTo = entries.maxOf { it.seq }
            val key = { l: Listen -> l.copy(id = 0, exposed = false, z = null, sentTo = 0) }
            val again = entries.filter { it.seq <= at }.mapNotNull { Listen.of(it, zone) }.associateBy { key(it) }
            val turned = lines.withIndex().mapNotNull { (i, l) -> again[key(l)]?.takeIf { it.exposed != l.exposed || it.z != l.z || (it.sentTo or l.sentTo) != l.sentTo }?.let { i to it } }
            if (fresh.isEmpty() && turned.isEmpty()) return upTo
            val add = ArrayList<Listen>()
            var id = next
            for (e in fresh.sortedBy { it.seq }) {
                val l = Listen.of(e, zone) ?: continue
                if (l.startS - nowS > Listen.FUTURE_S) {
                    note("playlog: seq ${e.seq} starts ${l.startS - nowS} s ahead, skipped")
                    continue
                }
                add += l.copy(id = id++)
            }
            commit {
                turned.forEach { (i, l) -> lines[i] = lines[i].copy(exposed = l.exposed, z = l.z, sentTo = lines[i].sentTo or l.sentTo) }
                if (fresh.isNotEmpty()) {
                    next = id
                    lines += add
                    dap.remove(log)
                    dap[log] = maxOf(at, fresh.maxOf { it.seq })
                    while (dap.size > DAP_KEEP) dap.remove(dap.keys.first())
                }
            }
            return upTo
        }
    }

    fun seen(log: Long, upTo: Long) {
        synchronized(this) {
            val at = dap[log] ?: 0L
            if (upTo <= at) return
            commit {
                dap.remove(log)
                dap[log] = upTo
                while (dap.size > DAP_KEEP) dap.remove(dap.keys.first())
            }
        }
    }

    fun cursor(service: String): Long {
        synchronized(this) {
            val f = Paths.join(dir, "$SENT.$service")
            f.takeIf { fs.isFile(it) }?.let { readText(it) }?.trim()?.toLongOrNull()?.let { return it }
            return start().also { save(f, it.toString()) }
        }
    }

    private fun start() = (lines.firstOrNull()?.id ?: next) - 1

    fun after(service: String): List<Listen> {
        synchronized(this) {
            val c = cursor(service)
            return lines.filter { it.id > c }
        }
    }

    fun sent(service: String, id: Long) {
        synchronized(this) {
            save(Paths.join(dir, "$SENT.$service"), id.toString())
        }
    }

    fun enable(service: String) {
        synchronized(this) {
            val stored = Paths.join(dir, "$SENT.$service").takeIf { fs.isFile(it) }?.let { readText(it) }?.trim()?.toLongOrNull()
            sent(service, maxOf(start(), stored ?: start()))
        }
    }

    fun pending(enabled: Set<String>): Int {
        synchronized(this) {
            if (enabled.isEmpty()) return 0
            val low = enabled.minOf { cursor(it) }
            return lines.count { it.id > low }
        }
    }

    fun compact(enabled: Set<String>) {
        synchronized(this) {
            if (enabled.isEmpty()) return
            val low = enabled.minOf { cursor(it) }
            if (lines.none { it.id <= low }) return
            val kept = lines.filter { it.id > low }
            commit {
                lines.clear()
                lines += kept
            }
        }
    }

    private fun commit(change: () -> Unit) {
        val n = next
        val l = ArrayList(lines)
        val d = LinkedHashMap(dap)
        change()
        try {
            write()
        } catch (e: IOException) {
            if (e !is UnsyncedException) {
                next = n
                lines.clear()
                lines += l
                dap.clear()
                dap.putAll(d)
            }
            throw e
        }
    }

    private fun write() = save(Paths.join(dir, QUEUE), buildString {
        append("next\t").append(next).append('\n')
        dap.forEach { (log, seq) -> append(DAP).append('\t').append(log.toULong().toString(16)).append('\t').append(seq).append('\n') }
        lines.forEach {
            append(it.line()).append('\n')
            if (it.exposed) append(it.marker()).append('\n')
            if (it.sentTo != 0) append(it.sentMarker()).append('\n')
        }
    })

    private fun save(f: String, text: String) = syncedWrite(f, text, dir, dirSync)

    companion object {
        const val QUEUE = "queue.tsv"
        const val SENT = "sent"
        const val DAP = "dap"
        const val DAP_KEEP = 16
    }
}
