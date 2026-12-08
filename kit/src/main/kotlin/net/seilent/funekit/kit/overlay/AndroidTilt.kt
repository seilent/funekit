package net.seilent.funekit.kit.overlay

import android.graphics.Matrix
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.nativeCanvas

internal class AndroidTilt(values: FloatArray) : Tilt {
    private val m = Matrix().apply { setValues(values) }

    override fun on(c: Canvas) {
        val nc = c.nativeCanvas
        nc.save()
        nc.concat(m)
    }

    override fun off(c: Canvas) {
        c.nativeCanvas.restore()
    }
}
