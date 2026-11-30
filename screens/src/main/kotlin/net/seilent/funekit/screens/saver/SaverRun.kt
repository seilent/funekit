package net.seilent.funekit.screens.saver

import android.view.KeyEvent
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import kotlinx.coroutines.channels.Channel
import net.seilent.funekit.kit.saver.SaverLay
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.SaverTiles

internal const val HOLD_CAP_MS = 500L

internal enum class SaverAct { Pass, WakePass, WakeEat }

internal fun saverAct(code: Int, repeat: Int): SaverAct = when (code) {
    KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> SaverAct.Pass
    KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (repeat == 0) SaverAct.Pass else SaverAct.WakePass
    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK,
    -> SaverAct.WakePass
    else -> SaverAct.WakeEat
}

internal class SaverRun {
    var up by mutableStateOf(false)
        private set
    var full by mutableStateOf(false)
    var waking by mutableStateOf(false)
    var playStart by mutableLongStateOf(Long.MIN_VALUE)
    var landedAt by mutableLongStateOf(Long.MIN_VALUE)
        private set
    var gate: State<SaverGate>? by mutableStateOf(null, referentialEqualityPolicy())
    var tick by mutableLongStateOf(0L)
    var playing by mutableStateOf(false)
    val frames = Channel<Unit>(Channel.CONFLATED)
    var scenes: SaverScenes? by mutableStateOf(null, referentialEqualityPolicy())
    var lay: SaverLay? = null
    var tiles: SaverTiles? = null
    var ground: SaverGround? = null
    var hiding by mutableStateOf(false)
        private set
    private val eaten = HashSet<Int>()

    fun show(now: Long, seed: Long) {
        val s = scenes ?: return
        s.show(now, seed)
        hiding = false
        full = false
        up = true
    }

    fun wake(now: Long) {
        val s = scenes
        if (!up || s == null || hiding) return
        s.hide(now)
        hiding = true
        full = false
        landedAt = now
        poke()
    }

    fun poke() {
        frames.trySend(Unit)
    }

    fun npReady(now: Long, art: Boolean) {
        val s = scenes ?: return
        if (s.startAt >= 0 && s.lightAt < 0 && (art || now >= s.askFrom + HOLD_CAP_MS)) s.npReady(now)
    }

    fun wakeAt(now: Long): Long {
        val s = scenes ?: return -1
        val w = s.wakeAt(now)
        val cap = if (s.startAt >= 0 && s.lightAt < 0) s.askFrom + HOLD_CAP_MS else -1L
        return if (cap > now && (w < 0 || cap < w)) cap else w
    }

    fun faded() {
        scenes?.land()
        tiles?.drop()
        ground?.drop()
        hiding = false
        full = false
        up = false
    }

    fun land(now: Long) {
        if (!up) return
        scenes?.land()
        tiles?.drop()
        ground?.drop()
        hiding = false
        full = false
        up = false
        landedAt = now
    }

    fun key(e: KeyEvent, now: Long, plate: Boolean): Boolean {
        val code = e.keyCode
        if (e.action == KeyEvent.ACTION_UP) return eaten.remove(code)
        if (e.action != KeyEvent.ACTION_DOWN) return false
        if (e.repeatCount > 0 && code in eaten) return true
        eaten -= code
        if (!up) return false
        if (hiding) {
            land(now)
            return false
        }
        if (plate) return false
        return when (saverAct(code, e.repeatCount)) {
            SaverAct.Pass -> false
            SaverAct.WakePass -> {
                wake(now)
                false
            }
            SaverAct.WakeEat -> {
                wake(now)
                eaten += code
                true
            }
        }
    }
}
