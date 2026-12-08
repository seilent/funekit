package net.seilent.funekit

import androidx.compose.ui.text.font.FontFamily
import net.seilent.funekit.kit.WordMetrics
import kotlin.concurrent.Volatile

interface KitHost {
    val text: KitText
    val fonts: KitFonts
    fun onMain(): Boolean
}

interface KitFonts {
    val selawik: FontFamily
    val cjk: FontFamily
    val hangul: FontFamily
    val serif: FontFamily
    fun selawikBytes(w: Weight): ByteArray
}

internal interface KitParts {
    fun words(): WordMetrics
}

object Kit {
    @Volatile
    private var installedHost: KitHost? = null

    @Volatile
    private var installedParts: KitParts? = null

    val host: KitHost
        get() = installedHost ?: throw IllegalStateException("Kit.host read before Kit.install")

    internal val parts: KitParts
        get() = installedParts ?: throw IllegalStateException("Kit.parts read before Kit.install")

    internal fun install(host: KitHost, parts: KitParts) {
        check(installedHost == null) { "Kit.install ran twice" }
        installedParts = parts
        installedHost = host
    }
}
