package net.seilent.funekit.screens.settings

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.drawscope.DrawScope
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Accent
import net.seilent.funekit.kit.Chrome
import net.seilent.funekit.kit.chrome
import net.seilent.funekit.kit.chromeOf
import net.seilent.funekit.kit.groundBands
import net.seilent.funekit.kit.motion.MoveForms
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.motion.PageMove
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.HomeMove
import net.seilent.funekit.kit.stack.HomePaint
import net.seilent.funekit.kit.stack.HomeSide
import net.seilent.funekit.kit.stack.MovePaint
import net.seilent.funekit.kit.stack.PageKind
import net.seilent.funekit.kit.stack.PagePaint
import net.seilent.funekit.kit.stack.PageSide
import net.seilent.funekit.kit.stack.PageStack
import net.seilent.funekit.kit.stack.Phase
import net.seilent.funekit.screens.eq.EqBand
import net.seilent.funekit.screens.eq.EqChoice
import net.seilent.funekit.screens.eq.EqEntry
import net.seilent.funekit.screens.eq.EqField
import net.seilent.funekit.screens.eq.EqId
import net.seilent.funekit.screens.eq.EqKind
import net.seilent.funekit.screens.eq.EqModel
import net.seilent.funekit.screens.eq.EqOutcome
import net.seilent.funekit.screens.eq.EqPaint
import net.seilent.funekit.screens.eq.EqPivot
import net.seilent.funekit.screens.eq.EqRow
import net.seilent.funekit.screens.eq.EqRows
import net.seilent.funekit.screens.eq.EqRowsPane
import net.seilent.funekit.screens.eq.eqDraw
import net.seilent.funekit.screens.host.PageThumb
import net.seilent.funekit.screens.host.pageThumbAtSwap
import net.seilent.funekit.screens.host.pageThumbsAtTurn
import net.seilent.funekit.screens.music.sheet.HOME
import net.seilent.funekit.screens.music.sheet.MusicScenes
import net.seilent.funekit.screens.music.sheet.SHEET_STEP
import net.seilent.funekit.screens.music.sheet.forms
import net.seilent.funekit.sheet.Dev
import net.seilent.funekit.sheet.Regions

class SettingsMoveRig(val sc: MusicScenes, val dev: Dev) {
    val s: Scale = sc.pageScale(dev)
    private val forms: MoveForms = sc.forms(dev, s)
    private val bands = groundBands(dev.h, true)
    private val accent = Accent.color(Accent.defaultHue, true)
    val settings = SettingsModel(1L, SettingsId(SETTINGS))
    private val settingsD = settingsDraw(settings, s, sc.measurer, sc.fonts, sc.density, sc.covers, accent, true)
    private val settingsC: Chrome
    val eq = EqModel(2L, EqId(EQ))
    private val pane = EqRowsPane(EQ, StillEq)
    private val eqD = eqDraw(eq, s, sc.measurer, sc.fonts, sc.density, sc.covers, accent, true) { pane }
    private val eqC: Chrome
    private val move = PageMove()
    val mp = MovePaint(move)
    var t = 0L
        private set

    private val home = object : HomePaint {
        override val quickplay = false

        override fun peekAlpha(at: Long) = 0f

        override fun baseline(item: Int) = Tok.homeFirstBaseline + item * Tok.homePitch

        override fun DrawScope.peek(alpha: Float, now: Long, rec: DrawRecord?) = Unit

        override fun DrawScope.home(look: HomeMove, now: Long, rec: DrawRecord?) = Unit
    }

    init {
        settings.pivots = PIVOTS.mapIndexed { i, n -> SettingPivot(n, if (i == EFFECTS) effects() else emptyList()) }
        settings.pivot = EFFECTS
        settingsC = settingsChrome(chromeOf(sc.measurer, sc.fonts, s, sc.density, SETTINGS, settings.names, sc.covers), HeaderLook.Settings).also { it.select(EFFECTS) }
        eq.pivots = pane.pivots.value
        eqC = settingsChrome(chromeOf(sc.measurer, sc.fonts, s, sc.density, EQ, eq.names, sc.covers, Roles.settingsItem.case, Roles.settingsItem.weight), HeaderLook.Page)
    }

    private fun paintOf(p: String): PagePaint = if (p == EQ) EqPaint(eqD, eqC, -1, bands, accent) else SettingsPaint(settingsD, settingsC, HOME.indexOf(SETTINGS), bands, accent)

    private fun thumbOf(p: String): PageThumb =
        if (p == EQ) PageThumb(eq.fade, eqD.thumbAt(eq.pivot, eq.pane.px) != null) {} else PageThumb(settings.fade, settingsD.thumbAt(settings.pivot, settings.pane.px) != null) {}

