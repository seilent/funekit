package net.seilent.funekit.artist

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.io.IOException
import net.seilent.funekit.core.ByteBuilder
import net.seilent.funekit.core.Host
import net.seilent.funekit.core.Paths

class AutoEqIndex(
    private val dir: String,
    http: Http,
    agent: Agent,
    private val clock: () -> Long = { Host.sys.nowMs() },
    sleep: (Long) -> Unit = { Host.sys.sleep(it) },
    mono: () -> Long = { Host.sys.monoMs() },
    private val log: (String) -> Unit = {},
) : SynchronizedObject() {
    class Entry(val name: String, val path: String) {
        val source = decode(path.substringBefore('/'))
        val rig = decode(path.split('/').getOrElse(1) { "" })
        val url: String get() = "$BASE/$path/${path.substringAfterLast('/')}%20ParametricEQ.txt"
    }

    private val api = Api(http, agent.userAgent, RateLimiter(INTERVAL_MS, mono), sleep)
    private var list: AutoEqList? = null
    private var loadedAt = 0L

    fun profile(e: Entry, run: HttpRun?): String? = synchronized(this) { api.get(e.url, run)?.text }

    fun list(run: HttpRun?): AutoEqList {
        synchronized(this) {
            val now = clock()
            list?.let { if (now - loadedAt < MAX_AGE_MS) return it }
            val f = Paths.join(dir, INDEX)
            val fresh = fs.isFile(f) && now - fs.lastModified(f) in 0 until MAX_AGE_MS
            val fetched = if (fresh) null else try {
                api.get("$BASE/README.md", run)?.text ?: throw IOException("no index")
            } catch (e: IOException) {
                if (!fs.isFile(f)) throw e
                null
            }
            if (fetched != null) {
                try {
                    save(f, fetched)
                } catch (e: StoreException) {
                    log("autoeq index not saved: ${e.message}${e.cause?.let { ", $it" } ?: ""}")
                }
            }
            return AutoEqList.build(parse(fetched ?: readText(f))).also {
                list = it
                loadedAt = now
            }
        }
    }

    private fun save(f: String, text: String) {
        fs.mkdirs(dir)
        syncedWrite(f, text, dir, {})
    }

    companion object {
        const val BASE = "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results"
        const val INDEX = "index.md"
        const val MAX_AGE_MS = 30L * 24 * 3600 * 1000
        private const val INTERVAL_MS = 1000L
        private val LINE = Regex("^- \\[(.+)]\\(\\./(.+)\\)$")

        fun parse(text: String): List<Entry> = text.lineSequence().mapNotNull { l ->
            LINE.find(l.trim())?.let { Entry(it.groupValues[1], it.groupValues[2]) }
        }.toList()

        fun decode(s: String): String {
            val out = ByteBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val hi = if (s[i] == '%' && i + 2 < s.length) s[i + 1].digitToIntOrNull(16) ?: -1 else -1
                val lo = if (hi >= 0) s[i + 2].digitToIntOrNull(16) ?: -1 else -1
                if (lo >= 0) {
                    out.write(hi * 16 + lo)
                    i += 3
                } else {
                    val next = s.indexOf('%', i + 1).let { if (it < 0) s.length else it }
                    out.write(s.substring(i, next).encodeToByteArray())
                    i = next
                }
            }
            return out.toByteArray().decodeToString()
        }
    }
}
