package net.seilent.funekit

import android.app.Application
import android.os.Looper
import net.seilent.funekit.core.Host
import net.seilent.funekit.core.JvmSys
import net.seilent.funekit.kit.AndroidWords
import net.seilent.funekit.kit.WordMetrics

object AndroidKit {
    fun install(app: Application) {
        Host.install(JvmSys)
        Kit.install(AndroidHost(app), AndroidParts())
    }
}

private class AndroidHost(app: Application) : KitHost {
    override val text: KitText by lazy { AndroidText() }
    override val fonts: KitFonts by lazy { AndroidFonts(app) }

    override fun onMain(): Boolean = Looper.myLooper() == Looper.getMainLooper()
}

private class AndroidParts : KitParts {
    private val words by lazy { AndroidWords() }

    override fun words(): WordMetrics = words
}