    val st = PageStack<String>(
        forms,
        { PageKind.Hub },
        move = move,
        started = { turn -> pageThumbsAtTurn(turn, ::thumbOf) },
        swapped = { top, at -> pageThumbAtSwap(top, at, ::thumbOf) },
    ) { turn -> mp.ends(turn, HomeSide(s, home, 0f), turn.from?.let { PageSide(s, paintOf(it)) }, turn.to?.let { PageSide(s, paintOf(it)) }, forms) }

    fun start(open: Long, focus: Long) {
        st.pages.add(SETTINGS)
        settings.fade.track(thumbOf(SETTINGS).on, false, open)
        settings.down(EQ_ROW, focus)
        settings.cancel(focus)
        t = focus
        st.frame(t)
    }

    fun push() {
        st.fromRow(EQ_ROW) { st.push(EQ, MoveKind.T3) }
    }

    fun back() {
        st.back { MoveKind.T4 }
    }

    fun run(to: Long, due: MutableList<Pair<Long, () -> Unit>>) {
        due.sortBy { it.first }
        val times = (generateSequence((t / SHEET_STEP + 1) * SHEET_STEP) { it + SHEET_STEP }.takeWhile { it < to } + due.map { it.first }.filter { it in t..to } + to).toSortedSet()
        for (x in times) {
            while (due.isNotEmpty() && due.first().first <= x) due.removeAt(0).second()
            st.frame(x)
            if (st.turn == null) mp.landed()
            if (st.phase == Phase.Rest) st.top?.let { p -> (if (p == EQ) eq else settings).tick(x, thumbOf(p).on, false) }
            t = x
        }
    }

    fun DrawScope.world(now: Long, rec: Regions?) {
        if (st.phase != Phase.Rest && st.turn != null) {
            with(mp) { drawMove(now, rec) }
            return
        }
        val top = st.top ?: return
        val p = paintOf(top)
        with(p) {
            ground(1f, 0f)
            rest(now, rec, "page")
            val f = thumbFade(now)
            if (f > 0f) thumb(f, rec, "page")
        }
        p.chrome?.let { c ->
            chrome(c, now)
            rec?.chrome("page.chrome", c, now, size.width.toInt())
        }
    }

    private object StillEq : EqRows {
        override val pivots = mutableStateOf(
            listOf(
                EqPivot(HP, "headphones", listOf(EqRow(EqKind.On, ON), EqRow(EqKind.Mode, "parametric"), EqRow(EqKind.Profile, OFF))),
                EqPivot(BT, "bluetooth", listOf(EqRow(EqKind.On, OFF))),
            ),
        )

        override fun choices(slot: String, kind: EqKind): List<EqChoice> = emptyList()

        override fun current(slot: String, kind: EqKind): String? = null

        override fun entry(e: EqEntry): Boolean = false

        override suspend fun on(slot: String, on: Boolean): EqOutcome = EqOutcome.Refused

        override suspend fun pick(slot: String, kind: EqKind, key: String): EqOutcome = EqOutcome.Refused

        override suspend fun preamp(slot: String, preamp10: Int): EqOutcome = EqOutcome.Refused

        override suspend fun band(slot: String, band: Int, field: EqField, value: Int): EqOutcome = EqOutcome.Refused

        override suspend fun add(slot: String, band: EqBand): EqOutcome = EqOutcome.Refused

        override suspend fun remove(slot: String): EqOutcome = EqOutcome.Refused
    }

    companion object {
        const val EQ = "eq"
        const val EQ_ROW = 1
        private const val EFFECTS = 1
        private const val HP = "headphones"
        private const val BT = "bluetooth"
        private const val ON = "on"
        private const val OFF = "off"
        private val PIVOTS = listOf("output", "effects", "library", "display", "screens", "power", "connect", "system")
        private val WORDS = listOf(OFF, ON)

        private fun choice(key: String, title: String, sub: String?) = SettingRow(key, title, OFF, SettingKind.Choice, sub = sub, values = WORDS, words = WORDS, at = 0)

        fun effects() = listOf(
            choice("earEq", "correction eq", "headphone correction before EQ").copy(tall = true),
            choice(EQ, EQ, null),
            choice("crossfeed", "crossfeed", "blends left and right on the jack"),
            choice("tube", "tube", "adds tube harmonics on the jack"),
            choice("stereoWidth", "stereo width", "widens or narrows stereo on the jack"),
            choice("replayGain", "replaygain", "plays at the ReplayGain tag level"),
            choice("crossfade", "crossfade", null),
        )
    }
}
