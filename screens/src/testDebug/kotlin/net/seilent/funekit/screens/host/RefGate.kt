package net.seilent.funekit.screens.host

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.api.Busy
import net.seilent.funekit.api.Expired
import net.seilent.funekit.api.Library
import net.seilent.funekit.api.LibraryView
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Page
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class RefGate(private val pictures: Map<ArtRef, ByteArray>, private val other: ByteArray? = null) {
    private val holds = ConcurrentHashMap<ArtRef, CompletableDeferred<Unit>>()
    private val sideHolds = ConcurrentHashMap<Pair<ArtRef, Int>, CompletableDeferred<Unit>>()
    private val pageHolds = ConcurrentHashMap<Listing, CompletableDeferred<Unit>>()
    private val refused: MutableSet<Pair<ArtRef, Int>> = ConcurrentHashMap.newKeySet()
    private val refusedAll: MutableSet<ArtRef> = ConcurrentHashMap.newKeySet()
    private val nothing: MutableSet<Pair<ArtRef, Int>> = ConcurrentHashMap.newKeySet()
    private val asked = ConcurrentHashMap<Pair<ArtRef, Int>, MutableList<Long>>()
    private val waits = ConcurrentHashMap<Pair<ArtRef, Int>, Int>()
    private val busy = ConcurrentHashMap<Pair<ArtRef, Int>, Int>()
    val entered: MutableList<ArtRef> = CopyOnWriteArrayList()
    val ended: MutableList<ArtRef> = CopyOnWriteArrayList()
    val revision = MutableStateFlow(0L)

    @Volatile
    var stale: (Long) -> Boolean = { false }

    fun step() {
        revision.update { it + 1 }
    }

    fun hold(ref: ArtRef) {
        holds[ref] = CompletableDeferred()
    }

    fun release(ref: ArtRef) {
        holds.remove(ref)?.complete(Unit)
    }

    fun hold(ref: ArtRef, side: Int) {
        sideHolds[ref to side] = CompletableDeferred()
    }

    fun release(ref: ArtRef, side: Int) {
        sideHolds.remove(ref to side)?.complete(Unit)
    }

    fun holdPage(listing: Listing) {
        pageHolds[listing] = CompletableDeferred()
    }

    fun releasePage(listing: Listing) {
        pageHolds.remove(listing)?.complete(Unit)
    }

    fun refuse(ref: ArtRef, side: Int) {
        refused += ref to side
    }

    fun refuse(ref: ArtRef) {
        refusedAll += ref
    }

    fun lift(ref: ArtRef, side: Int) {
        refused -= ref to side
    }

    fun lift(ref: ArtRef) {
        refusedAll -= ref
        refused.removeIf { it.first == ref }
    }

    fun none(ref: ArtRef, side: Int) {
        nothing += ref to side
    }

    fun asks(ref: ArtRef, side: Int): List<Long> = asked[ref to side]?.toList().orEmpty()

    fun counts(): Map<Pair<ArtRef, Int>, Int> = asked.mapValues { it.value.size }

    fun waiting(ref: ArtRef, side: Int): Int = waits[ref to side] ?: 0

    fun refusals(ref: ArtRef, side: Int): Int = busy[ref to side] ?: 0

    private fun gated(v: LibraryView): LibraryView = object : LibraryView by v {
        override suspend fun page(listing: Listing, offset: Int, count: Int): Page {
            pageHolds[listing]?.await()
            return v.page(listing, offset, count)
        }

        override suspend fun art(ref: ArtRef, maxSide: Int): ByteArray? {
            val k = ref to maxSide
            asked.computeIfAbsent(k) { CopyOnWriteArrayList() } += v.generation
            entered += ref
            holds[ref]?.await()
            sideHolds[k]?.let { d ->
                waits.merge(k, 1) { a, b -> a + b }
                try {
                    d.await()
                } finally {
                    waits.merge(k, -1) { a, b -> a + b }
                }
            }
            if (stale(v.generation)) throw Expired(v.generation)
            if (ref in refusedAll || k in refused) {
                busy.merge(k, 1) { a, b -> a + b }
                throw Busy()
            }
            if (k in nothing) return null
            ended += ref
            return pictures[ref] ?: other ?: pictures.getValue(ref)
        }
    }

    fun library(l: Library): Library = object : Library by l {
        override val artRevision: StateFlow<Long> get() = revision

        override fun view(): LibraryView = gated(l.view())

        override fun view(generation: Long): LibraryView = gated(l.view(generation))
    }
}
