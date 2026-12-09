package net.seilent.funekit.kit.art

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect

class KitImage internal constructor(internal val native: Any)

interface Raster {
    fun decode(bytes: ByteArray, px: Int): KitImage?
    fun bounds(bytes: ByteArray): ImageBounds
    fun decodeRegion(bytes: ByteArray, box: IntRect, sample: Int): KitImage?
    fun square(src: KitImage, px: Int): KitImage
    fun large(img: KitImage): KitImage?
    fun soft(img: KitImage): KitImage
    fun fromArgb(argb: IntArray, w: Int, h: Int): KitImage
    fun argb(w: Int, h: Int): KitImage
    fun writeRow(img: KitImage, row: IntArray, y: Int)
    fun scaleInto(src: KitImage, dst: KitImage)
    fun alpha8(w: Int, h: Int): KitImage
    fun alpha8(bytes: ByteArray, w: Int, h: Int): KitImage
    fun alpha8Bytes(img: KitImage): ByteArray
    fun stride(img: KitImage): Int
    fun crop(src: KitImage, box: IntRect): KitImage
    fun alpha8Copy(img: KitImage): KitImage
    fun pixels(img: KitImage, out: IntArray, x: Int, y: Int, w: Int, h: Int)
    fun pic(img: KitImage): Long
    fun bytes(img: KitImage): Int
    fun width(img: KitImage): Int
    fun height(img: KitImage): Int
    fun compose(img: KitImage): ImageBitmap
    fun freed(img: KitImage): Boolean
    fun free(img: KitImage)
    fun cache(maxBytes: Int): ImageCache
}

class ImageBounds(val w: Int, val h: Int, val mime: String?)

interface ImageCache {
    operator fun get(key: ArtKey): KitImage?
    fun put(key: ArtKey, img: KitImage)
    fun remove(key: ArtKey)
    fun snapshot(): Set<ArtKey>
}

class HeldArt(val img: KitImage, val draw: ImageBitmap)
