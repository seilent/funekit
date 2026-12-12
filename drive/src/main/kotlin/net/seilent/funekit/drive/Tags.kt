package net.seilent.funekit.drive

import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull

private const val SCROLL_MORE = "more"

private class Found(val tag: String, val rect: Rect, val scroll: String?, val plain: Boolean, val parent: Found?, val layer: String?, val kept: Boolean) {
    val texts = ArrayList<String>()
    val inner = ArrayList<Found>()
}

object Tags {
    fun read(root: View, page: String, layers: Set<String>, keep: (String) -> Boolean = { false }): List<DriveNode> {
        tagScope = TagScope(page, layers)
        val s = IntArray(2)
        val w = IntArray(2)
        root.getLocationOnScreen(s)
        root.getLocationInWindow(w)
        val all = ArrayList<Found>()
        views(root, Offset((s[0] - w[0]).toFloat(), (s[1] - w[1]).toFloat()), layers, keep, all)
        val absorbs = all.filter { f -> f.inner.all { it.plain && it.inner.isEmpty() } }.toSet()
        val kept = all.filter { it.parent !in absorbs }
        val ids = kept.map { tagId(it.tag) }
        val twice = ids.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        return kept.zip(ids).filter { it.second !in twice }.map { (f, id) ->
            val under = generateSequence(f.parent) { it.parent }.map { tagId(it.tag) }.toList()
            DriveNode(id, f.texts.joinToString("\n"), null, f.scroll?.let { mapOf(SCROLL to it) }.orEmpty(), f.rect, f.scroll != null, f.tag, f.layer, under)
        }
    }

    private fun views(v: View, off: Offset, layers: Set<String>, keep: (String) -> Boolean, all: MutableList<Found>) {
        if (v is RootForTest) walk(v.semanticsOwner.unmergedRootSemanticsNode, null, off, layers, keep, all)
        if (v is ViewGroup) for (i in 0 until v.childCount) views(v.getChildAt(i), off, layers, keep, all)
    }

    private fun walk(n: SemanticsNode, parent: Found?, off: Offset, layers: Set<String>, keep: (String) -> Boolean, all: MutableList<Found>) {
        if (!n.layoutInfo.isPlaced) return
        val c = n.config
        val words = (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + listOfNotNull(c.getOrNull(SemanticsProperties.EditableText)?.text)).filter { it.isNotEmpty() }
        val tag = c.getOrNull(SemanticsProperties.TestTag)
        val here = if (tag == null) {
            parent
        } else {
            val layer = tag.substringBefore('.').takeIf { it in layers } ?: parent?.layer
            val acts = c.contains(SemanticsActions.OnClick) || c.contains(SemanticsActions.OnLongClick) || c.contains(SemanticsActions.ScrollBy)
            val plain = c.contains(SemanticsProperties.Text) && !acts
            val scroll = c.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let {
                when {
                    it.maxValue() <= 0f -> SCROLL_FITS
                    it.value() >= it.maxValue() -> SCROLL_END
                    it.value() <= 0f -> SCROLL_START
                    else -> SCROLL_MORE
                }
            }
            Found(tag, n.boundsInWindow.translate(off), scroll, plain, parent, layer, keep(tag)).also {
                parent?.inner?.add(it)
                all += it
            }
        }
        var f = if (words.isEmpty()) null else here
        while (f != null) {
            if (f.kept) f.texts += words
            f = f.parent
        }
        for (ch in n.children) walk(ch, here, off, layers, keep, all)
    }
}
