package net.seilent.funekit.kit.touch

import androidx.compose.animation.SplineBasedFloatDecayAnimationSpec
import androidx.compose.animation.core.FloatDecayAnimationSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import net.seilent.funekit.Scale
import net.seilent.funekit.core.roundHalfUp
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.motion.motionSeq
import net.seilent.funekit.kit.stack.onMain
import net.seilent.funekit.px
import kotlin.math.max
import kotlin.math.min

class Tap(
    val onPress: () -> Unit,
    val onCancel: () -> Unit,
    val onTap: () -> Unit,
    val onLong: (() -> Boolean)? = null,
    val solo: Boolean = false,
    val onAt: ((Offset) -> Unit)? = null,
    val onCut: (() -> Unit)? = null,
)

class ListAim(val to: Int)

class TapSlot {
    var tap: Tap? = null
}

class ListTouch(
    val kind: Kind,
    val state: LazyListState,
    scale: Scale,
    private val scope: CoroutineScope,
    internal val rows: RowTrack? = null,
    internal val pitch: Int = rows?.pitch ?: 0,
    coast: FloatDecayAnimationSpec? = null,
    edge: Edge = Edge.Follow,
    val fling: Fling = Fling.Board,
) {
    private val track: Track = rows?.let { r ->
        object : Track {
            override val canMove: Boolean get() = r.canMove
            override val max: Int get() = r.max

            override fun by(delta: Float): Float {
                val f = r.drawFirst
                val used = r.by(delta)
                if (r.drawFirst != f) cross(r)
                return used
            }

            override fun atEnd(forward: Boolean): Boolean = r.atEnd(forward)
        }
    } ?: object : Track {
        override val canMove: Boolean get() = state.canScrollForward || state.canScrollBackward

        override fun by(delta: Float): Float = state.dispatchRawDelta(delta)

        override fun atEnd(forward: Boolean): Boolean = if (forward) !state.canScrollForward else !state.canScrollBackward
    }
    val scroll = Scroll(kind, scale.touchPpu, scale.stdPpu, scale.ppu, track, coast, edge, fling)
    var over by mutableFloatStateOf(0f)
        private set
    var moving by mutableStateOf(false)
        private set
    var dragging by mutableStateOf(false)
        private set
    var pressed by mutableStateOf(false)
        internal set
    var onScroll: (Long) -> Unit = {}
    var band: () -> Int = { 0 }
    var downGrabs: (Float) -> Boolean = { true }
    var box: LayoutCoordinates? = null
        internal set
    var rowTap: (Int) -> Tap? = { null }
        internal set
    var rowName: (Int) -> String? = { null }
        internal set
    var rowParts: (Int) -> List<Part> = { emptyList() }
        internal set
    private var lift: ((Long) -> Unit)? = null
    private var clock: Job? = null
    private var stopped = false
    private var parked = false
    internal var aiming = false
    var aim by mutableStateOf<ListAim?>(null)
    val going: Boolean get() = moving || dragging || aim != null

    val px: Int get() = checkNotNull(rows).q
    val first: Int get() = checkNotNull(rows).first
    val sub: Int get() = checkNotNull(rows).sub
    val above: Int get() = rows?.above ?: 0
    val drawSub: Int get() = checkNotNull(rows).drawSub

    fun topOf(r: Int): Int = checkNotNull(rows).topOf(r)

    fun rowHeight(i: Int): Int = topOf(i + 1) - topOf(i)

    fun toRow(i: Int) {
        stand()
        val r = checkNotNull(rows)
        r.toRow(i)
        state.requestScrollToItem(r.drawFirst)
    }

    fun toPx(px: Int) {
        stand()
        val r = checkNotNull(rows)
        r.at(px)
        state.requestScrollToItem(r.drawFirst)
    }

    internal fun landAim() {
        val to = aim ?: return
        aim = null
        landAt(to.to)
    }

    internal fun landAt(px: Int) {
        scroll.halt()
        toPx(px)
        sync()
    }

    private fun stand() {
        if (!scroll.returning && !parked) return
        parked = false
        scroll.halt()
        sync()
    }

    fun count(n: Int, anchor: Int) {
        val r = checkNotNull(rows)
        r.count(n, anchor)
        state.requestScrollToItem(r.drawFirst)
    }

    private fun cross(r: RowTrack) {
        val d = (r.topOf(r.drawFirst) - (r.topOf(state.firstVisibleItemIndex) + state.firstVisibleItemScrollOffset)).toFloat()
        if (state.dispatchRawDelta(d) != d) state.requestScrollToItem(r.drawFirst)
    }

    internal fun sync() {
        over = scroll.over
        if (!stopped) rows?.out = roundHalfUp(over)
        moving = scroll.moving || lift != null
        dragging = scroll.dragging
        if (moving && !stopped && clock?.isActive != true) clock = scope.launch { while (moving) withFrameMillis { frame(it) } }
    }

    internal fun grab(at: Long): Boolean {
        val v = lift
        lift = null
        v?.invoke(at)
        val caught = kind == Kind.Grid && (scroll.moving || aiming)
        aiming = false
        parked = false
        val fast = scroll.grab(at)
        sync()
        return fast || caught
    }

    fun land() {
        if (parked || !scroll.returning && (scroll.over == 0f || scroll.dragging)) return
        scroll.halt()
        sync()
    }

    fun halt() {
        if (lift == null && !scroll.moving) return
        lift = null
        scroll.halt()
        sync()
    }

    fun freeze() {
        if (lift == null && !scroll.moving) return
        lift = null
        scroll.freeze()
        sync()
    }

    fun glide(to: Float, end: Int): Float {
        if (scroll.over == 0f) return to
        val q = to.coerceIn(0f, end.toFloat())
        parked = false
        scroll.hold(to - q)
        sync()
        return q
    }

    fun loose() {
        scroll.loose()
        sync()
    }

    fun park() {
        if (parked) return
        if (!scroll.returning) return cancel()
        cuts++
        lift = null
        scroll.freeze()
        parked = true
        sync()
    }

    fun unpark(shown: Boolean) {
        if (!parked) return
        parked = false
        if (shown) loose() else land()
    }

    internal fun fit() {
        if (scroll.over == 0f) return
        scroll.fit()
        sync()
    }

    var cuts = 0
        private set

    fun cancel() {
        cuts++
        lift = null
        parked = false
        scroll.halt()
        sync()
    }

    fun endDrag() {
        cuts++
        scroll.endDrag()
        sync()
    }

    fun stop() {
        stopped = true
        clock?.cancel()
        clock = null
        rows?.out = 0
    }

    internal fun release(fingerV: Float) {
        lift = { scroll.release(it, fingerV) }
        sync()
    }

    internal fun release(vel: Velocity) {
        lift = { scroll.release(it, vel) }
        sync()
    }

    internal fun frame(now: Long) {
        val v = lift
        if (v != null) {
            lift = null
            v(now)
        } else {
            val fl = scroll.flinging
            scroll.step(now)
            if (fl) onScroll(now)
        }
        sync()
    }
}

