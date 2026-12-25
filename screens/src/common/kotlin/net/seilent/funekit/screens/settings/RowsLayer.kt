package net.seilent.funekit.screens.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.withTimeoutOrNull
import net.seilent.funekit.Scale
import net.seilent.funekit.core.roundHalfUp
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Band
import net.seilent.funekit.kit.Chrome
import net.seilent.funekit.kit.PageChrome
import net.seilent.funekit.kit.ThumbLayer
import net.seilent.funekit.kit.ThumbRect
import net.seilent.funekit.kit.motion.lerp
import net.seilent.funekit.kit.pageGround
import net.seilent.funekit.kit.pxSize
import net.seilent.funekit.kit.rememberLook
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.PageLayer
import net.seilent.funekit.kit.thumbProps
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.FuneList
import net.seilent.funekit.kit.touch.Kind
import net.seilent.funekit.kit.touch.ListTouch
import net.seilent.funekit.kit.touch.Tap
import net.seilent.funekit.kit.touch.rememberCoast
import net.seilent.funekit.kit.touch.tapTarget
import net.seilent.funekit.screens.host.listId
import net.seilent.funekit.screens.host.pagePivotId
import net.seilent.funekit.screens.host.settingRowId
import net.seilent.funekit.screens.music.PageSideOf
import net.seilent.funekit.screens.music.pivotChromeAt
import net.seilent.funekit.screens.music.pivotWatch

private const val HIDDEN = -1

private class Kept<L>(var look: L? = null)

interface RowsDraw<R : Any, L> {
    val m: RowsPage<R>
    val s: Scale
    val top: Int
    val bottom: Int
    val view: Int
    val accent: Color
    val side: PageSideOf? get() = null

    fun look(p: Int, i: Int, now: Long): L

    fun DrawScope.row(r: R, look: L, rec: DrawRecord?, name: String)

    fun DrawScope.content(p: Int, off: Int, rec: DrawRecord? = null, name: String = "", look: (Int) -> L)

    fun thumbAt(p: Int, off: Int): ThumbRect?

    fun DrawScope.move(p: Int, off: Int, now: Long) {}

    fun keep()
}

private fun rowAtPx(px: Int, tops: IntArray): Int {
    var i = 0
    for (k in tops.indices) if (tops[k] <= px) i = k
    return i
}

private fun stateAt(px: Int, tops: IntArray): LazyListState {
    val i = rowAtPx(px, tops)
    return LazyListState(i, if (tops.isEmpty()) 0 else px - tops[i])
}

private fun switchThumb(m: RowsPage<*>, now: Long): Float {
    if (m.switchAt == null || !m.switching(now)) return m.fade.at(now)
    return (if (m.motion.thumbIn(now)) m.fade.at(now) else m.switchFade) * m.motion.thumbAlpha(now)
}

