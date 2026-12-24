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
import androidx.compose.runtime.mutableStateOf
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
import net.seilent.funekit.core.roundHalfUp
import net.seilent.funekit.Role
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.gen.Glyphs
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.gen.TokLandscape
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
import net.seilent.funekit.kit.touch.idWord
import net.seilent.funekit.kit.touch.rememberListTouch
import net.seilent.funekit.kit.touch.tapTarget
import net.seilent.funekit.px
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.max

private const val LATIN = 27
private const val HALF = 2
private const val LAND_EXIT_CELLS = 2
private const val SPLIT = 2f

fun jumpCellId(i: Int): String = "jump/cell/" + when (i) {
    Jump.EXIT -> "exit"
    Jump.SEARCH -> "search"
    else -> idWord(Section.letter(i))
}

class Jump internal constructor(s: Scale?, internal val bottom: Float) {
    constructor(s: Scale?) : this(s, s?.stdContentBottom ?: 0f)

    private val l = s?.landscape
    private val w: Float = if (s == null || s.widthPx == px(Tok.canvasW, s.stdPpu)) Tok.canvasW else s.widthPx / s.stdPpu
    val searchCell: Boolean = l != null
    private val exitCells: Int = if (searchCell) LAND_EXIT_CELLS else 1
    val cols: Int = (if (s != null && l != null) l.jumpColsLand + floor((s.canvasW - TokLandscape.canvasW) / l.jumpPitchLand) else Tok.jumpCols + floor((w - Tok.canvasW) / Tok.jumpPitch)).toInt()
    val slotCount: Int = Section.count + exitCells
    val rows: Int = (slotCount + cols - 1) / cols
    val pitch: Float = l?.jumpPitchLand ?: Tok.jumpPitch
    val gap: Float = l?.jumpGapLand ?: Tok.jumpGap
    val left: Float = when {
        s == null || (l == null && w == Tok.canvasW) -> Tok.jumpLeft
        l == null -> (w - cols * pitch + gap) / SPLIT
        s.canvasW == TokLandscape.canvasW -> l.jumpLeftLand
        else -> (s.canvasW - cols * pitch + gap) / SPLIT
    }
    val top: Float = l?.jumpTopLand ?: Tok.jumpTop
    val exitX: Float = if (l != null) left else Tok.jumpExitCx + (left - Tok.jumpLeft)
    val exitCentred: Boolean = l == null
    val tile: Float = pitch - gap

    fun slotOf(i: Int): Int = when {
        i == EXIT -> 0
        i == SEARCH -> if (searchCell) searchSlot else -1
        i < LATIN -> i + 1
        else -> i + exitCells
    }

    fun itemOf(slot: Int): Int = when {
        slot == 0 -> EXIT
        searchCell && slot == searchSlot -> SEARCH
        slot < searchSlot -> slot - 1
        else -> slot - exitCells
    }

    fun rowTop(slot: Int): Float = top + (slot / cols) * pitch

    fun cellX(slot: Int): Float = left + (slot % cols) * pitch

    fun content(): Float = top + (rows - 1) * pitch + tile + Tok.edge

    companion object {
        const val EXIT = -1
        const val NONE = EXIT - 1
        val SEARCH: Int get() = Section.count
        internal val searchSlot: Int get() = LATIN + 1
    }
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
    var jump = Jump(null)
        private set
    val bottom: Float get() = jump.bottom
    var opens by mutableIntStateOf(0)
        private set
    var search by mutableStateOf(true)
        private set
    var aims by mutableIntStateOf(0)
        private set
    var offset = 0f
    var target = 0f
        private set
    var dragging = false
    var moved = false

    fun open(available: BooleanArray, section: Int, bottomU: Float, s: Scale? = null, search: Boolean = true) {
        jump = Jump(s, bottomU)
        this.search = search
        available.copyInto(avail)
        press.reset()
        glow.clear()
        backGlow.clear()
        focus = if (has(section)) section else (0 until Section.count).firstOrNull { avail[it] } ?: Jump.EXIT
        offset = offsetFor(focus, 0f)
        target = offset
        fade = ThumbFade()
        moved = false
        opens++
    }

    fun use(j: Jump) {
        if (j === jump) return
        jump = j
        offset = offsetFor(focus, offset.coerceIn(0f, limit()))
        target = offset
        moved = false
    }

    fun follow(off: Float) {
        offset = off
        target = off
    }

    fun has(i: Int): Boolean = i in 0 until Section.count && avail[i]

    private fun takes(i: Int): Boolean = i == Jump.EXIT || if (i == Jump.SEARCH) search else avail[i]