fun listRowId(list: String, i: Int): String = "$list/row/$i"

@Composable
fun rememberCoast(kind: Kind, scale: Scale): FloatDecayAnimationSpec? {
    val density = LocalDensity.current
    return remember(kind, scale.coast, density) { if (kind == Kind.List && scale.coast) SplineBasedFloatDecayAnimationSpec(density) else null }
}

@Composable
fun rememberPlatformFling(): Fling.Platform {
    val density = LocalDensity.current
    val cap = LocalViewConfiguration.current.maximumFlingVelocity
    return remember(density, cap) { Fling.Platform(SplineBasedFloatDecayAnimationSpec(density), cap) }
}

@Composable
fun rememberListTouch(kind: Kind, scale: Scale, onRescale: () -> Unit = {}, rows: RowSpec? = null, edge: Edge = Edge.Follow, fling: Fling = Fling.Board): ListTouch {
    if (rows != null) return rememberRowTouch(kind, scale, onRescale, rows, edge, fling)
    val ppu by rememberUpdatedState(scale.ppu)
    val state = rememberSaveable(saver = listSaver(
        save = { listOf(it.firstVisibleItemIndex.toFloat(), it.firstVisibleItemScrollOffset / ppu) },
        restore = { LazyListState(it[0].toInt(), px(it[1], ppu)) },
    )) { LazyListState() }
    val last = remember { floatArrayOf(scale.ppu) }
    SideEffect {
        if (last[0] != scale.ppu) {
            state.requestScrollToItem(state.firstVisibleItemIndex, px(state.firstVisibleItemScrollOffset / last[0], scale.ppu))
            last[0] = scale.ppu
            onRescale()
        }
    }
    val scope = rememberCoroutineScope()
    val coast = rememberCoast(kind, scale)
    val touch = remember(kind, state, scale.touchPpu, scale.stdPpu, scale.ppu, coast, edge, fling) { ListTouch(kind, state, scale, scope, coast = coast, edge = edge, fling = fling) }
    DisposableEffect(touch) { onDispose { touch.stop() } }
    return touch
}

