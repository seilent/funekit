package net.seilent.funekit.artist

import java.io.File
import java.io.StringWriter
import java.security.MessageDigest
import java.util.Properties
import java.util.TreeMap
import java.util.zip.CRC32

class ArtCache(private val dir: File) {
    class Entry(
        val key: String,
        val name: String,
        val mbid: String?,
        val source: String,
        val credit: Credit?,
        val url: String,
        val at: Long,
        val id: String = "",
        val sha: String = "",
        val resolvedBy: String = "",
        val w: Int = 0,
        val h: Int = 0,
        val base: String = "",
        val failed: Long = 0,
        val sized: String = "",
        val bare: Boolean = false,
        val channel: String = "",
    )
    class Miss(val at: Long, val sources: Set<String>, val keyHash: String = "", val cleaned: Boolean = false, val floor: Size? = null, val kept: Map<String, String> = emptyMap()) {
        fun answers(f: Size) = floor == null || (floor.w <= f.w && floor.h <= f.h)
    }
    class Looked(val mbid: String?, val at: Long)
    class Usage(val photos: Int, val bytes: Long)
    class Full(val crc: Long, val w: Int, val h: Int, val encode: String, val focus: Pair<Int, Int>?, val copy: Boolean)
    private class Listing(val entries: List<Entry>, val folds: List<String>, val byMbid: Map<String, List<Int>>)

    private val names = File(dir, "names.properties")
    private var nameMap: Properties? = null
    private val bares = File(dir, "bare.properties")
    private var bareMap: Properties? = null
    private var listed: Listing? = null

    @Synchronized
    fun mbid(name: String): Looked? {
        val k = Names.fold(name)
        if (k == KANA) return null
        val v = nameMap().getProperty(k) ?: return null
        val at = v.substringBefore(' ').toLongOrNull() ?: return null
        return Looked(Names.mbid(v.substringAfter(' ', "")), at)
    }

    @Synchronized
    fun putMbid(name: String, mbid: String?, at: Long) {
        val k = Names.fold(name)
        if (k == KANA) return
        val p = nameMap()
        p.setProperty(k, "$at ${mbid ?: ""}".trim())
        save(names, p)
    }

    @Synchronized
    fun bare(name: String): Looked? {
        val v = bareMap().getProperty(Names.fold(name)) ?: return null
        val at = v.substringBefore(' ').toLongOrNull() ?: return null
        return Looked(Names.mbid(v.substringAfter(' ', "")), at)
    }

    @Synchronized
    fun putBare(name: String, mbid: String?, at: Long) {
        val p = bareMap()
        p.setProperty(Names.fold(name), "$at ${mbid ?: ""}".trim())
        save(bares, p)
    }

    @Synchronized
    fun hit(key: String): Entry? = entry(key, load(meta(key)))?.takeIf { src(key).isFile }

    private fun entry(key: String, p: Properties): Entry? {
        if (p.getProperty("state") != "hit") return null
        val credit = p.getProperty("license")?.let { Credit(p.getProperty("author", ""), it, p.getProperty("page", ""), p.getProperty("licenseUrl", "")) }
        return Entry(
            key, p.getProperty("name", ""), p.getProperty("mbid"), p.getProperty("source", ""), credit, p.getProperty("url", ""),
            p.getProperty("at")?.toLongOrNull() ?: 0, p.getProperty("id", ""), p.getProperty("sha", ""), p.getProperty("resolvedBy", ""),
            p.getProperty("w")?.toIntOrNull() ?: 0, p.getProperty("h")?.toIntOrNull() ?: 0, p.getProperty("base", ""),
            p.getProperty("failed")?.toLongOrNull() ?: 0, p.getProperty("sized", ""), p.getProperty("bare") == "1", p.getProperty("channel", ""),
        )
    }

    @Synchronized
    fun sha(e: Entry): String {
        if (e.sha.isNotEmpty()) return e.sha
        val src = source(e.key) ?: return ""
        val sha = sha256(src)
        val f = meta(e.key)
        val p = load(f)
        if (p.getProperty("state") == "hit") {
            p.setProperty("sha", sha)
            save(f, p)
        }
        return sha
    }

