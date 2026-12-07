package net.seilent.funekit.fake

import net.seilent.funekit.core.Host
import net.seilent.funekit.core.Paths

object SetFile {
    internal const val NAME = "fake-set"

    fun read(dir: String): FakeSet {
        val f = Paths.join(dir, NAME)
        val name = f.takeIf { Host.sys.files.isFile(it) }?.let { Host.sys.files.read(it).decodeToString() }?.trim()
        return FakeSet.entries.firstOrNull { it.name == name } ?: FakeSet.Main
    }

    fun write(dir: String, set: FakeSet) = Host.sys.files.writeSynced(Paths.join(dir, NAME), set.name.encodeToByteArray())
}
