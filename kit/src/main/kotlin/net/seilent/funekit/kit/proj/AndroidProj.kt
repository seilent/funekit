package net.seilent.funekit.kit.proj

import android.graphics.Matrix

fun M3.matrix(): Matrix = Matrix().also { it.setValues(floatArrayOf(a, b, c, d, e, f, g, h, i)) }
