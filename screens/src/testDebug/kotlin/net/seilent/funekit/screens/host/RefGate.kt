package net.seilent.funekit.screens.host

import kotlinx.coroutines.CompletableDeferred
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.api.Library
import net.seilent.funekit.api.LibraryView
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class RefGate(private val pictures: Map<ArtRef, ByteArray>) {
    private val holds = ConcurrentHashMap<ArtRef, CompletableDeferred<Unit>>()
    val entered: MutableList<ArtRef> = CopyOnWriteArrayList()
    val ended: MutableList<ArtRef> = CopyOnWriteArrayList()

    fun hold(ref: ArtRef) {
        holds[ref] = CompletableDeferred()
    }

    fun release(ref: ArtRef) {
        holds.remove(ref)?.complete(Unit)
    }

    private fun gated(v: LibraryView): LibraryView = object : LibraryView by v {
        override suspend fun art(ref: ArtRef, maxSide: Int): ByteArray {
            entered += ref
            holds[ref]?.await()
            ended += ref
            return pictures.getValue(ref)
        }
    }

    fun library(l: Library): Library = object : Library by l {
        override fun view(): LibraryView = gated(l.view())

        override fun view(generation: Long): LibraryView = gated(l.view(generation))
    }
}
