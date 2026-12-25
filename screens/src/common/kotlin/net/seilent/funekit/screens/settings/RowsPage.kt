package net.seilent.funekit.screens.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.channels.Channel
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.FocusTrack
import net.seilent.funekit.kit.Glow
import net.seilent.funekit.kit.LitRow
import net.seilent.funekit.kit.ThumbFade
import net.seilent.funekit.kit.ThumbRect
import net.seilent.funekit.kit.motion.Curve
import net.seilent.funekit.kit.motion.Curves
import net.seilent.funekit.kit.motion.PivotMotion
import net.seilent.funekit.kit.motion.lerp
import net.seilent.funekit.kit.stack.PageKind
import net.seilent.funekit.kit.touch.ListTouch
import net.seilent.funekit.px
import net.seilent.funekit.screens.music.PageId
import net.seilent.funekit.screens.music.PivotPage
import net.seilent.funekit.screens.music.pivotSwitchEnd
import kotlin.math.max
import kotlin.math.min

private const val SPOT_FIELDS = 3

data class RowPivot<out R>(val name: String, val rows: List<R>)

internal fun <R> pivotNames(pivots: List<RowPivot<R>>): List<String> = if (pivots.singleOrNull()?.name == "") emptyList() else pivots.map { it.name }

class RowsPane {
    val focus = FocusTrack().also { it.attach() }
    var px by mutableIntStateOf(0)
    var key: String? = null
    var restoreU: Float? = null
    var reach by mutableIntStateOf(0)
    var dropping = false
    internal var rest = 0
    internal var fitAt = 0
    internal var offset: Int? = null
    internal var was = -1
}

abstract class RowsPage<R : Any>(entry: Long, page: PageId) : PivotPage(entry, page) {
    var groups: List<RowPivot<R>> by mutableStateOf(emptyList())
        private set
    var pivots: List<RowPivot<R>>
        get() = groups
        set(v) {
            if (v == groups) return
            accept(v)
            val old = groups.getOrNull(pivot)
            val new = v.firstOrNull { it.name == old?.name }
            val same = old != null && new != null && old.rows.map(::keyOf) == new.rows.map(::keyOf)
            val asked = new?.takeIf { it.rows != old?.rows }?.let { turn(it) ?: move?.let { RowTurn(null) } }
            val poses = if (asked == null || same) null else posed(clock())
            heir = asked?.focus
            val was = groups.getOrNull(pivot)?.name
            val from = groups.getOrNull(switchFrom)?.name
            val kept = groups.getOrNull(pivot)?.let { panes[it.name] }?.key?.takeIf { k -> rows(pivot).any { keyOf(it) == k } }
            val left = last
            val before = tops(pivot)
            val under = seat()
            if (listView) {
                for ((p, g) in groups.withIndex()) {
                    if (g.rows.isEmpty() || v.any { it.name == g.name && it.rows == g.rows }) continue
                    val pn = pane(p)
                    pn.was = g.rows.size
                    pn.offset = tops(p)[focusRow(p)] - pn.px
                }
            }
            if (v.isEmpty()) {
                if (groups.isNotEmpty()) restored = state()
                held = held ?: was
            } else {
                restored = null
            }
            groups = v
            val at = groups.indexOfFirst { it.name == was }
            if (at >= 0) pivot = at else pivot = pivot.coerceIn(0, max(0, groups.size - 1))
            val back = groups.indexOfFirst { it.name == from }
            switchFrom = if (back >= 0) back else switchFrom.coerceIn(0, max(0, groups.size - 1))
            resync()
            for (pn in panes.values) {
                pn.was = -1
                pn.offset = null
            }
            if (seat() != under) {
                lit.drop()
                glow.clear()
            }
            if (!listView && !tops(pivot).contentEquals(before)) resets++
            if (kept != null && groups.getOrNull(pivot)?.name == was && rows(pivot).none { keyOf(it) == kept }) rows(pivot).getOrNull(pane.focus.row)?.let { pane.key = keyOf(it) }
            groups.getOrNull(pivot)?.name?.let { shown ->
                last = shown
                if (left != null && shown != left) moved(left, true)
            }
            heir = null
            if (!same) move = if (asked == null || poses == null) null else moveOf(poses)
            landed()
        }
    private var restored: List<Any>? = null
    private var held: String? = null
    private var last: String? = null
    private var pressed: String? = null
    private var pressedIn: List<R>? = null
    private val panes = HashMap<String, RowsPane>()
    val lit = LitRow()
    val glow = Glow()
    val fade = ThumbFade()
    internal var resets by mutableIntStateOf(0)
        private set
    internal var carry by mutableStateOf(false)
    internal var move: RowMove<R>? by mutableStateOf(null)
        private set
    internal var thumbOf: (Int, Int) -> ThumbRect? = { _, _ -> null }
    internal var clock: () -> Long = { 0L }
    internal var covered: () -> Boolean = { false }
    private var heir: String? = null
    private var fell: ((Int) -> Int)? = null
    var view = 0
        set(v) {
            if (v == field) return
            field = v
            refit = true
        }
    private var refit = false
    var ppu = 0f
        private set
    var heightOf: (R) -> Int = { 0 }
    private var focusEnd = 0L
    private var litUntil = 0L
    var switchAt: Long? by mutableStateOf(null)
        private set
    var switchFrom by mutableIntStateOf(0)
        private set
    final override var switchDir by mutableIntStateOf(1)
        private set
    val motion = PivotMotion()
    var switchFade = 1f
        private set
    var aimAt by mutableIntStateOf(0)
        private set
    var aim = 0
        private set
    var aimCut = 0
        private set
    var aimMs = Tok.motion_scroll
        private set
    var aimCurve: Curve = Curves.easeIn
        private set
    var aimKind by mutableStateOf(AimKind.None)
        private set
    internal var aimLeft = false
        private set
    internal val aiming: Boolean get() = aimKind != AimKind.None && !aimLeft
    override var lists: List<ListTouch> = emptyList()
    var editing: String? by mutableStateOf(null)
        private set
    private var lifted: RowsPane? = null
    var liftable = false
        private set
    val wake = Channel<Unit>(Channel.CONFLATED)

