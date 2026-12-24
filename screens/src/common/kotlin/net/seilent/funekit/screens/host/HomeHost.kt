package net.seilent.funekit.screens.host

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.seilent.funekit.Kit
import net.seilent.funekit.Scale
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.api.Busy
import net.seilent.funekit.api.Disconnected
import net.seilent.funekit.api.FailFast
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.NoCard
import net.seilent.funekit.api.PlayRequest
import net.seilent.funekit.api.Refused
import net.seilent.funekit.api.Stale
import net.seilent.funekit.fx
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Covers
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.MenuForm
import net.seilent.funekit.kit.Scheme
import net.seilent.funekit.kit.Toast
import net.seilent.funekit.kit.art.ArtKey
import net.seilent.funekit.kit.art.cover
import net.seilent.funekit.kit.art.largeArt
import net.seilent.funekit.kit.home.HomeEntry
import net.seilent.funekit.kit.home.HomeGeo
import net.seilent.funekit.kit.home.HomeInk
import net.seilent.funekit.kit.home.HomeLook
import net.seilent.funekit.kit.home.HomeMenu
import net.seilent.funekit.kit.home.homeInk
import net.seilent.funekit.kit.home.homeMenu
import net.seilent.funekit.kit.home.homeRingRect
import net.seilent.funekit.kit.motion.Curves
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.motion.NpForm
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.motion.lerp
import net.seilent.funekit.kit.proj.M3
import net.seilent.funekit.kit.proj.qpProjection
import net.seilent.funekit.kit.proj.t6
import net.seilent.funekit.kit.pxAt
import net.seilent.funekit.kit.pxSize
import net.seilent.funekit.kit.quickplay.QP_PLAYING
import net.seilent.funekit.kit.quickplay.QpBoxes
import net.seilent.funekit.kit.quickplay.QpData
import net.seilent.funekit.kit.quickplay.QpInk
import net.seilent.funekit.kit.quickplay.QpKind
import net.seilent.funekit.kit.quickplay.QpLayout
import net.seilent.funekit.kit.quickplay.QpLook
import net.seilent.funekit.kit.quickplay.QpPan
import net.seilent.funekit.kit.quickplay.QpTile
import net.seilent.funekit.kit.quickplay.QuickplayFront
import net.seilent.funekit.kit.quickplay.QuickplayState
import net.seilent.funekit.kit.quickplay.homeLandAim
import net.seilent.funekit.kit.quickplay.peekHit
import net.seilent.funekit.kit.quickplay.qpAlpha
import net.seilent.funekit.kit.quickplay.qpBoxes
import net.seilent.funekit.kit.quickplay.qpInk
import net.seilent.funekit.kit.quickplay.qpLandAim
import net.seilent.funekit.kit.quickplay.qpMenuLook
import net.seilent.funekit.kit.quickplay.qpOff
import net.seilent.funekit.kit.quickplay.qpPanStart
import net.seilent.funekit.kit.quickplay.qpPanel
import net.seilent.funekit.kit.quickplay.qpPos
import net.seilent.funekit.kit.quickplay.qpTiles
import net.seilent.funekit.kit.rememberLook
import net.seilent.funekit.kit.stack.HomePaint
import net.seilent.funekit.kit.stack.PadKey
import net.seilent.funekit.kit.stack.PadKind
import net.seilent.funekit.kit.stack.PadPress
import net.seilent.funekit.kit.stack.PageLayer
import net.seilent.funekit.kit.stack.PageStack
import net.seilent.funekit.kit.stack.Phase
import net.seilent.funekit.kit.stack.Turn
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.Edge
import net.seilent.funekit.kit.touch.FuneList
import net.seilent.funekit.kit.touch.Kind
import net.seilent.funekit.kit.touch.ListTouch
import net.seilent.funekit.kit.touch.Pan
import net.seilent.funekit.kit.touch.Swipe
import net.seilent.funekit.kit.touch.Tap
import net.seilent.funekit.kit.touch.rememberListTouch
import net.seilent.funekit.kit.touch.tapTarget
import net.seilent.funekit.px
import net.seilent.funekit.screens.Screens
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.artWalk
import net.seilent.funekit.screens.music.hub.statusWord
import net.seilent.funekit.screens.music.lists.playlistsCount
import net.seilent.funekit.screens.music.lists.quiet
import net.seilent.funekit.screens.music.overlay.SheetFrom
import net.seilent.funekit.screens.music.overlay.SheetKind
import net.seilent.funekit.screens.music.nowplaying.NpScope
import net.seilent.funekit.screens.music.nowplaying.NpWarm
import net.seilent.funekit.screens.music.nowplaying.npReady
import net.seilent.funekit.screens.music.overlay.SheetTarget
import net.seilent.funekit.screens.music.overlay.UNPIN
import net.seilent.funekit.screens.music.overlay.UNPIN_TOAST
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private const val HIDDEN = -1
private const val CUT_GROW = 2
private const val PEEK = 1
private const val PEEK_UNDER = -2

private val cutPaints = HashMap<Scheme, Paint>()

private val cutPaint: Paint get() = cutPaints.getOrPut(Ink.scheme) { Paint().apply { colorFilter = ColorFilter.tint(Ink.bg) } }

private val entryCutPaints = HashMap<Scheme, Paint>()

private fun entryCutPaint(a: Float): Paint = entryCutPaints.getOrPut(Ink.scheme) { Paint().apply { colorFilter = ColorFilter.tint(Ink.bg) } }.also { it.alpha = a }

fun playlistsSub(lists: Int, none: HomeEntry): String = if (lists > 0) playlistsCount(lists) else none.sub

