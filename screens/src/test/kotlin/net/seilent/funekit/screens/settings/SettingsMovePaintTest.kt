package net.seilent.funekit.screens.settings

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Roles
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.gen.TokBoard
import net.seilent.funekit.kit.Chrome
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.chromeOf
import net.seilent.funekit.kit.groundBands
import net.seilent.funekit.kit.motion.MorphKind
import net.seilent.funekit.kit.motion.MoveForms
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.motion.PageMove
import net.seilent.funekit.kit.pen64
import net.seilent.funekit.kit.penPx
import net.seilent.funekit.kit.rolePx
import net.seilent.funekit.kit.stack.MovePaint
import net.seilent.funekit.kit.stack.PageKind
import net.seilent.funekit.kit.stack.PagePaint
import net.seilent.funekit.kit.stack.PageSide
import net.seilent.funekit.kit.stack.PageStack
import net.seilent.funekit.px
import net.seilent.funekit.scale
import net.seilent.funekit.screens.eq.EqDraw
import net.seilent.funekit.screens.eq.EqId
import net.seilent.funekit.screens.eq.EqKind
import net.seilent.funekit.screens.eq.EqModel
import net.seilent.funekit.screens.eq.EqPaint
import net.seilent.funekit.screens.eq.EqPivot
import net.seilent.funekit.screens.eq.EqRow
import net.seilent.funekit.screens.eq.EqRowsPane
import net.seilent.funekit.screens.eq.StillRows
import net.seilent.funekit.screens.eq.eqDraw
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
class SettingsMovePaintTest {
    private val none = Insets(0, 0, 0, 0)
    private val s = scale(Window(W, H, SDK, none, none, none, none, none), Nav.None, Surface.Page)
    private val forms = MoveForms.board(TokBoard.a105)
    private val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
    private val density = Density(1f)
    private val measurer = TextMeasurer(fonts, density, LayoutDirection.Ltr)
    private val bands = groundBands(s.heightPx, true)
    private val headerPx = rolePx(Roles.pageHeader, s, s.stdPpu)
    private val rowPx = rolePx(Roles.pageRowTitle, s, s.ppu)

    private fun choice(key: String, title: String = key, sub: String? = null) = SettingRow(key, title, OFF, SettingKind.Choice, sub = sub, values = WORDS, words = WORDS, at = 0)

    private fun effects() = listOf(
        choice(EAR, "correction eq", "headphone correction before EQ").copy(tall = true),
        choice(EQ),
        choice(CROSSFEED, sub = "blends left and right on the jack"),
        choice("tube", sub = "adds tube harmonics on the jack"),
    )

    private inner class Settings(rows: List<SettingRow> = effects(), names: List<String> = listOf(EFFECTS, LIBRARY), pivot: Int = 0) {
        val m = SettingsModel(1L, SettingsId(SETTINGS))
        val d = settingsDraw(m, s, measurer, fonts, density, null, Ink.white, true)
        val chrome: Chrome

        init {
            m.pivots = names.mapIndexed { i, n -> SettingPivot(n, if (i == pivot) rows else listOf(choice("x$i"))) }
            m.pivot = pivot
            chrome = settingsChrome(chromeOf(measurer, fonts, s, density, SETTINGS, pivotNames(m.groups), null), HeaderLook.Settings).also { it.select(pivot) }
        }

        fun paint() = SettingsPaint(d, chrome, 0, bands, Ink.white)
    }

    private inner class Eq {
        val m = EqModel(2L, EqId(EQ))
        private val pane = EqRowsPane(EQ, StillRows(listOf(EqPivot(HP, "headphones", listOf(EqRow(EqKind.On, "on"), EqRow(EqKind.Mode, "parametric"), EqRow(EqKind.Profile, OFF))), EqPivot(BT, "bluetooth", listOf(EqRow(EqKind.On, OFF))))))
        val d: EqDraw = eqDraw(m, s, measurer, fonts, density, null, Ink.white, true) { pane }
        val chrome: Chrome

        init {
            m.pivots = pane.pivots.value
            chrome = settingsChrome(chromeOf(measurer, fonts, s, density, EQ, m.names, null, Roles.settingsItem.case, Roles.settingsItem.weight), HeaderLook.Page)
        }

        fun paint() = EqPaint(d, chrome, 0, bands, Ink.white)
    }

    private inner class Rescan {
        val m = RescanModel(3L, RescanId())
        val d = rescanDraw(s, measurer, fonts, density, null, Ink.white)
        val chrome = settingsChrome(chromeOf(measurer, fonts, s, density, RESCAN_HEADER, emptyList(), null, Roles.settingsItem.case, Roles.settingsItem.weight), HeaderLook.Page)

        fun paint() = RescanPaint(d, m, chrome, 0, bands)
    }