    val searchRow: Boolean get() = rowOf(jump)

    internal val searchShown: Boolean get() = search && jump.searchCell

    private fun rowOf(j: Jump): Boolean = search && !j.searchCell

    fun limit(j: Jump = jump): Float = max(0f, j.content() - Tok.edge - bandEnd(j))

    internal fun clip(j: Jump = jump): Float = if (rowOf(j)) j.bottom - Tok.edge - Tok.jumpSearchH - Tok.jumpGap else j.bottom

    private fun bandEnd(j: Jump = jump): Float = if (rowOf(j)) clip(j) else j.bottom - Tok.edge

    fun offsetFor(i: Int, off: Float): Float {
        if (i == Jump.SEARCH && searchRow) return off
        val slot = jump.slotOf(i)
        val top = jump.rowTop(slot)
        val end = top + jump.tile
        var o = off
        if (top - o < Tok.edge) {
            o = if (slot < jump.cols) 0f else top - Tok.edge
        } else if (end - o > bandEnd()) {
            o = end - bandEnd()
        }
        return o.coerceIn(0f, limit())
    }

    fun inBand(slot: Int, off: Float): Boolean {
        val top = jump.rowTop(slot) - off
        return top >= Tok.edge && top + jump.tile <= bandEnd()
    }

    private fun setFocus(i: Int, now: Long) {
        focus = i
        press.focus(i, i != Jump.EXIT, now)
    }

    private fun stepFocus(delta: Int, now: Long): Boolean {
        val row = searchRow
        val onRow = row && focus == Jump.SEARCH
        val from = if (!onRow) jump.slotOf(focus) else if (delta > 0) Jump.searchSlot - delta else Jump.searchSlot
        var s = from + delta
        while (s >= 0 && s < jump.slotCount) {
            if (row && !onRow && (s < Jump.searchSlot) != (s - delta < Jump.searchSlot)) {
                setFocus(Jump.SEARCH, now)
                return true
            }
            val i = jump.itemOf(s)
            if (takes(i)) {
                setFocus(i, now)
                return true
            }
            s += delta
        }
        return false
    }