@Composable
fun HomeLayer(
    ink: HomeInk,
    menu: HomeMenu,
    geo: HomeGeo,
    a: Arbiter,
    touch: ListTouch,
    frame: () -> Long,
    now: () -> Long,
    ringLit: Boolean,
    live: Boolean,
    visible: Boolean,
    poke: () -> Unit,
    onSelect: (HomeEntry) -> Unit,
    onRing: () -> Unit = {},
    onDown: () -> Unit = {},
    overlaid: Boolean = false,
    onEntryRing: (HomeEntry) -> Unit = {},
) {
    val s = geo.s
    val sp = s.stdPpu
    LaunchedEffect(menu, menu.aims) {
        if (menu.aims == 0) return@LaunchedEffect
        val from = geo.offU(touch.state.firstVisibleItemScrollOffset)
        val to = menu.aim
        val d = Tok.motion_scroll
        var t0 = -1L
        var e = 0f
        while (e < d && menu.aiming) {
            withFrameMillis {
                if (t0 < 0) t0 = it
                e = (it - t0).toFloat()
                val want = lerp(from, to, Curves.easeIn.at((e / d).coerceIn(0f, 1f)))
                if (menu.aiming) touch.state.dispatchRawDelta((want - geo.offU(touch.state.firstVisibleItemScrollOffset)) * sp)
            }
        }
        if (menu.aiming) menu.rest(to, touch.state.firstVisibleItemScrollOffset)
        menu.stopAim()
    }
    val cut = {
        menu.ring.drop()
        menu.items.drop()
        menu.entryRings.drop()
        menu.lit.up()
        menu.glow.clear()
        poke()
    }
    val ringTap = Tap(
        onPress = {
            menu.ringDown(now())
            poke()
        },
        onCancel = {
            menu.cancel(now())
            poke()
        },
        onTap = {
            menu.tap(now())
            poke()
            onRing()
        },
        onCut = cut,
    )
    fun entryRingTap(i: Int): Tap = Tap(
        onPress = {
            menu.entryRingDown(i, now())
            poke()
        },
        onCancel = {
            menu.cancel(now())
            poke()
        },
        onTap = {
            menu.tap(now())
            poke()
            onEntryRing(ink.keys[i])
        },
        onCut = cut,
    )
    fun itemTap(i: Int): Tap {
        var pressed: HomeEntry? = null
        return Tap(
            onPress = {
                onDown()
                pressed = ink.keys[i]
                menu.down(i, now())
                poke()
            },
            onCancel = {
                menu.cancel(now())
                poke()
            },
            onTap = {
                menu.tap(now())
                menu.into(menu.off(touch.state.firstVisibleItemScrollOffset, geo), geo)
                poke()
                pressed?.let(onSelect)
            },
            onCut = cut,
        )
    }
    PageLayer(visible, !visible) { covered ->
        val rest = rememberLook(menu, geo, ink, covered = covered) { menu.restAt(frame(), ringLit, ink.rings) }
        FuneList(a, touch, Modifier.pxSize(s.widthPx, s.heightPx), if (live) 0 else HIDDEN, name = { HOME_LIST }) {
            item {
                Box(Modifier.pxSize(s.widthPx, geo.contentPx)) {
                    Canvas(Modifier.pxSize(s.widthPx, geo.contentPx)) { homeMenu(ink, menu, geo, rest.value, null, menu.shift(geo) { touch.state.firstVisibleItemScrollOffset }) }
                    if (live) {
                        Box(Modifier.pxAt(geo.ringHit()).tapTarget(a, ringTap, name = { HOME_RING }))
                        for (i in ink.keys.indices) Box(Modifier.pxAt(geo.itemHit(i)).tapTarget(a, itemTap(i), name = { homeItemId(ink.keys[i]) }))
                        if (!overlaid) for (r in ink.rings) Box(Modifier.pxAt(geo.entryRingHit(r.item)).tapTarget(a, entryRingTap(r.item), PEEK, rank = -1, name = { homeRingId(ink.keys[r.item]) }))
                    }
                }
            }
        }
    }
}

fun DrawScope.homeT6(ink: HomeInk, menu: HomeMenu, geo: HomeGeo, t: Float, ringLit: Boolean, now: Long, off: Float, look: HomeLook) {
    val m = t6(t, geo.s).compose()
    withTransform({ transform(m) }) {
        clipRect(0f, 0f, geo.s.widthPx.toFloat(), geo.s.heightPx.toFloat()) {
            homeMenu(ink, menu, geo, menu.restAt(now, ringLit, ink.rings), look, off)
        }
    }
}

fun projectedBounds(r: Edges, m: M3, grow: Int): Edges {
    var x0 = Int.MAX_VALUE
    var y0 = Int.MAX_VALUE
    var x1 = Int.MIN_VALUE
    var y1 = Int.MIN_VALUE
    for (x in listOf(r.x0, r.x1)) for (y in listOf(r.y0, r.y1)) {
        val o = m.map(x.toFloat(), y.toFloat())
        val ix = floor(o.x).toInt()
        val iy = floor(o.y).toInt()
        x0 = min(x0, ix)
        y0 = min(y0, iy)
        x1 = max(x1, ix)
        y1 = max(y1, iy)
    }
    return Edges(x0 - grow, y0 - grow, x1 + grow, y1 + grow)
}

fun homeRingAt(s: Scale, homeOff: Float, t: Float, grow: Int, y: Float = s.homeLay.ringY): Edges = projectedBounds(homeRingRect(s, homeOff, false, y), t6(t, s), grow)

