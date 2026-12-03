package net.seilent.funekit.screens.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FailWordsTest {
    @Test
    fun oneTitledFailNamesTheSongWithAStop() {
        assertEquals("(funeOS player/ui/app.cpp fail_text :22003-22008, v0.4.5)", "Can't play Night Run.", failText(1, "Night Run"))
        assertEquals("a title ending in a stop takes no second", "Can't play Night Run!", failText(1, "Night Run!"))
        assertEquals("one song with no title", "Can't play 1 song.", failText(1, ""))
    }

    @Test
    fun aTitleEndingInAStopBehindAQuoteTakesNoSecondStop() {
        val why = "(funeOS player/ui/app.cpp sentence_end :21981-22001, v0.4.5)"
        assertTrue("a stop behind a closing quote ends the sentence $why", sentenceEnd("\"Night Run.\""))
        assertTrue("behind closing marks one inside another", sentenceEnd("(Night Run?)」"))
        assertTrue("a full width stop", sentenceEnd("夜の走り。"))
        assertFalse("a quote with no stop", sentenceEnd("\"Night Run\""))
        assertEquals("Can't play \"Night Run.\"", failText(1, "\"Night Run.\""))
    }

    @Test
    fun twoFailsCountSongs() {
        assertEquals("Can't play 2 songs.", failText(2, "Night Run"))
        assertEquals("Can't play 12 songs.", failText(12, ""))
    }
}
