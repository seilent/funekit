package net.seilent.funekit.kit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontWeight
import net.seilent.funekit.Kit
import net.seilent.funekit.core.codeAt
import net.seilent.funekit.gen.FontCover

class CoverRun(val start: Int, val end: Int, val covered: Boolean)

object Cover {
    fun has(cp: Int): Boolean = FontCover.face(cp) == FontCover.SELAWIK

    fun runs(text: String): List<CoverRun> {
        val out = mutableListOf<CoverRun>()
        val clusters = Kit.host.text.clusters(text)
        for (k in 0 until clusters.size - 1) {
            val i = clusters[k]
            val next = clusters[k + 1]
            val cp = text.codeAt(i)
            val last = out.lastOrNull()
            val on = if (last != null && bidiIgnorable(cp)) last.covered else has(cp)
            if (last != null && last.covered == on) out[out.lastIndex] = CoverRun(last.start, next, on) else out += CoverRun(i, next, on)
        }
        return out
    }
}

class Covers {
    fun at(w: FontWeight?): Cover = Cover
}

@Composable
fun rememberCovers(): Covers {
    return remember { Covers() }
}