    @Synchronized
    fun putFailed(key: String, at: Long, failed: Long) {
        val f = meta(key)
        val p = load(f)
        if (p.getProperty("state") != "hit" || p.getProperty("at")?.toLongOrNull() != at) return
        p.setProperty("failed", failed.toString())
        save(f, p)
        listed = null
    }

    @Synchronized
    fun putSized(key: String, at: Long, sized: String) {
        val f = meta(key)
        val p = load(f)
        if (p.getProperty("state") != "hit" || p.getProperty("at")?.toLongOrNull() != at) return
        p.setProperty("sized", sized)
        save(f, p)
        listed = null
    }

    @Synchronized
    fun putSize(key: String, at: Long, s: Size) {
        val f = meta(key)
        val p = load(f)
        if (p.getProperty("state") != "hit" || p.getProperty("at")?.toLongOrNull() != at) return
        p.setProperty("w", s.w.toString())
        p.setProperty("h", s.h.toString())
        save(f, p)
        listed = null
    }

    @Synchronized
    fun drop(key: String) {
        listed = null
        dropFiles(key)
    }

    @Synchronized
    fun drop(key: String, at: Long) {
        if (load(meta(key)).getProperty("at")?.toLongOrNull() == at) drop(key)
    }

    @Synchronized
    fun forgetName(name: String) {
        val p = nameMap()
        if (p.remove(Names.fold(name)) != null) save(names, p)
    }

    @Synchronized
    fun miss(key: String): Miss? {
        val p = load(missFile(key)).takeIf { it.getProperty("state") == "miss" } ?: load(meta(key))
        if (p.getProperty("state") != "miss") return null
        return Miss(
            p.getProperty("at")?.toLongOrNull() ?: 0, p.getProperty("sources", "").split(',').filter { it.isNotEmpty() }.toSet(), p.getProperty("keyHash", ""),
            p.getProperty("cleaned") == CLEANED, Size.parse(p.getProperty("floor")),
            p.stringPropertyNames().filter { it !in MISS_KEYS }.associateWith { p.getProperty(it) },
        )
    }

    @Synchronized
    fun source(key: String): ByteArray? = src(key).takeIf { it.isFile }?.readBytes()

    @Synchronized
    fun hasSource(key: String) = src(key).isFile

    @Synchronized
    fun rendered(key: String, w: Int, h: Int): ByteArray? = jpg(key, w, h).takeIf { it.isFile }?.readBytes()

    @Synchronized
    fun putHit(e: Entry, source: ByteArray) {
        listed = null
        val old = load(meta(e.key))
        dropFiles(e.key)
        write(src(e.key), source)
        val p = Properties()
        p.setProperty("state", "hit")
        p.setProperty("key", e.key)
        p.setProperty("name", e.name)
        e.mbid?.let { p.setProperty("mbid", it) }
        p.setProperty("source", e.source)
        p.setProperty("url", e.url)
        p.setProperty("at", e.at.toString())
        p.setProperty("id", e.id)
        p.setProperty("sha", e.sha.ifEmpty { sha256(source) })
        p.setProperty(RENDERS, "")
        if (e.resolvedBy.isNotEmpty()) p.setProperty("resolvedBy", e.resolvedBy)
        if (e.w > 0 && e.h > 0) {
            p.setProperty("w", e.w.toString())
            p.setProperty("h", e.h.toString())
        }
        if (e.base.isNotEmpty()) p.setProperty("base", e.base)
        if (e.bare) p.setProperty("bare", "1")
        if (e.channel.isNotEmpty()) p.setProperty("channel", e.channel)
        if (old.getProperty("refusedSha") == p.getProperty("sha")) {
            p.setProperty("refusedSha", old.getProperty("refusedSha"))
            old.getProperty("refusals")?.let { p.setProperty("refusals", it) }
        }
        e.credit?.let {
            p.setProperty("author", it.author)
            p.setProperty("license", it.license)
            p.setProperty("page", it.page)
            p.setProperty("licenseUrl", it.licenseUrl)
        }
        save(meta(e.key), p)
    }

