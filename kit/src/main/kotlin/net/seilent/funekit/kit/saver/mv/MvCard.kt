package net.seilent.funekit.kit.saver.mv

import net.seilent.funekit.Case
import net.seilent.funekit.Weight
import net.seilent.funekit.fx
import net.seilent.funekit.fxInt
import net.seilent.funekit.fxMul
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.saver.BITS
import net.seilent.funekit.kit.saver.GlyphRun
import net.seilent.funekit.kit.saver.ONE
import net.seilent.funekit.kit.saver.SUB
import net.seilent.funekit.kit.saver.SUB_BITS
import net.seilent.funekit.kit.saver.SUB_HALF
import net.seilent.funekit.kit.saver.SaverGlyphs
import net.seilent.funekit.kit.saver.SaverRect
import net.seilent.funekit.kit.saver.SaverStyle
import net.seilent.funekit.kit.saver.rnd
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

private const val TWO = 2
private const val PAD_MORE = 2

private val bottomMargin = fx(Tok.saverBottomMargin)
private val cardU = fx(Tok.mvCard)
private val trackU = fx(Tok.mvCardTracking)
private val stepU = fx(Tok.mvStep)
private val nameTrack = fx(Tok.mvCardNameTracking)
private val padX = fx(Tok.mvPillPadX)
private val padY = fx(Tok.mvPillPadY)
private val gapK = fx(Tok.mvCardGap)
private val cardY = fx(Tok.mvCardY)
private val haloFade = fx(Tok.mvHaloFade)
private val rule = max(1, rnd(fx(Tok.mvCardRule)))

internal fun mvLayCard(f: MvFrame, glyphs: SaverGlyphs, title: String, artist: String, s: MvSlot): Boolean {
    val m = f.px(bottomMargin)
    val wide = f.w - TWO * m
    var st = SaverStyle(Weight.Light, f.textPx(cardU), f.to64(trackU), false, Case.Mixed)
    val names = SaverStyle(Weight.Light, f.minPx, rnd(fxMul(nameTrack, fxInt(f.minPx * SUB))), false, Case.Upper)
    fun inside(t: SaverStyle): Long = (wide - TWO * rnd(fxMul(padX, fxInt(t.px)))).toLong()
    var head: GlyphRun? = null
    if (title.isNotEmpty()) {
        var tr = trackU
        var run = glyphs.run(st, title)
        while (run.width64 > inside(st) * SUB && tr > 0L) {
            tr -= min(tr, ONE)
            st = st.copy(track64 = f.to64(tr))
            run = glyphs.run(st, title)
        }
        var z = cardU
        while (run.width64 > inside(st) * SUB && f.small(z)) {
            z -= stepU
            st = st.copy(px = f.textPx(z))
            run = glyphs.run(st, title)
        }
        s.cut = run.width64 > inside(st) * SUB
        if (s.cut) run = mvDots(glyphs, st, title, inside(st).toInt())
        s.px = st.px
        head = run
    }
    val padx = rnd(fxMul(padX, fxInt(st.px)))
    val pady = rnd(fxMul(padY, fxInt(st.px)))
    val tall = Metrics.ascent(st.px) + Metrics.descent(st.px) + TWO * pady
    val gap = max(1, (fxMul(gapK, fxInt(tall)) shr BITS).toInt())
    val base = intArrayOf(pady + Metrics.ascent(st.px), tall + gap + Metrics.ascent(names.px))
    var half = 0
    for (r in 0 until TWO) {
        val t = if (r == 0) title else artist
        if (t.isEmpty()) continue
        val ts = if (r == 0) st else names
        var run = (if (r == 0) head else glyphs.run(ts, t)) ?: continue
        if (r != 0 && run.width64 > wide.toLong() * SUB) run = mvDots(glyphs, ts, t, wide)
        val x0 = -((run.width64 + TWO * SUB - 1) / (TWO * SUB))
        if (r == 0) half = -x0
        for (q in run.g) {
            val b = glyphs.box(q.face, ts.px, q.gid) ?: continue
            if (b.empty) continue
            val ox = x0 + ((q.x64 + q.dx64 + SUB_HALF) shr SUB_BITS)
            val oy = base[r] + (q.dy64 shr SUB_BITS)
            s.g += MvGlyph(q.face, q.gid, q.byte, ts.px, ox, oy, SaverRect(ox + b.x0, oy + b.y0, ox + b.x1, oy + b.y1), r, false)
        }
    }
    if (s.g.isEmpty()) return false
    val pill = if (title.isNotEmpty()) SaverRect(-half - padx, 0, half + padx, tall) else SaverRect.NONE
    var ink = s.g[0].box
    for (g in s.g) ink = ink.unite(g.box)
    if (!pill.empty) ink = ink.unite(pill)
    s.x = mvFit(f.w / TWO, m - ink.x0, f.w - m - ink.x1)
    s.y = mvFit(rnd(fxMul(cardY, fxInt(f.h))) - tall / TWO, m - ink.y0, f.h - m - ink.y1)
    s.ink = SaverRect(ink.x0 + s.x, ink.y0 + s.y, ink.x1 + s.x, ink.y1 + s.y)
    s.glyphs = s.ink
    val j = MvAtlas(ArrayList(s.g), ink)
    j.pill = pill
    if (!pill.empty) j.line = rule
    j.cells = false
    j.pad = ceil(f.pxf(haloFade)).toInt() + PAD_MORE
    j.cut = if (title.isEmpty() || artist.isEmpty()) 0 else tall + gap / TWO - ink.y0 + j.pad
    s.job = j
    return true
}