fun DrawScope.qpRingCut(l: QpLayout, words: QpInk, st: QuickplayState, boxes: QpBoxes, look: QpLook, active: Boolean, geo: HomeGeo, t: Float, homeOff: Float, qpOff: Long, y: Float = geo.lay.ringY, paint: Paint = cutPaint, alpha: Float = 1f) {
    val s = geo.s
    val rb = homeRingAt(s, homeOff, t, CUT_GROW, y).and(Edges(0, 0, s.widthPx, s.heightPx))
    if (rb.w <= 0 || rb.h <= 0) return
    val r = Rect(rb.x0.toFloat(), rb.y0.toFloat(), rb.x1.toFloat(), rb.y1.toFloat())
    clipRect(r.left, r.top, r.right, r.bottom) {
        drawContext.canvas.saveLayer(r, paint)
        qpPanel(l, words, st, boxes, t, 1f, active, look, qpOff)
        drawContext.canvas.restore()
    }
    val pq = qpProjection(t, l.s)
    val b = px(Tok.focus_border, l.s.stdPpu)
    val y1 = l.bandBottom(t)
    val v = l.viewPx(qpOff)
    for (i in 0 until if (st.waiting) 0 else l.count) {
        val y0 = l.pxOf(l.tileTop(i)) + v
        if (y0 >= y1 || y0 + l.pxOf(l.tileSide(i)) + b <= l.bandTop) continue
        val e = l.rect(i, qpOff)
        val d = projectedBounds(e, pq, 0).and(rb)
        if (d.w > 0 && d.h > 0) drawRect(Ink.bg, Offset(d.x0.toFloat(), d.y0.toFloat()), Size(d.w.toFloat(), d.h.toFloat()), alpha)
    }
}

fun DrawScope.panFrame(ink: HomeInk, menu: HomeMenu, geo: HomeGeo, pan: QpPan, now: Long, ringLit: Boolean, homeOff: Float, l: QpLayout, words: QpInk, st: QuickplayState, boxes: QpBoxes, qpOff: Long) {
    val p = pan.at(now)
    val look = st.look(l, now)
    val ring = panRingLook(menu.peek(now))
    val under = pan.active || !pan.moved(now)
    homeT6(ink, menu, geo, p, ringLit, now, homeOff, panMenuLook(p))
    if (under) {
        homeT6(ink, menu, geo, p, ringLit, now, homeOff, ring)
        qpRingCut(l, words, st, boxes, look, pan.active, geo, p, homeOff, qpOff)
        for (r in ink.rings) qpRingCut(l, words, st, boxes, look, pan.active, geo, p, homeOff, qpOff, geo.entryRingY(r.item), entryCutPaint(p), p)
    }
    if (!(pan.front && pan.still)) qpPanel(l, words, st, boxes, p, qpAlpha(p, menu.peek(now), l.lay), pan.active, look, qpOff)
    if (!under) homeT6(ink, menu, geo, p, ringLit, now, homeOff, ring)
}

fun panMenuLook(t: Float): HomeLook {
    val l = qpMenuLook(t)
    return HomeLook(l.items, l.sel, l.selAlpha, l.sub, ring = 0f, mark = l.mark)
}

fun panRingLook(peek: Float): HomeLook = HomeLook(0f, -1, 0f, 0f, ring = peek, mark = 0f)

@Composable
fun rememberHomeMenu(words: List<String>, now: () -> Long): HomeMenu {
    val was = remember { arrayOfNulls<Pair<List<String>, HomeMenu>>(1) }
    val menu = remember(words) {
        HomeMenu(words.size).also { m ->
            val (old, om) = was[0] ?: return@also
            m.carry(om)
            val f = (om.focus.row downTo 0).firstNotNullOfOrNull { r -> words.indexOf(old.getOrNull(r)).takeIf { it >= 0 } }
            if (f != null) m.focus.set(f, words.size, now(), false)
        }
    }
    SideEffect { was[0] = words to menu }
    return menu
}

internal suspend fun qpLoads(src: QpSource, qp: QuickplayState, touch: ListTouch, tiles: Int, log: (String) -> Unit, land: (QpData) -> Unit) {
    src.changes.collectLatest {
        val d = try {
            src.load(tiles)
        } catch (e: Exception) {
            if (e !is Busy && e !is Disconnected && e !is NoCard && e !is Stale && e !is Refused) throw e
            log("quickplay load: ${e.message}")
            return@collectLatest
        }
        if (d != qp.data) {
            snapshotFlow { touch.moving }.first { !it }
            if (d.copy(paused = qp.data.paused) != qp.data) land(d)
            qp.data = d
        }
        if (d.generation > 0) qp.waiting = false
    }
}

internal suspend fun shuffleLibrary(s: MusicSource): Boolean {
    val g = s.library.generation.value
    if (s.library.view(g).page(Listing.Songs, 0, 0).total == 0) return false
    s.player.play(Listing.Songs, g, -1, 0L, shuffle = true)
    return true
}

internal fun qpResumes(t: QpTile, track: Long?, variant: Boolean): Boolean =
    t.section == QP_PLAYING || (!variant && track != null && t.item.kind == QpKind.Song && t.item.id == track)

private fun sameWords(a: List<HomeEntry>, b: List<HomeEntry>): Boolean = a.size == b.size && a.indices.all { a[it].word == b[it].word }

fun homeStarting(t: Turn<*>, menu: HomeMenu, touch: ListTouch) {
    if (t.from == null) menu.land()
    touch.land()
    if (t.from == null) touch.cancel()
}

