package net.seilent.funekit.artist

import net.seilent.funekit.core.Host
import net.seilent.funekit.core.JvmZone
import net.seilent.funekit.core.PlayEntry
import java.io.File
import java.time.ZoneId
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import kotlin.random.Random

fun ArtCache(dir: File) = ArtCache(dir.path)

fun GalleryStore(dir: File) = GalleryStore(dir.path)

fun FileStore(dir: File) = FileStore(dir.path)

fun ArtCrops(file: File, log: (String) -> Unit = {}) = ArtCrops(file.path, log)

fun ArtPicks(file: File, crops: ArtCrops = ArtCrops(), log: (String) -> Unit = {}) = ArtPicks(file.path, crops, log)

fun ArtBlocks(
    file: File,
    clock: () -> Long = { Host.sys.nowMs() },
    ledger: PushLedger? = null,
    log: (String) -> Unit = {},
) = ArtBlocks(file.path, clock, ledger, log)

fun AutoEqIndex(
    dir: File,
    http: Http,
    agent: Agent,
    clock: () -> Long = { Host.sys.nowMs() },
    sleep: (Long) -> Unit = { Host.sys.sleep(it) },
    mono: () -> Long = { Host.sys.monoMs() },
    log: (String) -> Unit = {},
) = AutoEqIndex(dir.path, http, agent, clock, sleep, mono, log)

fun Lrclib(
    dir: File,
    http: Http,
    agent: Agent,
    enabled: () -> Boolean,
    clock: () -> Long = { Host.sys.nowMs() },
    sleep: (Long) -> Unit = { Host.sys.sleep(it) },
    mono: () -> Long = { Host.sys.monoMs() },
    random: Random = Random.Default,
) = Lrclib(dir.path, http, agent, enabled, clock, sleep, mono, random)

fun OwnRecord(dir: File, service: String, dirSync: (File) -> Unit, log: (String) -> Unit) =
    OwnRecord(dir.path, service, { dirSync(File(it)) }, log)

fun ReadBound(dir: File, service: String, dirSync: (File) -> Unit, log: (String) -> Unit) =
    ReadBound(dir.path, service, { dirSync(File(it)) }, log)

fun ScrobbleQueue(dir: File, dirSync: (File) -> Unit = {}) = ScrobbleQueue(dir.path) { dirSync(File(it)) }

fun Scrobbler(
    dir: File,
    http: Http,
    accounts: () -> Accounts,
    app: AppPair,
    agent: Agent,
    clock: () -> Long = { Host.sys.nowMs() },
    sleep: (Long) -> Unit = { Host.sys.sleep(it) },
    mono: () -> Long = { Host.sys.monoMs() },
    reauth: (String) -> Unit = {},
    dirSync: (File) -> Unit = {},
    lastFmBase: String = LastFm.BASE,
    listenBrainzBase: String = ListenBrainz.BASE,
    zone: () -> ZoneId = { ZoneId.systemDefault() },
    stop: () -> Boolean = { false },
    log: (String) -> Unit = {},
) = Scrobbler(
    dir.path, http, accounts, app, agent, clock, sleep, mono, reauth, { dirSync(File(it)) }, lastFmBase, listenBrainzBase,
    { JvmZone(zone()) }, stop, log,
)

fun Scrobbler.addLog(log: Long, entries: List<PlayEntry>, zone: ZoneId): Long? = addLog(log, entries, JvmZone(zone))

fun ExecutorService.asExec(): Exec = object : Exec {
    override fun execute(run: () -> Unit): Boolean = try {
        this@asExec.execute(run)
        true
    } catch (e: RejectedExecutionException) {
        false
    }
}

fun <T : Any> BrowseFeed(
    decode: (ByteArray) -> T?,
    post: (() -> Unit) -> Unit,
    clock: Clock,
    run: HttpRun,
    factory: ThreadFactory,
    out: BrowseFeed.Out<T>,
    log: (String) -> Unit = {},
    permits: Int = BrowseFeed.PERMITS,
) = BrowseFeed(decode, post, clock, run, ThreadExec(factory), out, log, permits)

private class ThreadExec(private val factory: ThreadFactory) : Exec {
    override fun execute(run: () -> Unit): Boolean {
        factory.newThread { run() }.start()
        return true
    }
}
