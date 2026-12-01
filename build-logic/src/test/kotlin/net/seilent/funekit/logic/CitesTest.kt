package net.seilent.funekit.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CitesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val vendored = File("../tokens/funeos").canonicalFile

    private val literals = listOf(File("../kit/literals.txt").canonicalFile, File("../screens/literals.txt").canonicalFile)

    private fun hash(c: Char) = c.toString().repeat(HASH)

    private fun pair(commit: String = AT, rows: List<String> = listOf(ROW_CITE, RANGE_CITE), cites: List<String> = listOf(ROW_CITE, RANGE_CITE)): Pair<File, List<File>> {
        val root = tmp.newFolder()
        File(root, "SOURCE").writeText("from funeOS test\ncommit $AT\n${hash('a')} player/ui/rows.cpp\nset ${hash('b')}\n")
        File(root, "CITES").writeText("commit $commit\n" + rows.joinToString("") { "$it ${hash('c')}\n" })
        val lit = File(root, "literals.txt").also { f -> f.writeText(cites.joinToString("") { "kit/src/main/kotlin/A.kt Site 3 fos $it the row\n" }) }
        return root to listOf(lit)
    }

    @Test
    fun aCiteWithNoRowFailsTheCheck() {
        val (root, lit) = pair(rows = listOf(ROW_CITE))
        val e = assertThrows(GenException::class.java) { Cites.check(root, lit) }
        assertTrue(e.message, e.message!!.contains(RANGE_CITE))
    }

    @Test
    fun aRowWithNoCiteFailsTheCheck() {
        val (root, lit) = pair(cites = listOf(ROW_CITE))
        val e = assertThrows(GenException::class.java) { Cites.check(root, lit) }
        assertTrue(e.message, e.message!!.contains(RANGE_CITE))
    }

    @Test
    fun aCitesFileAtAnotherCommitFailsTheCheck() {
        val (root, lit) = pair(commit = "1".repeat(COMMIT))
        val e = assertThrows(GenException::class.java) { Cites.check(root, lit) }
        assertTrue(e.message, e.message!!.contains(AT))
        val (same, sameLit) = pair()
        Cites.check(same, sameLit)
    }

    @Test
    fun theVendoredPairPasses() {
        Cites.check(vendored, literals)
        assertEquals(Gen.source(vendored).commit, Cites.read(File(vendored, "CITES")).commit)
        assertEquals(Cites.cites(literals), Cites.read(File(vendored, "CITES")).cites)
    }

    private companion object {
        const val HASH = 64
        const val COMMIT = 40
        val AT = "f".repeat(COMMIT)
        const val ROW_CITE = "player/ui/rows.cpp:12"
        const val RANGE_CITE = "player/ui/rows.cpp:20-24"
    }
}