@Composable
private fun rememberRowTouch(kind: Kind, scale: Scale, onRescale: () -> Unit, rows: RowSpec, edge: Edge, fling: Fling): ListTouch {
    val ppu by rememberUpdatedState(scale.ppu)
    val spec by rememberUpdatedState(rows)
    val track = rememberSaveable(saver = listSaver(
        save = { it.save(ppu) },
        restore = { RowTrack.restore(it, spec, ppu) },
    )) { RowTrack(rows.pitch, rows.view, 0, rows.above, rows.pitch64, rows.ppu64, rows.whole, rows.collapse, rows.top64) }
    val state = remember(track) { LazyListState(track.drawFirst, 0) }
    val last = remember { floatArrayOf(scale.ppu) }
    SideEffect {
        val f = track.drawFirst
        if (last[0] != scale.ppu) {
            track.rescale(last[0], scale.ppu, rows)
            last[0] = scale.ppu
            onRescale()
        }
        track.resize(rows)
        if (track.drawFirst != f) state.requestScrollToItem(track.drawFirst)
    }
    val scope = rememberCoroutineScope()
    val coast = rememberCoast(kind, scale)
    val touch = remember(kind, state, scale.touchPpu, scale.stdPpu, scale.ppu, coast, edge, fling) { ListTouch(kind, state, scale, scope, track, rows.pitch, coast, edge, fling) }
    DisposableEffect(touch) { onDispose { touch.stop() } }
    return touch
}

class Arbiter(val scale: Scale) {
    val slop = Slop(px(Tok.touchSlop, scale.touchPpu).toFloat(), px(Tok.gesture_swipe, scale.touchPpu).toFloat())
    val gesture = Gesture(slop)
    private var root: LayoutCoordinates? = null
    private class Spot(val c: LayoutCoordinates, val layer: Int, val name: () -> String, val up: Int = 0, val cut: ListTouch? = null, val view: Int = 0, val rank: Int = 0, val part: ((Offset) -> String?)? = null)

    internal class Pick(val tap: Tap?, val key: Any, val row: Int, private val layer: Int, private val rank: Int, private val name: () -> String, private val part: () -> String?) {
        fun hit(): Hit = Hit(name(), row, part(), layer, rank)
    }

    var watch: TouchWatch? = null

    val rootOnScreen: Offset? get() = root?.takeIf { it.isAttached }?.positionOnScreen()

    private val lists = LinkedHashMap<ListTouch, Spot>()
    private val taps = LinkedHashMap<TapSlot, Spot>()
    private val blocks = LinkedHashMap<Any, Int>()

    val modal: Int get() = blocks.values.maxOrNull() ?: 0

    val listsIdle: Boolean get() = lists.keys.none { it.going }

    var downAt = 0L
        internal set
    internal var upAt = 0L

    internal class Live {
        var tap: Tap? = null
        var faded: Tap? = null
        var list: ListTouch? = null
        var pan: Pan? = null
        var inside = false
        var modal = 0
        var seq = 0
        var ends = false
        var liftAt: Long? = null
    }

