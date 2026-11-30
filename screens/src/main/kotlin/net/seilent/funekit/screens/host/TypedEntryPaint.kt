package net.seilent.funekit.screens.host

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import net.seilent.funekit.Case
import net.seilent.funekit.Role
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.keptText
import net.seilent.funekit.kit.Covers
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.Rows
import net.seilent.funekit.kit.Word
import net.seilent.funekit.kit.motion.PanelLook
import net.seilent.funekit.kit.roleStyle
import net.seilent.funekit.kit.rolePx
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.Mark
import net.seilent.funekit.kit.stack.clipped
import net.seilent.funekit.kit.stack.layer
import net.seilent.funekit.kit.stack.shifted
import net.seilent.funekit.kit.word
import net.seilent.funekit.px
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

internal class EntryInk(val text: Word, val hint: Word, val unit: Word, val textPx: Int)

private fun entryRole(k: Scale): Role = keptText(Roles.listPrimary, k).let { Role(it.size, it.weight, Case.Mixed, it.alpha, it.tracking) }

internal fun entryInk(m: TextMeasurer, ask: TypedAsk, text: String, k: Scale, fonts: FontFamily.Resolver, density: Density, covers: Covers?): EntryInk {
    val tr = entryRole(k)
    val ur = keptText(Roles.listCount, k)
    fun word(t: String, r: Role) = m.word(t, r, roleStyle(r, k, density, Ink.white), fonts, density, covers, k.board.fontHanMinPx)
    val unit = if (ask.text || ask.unit.isEmpty()) Word.none else word(ask.unit, ur)
    return EntryInk(word(text, tr), word(ask.title, tr), unit, rolePx(tr, k))
}

internal fun entryField(k: Scale, dx: Int): Edges =
    Edges(dx + px(Tok.edge, k.ppu), px(Tok.kb_fieldTop, k.ppu), dx + px(k.w - Tok.edge, k.ppu), px(Tok.kb_fieldTop + Tok.kb_fieldH, k.ppu))

private fun DrawScope.fill(e: Edges, color: Color) = drawRect(color, Offset(e.x0.toFloat(), e.y0.toFloat()), Size(e.w.toFloat(), e.h.toFloat()))

private fun rect(e: Edges) = Rect(e.x0.toFloat(), e.y0.toFloat(), e.x1.toFloat(), e.y1.toFloat())

internal fun DrawScope.entryPanel(
    ink: EntryInk,
    k: Scale,
    dx: Int,
    look: PanelLook,
    accent: Color,
    bare: Boolean,
    paint: Paint,
    rec: DrawRecord? = null,
) {
    drawRect(Ink.bg, alpha = look.alpha * Tok.motion_sheetScrim)
    layer(rec, look.alpha, paint) {
        shifted(rec, 0f, px(look.dyU, k.ppu).toFloat()) {
            drawRect(Ink.elevated)
            val f = entryField(k, dx)
            Rows.letterBorder(f, px(Tok.kb_fieldBorder, k.ppu)).forEach { fill(it, Ink.border) }
            if (rec == null) entryText(ink, k, dx, f, accent, bare, null) else rec.on(Ink.elevated) { entryText(ink, k, dx, f, accent, bare, rec) }
        }
    }
}

private fun DrawScope.entryText(ink: EntryInk, k: Scale, dx: Int, f: Edges, accent: Color, bare: Boolean, rec: DrawRecord?) {
    rec?.box("entry.field", Mark.Ring, rect(f), 1f, Ink.border)
    if (bare) return
    val pad = px(Tok.kb_fieldPad, k.ppu)
    val top = px(Tok.kb_fieldTop + Tok.kb_fieldPad, k.ppu)
    val base = (top + Metrics.ascent(ink.textPx)).toFloat()
    var right = f.x1 - pad
    if (ink.unit.text.isNotEmpty()) {
        val ux = right - ink.unit.width
        word(ink.unit, ux, base, Ink.white, Roles.listCount.alpha)
        rec?.word("entry.unit", ink.unit, ux, base, Roles.listCount.alpha)
        right = min(dx + px(k.w - Tok.edge - Tok.kb_keyW, k.ppu), right - ceil(ink.unit.width).toInt()) - pad
    }
    val cw = px(Tok.kb_cursorW, k.ppu)
    val left = f.x0 + pad
    val w = ink.text.width
    val x = min(left.toFloat(), right - cw - w)
    val hx = (left + cw + px(Tok.qpGutter, k.ppu)).toFloat()
    val (near, nx) = if (ink.text.text.isEmpty()) ink.hint to hx else ink.text to x
    clipped(rec, left.toFloat(), f.y0.toFloat(), right.toFloat(), f.y1.toFloat()) {
        if (ink.text.text.isEmpty()) {
            word(ink.hint, hx, base, Ink.white, Tok.alpha_low)
            rec?.word("entry.hint", ink.hint, hx, base, Tok.alpha_low)
        } else {
            word(ink.text, x, base, Ink.white, Tok.alpha_full)
            rec?.word("entry.text", ink.text, x, base, Tok.alpha_full)
        }
    }
    val cx = floor(x + w).toInt()
    val c = Edges(cx, top, cx + cw, top + Metrics.ascent(ink.textPx) + Metrics.descent(ink.textPx))
    fill(c, accent)
    rec?.box("entry.cursor", Mark.Bar, rect(c), 1f, accent, listOf(Rect(nx + near.inkLeft, base + near.inkTop, nx + near.inkRight, base + near.inkBottom)))
}
