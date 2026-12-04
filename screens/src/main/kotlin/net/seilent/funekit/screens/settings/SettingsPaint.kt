package net.seilent.funekit.screens.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Band
import net.seilent.funekit.kit.Chrome
import net.seilent.funekit.kit.Covers
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.RowGlow
import net.seilent.funekit.kit.SettingInk
import net.seilent.funekit.kit.SettingMeasure
import net.seilent.funekit.kit.ThumbRect
import net.seilent.funekit.kit.pen64
import net.seilent.funekit.kit.penPx
import net.seilent.funekit.kit.settingInk
import net.seilent.funekit.kit.settingMeasure
import net.seilent.funekit.kit.settingSub
import net.seilent.funekit.kit.settingSwatch
import net.seilent.funekit.kit.settingTitle
import net.seilent.funekit.kit.settingValue
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.WordSide
import net.seilent.funekit.kit.stack.clipped
import net.seilent.funekit.kit.stack.rowTop
import net.seilent.funekit.kit.stack.shifted
import net.seilent.funekit.kit.thumbOf
import net.seilent.funekit.px
import net.seilent.funekit.screens.music.PageSideOf
import net.seilent.funekit.screens.music.pageSideOf

class SettingsDraw(
    override val m: SettingsModel,
    override val s: Scale,
    val measure: SettingMeasure,
    private val inkOf: (SettingRow, Boolean) -> SettingInk,
    override val accent: Color,
    override val side: PageSideOf? = null,
) : RowsDraw<SettingRow, SettingLook> {
    override val top: Int = px(s.board.page_contentTop, s.ppu)
    override val bottom: Int = px(s.stdContentBottom, s.stdPpu)
    override val view: Int = bottom - top
    private val inks = HashMap<SettingRow, SettingInk>()
    private val edits = HashMap<SettingRow, SettingInk>()
    var hidden: String? = null

    fun ink(r: SettingRow, edit: Boolean = false): SettingInk = (if (edit) edits else inks).getOrPut(r) { inkOf(r, edit) }

    override fun keep() {
        val rows = m.groups.flatMap { it.rows }.toSet()
        inks.keys.retainAll(rows)
        edits.keys.retainAll(rows)
    }

    override fun thumbAt(p: Int, off: Int): ThumbRect? = thumbOf(s, top, bottom, view.toLong(), (if (m.base(p) == 0) view else m.content(p)).toLong(), off.toLong())

    override fun look(p: Int, i: Int, now: Long): SettingLook = m.look(p, i, now)

    override fun DrawScope.row(r: SettingRow, look: SettingLook, rec: DrawRecord?, name: String) = row(ink(r, look.edit), look, r.swatch, rec = rec, name = name)

    fun DrawScope.row(ink: SettingInk, look: SettingLook, swatch: Color?, title: Boolean = true, rec: DrawRecord? = null, name: String = "") {
        settingValue(ink, look.value, if (look.edit) accent else Ink.white, rec, name)
        if (swatch != null) settingSwatch(ink, swatch, look.swatch)
        settingSub(ink, look.sub, rec, name)
        if (title) settingTitle(ink, look.title, look.glow?.let { RowGlow(m.glow, it) }, rec, name)
    }

    override fun DrawScope.content(p: Int, off: Int, rec: DrawRecord?, name: String, look: (Int) -> SettingLook) {
        val rows = m.rows(p)
        val tops = m.tops(p)
        clipped(rec, 0f, top.toFloat(), size.width, bottom.toFloat()) {
            for (i in rows.indices) {
                val k = ink(rows[i])
                val y = top + tops[i] - off
                if (y + k.size.px <= top || y >= bottom) continue
                val l = look(i)
                shifted(rec, 0f, y.toFloat()) { row(ink(rows[i], l.edit), l, rows[i].swatch, rec = rec, name = "$name.row$i") }
            }
        }
    }
}

fun settingsDraw(
    m: SettingsModel,
    s: Scale,
    measurer: TextMeasurer,
    fonts: FontFamily.Resolver,
    density: Density,
    covers: Covers?,
    accent: Color,
    accentOff: Boolean,
): SettingsDraw {
    val meas = settingMeasure(s, fonts, density, covers, accentOff)
    val d = SettingsDraw(m, s, meas, { r, edit -> settingInk(measurer, fonts, density, covers, meas, r.title, r.live ?: r.value, r.words + r.shows + listOfNotNull(r.live?.let { r.value }), r.sub, r.editable, r.tall, swatch = r.swatch != null, edit = edit) }, accent, pageSideOf(measurer, fonts, s, density, covers))
    m.heightOf = { d.ink(it).size.px }
    m.view = d.view
    m.scale(s.ppu)
    return d
}

fun settingsChrome(c: Chrome, look: HeaderLook): Chrome = c.also {
    when (look) {
        HeaderLook.Settings -> {
            it.headerPen = Tok.page_settingsHeaderX
            it.headerAlpha = Tok.page_settingsHeaderAlpha
        }
        HeaderLook.Page -> {
            it.headerPen = Tok.page_headerX
            it.headerAlpha = Tok.page_settingsHeaderAlpha
        }
        HeaderLook.Default -> {
            it.headerPen = Tok.page_headerX
            it.headerAlpha = Roles.pageHeader.alpha
        }
    }
}

class SettingsPaint(
    private val d: SettingsDraw,
    chrome: Chrome,
    item: Int,
    bands: List<Band>,
    accent: Color,
) : RowsPaint<SettingRow, SettingLook>(d, chrome, item, bands, accent) {
    override val tapsRow: Boolean = false

    override fun DrawScope.row(i: Int, y: Int, now: Long, rec: DrawRecord?, name: String) {
        val r = d.m.rows(p).getOrNull(i) ?: return
        val look = d.look(p, i, now)
        shifted(rec, 0f, y.toFloat()) { with(d) { row(d.ink(r, look.edit), look, r.swatch, r.key != d.hidden, rec, "$name.row$i") } }
    }

    override fun rowSide(row: Int): WordSide? {
        val r = d.m.rows(p).getOrNull(row) ?: return null
        if (d.m.editing != null || r.swatch != null) return null
        val k = d.ink(r)
        val y = rowTop(row)
        if (k.lines.size != 1 || y < top || y + k.size.px > bottom) return null
        if (k.titleX64 + pen64(k.title[0].width) > pen64(k.clipX.toFloat())) return null
        return d.side?.invoke(k.lines[0], Roles.pageRowTitle, Roles.settingsItem.alpha, penPx(k.titleX64), (y + k.titleBase[0]).toFloat(), -1)
    }

    override fun hideRow(row: Int) {
        d.hidden = d.m.rows(p).getOrNull(row)?.key
    }
}
