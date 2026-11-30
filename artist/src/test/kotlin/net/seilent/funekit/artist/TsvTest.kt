package net.seilent.funekit.artist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TsvTest {
    @Test
    fun aFieldWithTabsNewlinesAndBackslashesRoundTripsOnOneLine() {
        val f = "glass\torchard\npaper\\tcomet\\"
        val e = Tsv.escape(f)
        assertEquals("glass\\torchard\\npaper\\\\tcomet\\\\", e)
        assertFalse('\t' in e)
        assertFalse('\n' in e)
        assertEquals(f, Tsv.unescape(e))
    }

    @Test
    fun aCarriageReturnInAFieldStaysOnItsLine() {
        val f = "glass\rorchard"
        assertEquals("the escaped field holds no carriage return", "glass\\rorchard", Tsv.escape(f))
        assertEquals("the field reads back", f, Tsv.unescape(Tsv.escape(f)))
        assertEquals("paper\\rcomet", Tsv.unescape("paper\\\\rcomet"))
    }
}