    private inner class Run(private val pages: Map<String, () -> PagePaint>) {
        val move = PageMove()
        val paint = MovePaint(move)
        val stack = PageStack<String>(forms, { PageKind.Hub }, move = move) { t ->
            paint.ends(t, null, t.from?.let { PageSide(s, pages.getValue(it)()) }, t.to?.let { PageSide(s, pages.getValue(it)()) }, forms)
        }

        fun push(to: String, row: Int = -1) {
            stack.push(to, MoveKind.T3, row = row)
            stack.frame(0L)
        }

        fun landThenBack() {
            stack.frame(LAND)
            stack.frame(LAND + FRAME)
            paint.landed()
            stack.pop(MoveKind.T4)
            stack.frame(LAND * 2)
        }
    }

    private fun run(settings: Settings, to: String, paint: () -> PagePaint) = Run(mapOf<String, () -> PagePaint>(SETTINGS to settings::paint, to to paint)).also { it.stack.pages.add(SETTINGS) }

    private fun draw(block: DrawScope.() -> Unit) = CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(ImageBitmap(W, H)), Size(W.toFloat(), H.toFloat()), block)

    private fun drawnWords(block: DrawScope.(Regions) -> Unit): Set<String> {
        val rec = Regions(BOARD, W, H, s)
        draw { block(rec) }
        return rec.regions.map { it.name }.toSet()
    }

    private fun moveRow(st: Settings): Set<String> {
        val p = st.paint()
        return drawnWords { rec -> with(p) { row(EQ_ROW, p.rowY(EQ_ROW), LAND, rec, "arrive") } }
    }

    private fun baseOf(m: SettingsModel, i: Int): Float {
        val asc = Metrics.ascent(rowPx)
        val desc = Metrics.descent(rowPx)
        return (px(s.board.page_contentTop, s.ppu) + m.tops(m.pivot)[i] - m.pane(m.pivot).px + (px(Tok.settingsPitch, s.ppu) - asc - desc) / 2 + asc).toFloat()
    }

    @Test
    fun aT3FromTheEqRowMorphsItsTitleIntoTheEqHeader() {
        val st = Settings()
        val eq = Eq()
        val r = run(st, EQ, eq::paint)
        r.push(EQ, EQ_ROW)
        val c = r.paint.ctx
        val e = c.ends
        assertTrue(e.morph)
        assertEquals(MorphKind.Row, e.morphKind)
        assertFalse(e.morphHeaderOut)
        assertTrue(e.morphHeaderIn)
        assertEquals("the row word starts at the row title's size", rowPx.toFloat() / headerPx, e.morphS0, 1e-6f)
        assertEquals(penPx(pen64(Tok.hubEdge, s.ppu)), e.morphX0, 0f)
        assertEquals(baseOf(st.m, EQ_ROW), e.morphY0, 0f)
        assertEquals(1f, e.morphS1, 0f)
        assertEquals(eq.chrome.headerRestX(), e.morphX1, 0f)
        assertEquals(px(Tok.page_headerBaseline, s.stdPpu).toFloat(), e.morphY1, 0f)
        assertTrue("the settings header leaves as the old header word", e.lhead)
        assertEquals(EQ_ROW, c.hideRow)
        assertEquals("the pushed row's title hides while the word flies", EQ, st.d.hidden)
        r.paint.landed()
        assertNull(st.d.hidden)
    }

    @Test
    fun aT4BackToTheEqRowMorphsTheHeaderOntoTheRowAndHidesItsTitle() {
        val st = Settings()
        val eq = Eq()
        val r = run(st, EQ, eq::paint)
        r.push(EQ, EQ_ROW)
        r.landThenBack()
        val e = r.paint.ctx.ends
        assertEquals(MorphKind.Row, e.morphKind)
        assertTrue(e.morphHeaderOut)
        assertFalse(e.morphHeaderIn)
        assertEquals(rowPx.toFloat() / headerPx, e.morphS1, 1e-6f)
        assertEquals(baseOf(st.m, EQ_ROW), e.morphY1, 0f)
        assertEquals("the row's title hides until the word lands", EQ, st.d.hidden)
    }

    @Test
    fun aT4BackDrawsTheArrivingEqRowWithNoTitleUntilTheWordLands() {
        val st = Settings()
        val r = run(st, EQ, Eq()::paint)
        r.push(EQ, EQ_ROW)
        r.landThenBack()
        assertEquals("premise: the back takes the row form", MorphKind.Row, r.paint.ctx.ends.morphKind)
        val up = moveRow(st)
        assertTrue("premise: the move draws the row's value", "arrive.row1.value0" in up)
        assertFalse("the move draws the row with no title while the word flies (funeOS player/ui/settings.cpp SettingsPage::draw_row :2032, player/ui/app.cpp App::move_render :31270, v0.4.5)", "arrive.row1.title0" in up)
        r.paint.landed()
        assertTrue("the move draws the row's title once the word lands", "arrive.row1.title0" in moveRow(st))
    }

    @Test
    fun aRestRowDrawsItsTitleWhileAMoveHidesIt() {
        val st = Settings()
        st.paint().hideRow(EQ_ROW)
        assertEquals("premise: the move hides the eq row's title", EQ, st.d.hidden)
        val pivot = st.m.pivot
        val row = st.m.rows(pivot)[EQ_ROW]
        val drawn = drawnWords { rec ->
            with(st.d) { row(row, st.d.look(pivot, EQ_ROW, 0L), rec, "page") }
            with(st.d) { content(pivot, st.m.pane(pivot).px, rec, "switch") { i -> st.d.look(pivot, i, 0L) } }
        }
        assertTrue("premise: the rest row draws its value", "page.value0" in drawn)
        assertTrue("the rest row draws its title while a move hides it, since only the move paint reads the hide (funeOS player/ui/app.cpp App::move_render :31270-31276, v0.4.5)", "page.title0" in drawn)
        assertTrue("the pivot switch canvas draws the row's title while a move hides it", "switch.row1.title0" in drawn)
    }

    @Test
    fun aRowTitleThatDoesNotFoldToTheHeaderTakesThePivotMorph() {
        val st = Settings()
        val eq = Eq()
        val r = run(st, EQ, eq::paint)
        r.push(EQ, CROSSFEED_ROW)
        val e = r.paint.ctx.ends
        assertTrue(e.morph)
        assertEquals(MorphKind.Pivot, e.morphKind)
        assertEquals("the active pivot word leaves", rolePx(Roles.pivotActive, s, s.ppu).toFloat() / headerPx, e.morphS0, 1e-6f)
        assertEquals(st.chrome.pivotX(0), e.morphX0, 0f)
        assertEquals(px(s.board.page_pivotBaseline, s.ppu).toFloat(), e.morphY0, 0f)
        assertTrue(e.morphHeaderIn)
        assertEquals(-1, r.paint.ctx.hideRow)
        assertNull(st.d.hidden)
        assertEquals("premise: the push carries its row", CROSSFEED_ROW, r.stack.turn?.row)
        assertEquals("a settings page taps no row, so its pivot push zooms about the middle (funeOS player/ui/app.cpp App::move_start :32830-32837, v0.4.5)", s.heightPx / 2f, e.tapY, 0f)
    }

    @Test
    fun aPushWithNoRowMorphsTheActivePivotIntoTheRescanHeader() {
        val st = Settings(names = listOf(EFFECTS, LIBRARY), pivot = 1)
        val rescan = Rescan()
        val r = run(st, RESCAN_HEADER, rescan::paint)
        r.push(RESCAN_HEADER)
        val e = r.paint.ctx.ends
        assertTrue(e.morph)
        assertEquals(MorphKind.Pivot, e.morphKind)
        assertEquals(st.chrome.pivotX(1), e.morphX0, 0f)
        assertTrue(e.morphHeaderIn)
        assertEquals(rescan.chrome.headerRestX(), e.morphX1, 0f)
        assertEquals("the rescan header arrives at its own size", 1f, e.morphS1, 0f)
    }

    @Test
    fun aPageWithNoPivotsOffersItsHeaderWord() {
        val st = Settings(names = listOf(""))
        assertEquals("premise: no pivots", 0, st.chrome.count)
        val p = st.paint()
        for (pivot in listOf(true, false)) {
            val w = requireNotNull(p.wordSide(pivot))
            assertTrue(w.header)
            assertEquals(st.chrome.header.text, w.text)
            assertEquals(st.chrome.headerRestX(), w.x, 0f)
            assertEquals(Tok.page_settingsHeaderAlpha, w.look, 0f)
        }
        assertTrue("the rescan page offers its header", requireNotNull(Rescan().paint().wordSide(true)).header)
        val pivoted = requireNotNull(Settings().paint().wordSide(true))
        assertFalse("a page with pivots offers the active one", pivoted.header)
        assertEquals(0, pivoted.pivot)
    }

    @Test
    fun aPivotSideAskedOfADrawWithNoWordMeasureOffersTheHeaderWord() {
        val st = Settings()
        assertFalse("premise: a measured draw offers the active pivot", requireNotNull(st.paint().wordSide(true)).header)
        val bare = SettingsDraw(st.m, s, st.d.measure, st.d::ink, Ink.white)
        assertTrue("a draw with no word measure offers the header (funeOS player/ui/app.cpp App::morph_side :32345-32363, v0.4.5)", requireNotNull(SettingsPaint(bare, st.chrome, 0, bands, Ink.white).wordSide(true)).header)
    }

    @Test
    fun aPageWithNoHeaderWordOffersNoHeaderSide() {
        val st = Settings(names = listOf(""))
        val c = settingsChrome(chromeOf(measurer, fonts, s, density, "", emptyList(), null), HeaderLook.Settings)
        val p = SettingsPaint(st.d, c, 0, bands, Ink.white)
        assertNull("an empty header word offers no side (funeOS player/ui/app.cpp App::morph_side :32356-32357, v0.4.5)", p.wordSide(false))
        assertNull(p.wordSide(true))
    }

    @Test
    fun aRowPartlyBelowTheContentBottomOffersNoRowWord() {
        val st = Settings(List(ROWS) { choice("r$it") })
        val p = st.paint()
        val cut = (0 until ROWS).first { p.rowY(it) + st.m.heights(st.m.pivot)[it] > p.bottom }
        assertTrue("premise: the row starts inside the content", p.rowY(cut) < p.bottom)
        assertNotNull("premise: the row above it is whole", p.rowSide(cut - 1))
        assertNull(p.rowSide(cut))
    }

    @Test
    fun aRowPartlyAboveTheContentTopOffersNoRowWord() {
        val st = Settings(List(ROWS) { choice("r$it") })
        st.m.pane(st.m.pivot).px = st.m.heights(st.m.pivot)[0] / 2
        val p = st.paint()
        assertNull(p.rowSide(0))
        assertNotNull("premise: the next row is whole", p.rowSide(1))
    }

    @Test
    fun aTwoLineTitleOffersNoRowWord() {
        val long = SettingRow(RESCAN, "rescan library", "", SettingKind.Action, shows = listOf("scanning"))
        val st = Settings(listOf(choice(EQ), long))
        assertEquals("premise: the title splits", 2, st.d.ink(long).lines.size)
        val p = st.paint()
        assertNotNull(p.rowSide(0))
        assertNull(p.rowSide(1))
    }

    @Test
    fun aTitleThatRunsIntoItsValueOffersNoRowWord() {
        val long = SettingRow(PLAY, "playthroughwhenthequeueends", "stopafterthecurrentsong")
        val st = Settings(listOf(choice(EQ), long))
        val k = st.d.ink(long)
        assertEquals("premise: one title line", 1, k.lines.size)
        assertTrue("premise: the title passes the value's clip", k.titleX64 + pen64(k.title[0].width) > pen64(k.clipX.toFloat()))
        val p = st.paint()
        assertNotNull(p.rowSide(0))
        assertNull(p.rowSide(1))
    }

    @Test
    fun aSwatchRowOffersNoRowWord() {
        val st = Settings(listOf(choice(EQ), choice(EQ + "2", EQ).copy(swatch = Color.Red)))
        val p = st.paint()
        assertNotNull(p.rowSide(0))
        assertNull(p.rowSide(1))
    }

    @Test
    fun anEditedRowOffersNoRowWord() {
        val st = Settings()
        val p = st.paint()
        assertNotNull("premise: the row offers its word", p.rowSide(EQ_ROW))
        st.m.edit(CROSSFEED, false)
        assertNull("no row offers a word while one is edited", p.rowSide(EQ_ROW))
    }

    companion object {
        private const val W = 720
        private const val H = 1280
        private const val SDK = 35
        private const val OFF = "off"
        private const val EQ = "eq"
        private const val EAR = "earEq"
        private const val CROSSFEED = "crossfeed"
        private const val PLAY = "playThrough"
        private const val RESCAN = "rescan"
        private const val EFFECTS = "effects"
        private const val LIBRARY = "library"
        private const val HP = "hp"
        private const val BT = "bt"
        private const val EQ_ROW = 1
        private const val CROSSFEED_ROW = 2
        private const val ROWS = 24
        private const val LAND = 2000L
        private const val FRAME = 16L
        private const val BOARD = "a105"
        private val WORDS = listOf("off", "on")
    }
}
