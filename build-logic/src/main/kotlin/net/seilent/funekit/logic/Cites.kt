package net.seilent.funekit.logic

import java.io.File

object Cites {
    private val commit = Regex("^commit ([0-9a-f]{40})$")
    private val row = Regex("^([A-Za-z0-9_][A-Za-z0-9_./-]*:[0-9]+(-[0-9]+)?) [0-9a-f]{64}$")

    class Pins(val commit: String, val cites: Set<String>)

    fun read(f: File): Pins {
        if (!f.isFile) throw GenException("checkCites: ${f.parentFile.name}/${f.name} is missing")
        var at: String? = null
        val cites = LinkedHashSet<String>()
        for ((i, line) in f.readLines().withIndex()) {
            if (line.isBlank()) continue
            if (at == null) {
                at = commit.matchEntire(line)?.groupValues?.get(1) ?: throw GenException("checkCites: ${f.name}:${i + 1} is not the commit line")
                continue
            }
            val m = row.matchEntire(line) ?: throw GenException("checkCites: ${f.name}:${i + 1} is not a cite row")
            if (!cites.add(m.groupValues[1])) throw GenException("checkCites: ${f.name}:${i + 1} repeats ${m.groupValues[1]}")
        }
        return Pins(at ?: throw GenException("checkCites: ${f.name} has no commit line"), cites)
    }

    fun cites(literals: List<File>): Set<String> = literals.flatMap { f ->
        f.readLines().filter { it.isNotBlank() }.mapNotNull { line ->
            val w = line.trim().split(Regex("\\s+"))
            if (w.size > 4 && w[3] == "fos") w[4] else null
        }
    }.toSet()

    fun check(root: File, literals: List<File>) {
        val pins = read(File(root, "CITES"))
        val source = Gen.source(root, "checkCites")
        if (pins.commit != source.commit) throw GenException("checkCites: CITES is at ${pins.commit}, SOURCE at ${source.commit ?: "no commit"}")
        val want = cites(literals)
        val missing = want - pins.cites
        if (missing.isNotEmpty()) throw GenException("checkCites: fos cites with no CITES row, run tools/funeos-sync.sh cites: ${missing.sorted()}")
        val loose = pins.cites - want
        if (loose.isNotEmpty()) throw GenException("checkCites: CITES rows no literals.txt cites: ${loose.sorted()}")
    }
}
