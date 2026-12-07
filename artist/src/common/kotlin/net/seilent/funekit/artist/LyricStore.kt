package net.seilent.funekit.artist

import net.seilent.funekit.core.Paths

interface LyricStore {
    fun read(name: String): String?

    fun save(name: String, text: String)

    fun delete(name: String)
}

class FileStore(private val dir: String) : LyricStore {
    override fun read(name: String): String? = Paths.join(dir, name).takeIf { fs.isFile(it) }?.let { LyricFiles.read(it) }

    override fun save(name: String, text: String) {
        fs.mkdirs(dir)
        LyricFiles.save(Paths.join(dir, name), text)
    }

    override fun delete(name: String) = LyricFiles.delete(Paths.join(dir, name))
}

class MemoryStore : LyricStore {
    private val texts = HashMap<String, String>()

    override fun read(name: String): String? = texts[name]

    override fun save(name: String, text: String) {
        texts[name] = text
    }

    override fun delete(name: String) {
        texts.remove(name)
    }
}
