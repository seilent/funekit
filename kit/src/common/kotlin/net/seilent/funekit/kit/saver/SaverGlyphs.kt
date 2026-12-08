package net.seilent.funekit.kit.saver

import net.seilent.funekit.Case
import net.seilent.funekit.Weight
import net.seilent.funekit.kit.art.KitImage

data class SaverStyle(val weight: Weight, val px: Int, val track64: Int, val saver: Boolean, val case: Case = Case.Upper, val serif: Boolean = false)

class RunGlyph(val face: Int, val gid: Int, val x64: Int, val dx64: Int, val dy64: Int, val byte: Int)

class GlyphRun(val g: List<RunGlyph>, val width64: Int)

class SaverRaster(val image: KitImage, val x: Int, val y: Int)

class VertGlyph(val face: Int, val angle: Int, val gid: Int, val byte: Int, val x64: Int, val y64: Int)

class VertUnit(val g0: Int, val g1: Int, val b: Int, val e: Int, val c0: Int, val c1: Int, val len: Int, val s0: Int, val s1: Int, val blank: Boolean)

class SaverUnits(val g: List<VertGlyph>, val units: List<VertUnit>)

open class SaverLayout internal constructor(val text: String)

interface SaverGlyphs {
    fun run(st: SaverStyle, s: String): GlyphRun

    fun layout(st: SaverStyle, s: String): SaverLayout = SaverLayout(s)

    fun run(st: SaverStyle, l: SaverLayout, b0: Int, b1: Int): GlyphRun {
        val b = utf8(l.text)
        val e = minOf(b1, b.size)
        if (e <= b0) return GlyphRun(emptyList(), 0)
        val r = run(st, bytesOf(b, b0, e))
        return GlyphRun(r.g.map { RunGlyph(it.face, it.gid, it.x64, it.dx64, it.dy64, it.byte + b0) }, r.width64)
    }

    fun width64(st: SaverStyle, s: String): Int

    fun box(face: Int, px: Int, gid: Int): SaverRect?

    fun hbox(face: Int, px: Int, gid: Int): IntArray?

    fun vbox(face: Int, px: Int, gid: Int): IntArray?

    fun raster(face: Int, px: Int, gid: Int, angle: Int, qx: Int, qy: Int): SaverRaster? = null

    fun rasterOnce(face: Int, px: Int, gid: Int, turned: Boolean = false): SaverRaster? = null

    fun units(st: SaverStyle, s: String): SaverUnits

    fun keep(face: Int, px: Int, gid: Int) {}

    fun sweep() {}

    fun drop() {}
}
