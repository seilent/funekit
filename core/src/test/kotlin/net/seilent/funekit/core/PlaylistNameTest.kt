package net.seilent.funekit.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistNameTest {
    @Test
    fun eachRuleOfTheNameCheckIsARow() {
        val rows = listOf(
            "Late Drive" to true,
            "a".repeat(64) to true,
            "a".repeat(65) to false,
            "ア".repeat(21) + "a" to true,
            "ア".repeat(21) + "ab" to false,
            "" to false,
            "Drive \uD834" to false,
            "\uDD1E Drive" to false,
            "Drive 𝄞" to true,
            " Drive" to false,
            "Drive " to false,
            ".Drive" to false,
            "Drive." to false,
            "\u3000Drive" to true,
            "Drive\u3000" to true,
            "Dr.ive" to true,
            "tab\there" to false,
            "nl\nhere" to false,
            "del\u007fhere" to false,
            "a/b" to false,
            "a\\b" to false,
            "a:b" to false,
            "a*b" to false,
            "a?b" to false,
            "a\"b" to false,
            "a<b" to false,
            "a>b" to false,
            "a|b" to false,
            "con" to false,
            "CON" to false,
            "Prn" to false,
            "aux" to false,
            "nul" to false,
            "con.list" to false,
            "nul.a.b" to false,
            "con x" to true,
            "console" to true,
            "ｃｏｎ" to true,
            "com1" to false,
            "COM9" to false,
            "lpt1" to false,
            "Lpt9.x" to false,
            "com0" to true,
            "com10" to true,
            "lpt" to true,
            "comA" to true,
        )
        for ((name, ok) in rows) assertEquals(name, ok, PlaylistName.ok(name))
    }
}