@Composable
fun <R : Any, L> RowsLayer(
    m: RowsPage<R>,
    draw: RowsDraw<R, L>,
    chrome: Chrome,
    a: Arbiter,
    bands: List<Band>,
    now: () -> Long,
    live: Boolean,
    visible: Boolean,
    frozen: Boolean,
    snap: Int,
    onBack: () -> Unit,
    onTap: (R) -> Unit,
    onHold: ((R) -> Boolean)?,
    leavesLit: () -> Boolean = { false },
    headerWins: Boolean = false,
) {
    val s = draw.s
    val scope = rememberCoroutineScope()
    var frame by remember { mutableLongStateOf(now()) }
    val p = m.pivot
    val rows = m.rows(p)
    val tops = m.tops(p)
    val mv = m.move
    val state = remember(m, m.names.getOrNull(p), draw, m.resets) { stateAt(m.pane(p).px, tops) }
    val coast = rememberCoast(Kind.List, s)
    val t = remember(state, s.touchPpu, s.stdPpu, s.ppu, coast) { ListTouch(Kind.List, state, s, scope, coast = coast) }
    DisposableEffect(t) { onDispose { t.stop() } }
    val switching by remember(m) { derivedStateOf { m.switching(frame) } }
    val side by remember(m) { derivedStateOf { m.side(frame) } }
    val chromeAt by remember(chrome) { derivedStateOf { pivotChromeAt(chrome, frame) } }
    SideEffect {
        m.lists = listOf(t)
        draw.keep()
        t.onScroll = { at ->
            m.afterScroll(scrollOf(state, m.tops(p)), at)
            m.poke()
        }
        if (!switching && chrome.active != m.pivot) chrome.select(m.pivot)
    }
    DisposableEffect(m) { onDispose { m.lists = emptyList() } }

    LaunchedEffect(m, draw) {
        while (true) {
            withFrameMillis { at ->
                frame = at
                val tt = m.lists.firstOrNull()
                m.tick(at, draw.thumbAt(m.pivot, m.pane.px) != null, tt?.moving == true || tt?.scroll?.dragging == true || m.aiming)
            }
            val tt = m.lists.firstOrNull()
            if (m.animating(frame) || tt?.moving == true || tt?.scroll?.dragging == true || m.aiming) continue
            m.carry = false
            val w = m.wakeAt(frame)
            if (w == null) m.wake.receive() else withTimeoutOrNull(w - frame) { m.wake.receive() }
        }
    }
    LaunchedEffect(m, t) {
        val at = tops
        snapshotFlow { scrollOf(state, if (m.listView) m.tops(p) else at) to t.moving }.collect { (px, _) ->
            m.pane(p).px = px
            m.poke()
        }
    }
    LaunchedEffect(m, m.aimAt) {
        if (!m.aiming) return@LaunchedEffect t.loose()
        val aimed = m.aimAt
        val cut = m.aimCut
        val cuts = t.cuts
        if (t.scroll.returning) t.freeze()
        val from = scrollOf(state, m.tops(p)) + t.over
        val end = m.limit(p)
        val to = m.aim.toFloat()
        val d = m.aimMs
        val curve = m.aimCurve
        var t0 = -1L
        var e = 0f
        if (d <= 0f && p in m.groups.indices && !t.scroll.dragging && !t.moving) {
            t.glide(to, end)
            val tp = m.tops(p)
            val i = rowAtPx(m.aim, tp)
            state.requestScrollToItem(i, if (tp.isEmpty()) 0 else m.aim - tp[i])
        }
        while (e < d) {
            if (t.scroll.dragging || t.moving || m.aimCut != cut || t.cuts != cuts) break
            withFrameMillis { at ->
                if (t0 < 0) t0 = at
                e = (at - t0).toFloat()
                if (m.aimCut == cut && t.cuts == cuts) {
                    val want = roundHalfUp(t.glide(lerp(from, to, curve.at((e / d).coerceIn(0f, 1f))), end))
                    state.dispatchRawDelta((want - scrollOf(state, m.tops(p))).toFloat())
                }
            }
        }
        t.loose()
        if (!m.aimLeft) m.aimEnded(aimed)
    }

    fun rowAt(y: Float, i: Int): Int {
        m.fellAt((y - s.headerDrop - draw.top + t.over).toInt())?.let { return it }
        val tops = m.tops(p)
        val c = (y - s.headerDrop - draw.top + t.over).toInt() + scrollOf(state, tops)
        val r = tops.indexOfLast { it <= c }
        return if (r in rows.indices) r else i
    }

    fun rowTap(i: Int): Tap {
        var r = i
        var started = false
        return Tap(
            onPress = { started = false },
            onCancel = {
                m.cancel(now())
                m.poke()
            },
            onTap = {
                if (live) m.tap(r, now())?.let(onTap)
                m.poke()
            },
            onLong = onHold?.let { h -> { live && rows.getOrNull(r)?.let(h) == true } },
            onAt = { o ->
                if (!started) {
                    started = true
                    r = rowAt(o.y, i)
                    if (live) {
                        m.stopAim()
                        m.down(r, now())
                        m.poke()
                    }
                }
            },
            onCut = {
                m.cut()
                m.poke()
            },
        )
    }

    val layer = if (live) 0 else HIDDEN
    val watch = Modifier.pivotWatch(m, chrome, live, now)
    PageLayer(visible, frozen, Modifier.pxSize(s.widthPx, s.heightPx), drop = s.headerDrop, watch = watch) { covered ->
        Canvas(Modifier.pxSize(s.widthPx, s.heightPx)) { pageGround(bands, draw.accent) }
        Column(
            Modifier.graphicsLayer {
                alpha = if (switching || mv != null) 0f else 1f
            },
        ) {
            Box(Modifier.pxSize(s.widthPx, draw.top))
            key(m.names.getOrNull(p)) {
                Box(Modifier.pxSize(s.widthPx, draw.view).graphicsLayer { clip = true }) {
                    FuneList(a, t, Modifier.pxSize(s.widthPx, m.listHeight(p)), layer, name = { listId(m.page) }) {
                        items(rows.size) { i ->
                            val row = rows[i]
                            val id = m.keyOf(row)
                            val kept = remember(p, id, m) { Kept<L>() }
                            val look = rememberLook(p, id, m, mv == null, covered = covered && mv == null && !m.carry) {
                                val at = m.placeOf(p, i, id)
                                kept.look?.takeIf { at < 0 } ?: draw.look(p, at, frame).also { kept.look = it }
                            }
                            Canvas(Modifier.pxSize(s.widthPx, m.heightOf(row)).tapTarget(a, rowTap(i), layer, name = { settingRowId(m, row) })) { with(draw) { row(row, look.value, null, "") } }
                        }
                        val pad = m.pad(p)
                        if (pad > 0) item { Box(Modifier.pxSize(s.widthPx, pad)) }
                    }
                }
            }
        }
        val at = m.switchAt
        if (switching && at != null) {
            val shownAt = if (side == m.pivot) at + Tok.motion_pivotOut.toLong() else at
            Box(
                Modifier.pxSize(s.widthPx, s.heightPx).graphicsLayer {
                    translationX = m.motion.dx(frame, s.ppu).toFloat()
                    alpha = m.motion.alpha(frame)
                },
            ) {
                key(side) {
                    val k = side
                    Canvas(Modifier.pxSize(s.widthPx, s.heightPx)) { with(draw) { content(k, m.pane(k).px, null, "") { r -> draw.look(k, r, shownAt) } } }
                }
            }
        }
        if (mv != null && !switching) Canvas(Modifier.pxSize(s.widthPx, s.heightPx)) { with(draw) { move(p, m.pane(p).px + roundHalfUp(t.over), frame) } }
        val bar = draw.thumbAt(side, 0)
        if (bar != null && mv == null) {
            key(side, m.content(side)) { ThumbLayer(bar, covered && m.aimKind != AimKind.Lift, snap, follow = m.aimKind == AimKind.Drop || m.aimKind == AimKind.Into) { thumbProps(draw.thumbAt(side, m.pane(side).px).let { b -> m.move.let { if (it == null) b else it.thumb(b) } }, switchThumb(m, frame)) } }
        }
        PageChrome(chrome, a, { chromeAt }, onPivot = { if (live) settingsSwitch(m, chrome, it, now()) }, onHeader = if (live) onBack else null, headerWins = headerWins, leavesLit = leavesLit, pivotName = { pagePivotId(m, it) })
    }
}