    internal var live: Live? = null

    val finger: Boolean get() = live != null

    internal var cancels = 0
        private set

    fun cancel() {
        onMain("Arbiter.cancel")
        live?.let { end(it) }
    }

    fun take() {
        onMain("Arbiter.take")
        live?.let {
            it.ends = true
            end(it)
        }
    }

    fun lift(at: Long) {
        onMain("Arbiter.lift")
        live?.liftAt = at
    }

    internal fun cancel(layer: Int, seq: Int) {
        val g = live ?: return
        if (g.seq < seq && g.modal >= layer) end(g)
    }

    private fun end(g: Live) {
        cancels++
        if (!g.inside) cut(g)
    }

    internal fun cut(g: Live) {
        val t = g.tap
        val f = g.faded
        val l = g.list
        val p = g.pan
        g.tap = null
        g.faded = null
        g.list = null
        g.pan = null
        t?.let { (it.onCut ?: it.onCancel)() }
        f?.onCut?.invoke()
        if (g.ends) l?.endDrag() else l?.cancel()
        p?.cancel()
    }

    internal fun root(c: LayoutCoordinates) {
        root = c
    }

    internal fun place(t: ListTouch, c: LayoutCoordinates, layer: Int, name: () -> String) {
        lists[t] = Spot(c, layer, name)
    }

    internal fun place(s: TapSlot, c: LayoutCoordinates, layer: Int, up: Int, cut: ListTouch?, view: Int, rank: Int, name: () -> String, part: ((Offset) -> String?)?) {
        taps[s] = Spot(c, layer, name, up, cut, view, rank, part)
    }

    internal fun block(key: Any, layer: Int) {
        blocks[key] = layer
    }

    internal fun drop(t: ListTouch) {
        lists.remove(t)
    }

    internal fun drop(s: TapSlot) {
        taps.remove(s)
    }

    internal fun unblock(key: Any) {
        blocks.remove(key)
    }

    private fun hits(spot: Spot, o: Offset, up: Int = 0): Boolean {
        val r = root ?: return false
        if (spot.layer < modal || !r.isAttached || !spot.c.isAttached) return false
        val b = r.localBoundingBoxOf(spot.c)
        return b.copy(top = b.top - up).contains(o)
    }

    private fun hits(t: ListTouch, spot: Spot, o: Offset): Boolean {
        if (!hits(spot, o)) return false
        val rows = t.rows
        if (rows == null || !rows.collapse) return true
        val y = o.y - (root ?: return false).localPositionOf(spot.c, Offset.Zero).y
        return y >= rows.above - rows.lift - t.band()
    }

    internal fun listAt(o: Offset): ListTouch? {
        val hit = lists.entries.filter { hits(it.key, it.value, o) }
        val top = hit.maxOfOrNull { it.value.layer } ?: return null
        return hit.last { it.value.layer == top }.key
    }

    internal fun grabs(t: ListTouch, o: Offset): Boolean {
        val r = root ?: return false
        val spot = lists[t] ?: return false
        return t.downGrabs(o.x - r.localPositionOf(spot.c, Offset.Zero).x)
    }

    fun listName(o: Offset): String? = listAt(o)?.let { lists[it]?.name?.invoke() }

    class ListRead(val name: String, val row: Int, val sub: Int, val over: Float, val returning: Boolean)

    fun listRead(o: Offset): ListRead? {
        val t = listAt(o)?.takeIf { pick(o)?.tap?.solo != true && grabs(it, o) } ?: return null
        val name = lists[t]?.name?.invoke() ?: return null
        val row = t.rows?.first ?: t.state.firstVisibleItemIndex
        val sub = t.rows?.sub ?: t.state.firstVisibleItemScrollOffset
        return ListRead(name, row, sub, t.over, t.scroll.returning)
    }

    fun resolve(o: Offset): Hit? = pick(o)?.hit()

