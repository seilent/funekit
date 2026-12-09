package net.seilent.funekit.screens.host

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.stack.KeyAction
import net.seilent.funekit.kit.stack.TouchAction

private const val MS_PER_S = 1000f

internal val RETURN_MS = (Tok.settings_npReturn * MS_PER_S).toLong()

class IdleClock(now0: Long) {
    var last = now0
        private set
    var returned by mutableLongStateOf(Long.MIN_VALUE)
        private set
    var held by mutableStateOf(false)
        private set
    var away by mutableStateOf(true)
        private set
    var shown by mutableStateOf(false)
        private set
    internal var spent by mutableStateOf(false)
        private set
    private var finger = false
    private val keys = HashSet<Int>()
    private var live = false
    private var focused = true
    private var lit = true

    fun touch(action: Int, now: Long) {
        when (action) {
            TouchAction.DOWN -> finger = true
            TouchAction.UP, TouchAction.CANCEL -> finger = false
        }
        hold()
        stamp(now)
    }

    fun key(action: Int, code: Int, now: Long) {
        when (action) {
            KeyAction.DOWN -> keys += code
            KeyAction.UP -> keys -= code
        }
        hold()
        stamp(now)
    }

    fun moved(now: Long) = stamp(now)

    fun focus(on: Boolean, now: Long) {
        focused = on
        turn(on, now)
    }

    fun resumed(on: Boolean, now: Long) {
        live = on
        turn(on, now)
    }

    fun screen(on: Boolean, now: Long) {
        lit = on
        turn(on, now)
    }

    fun stamp(now: Long) {
        last = now
        spent = false
    }

    internal fun returnedAt(now: Long) {
        returned = now
        spent = true
    }

    private fun turn(on: Boolean, now: Long) {
        away = !live || !focused || !lit
        shown = live && lit
        if (away) {
            finger = false
            keys.clear()
            hold()
        }
        if (on) stamp(now)
    }

    private fun hold() {
        held = finger || keys.isNotEmpty()
    }
}
