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
}
