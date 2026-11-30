package net.seilent.funekit.screens.music.sheet

import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import net.seilent.funekit.Nav
import net.seilent.funekit.Scale
import net.seilent.funekit.kept
import net.seilent.funekit.kit.Menu
import net.seilent.funekit.kit.MenuForm
import net.seilent.funekit.kit.Toast
import net.seilent.funekit.kit.ToastPlace
import net.seilent.funekit.kit.menuInk
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.motion.Overlay
import net.seilent.funekit.kit.motion.PanelLook
import net.seilent.funekit.kit.toast
import net.seilent.funekit.kit.toastSurface
import net.seilent.funekit.screens.host.ENTRY_MAX
import net.seilent.funekit.screens.host.NAME_MAX
import net.seilent.funekit.screens.host.TypedAsk
import net.seilent.funekit.screens.host.entryInk
import net.seilent.funekit.screens.host.entryPanel
import net.seilent.funekit.screens.host.frameMenu
import net.seilent.funekit.screens.music.nowplaying.offsetAsk
import net.seilent.funekit.sheet.Dev
import net.seilent.funekit.sheet.Phones
import net.seilent.funekit.sheet.Regions
import net.seilent.funekit.sheet.Sheet
import net.seilent.funekit.sheet.Tile
import net.seilent.funekit.sheet.toast
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class TypedEntrySheetTest {
    private val sc = MusicScenes()

    private class Scene(val ask: TypedAsk, val text: String, val toast: Pair<String, String>? = null, val toastMs: Long = 0L, val discard: Boolean = false, val note: String)

    private fun text(title: String, start: String) = TypedAsk(title, start, true, "", "", 0, 1, NAME_MAX, { null }, {})

    private fun number(title: String, start: String, extras: String, unit: String, decimals: Int) = TypedAsk(title, start, false, extras, unit, decimals, 1, ENTRY_MAX, { null }, {})

    private val scenes = mapOf(
        "rename" to ("eq-500-rename" to Scene(text(RENAME, PRESET), PRESET, note = "RENAME PRESET on the shot's preset $PRESET, at rest")),
        "taken" to ("eq-500-taken" to Scene(text(RENAME, PRESET), TAKEN_NAME, RENAME to NAME_TAKEN, EQ_TAKEN_MS, note = "eight deletes and $TAKEN_NAME typed, Done refused name taken: the toast at the top, the field bare")),
        "empty" to ("kb-500-empty" to Scene(text(KB_TITLE, ""), "", note = "the keyboard test request, Text, min 1, nothing typed: the hint after the cursor")),
        "refused" to ("kb-500-refused" to Scene(text(KB_TITLE, ""), KB_TAKEN, KB_TITLE to NAME_TAKEN, KB_REFUSED_MS, note = "$KB_TAKEN typed, Done refused name taken: the toast at the top, the field bare")),
        "discard" to ("kb-500-discard" to Scene(text(KB_TITLE, ""), DRAFT, discard = true, note = "$DRAFT typed, then the back: discard text? over the bare panel, keep focused")),
        "preamp" to ("eqkbd-500-preamp" to Scene(number(PREAMP, PREAMP_START, "-.", DB, 1), PREAMP_START, note = "the PREAMP type value entry on the shot's custom curve, $PREAMP_START db")),
        "freq" to ("eqkbd-500-freq" to Scene(number(FREQUENCY, FREQ_START, "", HZ, 0), FREQ_START, note = "band 1's frequency entry on the shot's custom curve, $FREQ_START hz")),
        "gain" to ("eqkbd-500-gain" to Scene(number(GAIN, "0.0", "-.", DB, 1), "0.0", note = "band 1's gain entry on the shot's custom curve")),
        "q" to ("eqkbd-500-q" to Scene(number(Q, "1.40", ".", "", 2), "1.40", note = "band 1's q entry on the shot's custom curve")),
        "eqrefused" to ("eqkbd-500-refused" to Scene(number(PREAMP, PREAMP_START, "-.", DB, 1), "5", PREAMP to PREAMP_RANGE, EQ_REFUSED_MS, note = "the PREAMP entry on $PREAMP_START, four deletes and 5, Done refused past preamp's 0 db: the range toast over the bare field")),
        "offset" to ("lyoff-500-kbd" to Scene(offsetAsk(OFFSET_START, false) {}, OFFSET_START.toString(), note = "the lyrics offset entry five knob steps counterclockwise, $OFFSET_START ms")),
        "offrefused" to ("lyoff-500-refused" to Scene(offsetAsk(OFFSET_START, false) {}, OFFSET_TYPED, OFFSET to OFFSET_RANGE, OFFSET_REFUSED_MS, note = "three deletes, the minus, 70000 and Done on $OFFSET_START: the range toast over the bare field")),
    )

    private fun DrawScope.scene(c: Scene, s: Scale, rec: Regions?) {
        val k = s.kept()
        val ink = entryInk(sc.measurer, c.ask, c.text, k, sc.fonts, sc.density, sc.covers)
        val t = c.toast?.let { (a, b) ->
            Toast().also {
                it.show(NOW - c.toastMs, a, b)
                it.frame(ToastPlace.Top, toastSurface(s, s.navOn), NOW - c.toastMs)
            }
        }
        val page: DrawScope.(Regions?) -> Unit = { r -> entryPanel(ink, k, k.left - s.left, PanelLook(0f, 1f), sc.accent, t != null || c.discard, Paint(), r) }
        if (c.discard) {
            val m = Menu()
            m.open(MenuForm.Dlg, DISCARD_ASK, listOf(DISCARD, KEEP), DIALOG_AT, confirm = true)
            m.value(1, -1, false, DIALOG_AT)
            frameMenu(m, s, false) { null }
            val mi = menuInk(sc.measurer, sc.fonts, m, s, sc.density, false, sc.covers)
            val plan = m.plan(mi).also { m.settle(it) }
            overPage(sc, rec, MenuShot(m, mi, plan, Overlay(OverKind.Dlg).also { it.open(DIALOG_AT) }), s, NOW, null, null, page)
        } else {
            page(rec)
        }
        if (t != null) {
            t.frame(ToastPlace.Top, toastSurface(s, s.navOn), NOW)
            toast(t, sc.toastInk(t, s), s, NOW)
            rec?.toast("toast", t, sc.toastInk(t, s), s, NOW, size.width.toInt())
        }
    }

    private fun tile(dev: Dev, kind: String, c: Scene): Tile {
        val s = sc.pageScale(dev)
        val rec = sc.regionsOn(dev, s, false, KEYS)
        return sc.tile(FOLDER, dev, kind, s, listOf("as funeOS ${kind.replace('-', ':')}: ${c.note}", KEYS), rec) { scene(c, s, rec) }
    }

    @Test
    fun typedEntryScenes() {
        for ((case, at) in scenes) {
            val (kind, c) = at
            sc.render.write(Sheet(FOLDER, case, listOf("The typed entry $kind on A105, R1 and V1. $KEYS."), listOf(sc.r1, sc.a105, sc.v1).map { tile(it, kind, c) }))
        }
    }

    @Test
    fun aPhoneEntryForReview() {
        val dev = Phones.p2160Page
        val s = sc.pageScale(dev, Nav.Gesture)
        val c = scenes.getValue("rename").second
        val t = sc.reviewTile(REVIEW, dev, "entry-phone", s, listOf("FALLBACK: RENAME PRESET on the ${dev.label} page base, the field on the kept scale above Android's keyboard (FB-entry-keys), review only")) { scene(c, s, null) }
        sc.render.write(Sheet(REVIEW, "entry-phone", listOf("FALLBACK on the phone page base: a typed entry over Android's keyboard, review only."), listOf(t)))
    }

    private companion object {
        const val FOLDER = "entry"
        const val REVIEW = "entry-review"
        const val KEYS = "the key band below the field is Android's keyboard (FB-entry-keys), where funeOS draws its key grid; only the field band and the overlays over it are paired"
        const val NOW = 2_000_000L
        const val DIALOG_AT = NOW - 620L
        const val EQ_TAKEN_MS = 1160L
        const val KB_REFUSED_MS = 560L
        const val EQ_REFUSED_MS = 760L
        const val OFFSET_REFUSED_MS = 760L
        const val RENAME = "rename preset"
        const val PRESET = "Preset 1"
        const val TAKEN_NAME = "Demo Headphone"
        const val NAME_TAKEN = "name taken"
        const val KB_TITLE = "keyboard test"
        const val KB_TAKEN = "taken"
        const val DRAFT = "draft"
        const val DISCARD_ASK = "discard text?"
        const val DISCARD = "discard"
        const val KEEP = "keep"
        const val PREAMP = "preamp"
        const val FREQUENCY = "frequency"
        const val GAIN = "gain"
        const val Q = "q"
        const val DB = "db"
        const val HZ = "hz"
        const val PREAMP_START = "-6.4"
        const val FREQ_START = "105"
        const val PREAMP_RANGE = "-24 to 0 db"
        const val OFFSET = "offset"
        const val OFFSET_START = 500
        const val OFFSET_TYPED = "-70000"
        const val OFFSET_RANGE = "-60000 to +60000 ms"
    }
}