    internal fun pick(o: Offset): Pick? {
        var best: Spot? = null
        var key: Any? = null
        var tap: Tap? = null
        var list: ListTouch? = null
        var row = -1
        for ((s, spot) in taps) {
            if (hits(spot, o, spot.up) && inView(spot, o) && wins(spot, best)) {
                best = spot
                key = s
                tap = s.tap
            }
        }
        for ((t, spot) in lists) {
            if (!hits(t, spot, o)) continue
            val i = rowAt(t, spot, o)
            val rt = if (i >= 0) t.rowTap(i) else null
            if (rt != null && wins(spot, best)) {
                best = spot
                key = t
                tap = rt
                list = t
                row = i
            }
        }
        val b = best ?: return null
        val k = key ?: return null
        val l = list ?: return Pick(tap, k, -1, b.layer, b.rank, b.name) { b.part?.invoke(o) }
        val i = row
        return Pick(tap, k, i, b.layer, b.rank, { rowId(l, b, i) }) { rowPart(l, b, i, o) }
    }

    fun targets(): List<Target> {
        val r = root?.takeIf { it.isAttached } ?: return emptyList()
        val out = ArrayList<Target>()
        for ((s, spot) in taps) {
            val box = tapBox(r, spot) ?: continue
            out += Target(spot.name(), Target.TAP, spot.layer, spot.rank, box, pick(box.center)?.let { it.key === s && it.row < 0 } == true)
        }
        for ((t, spot) in lists) {
            val box = listBox(r, t, spot) ?: continue
            out += Target(spot.name(), Target.LIST, spot.layer, spot.rank, box, listAt(box.center) === t)
            val rows = t.rows ?: continue
            val lead = if (rows.collapse) rows.above else 0
            val y0 = r.localPositionOf(spot.c, Offset.Zero).y - t.over + lead
            val span = box.intersect(Rect(box.left, y0 - rows.lift, box.right, y0 + rows.view))
            for (i in max(0, rows.tapRow(-rows.lift.toFloat()))..min(rows.count - 1, rows.tapRow(rows.view - 1f))) {
                val at = rowOrigin(t, spot, i) ?: continue
                val e = span.intersect(Rect(box.left, at.y, box.right, at.y + t.rowHeight(i)))
                if (e.isEmpty) continue
                val id = rowId(t, spot, i)
                out += Target(id, Target.ROW, spot.layer, spot.rank, e, pick(e.center)?.let { it.key === t && it.row == i } == true)
                for (p in t.rowParts(i)) {
                    val pe = e.intersect(p.rect.translate(at))
                    if (pe.isEmpty) continue
                    val c = pe.center
                    out += Target("$id/${p.name}", Target.PART, spot.layer, spot.rank, pe, pick(c)?.let { it.key === t && it.row == i } == true && rowPart(t, spot, i, c) == p.name)
                }
            }
        }
        return out
    }

    private fun wins(s: Spot, over: Spot?): Boolean = over == null || s.layer > over.layer || s.layer == over.layer && s.rank >= over.rank

    private fun inView(spot: Spot, o: Offset): Boolean {
        val t = spot.cut ?: return true
        val r = root ?: return false
        val box = t.box ?: return false
        if (!box.isAttached) return false
        return o.y - r.localPositionOf(box, Offset.Zero).y < spot.view
    }

    private fun rowAt(t: ListTouch, spot: Spot, o: Offset): Int {
        val r = t.rows ?: return -1
        val lead = if (r.collapse) r.above else 0
        val y = o.y - (root ?: return -1).localPositionOf(spot.c, Offset.Zero).y + t.over - lead
        if (y < -r.lift || y >= r.view) return -1
        val i = r.tapRow(y)
        return if (i in 0 until r.count) i else -1
    }

    private fun rowOrigin(t: ListTouch, spot: Spot, i: Int): Offset? {
        val r = t.rows ?: return null
        val at = (root ?: return null).localPositionOf(spot.c, Offset.Zero)
        val lead = if (r.collapse) r.above else 0
        return Offset(at.x, at.y - t.over + lead - r.q + r.topOf(i))
    }

    private fun rowId(t: ListTouch, spot: Spot, i: Int): String = t.rowName(i) ?: listRowId(spot.name(), i)

