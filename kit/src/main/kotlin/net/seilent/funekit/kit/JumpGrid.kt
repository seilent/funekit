package net.seilent.funekit.kit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.rememberTextMeasurer
import net.seilent.funekit.core.Section
import net.seilent.funekit.Role
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.motion.Curves
import net.seilent.funekit.kit.motion.Overlay
import net.seilent.funekit.kit.motion.OverlayGate
import net.seilent.funekit.kit.motion.lerp
import net.seilent.funekit.kit.motion.rememberOverlayFrame
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.BlockBelow
import net.seilent.funekit.kit.touch.FuneList
import net.seilent.funekit.kit.touch.Kind
import net.seilent.funekit.kit.touch.Tap
import net.seilent.funekit.kit.touch.rememberListTouch
import net.seilent.funekit.kit.touch.tapTarget
import net.seilent.funekit.px
import kotlin.math.roundToInt
import kotlin.math.max

private const val LATIN = 27
private const val HALF = 2

object Jump {
    const val EXIT = -1
    const val NONE = EXIT - 1
    private const val EXIT_CELLS = 1
    val SEARCH: Int get() = Section.count
    val cols: Int get() = Tok.jumpCols.toInt()
    val slotCount: Int get() = Section.count + EXIT_CELLS
    val rows: Int get() = (slotCount + cols - 1) / cols
    internal val searchSlot: Int get() = LATIN + 1
    val tile: Float get() = Tok.jumpPitch - Tok.jumpGap

    fun slotOf(i: Int): Int = when {
        i == EXIT -> 0
        i == SEARCH -> -1
        i < LATIN -> i + 1
        else -> i + EXIT_CELLS
    }

    fun itemOf(slot: Int): Int = when {
        slot == 0 -> EXIT
        slot < searchSlot -> slot - 1
        else -> slot - EXIT_CELLS
    }

    fun rowTop(slot: Int): Float = Tok.jumpTop + (slot / cols) * Tok.jumpPitch

    fun cellX(slot: Int): Float = Tok.jumpLeft + (slot % cols) * Tok.jumpPitch

    fun content(): Float = Tok.jumpTop + (rows - 1) * Tok.jumpPitch + tile + Tok.edge
}

class JumpGrid {
    val avail = BooleanArray(Section.count)
    var focus by mutableIntStateOf(Jump.EXIT)
        private set
    val press = PressSlots()
    val glow = Glow()
    val backGlow = Glow()
    var fade = ThumbFade()
        private set
    var bottom = 0f
        private set
    var opens by mutableIntStateOf(0)
        private set
    var aims by mutableIntStateOf(0)
        private set
    var offset = 0f
    var target = 0f
        private set
    var dragging = false
    var moved = false

    fun open(available: BooleanArray, section: Int, bottomU: Float) {
        available.copyInto(avail)
        press.reset()
        glow.clear()
        backGlow.clear()
        bottom = bottomU
        focus = if (has(section)) section else (0 until Section.count).firstOrNull { avail[it] } ?: Jump.EXIT
        offset = offsetFor(focus, 0f)
        target = offset
        fade = ThumbFade()
        moved = false
        opens++
    }

    fun follow(off: Float) {
        offset = off
        target = off
    }

    fun has(i: Int): Boolean = i in 0 until Section.count && avail[i]

    private fun takes(i: Int): Boolean = i == Jump.EXIT || i == Jump.SEARCH || avail[i]

    fun limit(): Float = max(0f, Jump.content() - Tok.edge - clip())

    internal fun clip(): Float = bottom - Tok.edge - Tok.jumpSearchH - Tok.jumpGap

    fun offsetFor(i: Int, off: Float): Float {
        if (i == Jump.SEARCH) return off
        val slot = Jump.slotOf(i)
        val top = Jump.rowTop(slot)
        val end = top + Jump.tile
        var o = off
        if (top - o < Tok.edge) {
            o = if (slot < Jump.cols) 0f else top - Tok.edge
        } else if (end - o > clip()) {
            o = end - clip()
        }
        return o.coerceIn(0f, limit())
    }

