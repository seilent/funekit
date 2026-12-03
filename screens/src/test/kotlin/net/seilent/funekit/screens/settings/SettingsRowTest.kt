package net.seilent.funekit.screens.settings

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Scale
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.penFloor
import net.seilent.funekit.px
import net.seilent.funekit.scale
import net.seilent.funekit.sheet.Regions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SettingsRowTest {
    private val none = Insets(0, 0, 0, 0)
    private val a105 = scale(Window(A105_W, A105_H, SDK, none, none, none, none, none), Nav.None, Surface.Page)
    private val r1 = scale(Window(R1_W, R1_H, SDK, none, none, none, none, none), Nav.None, Surface.Page)
    private val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
    private val density = Density(1f)

    private fun model() = SettingsModel(1L, SettingsId(SETTINGS))

    private fun draw(m: SettingsModel = model(), s: Scale = a105) = settingsDraw(m, s, TextMeasurer(fonts, density, LayoutDirection.Ltr), fonts, density, null, Ink.white, true)

    private fun row(kind: SettingKind, values: List<String> = emptyList(), flags: Set<SettingFlag> = emptySet()) =
        SettingRow("key", "title", "value", kind, values = values, flags = flags)

    private fun keyed(name: String, vararg keys: String) = SettingPivot(name, keys.map { SettingRow(it, it, "") })

    private fun library() = listOf(
        SettingRow("libraryFolders", "library folders", "1 on"),
        SettingRow("rescan", "rescan library", "1293 songs", SettingKind.Action, shows = listOf("scanning")),
        SettingRow("playThrough", "play through", "off", SettingKind.Choice, sub = "what plays when the queue ends"),
        SettingRow("resume", "resume", "position", SettingKind.Choice, sub = "restores the queue at power on"),
    )

    private fun plain(n: Int = ROWS) = (0 until n).map { SettingRow("k$it", "row $it", "") }

    private fun subbed(at: List<Int> = SUB_ROWS) = plain().mapIndexed { i, r -> if (i in at) r.copy(sub = "the sub of row $i") else r }

    private fun window(h: Int) = scale(Window(A105_W, h, SDK, none, none, none, none, none), Nav.None, Surface.Page)

    private fun correctionEq(sub: String? = "headphone correction before EQ") = SettingRow("earEq", "correction eq", "off", SettingKind.Choice, sub = sub, tall = true)

    private fun shown(rows: List<SettingRow>): SettingsModel = model().also {
        draw(it)
        it.pivots = listOf(SettingPivot(LIBRARY, rows))
    }

    @Test
    fun aRowIsEditableByItsKindUnlessReadOnlyAndADraftOnlyWithValues() {
        for (k in listOf(SettingKind.Choice, SettingKind.Steps, SettingKind.Toggle, SettingKind.Range)) {
            assertTrue("$k", row(k).editable)
            assertFalse("$k read only", row(k, flags = setOf(SettingFlag.ReadOnly)).editable)
        }
        for (k in listOf(SettingKind.Action, SettingKind.Info)) assertFalse("$k", row(k).editable)
        assertFalse("a draft with no values, as funeOS dateTime", row(SettingKind.Draft).editable)
        assertTrue("a draft with values", row(SettingKind.Draft, listOf("aac", "ldac")).editable)
        assertFalse("a draft with values read only", row(SettingKind.Draft, listOf("aac", "ldac"), setOf(SettingFlag.ReadOnly)).editable)
        assertTrue("restart, board only and confirm leave a row editable", row(SettingKind.Choice, flags = setOf(SettingFlag.Restart, SettingFlag.BoardOnly, SettingFlag.Confirm)).editable)
    }

    @Test
    fun aStatusWordTheRowShowsSplitsTheTitleAsAValueWould() {
        val d = draw()
        val plain = SettingRow("rescan", "rescan library", "", SettingKind.Action)
        assertEquals("premise: with no status word the title stays one line", listOf("rescan library"), d.ink(plain).lines)
        assertEquals(listOf("rescan", "library"), d.ink(plain.copy(shows = listOf("scanning"))).lines)
    }

    @Test
    fun aLiveWordDrawsInTheValueSlotAndTheValueStaysACandidate() {
        val d = draw()
        val r = SettingRow("bluetooth", "bluetooth", "on", SettingKind.Choice, values = listOf("off", "on"), words = listOf("off", "on"), live = "checking")
        assertEquals(listOf("CHECKING"), d.ink(r).value.map { it.text })
        assertEquals(listOf("ON"), d.ink(r.copy(live = null)).value.map { it.text })
        val rescan = SettingRow("rescan", "rescan library", "on", SettingKind.Action)
        assertEquals("premise: the live word alone leaves the title one line", listOf("rescan library"), d.ink(rescan).lines)
        assertEquals("the value under a live word still splits the title", listOf("rescan", "library"), d.ink(rescan.copy(value = "scanning", live = "on")).lines)
    }

    @Test
    fun aSpotSavedWithNoKeyFocusesNoRowByKey() {
        val m = model()
        m.restoreState(listOf(SYSTEM, arrayListOf<Any>(SYSTEM, "", 0f)))
        m.pivots = listOf(SettingPivot(SYSTEM, listOf(SettingRow("about", "about", "0.1.0"), SettingRow("", "keyless", ""))))
        assertEquals("the empty key is no key, so no row named by it takes the focus", 0, m.focusRow(0))
    }

    @Test
    fun aModelRestoredAndSavedBeforeItsFirstRowsKeepsItsSpots() {
        val m = model()
        val saved = listOf(EFFECTS, arrayListOf<Any>(EFFECTS, "crossfeed", 1.5f), arrayListOf<Any>(SYSTEM, "about", 0f))
        m.restoreState(saved)
        assertEquals(saved, m.state())
        m.pivots = listOf(SettingPivot(EFFECTS, listOf(SettingRow("eq", "eq", "off"), SettingRow("crossfeed", "crossfeed", "off"))))
        assertEquals("the rows landed, so the state is the landed pivots'", listOf(EFFECTS, arrayListOf<Any>(EFFECTS, "crossfeed", 1.5f)), m.state())
        assertEquals(1, m.focusRow(0))
    }

    @Test
    fun rowsThatLandEmptyKeepThePivotAndTheSpotsUntilRowsLandAgain() {
        val m = model()
        val rows = listOf(
            SettingPivot(EFFECTS, listOf(SettingRow("eq", "eq", "off"), SettingRow("crossfeed", "crossfeed", "off"))),
            SettingPivot(SYSTEM, listOf(SettingRow("lyrics", "lyrics online", "off"), SettingRow("about", "about", "0.1.0"))),
        )
        m.pivots = rows
        m.pivot = 1
        m.down(1, 0L)
        m.cancel(0L)
        val saved = m.state()
        m.pivots = emptyList()
        assertEquals("an empty landing keeps the spots", saved, m.state())
        m.pivots = rows
        assertEquals("the rows that land again take the pivot by its name", 1, m.pivot)
        assertEquals("and its focus by key", 1, m.focusRow(1))
        assertEquals(saved, m.state())
    }

    @Test
    fun aRemovedFocusedRowPassesItsFocusToTheRowInItsPlace() {
        val m = model()
        m.pivots = listOf(keyed(SYSTEM, "a", "b", "c"))
        m.down(1, 0L)
        m.pivots = listOf(keyed(SYSTEM, "a", "c"))
        assertEquals("the row in its place takes the focus", 1, m.focusRow(0))
        m.pivots = listOf(keyed(SYSTEM, "a", "b", "c"))
        assertEquals("and keeps it when the removed row lands again", 2, m.focusRow(0))
    }

    @Test
    fun aRestoredKeyTheFirstRowsLackWaitsForRowsThatHoldIt() {
        val m = model()
        m.pivots = listOf(keyed(SYSTEM, "a", "c"))
        m.restoreState(listOf(SYSTEM, arrayListOf<Any>(SYSTEM, "b", 0f)))
        m.pivots = listOf(keyed(SYSTEM, "a", "c", "d"))
        m.pivots = listOf(keyed(SYSTEM, "a", "b", "c"))
        assertEquals("the restored row takes the focus once it lands", 1, m.focusRow(0))
    }

    @Test
    fun aLandingThatMovesTheShownPivotLeavesTheNewPivotsKey() {
        val m = model()
        m.pivots = listOf(keyed(EFFECTS, "a", "b"), keyed(SYSTEM, "c", "d"))
        m.pivot = 1
        m.down(1, 0L)
        m.pivot = 0
        m.down(0, 0L)
        m.pivots = listOf(keyed(SYSTEM, "c"))
        assertEquals("premise: the shown pivot is gone, so the page shows system", listOf(SYSTEM), m.names)
        m.pivots = listOf(keyed(SYSTEM, "c", "d"))
        assertEquals("system keeps its own key", 1, m.focusRow(0))
    }

    @Test
    fun aSwatchRowDrawsItsSquareAtTheRightEdgeWithNoValueAndClipsItsTitleBeforeIt() {
        val d = draw()
        val k = d.ink(SettingRow("accent", "accent", HUE, SettingKind.Range, swatch = Ink.white))
        assertTrue("a swatch row draws no value text", k.value.isEmpty())
        val sq = requireNotNull(k.swatch)
        val side = px(Tok.settingsSwatch, a105.ppu)
        assertEquals(listOf(side, side), listOf(sq.w, sq.h))
        assertEquals("at the right edge", penFloor(d.measure.right64), sq.x1)
        assertEquals("centered in the row band", k.size.pad + (k.size.band - side) / 2, sq.y0)
        assertEquals("the title clips a gutter before it", sq.x0 - d.measure.gutter, k.clipX)
        assertEquals(sq.x0 - d.measure.gutter, k.glowClip.x1)
        assertTrue("a plain row has no swatch", d.ink(SettingRow("accent", "accent", HUE)).swatch == null)
    }

    @Test
    fun aSwatchTakesTheUneditedValueAlphaOverTheFocusedOne() {
        val m = model()
        m.pivots = listOf(SettingPivot(SYSTEM, listOf(SettingRow("about", "about", "0.1.0"), SettingRow("accent", "accent", "", SettingKind.Range, swatch = Ink.white))))
        assertEquals("premise: the focus is on the first row", 0, m.focusRow(0))
        m.edit("accent", false)
        val l = m.look(0, 1, 0L)
        assertEquals("premise: the edited value draws at full alpha", Tok.alpha_full, l.value, 0f)
        assertEquals(Tok.settingsValueDim / Tok.settingsValueFocused, l.swatch, 1e-4f)
        assertEquals(1f, m.look(0, 0, 0L).swatch, 1e-4f)
    }

    @Test
    fun aDownOnARowWithNoPressLookMovesTheFocusWithNoLitTitleAndNoGlow() {
        val m = model()
        m.pivots = listOf(SettingPivot(SYSTEM, listOf(SettingRow("b", "b", ""), SettingRow("a", "a", "", pressLook = false))))
        m.down(1, 0L)
        val unlit = m.look(0, 1, FRAME)
        assertEquals("the down moves the focus", 1, m.focusRow(0))
        assertTrue("the title takes the focus mix, below full alpha", unlit.title < Tok.alpha_full)
        assertFalse("no lit title", m.lit.on(1, FRAME))
        assertNull("no glow", unlit.glow)
        m.down(0, LATER)
        val pressed = m.look(0, 0, LATER + FRAME)
        assertEquals("a row with the press look lights", Tok.alpha_full, pressed.title, 0f)
        assertNotNull("and glows", pressed.glow)
        assertNull("the row with no press look has none", m.look(0, 1, LATER + FRAME).glow)
        assertTrue("premise: the pressed row is lit", m.lit.on(0, LATER + 2 * FRAME))
        m.down(1, LATER + 2 * FRAME)
        assertFalse("the down on the row with no press look ends the last press at once", m.lit.on(0, LATER + 3 * FRAME))
    }

    @Test
    fun aSubRowIsTallerAndTheRowsUnderItStartBelowIt() {
        for ((s, want) in listOf(a105 to A105_TOPS, r1 to R1_TOPS)) {
            val m = model()
            draw(m, s)
            m.pivots = listOf(SettingPivot(LIBRARY, library()))
            assertEquals("ppu ${s.ppu}: funeOS player/ui/settings.cpp SettingsPage::measure :577-602, build :541-548, v0.4.5", want.dropLast(1), m.tops(0).toList())
            assertEquals("ppu ${s.ppu} content", want.last(), m.content(0))
        }
    }

    @Test
    fun aRowWithoutASubKeepsTheSettingsPitch() {
        val d = draw()
        d.m.pivots = listOf(SettingPivot(LIBRARY, library().map { it.copy(sub = null) }))
        assertEquals("premise: the status word splits rescan library", listOf("rescan", "library"), d.ink(d.m.rows(0)[1]).lines)
        val pitch = px(Tok.settingsPitch, a105.ppu)
        assertEquals("funeOS player/ui/settings.cpp SettingsPage::measure :579-585, v0.4.5", List(LIB_ROWS) { pitch }, d.m.heights(0).toList())
    }

    @Test
    fun theSubFollowsItsRowsFocusMix() {
        val m = model()
        m.pivots = listOf(SettingPivot(LIBRARY, library()))
        m.down(RESUME_ROW, 0L)
        m.cancel(0L)
        val dim = Tok.type_settingsSub_alphaDim
        val lit = Tok.type_settingsSub_alpha
        assertEquals("the focused row's sub (funeOS player/ui/settings.cpp SettingsPage::sub_alpha :772-775, v0.4.5)", lit, m.look(0, RESUME_ROW, LATER).sub, 1e-4f)
        assertEquals("another row's sub", dim, m.look(0, PLAY_ROW, LATER).sub, 1e-4f)
        m.down(PLAY_ROW, LATER)
        val half = LATER + (Tok.motion_focusAlpha / 2).toLong()
        val mid = (dim + lit) / 2
        assertEquals("the row taking the focus, halfway (funeOS player/ui/settings.cpp SettingsPage::focus_mix :777-784, v0.4.5)", mid, m.look(0, PLAY_ROW, half).sub, 1e-4f)
        assertEquals("the row leaving it, halfway", mid, m.look(0, RESUME_ROW, half).sub, 1e-4f)
        assertEquals("a row out of the move", dim, m.look(0, 0, half).sub, 1e-4f)
        assertEquals("the move's end", lit, m.look(0, PLAY_ROW, LATER + Tok.motion_focusAlpha.toLong()).sub, 1e-4f)
    }

    @Test
    fun aRowThatGainsASubOnALandingGrowsAndKeepsItsFocus() {
        val m = shown(plain())
        m.down(FOCUS_ROW, 0L)
        m.cancel(0L)
        val tops = m.tops(0).toList()
        val limit = m.limit(0)
        assertTrue("premise: the pivot overflows its view", limit > 0)
        val growth = A105_SUB_ROW - px(Tok.settingsPitch, a105.ppu)
        m.pivots = listOf(SettingPivot(LIBRARY, subbed()))
        val grown = tops.mapIndexed { i, t -> t + growth * SUB_ROWS.count { it < i } }
        assertEquals("each row measured again at the landing (funeOS player/ui/settings.cpp SettingsPage::build :515-535, v0.4.5)", grown, m.tops(0).toList())
        assertEquals("the focused key keeps the focus", FOCUS_ROW, m.focusRow(0))
        assertEquals("k$FOCUS_ROW", m.pane.key)
        assertEquals("the scroll range grows by the growth", limit + growth * SUB_ROWS.size, m.limit(0))
        m.pivots = listOf(SettingPivot(LIBRARY, plain()))
        assertEquals("the rows move back up as the subs drop", tops, m.tops(0).toList())
        assertEquals(FOCUS_ROW, m.focusRow(0))
        assertEquals("the scroll range shrinks back", limit, m.limit(0))
    }

    @Test
    fun aFlingThatEndsAcrossASubRowClampsTheFocusToARowWhollyInView() {
        val m = shown(subbed())
        val tops = m.tops(0)
        val heights = m.heights(0)
        val first = SUB_ROWS.first()
        m.down(first, 0L)
        m.cancel(0L)
        assertTrue("premise: the offset cuts the focused sub row", tops[first] < CUT_OFF && tops[first] + heights[first] > CUT_OFF)
        m.afterScroll(CUT_OFF, LATER)
        assertEquals("the first row wholly in view (funeOS player/ui/settings.cpp SettingsPage::clamp_focus_to_view :835-859, v0.4.5)", first + 1, m.focusRow(0))
        val last = SUB_ROWS.last()
        m.down(last + 1, LATER)
        m.cancel(LATER)
        assertTrue("premise: the view's bottom cuts the sub row above the focus", tops[last] < m.view && tops[last] + heights[last] > m.view)
        m.afterScroll(0, 2 * LATER)
        assertEquals("the last row wholly in view, above the cut sub row", last - 1, m.focusRow(0))
    }

    @Test
    fun aPivotSwitchOntoAFocusedSubRowShowsItsSub() {
        val m = model()
        val key = "k$SHOW_ROW"
        m.restoreState(listOf(OUTPUT, arrayListOf<Any>(OUTPUT, "out", 0f), arrayListOf<Any>(LIBRARY, key, 0f)))
        val d = draw(m)
        m.pivots = listOf(SettingPivot(OUTPUT, listOf(SettingRow("out", "out", ""))), SettingPivot(LIBRARY, subbed(listOf(SHOW_ROW))))
        assertEquals("premise: output shows", 0, m.pivot)
        assertEquals("premise: the saved spot focuses the sub row", SHOW_ROW, m.focusRow(1))
        assertEquals("premise: at the saved offset", 0, m.pane(1).px)
        val top = m.tops(1)[SHOW_ROW]
        val h = m.heights(1)[SHOW_ROW]
        assertTrue("premise: the row's top shows and its sub is below the view", top < m.view && top + d.ink(m.rows(1)[SHOW_ROW]).size.subY >= m.view)
        assertTrue(m.switchTo(1, LATER))
        assertEquals("the row's full height shows (funeOS player/ui/settings.cpp SettingsPage::show_pivot :650-652, v0.4.5)", top + h - m.view, m.pane(1).px)
    }

    @Test
    fun aTallRowReservesBothTwoLineBlocks() {
        for ((s, want) in listOf(a105 to A105_TALL, r1 to R1_TALL)) {
            val m = model()
            draw(m, s)
            m.pivots = listOf(SettingPivot(EFFECTS, listOf(correctionEq(), SettingRow("crossfeed", "crossfeed", "off", SettingKind.Choice, sub = "blends left and right on the jack"))))
            assertEquals("ppu ${s.ppu}: funeOS player/ui/settings.cpp SettingsPage::measure :595, v0.4.5", want, m.heights(0)[0])
            assertEquals("ppu ${s.ppu}: the next row starts below it", want, m.tops(0)[1])
        }
    }

    @Test
    fun aTallRowWithNoSubKeepsTheSettingsPitch() {
        val m = shown(listOf(correctionEq(null)))
        assertEquals("funeOS player/ui/settings.cpp SettingsPage::measure :584-585, v0.4.5", px(Tok.settingsPitch, a105.ppu), m.heights(0)[0])
    }

    @Test
    fun aPivotOnePixelOverItsViewHasNoScrollRange() {
        val one = model()
        val d = draw(one, window(ONE_OVER_H))
        one.pivots = listOf(SettingPivot(LIBRARY, plain(SLACK_ROWS)))
        assertEquals("premise: the pivot is 1 px over its view", 1, one.content(0) - one.view)
        assertEquals("no scroll range (funeOS player/ui/settings.cpp SettingsPage::overflow :571-575, v0.4.5)", 0, one.base(0))
        assertEquals(0, one.limit(0))
        assertEquals("the list lays every row out", one.content(0), one.listHeight(0))
        assertNull("no thumb", d.thumbAt(0, 0))
        val two = model()
        val d2 = draw(two, window(ONE_OVER_H - 1))
        two.pivots = listOf(SettingPivot(LIBRARY, plain(SLACK_ROWS)))
        assertEquals("premise: 2 px over", 2, two.content(0) - two.view)
        assertEquals(2, two.base(0))
        assertEquals(two.view, two.listHeight(0))
        assertNotNull("a thumb", d2.thumbAt(0, 0))
    }

    @Test
    fun aLiftOnASlackPivotKeepsItsFullReach() {
        val m = model()
        draw(m, window(ONE_OVER_H))
        m.pivots = listOf(SettingPivot(LIBRARY, plain(SLACK_ROWS)))
        m.pane(0).reach = REACH
        assertTrue("premise: the lift reaches past the base", m.pane(0).reach > m.base(0))
        assertEquals("the list scrolls by the full reach", m.limit(0), m.content(0) + m.pad(0) - m.listHeight(0))
    }

    @Test
    fun aSheetOverARowJustPastTheContentTopLiftsItToTheTop() {
        val top = LIFT_TOPS[LIFT_ROW]
        val y = LIFT_CONTENT_TOP + LIFT_H - LIFT_GUTTER / 2
        assertEquals("premise: the row would pass the content top by half a gutter", LIFT_GUTTER / 2, LIFT_CONTENT_TOP + top + LIFT_H - y - top)
        assertEquals("the lift stops at the content top (funeOS player/ui/settings.cpp SettingsPage::lift_focus :818, v0.4.5)", top, settingsLift(LIFT_TOPS, LIFT_HEIGHTS, LIFT_ROW, 0, LIFT_CONTENT_TOP, y, LIFT_GUTTER))
        assertEquals("a whole gutter past the top lifts it to the top too", top, settingsLift(LIFT_TOPS, LIFT_HEIGHTS, LIFT_ROW, 0, LIFT_CONTENT_TOP, LIFT_CONTENT_TOP + LIFT_H - LIFT_GUTTER, LIFT_GUTTER))
        val off = LIFT_TOPS[1]
        assertEquals("on a scrolled list the lift is the row's way to the top", top - off, settingsLift(LIFT_TOPS, LIFT_HEIGHTS, LIFT_ROW, off, LIFT_CONTENT_TOP, y, LIFT_GUTTER))
    }

    @Test
    fun aSheetOverARowAGutterPastTheTopLiftsNothing() {
        val y = LIFT_CONTENT_TOP + LIFT_H - LIFT_GUTTER - 1
        assertEquals("a row that would pass the content top by more than a gutter stays (funeOS player/ui/settings.cpp SettingsPage::lift_focus :816-817, v0.4.5)", 0, settingsLift(LIFT_TOPS, LIFT_HEIGHTS, LIFT_ROW, 0, LIFT_CONTENT_TOP, y, LIFT_GUTTER))
        val below = LIFT_CONTENT_TOP + LIFT_TOPS[LIFT_ROW] + LIFT_H - LIFT_H / 2
        assertEquals("premise: a row half under the panel lifts by whole rows", LIFT_TOPS[1], settingsLift(LIFT_TOPS, LIFT_HEIGHTS, LIFT_ROW, 0, LIFT_CONTENT_TOP, below, LIFT_GUTTER))
    }

    @Test
    fun aSettingsPageRecordsEachShownRowsWordsAtItsPageYAndClip() {
        val m = model()
        val d = draw(m)
        m.pivots = listOf(SettingPivot(LIBRARY, (0 until ROWS).map { SettingRow("k$it", "row $it", "off") }))
        val off = m.heights(0)[0] / 2
        val rec = Regions("a105", A105_W, A105_H, a105)
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(ImageBitmap(A105_W, A105_H)), Size(A105_W.toFloat(), A105_H.toFloat())) {
            with(d) { content(0, off, rec, "settings") { i -> d.look(0, i, 0L) } }
        }
        val byName = rec.regions.associateBy { it.name }
        val one = d.ink(m.rows(0)[1])
        val title = byName.getValue("settings.row1.title0")
        assertEquals("the title records at its page y", (d.top + m.tops(0)[1] - off + one.titleBase[0]).toFloat() + one.title[0].inkBottom, title.box.y1, 1e-3f)
        assertTrue(byName.containsKey("settings.row1.value0"))
        val cut = byName.getValue("settings.row0.title0")
        assertEquals("the row the band cuts records cut at the content top", d.top.toFloat(), cut.box.y0, 0f)
        assertTrue("premise: some of its title shows", cut.box.y1 > d.top)
        assertTrue("every word records inside the band", rec.regions.all { it.box.y0 >= d.top && it.box.y1 <= d.bottom })
    }

    private companion object {
        const val LIFT_CONTENT_TOP = 360
        const val LIFT_H = 129
        const val LIFT_GUTTER = 36
        const val LIFT_ROW = 2
        val LIFT_TOPS = intArrayOf(0, 129, 258, 387)
        val LIFT_HEIGHTS = intArrayOf(LIFT_H, LIFT_H, LIFT_H, LIFT_H)
        const val A105_W = 720
        const val A105_H = 1280
        const val R1_W = 480
        const val R1_H = 800
        const val A105_SUB_ROW = 148
        const val LIBRARY = "library"
        const val OUTPUT = "output"
        const val LIB_ROWS = 4
        const val PLAY_ROW = 2
        const val RESUME_ROW = 3
        const val ROWS = 9
        const val FOCUS_ROW = 7
        const val SHOW_ROW = 7
        const val CUT_OFF = 300
        const val A105_TALL = 199
        const val R1_TALL = 133
        const val SLACK_ROWS = 7
        const val ONE_OVER_H = 1262
        const val REACH = 200
        const val SDK = 35
        const val EFFECTS = "effects"
        const val SYSTEM = "system"
        const val HUE = "350"
        const val FRAME = 16L
        const val LATER = 1000L
        val SUB_ROWS = listOf(2, 6)
        val A105_TOPS = listOf(0, 129, 258, 406, 554)
        val R1_TOPS = listOf(0, 86, 172, 271, 370)
    }
}
