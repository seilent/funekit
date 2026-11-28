package net.seilent.funekit.artist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException

class AutoEqIndexTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val time = FakeTime()
    private val logs = ArrayList<String>()
    private val readme get() = Fixtures().get("${AutoEqIndex.BASE}/README.md", emptyMap()).text

    private fun index(http: Http, dir: File = tmp.root) =
        AutoEqIndex(dir, http, TEST_AGENT, clock = { time.now }, sleep = time.sleep, mono = { time.now }, log = { logs += it })

    @Test
    fun listAndProfile() {
        val f = Fixtures()
        val ix = index(f)
        val hits = ix.list().filter("hd 650").map { it.entry }
        assertEquals(6, hits.size)
        assertEquals("Sennheiser HD 650", hits[0].name)
        assertEquals("Sennheiser HD 650 (2020, worn earpads)", hits[2].name)
        assertEquals(
            "${AutoEqIndex.BASE}/crinacle/GRAS%2043AG-7%20over-ear/Sennheiser%20HD%20650%20(2020,%20worn%20earpads)/Sennheiser%20HD%20650%20(2020,%20worn%20earpads)%20ParametricEQ.txt",
            hits[2].url,
        )
        assertTrue(ix.profile(hits[0])!!.startsWith("Preamp: -6.1 dB"))
        assertEquals(listOf("SA02", "SA03", "SA05").map { "1Custom $it" }, ix.list().filter("1custom").map { it.entry.name })
        assertEquals(1, f.calls.count { it.endsWith("/README.md") })
        assertEquals(emptyList<String>(), f.missing)
        assertTrue(f.agents.all { it == "funecomp/0.1.0 (https://github.com/seilent/funecomp)" })
    }

    @Test
    fun indexCachedThirtyDays() {
        val f = Fixtures()
        index(f).list()
        File(tmp.root, AutoEqIndex.INDEX).setLastModified(time.now)
        time.now += AutoEqIndex.MAX_AGE_MS - 1
        assertEquals(6, index(f).list().filter("hd 650").size)
        assertEquals(1, f.calls.size)
        time.now += 1
        index(f).list()
        assertEquals(2, f.calls.size)
    }

    @Test
    fun listHeldInMemoryThirtyDays() {
        val f = Fixtures()
        val ix = index(f)
        val first = ix.list()
        File(tmp.root, AutoEqIndex.INDEX).delete()
        time.now += AutoEqIndex.MAX_AGE_MS - 1
        assertTrue(first === ix.list())
        assertEquals(1, f.calls.size)
    }

    @Test
    fun staleIndexUsedWhenOffline() {
        index(Fixtures()).list()
        time.now += AutoEqIndex.MAX_AGE_MS * 2
        val down = Http { url, _ -> throw IOException("offline $url") }
        assertEquals(6, index(down).list().filter("hd 650").size)
    }

    @Test(expected = IOException::class)
    fun noIndexOfflineThrows() {
        index(Http { url, _ -> throw IOException("offline $url") }).list()
    }

    @Test
    fun aFetchedIndexThatCannotBeSavedIsListedAndLoggedAndTheOldFileKept() {
        val f = File(tmp.root, AutoEqIndex.INDEX)
        val old = "- [Old One](./oratory1990/over-ear/Old%20One)\n"
        f.writeText(old)
        f.setLastModified(time.now)
        time.now += AutoEqIndex.MAX_AGE_MS
        val t = File(tmp.root, "${AutoEqIndex.INDEX}.tmp").also { it.mkdir() }
        val why = assertThrows(FileNotFoundException::class.java) { FileOutputStream(t) }
        assertEquals(6, index(Fixtures()).list().filter("hd 650").size)
        assertEquals(1, logs.size)
        assertEquals("autoeq index not saved: write index.md.tmp, $why", logs[0])
        assertEquals(old, f.readText())
        t.delete()
        index(Fixtures()).list()
        assertEquals(readme, f.readText())
        assertEquals(1, logs.size)
    }

    @Test
    fun anIndexThatCannotRenameIsListedAndLoggedAndLeavesWhatIsThere() {
        val f = File(tmp.root, AutoEqIndex.INDEX).also { it.mkdir() }
        assertEquals(6, index(Fixtures()).list().filter("hd 650").size)
        assertEquals(listOf("autoeq index not saved: rename index.md.tmp"), logs)
        assertTrue(f.isDirectory)
        assertFalse(File(tmp.root, "${AutoEqIndex.INDEX}.tmp").exists())
        f.delete()
        index(Fixtures()).list()
        assertEquals(readme, f.readText())
    }
}
