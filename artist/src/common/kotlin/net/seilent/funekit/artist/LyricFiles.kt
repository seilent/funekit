package net.seilent.funekit.artist

import kotlinx.io.IOException
import net.seilent.funekit.core.Paths

internal object LyricFiles {
    fun save(f: String, text: String) {
        try {
            syncedWrite(f, text, Paths.parent(f) ?: ".", {})
        } catch (e: StoreException) {
            throw LyricsFileException(e.message ?: "", e.cause)
        }
    }

    fun read(f: String): String = try {
        readText(f)
    } catch (e: IOException) {
        throw LyricsFileException("read ${Paths.name(f)}", e)
    }

    fun delete(f: String) {
        if (exists(f) && !fs.delete(f)) throw LyricsFileException("delete ${Paths.name(f)}")
    }
}