class HomeShown(val home: Boolean, val pan: Boolean, val front: Boolean, val frontFrozen: Boolean, val peek: Boolean)

internal class QpAsk(val tile: QpTile, val source: QpSource, val request: Deferred<PlayRequest?>)

class HomeState internal constructor(
    entries: List<HomeEntry>,
    scale: Scale,
    ink: HomeInk,
    geo: HomeGeo,
    menu: HomeMenu,
    homeTouch: ListTouch,
    qp: QuickplayState,
    qpWords: QpInk,
    qpLayout: QpLayout,
    qpBox: QpBoxes,
    qpTouch: ListTouch,
    source: QpSource?,
    gate: Boolean,
    internal var now: () -> Long,
    internal var poke: () -> Unit,
    internal var toast: Toast,
    internal var log: (String) -> Unit,
) {
    internal var entries by mutableStateOf(entries)
    internal var scale by mutableStateOf(scale)
    internal var inks by mutableStateOf(ink)
    internal var geo by mutableStateOf(geo)
    internal var menu by mutableStateOf(menu)
    internal var homeTouch by mutableStateOf(homeTouch)
    internal var qp by mutableStateOf(qp)
    internal var qpWords by mutableStateOf(qpWords)
    internal var qpLayout by mutableStateOf(qpLayout)
    internal var qpBox by mutableStateOf(qpBox)
    internal var qpTouch by mutableStateOf(qpTouch)
    internal var source by mutableStateOf(source)
    internal var gate by mutableStateOf(gate)
    internal var frame by mutableLongStateOf(0L)
    internal var qpDrawn by mutableStateOf(false)
    internal var homeTurn by mutableStateOf(false)
    private var peekDown = false
    private var held: List<HomeEntry>? = null
    internal var asked: QpAsk? = null
    internal var onEntry: (HomeEntry) -> Unit = {}
    internal var onRing: () -> Unit = {}
    internal var onTile: (QpTile) -> Unit = {}
    internal var onTileHold: (QpTile) -> Boolean = { false }
    internal var onPan: (Long) -> Unit = {}

    val quickplay: QuickplayState get() = qp

    val ink: HomeInk get() = inks

    val front: Boolean get() = qp.pan.front

    val pan: QpPan get() = qp.pan

    val landscape: Boolean get() = geo.lay.landscape

    fun starting(t: Turn<*>) {
        held = entries
        if (t.from == null || t.to == null) homeTurn = true
        homeStarting(t, menu, homeTouch)
        if (t.kind == MoveKind.T8 && npCloseForm(t.to == null, qp.pan.front) == NpForm.Front) {
            qp.stopAim()
            qpTouch.halt()
        }
    }

    fun cancel() = homeTouch.endDrag()

    fun leave() {
        val p = qp.pan
        val t = now()
        if (p.dragged) {
            p.leave(t)
            onPan(t)
        } else {
            p.land(t)
            if (p.front) show(false)
        }
        poke()
    }

    fun land() = homeLandAim(menu, homeTouch, geo)

    fun panning(now: Long): Boolean = qp.pan.moving(now)

    internal fun drop(t: Long) {
        val p = qp.pan
        if (!p.dragged) return
        p.drop(t)
        poke()
    }

    fun has(word: String): Boolean = (held ?: entries).any { it.word == word }

    fun item(word: String): Int = (held ?: entries).indexOfFirst { it.word == word }

    fun back() = leave()

    fun cut() {
        val p = qp.pan
        val t = now()
        p.show(false, t)
        p.land(t)
        poke()
    }

    fun show(front: Boolean) {
        if (landscape) return focus(front)
        if (!panLayers(front)) return
        qp.press.drop()
        val t = now()
        qp.pan.show(front, t)
        onPan(t)
        poke()
    }

    fun focus(front: Boolean) {
        val p = qp.pan
        if (front == p.front || (front && !gate)) return
        val t = now()
        menu.ring.drop()
        menu.entryRings.drop()
        qpLandAim(qp, qpTouch, qpLayout)
        if (front) {
            val vis = qpLayout.visible(qp.focus, qpPos(qpTouch, qp, qpLayout), qpLayout.headerAsc())
            qp.ask(vis, qpLayout.pxOf(vis))
            qpTouch.state.requestScrollToItem(0, qpLayout.pxOf(vis))
        }
        p.show(front, t)
        p.land(t)
        poke()
    }

    fun pad(p: PadPress, t: Long): Boolean {
        val k = p.key
        val pan = qp.pan
        if (k == PadKey.Back) {
            if (pan.dragged || !pan.moving(frame)) return false
            if (pan.front) {
                pan.run(false, frame)
                onPan(frame)
                poke()
            }
            return true
        }
        if (pan.dragged) {
            if (k == PadKey.Up || k == PadKey.Down || k == PadKey.Accept) return true
        } else if (pan.moving(frame)) {
            pan.land(frame)
        }
        if (k == PadKey.Start) return false
        val m = menu
        if (front) {
            val l = qpLayout
            val arrow = k == PadKey.Up || k == PadKey.Down || k == PadKey.Left || k == PadKey.Right
            when {
                k == PadKey.Context -> l.tiles.getOrNull(qp.focus)?.let(onTileHold)
                k == PadKey.R1 || (arrow && !pan.dragged && !qp.pad(k, l, qpPos(qpTouch, qp, l), t)) -> show(false)
                k == PadKey.Accept -> {
                    qp.keySelect()
                    l.tiles.getOrNull(qp.focus)?.let(onTile)
                }
            }
            poke()
            return true
        }
        when (k) {
            PadKey.Up, PadKey.Down -> {
                m.move(m.focus.row + if (k == PadKey.Down) 1 else -1, t, true)
                m.into(off(), geo)
            }
            PadKey.L2, PadKey.R2 -> if (p.kind == PadKind.Press) {
                m.move(if (k == PadKey.L2) 0 else m.count - 1, t, true)
                m.into(off(), geo)
            }
            PadKey.Accept -> entries.getOrNull(m.focus.row)?.let(onEntry)
            PadKey.Y -> onRing()
            PadKey.Left, PadKey.L1, PadKey.Select -> if (gate) {
                if (!landscape) qp.keySelect()
                show(true)
            }
            else -> Unit
        }
        poke()
        return true
    }

    fun acts(s: Swipe): Boolean = !landscape && if (qp.pan.front) peekDown && s == Swipe.Left else gate && s == Swipe.Right

    fun homePan(stack: PageStack<*>): Pan = object : Pan {
        override fun begin(x: Float, origin: Float, down: Offset): Boolean {
            val pan = qp.pan
            if (landscape || stack.top != null || stack.phase != Phase.Rest || pan.moving(now())) return false
            val front = pan.front
            if (front && qpLayout.ofPx(down.x) < fx(qpLayout.lay.qpW)) return false
            if (if (front) x >= origin else x <= origin) return false
            if (!panLayers(!front)) return false
            pan.begin(x)
            poke()
            return true
        }

        override fun drag(x: Float) {
            qp.pan.drag(x, scale.stdPpu)
            poke()
        }

        override fun end(s: Swipe) {
            val pan = qp.pan
            if (pan.dragged) {
                val t = now()
                pan.end(s != Swipe.None && (s == Swipe.Right) != pan.front, t)
                onPan(t)
            }
            poke()
        }
    }

    fun shown(atHome: Boolean, rest: Boolean, over: OverKind?): HomeShown {
        val p = qp.pan
        val home = atHome && rest && !p.shown
        val modal = over == OverKind.Sheet || over == OverKind.Dlg
        return HomeShown(home, atHome && rest && p.shown, atHome && rest && p.front && p.still, atHome && p.front && modal, home && gate)
    }

    fun tick(t: Long) {
        menu.items.look(t)
        menu.entryRings.look(t)
        menu.ring.draw(t.toFloat())
        qp.press.look(t)
        frame = t
        menu.tick(t)
        qp.pan.settle(t)
    }

    fun animating(frame: Long): Boolean = menu.animating(frame) || qp.animating(frame) || qpTouch.moving || qpTouch.scroll.dragging

    fun wakeAt(frame: Long): Long? = listOfNotNull(menu.wakeAt(frame), qp.wakeAt(frame)).minOrNull()

    fun downBefore() = menu.stopAim()

    fun downAfter(at: Offset) {
        qpLandAim(qp, qpTouch, qpLayout)
        val p = qp.pan
        if (p.moving(now()) && !p.dragged) {
            p.land(now())
            poke()
        }
        peekDown = p.front && qpLayout.ofPx(at.x) >= fx(qpLayout.lay.qpW)
        if (landscape && gate && inPanel(at)) homeTouch.halt()
    }

    fun off(): Float = menu.off(homeTouch.state.firstVisibleItemScrollOffset, geo)

    fun paint(ringLit: Boolean): HomePaint = LauncherHomePaint(geo, inks, menu, ringLit, qpLayout, qpWords, qp, qpBox, qpTouch, gate, ::off)

    internal fun landed() {
        held = null
        homeTurn = false
    }

    internal fun gateOff() {
        if (landscape) return focus(false)
        val p = qp.pan
        val toFront = if (p.dragged) !p.front else p.front && !p.still
        if (!toFront) return
        val t = now()
        p.run(false, t)
        onPan(t)
        poke()
    }

    private fun inPanel(o: Offset): Boolean = peekHit(scale).let { o.x >= it.x0 && o.x < it.x1 && o.y >= it.y0 && o.y < it.y1 }

    private fun panLayers(front: Boolean): Boolean {
        if (front && !gate) return false
        qpPanStart(front, geo, menu, homeTouch, qp, qpTouch, qpLayout, toast)
        return true
    }

    internal fun update(
        entries: List<HomeEntry>,
        scale: Scale,
        ink: HomeInk,
        geo: HomeGeo,
        menu: HomeMenu,
        homeTouch: ListTouch,
        qp: QuickplayState,
        qpWords: QpInk,
        qpLayout: QpLayout,
        qpBox: QpBoxes,
        qpTouch: ListTouch,
        source: QpSource?,
        gate: Boolean,
        now: () -> Long,
        poke: () -> Unit,
        toast: Toast,
        log: (String) -> Unit,
    ) {
        if (menu !== this.menu) this.homeTouch.cancel()
        this.entries = entries
        this.scale = scale
        this.inks = ink
        this.geo = geo
        this.menu = menu
        this.homeTouch = homeTouch
        this.qp = qp
        this.qpWords = qpWords
        this.qpLayout = qpLayout
        this.qpBox = qpBox
        this.qpTouch = qpTouch
        this.source = source
        this.gate = gate
        this.now = now
        this.poke = poke
        this.toast = toast
        this.log = log
    }
}

