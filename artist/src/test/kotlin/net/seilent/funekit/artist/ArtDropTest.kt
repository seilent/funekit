package net.seilent.funekit.artist

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.CRC32

class ArtDropTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val glass = "name:glass orchard"
    private val velvet = "name:velvet lantern"
    private val paper = "name:paper comet"
    private val dir by lazy { tmp.newFolder("art") }
    private val cache by lazy { ArtCache(dir) }
    private val one = byteArrayOf(1, 2, 3)

    private fun hit(key: String, name: String, at: Long = 1, source: ByteArray = byteArrayOf(8)) =
        cache.putHit(ArtCache.Entry(key, name, null, Sources.DEEZER, null, "https://e/$at.jpg", at, "$at"), source)

    private fun render(key: String) = cache.putRendered(key, 240, 320, one)

    private fun crc(b: ByteArray) = CRC32().apply { update(b) }.value

    private fun hashOf(k: String) = java.security.MessageDigest.getInstance("SHA-1").digest(k.toByteArray()).joinToString("") { "%02x".format(it) }.take(20)

    private fun stuck(name: String) = File(dir, name).also {
        assertTrue(it.mkdir())
        File(it, "x").writeBytes(one)
    }

    private fun stuckSource(key: String): File {
        assertTrue(File(dir, "${hashOf(key)}.src").delete())
        return stuck("${hashOf(key)}.src")
    }

    @Test
    fun aDropThatCannotDeleteAFileThrowsAndKeepsTheHit() {
        hit(glass, "Glass Orchard")
        render(glass)
        stuck("${hashOf(glass)}.360x480.jpg")
        val e = assertThrows(StoreException::class.java) { cache.drop(glass) }
        assertEquals("delete ${hashOf(glass)}.360x480.jpg", e.message)
        assertNotNull("the hit stands", ArtCache(dir).hit(glass))
        assertTrue(crc(one) in ArtCache(dir).crcs(glass))
    }

    @Test
    fun aHitOverAFileThatCannotBeDeletedThrowsAndKeepsTheOldHit() {
        hit(glass, "Glass Orchard", 1, byteArrayOf(8))
        stuck("${hashOf(glass)}.360x480.jpg")
        val e = assertThrows(StoreException::class.java) { hit(glass, "Glass Orchard", 2, byteArrayOf(7)) }
        assertEquals("delete ${hashOf(glass)}.360x480.jpg", e.message)
        assertArrayEquals("the old source stands", byteArrayOf(8), ArtCache(dir).source(glass))
        assertEquals(1L, ArtCache(dir).hit(glass)!!.at)
    }

    @Test
    fun aSourceClearThatCannotDeleteAFileThrowsWithEveryHitInPlace() {
        hit(glass, "Glass Orchard")
        render(glass)
        hit(velvet, "Velvet Lantern")
        render(velvet)
        cache.putMiss(paper, 1, setOf(Sources.DEEZER, Wikimedia.SOURCE), Size(240, 320))
        val last = dir.listFiles { f -> f.name.endsWith(".meta") }!!.last().name.substringBefore('.')
        val s = stuck("$last.360x480.jpg")
        val e = assertThrows(StoreException::class.java) { cache.clearSource(Sources.DEEZER) }
        assertEquals("delete $last.360x480.jpg", e.message)
        assertEquals(setOf(Wikimedia.SOURCE), ArtCache(dir).miss(paper)!!.sources)
        for (k in listOf(glass, velvet)) assertNotNull("every hit stands", ArtCache(dir).hit(k))
        assertTrue(s.deleteRecursively())
        assertEquals(setOf(glass, velvet), ArtCache(dir).clearSource(Sources.DEEZER).map { it.key }.toSet())
    }

    @Test
    fun aClearAllThatCannotDeleteAFileThrowsAndKeepsEveryHit() {
        hit(glass, "Glass Orchard")
        render(glass)
        stuck("${hashOf(glass)}.360x480.jpg")
        val e = assertThrows(StoreException::class.java) { cache.clearAll() }
        assertEquals("delete ${hashOf(glass)}.360x480.jpg", e.message)
        assertNotNull("the hit stands", ArtCache(dir).hit(glass))
    }

    @Test
    fun aClearAllThatCannotDeleteAFileForgetsWhatItRemoved() {
        cache.putMbid("Glass Orchard", "11111111-2222-4333-8444-555555555555", 1)
        cache.putBare("Velvet Lantern", "66666666-7777-4888-9999-000000000000", 1)
        hit(paper, "Paper Comet")
        assertNotNull(cache.mbid("Glass Orchard"))
        assertNotNull(cache.bare("Velvet Lantern"))
        assertEquals(listOf(paper), cache.entries().map { it.key })
        stuck("0000000000000000000a.meta")
        val e = assertThrows(StoreException::class.java) { cache.clearAll() }
        assertEquals("delete 0000000000000000000a.meta", e.message)
        assertNull("the cleared name is gone", cache.mbid("Glass Orchard"))
        assertNull("the cleared bare name is gone", cache.bare("Velvet Lantern"))
        assertTrue("the cleared listing is gone", cache.entries().isEmpty())
    }

    @Test
    fun aSourceClearThatCannotDeleteASourceReturnsTheHitOnItsRerun() {
        hit(glass, "Glass Orchard")
        render(glass)
        val s = stuckSource(glass)
        val seen = HashMap<String, Set<Long>>()
        val e = assertThrows(StoreException::class.java) { cache.clearSource(Sources.DEEZER) { x, c -> seen[x.key] = c } }
        assertEquals("delete ${hashOf(glass)}.src", e.message)
        assertTrue(s.deleteRecursively())
        val seen2 = HashMap<String, Set<Long>>()
        val gone = ArtCache(dir).clearSource(Sources.DEEZER) { x, c -> seen2[x.key] = c }
        assertEquals("the rerun returns the hit", listOf(glass), gone.map { it.key })
        assertEquals("the rerun passes the hit to seen", setOf(crc(one)), seen2[glass])
    }

    @Test
    fun aClearAllThatCannotDeleteASourceReturnsTheHitOnItsRerun() {
        hit(glass, "Glass Orchard")
        render(glass)
        val s = stuckSource(glass)
        val seen = HashMap<String, Set<Long>>()
        val e = assertThrows(StoreException::class.java) { cache.clearAll { x, c -> seen[x.key] = c } }
        assertEquals("delete ${hashOf(glass)}.src", e.message)
        assertTrue(s.deleteRecursively())
        val seen2 = HashMap<String, Set<Long>>()
        val gone = ArtCache(dir).clearAll { x, c -> seen2[x.key] = c }
        assertEquals("the rerun returns the hit", listOf(glass), gone.map { it.key })
        assertEquals("the rerun passes the hit to seen", setOf(crc(one)), seen2[glass])
    }

    @Test
    fun aFileGoneBetweenItsListingAndItsDeleteIsNoFailure() {
        hit(glass, "Glass Orchard")
        render(glass)
        hit(velvet, "Velvet Lantern")
        render(velvet)
        var first: String? = null
        val gone = cache.clearSource(Sources.DEEZER) { x, _ ->
            val k = first
            if (k == null) {
                first = x.key
            } else {
                assertTrue("premise: the first hit's render went after its listing", File(dir, "${hashOf(k)}.240x320.jpg").delete())
            }
        }
        assertEquals(setOf(glass, velvet), gone.map { it.key }.toSet())
        assertTrue(dir.listFiles()!!.none { it.name.startsWith(hashOf(glass)) || it.name.startsWith(hashOf(velvet)) })
    }

    @Test
    fun aClearThatCannotDeleteAFileThrowsAndForgetsWhatItRemoved() {
        cache.putMbid("Glass Orchard", "11111111-2222-4333-8444-555555555555", 1)
        cache.putBare("Velvet Lantern", "66666666-7777-4888-9999-000000000000", 1)
        hit(paper, "Paper Comet")
        render(paper)
        assertNotNull(cache.mbid("Glass Orchard"))
        assertNotNull(cache.bare("Velvet Lantern"))
        assertEquals(listOf(paper), cache.entries().map { it.key })
        stuck("0000000000000000000a.meta")
        val e = assertThrows(StoreException::class.java) { cache.clear() }
        assertEquals("delete 0000000000000000000a.meta", e.message)
        assertNull("the cleared name is gone", cache.mbid("Glass Orchard"))
        assertNull("the cleared bare name is gone", cache.bare("Velvet Lantern"))
        assertTrue("the cleared listing is gone", cache.entries().isEmpty())
        assertNull("the hit's source went before the meta", ArtCache(dir).hit(paper))
    }
}