    fun inBand(slot: Int, off: Float): Boolean {
        val top = Jump.rowTop(slot) - off
        return top >= Tok.edge && top + Jump.tile <= clip()
    }

    private fun setFocus(i: Int, now: Long) {
        focus = i
        press.focus(i, i != Jump.EXIT, now)
    }

    private fun stepFocus(delta: Int, now: Long): Boolean {
        val onRow = focus == Jump.SEARCH
        val from = if (!onRow) Jump.slotOf(focus) else if (delta > 0) Jump.searchSlot - delta else Jump.searchSlot
        var s = from + delta
        while (s >= 0 && s < Jump.slotCount) {
            if (!onRow && (s < Jump.searchSlot) != (s - delta < Jump.searchSlot)) {
                setFocus(Jump.SEARCH, now)
                return true
            }
            val i = Jump.itemOf(s)
            if (takes(i)) {
                setFocus(i, now)
                return true
            }
            s += delta
        }
        return false
    }

    fun focusAfterScroll(off: Float, now: Long) {
        if (focus == Jump.SEARCH) return
        val fs = Jump.slotOf(focus)
        if (inBand(fs, off)) return
        val d = if (Jump.rowTop(fs) - off < Tok.edge) 1 else -1
        var s = if (d > 0) 0 else Jump.slotCount - 1
        while (s >= 0 && s < Jump.slotCount) {
            if (inBand(s, off)) {
                val i = Jump.itemOf(s)
                if (takes(i)) {
                    if (i != focus) setFocus(i, now)
                    return
                }
            }
            s += d
        }
    }

    fun down(i: Int, now: Long) {
        focus = i
        press.down(i, now)
    }

    fun step(delta: Int, now: Long): Boolean {
        val moved = stepFocus(delta, now)
        val to = offsetFor(focus, target)
        if (dragging || to == target) return moved
        target = to
        aims++
        return true
    }

    fun thumbOn(s: Scale): Boolean = jumpThumb(this, s, offset) != null

    fun keyDown(now: Long) = press.keyDown(focus, focus != Jump.EXIT, now)

    fun keyUp(now: Long) = press.keyUp(now)

    fun animating(now: Long): Boolean = press.stale(now) || fade.fading(now)

    fun wakeAt(now: Long): Long? = listOfNotNull(fade.wakeAt(now).takeIf { it >= 0 }, press.due(now)).minOrNull()
}

class JumpInk(val exit: Word, val letters: List<Word>)

class JumpCells(s: Scale) {
    private val sp = s.stdPpu
    private val xs = IntArray(Jump.slotCount) { px(Jump.cellX(it), sp) }
    private val tile = px(Jump.tile, sp)

    fun at(slot: Int, off: Float): Edges {
        val y = px(Jump.rowTop(slot) - off, sp)
        return Edges(xs[slot], y, xs[slot] + tile, y + tile)
    }
}

fun jumpThumb(g: JumpGrid, s: Scale, off: Float): ThumbRect? {
    val sp = s.stdPpu
    val clipPx = px(g.clip(), sp)
    val limitPx = px(g.limit(), sp)
    return thumbOf(s, px(Tok.edge, sp), clipPx, clipPx.toLong(), (limitPx + clipPx).toLong(), px(off, sp).coerceAtMost(limitPx).toLong(), sp)
}

private fun DrawScope.border(t: Edges, bw: Int, alpha: Float) = Rows.letterBorder(t, bw).forEach {
    drawRect(Ink.white, Offset(it.x0.toFloat(), it.y0.toFloat()), Size(it.w.toFloat(), it.h.toFloat()), alpha)
}

private fun JumpGrid.glowOf(i: Int, lit: Float, now: Long): Glow? = when (i) {
    press.on.item -> glow.follow(i, lit, press.framed(i, now))
    press.back.item -> backGlow.follow(i, lit, press.framed(i, now))
    else -> null
}

