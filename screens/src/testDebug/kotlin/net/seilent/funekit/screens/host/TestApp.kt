package net.seilent.funekit.screens.host

import android.graphics.Matrix
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.text.rememberTextMeasurer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.seilent.funekit.FuneTheme
import net.seilent.funekit.Scale
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kept
import net.seilent.funekit.kit.Accent
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.Menu
import net.seilent.funekit.kit.Play
import net.seilent.funekit.kit.Scheme
import net.seilent.funekit.kit.StatusState
import net.seilent.funekit.kit.Toast
import net.seilent.funekit.kit.groundBands
import net.seilent.funekit.kit.motion.MoveForms
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.motion.Overlay
import net.seilent.funekit.kit.motion.PageMove
import net.seilent.funekit.kit.navBand
import net.seilent.funekit.kit.pageStatus
import net.seilent.funekit.kit.pxSize
import net.seilent.funekit.kit.rememberCovers
import net.seilent.funekit.kit.rememberStatusInk
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.HomeMove
import net.seilent.funekit.kit.stack.HomePaint
import net.seilent.funekit.kit.stack.HomeSide
import net.seilent.funekit.kit.stack.InputGate
import net.seilent.funekit.kit.stack.MovePaint
import net.seilent.funekit.kit.stack.MoveStatus
import net.seilent.funekit.kit.stack.PageKind
import net.seilent.funekit.kit.stack.PageSide
import net.seilent.funekit.kit.stack.PageStack
import net.seilent.funekit.kit.stack.Phase
import net.seilent.funekit.kit.stack.PlayOpen
import net.seilent.funekit.kit.stack.watchHeld
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.Gesture
import net.seilent.funekit.kit.touch.Swipe
import net.seilent.funekit.kit.touch.Swipes
import net.seilent.funekit.kit.touch.arbiter
import net.seilent.funekit.screens.eq.EqId
import net.seilent.funekit.screens.eq.EqPage
import net.seilent.funekit.screens.eq.EqScreen
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.PageId
import net.seilent.funekit.screens.music.hub.musicModel
import net.seilent.funekit.screens.music.nowplaying.NpPicture
import net.seilent.funekit.screens.music.nowplaying.OffsetEdit
import net.seilent.funekit.screens.music.nowplaying.NpSplit
import net.seilent.funekit.screens.music.nowplaying.PhoneLyrics
import net.seilent.funekit.screens.music.overlay.SheetDelete
import net.seilent.funekit.screens.music.overlay.SheetExtra
import net.seilent.funekit.screens.music.overlay.SheetTarget
import net.seilent.funekit.screens.music.pivotBy
import net.seilent.funekit.screens.music.pivotPan
import net.seilent.funekit.screens.music.pivotSwitch
import net.seilent.funekit.screens.music.search.ImeInsets
import net.seilent.funekit.screens.saver.SaverGate
import net.seilent.funekit.screens.settings.ArtBrowseId
import net.seilent.funekit.screens.settings.ArtBrowseScreen
import net.seilent.funekit.screens.settings.ArtPickId
import net.seilent.funekit.screens.settings.ArtPickScreen
import net.seilent.funekit.screens.settings.BrowseView
import net.seilent.funekit.screens.settings.PickView
import net.seilent.funekit.screens.settings.RescanId
import net.seilent.funekit.screens.settings.RescanScreen
import net.seilent.funekit.screens.settings.SettingsId
import net.seilent.funekit.screens.settings.SettingsPage
import net.seilent.funekit.screens.settings.SettingsScreen

sealed interface TestScreen {
    val entry: Long
    val page: PageId

    data class Music(val music: MusicEntry) : TestScreen {
        override val entry: Long get() = music.entry
        override val page: PageId get() = music.page
    }

    data class Settings(override val entry: Long, override val page: SettingsId, val pivot: String? = null) : TestScreen

    data class Eq(override val entry: Long, override val page: EqId, val pivot: String? = null) : TestScreen