    private fun rowPart(t: ListTouch, spot: Spot, i: Int, o: Offset): String? {
        val at = rowOrigin(t, spot, i) ?: return null
        val p = o - at
        return t.rowParts(i).firstOrNull { it.rect.contains(p) }?.name
    }

    private fun tapBox(r: LayoutCoordinates, spot: Spot): Rect? {
        if (!spot.c.isAttached) return null
        val b = r.localBoundingBoxOf(spot.c)
        val box = b.copy(top = b.top - spot.up)
        val t = spot.cut ?: return box
        val c = t.box?.takeIf { it.isAttached } ?: return null
        return box.copy(bottom = min(box.bottom, r.localPositionOf(c, Offset.Zero).y + spot.view))
    }

    private fun listBox(r: LayoutCoordinates, t: ListTouch, spot: Spot): Rect? {
        if (!spot.c.isAttached) return null
        val b = r.localBoundingBoxOf(spot.c)
        val rows = t.rows
        if (rows == null || !rows.collapse) return b
        return b.copy(top = max(b.top, r.localPositionOf(spot.c, Offset.Zero).y + rows.above - rows.lift - t.band()))
    }

    fun edgeAt(x: Float, width: Int): Gesture.Edge = when {
        x < leftBand() -> Gesture.Edge.Left
        x >= width - rightBand() -> Gesture.Edge.Right
        else -> Gesture.Edge.None
    }

    private fun leftBand(): Int = px(Tok.gesture_edge, scale.touchPpu)

    private fun rightBand(): Int = px(Tok.gesture_edgeRight, scale.touchPpu)

    internal fun bottomBand(): Int = px(Tok.gesture_bottom, scale.touchPpu)

    var swipes: Swipes? = null
        internal set

    val rootSize: IntSize? get() = root?.takeIf { it.isAttached }?.size

    class EdgeBands(val edges: Boolean, val bottom: Boolean, val left: Rect, val right: Rect, val floor: Rect)

    fun bands(): EdgeBands? {
        val s = swipes ?: return null
        val z = rootSize ?: return null
        val w = z.width.toFloat()
        val h = z.height.toFloat()
        return EdgeBands(s.edges, s.bottom && modal == 0, Rect(0f, 0f, leftBand().toFloat(), h), Rect(w - rightBand(), 0f, w, h), Rect(0f, h - bottomBand(), w, h))
    }
}

@Composable
fun Modifier.listTarget(a: Arbiter, t: ListTouch, layer: Int = 0, name: () -> String = { "" }): Modifier {
    DisposableEffect(a, t) { onDispose { a.drop(t) } }
    return onGloballyPositioned {
        a.place(t, it, layer, name)
        t.box = it
    }
}

@Composable
fun BlockBelow(a: Arbiter, layer: Int) {
    val key = remember(a) { Any() }
    DisposableEffect(a, key, layer) {
        a.block(key, layer)
        onDispose { a.unblock(key) }
    }
}

@Composable
fun Modifier.tapTarget(a: Arbiter, tap: Tap, layer: Int = 0, up: Int = 0, rank: Int = 0, name: () -> String = { "" }, part: ((Offset) -> String?)? = null): Modifier =
    tapTarget(a, tap, layer, up, null, 0, rank, name, part)

@Composable
internal fun Modifier.tapTarget(a: Arbiter, tap: Tap, layer: Int, up: Int, cut: ListTouch?, view: Int, rank: Int = 0, name: () -> String = { "" }, part: ((Offset) -> String?)? = null): Modifier {
    val slot = remember(a) { TapSlot() }
    SideEffect { slot.tap = tap }
    DisposableEffect(a, slot) { onDispose { a.drop(slot) } }
    return onGloballyPositioned { a.place(slot, it, layer, up, cut, view, rank, name, part) }
}

interface Pan {
    fun begin(x: Float, origin: Float, down: Offset): Boolean

    fun drag(x: Float)

    fun end(s: Swipe)

    fun cancel() = end(Swipe.None)
}

class Swipes(
    val edges: Boolean,
    val bottom: Boolean,
    val turn: Boolean,
    val acts: (Swipe) -> Boolean,
    val onSwipe: (Swipe, Gesture.Edge) -> Unit,
    val pan: Pan? = null,
)

