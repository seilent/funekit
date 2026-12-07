package net.seilent.funekit.artist

import kotlinx.io.IOException
import net.seilent.funekit.core.Files
import net.seilent.funekit.core.Host
import net.seilent.funekit.core.OpenFailed
import net.seilent.funekit.core.Paths
import net.seilent.funekit.core.SyncFailed

open class StoreException(message: String, cause: Throwable? = null) : IOException(message, cause)

internal class UnsyncedException(message: String, cause: Throwable) : StoreException(message, cause)

internal fun syncedWrite(f: String, text: String, dir: String, dirSync: (String) -> Unit) = syncedWrite(f, text.encodeToByteArray(), dir, dirSync)

internal fun syncedWrite(f: String, bytes: ByteArray, dir: String, dirSync: (String) -> Unit) {
    val files = fs
    val tmp = "$f.tmp"
    try {
        files.writeSynced(tmp, bytes)
    } catch (e: OpenFailed) {
        throw StoreException("write ${Paths.name(tmp)}", e.cause ?: e)
    } catch (e: SyncFailed) {
        files.delete(tmp)
        throw StoreException("sync ${Paths.name(tmp)}", e.cause ?: e)
    } catch (e: IOException) {
        files.delete(tmp)
        throw StoreException("write ${Paths.name(tmp)}", e)
    }
    if (!files.rename(tmp, f)) {
        files.delete(tmp)
        throw StoreException("rename ${Paths.name(tmp)}")
    }
    try {
        dirSync(dir)
    } catch (e: IOException) {
        throw UnsyncedException("dir sync ${Paths.name(dir)}", e)
    }
}

internal fun syncedAppend(f: String, bytes: ByteArray) {
    try {
        fs.appendSynced(f, bytes)
    } catch (e: OpenFailed) {
        throw StoreException("write ${Paths.name(f)}", e.cause ?: e)
    } catch (e: SyncFailed) {
        throw UnsyncedException("sync ${Paths.name(f)}", e.cause ?: e)
    } catch (e: IOException) {
        throw StoreException("write ${Paths.name(f)}", e)
    }
}

internal val fs: Files get() = Host.sys.files

internal fun exists(path: String): Boolean = fs.isFile(path) || fs.isDir(path)

internal fun readText(path: String): String = fs.read(path).decodeToString()

internal fun readLines(path: String): List<String> {
    val text = readText(path)
    val out = ArrayList<String>()
    var start = 0
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '\n' || c == '\r') {
            out += text.substring(start, i)
            if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
            start = i + 1
        }
        i++
    }
    if (start < text.length) out += text.substring(start)
    return out
}