    fun focusAfterScroll(off: Float, now: Long) {
        if (focus == Jump.SEARCH && searchRow) return
        val fs = jump.slotOf(focus)
        if (inBand(fs, off)) return
        val d = if (jump.rowTop(fs) - off < Tok.edge) 1 else -1
        var s = if (d > 0) 0 else jump.slotCount - 1
        while (s >= 0 && s < jump.slotCount) {
            if (inBand(s, off)) {
                val i = jump.itemOf(s)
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

class JumpCells(s: Scale, private val j: Jump) {
    private val sp = s.stdPpu
    private val xs = IntArray(j.slotCount) { px(j.cellX(it), sp) }
    private val tile = px(j.tile, sp)

    fun at(slot: Int, off: Float): Edges {
        val y = px(j.rowTop(slot) - off, sp)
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
    val j = g.jump
    val e = cells.at(j.slotOf(Jump.EXIT), off)
    if (e.y1 > 0) {
        val ex64 = if (j.exitCentred) pen64(j.exitX, sp) - pen64(ink.exit.width) / HALF else pen64(j.exitX, sp)
        val exitPx = rolePx(Roles.jumpExit, s, sp)
        val base = e.y0 + px(Tok.jumpExitTop - Tok.jumpTop, sp) + roundHalfUp(exitPx * Tok.capHeight)
        word(ink.exit, penPx(ex64), base.toFloat(), Ink.white, if (g.focus == Jump.EXIT) Tok.alpha_full else Roles.jumpExit.alpha)
    }
    val st = if (g.searchShown) cells.at(j.slotOf(Jump.SEARCH), off) else null
    if (st != null && st.y1 > 0) {
        val focused = g.focus == Jump.SEARCH
        val bw = px(if (focused) Tok.letterTileBorderFocused else Tok.letterTileBorder, sp)
        val ba = if (focused) Tok.alpha_full else Tok.alpha_low
        val lit = g.press.look(Jump.SEARCH, now)
        border(st, bw, ba)
        val cx = (st.x0 + st.x1) / HALF
        val cy = (st.y0 + st.y1) / HALF
        val c = Offset(cx.toFloat(), cy.toFloat())
        val gi = px(Tok.jumpSearchGlyph, sp)
        val gs = gi.toFloat()
        glyphPress(Glyphs.searchRing, gi, cx, cy, lit, sp)
        glyphPress(Glyphs.searchHandle, gi, cx, cy, lit, sp)
        glyph(Glyphs.searchRing, c, gs, Ink.white, Roles.letterGlyph.alpha)
        glyph(Glyphs.searchHandle, c, gs, Ink.white, Roles.letterGlyph.alpha)
    }
    for (i in 0 until Section.count) {
        val t = cells.at(j.slotOf(i), off)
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
    val j = g.jump
    return Edges(px(j.left, sp), px(y1 - Tok.jumpSearchH, sp), px(j.cellX(j.cols - 1), sp) + px(j.tile, sp), px(y1, sp))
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
    val jump = remember(s) { Jump(s) }
    val cells = remember(s, jump) { JumpCells(s, jump) }
    val moves = remember(overlay) { intArrayOf(0) }
    val touch = rememberListTouch(Kind.Grid, s)
    SideEffect {
        if (g.jump !== jump) {
            g.use(jump)
            touch.aiming = false
            touch.state.requestScrollToItem(0, px(g.offset, sp))
        }
    }
    DisposableEffect(overlay, touch) {
        overlay.stop = touch::cancel
        onDispose { overlay.stop = null }
    }
    val j = jump
    val tops = remember(sp, j) { (0..j.rows).map { px(j.top + it * j.pitch, sp) } }
    val end = px(j.content() - Tok.edge, sp)
    fun offset(): Float {
        val i = touch.state.firstVisibleItemIndex
        return ((if (i == 0) 0 else tops[i - 1]) + touch.state.firstVisibleItemScrollOffset) / sp
    }
    LaunchedEffect(g, g.opens) { touch.state.scrollToItem(0, px(g.offset, sp)) }
    val aimed = remember(jump) { g.aims }
    LaunchedEffect(g, jump, g.aims) {
        if (g.aims == aimed) return@LaunchedEffect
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
    val frame = rememberOverlayFrame(overlay, now, { t -> touch.moving || touch.dragging || g.animating(t) }, g::wakeAt, { Triple(g.press.revision, touch.dragging, jump) }) { t ->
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
            val cut = (if (g.searchRow) px(g.clip(), sp) + 1 else px(g.clip(), sp)).toFloat()
            if (v < 1f) {
                paint.alpha = v
                drawContext.canvas.saveLayer(Rect(0f, 0f, size.width, size.height), paint)
            }
            translate(0f, dy) {
                clipRect(0f, 0f, size.width, cut) { jumpGrid(g, ink, cells, s, off, t) }
                if (g.searchRow) jumpSearch(g, search, s, t)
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
    val drag = Modifier.pointerInput(overlay, touch, jump) {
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
        FuneList(a, touch, Modifier.pxSize(s.widthPx, px(j.bottom, sp)), layer, name = { "jump/list" }) {
            item { Box(Modifier.pxSize(s.widthPx, tops[0])) }
            items(j.rows) { r ->
                Box(Modifier.pxSize(s.widthPx, (if (r == j.rows - 1) end else tops[r + 1]) - tops[r])) {
                    for (c in 0 until j.cols) {
                        val slot = r * j.cols + c
                        val i = if (slot < j.slotCount) j.itemOf(slot) else Jump.NONE
                        if (i == Jump.EXIT || (i == Jump.SEARCH && g.search) || g.has(i)) {
                            val x0 = px(j.left - j.gap / HALF + c * j.pitch, sp)
                            val y0 = px(j.top - j.gap / HALF + r * j.pitch, sp) - tops[r]
                            val tap = Tap(
                                onPress = { if (gate.down(overlay, now())) g.down(i, now()) },
                                onCancel = { g.press.cancel(now()) },
                                onCut = { g.press.drop() },
                                onTap = {
                                    if (gate.passes(overlay, false)) {
                                        g.press.tap(now())
                                        when (i) {
                                            Jump.EXIT -> onExit()
                                            Jump.SEARCH -> onSearch()
                                            else -> onPick(i)
                                        }
                                    }
                                },
                            )
                            Box(Modifier.pxAt(Edges(x0, y0, x0 + px(j.pitch, sp), y0 + px(j.pitch, sp))).tapTarget(a, tap, layer, 0, touch, px(g.clip(j), sp), name = { jumpCellId(i) }))
                        }
                    }
                }
            }
            item { Box(Modifier.pxSize(s.widthPx, px(j.bottom, sp) + px(g.limit(j), sp) - end)) }
        }
        if (!j.searchCell && g.search) {
            val rx = px(j.left - j.gap / HALF, sp)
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
            Box(Modifier.pxAt(Edges(rx, px(g.clip(j), sp), rx + px(j.cols * j.pitch, sp), px(j.bottom, sp))).tapTarget(a, searchTap, layer, name = { "jump/search" }))
        }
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
