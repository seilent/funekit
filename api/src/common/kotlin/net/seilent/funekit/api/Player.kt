package net.seilent.funekit.api

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

enum class Repeat { Off, All, One }

data class PlayerCaps(val sleep: Boolean = false, val endArm: Boolean = false, val speeds: List<Int> = emptyList())

data class PlayRequest(val id: Long, val track: Long)

data class BookSpot(val track: Long, val ms: Long, val speed: Int)

interface Player {
    val state: StateFlow<PlayerState>
    val events: SharedFlow<EngineEvent>
    val caps: PlayerCaps get() = PlayerCaps()

    suspend fun play(ids: List<Long>, index: Int, posMs: Long)
    suspend fun play(listing: Listing, generation: Long, index: Int, posMs: Long, shuffle: Boolean = false)
    suspend fun toggle()
    suspend fun pause()
    suspend fun resume()
    suspend fun next()
    suspend fun prev()
    suspend fun seek(ms: Long)
    suspend fun stop()

    suspend fun enqueue(ids: List<Long>): Int
    suspend fun enqueue(listing: Listing, generation: Long): Int
    suspend fun playNext(ids: List<Long>): Int
    suspend fun playNext(listing: Listing, generation: Long): Int
    suspend fun move(from: Int, to: Int, revision: Long)
    suspend fun remove(index: Int, revision: Long)
    suspend fun playAt(index: Int, revision: Long)
    suspend fun playNextAt(slot: Int, revision: Long)
    suspend fun clear()
    suspend fun shuffle(on: Boolean)
    suspend fun repeat(mode: Repeat)
    suspend fun skip(ms: Long): Unit = throw UnsupportedOperationException()
    suspend fun speed(pct: Int): Unit = throw UnsupportedOperationException()
    suspend fun spot(album: Long): BookSpot? = throw UnsupportedOperationException()
    suspend fun sleep(minutes: Int): Unit = throw UnsupportedOperationException()
    suspend fun endOfTrack(): Unit = throw UnsupportedOperationException()
    suspend fun playService(id: Long): Unit = throw UnsupportedOperationException()
    suspend fun request(tracks: TrackSet, index: Int, shuffle: Boolean = false): PlayRequest? = null
    suspend fun commit(request: Long): Boolean = false
    suspend fun veto(request: Long) {}
}