fun DrawScope.jumpGrid(g: JumpGrid, ink: JumpInk, cells: JumpCells, s: Scale, off: Float, now: Long) {
    val sp = s.stdPpu
    val e = cells.at(Jump.slotOf(Jump.EXIT), off)
    if (e.y1 > 0) {
        val ex64 = pen64(Tok.jumpExitCx, sp) - pen64(ink.exit.width) / HALF
        val exitPx = rolePx(Roles.jumpExit, s, sp)
        val base = e.y0 + px(Tok.jumpExitTop - Tok.jumpTop, sp) + Math.round(exitPx * Tok.capHeight)
        word(ink.exit, penPx(ex64), base.toFloat(), Ink.white, if (g.focus == Jump.EXIT) Tok.alpha_full else Roles.jumpExit.alpha)
    }
    for (i in 0 until Section.count) {
        val t = cells.at(Jump.slotOf(i), off)
        if (t.y1 <= 0 || t.y0 >= size.height) continue
        val focused = g.focus == i
        val bw = px(if (focused) Tok.letterTileBorderFocused else Tok.letterTileBorder, sp)
        val ba = if (focused) Tok.alpha_full else Tok.alpha_low
        if (g.avail[i]) border(t, bw, ba)
        letter(g, ink.letters[i], t, i, if (g.avail[i]) Roles.jumpCell.alpha else Tok.jump_emptyAlpha, s, now)
    }
    jumpThumb(g, s, off)?.let { thumb(it, g.fade.at(now)) }
}

private fun DrawScope.letter(g: JumpGrid, l: Word, t: Edges, i: Int, alpha: Float, s: Scale, now: Long) {
    val sp = s.stdPpu
    val lit = g.press.look(i, now)
    clipRect(t.x0.toFloat(), t.y0.toFloat(), t.x1.toFloat(), t.y1.toFloat()) {
        val x = (t.x1 - px(Tok.jumpLetterInsetX, sp)) - l.width
        val base = t.y1 - px(Tok.jumpLetterInsetBaseline, sp)
        g.glowOf(i, lit, now)?.let { gl -> pressGlow(gl, listOf(GlowText(l, pen64(x), base, rolePx(Roles.jumpCell, s, sp))), t, sp, gl.level(now)) }
        word(l, x, base.toFloat(), Ink.white, alpha)
    }
}

private fun searchRect(g: JumpGrid, sp: Float): Edges {
    val y1 = g.bottom - Tok.edge
    return Edges(px(Tok.jumpLeft, sp), px(y1 - Tok.jumpSearchH, sp), px(Jump.cellX(Jump.cols - 1), sp) + px(Jump.tile, sp), px(y1, sp))
}

private fun DrawScope.jumpSearch(g: JumpGrid, w: Word, s: Scale, now: Long) =
    letter(g, w, searchRect(g, s.stdPpu), Jump.SEARCH, if (g.focus == Jump.SEARCH) Tok.alpha_full else Roles.jumpExit.alpha, s, now)

@Composable
fun JumpGridOverlay(
    g: JumpGrid,
    overlay: Overlay,
    s: Scale,
    a: Arbiter,
    now: () -> Long,
    onPick: (Int) -> Unit,
    onExit: () -> Unit,
    onSearch: () -> Unit,
    layer: Int,
    modifier: Modifier = Modifier,
    band: NavGround? = null,
) {
    JumpGridOverlay(g, overlay, s, a, now, onPick, onExit, onSearch, layer, modifier, band, seen = { _, _ -> })
}