    override val kind: PageKind get() = PageKind.Hub

    val names: List<String> get() = groups.map { it.name }

    internal abstract fun keyOf(r: R): String

    protected open val slack: Int = 0

    internal open val listView: Boolean get() = false

    protected open fun pressLook(r: R): Boolean = true

    protected open fun accept(v: List<RowPivot<R>>) {}

    protected open fun moved(from: String, landing: Boolean) {}

    protected open fun landed() {}

    internal open fun turn(v: RowPivot<R>): RowTurn? = null

    protected open fun writable(r: R): Boolean = true

    fun holds(key: String): Boolean = rows(pivot).any { keyOf(it) == key && writable(it) }

    fun rows(p: Int): List<R> = groups.getOrNull(p)?.rows ?: emptyList()

    internal fun placeOf(p: Int, i: Int, key: String): Int = if (rows(p).getOrNull(i)?.let(::keyOf) == key) i else rows(p).indexOfFirst { keyOf(it) == key }

    fun pane(p: Int): RowsPane = panes.getOrPut(groups.getOrNull(p)?.name ?: "") { RowsPane() }

    val pane: RowsPane get() = pane(pivot)

    fun heights(p: Int): IntArray = rows(p).map(heightOf).toIntArray()

    fun tops(p: Int): IntArray {
        val h = heights(p)
        val t = IntArray(h.size)
        var y = 0
        for (i in h.indices) {
            t[i] = y
            y += h[i]
        }
        return t
    }

    fun content(p: Int): Int = heights(p).sum()

    fun base(p: Int): Int {
        val over = content(p) - view
        return if (over <= slack) 0 else over
    }

    fun limit(p: Int): Int = max(base(p), pane(p).reach)

    fun listHeight(p: Int): Int = if (base(p) == 0) max(view, content(p)) else view

    fun pad(p: Int): Int = if (pane(p).reach > base(p)) pane(p).reach + listHeight(p) - content(p) else 0

    override fun poke() {
        wake.trySend(Unit)
    }

