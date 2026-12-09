package net.seilent.funekit.logic

import java.io.File

object Fence {
    val allowed = listOf(
        "net.seilent.funekit", "kotlin", "kotlinx.coroutines", "java", "android",
        "androidx.compose.runtime", "androidx.compose.ui", "androidx.compose.foundation", "androidx.compose.animation",
        "androidx.activity", "androidx.core", "androidx.lifecycle", "androidx.window",
        "org.hipparchus.random.MersenneTwister", "org.apache.commons.rng.UniformRandomProvider",
    )
    val commonAllowed = listOf(
        "net.seilent.funekit", "kotlin", "kotlinx.coroutines", "kotlinx.atomicfu.locks", "kotlinx.io",
        "androidx.compose.runtime", "androidx.compose.ui", "androidx.compose.foundation", "androidx.compose.animation",
    )
    val commonDenied = listOf(
        "kotlin.jvm", "androidx.compose.ui.platform.LocalContext", "androidx.compose.ui.platform.LocalView",
        "androidx.compose.ui.graphics.nativeCanvas", "androidx.compose.ui.graphics.asAndroidBitmap",
        "androidx.compose.ui.graphics.asImageBitmap", "androidx.activity.compose.LocalActivity",
        "androidx.compose.foundation.systemGestureExclusion", "androidx.compose.foundation.layout.imeAnimationTarget",
    )
    val denied = listOf("androidx.compose.material", "net.seilent.funeplayer", "net.seilent.funecomp")
    val fixtureAllowed = listOf("org.junit", "org.robolectric")
    val fixtured = setOf(":api", ":screens")
    const val FAKE = "net.seilent.funekit.fake"

    fun deniedIn(path: String): List<String> = if (path == ":fake") denied else denied + FAKE

    fun fixtureDeniedIn(path: String): List<String> = if (path == ":screens") denied else deniedIn(path)

    private val importLine = Regex("^import\\s+([A-Za-z0-9_.]+)")

    private fun under(fq: String, prefix: String) = fq == prefix || fq.startsWith("$prefix.")

    fun scan(
        files: List<File>,
        allowed: List<String> = Fence.allowed,
        denied: List<String> = Fence.denied,
        refused: List<String> = emptyList(),
        list: String = "allow",
    ): List<String> {
        val named = denied.map { d -> Regex("(?<![A-Za-z0-9_.])" + Regex.escape(d) + "[A-Za-z0-9_]*\\.") }
        return files.sortedBy { it.path }.flatMap { f ->
            f.readLines().withIndex().flatMap { (i, line) ->
                val at = "${f.name}:${i + 1}"
                val fq = importLine.find(line.trim())?.groupValues?.get(1)
                val bad = ArrayList<String>()
                val star = fq != null && line.trim().endsWith("*") && refused.any { it.substringBeforeLast('.') == fq.removeSuffix(".") }
                if (fq != null && (allowed.none { under(fq, it) } || refused.any { under(fq, it) } || star)) bad += "$at: import $fq is outside the kit $list list"
                for ((d, r) in denied.zip(named)) if (r.containsMatchIn(line)) bad += "$at: names $d"
                bad
            }
        }
    }
}

class KitPinLine(val commit: String, val set: String)

object KitPin {
    val excludes = listOf("**/.git", "**/.git/**", "**/.gitmodules", "**/build", "**/build/**", "**/.gradle", "**/.gradle/**", "**/.kotlin", "**/.kotlin/**", "**/local.properties")

    fun read(f: File): KitPinLine {
        if (!f.isFile) throw GenException("checkKitPin: ${f.name} is missing")
        val m = f.readLines().filter { it.isNotBlank() }.associate { line ->
            val p = line.trim().split(Regex("\\s+"))
            if (p.size != 2 || p[0] !in setOf("commit", "set")) throw GenException("checkKitPin: ${f.name} line '$line' is not commit <sha> or set <sha256>")
            p[0] to p[1]
        }
        val commit = m["commit"] ?: throw GenException("checkKitPin: ${f.name} has no commit line")
        val set = m["set"] ?: throw GenException("checkKitPin: ${f.name} has no set line")
        return KitPinLine(commit, set)
    }
}