@Composable
internal fun JumpGridOverlay(
    g: JumpGrid,
    overlay: Overlay,
    s: Scale,
    a: Arbiter,
    now: () -> Long,
    onPick: (Int) -> Unit,
    onExit: () -> Unit,
    onSearch: () -> Unit,
    layer: Int,
    modifier: Modifier,
    band: NavGround?,
    seen: (State<Long>, DrawScope.() -> Unit) -> Unit,
) {
    require(s.fit == null && s.ppu == s.stdPpu)
    val m = rememberTextMeasurer()
    val fonts = LocalFontFamilyResolver.current
    val density = LocalDensity.current
    val sp = s.stdPpu
    val covers = rememberCovers()
    val ink = remember(s, density, fonts, covers) {
        fun style(r: Role) = roleStyle(r, s, density, Ink.white, ppu = sp)
        JumpInk(
            m.word("exit", Roles.jumpExit, style(Roles.jumpExit), fonts, density, null, s.board.fontHanMinPx),
            (0 until Section.count).map {
                val l = Section.letter(it)
                m.word(l, Roles.jumpCell, style(Roles.jumpCell), fonts, density, covers, s.board.fontHanMinPx)
            },
        )
    }
    val search = remember(s, density, fonts) {
        m.word("search", Roles.jumpCell, roleStyle(Roles.jumpCell, s, density, Ink.white, ppu = sp), fonts, density, null, s.board.fontHanMinPx)
    }
    val cells = remember(s) { JumpCells(s) }
    val moves = remember(overlay) { intArrayOf(0) }
    val touch = rememberListTouch(Kind.Grid, s)
    DisposableEffect(overlay, touch) {
        overlay.stop = touch::cancel
        onDispose { overlay.stop = null }
    }
    val tops = remember(sp) { (0..Jump.rows).map { px(Tok.jumpTop + it * Tok.jumpPitch, sp) } }
    val end = px(Jump.content() - Tok.edge, sp)
    fun offset(): Float {
        val i = touch.state.firstVisibleItemIndex
        return ((if (i == 0) 0 else tops[i - 1]) + touch.state.firstVisibleItemScrollOffset) / sp
    }
    LaunchedEffect(g, g.opens) { touch.state.scrollToItem(0, px(g.offset, sp)) }
    LaunchedEffect(g, g.aims) {
        if (g.aims == 0) return@LaunchedEffect
        val from = offset()
        val to = g.target
        val d = Tok.motion_scroll
        var t0 = -1L
        var e = 0f
        touch.aiming = true
        while (e < d && touch.aiming) {
            withFrameMillis {
                if (!touch.aiming) return@withFrameMillis
                if (t0 < 0) t0 = it
                e = (it - t0).toFloat()
                val want = lerp(from, to, Curves.easeIn.at((e / d).coerceIn(0f, 1f)))
                touch.state.dispatchRawDelta((want - offset()) * sp)
                g.offset = offset()
            }
        }
        if (!touch.aiming) g.follow(offset())
        touch.aiming = false
    }
    val frame = rememberOverlayFrame(overlay, now, { t -> touch.moving || touch.dragging || g.animating(t) }, g::wakeAt, { g.press.revision to touch.dragging }) { t ->
        g.press.look(t)
        g.dragging = touch.dragging
        if (touch.moving || touch.dragging || g.moved) {
            g.follow(offset())
            g.focusAfterScroll(g.offset, t)
        } else {
            g.offset = offset()
        }
        g.moved = touch.moving || touch.dragging
        g.fade.track(g.thumbOn(s), touch.moving || touch.dragging || (overlay.moving(t) && !overlay.closing), t)
        if (overlay.movedSeq != moves[0]) {
            moves[0] = overlay.movedSeq
            a.cancel(layer, moves[0])
        }
    }
    val paint = remember { Paint() }
    val draw: DrawScope.() -> Unit = {
        clipRect {
            val t = frame.value
            val look = overlay.jumpLook(t)
            val v = look.alpha
            val dy = (look.dyU * sp).roundToInt().toFloat()
            val off = offset()
            if (!overlay.closing && !overlay.moving(t)) drawRect(Ink.bg, Offset.Zero, size)
            val cut = (px(g.clip(), sp) + 1).toFloat()
            if (v < 1f) {
                paint.alpha = v
                drawContext.canvas.saveLayer(Rect(0f, 0f, size.width, size.height), paint)
            }
            translate(0f, dy) {
                clipRect(0f, 0f, size.width, cut) { jumpGrid(g, ink, cells, s, off, t) }
                jumpSearch(g, search, s, t)
            }
            if (v < 1f) drawContext.canvas.restore()
            if (band != null) navBand(s, band)
        }
    }
    SideEffect { seen(frame, draw) }
    val gate = remember(overlay) { OverlayGate() }
    BlockBelow(a, layer)
    val slop by rememberUpdatedState(a.slop)
    val exit by rememberUpdatedState(onExit)
    val drag = Modifier.pointerInput(overlay, touch) {
        swipeDownClose(
            overlay, { slop }, now,
            down = {},
            top = { offset() == 0f },
            scrolled = { offset() != 0f },
            close = {
                touch.halt()
                exit()
            },
        ) { _, _ -> false }
    }
    Box(modifier.pxSize(s.widthPx, s.heightPx).then(drag)) {
        Canvas(Modifier.pxSize(s.widthPx, s.heightPx).graphicsLayer(), onDraw = draw)
        FuneList(a, touch, Modifier.pxSize(s.widthPx, px(g.bottom, sp)), layer) {
            item { Box(Modifier.pxSize(s.widthPx, tops[0])) }
            items(Jump.rows) { r ->
                Box(Modifier.pxSize(s.widthPx, (if (r == Jump.rows - 1) end else tops[r + 1]) - tops[r])) {
                    for (c in 0 until Jump.cols) {
                        val slot = r * Jump.cols + c
                        val i = if (slot < Jump.slotCount) Jump.itemOf(slot) else Jump.NONE
                        if (i == Jump.EXIT || g.has(i)) {
                            val x0 = px(Tok.jumpLeft - Tok.jumpGap / HALF + c * Tok.jumpPitch, sp)
                            val y0 = px(Tok.jumpTop - Tok.jumpGap / HALF + r * Tok.jumpPitch, sp) - tops[r]
                            val tap = Tap(
                                onPress = { if (gate.down(overlay, now())) g.down(i, now()) },
                                onCancel = { g.press.cancel(now()) },
                                onCut = { g.press.drop() },
                                onTap = {
                                    if (gate.passes(overlay, false)) {
                                        g.press.tap(now())
                                        if (i == Jump.EXIT) onExit() else onPick(i)
                                    }
                                },
                            )
                            Box(Modifier.pxAt(Edges(x0, y0, x0 + px(Tok.jumpPitch, sp), y0 + px(Tok.jumpPitch, sp))).tapTarget(a, tap, layer, 0, touch, px(g.clip(), sp)))
                        }
                    }
                }
            }
            item { Box(Modifier.pxSize(s.widthPx, px(g.bottom, sp) + px(g.limit(), sp) - end)) }
        }
        val rx = px(Tok.jumpLeft - Tok.jumpGap / HALF, sp)
        val searchTap = Tap(
            onPress = { if (gate.down(overlay, now())) g.down(Jump.SEARCH, now()) },
            onCancel = { g.press.cancel(now()) },
            onCut = { g.press.drop() },
            onTap = {
                if (gate.passes(overlay, false)) {
                    g.press.tap(now())
                    onSearch()
                }
            },
        )
        Box(Modifier.pxAt(Edges(rx, px(g.clip(), sp), rx + px(Jump.cols * Tok.jumpPitch, sp), px(g.bottom, sp))).tapTarget(a, searchTap, layer))
    }
}

class JumpScroll(val from: Float, val to: Float, val start: Long) {
    fun at(now: Long): Float {
        val d = Tok.motion_jumpScroll
        val t = if (d <= 0f) 1f else ((now - start) / d).coerceIn(0f, 1f)
        return from + (to - from) * Curves.decel.at(t)
    }

    fun done(now: Long): Boolean = now - start >= Tok.motion_jumpScroll
}

fun jumpScroll(row: Int, pitchU: Float, posU: Float, limitU: Float, now: Long): JumpScroll {
    val to = (row * pitchU - Tok.motion_jumpScrollRest).coerceIn(0f, max(0f, limitU))
    val cut = Tok.motion_jumpScrollCut
    val from = when {
        to - posU > cut -> to - cut
        posU - to > cut -> to + cut
        else -> posU
    }
    return JumpScroll(from, to, now)
}