    @Synchronized
    fun replaceHit(at: Long, e: Entry, source: ByteArray): Boolean {
        val p = load(meta(e.key))
        if (p.getProperty("state") != "hit" || p.getProperty("at")?.toLongOrNull() != at) return false
        putHit(e, source)
        return true
    }

    @Synchronized
    fun putRendered(key: String, w: Int, h: Int, jpeg: ByteArray) {
        val m = meta(key)
        val p = load(m)
        if (p.getProperty("state") != "hit") return
        val r = renders(key, p)
        r["${w}x$h"] = CRC32().apply { update(jpeg) }.value
        p.setProperty(RENDERS, field(r))
        save(m, p)
        write(jpg(key, w, h), jpeg)
    }

    @Synchronized
    fun full(key: String): Full? {
        val p = load(meta(key))
        if (p.getProperty("state") != "hit") return null
        val crc = p.getProperty("pushCrc")?.toLongOrNull() ?: return null
        val w = p.getProperty("pushW")?.toIntOrNull() ?: return null
        val h = p.getProperty("pushH")?.toIntOrNull() ?: return null
        val copy = p.getProperty("pushCopy") == "1"
        if (!copy && !encoded(key).isFile) return null
        val focus = p.getProperty("focus")?.takeIf { it != NO_FOCUS }?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }?.let { it[0] to it[1] }
        return Full(crc, w, h, p.getProperty("pushEnc", ""), focus, copy)
    }

    @Synchronized
    fun fullBytes(key: String): ByteArray? {
        val f = full(key) ?: return null
        return if (f.copy) source(key) else encoded(key).readBytes()
    }

    @Synchronized
    fun putFull(key: String, f: Full, bytes: ByteArray?) {
        val m = meta(key)
        val p = load(m)
        if (p.getProperty("state") != "hit") return
        if (bytes != null) write(encoded(key), bytes) else encoded(key).delete()
        p.setProperty("pushCrc", f.crc.toString())
        p.setProperty("pushW", f.w.toString())
        p.setProperty("pushH", f.h.toString())
        p.setProperty("pushEnc", f.encode)
        p.setProperty("pushCopy", if (f.copy) "1" else "0")
        p.setProperty("focus", f.focus?.let { "${it.first},${it.second}" } ?: NO_FOCUS)
        save(m, p)
    }

    @Synchronized
    fun putCropCrc(key: String, crc: Long) {
        val m = meta(key)
        val p = load(m)
        if (p.getProperty("state") != "hit") return
        val was = p.getProperty("cropCrcs", "").split(',').mapNotNull { it.toLongOrNull() }
        if (crc in was) return
        p.setProperty("cropCrcs", (was + crc).takeLast(CROP_CRCS).joinToString(","))
        save(m, p)
    }

    @Synchronized
    fun refusals(key: String, sha: String): Int {
        val p = load(meta(key))
        return if (p.getProperty("refusedSha") == sha) p.getProperty("refusals")?.toIntOrNull() ?: 0 else 0
    }

    @Synchronized
    fun refused(key: String, sha: String): Int {
        val m = meta(key)
        val p = load(m)
        if (p.getProperty("state") != "hit") return 0
        val n = (if (p.getProperty("refusedSha") == sha) p.getProperty("refusals")?.toIntOrNull() ?: 0 else 0) + 1
        p.setProperty("refusedSha", sha)
        p.setProperty("refusals", n.toString())
        save(m, p)
        return n
    }

    @Synchronized
    fun putMiss(key: String, at: Long, sources: Set<String>, floor: Size, keyHash: String = "", kept: Map<String, String>? = null) {
        listed = null
        val keep = kept ?: miss(key)?.kept.orEmpty()
        val m = meta(key)
        if (load(m).getProperty("state") == "miss") m.delete()
        val p = Properties()
        p.setProperty("state", "miss")
        p.setProperty("key", key)
        p.setProperty("at", at.toString())
        p.setProperty("sources", sources.sorted().joinToString(","))
        if (keyHash.isNotEmpty()) p.setProperty("keyHash", keyHash)
        p.setProperty("cleaned", CLEANED)
        keep.forEach { (k, v) -> if (k !in MISS_KEYS) p.setProperty(k, v) }
        p.setProperty("floor", floor.toString())
        save(missFile(key), p)
    }

    @Synchronized
    fun entries(): List<Entry> = listing().entries

    @Synchronized
    internal fun named(fold: String, mbid: String?): List<Entry> {
        val l = listing()
        var lo = 0
        var hi = l.folds.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (l.folds[mid] < fold) lo = mid + 1 else hi = mid
        }
        var end = lo
        while (end < l.folds.size && l.folds[end] == fold) end++
        val at = (lo until end) + mbid?.let { l.byMbid[it] }.orEmpty()
        return at.toSortedSet().map { l.entries[it] }
    }

    private fun listing(): Listing = listed ?: (dir.listFiles { f -> f.name.endsWith(".meta") } ?: emptyArray())
        .mapNotNull { f -> load(f).getProperty("key")?.let { hit(it) } }
        .map { it to Names.fold(it.name) }
        .sortedBy { it.second }
        .let { s ->
            val byMbid = HashMap<String, MutableList<Int>>()
            s.forEachIndexed { i, (e, _) -> e.mbid?.let { byMbid.getOrPut(it) { ArrayList() } += i } }
            Listing(s.map { it.first }, s.map { it.second }, byMbid)
        }
        .also { listed = it }

    @Synchronized
    fun clearSource(source: String, seen: (Entry, Set<Long>) -> Unit = { _, _ -> }): List<Entry> {
        listed = null
        for (f in files(".miss") + files(".meta")) {
            val p = load(f)
            if (p.getProperty("state") != "miss") continue
            val was = p.getProperty("sources", "").split(',').filter { it.isNotEmpty() }
            if (source !in was) continue
            p.setProperty("sources", (was - source).sorted().joinToString(","))
            save(f, p)
        }
        val gone = ArrayList<Entry>()
        val away = ArrayList<File>()
        for (key in hits { it.getProperty("source") == source }) {
            entry(key, load(meta(key)))?.let {
                seen(it, held(key, load(meta(key))))
                gone += it
            }
            away += keyed(key)
        }
        remove(away)
        return gone
    }

    @Synchronized
    fun clearAll(seen: (Entry, Set<Long>) -> Unit = { _, _ -> }): List<Entry> {
        val gone = hits { true }.mapNotNull { entry(it, load(meta(it))) }
        for (e in gone) seen(e, held(e.key, load(meta(e.key))))
        val keep = picked()
        nameMap = null
        bareMap = null
        listed = null
        remove((dir.listFiles() ?: emptyArray()).filter { it.name.substringBefore('.') !in keep })
        return gone
    }

    @Synchronized
    fun usage(): Map<String?, Usage> {
        val sources = HashMap<String, String>()
        val keep = picked()
        for (f in files(".meta")) {
            val p = load(f)
            val key = p.getProperty("key") ?: continue
            if (p.getProperty("state") == "hit" && !key.startsWith(ArtPicks.PREFIX) && src(key).isFile) sources[f.name.substringBefore('.')] = p.getProperty("source", "")
        }
        val photos = HashMap<String?, Int>()
        for (s in sources.values) {
            photos.merge(s, 1, Int::plus)
            photos.merge(null, 1, Int::plus)
        }
        val bytes = HashMap<String?, Long>()
        for (f in dir.listFiles() ?: emptyArray()) {
            val h = f.name.substringBefore('.')
            if (h in keep) continue
            bytes.merge(null, f.length(), Long::plus)
            sources[h]?.let { bytes.merge(it, f.length(), Long::plus) }
        }
        return (photos.keys + bytes.keys).associateWith { Usage(photos[it] ?: 0, bytes[it] ?: 0) }
    }

    @Synchronized
    fun clear() {
        nameMap = null
        bareMap = null
        listed = null
        remove((dir.listFiles() ?: emptyArray()).toList())
    }

    private fun nameMap() = nameMap ?: load(names).also { p ->
        nameMap = p
        if (p.getProperty(KANA) == null) {
            p.stringPropertyNames().filter { Names.mbid(p.getProperty(it).substringAfter(' ', "")) == null }.forEach { p.remove(it) }
            p.setProperty(KANA, "1")
            save(names, p)
        }
    }

    private fun bareMap() = bareMap ?: load(bares).also { bareMap = it }

    private fun files(ext: String) = (dir.listFiles { f -> f.name.endsWith(ext) } ?: emptyArray()).toList()

    private fun hits(take: (Properties) -> Boolean): List<String> = files(".meta").mapNotNull { f ->
        val p = load(f)
        p.getProperty("key")?.takeIf { p.getProperty("state") == "hit" && !it.startsWith(ArtPicks.PREFIX) && take(p) }
    }

    private fun picked(): Set<String> = files(".meta").filter { load(it).getProperty("key")?.startsWith(ArtPicks.PREFIX) == true }.mapTo(HashSet()) { it.name.substringBefore('.') }

    @Synchronized
    fun crcs(key: String): Set<Long> {
        val m = meta(key)
        val p = load(m)
        if (p.getProperty("state") != "hit") return emptySet()
        if (p.getProperty(RENDERS) == null) {
            p.setProperty(RENDERS, field(renders(key, p)))
            save(m, p)
        }
        return held(key, p)
    }

    private fun held(key: String, p: Properties): Set<Long> {
        val out = renders(key, p).values.toHashSet()
        p.getProperty("pushCrc")?.toLongOrNull()?.let { out += it }
        p.getProperty("cropCrcs", "").split(',').mapNotNullTo(out) { it.toLongOrNull() }
        return out
    }

    private fun renders(key: String, p: Properties): TreeMap<String, Long> {
        val out = TreeMap<String, Long>()
        val f = p.getProperty(RENDERS)
        if (f != null) {
            for (item in f.split(',')) {
                val crc = item.substringAfter(':', "").toLongOrNull() ?: continue
                out[item.substringBefore(':')] = crc
            }
            return out
        }
        val h = hash(key)
        dir.listFiles { x -> x.name.startsWith("$h.") && x.name.endsWith(".jpg") && x.name != "$h.full.jpg" }?.forEach {
            out[it.name.removePrefix("$h.").removeSuffix(".jpg")] = CRC32().apply { update(it.readBytes()) }.value
        }
        return out
    }

    private fun field(r: Map<String, Long>) = r.entries.joinToString(",") { "${it.key}:${it.value}" }

    private fun dropFiles(key: String) {
        remove(keyed(key))
    }

    private fun keyed(key: String): List<File> {
        val h = hash(key)
        return (dir.listFiles { f -> f.name.startsWith("$h.") } ?: emptyArray()).toList()
    }

    private fun remove(files: List<File>) {
        val order = files.sortedBy {
            when {
                it.name.endsWith(".src") -> 1
                it.name.endsWith(".meta") -> 2
                else -> 0
            }
        }
        for (f in order) if (!f.delete() && f.exists()) throw StoreException("delete ${f.name}")
    }

    private fun meta(key: String) = File(dir, "${hash(key)}.meta")
    private fun missFile(key: String) = File(dir, "${hash(key)}.miss")
    private fun src(key: String) = File(dir, "${hash(key)}.src")
    private fun jpg(key: String, w: Int, h: Int) = File(dir, "${hash(key)}.${w}x$h.jpg")
    private fun encoded(key: String) = File(dir, "${hash(key)}.full.jpg")

    fun keyHash(key: String) = if (key.isEmpty()) "" else hash("key:$key")

    private fun hash(key: String) = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }.take(20)

    private fun load(f: File) = Properties().apply {
        if (f.isFile) {
            try {
                f.reader(Charsets.UTF_8).use { load(it) }
            } catch (e: IllegalArgumentException) {
                clear()
            }
        }
    }

    private fun save(f: File, p: Properties) {
        dir.mkdirs()
        syncedWrite(f, StringWriter().also { p.store(it, null) }.toString().toByteArray(), dir, {})
    }

    private fun write(f: File, b: ByteArray) {
        dir.mkdirs()
        syncedWrite(f, b, dir, {})
    }

    companion object {
        private const val KANA = ".kana"
        private const val CLEANED = "3"
        private val MISS_KEYS = setOf("state", "key", "at", "sources", "keyHash", "cleaned", "floor")
        private const val NO_FOCUS = "none"
        private const val CROP_CRCS = 8
        private const val RENDERS = "renders"

        fun sha256(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    }
}