    fun scale(to: Float) {
        if (to != ppu || refit) endMove()
        if (to != ppu) {
            for (pn in panes.values) {
                val u = pn.restoreU
                if (u != null) {
                    pn.px = px(u, to)
                    pn.restoreU = null
                } else if (ppu > 0f) {
                    pn.px = px(pn.px / ppu, to)
                }
                if (ppu > 0f) {
                    pn.rest = px(pn.rest / ppu, to)
                    if (pn.fitAt >= 0) pn.fitAt = px(pn.fitAt / ppu, to)
                    pn.reach = px(pn.reach / ppu, to)
                }
            }
            if (ppu > 0f) aim = px(aim / ppu, to)
            ppu = to
        }
        if (!refit) return
        refit = false
        for (p in groups.indices) fit(p)
    }

    private fun fit(p: Int) {
        val rows = rows(p)
        if (rows.isEmpty() && !listView) return
        val pn = pane(p)
        val shown = p == pivot
        val at = if (shown) target() else pn.px
        if (at != pn.fitAt) pn.rest = at
        val f = focusRow(p)
        val lo = if (rows.isEmpty()) 0 else tops(p)[f] + heights(p)[f] - view
        val hi = if (listView) Int.MAX_VALUE else tops(p)[f]
        if (shown && aimKind != AimKind.None) {
            stopAim()
            settle()
        }
        pn.px = min(max(pn.rest, lo), hi).coerceIn(0, limit(p))
        pn.fitAt = pn.px
    }

    protected fun setFocus(pn: RowsPane, rows: List<R>, i: Int, now: Long, animate: Boolean) {
        if (i !in rows.indices) return
        if (i != pn.focus.row) focusEnd = now + if (animate) Tok.motion_focusAlpha.toLong() else 0L
        pn.focus.set(i, rows.size, now, animate)
        pn.key = keyOf(rows[i])
    }

    private fun resync() {
        held?.let { n ->
            val at = groups.indexOfFirst { it.name == n }
            if (at >= 0) {
                pivot = at
                held = null
                last = n
            }
        }
        for (p in groups.indices) {
            val pn = pane(p)
            val rows = rows(p)
            if (pn.was >= 0) {
                reset(p, pn, rows)
                continue
            }
            val k = pn.key ?: continue
            val i = rows.indexOfFirst { keyOf(it) == k }
            val to = if (i >= 0) i else pn.focus.row.coerceIn(0, max(0, rows.size - 1))
            if (to != pn.focus.row) pn.focus.set(to, rows.size, 0L, false)
        }
    }

    private fun reset(p: Int, pn: RowsPane, rows: List<R>) {
        val k = heir?.takeIf { h -> rows.any { keyOf(it) == h } } ?: pn.key
        pn.key = k
        val i = if (k == null) -1 else rows.indexOfFirst { keyOf(it) == k }
        val shown = p == pivot
        val moving = shown && (lists.firstOrNull()?.moving == true || aimKind != AimKind.None)
        if (moving && i >= 0 && i == pn.focus.row && rows.size >= pn.was) return
        val to = if (i >= 0) i else pn.focus.row.coerceIn(0, max(0, rows.size - 1))
        if (to != pn.focus.row) pn.focus.set(to, rows.size, 0L, false)
        if (shown && lists.firstOrNull()?.scroll?.dragging == true) return
        val off = pn.offset
        pn.px = (if (i >= 0 && off != null) tops(p)[i] - off else pn.px).coerceIn(0, limit(p))
        if (heir != null && i >= 0) pn.px = ensureVisible(tops(p)[i], heights(p)[i], pn.px, view, limit(p))
        if (!shown) return
        if (aimKind != AimKind.None) stopAim()
        haltList()
        resets++
    }

    internal fun endMove() {
        move = null
    }

    internal fun downMove() {
        val px = pane.px
        fell = move?.let { mv -> { y: Int -> mv.rowAt(y + px) } }
        move = null
    }

    internal fun fellAt(y: Int): Int? = fell?.invoke(y)

    private fun focusId(p: Int): String? = rows(p).getOrNull(focusRow(p))?.let(::keyOf)

