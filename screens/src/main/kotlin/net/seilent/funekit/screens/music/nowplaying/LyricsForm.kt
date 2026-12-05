package net.seilent.funekit.screens.music.nowplaying

enum class LyricsStyle { Text, Mv }

enum class NoSynced { Saver, Text }

enum class LyricsForm { Normal, Text, Mv, Zune }

internal fun lyricsForm(style: LyricsStyle, noSynced: NoSynced, on: Boolean, timed: Boolean, any: Boolean): LyricsForm = when {
    style == LyricsStyle.Text -> if (on && timed) LyricsForm.Text else LyricsForm.Normal
    !on -> LyricsForm.Normal
    timed -> LyricsForm.Mv
    noSynced == NoSynced.Saver -> LyricsForm.Zune
    any -> LyricsForm.Text
    else -> LyricsForm.Normal
}