    data class Rescan(override val entry: Long, val ticket: Long, override val page: RescanId = RescanId()) : TestScreen

    data class ArtBrowse(override val entry: Long, override val page: ArtBrowseId) : TestScreen

    data class ArtPick(override val entry: Long) : TestScreen {
        override val page: PageId get() = ArtPickId
    }
}

class TestApp(page: Scale, np: Scale, src: MusicSource?, private val level: VolumeLevel, private val now: () -> Long) : MusicApp<TestScreen> {
    var page by mutableStateOf(page)
    var source by mutableStateOf(src)
    var np by mutableStateOf(np)
    var split by mutableStateOf<NpSplit?>(null)
    var status by mutableStateOf(StatusState("", -1, false, Play.None, false, -1, -1))
    var accentOff by mutableStateOf(true)
    var settingsList by mutableStateOf<List<SettingsPage>>(emptyList())
    var eqList by mutableStateOf<List<EqPage>>(emptyList())
    var hosted by mutableStateOf(true)
    var homeWords: Set<String> = emptySet()
    var homeHost: TestHome? = null
    val browseView = MutableStateFlow(BrowseView())
    var pickViews: List<PickView> = emptyList()
    var beforeApplied: () -> Unit = {}
    val gate = InputGate()
    val music = MusicModels()
    val models = pageModels { e, p -> musicModel(e, p as MusicPage, music.hub) }
    lateinit var host: MusicHost<TestScreen>
    lateinit var stack: PageStack<TestScreen>
    lateinit var toast: Toast
    lateinit var movePaint: MovePaint
    lateinit var menu: Menu
    lateinit var menuHost: MenuHost
    lateinit var arbiter: Arbiter
    var pokes = 0
    var lyricsOn by mutableStateOf(false)
    var modeAtStart = false
    val modeChanges = mutableListOf<Boolean>()
    var edit: OffsetEdit? = null
    var asked: () -> Unit = {}
    val backdropFlow = MutableStateFlow<NpPicture?>(null)
    var deletes: suspend (SheetTarget) -> SheetDelete? = { null }
    var guarded: suspend (SheetTarget) -> Boolean = { false }
    var extras: (SheetTarget) -> List<SheetExtra> = { emptyList() }
    val logs = mutableListOf<String>()
    var phoneLyricsOf: PhoneLyrics? = null
    var artHold: (() -> Boolean)? = null
    var artAsks = 0
    var keyArt: List<NpKeyVerb> = emptyList()
    var songArts = 0
    var cancels = 0
    var idle: IdleClock? = null
    var ime: ImeInsets? = null
    var keys: SoftwareKeyboardController? = null
    var saverGate: MutableState<SaverGate>? by mutableStateOf(null)
    var panUntil = Long.MIN_VALUE

    init {
        Ink.scheme = Scheme.Dark
    }

    override fun music(s: TestScreen): MusicEntry? = (s as? TestScreen.Music)?.music

    override fun screen(e: MusicEntry): TestScreen = TestScreen.Music(e)

    override fun settings(s: TestScreen): SettingsScreen? = (s as? TestScreen.Settings)?.let { SettingsScreen(it.entry, it.page, it.pivot) }

    override val settingsPages: List<SettingsPage> get() = settingsList

    override fun eq(s: TestScreen): EqScreen? = (s as? TestScreen.Eq)?.let { EqScreen(it.entry, it.page, it.pivot) }

    override val eqPages: List<EqPage> get() = eqList

    override fun rescan(s: TestScreen): RescanScreen? = (s as? TestScreen.Rescan)?.let { RescanScreen(it.entry, it.ticket, it.page) }

    override fun artBrowse(s: TestScreen): ArtBrowseScreen? = (s as? TestScreen.ArtBrowse)?.let { ArtBrowseScreen(it.entry, it.page, browseView, {}, {}) }