    private fun mixOf(p: Int, r: Int, now: Long): Float {
        val to = pane(p).focus.rowAlpha(r, now, 1f, 0f)
        return if (p == pivot) move?.mix(r, to, focusId(p)) ?: to else to
    }

    private fun posed(now: Long): RowPoses<R> {
        val mv = move
        val off = pane.px
        val t = tops(pivot)
        val out = LinkedHashMap<String, RowPose<R>>()
        for ((i, r) in rows(pivot).withIndex()) {
            val a = mv?.alpha(i) ?: 1f
            if (a > 0f) out[keyOf(r)] = RowPose(r, look(pivot, i, now), mixOf(pivot, i, now), (mv?.y(i) ?: t[i]) - off, a, mv?.x(i) ?: 0f, if (a < 1f) mv?.step(i) else null)
        }
        if (mv != null) for (q in mv.leaves) {
            val a = mv.leaveAlpha(q)
            val x = mv.leaveX(q)
            if (a > 0f) out[keyOf(q.row)] = q.copy(y = q.y - off, alpha = a, x = x, step = RowStep(0f, a, x))
        }
        val bar = thumbOf(pivot, off)
        return RowPoses(out, focusId(pivot), if (mv == null) bar else mv.thumb(bar))
    }

    private fun moveOf(was: RowPoses<R>): RowMove<R>? =
        RowMove(was, rows(pivot).map(::keyOf), tops(pivot) + content(pivot), focusId(pivot), pane.px, thumbOf(pivot, pane.px), covered()).takeUnless { it.still }

    internal fun openAt(name: String) {
        held = name
        resync()
    }

    fun focusRow(p: Int): Int {
        val pn = pane(p)
        val rows = rows(p)
        val k = pn.key ?: return pn.focus.row.coerceIn(0, max(0, rows.size - 1))
        val i = rows.indexOfFirst { keyOf(it) == k }
        return if (i >= 0) i else pn.focus.row.coerceIn(0, max(0, rows.size - 1))
    }

    internal fun keyStep(d: Int, now: Long) {
        val rows = rows(pivot)
        val to = focusRow(pivot) + d
        if (to !in rows.indices) return
        setFocus(pane, rows, to, now, true)
        val want = ensureVisible(tops(pivot)[to], heights(pivot)[to], target(), view, limit(pivot))
        if (want == target()) return
        lists.firstOrNull()?.freeze()
        aimTo(want, AimKind.Into)
    }

    internal fun focused(): R? = rows(pivot).getOrNull(focusRow(pivot))

    private fun seat(): Int = pressed?.let { k -> rows(pivot).indexOfFirst { keyOf(it) == k } } ?: -1

    fun down(r: Int, now: Long) {
        val rows = rows(pivot)
        pressed = rows.getOrNull(r)?.let(::keyOf)
        pressedIn = rows
        if (r !in rows.indices) return
        lit.up()
        glow.clear()
        val was = pane.focus.row
        setFocus(pane, rows, r, now, true)
        pane.focus.setUnpress(was)
        if (!pressLook(rows[r])) {
            lit.drop()
            return
        }
        lit.down(r, focusEnd)
        glow.down(r, now)
    }

    fun cancel(now: Long) {
        lit.up()
        litUntil = max(litUntil, focusEnd)
        glow.fade(now)
    }

    fun cut() {
        lit.up()
        glow.clear()
    }

    fun tap(r: Int, now: Long): R? {
        val rows = rows(pivot)
        val at = if (rows === pressedIn) r else seat()
        if (at !in rows.indices) return null
        lit.up()
        glow.idleUp(now)
        litUntil = max(litUntil, focusEnd)
        val t = tops(pivot)
        aimTo(ensureVisible(t[at], heights(pivot)[at], target(), view, limit(pivot)), AimKind.Into)
        return rows[at]
    }

    fun afterScroll(off: Int, now: Long) {
        val pn = pane
        pn.focus.dropUnpress()
        pn.px = off
        pn.fitAt = -1
        val rows = rows(pivot)
        val f = focusRow(pivot)
        val to = clampFocusToView(f, tops(pivot), heights(pivot), off, view)
        if (to != f) setFocus(pn, rows, to, now, false)
    }

