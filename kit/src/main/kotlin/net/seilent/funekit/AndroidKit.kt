package net.seilent.funekit

import android.app.ActivityManager
import android.app.Application
import android.os.Looper
import android.os.SystemClock
import androidx.compose.ui.text.font.FontFamily
import net.seilent.funekit.core.Host
import net.seilent.funekit.core.JvmSys
import net.seilent.funekit.kit.AndroidWords
import net.seilent.funekit.kit.WordMetrics
import net.seilent.funekit.kit.art.AndroidRaster
import net.seilent.funekit.kit.art.Art
import net.seilent.funekit.kit.art.Raster
import net.seilent.funekit.kit.overlay.AndroidTilt
import net.seilent.funekit.kit.overlay.Tilt
import net.seilent.funekit.kit.saver.AndroidSaverPainter
import net.seilent.funekit.kit.saver.AndroidSaverRandom
import net.seilent.funekit.kit.saver.SaverGlyphs
import net.seilent.funekit.kit.saver.SaverPainter
import net.seilent.funekit.kit.saver.SaverRandom
import net.seilent.funekit.kit.saver.SaverText
import net.seilent.funekit.kit.saver.mv.AndroidMvPainter
import net.seilent.funekit.kit.saver.mv.MvPainter

private const val MB = 1048576
private const val SHARE = 16
private const val LOW_RAM_SHARE = 32

object AndroidKit {
    fun install(app: Application) {
        Host.install(JvmSys)
        Kit.install(AndroidHost(app), AndroidParts())
    }
}

private fun budget(memoryClassMb: Int, lowRam: Boolean): Int = memoryClassMb * MB / (if (lowRam) LOW_RAM_SHARE else SHARE)

private class AndroidHost(app: Application) : KitHost {
    override val text: KitText by lazy { AndroidText() }
    override val fonts: KitFonts by lazy { AndroidFonts(app) }
    override val raster: Raster by lazy { AndroidRaster() }
    override val art: Art by lazy { app.getSystemService(ActivityManager::class.java).let { Art(budget(it.memoryClass, it.isLowRamDevice)) } }

    override fun onMain(): Boolean = Looper.myLooper() == Looper.getMainLooper()

    override fun saverGlyphs(fonts: FontFamily.Resolver, hanMinPx: Float): SaverGlyphs = SaverText(fonts, hanMinPx)

    override fun elapsedMs(): Long = SystemClock.elapsedRealtime()
}

private class AndroidParts : KitParts {
    private val words by lazy { AndroidWords() }

    override fun words(): WordMetrics = words

    override fun mvPainter(smooth: Boolean): MvPainter = AndroidMvPainter(smooth)

    override fun saverPainter(): SaverPainter = AndroidSaverPainter()

    override fun saverRandom(seed: Int): SaverRandom = AndroidSaverRandom(seed)

    override fun tilt(values: FloatArray): Tilt = AndroidTilt(values)
}
