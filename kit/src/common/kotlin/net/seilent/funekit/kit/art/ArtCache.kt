package net.seilent.funekit.kit.art

import net.seilent.funekit.Kit
import net.seilent.funekit.core.ArtBound
import kotlin.math.min

suspend fun Art.cover(ref: Any, px: Int, bytes: suspend () -> ByteArray?): KitImage? {
    val key = ArtKey.Cover(ref, px)
    get(key)?.let { return it }
    return Kit.host.raster.decode(bytes() ?: return null, px)?.also { put(key, it) }
}

suspend fun largeArt(px: Int, pic: (Long) -> Unit = {}, bytes: suspend () -> ByteArray?): KitImage? {
    val raster = Kit.host.raster
    val b = raster.decode(bytes() ?: return null, px) ?: return null
    pic(raster.pic(b))
    return raster.large(b)
}

fun sampleOf(w: Int, h: Int, px: Int): Int = ArtBound.sample(min(w, h), px)