@Composable
fun rememberHomeState(
    entries: List<HomeEntry>,
    sub: (HomeEntry) -> String,
    scale: Scale,
    source: QpSource?,
    quickplay: Boolean,
    now: () -> Long,
    poke: () -> Unit,
    toast: Toast,
    covers: Covers,
    measurer: TextMeasurer,
    fonts: FontFamily.Resolver,
    density: Density,
    log: (String) -> Unit,
): HomeState {
    require(entries.isNotEmpty() && entries.distinctBy { it.word }.size == entries.size) { "home lists at least one entry, each once" }
    require(entries[0].entryRing == null) { "the first home entry has the play ring" }
    val applied = remember { mutableStateOf(entries) }
    val list = if (sameWords(entries, applied.value)) entries else applied.value
    val words = remember(list) { list.map { it.word } }
    val qp = remember(source) { QuickplayState(Kit.host.art).also { it.waiting = source != null } }
    val ink = remember(list, sub, scale, density, fonts) { homeInk(measurer, fonts, scale, density, list, sub) }
    val geo = remember(scale, list.size) { HomeGeo(scale, list.size) }
    val menu = rememberHomeMenu(words, now)
    val homeTouch = rememberListTouch(Kind.List, scale, edge = Edge.Lead)
    val qpSet = remember(qp.data) { qpTiles(qp.data) }
    val qpWords = remember(scale, density, fonts, qp.status) { qpInk(measurer, fonts, scale, density, qp.status) }
    val qpLayout = remember(qpSet, scale, qpWords) { QpLayout(scale, qpSet, qpWords.hint.size) }
    val qpBox = remember(qpLayout, density, fonts, covers) { qpBoxes(measurer, fonts, qpLayout, density, covers) }
    val qpTouch = rememberListTouch(Kind.Quickplay, scale, qp::forget)
    val state = remember { HomeState(list, scale, ink, geo, menu, homeTouch, qp, qpWords, qpLayout, qpBox, qpTouch, source, quickplay, now, poke, toast, log) }
    state.update(list, scale, ink, geo, menu, homeTouch, qp, qpWords, qpLayout, qpBox, qpTouch, source, quickplay, now, poke, toast, log)
    val firstMenu = remember { menu }
    LaunchedEffect(menu) {
        withFrameMillis {
            if (menu === firstMenu) {
                menu.enter(it)
            } else {
                menu.into(menu.off(homeTouch.state.firstVisibleItemScrollOffset, geo), geo)
                if (state.homeTurn) homeLandAim(menu, homeTouch, geo)
            }
        }
        poke()
    }
    LaunchedEffect(entries) {
        if (sameWords(entries, applied.value)) {
            applied.value = entries
            return@LaunchedEffect
        }
        var done = false
        while (!done) {
            snapshotFlow { state.homeTurn }.first { !it }
            withFrameMillis {
                if (!state.homeTurn && !state.menu.entering(it)) {
                    applied.value = entries
                    done = true
                }
            }
        }
    }
    LaunchedEffect(quickplay) { if (!quickplay) state.gateOff() }
    LaunchedEffect(source) {
        val src = source ?: return@LaunchedEffect
        qp.waiting = qp.data.generation == 0L
        var out = false
        combine(src.ready, snapshotFlow { qp.status.isNotEmpty() }) { ready, card -> ready to card }.collect { (ready, card) ->
            val was = out
            out = card
            when {
                card -> qp.waiting = false
                !ready -> qp.waiting = true
                was -> qp.waiting = qp.data.generation == 0L
                else -> return@collect
            }
            poke()
        }
    }
    LaunchedEffect(source, scale, qpWords, qpTouch, quickplay) {
        val src = source ?: return@LaunchedEffect
        if (!quickplay) return@LaunchedEffect
        qpLoads(src, qp, qpTouch, Tok.quickplay_tiles.toInt(), { state.log(it) }) { d ->
            if (d.generation != qp.data.generation) qp.reload()
            qpTouch.halt()
            val next = QpLayout(scale, qpTiles(d), qpWords.hint.size)
            val was = if (d.historyOn != qp.data.historyOn && d.generation == qp.data.generation) qpTiles(qp.data).tiles else emptyList()
            qp.build(next, qpPos(qpTouch, qp, next), was)?.let {
                qp.ask(it, next.pxOf(it))
                qpTouch.state.requestScrollToItem(0, next.pxOf(it))
            }
            poke()
        }
    }
    LaunchedEffect(source, qpLayout, qpTouch, quickplay) {
        val src = source ?: return@LaunchedEffect
        if (!quickplay) return@LaunchedEffect qp.keepArt(emptySet())
        qp.keep(qpLayout)
        val b = px(Tok.focus_border, qpLayout.s.stdPpu)
        val refusals = HashSet<ArtKey.Cover>()
        var seen = src.artRevision.value
        snapshotFlow {
            var first = -1
            var last = -1
            if (!qp.waiting) {
                val window = qp.pan.front && qp.pan.still
                val top = if (window) 0 else qpLayout.bandTop
                val bottom = if (window) qpLayout.s.heightPx else qpLayout.bandBottom(0f)
                val off = qpOff(qpTouch, qp, qpLayout)
                val v = qpLayout.viewPx(off)
                for (i in 0 until qpLayout.count) {
                    val y0 = qpLayout.pxOf(qpLayout.tileTop(i)) + v
                    if (y0 >= bottom) break
                    if (y0 + qpLayout.pxOf(qpLayout.tileSide(i)) + b <= top) continue
                    if (first < 0) first = i
                    last = i
                }
            }
            if (first < 0) IntRange.EMPTY else first..last
        }.collectLatest { drawn ->
            val keys = drawn.mapNotNullTo(HashSet()) { i -> qpLayout.tiles[i].item.art?.let { ArtKey.Cover(it, qpLayout.rect(i, 0L).w) } }
            artWalk(src.artRevision) {
                snapshotFlow { state.qpDrawn }.first { it }
                val rev = src.artRevision.value
                val moved = rev != seen
                if (moved) {
                    refusals.clear()
                    seen = rev
                }
                val was = qp.revision
                qp.keepArt(keys)
                if (qp.revision != was) poke()
                for (i in drawn) {
                    val item = qpLayout.tiles[i].item
                    val ref = item.art ?: continue
                    val side = qpLayout.rect(i, 0L).w
                    if (qp.boxed(ref, side)) {
                        if (!moved) continue
                    } else if (qp.tried(ref, side)) {
                        continue
                    }
                    val key = ArtKey.Cover(ref, side)
                    if (key in refusals) continue
                    val got = quiet { withContext(Dispatchers.IO) { listOfNotNull(Kit.host.art.cover(ref, side) { if (item.kind == QpKind.App) src.appArt(item, side) else (ref as? ArtRef)?.let { src.art(it, side) } }) } }
                    if (got == null) {
                        refusals += key
                        continue
                    }
                    qp.putArt(ref, side, got.firstOrNull())
                    poke()
                }
                true
            }
        }
    }
    LaunchedEffect(qp, qpTouch, qpLayout) {
        snapshotFlow { qpTouch.state.firstVisibleItemScrollOffset to qpTouch.moving }.collect { (off, _) ->
            if (qpTouch.moving || qpTouch.scroll.dragging) qp.focus = qpLayout.clamp(qp.focus, qpLayout.ofPx(off.toFloat()))
            poke()
        }
    }
    LaunchedEffect(homeTouch, geo, menu) {
        snapshotFlow { homeTouch.state.firstVisibleItemScrollOffset }.collect {
            menu.moved(it)
            if (homeTouch.moving || homeTouch.scroll.dragging) {
                menu.afterScroll(geo.offU(it), geo, now())
                poke()
            }
        }
    }
    return state
}

