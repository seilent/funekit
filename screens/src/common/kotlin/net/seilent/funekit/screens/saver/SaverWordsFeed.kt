package net.seilent.funekit.screens.saver

import net.seilent.funekit.core.Lrc
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.SaverWord
import net.seilent.funekit.kit.saver.SaverWords
import net.seilent.funekit.screens.music.nowplaying.LyricsModel
import net.seilent.funekit.screens.music.nowplaying.NowPlayingModel

internal class SaverLyrKey(val on: Boolean, val track: Long?, val lines: List<Lrc.Line>, val plain: List<String>, val dur: Long) {
    fun same(k: SaverLyrKey?): Boolean =
        k != null && on == k.on && track == k.track && lines === k.lines && plain === k.plain && dur == k.dur
}

internal fun saverLyrKey(m: LyricsModel, track: Long?, variant: Boolean, on: Boolean, dur: Long): SaverLyrKey =
    SaverLyrKey(on && m.read(track, variant), m.track, m.lines, m.plain, dur)

internal fun saverWordsOf(m: LyricsModel, track: Long?, variant: Boolean, on: Boolean, dur: Long): SaverWords? = when {
    !on || !m.read(track, variant) -> null
    m.lines.isNotEmpty() -> SaverWords(
        m.lines.map { it.text },
        m.lines.map { it.ms },
        dur,
        m.lines.map { it.endMs.toLong() },
        m.lines.map { l -> l.words.map { SaverWord(it.byte, it.ms) } },
    )
    m.plain.isNotEmpty() -> SaverWords(m.plain, emptyList(), dur)
    else -> null
}

internal class SaverWordsFeed {
    private var key: SaverLyrKey? = null
    private var fed: SaverScenes? = null

    fun feed(e: SaverScenes, np: NowPlayingModel, scene: Boolean, mv: Boolean, known: Boolean, now: Long): Boolean {
        val l = np.lyrics
        val k = saverLyrKey(l, np.shown.track, np.variant, scene || mv, np.shown.durationMs)
        if (e !== fed || !k.same(key)) {
            key = k
            fed = e
            e.setWords(saverWordsOf(l, np.shown.track, np.variant, scene || mv, np.shown.durationMs))
        }
        return e.setMv(mv, known, now)
    }

    fun track(e: SaverScenes): Long? = key?.takeIf { it.on && e === fed }?.track

    fun drop(e: SaverScenes) {
        if (fed === e) fed = null
    }
}

internal fun saverPositionAt(np: NowPlayingModel, t: Long, nanosAt: (Long) -> Long): Long = np.position(t, nanosAt(t))
