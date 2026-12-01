package net.seilent.funekit.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SectionTest {
    private fun letter(title: String, the: Boolean = false) = Section.letter(Section.key(title, the).letter)

    private fun sort(title: String) = Section.key(title).sort

    @Test
    fun funeosLetters() {
        val cases = listOf(
            Triple("abacus", false, "a"), Triple("The Bellows", true, "b"), Triple("The Bellows", false, "t"),
            Triple("99 Lanterns", false, "#"), Triple("Ｚｅｒｏ", false, "z"), Triple("ヨミビト", false, "や"),
            Triple("がっこう", false, "か"), Triple("ｶﾀｶﾅ", false, "か"), Triple("夢に見せる", false, "漢"),
            Triple("안녕", false, "#"), Triple("Élan", false, "e"), Triple("", false, "#"),
        )
        for ((title, the, want) in cases) assertEquals(title, want, letter(title, the))
        assertEquals(38, Section.count)
    }

    @Test
    fun funeosRankOrder() {
        assertTrue(Section.compare(sort("b"), sort("c")) < 0)
        assertTrue(Section.compare(sort("zz"), sort("あ")) < 0)
        assertTrue(Section.compare(sort("わ"), sort("漢")) < 0)
        assertTrue(Section.compare(sort("#1"), sort("a")) < 0)
    }

    @Test
    fun autoEqNames() {
        assertEquals("#", letter("1Custom SA02"))
        assertEquals("#", letter("64 Audio N8"))
        assertEquals("e", letter("écoute Audio TH1"))
        assertEquals("q", letter("qdc Anole VX"))
        assertEquals("r", letter("RØDE NTH-100"))
    }

    @Test
    fun anAccentedTitleTakesItsPlainLetterAndSortsBesideIt() {
        assertEquals("e", letter("Éclat"))
        assertEquals("o", letter("Œuvre Gleam"))
        assertEquals("t", letter("Þunder Fold"))
        assertEquals("#", letter("×Times Four"))
        assertEquals(listOf("Ebb", "Éclat", "Edge"), Section.sorted(listOf("Edge", "Éclat", "Ebb")) { it }.map { it.first })
    }

    @Test
    fun aDigitRunSortsByItsValue() {
        assertEquals(listOf("Track 1", "Track 007", "Track 7", "Track 9", "Track 10"), Section.sorted(listOf("Track 10", "Track 9", "Track 7", "Track 1", "Track 007")) { it }.map { it.first })
        assertEquals("#", letter("10 Rivers"))
        assertTrue(Section.compare(sort("2 Rivers"), sort("10 Rivers")) < 0)
    }

    @Test
    fun funeosTrim() {
        assertEquals("a", letter("\tabc"))
        assertEquals("a", letter(" \u0001abc"))
        assertEquals("#", letter("　zz"))
        assertEquals(sort("abc"), sort(" abc\n"))
    }

    @Test
    fun equalKeysTieByRawNameThenIndex() {
        val names = listOf("abc", "b", "Abc", "abc", "#x")
        val order = Section.sorted(names) { it }
        assertEquals(listOf("#x", "Abc", "abc", "abc", "b"), order.map { it.first })
        assertEquals(listOf(0, 1, 1, 1, 2), order.map { it.second.letter })
        val pairs = Section.sorted(listOf("x" to 1, "x" to 2, "X" to 3)) { it.first }
        assertEquals(listOf(3, 1, 2), pairs.map { it.first.second })
    }

    @Test
    fun firstLandsOnTheNearestPresentLetter() {
        val bytes = byteArrayOf(0, 1, 1, 12, 25)
        assertEquals(0, Section.first(bytes, 0))
        assertEquals(1, Section.first(bytes, 2))
        assertEquals(3, Section.first(bytes, 12))
        assertEquals(4, Section.first(bytes, 37))
        assertEquals(1, Section.first(byteArrayOf(10, 12), 11))
        assertEquals(0, Section.first(ByteArray(0), 5))
    }

    @Test
    fun codePointOrder() {
        assertTrue(Section.compare("ｚ", "🎵") < 0)
        assertTrue(Section.compare("ab", "abc") < 0)
        assertEquals(0, Section.compare("ab", "ab"))
    }
}