    override fun artPick(s: TestScreen): ArtPickScreen? = (s as? TestScreen.ArtPick)?.let { ArtPickScreen(it.entry, pickViews) { _, _ -> } }

    override fun homeHas(word: String): Boolean = homeHost?.state?.has(word) ?: (word in homeWords)

    override fun homeItem(word: String): Int = homeHost?.state?.item(word) ?: -1

    override fun homeBusy(now: Long): Boolean = homeHost?.state?.panning(now) == true || now < panUntil

    override fun homeLand() {
        homeHost?.state?.land()
    }

    override fun homeFront(): Boolean = homeHost?.state?.front == true

    var bottomBandOn = true

    override val bottomBand: Boolean get() = bottomBandOn

    override fun cancel(top: TestScreen?) {
        cancels++
        if (top == null) homeHost?.state?.cancel()
    }

    override val phone = MutableStateFlow<PhoneSession?>(null)

    override val backdrop: StateFlow<NpPicture?> get() = backdropFlow

    override val lyricsView: Boolean get() = lyricsOn

    override val lyricsMode: Boolean get() = modeAtStart

    override fun lyricsModeChanged(on: Boolean) {
        modeChanges += on
    }

    override fun npArtHold(): Boolean {
        artAsks++
        return artHold?.invoke() ?: super.npArtHold()
    }

    override fun npKeyArt(): List<NpKeyVerb> = keyArt

    override fun npSongArtShown() {
        songArts++
    }

    override fun offset(track: Long): OffsetEdit? = edit.also { asked() }

    override suspend fun sheetDelete(t: SheetTarget): SheetDelete? = deletes(t)

    override suspend fun deleting(t: SheetTarget): Boolean = guarded(t)

    override fun sheetExtras(t: SheetTarget): List<SheetExtra> = extras(t)

    override fun log(line: String) {
        logs += line
    }

    override val phoneLyrics: PhoneLyrics? get() = phoneLyricsOf

    private val home = object : HomePaint {
        override val quickplay = false

        override fun peekAlpha(at: Long) = 0f

        override fun baseline(item: Int) = Tok.homeFirstBaseline + item * Tok.homePitch

        override fun DrawScope.peek(alpha: Float, now: Long, rec: DrawRecord?) = Unit

        override fun DrawScope.home(look: HomeMove, now: Long, rec: DrawRecord?) = Unit
    }

    fun npTop(): Boolean {
        if (stack.armed && host.opened?.state == PlayOpen.State.Armed) return false
        val t = stack.turn
        val dest = if (stack.phase != Phase.Rest && t != null) t.to else stack.top
        return dest?.let(host::isNp) == true
    }

    fun compose(rule: ComposeContentTestRule, root: Boolean = false) {
        rule.setContent {
            FuneTheme(page) {
                if (hosted) Pages(root)
            }
        }
    }

