package net.seilent.funekit.kit.saver

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.art.AndroidImages
import net.seilent.funekit.kit.art.KitImage

internal class AndroidSaverPainter : SaverPainter {
    private val glyph = Paint().also {
        it.isAntiAlias = true
        it.color = Ink.white.toArgb()
    }
    private val tile = Paint()

    override fun tile(c: Canvas, img: KitImage, x: Float, y: Float, a: Int) {
        tile.alpha = a
        c.nativeCanvas.drawBitmap(AndroidImages.bitmap(img), x, y, tile)
    }

    override fun glyphAlpha(a: Int) {
        glyph.alpha = a
    }

    override fun glyph(c: Canvas, img: KitImage, x: Float, y: Float) {
        c.nativeCanvas.drawBitmap(AndroidImages.bitmap(img), x, y, glyph)
    }

    override fun shifted(src: KitImage, w: Int, h: Int, l: Float, t: Float, r: Float, b: Float): KitImage {
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(out).drawBitmap(AndroidImages.bitmap(src), null, RectF(l, t, r, b), p)
        return AndroidImages.image(out)
    }

    override fun turned(src: KitImage, w: Int, h: Int, half: Float, deg: Float, tx: Float, ty: Float, side: Float): KitImage {
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val m = Matrix()
        m.setTranslate(-half, -half)
        m.postRotate(deg)
        m.postTranslate(tx, ty)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        c.concat(m)
        c.drawBitmap(AndroidImages.bitmap(src), null, RectF(0f, 0f, side, side), p)
        return AndroidImages.image(out)
    }
}
