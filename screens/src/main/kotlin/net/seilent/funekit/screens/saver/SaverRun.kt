package net.seilent.funekit.screens.saver

import android.view.KeyEvent
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import kotlinx.coroutines.channels.Channel
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.np.NP_OPAQUE
import net.seilent.funekit.kit.saver.SaverLay
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.SaverSlot
import net.seilent.funekit.kit.saver.SaverStage
import net.seilent.funekit.kit.saver.SaverTiles
import net.seilent.funekit.kit.saver.SaverZoom
import net.seilent.funekit.kit.saver.t16Page
import net.seilent.funekit.kit.saver.t16Parts
import net.seilent.funekit.kit.saver.t16Scale
import net.seilent.funekit.screens.music.nowplaying.NpBackdrop
import net.seilent.funekit.screens.music.nowplaying.NpPicture

internal const val HOLD_CAP_MS = 500L
private const val NO_TAP = -1

internal enum class SaverAct { Pass, WakePass, WakeEat, Skip, Seek }

internal fun saverAct(code: Int, repeat: Int): SaverAct = when (code) {
    KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> SaverAct.Pass
    KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (repeat == 0) SaverAct.Skip else SaverAct.Seek
    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND -> SaverAct.Seek
    KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> SaverAct.WakePass
    else -> SaverAct.WakeEat
}

internal fun padKey(code: Int): Boolean = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN ||
    code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_CENTER ||
    code == KeyEvent.KEYCODE_ENTER

internal fun keyDir(code: Int): Int = if (code == KeyEvent.KEYCODE_MEDIA_NEXT || code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) 1 else -1

internal class SaverStarts {
    private var primed = false
    private var key: Long? = null
    private var count = 0
    private var cut = false

    fun step(key: Long?, count: Int, pending: Boolean, running: Boolean): Boolean {
        if (!primed) {
            if (key == null) return false
            primed = true
            this.key = key
            this.count = count
            cut = pending
            return false
        }
        val keyed = key != this.key
        val started = count != this.count
        this.key = key
        this.count = count
        var again = false
        if (keyed) {
            cut = !started
        } else if (started) {
            again = !cut
            cut = false
        }
        if (running && !started && !keyed) cut = false
        return again
    }

    fun shown(pending: Boolean) {
        cut = cut || pending
    }
}

internal class SaverRun {
    var up by mutableStateOf(false)
        private set
    var soon by mutableStateOf(false)
    var groundSoon by mutableStateOf(false)
    var slot: SaverSlot? = null
    var slotFailed = false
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
    var store: SaverFrames? = null
    var photo: () -> NpPicture? = { null }
    var wakeGround = SaverWakeGround.NONE
        private set
    var hiding by mutableStateOf(false)
        private set
    var session by mutableStateOf(false)
    var mvDue by mutableStateOf(false)
    val words = SaverWordsFeed()
    val starts = SaverStarts()
    var onEnd: (Long) -> Unit = {}
    var t16At by mutableLongStateOf(-1L)
    var t16Photo = false
        private set
    var zoom: SaverZoom? by mutableStateOf(null, referentialEqualityPolicy())
        private set
    private val eaten = HashSet<Int>()
    private val held = HashSet<Int>()
    private var tap = NO_TAP
    var onSkip: (Int) -> Unit = {}
    var onSeek: (Int, () -> Boolean) -> Unit = { _, _ -> }
    var unidle: (Long) -> Unit = {}

    fun show(now: Long, seed: Long, staged: Boolean, photoShown: Boolean) {
        val s = scenes ?: return
        wakeLand()
        s.show(now, seed)
        hiding = false
        t16At = if (staged) now else -1
        t16Photo = photoShown
        full = staged
        up = true
    }

    fun showAt(now: Long, due: Long, staged: Boolean, backdrop: NpBackdrop, photo: NpPicture?, blur: Boolean) {
        show(now, due, staged, photo != null)
        val e = scenes
        val g = ground
        if (e != null && g != null) {
            g.feed(e, now, backdrop, store?.of(photo), blur, false, false)
            g.step(e, now, false)
        }
        tick = now
        soon = false
        groundSoon = false
    }

