package net.seilent.funekit.core

object SectionRows {
    val titles = listOf("The Bellows", "abacus", "Zed", "5 Seconds", "あおぞら", "雲の海")

    fun sorted(): List<String> = Section.sorted(titles) { it }.map { it.first }
}