    fun target(): Int = if (aimKind != AimKind.None) aim else pane.px

    fun aimTo(q: Int, kind: AimKind, ms: Float = Tok.motion_scroll, curve: Curve = Curves.easeIn) {
        if (q == target()) return
        pane.fitAt = -1
        aim = q
        aimMs = ms
        aimCurve = curve
        aimKind = kind
        aimLeft = false
        aimAt++
    }

    fun aimEnded(at: Int) {
        if (at != aimAt) return
        aimKind = AimKind.None
        aimLeft = false
        settle()
    }

    fun stopAim() {
        aimKind = AimKind.None
        aimLeft = false
        aimCut++
    }

    internal fun snapAim() {
        if (aimKind == AimKind.None) return
        aimMs = 0f
        aimAt++
    }

    fun landAim() {
        if (aimKind != AimKind.Drop && aimKind != AimKind.Into) return
        lists.firstOrNull()?.land()
        lists.firstOrNull()?.state?.let { it.dispatchRawDelta((aim - scrollOf(it, tops(pivot))).toFloat()) }
        pane.px = aim.coerceIn(0, limit(pivot))
        stopAim()
        settle()
    }

    override fun aimsLeave() {
        if (aimKind == AimKind.Lift) stopAim()
        aimLeft = aimKind != AimKind.None
        endMove()
    }

    override fun aimsLand() = landAim()

    override fun aimsBack() {
        if (!aimLeft) return
        aimLeft = false
        aimAt++
    }

    fun switching(now: Long): Boolean = switchAt?.let { now - it < pivotSwitchEnd() } == true

    fun side(now: Long): Int {
        if (switchAt == null || !switching(now)) return pivot
        return if (motion.entering(now)) pivot else switchFrom
    }

    override fun canSwitch(d: Int): Boolean = pivot + d in groups.indices

    override fun motionActive(now: Long): Boolean = motion.active(now)

    override fun haltList() {
        lists.firstOrNull()?.halt()
    }

    override fun switchTo(p: Int, now: Long): Boolean {
        val to = p.coerceIn(0, max(0, groups.size - 1))
        if (to == pivot) return false
        endMove()
        landAim()
        val left = groups.getOrNull(pivot)?.name
        lit.drop()
        glow.clear()
        held = null
        switchFrom = pivot
        switchDir = if (to > pivot) 1 else -1
        switchFade = fade.at(now)
        show(to, now)
        last = groups[to].name
        left?.let { moved(it, false) }
        fade.show(now)
        switchAt = now
        motion.begin(now, switchDir)
        return true
    }

    override fun unpress(now: Long) {
        val pn = pane
        val rows = rows(pivot)
        if (!pn.focus.unpress(rows.size, now)) return
        focusEnd = now
        pn.key = keyOf(rows[pn.focus.row])
    }

    override fun dropUnpress() = panes.values.forEach { it.focus.dropUnpress() }

    private fun show(p: Int, now: Long) {
        pivot = p
        val pn = pane(p)
        val rows = rows(p)
        if (rows.isEmpty()) return
        val f = focusRow(p)
        setFocus(pn, rows, f, now, false)
        val top = tops(p)[f]
        val h = heights(p)[f]
        pn.px = min(max(pn.px, top + h - view), top).coerceIn(0, limit(p))
    }

    override fun land() {
        switchAt = null
        motion.end()
    }

    fun edit(key: String?, lift: Boolean) {
        editing = key
        liftable = lift
    }

    fun lift(contentTop: Int, panelTop: Int): Boolean {
        if (!liftable) return false
        val f = focusRow(pivot)
        val by = settingsLift(tops(pivot), heights(pivot), f, target(), contentTop, panelTop, px(Tok.gutter, ppu))
        if (by <= 0) return false
        val pn = pane
        lifted?.takeIf { it !== pn }?.let { it.reach = 0 }
        lifted = pn
        pn.dropping = false
        pn.reach = target() + by
        aimTo(pn.reach, AimKind.Lift)
        return true
    }

