package net.seilent.funekit.core

import kotlin.concurrent.Volatile
import kotlinx.io.IOException

interface Sys {
    val files: Files
    fun nowMs(): Long
    fun monoMs(): Long
    fun sleep(ms: Long)
    fun waiter(): Waiter
    fun thread(name: String, run: () -> Unit)
    fun interrupted(t: Throwable): Boolean
    fun outOfMemory(t: Throwable): Boolean
    fun crc32(b: ByteArray, off: Int, len: Int): Long
    fun digest(d: Digest, b: ByteArray): ByteArray
    fun normalize(s: String, form: Norm): String
    fun charType(cp: Int): Int
    fun script(cp: Int): Int
    fun scriptId(s: Script): Int
    fun isDigit(cp: Int): Boolean
    fun urlEncode(s: String): String
    fun urlDecode(s: String): String
    fun uri(text: String): Uri?
    fun base64UrlDecode(s: String): ByteArray
    fun zone(): Zone
    fun loadProps(text: String): Map<String, String>
    fun storeProps(p: Map<String, String>): String
    fun deflate(b: ByteArray): ByteArray
    fun radians(deg: Double): Double
    fun degrees(rad: Double): Double
}

interface Files {
    fun isFile(path: String): Boolean
    fun isDir(path: String): Boolean
    fun read(path: String): ByteArray
    fun writeSynced(path: String, b: ByteArray)
    fun appendSynced(path: String, b: ByteArray)
    fun delete(path: String): Boolean
    fun list(path: String): List<String>
    fun mkdirs(path: String): Boolean
    fun length(path: String): Long
    fun lastModified(path: String): Long
    fun rename(from: String, to: String): Boolean
}

interface Waiter {
    fun await(untilMono: Long?, done: () -> Boolean): Boolean
    fun signalAll()
}

interface Zone {
    fun localToEpochS(localS: Long): Long
    fun validOffsetsS(localS: Long): List<Int>
}

class Uri(val text: String, val host: String?, val rawPath: String?)

enum class Digest { MD5, SHA1, SHA256 }

enum class Script { ARABIC, INHERITED, HAN, HIRAGANA, KATAKANA, HANGUL }

enum class Norm { NFC, NFD, NFKC, NFKD }

class SyncFailed(message: String, cause: Throwable? = null) : IOException(message, cause)

class OpenFailed(message: String, cause: Throwable? = null) : IOException(message, cause)

object Host {
    @Volatile
    private var installed: Sys? = null

    val sys: Sys
        get() = installed ?: throw IllegalStateException("Host.sys read before Host.install")

    fun install(s: Sys) {
        check(installed == null) { "Host.install ran twice" }
        installed = s
    }
}

object CharType {
    const val NON_SPACING_MARK = 6
    const val LINE_SEPARATOR = 13
    const val PARAGRAPH_SEPARATOR = 14
    const val CONTROL = 15
    const val FORMAT = 16
}

object Paths {
    fun join(dir: String, name: String): String = if (dir.endsWith("/")) dir + name else "$dir/$name"

    fun name(path: String): String = path.trimEnd('/').substringAfterLast('/')

    fun parent(path: String): String? {
        val t = path.trimEnd('/')
        val i = t.lastIndexOf('/')
        return if (i > 0) t.substring(0, i) else if (i == 0) "/" else null
    }
}