@Composable
fun Modifier.arbiter(a: Arbiter, swipes: Swipes): Modifier {
    val page by rememberUpdatedState(swipes)
    SideEffect { a.swipes = swipes }
    DisposableEffect(a) { onDispose { if (a.swipes === page) a.swipes = null } }
    return onGloballyPositioned { a.root(it) }.pointerInput(a) {
        val longMs = Tok.input_keyHoldMs.toLong()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val x0 = down.position.x
            val y0 = down.position.y
            val t0 = down.uptimeMillis
            val vel = Velocity(Tok.motion_flingWindow.toLong())
            vel.add(t0, y0)
            if (!down.isConsumed) a.listAt(down.position)?.landAim()
            val pick = a.pick(down.position)
            val hit = pick?.tap
            var list = if (hit?.solo == true) null else a.listAt(down.position)
            val tracker = if (list?.fling is Fling.Platform) VelocityTracker() else null
            tracker?.addPointerInputChange(down)
            val under = a.listAt(down.position)
            under?.pressed = true
            val cut = list?.cuts ?: 0
            val caught = list?.let { a.grabs(it, down.position) && it.grab(t0) } == true
            var tap = if (caught) null else hit
            a.downAt = t0
            tap?.onPress?.invoke()
            tap?.onAt?.invoke(down.position)
            val g = Arbiter.Live()
            g.tap = tap
            g.list = list
            g.modal = a.modal
            g.seq = motionSeq
            a.live = g
            val n = a.cancels
            var long = tap?.onLong != null
            var held = false
            var dragging = false
            var took = false
            var panned: Pan? = null
            val edge = if (page.edges) a.edgeAt(x0, size.width) else Gesture.Edge.None
            val open = a.modal == 0
            val bottom = open && page.bottom && y0 >= size.height - a.bottomBand()
            a.gesture.arm(x0, y0, edge, bottom, open && page.turn, t0)
            if (bottom) {
                list = null
                g.list = null
            }

            var faded: Tap? = null

            fun drop(cut: Boolean = false) {
                g.tap = null
                tap?.let {
                    val c = it.onCut
                    if (cut && c != null) c() else it.onCancel()
                    if (!cut) {
                        faded = it
                        g.faded = it
                    }
                }
                tap = null
                long = false
            }

            fun take(cut: Boolean = false) {
                drop(cut)
                list?.let {
                    if (dragging) it.scroll.endDrag()
                    it.sync()
                }
                list = null
                g.list = null
                dragging = false
            }

            fun swipeTake() {
                val f = faded
                faded = null
                g.faded = null
                take(true)
                f?.onCut?.invoke()
            }

            fun begin(x: Float, origin: Float): Boolean {
                val p = page.pan ?: return false
                if (panned != null || !open || a.modal != 0 || !p.begin(x, origin, down.position)) return false
                panned = p
                g.pan = p
                return true
            }

            fun cutOff() {
                if (list?.let { it.cuts != cut } != true) return
                drop(true)
                list = null
                g.list = null
                dragging = false
            }

            var gone = false

            fun stale(): Boolean {
                if (a.cancels == n) return false
                if (!gone) {
                    gone = true
                    a.cut(g)
                    tap = null
                    faded = null
                    list = null
                    dragging = false
                    panned = null
                    long = false
                    a.gesture.cancel()
                }
                return true
            }

            fun step(x: Float, y: Float, t: Long) {
                cutOff()
                if (list != null) vel.add(t, y)
                if (dragging) {
                    list?.let {
                        it.scroll.drag(y, vel.perS())
                        it.onScroll(t)
                        it.sync()
                    }
                } else if (!a.slop.tap(x0, y0, x, y)) {
                    drop()
                    val l = list
                    if (l != null) {
                        if (axisOf(x - x0, y - y0) == Axis.Horizontal) {
                            list = null
                            g.list = null
                        } else {
                            dragging = true
                            l.scroll.begin(y)
                            l.sync()
                        }
                    }
                } else {
                    tap?.onAt?.invoke(Offset(x, y))
                }
                g.inside = true
                val locked = a.gesture.move(x, y, t)
                if (locked && a.gesture.state == Gesture.State.Horizontal && !a.gesture.turned && begin(x, a.gesture.originX)) swipeTake()
                if (a.gesture.turned && !took && page.acts(a.gesture.commitAt(x, y))) {
                    took = true
                    a.gesture.keep()
                    swipeTake()
                    begin(x, a.gesture.originX)
                }
                panned?.drag(x)
                g.inside = false
            }

            var change: PointerInputChange = down
            val w = a.watch
            val seen = if (w != null) pick?.hit() else null
            var upped = false
            w?.seen(TouchPhase.Down, seen, down.position, t0, t0)
            try {
                while (true) {
                    val e = if (long) {
                        withTimeoutOrNull(longMs - (change.uptimeMillis - t0)) { awaitPointerEvent() }
                    } else {
                        awaitPointerEvent()
                    }
                    if (e == null) {
                        if (stale()) continue
                        long = false
                        g.tap = null
                        if (tap?.onLong?.invoke() == true) {
                            held = true
                            take()
                            a.gesture.cancel()
                        } else {
                            g.tap = tap
                        }
                        continue
                    }
                    val c = e.changes.firstOrNull { it.id == down.id } ?: break
                    change = c
                    if (stale()) {
                        if (!c.pressed) {
                            if (g.ends && !c.isConsumed) g.liftAt = c.uptimeMillis
                            break
                        }
                        continue
                    }
                    val x = c.position.x
                    val y = c.position.y
                    val t = c.uptimeMillis
                    if (c.isConsumed) {
                        take(true)
                        a.gesture.cancel()
                        g.pan = null
                        panned?.cancel()
                        panned = null
                        if (!c.pressed) break
                        continue
                    }
                    if (list != null) tracker?.addPointerInputChange(c)
                    for (h in c.historical) step(h.position.x, h.position.y, h.uptimeMillis)
                    if (!c.pressed) {
                        a.upAt = t
                        cutOff()
                        val bare = !c.positionChanged()
                        if (bare && !took) {
                            g.inside = true
                            val lift = a.gesture.liftCommit(x, y, t)
                            if (lift.turned && page.acts(lift.swipe)) {
                                took = true
                                a.gesture.keep()
                                swipeTake()
                                begin(lift.x, lift.origin)
                            }
                            g.inside = false
                        }
                        if (list != null) vel.add(t, y)
                        g.tap = null
                        if (dragging) {
                            if (tracker != null) list?.release(tracker.calculateVelocity().y) else list?.release(vel)
                            dragging = false
                        } else if (tap != null && !held && a.slop.tap(x0, y0, x, y)) {
                            tap?.onTap?.invoke()
                        } else {
                            tap?.onCancel?.invoke()
                        }
                        tap = null
                        val s = a.gesture.up(x, y, t, bare)
                        val p = panned
                        g.inside = true
                        if (p != null) {
                            panned = null
                            g.pan = null
                            p.drag(a.gesture.liftX)
                            p.end(if (a.modal == 0) s else Swipe.None)
                        } else if (s != Swipe.None && (if (open) a.modal == 0 else a.modal != 0 && a.gesture.backs(s)) && page.acts(s)) {
                            page.onSwipe(s, a.gesture.edge)
                        }
                        upped = true
                        w?.seen(TouchPhase.Up, seen, c.position, t0, t)
                        break
                    }
                    step(x, y, t)
                }
            } finally {
                stale()
                if (a.live === g) a.live = null
                under?.pressed = false
                drop(true)
                list?.let {
                    if (dragging) {
                        it.scroll.endDrag()
                        it.sync()
                    }
                }
                panned?.cancel()
                val lift = g.liftAt
                if (!upped) w?.seen(if (lift != null) TouchPhase.Up else TouchPhase.Cancel, seen, change.position, t0, lift ?: change.uptimeMillis)
            }
        }
    }
}

fun idWord(w: String): String = w.replace(' ', '-')