@Composable
fun HomeBack(state: HomeState, stack: PageStack<*>) {
    Kit.host.Back(state.front && !stack.canBack) {
        stack.backed()
        state.back()
    }
}

@Composable
fun <S : Any> HomeLayer(
    state: HomeState,
    host: MusicHost<S>,
    models: MusicModels,
    music: MusicSource?,
    page: Scale,
    a: Arbiter,
    onEntry: (HomeEntry) -> Unit,
    onRing: () -> Unit = { host.playOpen(npOpenForm(true, false)) { shuffleLibrary(it) } },
    onEntryRing: (HomeEntry) -> Unit = {},
) {
    val scope = host.scope
    val stack = host.stack
    HomeBack(state, stack)
    val atHome = stack.top == null
    val rest = stack.phase == Phase.Rest
    val over = stack.overlay
    val shown = state.shown(atHome, rest, over?.kind)
    val ringLit = host.feed != null
    val scale = state.scale
    val ink = state.inks
    val menu = state.menu
    val geo = state.geo
    val qp = state.qp
    val qpLayout = state.qpLayout
    val qpWords = state.qpWords
    val qpBox = state.qpBox
    val qpTouch = state.qpTouch
    val homeTouch = state.homeTouch
    val source = state.source
    val now = state.now
    val poke = state.poke
    val pan = qp.pan
    val landscape = state.landscape
    val homeLive = atHome && rest && (landscape || !pan.front)
    val frontLive = atHome && rest && (if (landscape) state.gate else pan.front)
    SideEffect { state.qpDrawn = atHome && ((landscape && state.gate) || shown.peek || shown.pan || pan.front) }
    DisposableEffect(state) { onDispose { state.qpDrawn = false } }
    LaunchedEffect(stack.turn) { if (stack.turn == null) state.landed() }
    LaunchedEffect(state, host, qpTouch) {
        snapshotFlow { Triple(stack.top != null || stack.overlay != null || host.saverShown || !state.gate, qpTouch.moving && !qpTouch.dragging, state.qp.aims) }.collect { (stop, gliding) ->
            if (!stop) return@collect
            state.qp.stopAim()
            if (gliding && !qpTouch.scroll.returning) qpTouch.halt()
        }
    }
    Screens.host.OnPause(qpTouch) {
        state.qp.stopAim()
        if (!qpTouch.scroll.returning) qpTouch.halt()
    }
    LaunchedEffect(music, qp) {
        val lib = music?.library
        if (lib == null) {
            qp.status = ""
            return@LaunchedEffect
        }
        lib.state.collect { qp.status = statusWord(it.card, it.down) }
    }
    fun qpHold(tile: QpTile): Boolean {
        if (tile.section == QP_PLAYING) return false
        val q = tile.item
        if (q.kind == QpKind.App) {
            val src = source ?: return false
            if (stack.phase != Phase.Rest || stack.overlay != null) return false
            return host.openMenu(MenuForm.Sheet, q.title, listOf(UNPIN), false, -1, 0, false, {
                scope.launch(FailFast) { if (src.unpin(q)) state.toast.show(now(), UNPIN_TOAST, "", typed = true) }
                true
            }, mixedTitle = true) != null
        }
        val s = music ?: return false
        if (!s.quickplay.available.value) return false
        val g = s.library.generation.value
        val listing = when (q.kind) {
            QpKind.Album -> Listing.AlbumTracks(q.id)
            QpKind.Artist -> Listing.ArtistTracks(q.id)
            else -> null
        }
        val track = if (q.kind == QpKind.Song) q.id else null
        return host.openMusic(SheetTarget(SheetKind.Tile, q.title, listing, g, track = track, pin = q.kind.api(), id = q.id, pinned = qp.data.pins.any { it.kind == q.kind && it.id == q.id }, from = SheetFrom.Tile))
    }
    val log: (String) -> Unit = { state.log(it) }
    fun veto(k: QpAsk? = state.asked) {
        if (k == null) return
        if (state.asked === k) state.asked = null
        models.np.warm = null
        scope.launch(FailFast) { k.request.await()?.let { r -> acted(log, "quickplay veto", ENQUEUE) { k.source.veto(r.id) } } }
    }
    suspend fun warm(k: QpAsk) {
        val r = k.request.await() ?: return
        val m = music ?: return
        val np = models.np
        val side = np.artSide
        if (state.asked !== k || side <= 0 || !qp.press.framed(state.qpLayout.tiles.indexOf(k.tile), now())) return
        val (ref, generation) = quiet { m.viewed { v -> v.artRef(r.track)?.let { it to v.generation } } } ?: return
        if (np.shown.track == r.track && np.artFor == r.track && np.artRef == ref && np.art != null) return
        if (npReady.ready(ref, side, NpScope(m.library, generation, m.library.artRevision.value)) != null) return
        var pic = 0L
        val revision = m.library.artRevision.value
        val (b, read) = quiet { withContext(Dispatchers.IO) { m.viewed { v -> largeArt(side, { pic = it }) { v.art(ref, side) }?.let { it to NpScope(m.library, v.generation, revision) } } } } ?: return
        if (state.asked === k) np.warm = NpWarm(r.track, ref, side, b, pic, read)
    }
    fun ask(t: QpTile) {
        val prev = state.asked?.request
        veto()
        val q = source ?: return
        if (t.item.kind == QpKind.App || qpResumes(t, music?.player?.state?.value?.track, models.np.variant)) return
        val k = QpAsk(t, q, scope.async(FailFast) {
            prev?.join()
            acted(log, "quickplay request", ENQUEUE) { q.request(t.item) }
        })
        state.asked = k
        scope.launch(FailFast) { warm(k) }
    }
    if (shown.peek) {
        val peek = rememberLook(qpLayout, qpBox, covered = false) { qpAlpha(0f, menu.peek(state.frame), qpLayout.lay) to qp.look(qpLayout, state.frame) }
        Canvas(Modifier.pxSize(page.widthPx, page.heightPx)) {
            val (aq, look) = peek.value
            qpPanel(qpLayout, qpWords, qp, qpBox, 0f, aq, false, look, qpOff(qpTouch, qp, qpLayout))
        }
    }
    HomeLayer(
        ink, menu, geo, a, homeTouch, { state.frame }, now, ringLit, live = homeLive, visible = shown.home, poke = poke,
        onRing = onRing,
        onSelect = onEntry,
        onDown = { if (landscape) state.focus(false) },
        overlaid = ink.rings.isNotEmpty() && over != null,
        onEntryRing = { e -> state.ink.keys.firstOrNull { it.word == e.word }?.takeIf { it.entryRing != null }?.let(onEntryRing) },
    )
    if (homeLive && !landscape) Box(Modifier.pxAt(peekHit(scale)).tapTarget(a, Tap(onPress = {}, onCancel = {}, onTap = { state.show(true) }), PEEK, rank = if (ink.rings.isEmpty()) 0 else PEEK_UNDER, name = { HOME_PEEK }))
    if (shown.pan) {
        Canvas(Modifier.pxSize(page.widthPx, page.heightPx)) {
            panFrame(ink, menu, geo, pan, state.frame, ringLit, state.off(), qpLayout, qpWords, qp, qpBox, qpOff(qpTouch, qp, qpLayout))
        }
    }
    if (atHome && (pan.front || frontLive)) DisposableEffect(state) { onDispose { veto() } }
    val play: (QpTile) -> Unit = { t ->
        val k = state.asked?.takeIf { it.tile === t }
        if (k == null) veto()
        state.asked = null
        val q = source
        if (t.item.kind == QpKind.App) {
            scope.launch(FailFast) {
                if (q?.play(t.item) != true) {
                    qp.press.untap(now())
                    poke()
                }
            }
        } else if (!qpResumes(t, music?.player?.state?.value?.track, models.np.variant)) {
            val untap = {
                qp.press.untap(now())
                models.np.warm = null
                poke()
            }
            val asked = q != null && host.playOpen(npOpenForm(true, true), refused = untap) {
                val r = k?.request?.await()
                if (k == null || r == null) {
                    q.play(t.item)
                } else if (k.source.commit(r.id)) {
                    true
                } else {
                    log("quickplay: nothing to play")
                    untap()
                    false
                }
            }
            if (!asked) {
                untap()
                if (k != null) veto(k)
            }
        } else {
            if (k != null) veto(k)
            host.openNp(npOpenForm(true, true)) { source?.resume() }
        }
    }
    SideEffect {
        state.onEntry = onEntry
        state.onRing = { host.keyOpen(onRing) }
        state.onTile = { t -> host.keyOpen { play(t) } }
        state.onTileHold = ::qpHold
        state.onPan = stack::began
        host.home = state
    }
    DisposableEffect(state, host) { onDispose { if (host.home === state) host.home = null } }
    QuickplayFront(
        qpLayout, qpWords, qp, qpBox, a, qpTouch, { state.frame }, now, live = frontLive, visible = shown.front, poke = poke,
        onPlay = play,
        onBack = { state.show(false) },
        hideFocus = stack.hideFocus,
        snap = stack.snap,
        onHold = ::qpHold,
        frozen = shown.frontFrozen,
        onPress = {
            if (landscape) state.focus(true)
            ask(it)
        },
        onVeto = { veto() },
    )
}