    @Composable
    private fun Pages(root: Boolean) {
        val m = rememberTextMeasurer()
        val fonts = LocalFontFamilyResolver.current
        val density = LocalDensity.current
        val covers = rememberCovers()
        val a = remember(page.touchPpu) { Arbiter(page) }
        arbiter = a
        val toast = remember { Toast() }
        this@TestApp.toast = toast
        val jump = remember { Overlay(OverKind.Jump) }
        val menuHost = remember { MenuHost() }
        this@TestApp.menuHost = menuHost
        menu = menuHost.menu
        val move = remember { PageMove() }
        val movePaint = remember { MovePaint(move) }
        this@TestApp.movePaint = movePaint
        val bands = remember(page.heightPx) { groundBands(page.heightPx, true) }
        val grid = remember(page) { page.kept() }
        val accent = Accent.color(Accent.defaultHue, accentOff)
        val poke: () -> Unit = {
            pokes++
            homeHost?.poke()
        }
        val hs = homeHost?.State(toast, covers, m, fonts, density, now, poke, ::log)
        val env = MusicEnv(page, np, m, fonts, density, covers, bands, accent, accentOff, a, now, poke, grid)
        val h = rememberMusicHost(this@TestApp, music, models, env, source, split, level, toast, jump, menuHost, movePaint, idle)
        host = h
        stack = remember {
            PageStack<TestScreen>(
                MoveForms.board(page.board),
                { h.kind(it) ?: PageKind.Plain },
                pageBack = { s, _ -> h.pageBack(s) },
                retargets = h::retargets,
                move = move,
                ready = { h.ready(it) ?: true },
                enter = h::enter,
                drop = h::drop,
                started = h::started,
                starting = {
                    hs?.starting(it)
                    h.starting(it)
                },
                swapped = h::swapped,
                closing = { o, _ -> h.closing(o) },
                dropped = h::dropped,
                isNp = h::isNp,
                gate = if (root) gate else null,
                albumOf = h::albumOf,
                found = h::found,
            ) { t ->
                movePaint.ends(t, hs?.let { HomeSide(it.scale, it.paint(h.feed != null), it.off()) } ?: HomeSide(page, home, 0f), t.from?.let { s -> h.side(s)?.let { PageSide(if (h.isNp(s)) np else page, it) } }, t.to?.let { s -> h.side(s)?.let { PageSide(if (h.isNp(s)) np else page, it) } }, MoveForms.board(page.board))
            }.also { h.stack = it }
        }
        val stack = stack
        SideEffect {
            if (root) stack.forms = MoveForms.board(page.board)
            beforeApplied()
            h.applied()
        }
        h.StackClock { MoveKind.T4n }
        if (!root) {
            Box(Modifier.pxSize(page.widthPx, page.heightPx).arbiter(a, Swipes(false, false, false, { false }, { _, _ -> }))) {
                h.MusicPages(emptyMap(), status)
                h.RescanPages(emptyMap())
                h.MenuOverlayHost()
                Entry(h)
                h.ToastHost(false)
                h.VolumeHost()
            }
            return
        }
        LaunchedEffect(stack.turn) { if (stack.turn == null) movePaint.landed() }
        DisposableEffect(stack) { onDispose { gate.dispose() } }
        if (hs != null) homeHost?.Loop(hs)
        val heldTarget by rememberUpdatedState { o: Offset, at: Long ->
            val ov = stack.overlay
            when {
                ov != null && (ov.kind == OverKind.Sheet || ov.kind == OverKind.Dlg) -> menuHost.menu.backTarget(o.x, o.y, ov, at, if (page.navOn) navBand(page).y0 else page.heightPx)
                ov != null || stack.phase != Phase.Exit -> false
                else -> h.heldTarget(stack.turn?.from, o) ?: false
            }
        }
        val heldBand by rememberUpdatedState { x: Float, width: Int -> if (page.edgeBack) a.edgeAt(x, width) else Gesture.Edge.None }
        val heldSlop by rememberUpdatedState(a.slop)
        SideEffect {
            val left = page.left.toFloat()
            gate.carry = { x, y -> movePaint.carry(x - left, y, stack.clock)?.let { Matrix(it).apply { preTranslate(-left, 0f); postTranslate(left, 0f) } } }
            gate.holds = { ev -> stack.hold(ev.eventTime, heldTarget(Offset(ev.x - left, ev.y), ev.eventTime), heldBand(ev.x - left, page.widthPx)) }
        }
        DisposableEffect(gate) {
            onDispose {
                gate.carry = null
                gate.holds = null
            }
        }
        val popKind = h.popKind
        val rest = stack.phase == Phase.Rest
        val turn = stack.turn
        val over = stack.overlay
        val modal = over?.kind == OverKind.Sheet || over?.kind == OverKind.Dlg || over?.kind == OverKind.Keyboard
        val pages = listOfNotNull(stack.top, turn?.from, turn?.to).distinct().associateWith { p ->
            val visible = rest && p == stack.top && !stack.jumpSettled
            Shown(visible, !visible || modal)
        }
        val pivotTop = h.pivot(stack.top)
        val npOn = stack.top?.let(h::isNp) == true
        val homePan = hs?.let { remember(stack, it) { it.homePan(stack) } }
        val swipes = if (hs != null && stack.top == null) {
            Swipes(edges = false, bottom = false, turn = true, acts = { hs.acts(it) }, onSwipe = { _, _ -> }, pan = homePan)
        } else Swipes(
            edges = page.edgeBack,
            bottom = false,
            turn = pivotTop != null || npOn,
            acts = { s ->
                (s == Swipe.Left || s == Swipe.Right) &&
                    (a.gesture.edge != Gesture.Edge.None || pivotTop == null || pivotTop.first.canSwitch(pivotBy(s)))
            },
            pan = if (npOn) {
                h.npPan
            } else {
                pivotTop?.let { (pm, c) -> pivotPan(pm, c, { page.ppu }, now) { stack.phase == Phase.Rest && stack.overlay == null && a.gesture.edge == Gesture.Edge.None } }
            },
            onSwipe = { s, e ->
                if ((e == Gesture.Edge.Left && s == Swipe.Right) || (e == Gesture.Edge.Right && s == Swipe.Left)) {
                    stack.edgeBack(popKind)
                } else if (pivotTop != null && rest && pivotBy(s) != 0 && pivotTop.first.canSwitch(pivotBy(s))) {
                    pivotSwitch(pivotTop.first, pivotTop.second, pivotTop.first.pivot + pivotBy(s), now())
                } else if (npOn && rest) {
                    h.skip(s)
                }
            },
        )
        val statusInk = rememberStatusInk(status, page, pageStatus())
        Box(
            Modifier.pxSize(page.widthPx, page.heightPx)
                .pointerInput(stack) {
                    awaitEachGesture {
                        val d = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        hs?.downBefore()
                        h.down()
                        hs?.downAfter(d.position)
                        val moving = stack.moving
                        var up: Long? = null
                        var upX: Float? = null
                        try {
                            if (moving || stack.heldTap(d.uptimeMillis)) watchHeld(stack, d, heldSlop, heldTarget(d.position, d.uptimeMillis), heldBand(d.position.x, size.width), popKind)
                            var e = currentEvent
                            while (e.changes.any { it.pressed }) e = awaitPointerEvent(PointerEventPass.Initial)
                            up = e.changes.maxOfOrNull { it.uptimeMillis }
                            upX = e.changes.firstOrNull()?.position?.x
                        } finally {
                            h.up(up ?: now(), upX)
                        }
                    }
                }
                .arbiter(a, swipes),
        ) {
            if (hs != null) homeHost?.Layer(hs, h, music, source, page, a)
            h.SettingsPages(pages)
            h.EqPages(pages)
            h.RescanPages(pages)
            h.ArtBrowsePages(pages)
            h.ArtPickPages(pages)
            h.MusicPages(pages, status)
            h.MoveCanvas(!rest && turn != null, MoveStatus(statusInk, statusInk, accent, true))
            h.JumpHost({ null }) { _, _ -> }
            h.MenuOverlayHost()
            Entry(h)
            saverGate?.let { h.SaverHost(it) }
            h.ToastHost(over?.kind == OverKind.Volume)
            h.VolumeHost()
            if (saverGate != null) h.SaverInput()
        }
    }
}

@Composable
private fun TestApp.Entry(h: MusicHost<TestScreen>) {
    val k = keys ?: LocalSoftwareKeyboardController.current
    val i = ime
    if (i == null) h.EntryHost(keyboard = k) else h.EntryHost(i, k)
}

object StillLevel : VolumeLevel {
    override fun percent(): Int = 0

    override fun stepPct(): Int = 1

    override suspend fun step(detents: Int) {}

    override suspend fun set(pct: Int) {}
}
