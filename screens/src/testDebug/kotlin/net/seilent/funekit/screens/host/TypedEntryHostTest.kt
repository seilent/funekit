package net.seilent.funekit.screens.host

import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.runBlocking
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Row
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kept
import net.seilent.funekit.kit.MenuForm
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.motion.Overlay
import net.seilent.funekit.px
import net.seilent.funekit.scale
import net.seilent.funekit.screens.eq.EqChoice
import net.seilent.funekit.screens.eq.EqId
import net.seilent.funekit.screens.eq.EqKind
import net.seilent.funekit.screens.eq.EqModel
import net.seilent.funekit.screens.eq.EqOutcome
import net.seilent.funekit.screens.eq.EqPage
import net.seilent.funekit.screens.eq.EqPivot
import net.seilent.funekit.screens.eq.EqRowsPane
import net.seilent.funekit.screens.eq.ask
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.nowplaying.AdjustHud
import net.seilent.funekit.screens.music.nowplaying.NpAct
import net.seilent.funekit.screens.music.nowplaying.NpShown
import net.seilent.funekit.screens.music.nowplaying.OffsetEdit
import net.seilent.funekit.screens.music.nowplaying.offsetAsk
import net.seilent.funekit.screens.music.search.ImeInsets
import net.seilent.funekit.screens.music.testFake
import net.seilent.funekit.screens.settings.AimKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.max

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w720dp-h1280dp-mdpi")
class TypedEntryHostTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val none = Insets(0, 0, 0, 0)
    private val page = scale(Window(W, H, SDK, none, none, none, none, none), Nav.None, Surface.Page)
    private val fake = testFake(FakeSet.Demo)
    private val idle = IdleClock(0L)
    private var imeAt by mutableIntStateOf(0)
    private val ime = ImeInsets({ imeAt }, { imeAt })
    private val dones = mutableListOf<String>()
    private val keys = Keys()
    private lateinit var app: TestApp

    private class Keys : SoftwareKeyboardController {
        var shows = 0
        var hides = 0

        override fun show() {
            shows++
        }

        override fun hide() {
            hides++
        }
    }

    private fun now(): Long = rule.mainClock.currentTime

    private fun apply() = rule.runOnUiThread { Snapshot.sendApplyNotifications() }

    private fun frames(n: Int) = repeat(n) {
        apply()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun idleFor(ms: Long) {
        apply()
        rule.mainClock.advanceTimeBy(ms)
        apply()
    }

    private fun launch(rows: TestEqRows? = null, playing: Boolean = false, edit: OffsetEdit? = null): TestApp {
        if (playing) runBlocking { fake.player.play(Listing.Songs, fake.library.generation.value, 0, 0) }
        val src = MusicSource(fake.library, fake.player, fake.quickplay, fake.favorites, fake.playlists, fake.lyrics)
        app = TestApp(page, page, src, StillLevel) { now() }.also {
            it.idle = idle
            it.ime = ime
            it.keys = keys
            it.edit = edit
            it.lyricsOn = edit != null
            if (rows != null) {
                rows.opens = { e -> it.host.typed(e.ask()) != null }
                it.eqList = listOf(EqPage(ID, EqRowsPane(EQ, rows)))
            }
            it.compose(rule, true)
            rule.waitForIdle()
            rule.mainClock.autoAdvance = false
        }
        val sc = if (rows != null) TestScreen.Eq(app.stack.entry(), ID, HP) else TestScreen.Music(MusicEntry(app.stack.entry(), MusicPage.Hub))
        rule.runOnIdle { app.stack.reset(listOf(sc)) }
        frames(OPEN_FRAMES)
        if (playing) until("premise: the queue's track shows") { npHasTrack(app.music.np) }
        rule.runOnIdle { idle.resumed(true, now()) }
        frames(1)
        return app
    }

    private fun until(what: String, ok: () -> Boolean) {
        var n = 0
        while (!rule.runOnIdle(ok)) {
            frames(1)
            assertTrue(what, ++n < MAX_FRAMES)
        }
    }

    private fun eqApp(rows: TestEqRows = TestEqRows(outputs())): Pair<TestApp, EqModel> {
        val a = launch(rows)
        return a to rule.runOnIdle { a.models[a.stack.top!!.entry] as EqModel }
    }

    private fun outputs(target: Long? = null): List<EqPivot> = listOf(parametric(HP_SLOT, HP, listOf(testBand(0), testBand(1)), target = target))

    private fun presets(rows: TestEqRows) {
        rows.choiceOf = { _, _ -> listOf(EqChoice("custom", "custom"), EqChoice(PRESET_KEY, PRESET)) }
        rows.currentOf = { _, _ -> PRESET_KEY }
    }

    private fun ask(
        start: String = "",
        text: Boolean = true,
        extras: String = "",
        unit: String = "",
        decimals: Int = 0,
        max: Int = NAME_MAX,
        refusal: (String) -> String? = { null },
        reopen: Boolean = false,
    ) = TypedAsk(TITLE, start, text, extras, unit, decimals, 1, max, refusal, { dones += it }, reopen)

    private fun open(a: TypedAsk): TypedRun {
        assertNotNull("premise: the entry opens", rule.runOnIdle { app.host.typed(a) })
        frames(OPEN_FRAMES)
        return run()
    }

    private fun run(): TypedRun {
        val r = rule.runOnIdle { app.host.entry }
        assertNotNull("premise: an entry runs", r)
        assertSame("premise: the entry is up", r!!.over, rule.runOnIdle { app.stack.overlay })
        return r
    }

    private fun type(r: TypedRun, t: String) {
        rule.runOnIdle { r.state.setTextAndPlaceCursorAtEnd(t) }
        frames(1)
    }

    private fun done() {
        rule.onNode(hasImeAction(ImeAction.Done), useUnmergedTree = true).performImeAction()
        frames(1)
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        frames(CUT_FRAMES)
    }

    private fun imeTo(px: Int) {
        rule.runOnIdle { imeAt = px }
        frames(2)
    }

    private fun gone(): Boolean = rule.runOnIdle { app.stack.overlay == null || app.stack.overlay?.kind != OverKind.Keyboard }

    private fun settle() = frames(OPEN_FRAMES)

    private fun fieldCenter(): Offset {
        val k = page.kept()
        val f = entryField(k, k.left - page.left)
        return Offset((f.x0 + f.x1) / 2f, (f.y0 + f.y1) / 2f)
    }

    private fun tap(o: Offset) {
        rule.onRoot().performTouchInput {
            down(o)
            up()
        }
        frames(2)
    }

    private fun discardAsked(r: TypedRun) {
        assertTrue("the back asks discard text?", rule.runOnIdle { r.asking })
        assertEquals("discard text?", rule.runOnIdle { r.menu.title })
        assertEquals(listOf("discard", "keep"), rule.runOnIdle { r.menu.items })
        assertEquals("focus on keep", 1, rule.runOnIdle { r.menu.focus.row })
    }

    private fun shot(): Bitmap {
        val v = rule.activity.findViewById<View>(android.R.id.content)
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(b)) }
        return b
    }

    private fun fieldInk(): Int {
        val k = page.kept()
        val f = entryField(k, k.left - page.left)
        val ring = px(Tok.kb_fieldBorder, k.ppu)
        val y0 = max(f.y0 + ring, px(Tok.toastHeight, page.ppu))
        val b = shot()
        val ground = b.getPixel(f.x1 - ring - 1, y0)
        return (y0 until f.y1 - ring).sumOf { y -> (f.x0 + ring until f.x1 - ring).count { x -> b.getPixel(x, y) != ground } }
    }

    private fun holdNumber(hud: AdjustHud) {
        shot()
        val x = px(Tok.edge, page.stdPpu) + 2f
        val y = px(page.board.overlayRingY, page.stdPpu) - 2f
        rule.onRoot().performTouchInput { down(Offset(x, y)) }
        var n = 0
        while (hud.shown && n < OPEN_FRAMES) {
            frames(1)
            n++
        }
        frames(CUT_FRAMES)
        rule.onRoot().performTouchInput { up() }
        frames(OPEN_FRAMES)
    }

    private fun tapRow(m: EqModel, key: String) {
        rule.runOnIdle { app.host.eqTap(m, m.rows(m.pivot).first { it.key == key }) }
        frames(OPEN_FRAMES)
    }

    private fun holdItem(i: Int) {
        assertTrue("premise: the item takes an entry", rule.runOnIdle { app.menuHost.hold!!(i) })
        frames(OPEN_FRAMES)
    }

    private fun pick(i: Int) {
        rule.runOnIdle { if (app.menuHost.act(i)) app.stack.accept() }
        frames(OPEN_FRAMES)
    }

    private fun typeValue(m: EqModel, rows: TestEqRows, key: String) {
        assertTrue("premise: the row takes a type value sheet", rule.runOnIdle { (app.eqList.single().pane as EqRowsPane).hold(m.names[m.pivot], m.rows(m.pivot).first { it.key == key }, app.host.actsOf(m)) })
        frames(OPEN_FRAMES)
        pick(0)
        assertTrue("premise: the type value pick opens an entry", rows.entries.isNotEmpty())
    }

    private fun bandSheetBack(m: EqModel) {
        assertNotNull("the band sheet returns", rule.runOnIdle { app.host.fieldSheet })
        assertEquals("over the page", OverKind.Sheet, rule.runOnIdle { app.stack.overlay?.kind })
        assertTrue("premise: on the eq page", rule.runOnIdle { app.stack.top?.let { app.models[it.entry] } } === m)
    }

    private fun editor(): EditorInfo = rule.runOnIdle {
        fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } } ?: emptyList())
        val v = views(rule.activity.window.decorView).firstOrNull { it.onCheckIsTextEditor() }
        assertNotNull("premise: a view holds the text input session", v)
        EditorInfo().also { assertNotNull("premise: the session gives an input connection", v!!.onCreateInputConnection(it)) }
    }

    private fun t7(): Boolean = rule.runOnIdle {
        val t = app.stack.turn
        t != null && t.kind == MoveKind.T7 && t.to?.let(app.host::isNp) == true
    }

    private fun noNowPlayingFor(ms: Long, what: String) {
        settle()
        assertTrue("premise: $what: the entry is gone", gone())
        idleFor(ms)
        frames(1)
        assertFalse("$what: now playing does not open", t7() || rule.runOnIdle { app.stack.top?.let(app.host::isNp) == true })
    }

    @Test
    fun anEntryOpensBehindACutInTheSameFrame() {
        launch()
        rule.runOnIdle { app.host.openMenu(MenuForm.Sheet, "sheet", listOf("one"), false, -1, 0, false, { true }) }
        settle()
        assertEquals("premise: a sheet is up", OverKind.Sheet, rule.runOnIdle { app.stack.overlay?.kind })
        val opened = rule.runOnIdle {
            app.stack.cut()
            app.host.typed(ask()) != null
        }
        assertTrue("the entry is taken with the sheet still up", opened)
        frames(CUT_FRAMES)
        assertEquals("it opens behind the cut", OverKind.Keyboard, rule.runOnIdle { app.stack.overlay?.kind })
    }

    @Test
    fun aPickWhoseActOpensAnEntryAndAnswersTrueLeavesTheEntryUp() {
        launch()
        rule.runOnIdle {
            app.host.openMenu(MenuForm.Sheet, "sheet", listOf("one"), false, -1, 0, false, {
                app.host.typed(ask())
                true
            })
        }
        settle()
        assertEquals("premise: a sheet is up", OverKind.Sheet, rule.runOnIdle { app.stack.overlay?.kind })
        pick(0)
        val up = rule.runOnIdle { app.stack.overlay }
        assertEquals("the entry the pick opened is up", OverKind.Keyboard, up?.kind)
        assertSame("it is the running entry's", rule.runOnIdle { app.host.entry?.over }, up)
        assertFalse("and not closing", up!!.closing)
    }

    @Test
    fun anEntryAskedWhileAnOpenIsPendingOpensNothing() {
        launch()
        val opened = rule.runOnIdle {
            app.stack.open(Overlay(OverKind.Sheet))
            app.host.typed(ask()) != null
        }
        assertFalse("an entry asked while an open holds the slot is refused", opened)
        settle()
        assertEquals(OverKind.Sheet, rule.runOnIdle { app.stack.overlay?.kind })
        assertNull("no entry runs", rule.runOnIdle { app.host.entry })
    }

    @Test
    fun aTypedEntryReturnsItsKeyboardOverlay() {
        launch()
        val o = rule.runOnIdle { app.host.typed(ask(start = ROOM)) }
        assertNotNull("the entry returns its overlay", o)
        assertEquals(OverKind.Keyboard, o!!.kind)
        settle()
        assertSame("the returned overlay is the one up", o, rule.runOnIdle { app.stack.overlay })
        assertSame("and the entry's", o, rule.runOnIdle { app.host.entry?.over })
    }

    @Test
    fun aRefusedTypedEntryReturnsNone() {
        launch()
        val o = rule.runOnIdle {
            app.stack.open(Overlay(OverKind.Sheet))
            app.host.typed(ask())
        }
        assertNull("an entry refused while an open holds the slot returns no overlay", o)
    }

    @Test
    fun theAppEndsItsTypedEntryByItsOverlay() {
        launch()
        val o = checkNotNull(rule.runOnIdle { app.host.typed(ask(start = ROOM)) })
        settle()
        val r = run()
        rule.runOnIdle { app.host.endTyped(o) }
        frames(CUT_FRAMES)
        assertTrue("an unedited entry's end closes it as its back does", rule.runOnIdle { r.ended && r.over.closing })
        settle()
        assertTrue(gone())
        assertEquals("with no done", emptyList<String>(), dones)
        val e = checkNotNull(rule.runOnIdle { app.host.typed(ask(start = ROOM)) })
        settle()
        val edited = run()
        type(edited, DRAFT)
        rule.runOnIdle { app.host.endTyped(e) }
        frames(CUT_FRAMES)
        discardAsked(edited)
    }

    @Test
    fun anEndForAnotherOverlayLeavesTheEntryUp() {
        launch()
        val first = checkNotNull(rule.runOnIdle { app.host.typed(ask(start = ROOM)) })
        settle()
        back()
        settle()
        assertTrue("premise: the first entry ended", gone())
        val r = open(ask(start = ROOM))
        rule.runOnIdle {
            app.host.endTyped(Overlay(OverKind.Keyboard))
            app.host.endTyped(first)
        }
        settle()
        assertSame("an end for another overlay or for an ended entry's leaves the entry up", r.over, rule.runOnIdle { app.stack.overlay })
        assertFalse(rule.runOnIdle { r.ended || r.over.closing })
    }

    @Test
    fun theFieldAsksForFuneosFlags() {
        launch()
        open(ask(start = "Room One"))
        val text = editor()
        assertEquals("a text entry asks for no suggestions", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, text.inputType)
        assertEquals(EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI, text.imeOptions)
        back()
        settle()
        open(ask(start = "0.0", text = false, extras = "-.", unit = "db", decimals = 1, max = ENTRY_MAX))
        val signed = editor()
        assertEquals("a gain entry asks for a signed decimal number", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or InputType.TYPE_NUMBER_FLAG_DECIMAL, signed.inputType)
        assertEquals(EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI, signed.imeOptions)
        back()
        settle()
        open(ask(start = "1000", text = false, unit = "hz", max = ENTRY_MAX))
        assertEquals("a frequency entry asks for a plain number", InputType.TYPE_CLASS_NUMBER, editor().inputType)
    }

    @Test
    fun aTapOnTheFieldRaisesTheIme() {
        launch()
        val r = open(ask())
        val before = rule.runOnIdle { r.shows }
        val shown = rule.runOnIdle { keys.shows }
        tap(fieldCenter())
        assertEquals("a tap on the field asks the keyboard up", before + 1, rule.runOnIdle { r.shows })
        assertEquals("the keyboard controller shows", shown + 1, rule.runOnIdle { keys.shows })
        tap(Offset(fieldCenter().x, (page.heightPx - 2).toFloat()))
        assertEquals("a tap off the field asks nothing", before + 1, rule.runOnIdle { r.shows })
        assertEquals(shown + 1, rule.runOnIdle { keys.shows })
    }

    @Test
    fun aTapDuringTheCloseShowsNoIme() {
        launch()
        val r = open(ask())
        back()
        assertTrue("premise: the back closes the entry", rule.runOnIdle { r.ended && app.stack.overlay === r.over && r.over.closing })
        val before = rule.runOnIdle { r.shows }
        tap(fieldCenter())
        assertEquals("a tap during the close asks no keyboard", before, rule.runOnIdle { r.shows })
    }

    @Test
    fun aDoneUnderTheMinimumDoesNothing() {
        launch()
        val r = open(ask())
        done()
        assertFalse("a done under the minimum keeps the entry", rule.runOnIdle { r.ended })
        assertSame(r.over, rule.runOnIdle { app.stack.overlay })
        assertEquals("and sends nothing", emptyList<String>(), dones)
    }

    @Test
    fun aRefusalToastsTheTitleOverItAndKeepsTheField() {
        launch()
        val r = open(ask(refusal = { if (it == TAKEN) "name taken" else null }))
        type(r, TAKEN)
        val shows = rule.runOnIdle { app.toast.shows }
        done()
        assertEquals("the refusal toasts", shows + 1, rule.runOnIdle { app.toast.shows })
        assertEquals("the title", TITLE, rule.runOnIdle { app.toast.artist })
        assertEquals("over the refusal", "name taken", rule.runOnIdle { app.toast.title })
        assertTrue("the field stays", rule.runOnIdle { r.live && app.stack.overlay === r.over })
        assertEquals("with its text", TAKEN, rule.runOnIdle { r.text })
        assertEquals("nothing is sent", emptyList<String>(), dones)
    }

    @Test
    fun aRefusalToastDrawsTheFieldBareUntilItGoes() {
        launch()
        val r = open(ask(refusal = { if (it == TAKEN) "name taken" else null }))
        type(r, TAKEN)
        settle()
        assertTrue("premise: with no toast the field draws its text and cursor", fieldInk() > 0)
        done()
        settle()
        assertTrue("premise: the refusal toast shows", rule.runOnIdle { app.toast.visible(now()) && app.toast.title == "name taken" })
        assertEquals(
            "the field draws its ring only while the toast shows (funeOS player/ui/app.cpp App::over_render :36125-36126, player/ui/keyboard.cpp Keyboard::render :781, draw_field :713-715, v0.4.5)",
            0,
            fieldInk(),
        )
        idleFor(Tok.motion_toastHold.toLong())
        settle()
        assertFalse("premise: the toast has gone", rule.runOnIdle { app.toast.visible(now()) })
        assertEquals("premise: the field keeps its text", TAKEN, rule.runOnIdle { r.text })
        assertTrue("the text and cursor are back once the toast has gone", fieldInk() > 0)
    }

    @Test
    fun aNumberDoneWithTheStartTextClosesAndSendsNothing() {
        launch()
        val r = open(ask(start = "0.0", text = false, extras = "-.", unit = "db", decimals = 1, max = ENTRY_MAX))
        done()
        assertTrue("the done closes the entry", rule.runOnIdle { r.ended })
        settle()
        assertTrue(gone())
        assertEquals("an unedited number sends nothing", emptyList<String>(), dones)
    }

    @Test
    fun aTextDoneWithTheStartTextRunsItsDone() {
        launch()
        open(ask(start = ROOM))
        done()
        settle()
        assertTrue(gone())
        assertEquals("a text done runs with the start text", listOf(ROOM), dones)
    }

    @Test
    fun aNameOverTheCapOpensEdited() {
        launch()
        val long = "ア".repeat(LONG_KANA)
        val r = open(ask(start = long))
        assertEquals("the shown text is cut on a code point under the cap", "ア".repeat(LONG_KANA - 1), rule.runOnIdle { r.text })
        assertTrue("the cut name is an edit", rule.runOnIdle { r.edited })
        back()
        discardAsked(r)
    }

    @Test
    fun anEmptiedFieldsBackCloses() {
        launch()
        val r = open(ask(start = ROOM))
        type(r, "")
        back()
        assertFalse("an emptied field asks nothing", rule.runOnIdle { r.asking })
        assertTrue("its back closes the entry", rule.runOnIdle { r.ended })
    }

    @Test
    fun aStoreRefusalReopensOnTheTypedText() {
        val rows = TestEqRows(outputs()).also {
            presets(it)
            it.answer = EqOutcome.NameTaken
        }
        val (_, m) = eqApp(rows)
        tapRow(m, RENAME)
        val r = run()
        assertEquals("premise: the rename holds the preset's name", PRESET, rule.runOnIdle { r.text })
        type(r, TYPED)
        done()
        settle()
        assertEquals("the store is asked", "rename $HP_SLOT $PRESET_KEY $TYPED", rows.sends.last())
        assertEquals("the store's refusal toasts", "name taken", rule.runOnIdle { app.toast.title })
        val again = run()
        assertNotSame("a new entry opens", r, again)
        assertEquals("on the typed text", TYPED, rule.runOnIdle { again.text })
    }

    @Test
    fun anEditedBackAsksDiscardOverTheBarePanel() {
        launch()
        val r = open(ask(start = ROOM))
        type(r, DRAFT)
        back()
        discardAsked(r)
        assertFalse("the entry stays up under the dialog", rule.runOnIdle { r.ended })
        assertSame(r.over, rule.runOnIdle { app.stack.overlay })
        assertFalse("the field is not live under the dialog", rule.runOnIdle { r.live })
    }

    @Test
    fun theDialogsBackKeepsTheText() {
        launch()
        val r = open(ask(start = ROOM))
        type(r, DRAFT)
        back()
        discardAsked(r)
        back()
        assertTrue("the dialog's back runs the dialog's hide", rule.runOnIdle { r.asking && r.dlg.closing })
        settle()
        assertFalse("the dialog's back keeps the entry", rule.runOnIdle { r.asking || r.ended })
        assertEquals("with its text", DRAFT, rule.runOnIdle { r.text })
        assertSame(r.over, rule.runOnIdle { app.stack.overlay })
    }

    @Test
    fun keepReturnsToTheFieldWithNoMotion() {
        launch()
        val r = open(ask(start = ROOM))
        type(r, DRAFT)
        back()
        discardAsked(r)
        val shows = rule.runOnIdle { r.shows }
        val shown = rule.runOnIdle { keys.shows }
        rule.runOnIdle { app.host.entryPick(1) }
        frames(1)
        assertTrue("keep returns to the field", rule.runOnIdle { r.live })
        assertFalse("with no motion", rule.runOnIdle { r.over.closing || r.over.moving(now()) })
        assertEquals("and the keyboard asked up again", shows + 1, rule.runOnIdle { r.shows })
        frames(1)
        assertEquals("through the keyboard controller", shown + 1, rule.runOnIdle { keys.shows })
        assertEquals(DRAFT, rule.runOnIdle { r.text })
    }

    @Test
    fun discardClosesWithNoMotionAndNoDone() {
        launch()
        val r = open(ask(start = ROOM))
        type(r, DRAFT)
        back()
        discardAsked(r)
        rule.runOnIdle { app.host.entryPick(0) }
        frames(CUT_FRAMES)
        assertNull("discard cuts the entry at once", rule.runOnIdle { app.stack.overlay })
        assertFalse("with no close motion", rule.runOnIdle { r.over.closing })
        assertEquals("and runs no done", emptyList<String>(), dones)
    }

    @Test
    fun aDiscardDuringTheRiseCloses() {
        launch()
        assertNotNull(rule.runOnIdle { app.host.typed(ask(start = ROOM)) })
        frames(CUT_FRAMES)
        val r = run()
        type(r, DRAFT)
        back()
        assertTrue("premise: the entry still rises", rule.runOnIdle { r.over.moving(now()) && !r.over.closing })
        rule.runOnIdle { app.host.entryPick(0) }
        frames(CUT_FRAMES)
        assertNull("a discard during the rise cuts the entry", rule.runOnIdle { app.stack.overlay })
    }

    @Test
    fun anUneditedBackCloses() {
        launch()
        val r = open(ask(start = ROOM))
        back()
        assertFalse(rule.runOnIdle { r.asking })
        assertTrue("an unedited back closes the entry", rule.runOnIdle { r.over.closing })
        settle()
        assertTrue(gone())
        assertEquals(emptyList<String>(), dones)
    }

    @Test
    fun theImeFallAfterItRoseRunsTheBack() {
        launch()
        val r = open(ask(start = ROOM))
        imeTo(IME_PX)
        imeTo(0)
        assertTrue("the keyboard's fall after its rise runs the back", rule.runOnIdle { r.ended })
    }

    @Test
    fun aFallWhileAwayKeepsTheEntry() {
        launch()
        val r = open(ask(start = ROOM))
        imeTo(IME_PX)
        rule.runOnIdle { idle.focus(false, now()) }
        frames(1)
        imeTo(0)
        assertTrue("a fall while away keeps the entry", rule.runOnIdle { r.live && app.stack.overlay === r.over })
        val shows = rule.runOnIdle { r.shows }
        val shown = rule.runOnIdle { keys.shows }
        rule.runOnIdle { idle.focus(true, now()) }
        frames(2)
        assertEquals("the return asks the keyboard up again", shows + 1, rule.runOnIdle { r.shows })
        assertEquals("through the keyboard controller", shown + 1, rule.runOnIdle { keys.shows })
    }

    @Test
    fun aLeaveWithTheImeUpAsksOnceThroughItsOwnHide() {
        launch()
        val r = open(ask(start = ROOM))
        imeTo(IME_PX)
        type(r, DRAFT)
        var left = 0
        rule.runOnIdle { app.host.leaveEntry({ left++ }) }
        frames(1)
        discardAsked(r)
        imeTo(0)
        assertTrue("the entry's own hide runs no back", rule.runOnIdle { r.asking && !r.dlg.closing })
        assertEquals("nor the jump", 0, left)
        rule.runOnIdle { app.host.entryPick(0) }
        frames(1)
        assertEquals("discard runs the jump once", 1, left)
    }

    @Test
    fun aJumpWhileTheDialogShowsRunsOnDiscard() {
        launch()
        val r = open(ask(start = ROOM))
        type(r, DRAFT)
        back()
        discardAsked(r)
        var jumped = 0
        var kept = 0
        rule.runOnIdle { app.host.leaveEntry({ jumped++ }) { kept++ } }
        frames(1)
        assertEquals("the jump waits on the dialog", 0, jumped)
        assertTrue(rule.runOnIdle { r.asking })
        rule.runOnIdle { app.host.entryPick(0) }
        settle()
        assertEquals("discard runs it", 1, jumped)
        assertEquals("and not its kept", 0, kept)
    }

    @Test
    fun leaveEntryClosesAnUneditedEntryAndRunsItsJump() {
        launch()
        val r = open(ask(start = ROOM))
        var jumped = 0
        rule.runOnIdle { app.host.leaveEntry({ jumped++ }) }
        frames(CUT_FRAMES)
        assertEquals("the jump runs", 1, jumped)
        assertTrue("the entry drops", rule.runOnIdle { r.ended && app.stack.overlay == null })
    }

    @Test
    fun anUneditedLeaveDuringTheRiseHidesTheIme() {
        launch()
        assertNotNull(rule.runOnIdle { app.host.typed(ask(start = ROOM)) })
        frames(CUT_FRAMES)
        val r = run()
        assertTrue("premise: the entry still rises", rule.runOnIdle { r.over.moving(now()) })
        val hides = rule.runOnIdle { keys.hides }
        rule.runOnIdle { app.host.leaveEntry({}) }
        settle()
        assertTrue("premise: the leave drops the entry", rule.runOnIdle { r.ended && app.stack.overlay == null })
        assertTrue("the leave hides the keyboard", rule.runOnIdle { keys.hides } > hides)
    }

    @Test
    fun aStackResetEndsTheEntryAndHidesTheIme() {
        launch()
        val r = open(ask(start = ROOM))
        val hides = rule.runOnIdle { keys.hides }
        rule.runOnIdle { app.stack.reset(listOf(TestScreen.Music(MusicEntry(app.stack.entry(), MusicPage.Hub)))) }
        settle()
        assertNull("premise: the reset drops the keyboard", rule.runOnIdle { app.stack.overlay })
        assertTrue("the reset ends the run", rule.runOnIdle { r.ended })
        assertNull("and the host lets it go", rule.runOnIdle { app.host.entry })
        assertTrue("the reset hides the keyboard", rule.runOnIdle { keys.hides } > hides)
    }

    @Test
    fun aLeaveBeforeTheOpenLandsDropsTheEntry() {
        launch()
        var jumped = 0
        val r = rule.runOnIdle {
            assertNotNull("premise: the entry opens", app.host.typed(ask(start = ROOM)))
            val run = checkNotNull(app.host.entry)
            app.host.leaveEntry({ jumped++ })
            run
        }
        assertEquals("the jump runs", 1, jumped)
        settle()
        assertTrue("the entry never stays up", rule.runOnIdle { r.ended && app.stack.overlay == null })
    }

    @Test
    fun aLeavesJumpOpensAnOverlayWithItsOwnBack() {
        launch()
        open(ask(start = ROOM))
        var o: Overlay? = null
        rule.runOnIdle { app.host.leaveEntry({ o = app.host.openMenu(MenuForm.Sheet, "sheet", listOf("one"), false, -1, 0, false, { true }) }) }
        settle()
        assertNotNull("premise: the jump opens a sheet", o)
        assertSame("premise: the jump's sheet is up", o, rule.runOnIdle { app.stack.overlay })
        assertNull("the entry's cut hands the sheet no back", rule.runOnIdle { o!!.back })
    }

    @Test
    fun theDialogReframesOnAPageScaleChange() {
        launch()
        val r = open(ask(start = ROOM))
        type(r, DRAFT)
        back()
        discardAsked(r)
        val shorter = scale(Window(W, H_SHORT, SDK, none, none, none, none, none), Nav.None, Surface.Page)
        rule.runOnIdle { app.page = shorter }
        settle()
        assertTrue("premise: the dialog still shows", rule.runOnIdle { r.asking })
        assertEquals("the dialog frames on the new page", px(shorter.stdContentBottom, shorter.stdPpu), rule.runOnIdle { r.menu.bottomPx })
    }

    @Test
    fun aKeyUnderTheDialogLeavesTheText() {
        launch()
        val r = open(ask(start = ROOM))
        type(r, DRAFT)
        back()
        discardAsked(r)
        rule.onNode(isFocused(), useUnmergedTree = true).performKeyInput { pressKey(Key.A) }
        frames(1)
        assertEquals("a key under the dialog leaves the text", DRAFT, rule.runOnIdle { r.text })
    }

    @Test
    fun aKeepRunsTheLeavesKeptAndNotItsJump() {
        launch()
        val r = open(ask(start = ROOM))
        type(r, DRAFT)
        var jumped = 0
        var kept = 0
        var replaced = 0
        rule.runOnIdle { app.host.leaveEntry({ jumped++ }) { replaced++ } }
        frames(1)
        discardAsked(r)
        rule.runOnIdle { app.host.leaveEntry({ jumped++ }) { kept++ } }
        assertEquals("a second leave replaces the first, which hears kept", 1, replaced)
        rule.runOnIdle { app.host.entryPick(1) }
        frames(1)
        assertEquals("keep runs the leave's kept", 1, kept)
        assertEquals("and no jump", 0, jumped)
        assertTrue("the field is live again", rule.runOnIdle { r.live })
    }

    @Test
    fun anEntryEndedUnderItsDialogRunsTheLeavesKept() {
        launch()
        val r = open(ask(start = ROOM))
        type(r, DRAFT)
        var jumped = 0
        var kept = 0
        rule.runOnIdle { app.host.leaveEntry({ jumped++ }) { kept++ } }
        frames(1)
        discardAsked(r)
        rule.runOnIdle { app.stack.reset(listOf(TestScreen.Music(MusicEntry(app.stack.entry(), MusicPage.Hub)))) }
        settle()
        assertNull("premise: the reset drops the entry", rule.runOnIdle { app.stack.overlay })
        assertEquals("an entry ended under its dialog runs the leave's kept", 1, kept)
        assertEquals("and no jump", 0, jumped)
    }

    @Test
    fun aHardwareEnterRunsDone() {
        launch()
        val r = open(ask(start = ROOM))
        type(r, DRAFT)
        rule.onNode(hasImeAction(ImeAction.Done), useUnmergedTree = true).performKeyInput { pressKey(Key.Enter) }
        frames(1)
        assertEquals("a hardware enter runs done", listOf(DRAFT), dones)
    }

    @Test
    fun aHeldBandFieldReturnsAfterADone() {
        val rows = TestEqRows(outputs())
        val (_, m) = eqApp(rows)
        tapRow(m, BAND_0)
        holdItem(FREQ)
        val r = run()
        type(r, "2000")
        done()
        settle()
        assertEquals("the done sends the value", "band $HP_SLOT 0 Freq 2000000", rows.sends.last())
        bandSheetBack(m)
    }

    @Test
    fun aHeldBandFieldReturnsAfterABack() {
        val (_, m) = eqApp()
        tapRow(m, BAND_0)
        holdItem(FREQ)
        run()
        back()
        settle()
        bandSheetBack(m)
    }

    @Test
    fun aHeldBandFieldReturnsAfterADiscard() {
        val (_, m) = eqApp()
        tapRow(m, BAND_0)
        holdItem(FREQ)
        val r = run()
        type(r, "2000")
        back()
        discardAsked(r)
        rule.runOnIdle { app.host.entryPick(0) }
        settle()
        bandSheetBack(m)
    }

    @Test
    fun aHeldBandHudNumberReturnsToTheSheetAndItsHud() {
        val (_, m) = eqApp()
        tapRow(m, BAND_0)
        pick(GAIN)
        val hud = rule.runOnIdle { app.host.fieldSheet!!.hud }
        assertTrue("premise: the gain hud is up", rule.runOnIdle { hud.shown })
        holdNumber(hud)
        val r = run()
        assertTrue("premise: the entry returns with the adjust", r.ask.reopen && r.ask.adjust)
        type(r, "3.5")
        done()
        settle()
        bandSheetBack(m)
        assertTrue("with its hud", rule.runOnIdle { app.host.fieldSheet?.hud?.shown == true })
        assertEquals("its field in edit under the hud", GAIN, rule.runOnIdle { app.menu.edit })
    }

    @Test
    fun aHeldEqHudNumberReturnsToNothing() {
        val rows = TestEqRows(outputs())
        val (_, m) = eqApp(rows)
        tapRow(m, PREAMP)
        val hud = rule.runOnIdle { app.stack.overlay?.hud as AdjustHud }
        holdNumber(hud)
        val r = run()
        assertFalse("premise: the hud's entry returns nowhere", r.ask.reopen)
        type(r, "-3.0")
        done()
        settle()
        assertNull("nothing opens after the entry", rule.runOnIdle { app.stack.overlay })
        assertEquals("preamp $HP_SLOT -30", rows.sends.last())
    }

    private inner class Offsets : OffsetEdit {
        val sets = mutableListOf<Int>()
        override var shownMs = START_MS
        override var editing = false

        override fun begin() {
            editing = true
        }

        override fun step(d: Int) {
            shownMs += d
        }

        override fun coarse(d: Int) {}

        override fun keep() {
            editing = false
        }

        override fun restore() {
            editing = false
        }

        override fun entry(adjust: Boolean) {
            app.host.typed(
                offsetAsk(shownMs, adjust) {
                    sets += it
                    shownMs = it
                },
            )
        }

        override fun end() {}
    }

    private fun offsetApp(e: Offsets) {
        launch(edit = e)
        rule.runOnIdle {
            val np = app.music.np
            np.sync(NpShown.of(listOf(Row(1, Kind.Song, "Song", "Artist", null, durationMs = DURATION, album = "Album"))), 0)
            np.lyrics.begin(1)
            np.lyrics.load(1, "[00:01.00]one\n[00:02.00]two", 0)
            np.lyrics.wanted(true)
            np.lyrics.open(1, false)
            app.host.resetNp(listOf(TestScreen.Music(MusicEntry(app.stack.entry(), MusicPage.Hub))))
        }
        settle()
        rule.runOnIdle { app.host.npTap(NpAct.Lyrics) }
        settle()
        rule.runOnIdle { app.host.openOffset() }
        settle()
        assertNotNull("premise: the offset sheet is up", rule.runOnIdle { app.host.fieldSheet })
    }

    @Test
    fun aHeldOffsetRowOpensTheOffsetEntryAndDoneSetsIt() {
        val e = Offsets()
        offsetApp(e)
        holdItem(0)
        val r = run()
        assertEquals("offset", r.ask.title)
        assertEquals("the entry holds the shown offset", START_MS.toString(), rule.runOnIdle { r.text })
        type(r, "-1200")
        done()
        settle()
        assertEquals("done sets the typed offset", listOf(-1200), e.sets)
        assertNotNull("the offset sheet returns", rule.runOnIdle { app.host.fieldSheet })
    }

    @Test
    fun anOffsetOutOfRangeToastsItsRange() {
        val e = Offsets()
        offsetApp(e)
        holdItem(0)
        val r = run()
        type(r, "-70000")
        done()
        assertEquals("offset", rule.runOnIdle { app.toast.artist })
        assertEquals("-60000 to +60000 ms", rule.runOnIdle { app.toast.title })
        assertTrue("the field stays", rule.runOnIdle { r.live })
        assertEquals(emptyList<Int>(), e.sets)
    }

    @Test
    fun aMovedEqTargetDropsTheTypedValue() {
        val rows = TestEqRows(outputs(target = 1L))
        val (_, m) = eqApp(rows)
        typeValue(m, rows, PREAMP)
        val r = run()
        rule.runOnIdle { rows.land { ps -> ps.map { it.copy(target = 2L) } } }
        frames(OPEN_FRAMES)
        type(r, "-3.0")
        done()
        settle()
        assertTrue("a moved target drops the typed value", rows.sends.none { it.startsWith("preamp") })
    }

    @Test
    fun aRenameDoneAfterANewTargetRenamesThePresetItOpenedOn() {
        val rows = TestEqRows(outputs(target = 1L)).also { presets(it) }
        val (_, m) = eqApp(rows)
        tapRow(m, RENAME)
        val r = run()
        type(r, TYPED)
        rule.runOnIdle {
            rows.currentOf = { _, _ -> "custom" }
            rows.land { ps -> ps.map { it.copy(target = 2L) } }
        }
        frames(OPEN_FRAMES)
        assertEquals("premise: the new target moved the current preset", "custom", rule.runOnIdle { rows.current(HP_SLOT, EqKind.Profile) })
        assertEquals("premise: the pivot holds the new target", 2L, rule.runOnIdle { rows.pivots.value.single().target })
        assertSame("premise: the entry is still up", r.over, rule.runOnIdle { app.stack.overlay })
        assertTrue("premise: the entry is live", rule.runOnIdle { r.live })
        assertEquals("premise: with the typed text", TYPED, rule.runOnIdle { r.text })
        done()
        settle()
        assertEquals("the rename goes to the preset the entry opened on", listOf("rename $HP_SLOT $PRESET_KEY $TYPED"), rows.sends)
    }

    @Test
    fun aNewTargetUnderTheDiscardAskLeavesItUpAndTheKeptEntryRenamesItsPreset() {
        val rows = TestEqRows(outputs(target = 1L)).also { presets(it) }
        val (_, m) = eqApp(rows)
        tapRow(m, RENAME)
        val r = run()
        type(r, TYPED)
        back()
        discardAsked(r)
        rule.runOnIdle {
            rows.currentOf = { _, _ -> "custom" }
            rows.land { ps -> ps.map { it.copy(target = 2L) } }
        }
        frames(OPEN_FRAMES)
        assertEquals("premise: the new target moved the current preset", "custom", rule.runOnIdle { rows.current(HP_SLOT, EqKind.Profile) })
        assertEquals("premise: the pivot holds the new target", 2L, rule.runOnIdle { rows.pivots.value.single().target })
        assertTrue("a new target leaves the ask up", rule.runOnIdle { r.asking && !r.dlg.closing })
        assertSame("over the entry", r.over, rule.runOnIdle { app.stack.overlay })
        rule.runOnIdle { app.host.entryPick(1) }
        frames(1)
        assertTrue("premise: keep returns to the field", rule.runOnIdle { r.live })
        assertEquals("premise: keep holds the typed text", TYPED, rule.runOnIdle { r.text })
        done()
        settle()
        assertEquals("the kept entry renames its preset", listOf("rename $HP_SLOT $PRESET_KEY $TYPED"), rows.sends)
    }

    @Test
    fun aStoreReopenedRenameRenamesItsPresetAfterANewTarget() {
        val rows = TestEqRows(outputs(target = 1L)).also {
            presets(it)
            it.answer = EqOutcome.NameTaken
        }
        val (_, m) = eqApp(rows)
        tapRow(m, RENAME)
        val r = run()
        type(r, TYPED)
        done()
        settle()
        assertEquals("premise: the store is asked", listOf("rename $HP_SLOT $PRESET_KEY $TYPED"), rows.sends)
        val again = run()
        assertNotSame("premise: a new entry opens", r, again)
        rule.runOnIdle { rows.answer = EqOutcome.Done }
        rule.runOnIdle {
            rows.currentOf = { _, _ -> "custom" }
            rows.land { ps -> ps.map { it.copy(target = 2L) } }
        }
        frames(OPEN_FRAMES)
        assertEquals("premise: the new target moved the current preset", "custom", rule.runOnIdle { rows.current(HP_SLOT, EqKind.Profile) })
        assertEquals("premise: the pivot holds the new target", 2L, rule.runOnIdle { rows.pivots.value.single().target })
        type(again, ROOM)
        assertTrue("premise: under the name taken toast", rule.runOnIdle { app.toast.visible(now()) && app.toast.title == "name taken" })
        done()
        settle()
        assertEquals("the reopened entry renames its preset", listOf("rename $HP_SLOT $PRESET_KEY $TYPED", "rename $HP_SLOT $PRESET_KEY $ROOM"), rows.sends)
    }

    @Test
    fun typingStampsTheIdleClock() {
        launch()
        val r = open(ask(start = ROOM))
        idleFor(STAMP_GAP)
        val before = rule.runOnIdle { idle.last }
        val at = rule.runOnIdle { now() }
        type(r, DRAFT)
        val last = rule.runOnIdle { idle.last }
        assertTrue("typing stamps the clock, $before to $last", last >= at && last > before)
    }

    @Test
    fun aDoneAfterTwentySecondsWithNoTypingOpensNoNowPlaying() {
        launch(playing = true)
        open(ask(start = ROOM))
        idleFor(RETURN_MS + LATE_MS)
        done()
        noNowPlayingFor(RETURN_MS / 2, "after a done past the wait")
    }

    @Test
    fun aFallAfterTwentySecondsWithNoTypingOpensNoNowPlaying() {
        launch(playing = true)
        val r = open(ask(start = ROOM))
        imeTo(IME_PX)
        idleFor(RETURN_MS + LATE_MS)
        imeTo(0)
        assertTrue("premise: the fall closes the entry", rule.runOnIdle { r.ended })
        noNowPlayingFor(RETURN_MS / 2, "after a fall past the wait")
    }

    @Test
    fun aHandOffBackDoesNotStickToTheEntry() {
        val rows = TestEqRows(outputs())
        val (_, m) = eqApp(rows)
        typeValue(m, rows, PREAMP)
        val r = run()
        val b = rule.runOnIdle { r.over.back }
        assertNotNull("the entry sets its own back", b)
        assertTrue(rule.runOnIdle { b!!() })
        frames(1)
        assertTrue("its own back runs the entry's back, not the hand off's", rule.runOnIdle { r.ended })
    }

    @Test
    fun theLiftDropsAtTheEntrysClose() {
        val rows = TestEqRows(listOf(graphic(HP_SLOT, HP, List(LONG) { 0 })))
        val (_, m) = eqApp(rows)
        val last = rule.runOnIdle { m.rows(m.pivot).lastIndex }
        rule.runOnIdle { m.aimTo(m.base(m.pivot), AimKind.Into) }
        frames(OPEN_FRAMES)
        rule.runOnIdle {
            m.down(last, now())
            m.cancel(now())
        }
        frames(OPEN_FRAMES)
        val before = rule.runOnIdle { m.pane.px }
        typeValue(m, rows, rule.runOnIdle { m.rows(m.pivot)[last].key })
        val r = run()
        val lifted = rule.runOnIdle { m.pane.px }
        assertTrue("premise: the type value sheet lifted the row, $before to $lifted", lifted != before)
        settle()
        assertEquals("the lift holds under the entry", lifted, rule.runOnIdle { m.pane.px })
        back()
        settle()
        assertTrue(rule.runOnIdle { r.ended })
        assertEquals("the lift drops at the entry's close", before, rule.runOnIdle { m.pane.px })
    }

    companion object {
        private const val W = 720
        private const val H = 1280
        private const val H_SHORT = 1000
        private const val SDK = 35
        private const val EQ = "eq"
        private const val HP = "headphones"
        private const val HP_SLOT = "hp"
        private const val BAND_0 = "hp:Band:0"
        private const val PREAMP = "hp:Preamp"
        private const val RENAME = "hp:RenamePreset"
        private const val PRESET = "Room Two"
        private const val PRESET_KEY = "room2"
        private const val TITLE = "keyboard test"
        private const val TAKEN = "taken"
        private const val TYPED = "Room Taken"
        private const val ROOM = "Room One"
        private const val DRAFT = "draft"
        private const val FREQ = 1
        private const val GAIN = 2
        private const val LONG_KANA = 22
        private const val IME_PX = 300
        private const val START_MS = -500
        private const val DURATION = 180_000L
        private const val STAMP_GAP = 1_000L
        private const val LATE_MS = 1_000L
        private const val LONG = 24
        private const val MAX_FRAMES = 600
        private const val OPEN_FRAMES = 30
        private const val CUT_FRAMES = 2
        private val ID = EqId(EQ)
    }
}
