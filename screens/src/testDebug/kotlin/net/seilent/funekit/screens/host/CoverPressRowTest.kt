package net.seilent.funekit.screens.host

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Roles
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.kit.Accent
import net.seilent.funekit.kit.MenuForm
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.penFloor
import net.seilent.funekit.kit.rolePx
import net.seilent.funekit.px
import net.seilent.funekit.scale
import net.seilent.funekit.screens.eq.EqId
import net.seilent.funekit.screens.eq.EqModel
import net.seilent.funekit.screens.eq.EqPage
import net.seilent.funekit.screens.settings.HeaderLook
import net.seilent.funekit.screens.settings.RowPivot
import net.seilent.funekit.screens.settings.SETTINGS
import net.seilent.funekit.screens.settings.SettingKind
import net.seilent.funekit.screens.settings.SettingPivot
import net.seilent.funekit.screens.settings.SettingRow
import net.seilent.funekit.screens.settings.SettingSheet
import net.seilent.funekit.screens.settings.SettingsId
import net.seilent.funekit.screens.settings.SettingsModel
import net.seilent.funekit.screens.settings.SettingsPage
import net.seilent.funekit.screens.settings.SettingsRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class CoverPressRowTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val page = scale(Window(720, 1280, 35, none, none, none, none, none), Nav.None, Surface.Page)
    private lateinit var app: TestApp
    private val stack get() = app.stack

    private class Rows(start: List<SettingPivot>) : SettingsRows {
        override val pivots = mutableStateOf(start)

        override fun open(row: SettingRow): Boolean = false

        override suspend fun set(key: String, value: String): Boolean = true
    }

    private fun choice(key: String) = SettingRow(key, key, WORDS[0], SettingKind.Choice, values = WORDS, words = WORDS, at = 0)

    private fun settings(accentOff: Boolean = true): SettingsModel {
        app = TestApp(page, page, null, StillLevel) { rule.mainClock.currentTime }
        app.accentOff = accentOff
        app.settingsList = listOf(SettingsPage(SET_ID, Rows(listOf(SettingPivot(OUT, (0 until ROWS).map { choice("r$it") }))), HeaderLook.Settings))
        app.compose(rule, root = true)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val sc = TestScreen.Settings(stack.entry(), SET_ID)
        rule.runOnUiThread { stack.reset(listOf(sc)) }
        settle()
        return app.models[sc.entry] as SettingsModel
    }

    private fun apply() = rule.runOnUiThread { Snapshot.sendApplyNotifications() }

    private fun frame() {
        apply()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun settle() {
        apply()
        rule.mainClock.advanceTimeBy(SETTLE, ignoreFrameDuration = true)
        apply()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun until(what: String, ok: () -> Boolean) {
        var n = 0
        while (!ok()) {
            frame()
            assertTrue(what, ++n < MAX_FRAMES)
        }
    }

    private fun shot(): Bitmap {
        val v = rule.activity.findViewById<View>(android.R.id.content)
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(b)) }
        return b
    }

    private fun red(b: Bitmap, x: Int, y: Int) = Color.red(b.getPixel(x, y))

    private fun opened(vararg ys: Int): Bitmap {
        until("premise: the sheet opens") { stack.overlay?.kind == OverKind.Sheet && app.menu.panelTop >= 0 }
        val o = requireNotNull(stack.overlay)
        val m = app.menu
        val top = m.panelTop + Math.round(o.sheet(stack.clock).dy * (m.bottomPx - m.panelTop))
        for (y in ys) assertTrue("premise: the compared pixels lie above the sheet's panel in the shot frame, $y against $top", y < top)
        return shot()
    }

    private fun close() {
        rule.runOnUiThread { stack.close() }
        settle()
        assertNull("premise: the sheet closed", stack.overlay)
    }

    private fun rowTop(m: SettingsModel, r: Int) = px(page.board.page_contentTop, page.ppu) + m.tops(m.pivot)[r] - m.pane.px

    private fun rowAt(m: SettingsModel, r: Int) = Offset(page.widthPx / 2f, (rowTop(m, r) + m.heights(m.pivot)[r] / 2).toFloat())

    private fun glowAt(m: SettingsModel, r: Int): Pair<Int, Int> {
        val ink = rule.runOnUiThread { app.host.types.settings.drawOf(m).ink(m.rows(m.pivot)[r]) }
        return penFloor(ink.titleX64) - EDGE_IN to rowTop(m, r) + ink.titleBase[0] - Metrics.ascent(rolePx(Roles.settingsItem, page)) / THIRD
    }

    private fun tapped(m: SettingsModel, r: Int, draw: Boolean, ys: IntArray = intArrayOf(), check: (Bitmap, Bitmap) -> Unit = { _, _ -> }): Bitmap {
        val rest = shot()
        rule.onRoot().performTouchInput { down(rowAt(m, r)) }
        repeat(PRESS_FRAMES) { frame() }
        if (draw) check(rest, shot())
        rule.onRoot().performTouchInput { up() }
        return opened(rowAt(m, r).y.toInt(), *ys)
    }

    @Test
    fun aSettingsRowTappedIntoItsValueSheetDrawsNoGlowUnderTheSheet() {
        val m = settings()
        val (x, y) = glowAt(m, 0)
        val (xc, yc) = glowAt(m, CONTROL)
        val a = tapped(m, 0, true, intArrayOf(y, yc)) { rest, lit ->
            assertTrue("premise: the pressed row glows beside its title, ${red(lit, x, y)} against ${red(rest, x, y)}", red(lit, x, y) > red(rest, x, y) + LIFT)
        }
        close()
        val b = tapped(m, 0, false, intArrayOf(y))
        close()
        assertTrue("a settings row tapped into its value sheet draws no glow under the sheet (funeOS player/ui/app.cpp App::take_touch :16584, player/ui/settings.cpp SettingsPage::cancel_touch :1851-1860, v0.4.5): ${red(a, x, y)} against ${red(a, xc, yc)}", abs(red(a, x, y) - red(a, xc, yc)) < LIFT)
        assertEquals("the page under the sheet is its still at the cover, drawn while pressed or not (funeOS player/ui/app.cpp App::snapshot_lift_end :8776-8786, v0.4.5)", b.getPixel(x, y), a.getPixel(x, y))
    }

    @Test
    fun anEditedRowUnderItsValueSheetDrawsItsValueInTheAccent() {
        val accent = Accent.color(Accent.defaultHue, false).toArgb()
        assertTrue("premise: the rig's accent has a hue", chroma(accent) > 2 * CHROMA)
        val m = settings(accentOff = false)
        val ink = rule.runOnUiThread { app.host.types.settings.drawOf(m).ink(m.rows(m.pivot)[0]) }
        assertTrue("premise: the row shows a value", ink.value.isNotEmpty())
        val a = tapped(m, 0, true)
        val top = rowTop(m, 0)
        val base = top + ink.valueBase[0]
        val x0 = penFloor(ink.valueX64[0])
        val x1 = x0 + ink.value[0].width.toInt() + 1
        val y0 = base - Metrics.ascent(rolePx(Roles.settingsValue, page))
        var best = 0
        var white = false
        for (y in y0 until base) for (x in x0 until x1) {
            val c = a.getPixel(x, y)
            if (Color.red(c) + Color.green(c) + Color.blue(c) > Color.red(best) + Color.green(best) + Color.blue(best)) best = c
            if (minOf(Color.red(c), Color.green(c), Color.blue(c)) > WHITE_MIN) white = true
        }
        assertTrue("an edited row under its value sheet draws its value in the accent (funeOS player/ui/app.cpp App::open_value_sheet :14534-14538, player/ui/settings.cpp SettingsPage::draw_row :2012-2016, v0.4.5): brightest ${Integer.toHexString(best)}", chroma(best) > CHROMA)
        assertTrue("and no white", !white)
    }

    private fun chroma(c: Int) = maxOf(Color.red(c), Color.green(c), Color.blue(c)) - minOf(Color.red(c), Color.green(c), Color.blue(c))

    @Test
    fun anEqRowTappedIntoItsSheetDrawsNoGlowUnderTheSheet() {
        val pane = TestPane(listOf(RowPivot(HP, (0 until ROWS).map { TestLine("hp:$it") })))
        pane.answer = true
        pane.onTap = { acts -> acts.sheet(SettingSheet(MenuForm.Sheet, "sheet", listOf("one", "two")), { true }) }
        app = TestApp(page, page, null, StillLevel) { rule.mainClock.currentTime }
        app.eqList = listOf(EqPage(EQ_ID, pane))
        app.compose(rule, root = true)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val sc = TestScreen.Eq(stack.entry(), EQ_ID)
        rule.runOnUiThread { stack.reset(listOf(sc)) }
        settle()
        val m = app.models[sc.entry] as EqModel
        val d = rule.runOnUiThread { app.host.types.eq.drawOf(m) }
        val at = Offset(page.widthPx / 2f, (d.top + m.tops(m.pivot)[0] + m.heights(m.pivot)[0] / 2).toFloat())
        val key = "hp:0"
        shot()
        rule.onRoot().performTouchInput { down(at) }
        repeat(PRESS_FRAMES) { frame() }
        shot()
        assertNotNull("premise: the pressed row draws its glow", pane.glows[key])
        rule.onRoot().performTouchInput { up() }
        opened(at.y.toInt())
        val aGlow = pane.glows[key]
        val aLook = pane.looks[key]
        close()
        shot()
        rule.onRoot().performTouchInput { down(at) }
        repeat(PRESS_FRAMES) { frame() }
        rule.onRoot().performTouchInput { up() }
        opened(at.y.toInt())
        val bLook = pane.looks[key]
        close()
        assertNull("an eq row tapped into its sheet draws no glow under the sheet (funeOS player/ui/app.cpp App::take_touch :16588, player/ui/eqpage.cpp EqPage::cancel_touch :144-148, player/ui/eqpane.cpp EqPane::cancel_touch :579-587, v0.4.5)", aGlow)
        assertEquals("the page under the sheet is its still at the cover, drawn while pressed or not (funeOS player/ui/app.cpp App::snapshot_page :8690-8701, v0.4.5)", bLook, aLook)
    }

    private companion object {
        const val SETTLE = 1000L
        const val MAX_FRAMES = 200
        const val PRESS_FRAMES = 8
        const val ROWS = 4
        const val CONTROL = 2
        const val EDGE_IN = 2
        const val THIRD = 3
        const val LIFT = 20
        const val CHROMA = 40
        const val WHITE_MIN = 230
        const val OUT = "output"
        const val HP = "headphones"
        val WORDS = listOf("off", "low")
        val SET_ID = SettingsId(SETTINGS)
        val EQ_ID = EqId("eq")
    }
}
