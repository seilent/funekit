package net.seilent.funekit.artist

import java.io.File
import java.io.IOException

internal object LyricFiles {
    fun save(f: File, text: String) {
        try {
            syncedWrite(f, text, f.absoluteFile.parentFile, {})
        } catch (e: StoreException) {
            throw LyricsFileException(e.message ?: "", e.cause)
        }
    }

    fun read(f: File): String = try {
        f.readText()
    } catch (e: IOException) {
        throw LyricsFileException("read ${f.name}", e)
    }

    fun delete(f: File) {
        if (f.exists() && !f.delete()) throw LyricsFileException("delete ${f.name}")
    }
}
