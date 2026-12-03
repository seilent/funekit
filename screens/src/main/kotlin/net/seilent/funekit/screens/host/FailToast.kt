package net.seilent.funekit.screens.host

import net.seilent.funekit.api.PlayFails
import net.seilent.funekit.kit.Toast

internal data class FailWords(val n: Int = 0, val run: Int = 0, val mounts: Int = 0, val title: String = "")

private val CLOSES = listOf(
    "\"", "'", ")", "]", "}", "’", "”", "»", "›", "」", "』", "】", "〕", "〉", "》",
    "）", "］", "｝", "＂", "＇",
)

private val ENDS = listOf(".", "!", "?", "…", "。", "！", "？")

internal fun sentenceEnd(s: String): Boolean {
    var t = s
    while (true) {
        val c = CLOSES.firstOrNull { t.endsWith(it) } ?: break
        t = t.dropLast(c.length)
    }
    return ENDS.any { t.endsWith(it) }
}

internal fun failText(n: Int, title: String): String =
    if (n == 1 && title.isNotEmpty()) "Can't play $title" + (if (sentenceEnd(title)) "" else ".") else "Can't play $n" + if (n == 1) " song." else " songs."

class FailToast {
    private var based = false
    private var seen = 0
    private var cardSeen = 0
    private var up = false
    private var shows = 0
    private var end = 0L
    private var shown = FailWords()
    private var owed = FailWords()
    private var wait = false
    private var swap = false
    private var held = FailWords()
    private var added = 0

    val active: Boolean get() = up || owed.n > 0 || wait

    fun read(f: PlayFails, mounted: Boolean, mounts: Int, toast: Toast, now: Long) {
        if (!based) {
            based = true
            seen = f.seq
            cardSeen = f.cardSeq
            return
        }
        val card = f.cardSeq - cardSeen
        var n = f.seq - seen
        seen = f.seq
        cardSeen = f.cardSeq
        if (!mounted) n -= card
        if (n <= 0) return
        val w = FailWords(n, f.run, mounts, if (mounted || !f.card) f.title else "")
        if (up && toast.shows == shows && toast.showing(now)) {
            var u = if (swap) held else shown
            if (f.run == u.run) {
                u = u.copy(n = u.n + n)
            } else {
                if (n > f.runN) owe(FailWords(n - f.runN, u.run, w.mounts, ""))
                u = FailWords(f.runN, f.run, w.mounts, w.title)
            }
            added += n
            swap = true
            hold(u)
            return
        }
        owe(w)
        if (wait && !swap) hold(owed)
    }

    private fun owe(w: FailWords) {
        owed = FailWords(owed.n + w.n, w.run, if (owed.n == 0) w.mounts else owed.mounts, w.title)
    }

    private fun hold(w: FailWords) {
        held = w
        wait = true
    }

    private fun show(w: FailWords, toast: Toast, now: Long, fits: (String) -> Boolean) {
        var s = failText(w.n, w.title)
        if (w.n == 1 && w.title.isNotEmpty() && !sentenceEnd(w.title) && !fits(s)) s = s.dropLast(1)
        toast.show(now, s, "", typed = true)
        shown = w
        shows = toast.shows
        end = toast.holdEnd()
        up = true
    }

    fun tick(toast: Toast, blocked: Boolean, canDraw: Boolean, mounts: Int, now: Long, fits: (String) -> Boolean) {
        if (up) {
            val ours = toast.shows == shows && toast.visible(now)
            if (!ours || blocked) {
                if (ours) toast.hide()
                up = false
                if (now < end) owe(shown)
            } else if (!toast.showing(now)) {
                up = false
            } else {
                end = toast.holdEnd()
            }
        }
        val free = canDraw && !toast.visible(now)
        if (owed.n > 0 && !wait) {
            if (mounts != owed.mounts) owed = FailWords() else if (free) hold(owed)
        }
        if (!wait) return
        wait = false
        val moved = mounts != held.mounts
        if (swap) {
            val a = added
            added = 0
            swap = false
            if (moved) return
            if (up && toast.shows == shows && toast.showing(now)) show(held, toast, now, fits) else owe(FailWords(a, held.run, held.mounts, held.title))
            return
        }
        if (moved) {
            owed = FailWords()
        } else if (canDraw && !toast.visible(now)) {
            show(owed, toast, now, fits)
            owed = FailWords()
        }
    }

    fun cardOut(toast: Toast, now: Long) {
        owed = FailWords()
        wait = false
        swap = false
        added = 0
        if (shows != 0 && toast.shows == shows && toast.visible(now)) toast.hide()
        up = false
    }

    fun busy(toast: Toast, now: Long): Boolean = (shows != 0 && toast.shows == shows && toast.visible(now)) || owed.n > 0 || wait
}
