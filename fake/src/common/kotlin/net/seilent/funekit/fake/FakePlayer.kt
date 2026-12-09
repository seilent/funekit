package net.seilent.funekit.fake

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.seilent.funekit.api.Anchor
import net.seilent.funekit.api.BookSpot
import net.seilent.funekit.api.EngineEvent
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.PlayFails
import net.seilent.funekit.api.PlayRequest
import net.seilent.funekit.api.Player
import net.seilent.funekit.api.PlayerCaps
import net.seilent.funekit.api.PlayerState
import net.seilent.funekit.api.Refused
import net.seilent.funekit.api.Repeat
import net.seilent.funekit.api.Stale
import net.seilent.funekit.api.TrackSet
import net.seilent.funekit.api.engine.Format
import net.seilent.funekit.api.engine.Output
import kotlin.random.Random

class FakePlayer internal constructor(
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val library: FakeLibrary,
    private val store: Store,
    private val bus: MutableSharedFlow<EngineEvent>,
) : Player {
    private val lock = Mutex()
    private val queue = FakeQueue(Random(SEED))
    private val _state = MutableStateFlow(PlayerState())
    private var end: Job? = null
    private var origin: Listing? = null
    private var stopped = true
    private var idle = false
    private var rep = Repeat.Off
    private var kept = Repeat.Off
    private val spots = HashMap<Long, Spot>()
    private var sleepAt: Long? = null
    private var sleepJob: Job? = null
    private var sleepEnd = false
    private var streamed: Long? = null
    private var fails = PlayFails.NONE
    private var starts = 0
    private var failEdge = true
    private val picks = Random(SEED)
    private var held: FakeRequest? = null
    private var requests = 0L

    override val state: StateFlow<PlayerState> = _state.asStateFlow()
    override val events: SharedFlow<EngineEvent> = bus.asSharedFlow()
    override val caps = PlayerCaps(sleep = true, endArm = true, speeds = if (library.books) SPEEDS else emptyList())

    override suspend fun play(ids: List<Long>, index: Int, posMs: Long) = lock.withLock {
        library.present()
        held = null
        start(ids, index, posMs, null, false)
    }

    override suspend fun play(listing: Listing, generation: Long, index: Int, posMs: Long, shuffle: Boolean) = lock.withLock {
        library.present()
        held = null
        val ids = library.ids(listing, generation)
        val book = (listing as? Listing.AlbumTracks)?.let { library.book(it.album) } ?: return@withLock start(ids, index, posMs, listing, shuffle)
        val (at, ms) = bookStart(book, index, posMs)
        start(ids, at, ms, listing, false, book = true)
    }

    override suspend fun request(tracks: TrackSet, index: Int, shuffle: Boolean): PlayRequest? = lock.withLock {
        library.present()
        held = null
        val ids = library.ids(tracks)
        if (ids.isEmpty()) return@withLock null
        val from = (tracks as? TrackSet.Listed)?.listing
        val book = (from as? Listing.AlbumTracks)?.let { library.book(it.album) }
        val h = if (book != null) {
            val (at, ms) = bookStart(book, index, 0)
            FakeRequest(++requests, ids, at, from, false, ms, true)
        } else {
            val at = when {
                index in ids.indices -> index
                shuffle || queue.shuffle -> picks.nextInt(ids.size)
                else -> 0
            }
            FakeRequest(++requests, ids, at, from, shuffle)
        }
        held = h
        PlayRequest(h.id, ids[h.at])
    }

    override suspend fun commit(request: Long): Boolean = lock.withLock {
        val h = held?.takeIf { it.id == request } ?: return@withLock false
        held = null
        start(h.ids, h.at, h.ms, h.from, h.shuffle, book = h.book)
        true
    }

    override suspend fun veto(request: Long) = lock.withLock {
        if (held?.id == request) held = null
    }

    override suspend fun toggle() = lock.withLock { if (_state.value.playing) halt() else proceed() }

    override suspend fun pause() = lock.withLock { halt() }

    override suspend fun resume() = lock.withLock { proceed() }

    override suspend fun next() = lock.withLock {
        val s = _state.value
        val to = if (queue.slot + 1 < queue.size) queue.slot + 1 else if (s.repeat == Repeat.All && queue.size > 0) 0 else -1
        if (to >= 0) {
            write(true)
            queue.select(to)
            load(0, stopped || s.playing)
        }
    }

    override suspend fun prev() = lock.withLock {
        if (queue.size == 0) return@withLock
        val s = _state.value
        if (!stopped && s.anchor.ms(clock()) >= RESTART_MS) {
            seekTo(0)
            return@withLock
        }
        val to = if (queue.slot > 0) queue.slot - 1 else if (s.repeat == Repeat.All) queue.size - 1 else -1
        if (to < 0) {
            seekTo(0)
            return@withLock
        }
        write(true)
        queue.select(to)
        load(0, stopped || s.playing)
    }

    override suspend fun seek(ms: Long) = lock.withLock { seekTo(ms) }

    override suspend fun stop() = lock.withLock {
        end?.cancel()
        val s = _state.value
        if (s.input == null || stopped) return@withLock
        write(true)
        idle = true
        publish(s.copy(playing = false, anchor = s.anchor.copy(frame = 0, elapsedNanos = clock(), running = false)))
    }

    override suspend fun enqueue(ids: List<Long>) = lock.withLock {
        library.present()
        add(ids, null) { queue.enqueue(ids) }
    }

    override suspend fun enqueue(listing: Listing, generation: Long) = lock.withLock {
        library.present()
        val ids = library.ids(listing, generation)
        add(ids, listing) { queue.enqueue(ids) }
    }

    override suspend fun playNext(ids: List<Long>) = lock.withLock {
        library.present()
        add(ids, null) { queue.playNext(ids) }
    }

    override suspend fun playNext(listing: Listing, generation: Long) = lock.withLock {
        library.present()
        val ids = library.ids(listing, generation)
        add(ids, listing) { queue.playNext(ids) }
    }

    override suspend fun move(from: Int, to: Int, revision: Long) = lock.withLock {
        fresh(revision)
        if (queue.move(from, to)) edited()
    }

    override suspend fun remove(index: Int, revision: Long) = lock.withLock {
        fresh(revision)
        val wasCurrent = index == queue.slot
        if (!queue.remove(index)) return@withLock
        when {
            queue.size == 0 -> reset()
            wasCurrent && stopped -> {
                load(0, false)
                stopped = true
                emit(EngineEvent.QueueChanged)
            }
            wasCurrent -> {
                load(0, _state.value.playing)
                emit(EngineEvent.QueueChanged)
            }
            else -> edited()
        }
    }

    override suspend fun playAt(index: Int, revision: Long) = lock.withLock {
        library.present()
        fresh(revision)
        held = null
        if (index !in 0 until queue.size) return@withLock
        write(true)
        queue.select(index)
        load(0, true)
    }

    override suspend fun playNextAt(slot: Int, revision: Long) = lock.withLock {
        fresh(revision)
        val cur = queue.slot
        if (slot !in 0 until queue.size || slot == cur || slot == cur + 1) return@withLock
        if (queue.move(slot, if (slot < cur) cur else cur + 1)) edited()
    }

    override suspend fun clear() = lock.withLock { reset() }

    override suspend fun shuffle(on: Boolean) = lock.withLock {
        if (queue.book) return@withLock
        val r = queue.revision
        queue.shuffle(on)
        publish(_state.value)
        if (queue.revision != r) emit(EngineEvent.QueueChanged)
    }

    override suspend fun repeat(mode: Repeat) = lock.withLock {
        if (queue.book) return@withLock
        rep = mode
        publish(_state.value)
    }

    override suspend fun skip(ms: Long) = lock.withLock {
        served()
        require(ms in -MAX_SKIP..MAX_SKIP) { "skip $ms" }
        val s = _state.value
        val t = chapter(queue.current)
        if (s.input == null || stopped || t == null) throw Refused()
        val to = s.anchor.ms(clock()) + ms
        if (!queue.book) {
            if (t.ms <= 0 || to < t.ms) return@withLock seekTo(to.coerceAtLeast(0))
            val next = if (queue.slot + 1 < queue.size) queue.slot + 1 else if (s.repeat == Repeat.All) 0 else throw Refused()
            write(false, t.ms)
            queue.select(next)
            return@withLock load(0, s.playing)
        }
        val ids = queue.ids()
        fun ours(i: Int) = chapter(ids.getOrNull(i))?.album == t.album
        fun len(i: Int) = chapter(ids.getOrNull(i))?.ms ?: 0L
        var slot = queue.slot
        var at = to
        while (at < 0 && slot > 0 && ours(slot - 1) && len(slot - 1) > 0) at += len(--slot)
        at = at.coerceAtLeast(0)
        while (len(slot) > 0 && at >= len(slot) && ours(slot + 1)) at -= len(slot++)
        if (len(slot) > 0) at = at.coerceAtMost(len(slot))
        if (slot == queue.slot) return@withLock seekTo(at)
        queue.select(slot)
        load(at, s.playing)
    }

    override suspend fun speed(pct: Int) = lock.withLock {
        served()
        require(pct in SPEEDS) { "speed $pct" }
        val s = _state.value
        val t = chapter(queue.current)
        if (s.input == null || t == null || !stretches(t)) throw Refused()
        val was = spots[t.album]
        val base = was?.takeIf { stopped || idle } ?: Spot(t.id, s.anchor.ms(clock()), was?.speed ?: PERCENT, false, was?.paused)
        spots[t.album] = base.copy(speed = pct)
        publish(s.copy(anchor = frozen(s).copy(running = s.anchor.running, speedPct = pct)))
        schedule()
    }

    override suspend fun spot(album: Long): BookSpot? = lock.withLock {
        served()
        val book = library.book(album) ?: return@withLock null
        val s = _state.value
        val t = chapter(queue.current)
        val p = spots[album]
        if (s.playing && queue.book && t?.album == album) return@withLock BookSpot(t.id, s.anchor.ms(clock()), p?.speed ?: PERCENT)
        p?.takeIf { q -> !q.finished && book.tracks.any { it.id == q.track } }?.let { BookSpot(it.track, it.ms, it.speed) }
    }

    override suspend fun sleep(minutes: Int) = lock.withLock {
        require(minutes in 0..MAX_SLEEP) { "sleep $minutes" }
        sleepJob?.cancel()
        sleepEnd = false
        sleepAt = if (minutes == 0) null else clock() + minutes * MINUTE * MILLI
        sleepJob = sleepAt?.let {
            scope.launch {
                delay(minutes * MINUTE)
                lock.withLock { slept() }
            }
        }
        publish(_state.value)
    }

    override suspend fun playService(id: Long) = lock.withLock {
        if (!library.service(id)) throw Refused()
        start(listOf(id), 0, 0, null, false, id)
    }

    override suspend fun endOfTrack() = lock.withLock {
        if (queue.current == null) throw Refused()
        sleepJob?.cancel()
        sleepJob = null
        sleepAt = null
        sleepEnd = true
        publish(_state.value)
    }

    internal suspend fun route(output: Output) = lock.withLock {
        val s = _state.value
        if (s.route == output) return@withLock
        val input = s.input
        val out = input?.let { outputOf(it, output) }
        if (input != null && out == null) {
            publish(s.copy(route = output))
            load(0, s.playing)
            if (_state.value.input == null) emit(EngineEvent.RouteChanged(output, false))
            return@withLock
        }
        val resampled = input != null && out != null && out.rate != input.rate
        publish(s.copy(route = output, output = out, resampled = resampled))
        emit(EngineEvent.RouteChanged(output, resampled))
        if (input != null && out != null) emit(EngineEvent.FormatChanged(input, out))
    }

    internal suspend fun loseOutput() = lock.withLock {
        val s = _state.value
        if (s.input == null) return@withLock
        end?.cancel()
        write(true)
        publish(s.copy(playing = false, anchor = frozen(s), noOutput = true))
        emit(EngineEvent.OutputLost)
    }

    internal suspend fun routeTimeout() = lock.withLock {
        end?.cancel()
        val s = _state.value
        emit(EngineEvent.RouteTimeout)
        if (s.input != null) {
            write(true)
            publish(s.copy(playing = false, anchor = frozen(s)))
        }
    }

    internal suspend fun xrun() = lock.withLock {
        val s = _state.value.copy(xruns = _state.value.xruns + 1)
        publish(s)
        emit(EngineEvent.Xruns(s.xruns))
    }

    internal suspend fun drop(ids: Set<Long>) = lock.withLock {
        val current = queue.current
        if (!queue.drop(ids)) return@withLock
        when {
            queue.size == 0 -> reset()
            queue.current != current -> {
                load(0, false)
                emit(EngineEvent.QueueChanged)
            }
            else -> edited()
        }
    }

    internal suspend fun unorigin(listing: Listing) = lock.withLock {
        if (origin != listing) return@withLock
        origin = null
        publish(_state.value)
    }

    private fun fresh(revision: Long) {
        if (revision != queue.revision) throw Stale(revision)
    }

    private fun start(ids: List<Long>, index: Int, posMs: Long, from: Listing?, shuffle: Boolean, service: Long? = null, play: Boolean = true, book: Boolean = false) {
        write(true)
        val fromBook = queue.anyBook
        if (book && !fromBook) kept = rep
        if (book) rep = Repeat.Off else if (fromBook) rep = kept
        origin = from
        streamed = service
        sleepEnd = false
        idle = false
        queue.set(ids, index, shuffle, book)
        load(posMs, play)
        emit(EngineEvent.QueueChanged)
    }

    private fun seekTo(ms: Long) {
        val s = _state.value
        if (s.input == null || stopped) return
        val at = ms.coerceIn(0, s.durationMs)
        idle = false
        publish(s.copy(anchor = s.anchor.copy(frame = at * s.anchor.rate / 1000, elapsedNanos = clock(), running = s.playing)))
        write(false, at)
        schedule()
    }

    private fun halt() {
        end?.cancel()
        val s = _state.value
        if (s.input == null || stopped) return
        write(true)
        publish(s.copy(playing = false, anchor = frozen(s)))
    }

    private fun proceed() {
        val s = _state.value
        if (queue.current == null) return
        if (s.input == null || stopped || s.anchor.ms(clock()) >= s.durationMs) return load(0, true)
        stopped = false
        idle = false
        val pos = s.anchor.ms(clock())
        val at = chapter(queue.current)?.takeUnless { s.playing }?.let { stepped(spots[it.album], pos) } ?: pos
        val a = if (at == pos) s.anchor else s.anchor.copy(frame = at * s.anchor.rate / 1000)
        publish(s.copy(playing = true, anchor = a.copy(elapsedNanos = clock(), running = true), noOutput = false))
        if (at != pos) write(false, at)
        schedule()
    }

    private fun add(ids: List<Long>, from: Listing?, edit: () -> Unit): Int {
        if (ids.isEmpty()) return 0
        if (stopped) {
            start(ids, 0, 0, from, false, play = false)
        } else {
            edit()
            edited()
        }
        return ids.size
    }

    private fun edited() {
        publish(_state.value)
        emit(EngineEvent.QueueChanged)
    }

    private fun reset() {
        end?.cancel()
        write(true)
        if (queue.anyBook) rep = kept
        stopped = true
        origin = null
        sleepEnd = false
        streamed = null
        queue.clear()
        publish(_state.value.copy(playing = false, anchor = Anchor.NONE, input = null, output = null, resampled = false))
        emit(EngineEvent.QueueChanged)
    }

    private fun countFail(t: Track) {
        val run = if (failEdge) fails.run + 1 else fails.run
        val runN = if (failEdge) 1 else fails.runN + 1
        failEdge = false
        fails = PlayFails(fails.seq + 1, fails.cardSeq + 1, run, runN, failTitle(t.title, t.file, true), true)
    }

    private fun emit(e: EngineEvent) {
        bus.tryEmit(e)
    }

    private fun publish(s: PlayerState) {
        if (store.queue.revision != queue.revision) store.queued(queue.ids(), queue.revision)
        val current = queue.current
        val service = current?.takeIf { it == streamed }
        val t = chapter(current)
        _state.value = s.copy(
            queueSize = queue.size,
            queueRevision = queue.revision,
            index = queue.slot,
            fails = fails,
            track = current.takeIf { service == null },
            origin = origin,
            shuffle = queue.shuffle,
            repeat = rep,
            book = t != null,
            sleepAtNanos = sleepAt,
            sleepEnd = sleepEnd,
            service = service,
            starts = starts,
            stretch = t != null && stretches(t),
            bookRestMs = t?.takeIf { queue.book }?.let(::rest),
        )
    }

    private fun frame(s: PlayerState): Long {
        val a = s.anchor
        if (!a.running || a.rate <= 0) return a.frame
        val wall = (clock() - a.elapsedNanos).coerceAtLeast(0)
        val t = wall / PERCENT * a.speedPct + wall % PERCENT * a.speedPct / PERCENT
        val f = a.frame + t / NANOS * a.rate + t % NANOS * a.rate / NANOS
        return f.coerceAtMost(a.durationMs * a.rate / 1000)
    }

    private fun frozen(s: PlayerState) = s.anchor.copy(frame = frame(s), elapsedNanos = clock(), running = false)

    internal fun outputOf(input: Format, route: Output): Format? {
        val ceiling = when (route) {
            Output.System -> SYSTEM_CEILING
            Output.Usb -> USB_CEILING
            Output.BitPerfect -> return input
        }
        if (input.rate <= ceiling) return input.copy(channels = maxOf(input.channels, STEREO))
        if (input.channels > STEREO) return null
        for (shift in 1..2) {
            val rate = input.rate shr shift
            if (rate shl shift != input.rate || rate > ceiling) continue
            return if (rate in STANDARD_RATES) Format(rate, input.bits, STEREO) else null
        }
        return null
    }

    private fun inputOf(t: Track): Format =
        if (t.codec == Codec.Dsf) Format(if (t.format.rate % DSD_441 == 0) DSD_PCM_441 else DSD_PCM_48, DSD_PCM_BITS, t.format.channels) else t.format

    private fun load(posMs: Long, playing: Boolean) {
        end?.cancel()
        val was = stopped
        val route = _state.value.route
        var t: Track? = null
        var out: Format? = null
        while (true) {
            val id = queue.current ?: break
            val found = entry(id)
            val o = found?.takeUnless { it.broken }?.let { outputOf(inputOf(it), route) }
            if (found != null && o != null) {
                t = found
                out = o
                break
            }
            if (found?.broken == true) countFail(found)
            emit(EngineEvent.Failed(id, if (found == null) MISSING else if (found.broken) UNREADABLE else ABOVE_CEILING))
            if (queue.slot + 1 >= queue.size) break
            queue.select(queue.slot + 1)
        }
        val s = _state.value
        if (t == null || out == null) {
            stopped = true
            publish(s.copy(playing = false, anchor = Anchor.NONE, input = null, output = null, resampled = false))
            return
        }
        stopped = false
        idle = false
        val input = inputOf(t)
        val resampled = out.rate != input.rate
        val at = posMs.coerceIn(0, t.ms)
        val anchor = Anchor(at * input.rate / 1000, input.rate, clock(), playing, t.ms, speedOf(t))
        if (playing && t.id != streamed && at == 0L) starts++
        publish(s.copy(playing = playing, anchor = anchor, input = input, output = out, resampled = resampled, noOutput = s.noOutput && !playing))
        if (playing || !was) write(false)
        emit(EngineEvent.FormatChanged(input, out))
        emit(EngineEvent.RouteChanged(s.route, resampled))
        if (playing) {
            store.played(t.id)
            if (t.id != streamed) {
                failEdge = true
                emit(EngineEvent.Started(t.id))
            }
        }
        schedule()
    }

    private fun schedule() {
        end?.cancel()
        val s = _state.value
        if (!s.playing || !s.anchor.running) return
        val left = (s.durationMs - s.anchor.ms(clock())).coerceAtLeast(0)
        end = scope.launch {
            delay((left * PERCENT + s.anchor.speedPct - 1) / s.anchor.speedPct)
            lock.withLock { ended() }
        }
    }

    private fun ended() {
        end = null
        val s = _state.value
        val id = queue.current ?: return
        if (id != streamed) emit(EngineEvent.Ended(id))
        val play = !sleepEnd
        sleepEnd = false
        when {
            s.repeat == Repeat.One -> load(0, play)
            queue.slot + 1 < queue.size -> {
                queue.select(queue.slot + 1)
                load(0, play)
            }
            s.repeat == Repeat.All -> {
                queue.select(0)
                load(0, play)
            }
            else -> {
                chapter(id)?.let(::bookEnd)
                stopped = true
                publish(s.copy(playing = false, anchor = s.anchor.copy(frame = 0, elapsedNanos = clock(), running = false)))
            }
        }
    }

    private fun entry(id: Long): Track? = if (id == streamed) Fixture.SERVICE_TRACK else library.track(id)

    private fun served() {
        if (!library.books) throw UnsupportedOperationException()
    }

    private fun chapter(id: Long?): Track? = id?.takeIf { it != streamed }?.let(library::track)?.takeIf { it.book }

    private fun stretches(t: Track): Boolean = t.codec != Codec.Dsf && t.format.rate in STRETCH_RATES && t.format.channels in 1..STEREO

    private fun speedOf(t: Track): Int = if (t.book && stretches(t)) spots[t.album]?.speed ?: PERCENT else PERCENT

    private fun rest(t: Track): Long {
        val ids = queue.ids()
        var sum = 0L
        for (i in queue.slot until ids.size) sum += chapter(ids[i])?.takeIf { it.album == t.album }?.ms ?: break
        return sum
    }

    private fun write(leave: Boolean, ms: Long? = null) {
        val t = chapter(queue.current) ?: return
        if (ms == null && (stopped || idle)) return
        val s = _state.value
        val was = spots[t.album]
        val at = (ms ?: s.anchor.ms(clock())).coerceIn(0, t.ms)
        spots[t.album] = Spot(t.id, at, was?.speed ?: PERCENT, false, if (leave && s.playing) clock() else was?.paused)
    }

    private fun stepped(p: Spot?, ms: Long): Long {
        val paused = p?.paused
        return if (paused == null || clock() - paused >= STEP_AFTER_MS * MILLI) (ms - STEP_BACK_MS).coerceAtLeast(0) else ms
    }

    private fun bookStart(book: Album, index: Int, posMs: Long): Pair<Int, Long> {
        val all = book.tracks
        if (index in all.indices) return index to posMs
        val s = _state.value
        val live = chapter(queue.current)?.takeIf { !stopped && !idle && it.album == book.id }
        if (live != null && s.playing) write(false)
        val p = spots[book.id]
        if (p?.finished == true) return 0 to 0L
        if (live != null) {
            val at = all.indexOfFirst { it.id == live.id }
            val pos = s.anchor.ms(clock())
            return if (at < 0) 0 to 0L else at to (if (s.playing || p == null) pos else stepped(p, pos))
        }
        val at = p?.let { q -> all.indexOfFirst { it.id == q.track } } ?: -1
        return if (p == null || at < 0) 0 to 0L else at to stepped(p, p.ms)
    }

    private fun bookEnd(t: Track) {
        val chapters = library.book(t.album)?.tracks ?: return
        val next = chapters.indexOfFirst { it.id == t.id } + 1
        val last = next >= chapters.size
        val to = chapters[if (last) 0 else next]
        spots[t.album] = Spot(to.id, 0, spots[t.album]?.speed ?: PERCENT, last, clock())
    }

    private fun slept() {
        sleepJob = null
        sleepAt = null
        halt()
        publish(_state.value)
    }

    private companion object {
        const val SEED = 7L
        const val RESTART_MS = 3000L
        const val NANOS = 1_000_000_000L
        const val SYSTEM_CEILING = 96000
        const val USB_CEILING = 384000
        const val STEREO = 2
        const val DSD_441 = 2822400
        const val DSD_PCM_441 = 352800
        const val DSD_PCM_48 = 384000
        const val DSD_PCM_BITS = 24
        val STANDARD_RATES = setOf(32000, 44100, 48000, 64000, 88200, 96000, 176400, 192000, 352800, 384000)
        const val MISSING = "missing"
        const val UNREADABLE = "unreadable"
        const val ABOVE_CEILING = "rate above the ceiling"
        const val PERCENT = 100
        const val MILLI = 1_000_000L
        const val MINUTE = 60_000L
        const val MAX_SLEEP = 24 * 60
        const val MAX_SKIP = 24 * 60 * MINUTE
        const val STEP_BACK_MS = 5000L
        const val STEP_AFTER_MS = 600_000L
        val STRETCH_RATES = 8000..96000
        val SPEEDS = listOf(75, 100, 125, 150, 175, 200)
    }
}

internal fun failTitle(title: String, file: String, card: Boolean): String {
    if (title.isNotEmpty()) return title
    if (!card) return ""
    val name = file.substringAfterLast('/')
    val dot = name.lastIndexOf('.')
    return if (dot > 0) name.substring(0, dot) else name
}

private class FakeRequest(val id: Long, val ids: List<Long>, val at: Int, val from: Listing?, val shuffle: Boolean, val ms: Long = 0, val book: Boolean = false)

private data class Spot(val track: Long, val ms: Long, val speed: Int, val finished: Boolean, val paused: Long?)
