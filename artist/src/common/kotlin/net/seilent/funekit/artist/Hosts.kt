package net.seilent.funekit.artist

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import net.seilent.funekit.core.LruMap

interface Gate {
    fun limiter(url: String): RateLimiter

    fun pause(ms: Long, run: HttpRun?)

    fun <T> call(url: String, run: HttpRun?, block: () -> T): T = block()
}

class PlainGate(private val limiter: RateLimiter, private val sleep: (Long, HttpRun?) -> Unit) : Gate {
    override fun limiter(url: String) = limiter

    override fun pause(ms: Long, run: HttpRun?) = sleep(ms, run)
}

class HostLimit(val key: String, val intervalMs: Long, val hosts: (String) -> Boolean)

class Hosts(private val clock: Clock, limits: List<HostLimit> = emptyList()) : Gate {
    private fun every(ms: Long) = RateLimiter(ms, clock::now)

    val musicBrainz = every(1000)
    val wikimedia = every(60_000L / 200)
    val audioDb = every(60_000L / 30)
    val audioDbImages = every(1000)
    val fanartTv = every(1000)
    val fanartTvImages = every(1000)
    val discogs = every(60_000L / 25)
    val discogsImages = every(1000)
    val deezer = every(1000)
    val deezerImages = every(1000)
    private val limited = limits.map { it to every(it.intervalMs) }

    init {
        require(limits.distinctBy { it.key }.size == limits.size) { "host limit keys repeat: ${limits.map { it.key }}" }
    }
    private val other = LruMap<String, RateLimiter>(OTHER_HOSTS)
    private val otherLock = SynchronizedObject()
    private val permitLock = SynchronizedObject()
    private var wikimediaFree = WIKIMEDIA_CONCURRENT
    private val wikimediaCond = clock.condition()

    override fun limiter(url: String): RateLimiter {
        val h = host(url)
        return when {
            h == "musicbrainz.org" -> musicBrainz
            wikimediaHost(h) -> wikimedia
            h == "www.theaudiodb.com" -> audioDb
            h == "r2.theaudiodb.com" -> audioDbImages
            h == "webservice.fanart.tv" -> fanartTv
            h == "assets.fanart.tv" -> fanartTvImages
            h == "api.discogs.com" -> discogs
            h == "i.discogs.com" -> discogsImages
            h == "api.deezer.com" -> deezer
            h.endsWith(".dzcdn.net") -> deezerImages
            else -> limited.firstOrNull { it.first.hosts(h) }?.second ?: synchronized(otherLock) { other.getOrPut(h) { every(1000) } }
        }
    }

    fun limiter(limit: HostLimit): RateLimiter? = limited.firstOrNull { it.first.key == limit.key }?.second

    override fun pause(ms: Long, run: HttpRun?) = clock.condition().await(run, clock.now() + ms) { false }

    override fun <T> call(url: String, run: HttpRun?, block: () -> T): T {
        if (!wikimediaHost(host(url))) return block()
        wikimediaCond.await(run, null) {
            synchronized(permitLock) {
                if (wikimediaFree > 0) {
                    wikimediaFree--
                    true
                } else {
                    false
                }
            }
        }
        try {
            return block()
        } finally {
            synchronized(permitLock) { wikimediaFree++ }
            wikimediaCond.signalAll()
        }
    }

    companion object {
        const val WIKIMEDIA_CONCURRENT = 3
        const val OTHER_HOSTS = 32

        fun host(url: String): String = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').lowercase()

        private fun wikimediaHost(h: String) = h.endsWith(".wikimedia.org") || h == "www.wikidata.org" || h.endsWith(".wikipedia.org")
    }
}
