package net.seilent.funekit.kit.saver.mv

import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.nativeCanvas
import net.seilent.funekit.kit.art.AndroidImages
import net.seilent.funekit.kit.art.KitImage
import net.seilent.funekit.kit.saver.A256
import net.seilent.funekit.kit.saver.ONE
import net.seilent.funekit.kit.saver.TOP_ALPHA
import kotlin.math.min

private const val RGB = 3
private const val OPAQUE = 0xFF000000.toInt()
private const val ROW = 5

private val one = ONE.toDouble()
private val full = A256.toInt()

internal class AndroidMvPainter(smooth: Boolean) : MvPainter {
    private val src = Rect()
    private val dst = Rect()
    private val paint = Paint().also { it.isFilterBitmap = false }
    private val ground = Paint().also { it.isFilterBitmap = smooth }
    private val rest = Paint().also { it.isFilterBitmap = smooth }
    private val matrix = Matrix()
    private val cm = ColorMatrix()
    private val values = FloatArray(cm.array.size)
    private var gain = full
    private var lift = 0

    override fun quad(
        c: Canvas, img: KitImage, x0: Int, y0: Int, x1: Int, y1: Int,
        dx0: Int, dy0: Int, dx1: Int, dy1: Int, rgb: Int, a: Int,
    ) {
        src.set(x0, y0, x1, y1)
        dst.set(dx0, dy0, dx1, dy1)
        paint.color = rgb or OPAQUE
        paint.alpha = min(a, TOP_ALPHA)
        c.nativeCanvas.drawBitmap(AndroidImages.bitmap(img), src, dst, paint)
    }

    override fun expose(gain: Int, lift: Int) {
        if (gain == this.gain && lift == this.lift) return
        this.gain = gain
        this.lift = lift
        if (gain == full && lift == 0) {
            ground.colorFilter = null
            return
        }
        val k = gain / A256.toFloat()
        values.fill(0f)
        for (c in 0 until RGB) {
            values[c * ROW + c] = k
            values[c * ROW + RGB + 1] = lift.toFloat()
        }
        values[RGB * ROW + RGB] = 1f
        cm.set(values)
        ground.colorFilter = ColorMatrixColorFilter(cm)
    }

    override fun ground(c: Canvas, img: KitImage, ps: MvPose, f: MvFrame, a: Int) {
        ground.drawGround(c, AndroidImages.bitmap(img), ps, f, a)
    }

    override fun rest(c: Canvas, img: KitImage, ps: MvPose, f: MvFrame, a: Int) {
        rest.drawGround(c, AndroidImages.bitmap(img), ps, f, a)
    }

    private fun Paint.drawGround(c: Canvas, g: Bitmap, ps: MvPose, f: MvFrame, a: Int) {
        mvMatrix(ps, f, matrix)
        matrix.preScale(f.h / g.width.toFloat(), f.h / g.height.toFloat())
        alpha = min(a, TOP_ALPHA)
        c.nativeCanvas.drawBitmap(g, matrix, this)
    }
}

private fun mvMatrix(ps: MvPose, f: MvFrame, m: Matrix) {
    val s = (ps.scale / one).toFloat()
    m.reset()
    m.postTranslate(-(ps.sx / one).toFloat(), -(ps.sy / one).toFloat())
    if (ps.roll != 0L) m.postRotate(-(ps.roll / one).toFloat())
    m.postScale(s, s)
    m.postTranslate((ps.ax / one).toFloat() + f.x, (ps.ay / one).toFloat() + f.y)
}