    fun wake(now: Long, np: Boolean) {
        val s = scenes
        if (!up || s == null || hiding) return
        unidle(now)
        val t16 = t16At
        t16At = -1
        if (!np) {
            s.hide(now)
            hiding = true
            full = false
            landedAt = now
            poke()
            return
        }
        val st = s.stage(now)
        val w = when {
            t16 >= 0 -> SaverZoom(now, SaverStage.Out, -1, t16Parts(now - t16), t16Scale(now - t16), t16Page(now - t16))
            st == SaverStage.In || st == SaverStage.Hold -> {
                val turned = s.fromScale > 0
                if (turned) SaverZoom(now, st, s.npZoom(), fromScale = s.fromScale, fromPage = s.fromPage, fromAt = s.fromAt) else SaverZoom(now, st, s.npZoom())
            }
            st == SaverStage.Out -> SaverZoom(now, st, -1, s.npParts(now), t16Scale(now - s.outAt()), t16Page(now - s.outAt()))
            else -> SaverZoom(now, st, now)
        }
        val rests = st == SaverStage.Hold && t16 < 0 && now >= w.end()
        val g = ground
        val p = photo()
        val keep = !rests && g != null && p != null && g.latches(p, store?.of(p))
        val f = when {
            g == null -> NP_OPAQUE
            t16 >= 0 -> NP_OPAQUE - t16Parts(now - t16).content
            g.paired -> g.pairF(now)
            else -> NP_OPAQUE
        }
        wakeGround = SaverWakeGround(keep, keep && gate?.value?.blur == true && g?.frame != null, f)
        if (!rests) s.mvRest(now)
        land(now, keep)
        if (rests) return
        zoom = w
        full = true
        poke()
    }

    fun wakeLand() {
        if (zoom == null) return
        zoom = null
        full = false
        ground?.release()
        scenes?.mvRestEnd()
        wakeGround = SaverWakeGround.NONE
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
        t16At = -1
        scenes?.land()
        tiles?.drop()
        ground?.release()
        hiding = false
        full = false
        up = false
    }

    fun land(now: Long, keep: Boolean = false) {
        wakeLand()
        t16At = -1
        if (!up) return
        unidle(now)
        val s = scenes
        if (keep && s != null) ground?.keep(s, now) else ground?.release()
        s?.land()
        tiles?.drop()
        hiding = false
        full = false
        up = false
        landedAt = now
    }

    private fun seek(code: Int) {
        onSeek(keyDir(code)) { code in held }
    }

    fun key(e: KeyEvent, now: Long, plate: Boolean, np: Boolean): Boolean {
        val code = e.keyCode
        if (e.action == KeyEvent.ACTION_UP) {
            held -= code
            if (code == tap) {
                tap = NO_TAP
                if (!e.isCanceled) {
                    if (up && !hiding && !plate) scenes?.skip(now, Tok.motion_saverKeyWindow.toLong())
                    onSkip(keyDir(code))
                }
            }
            return eaten.remove(code)
        }
        if (e.action != KeyEvent.ACTION_DOWN) return false
        if (e.repeatCount > 0) {
            if (code == tap) {
                tap = NO_TAP
                seek(code)
            }
            return code in eaten
        }
        eaten -= code
        if (e.repeatCount == 0) wakeLand()
        if (!up) return false
        if (hiding) {
            land(now)
            return false
        }
        if (plate) return false
        return when (saverAct(code, e.repeatCount)) {
            SaverAct.Pass -> false
            SaverAct.WakePass -> {
                if (!session) wake(now, np)
                false
            }
            SaverAct.WakeEat -> {
                if (session && !padKey(code)) return false
                if (session) onEnd(now) else wake(now, np)
                eaten += code
                true
            }
            SaverAct.Skip -> {
                held += code
                eaten += code
                tap = code
                true
            }
            SaverAct.Seek -> {
                held += code
                eaten += code
                seek(code)
                true
            }
        }
    }
}
