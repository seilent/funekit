package net.seilent.funekit.screens.host

import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TypedEntryTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun number(start: String, extras: String, decimals: Int, max: Int = ENTRY_MAX) = TypedAsk(TITLE, start, false, extras, "", decimals, 1, max, { null }, {})

    private fun text(start: String, max: Int = NAME_MAX) = TypedAsk(TITLE, start, true, "", "", 0, 1, max, { null }, {})

    private fun field(ask: TypedAsk): TextFieldState {
        val st = TextFieldState(ask.shown, TextRange(ask.shown.length))
        rule.setContent { BasicTextField(st, Modifier.testTag(FIELD), inputTransformation = TypedCap(ask), lineLimits = TextFieldLineLimits.SingleLine) }
        rule.onNodeWithTag(FIELD).requestFocus()
        rule.waitForIdle()
        return st
    }

    private fun typed(st: TextFieldState, t: String): String {
        rule.onNodeWithTag(FIELD).performTextInput(t)
        rule.waitForIdle()
        return st.text.toString()
    }

    private fun connection(): InputConnection = rule.runOnIdle {
        fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } } ?: emptyList())
        val v = views(rule.activity.window.decorView).firstOrNull { it.onCheckIsTextEditor() }
        assertNotNull("premise: a view holds the text input session", v)
        val ic = v!!.onCreateInputConnection(EditorInfo())
        assertNotNull("premise: the session gives an input connection", ic)
        ic!!
    }

    @Test
    fun aMinusTakesOnlyTheFirstPlace() {
        val st = field(number("", "-.", 1))
        assertEquals("-", typed(st, "-"))
        assertEquals("-3", typed(st, "3"))
        assertEquals("a minus after the first character is refused", "-3", typed(st, "-"))
        val plain = number("5", ".", 2)
        assertFalse("a minus with no minus key is refused", plain.takes("-5"))
    }

    @Test
    fun aSecondPointIsRefused() {
        val st = field(number("1", ".", 2))
        assertEquals("1.", typed(st, "."))
        assertEquals("a second point is refused", "1.", typed(st, "."))
        assertFalse("a point with no point key is refused", number("1000", "", 0).takes("10.5"))
    }

    @Test
    fun aDecimalCommaTypesAPointWhereThePointIsTaken() {
        val st = field(number("1", ".", 2))
        assertEquals("a decimal comma types a point", "1.", typed(st, ","))
        assertEquals("1.5", typed(st, "5"))
    }

    @Test
    fun aCommaWithNoPointKeyIsRefused() {
        val st = field(number("1", "", 0))
        assertEquals("a comma with no point key is refused", "1", typed(st, ","))
    }

    @Test
    fun aSecondCommaAfterAPointIsRefused() {
        val st = field(number("1", ".", 2))
        assertEquals("1.", typed(st, "."))
        assertEquals("a comma after a point is refused", "1.", typed(st, ","))
    }

    @Test
    fun aTextAskKeepsItsComma() {
        val st = field(TypedAsk(TITLE, "Den", true, ".", "", 0, 1, NAME_MAX, { null }, {}))
        assertEquals("a text ask keeps its comma, a point in its extras or not", "Den,", typed(st, ","))
    }

    @Test
    fun noDigitPastTheDecimals() {
        val st = field(number("-3.", "-.", 1))
        assertEquals("-3.5", typed(st, "5"))
        assertEquals("a digit past the decimals is refused", "-3.5", typed(st, "2"))
        assertFalse("a letter in a number is refused", number("", "-.", 1).takes("1a"))
    }

    @Test
    fun anEditPastTheByteCapIsRevertedWhole() {
        val st = field(number("123456", "", 0))
        assertEquals("an edit past the cap is not kept in part", "123456", typed(st, "789"))
        assertEquals("12345678", typed(st, "78"))
    }

    @Test
    fun aTextCapCountsUtf8Bytes() {
        val st = field(text("abc", 5))
        assertEquals("a three byte character past the cap is refused", "abc", typed(st, "ア"))
        assertEquals("abcde", typed(st, "de"))
    }

    @Test
    fun aCompositionPastTheCapIsReverted() {
        val st = field(text("ab", 6))
        val ic = connection()
        rule.runOnIdle { ic.setComposingText("アア", 1) }
        rule.waitForIdle()
        assertEquals("a composition past the cap is reverted", "ab", st.text.toString())
        rule.runOnIdle { ic.setComposingText("ア", 1) }
        rule.waitForIdle()
        assertEquals("a composition within it stays", "abア", st.text.toString())
    }

    @Test
    fun theStartIsCutOnACodePoint() {
        val clef = "𝄞"
        val a = text("a".repeat(NAME_MAX - 2) + clef)
        assertEquals("a four byte code point past the cap goes whole", "a".repeat(NAME_MAX - 2), a.shown)
        val b = text("a".repeat(NAME_MAX - 4) + clef)
        assertEquals("one that fits stays", "a".repeat(NAME_MAX - 4) + clef, b.shown)
        assertTrue("the cut start is an edit", a.edited(a.shown))
        assertFalse("an uncut start is not", b.edited(b.shown))
    }

    private companion object {
        const val FIELD = "field"
        const val TITLE = "keyboard test"
    }
}