    fun drop(ms: Float) {
        val pn = lifted ?: return
        if (pn !== pane || pn.reach == 0) {
            pn.reach = 0
            lifted = null
            return
        }
        val base = base(pivot)
        if (max(pn.px, target()) <= base) {
            pn.reach = 0
            lifted = null
            return
        }
        pn.dropping = true
        if (aimKind == AimKind.Drop && ms < aimMs) {
            pn.fitAt = -1
            aimMs = ms
            aimAt++
        } else {
            aimTo(min(target(), base), AimKind.Drop, ms, Curves.decel)
        }
        if (aimKind == AimKind.None) settle()
    }

    private fun settle() {
        val pn = lifted ?: return
        if (!pn.dropping) return
        pn.dropping = false
        pn.reach = 0
        lifted = null
    }

    fun endEdit() {
        editing = null
        liftable = false
    }

    override fun toTop(now: Long): Boolean {
        val rows = rows(pivot)
        if (rows.isEmpty() || (focusRow(pivot) == 0 && pane.px == 0)) return false
        setFocus(pane, rows, 0, now, false)
        aimTo(0, AimKind.Into)
        return true
    }

    fun look(p: Int, r: Int, now: Long): SettingLook {
        val pn = pane(p)
        pn.focus.revision
        lit.revision
        val mix = mixOf(p, r, now)
        val live = p == pivot
        val title = if (live && lit.on(r, now)) Tok.alpha_full else lerp(Tok.type_settingsItem_alphaDim, Tok.type_settingsItem_alpha, mix)
        val edit = editing != null && rows(p).getOrNull(r)?.let { keyOf(it) } == editing
        val va = lerp(Tok.settingsValueDim, Tok.settingsValueFocused, mix)
        return SettingLook(
            title,
            if (edit) Tok.alpha_full else va,
            lerp(Tok.type_settingsSub_alphaDim, Tok.type_settingsSub_alpha, mix),
            va / Tok.settingsValueFocused,
            if (live && glow.key == r) glow.level(now) else null,
            edit,
        )
    }

    fun tick(now: Long, thumb: Boolean, moving: Boolean) {
        fade.track(thumb, moving, now)
        if (move?.tick(now, covered()) == true) move = null
        val k = glow.key
        if (k != null && !lit.on(k, now) && !glow.live(now)) glow.clear()
    }

    open fun animating(now: Long): Boolean = switching(now) || motion.active(now) || pane.focus.animating(now) || glow.moving(now) || fade.fading(now) || move?.let { !it.stops(covered()) } == true

    fun wakeAt(now: Long): Long? = listOfNotNull(litUntil.takeIf { it > now }, glow.due(now), fade.wakeAt(now).takeIf { it >= 0 }).minOrNull()

    override fun state(): List<Any> = restored ?: ArrayList<Any>().also { out ->
        out.add(held ?: groups.getOrNull(pivot)?.name ?: "")
        for (g in groups) {
            val pn = panes[g.name] ?: continue
            val u = pn.restoreU ?: if (ppu > 0f) pn.px / ppu else 0f
            out.add(arrayListOf<Any>(g.name, pn.key ?: "", u))
        }
    }

    override fun restoreState(v: List<*>) {
        if (groups.isEmpty()) restored = v.filterNotNull()
        (v.firstOrNull() as? String)?.takeIf { it.isNotEmpty() }?.let { held = it }
        for (e in v) {
            val l = e as? List<*> ?: continue
            if (l.size < SPOT_FIELDS) continue
            val (name, key, u) = l
            if (name !is String || key !is String || u !is Float) continue
            val pn = panes.getOrPut(name) { RowsPane() }
            pn.key = key.takeIf { it.isNotEmpty() }
            pn.restoreU = u
            val p = groups.indexOfFirst { it.name == name }
            if (p >= 0) {
                val rows = rows(p)
                val i = rows.indexOfFirst { keyOf(it) == pn.key }
                if (i >= 0) pn.focus.set(i, rows.size, 0L, false)
            }
        }
        resync()
        if (pivot !in groups.indices) pivot = max(0, groups.size - 1)
    }

    override fun drop() {
        lists = emptyList()
        glow.clear()
    }
}
