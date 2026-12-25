package net.seilent.funekit.drive

import android.os.SystemClock
import android.util.JsonWriter
import android.view.Display
import android.view.View
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.motion.Overlay
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.Gesture
import net.seilent.funekit.kit.touch.Target
import net.seilent.funekit.px
import net.seilent.funekit.screens.music.nowplaying.NP_ID
import kotlin.math.abs

internal const val AFTER = "after="
internal const val AT = "at="
internal const val RISE = "rise="
private const val HOLD = "hold="
private const val END = "end="
private const val CATCH = "catch="
private const val STAY = "stay="
private const val PULL = "pull="
internal const val NOT_SHOWN = "not-shown"
internal const val SYSTEM_GESTURE = "system-gesture"
internal const val IME = "ime"
private const val NOT_REST = "not-rest"
private const val NOT_HIT = "not-hit"
private const val COVERED = "covered-by"
private const val NO_FREE = "no-free"
private const val NO_BAND = "no-band"
private const val NOT_RISING = "not-rising"
private const val RISEN = "risen"
private const val NOT_DISPLAY_0 = "not-display-0"
private const val EXCLUDED = "excluded"
private const val NO_FOCUS = "no-focus"
private const val OWN_HOLD = "own-hold"
private const val OWN_CATCH = "own-catch"
private const val NOT_LIST = "not-list"
private const val TAP = "tap"
private const val LONG = "long"
private const val PRESS = "press"
private const val SWIPE = "swipe"
private const val FLING = "fling"
private const val SHOW = "show"
private const val DIR_UP = "up"
private const val DIR_DOWN = "down"
private const val DIR_LEFT = "left"
private const val DIR_RIGHT = "right"
private const val DOWN = "down"
private const val MOVE = "move"
private const val UP = "up"
private const val CANCEL = "cancel"
private const val TAP_MS = 80L
private const val LONG_PAD_MS = 100L
private const val SAMPLE_MS = 4L
private const val SWIPE_MS = 400L
private const val SWIPE_TIMES = 3f
private const val FLING_MS = 100L
private const val HOLD_MS = 100L
internal const val HOLD_MAX_MS = 10_000L
private const val RISE_MAX_MS = 10_000L
private const val CATCH_MAX_MS = 3000L
private const val PULL_MS = 100L
private const val PULL_MAX_U = 400f
private const val SHOW_SPAN = 0.4f
private const val MS_PER_S = 1000f
private const val STEP_U = 8f
private const val HALF = 2f
private const val INSIDE = 1f

private val FORMS = setOf(TAP, LONG, PRESS, SWIPE, FLING, SHOW)

private class Pt(val ms: Long, val action: String, val x: Float, val y: Float)

private class BandAt(val side: String, val armed: Boolean, val rect: Rect)

private class RiseAt(val start: Long, val end: Long, val at: Long, val version: Int)

private class Second(val to: Again, val pts: List<Pt>)

private class Plan(val p: Offset, val expect: String, val by: Offset = Offset.Zero, val ok: Set<String> = emptySet(), val quiet: Boolean = false, val band: BandAt? = null)

internal object Aims {
    private var seq = 0
    private var back: String? = null

    suspend fun aim(c: Call, b: Bound, words: String): String {
        val t = words.split(' ').filter { it.isNotEmpty() }
        val where = t.getOrNull(0) ?: throw Refusal("$UNKNOWN aim")
        val form = t.getOrNull(1) ?: throw Refusal("$UNKNOWN form")
        var after: Int? = null
        var at: Long? = null
        var hold: Long? = null
        var end: String? = null
        var rise: Long? = null
        var again: Long? = null
        var stay: Long? = null
        var pull: Float? = null
        val args = ArrayList<String>()
        for (w in t.drop(2)) {
            when {
                w.startsWith(AFTER) -> after = w.removePrefix(AFTER).toIntOrNull() ?: throw Refusal("$UNKNOWN $w")
                w.startsWith(AT) -> at = w.removePrefix(AT).toLongOrNull() ?: throw Refusal("$UNKNOWN $w")
                w.startsWith(HOLD) -> hold = w.removePrefix(HOLD).toLongOrNull()?.also { if (it !in 1..HOLD_MAX_MS) throw Refusal(BAD_BOUND) } ?: throw Refusal("$UNKNOWN $w")
                w.startsWith(END) -> end = w.removePrefix(END).takeIf { it == UP || it == CANCEL } ?: throw Refusal("$UNKNOWN $w")
                w.startsWith(RISE) -> rise = w.removePrefix(RISE).toLongOrNull()?.also { if (it !in 1..RISE_MAX_MS) throw Refusal(BAD_BOUND) } ?: throw Refusal("$UNKNOWN $w")
                w.startsWith(CATCH) -> again = msOf(w, CATCH, CATCH_MAX_MS)
                w.startsWith(STAY) -> stay = msOf(w, STAY, Tok.input_keyHoldMs.toLong() - LONG_PAD_MS)
                w.startsWith(PULL) -> {
                    val u = w.removePrefix(PULL).toFloatOrNull() ?: throw Refusal("$UNKNOWN $w")
                    pull = if (u in 1f..PULL_MAX_U) u else throw Refusal(BAD_BOUND)
                }
                else -> args += w
            }
        }
        if (form !in FORMS) throw Refusal("$UNKNOWN $form")
        if (form != SHOW) back = null
        val edge = where.startsWith(EDGE)
        val band = where.startsWith(BAND)
        val free = where == FREE || where.startsWith("$FREE:")
        if (form == SHOW && (edge || band || free)) throw Refusal("$UNKNOWN $form")
        if (hold != null && (form != SWIPE && form != PRESS || edge || band)) throw Refusal("$UNKNOWN $HOLD")
        val caught = (form == SWIPE || form == FLING) && hold == null && !edge && !band
        if (again != null && !caught) throw Refusal("$UNKNOWN $CATCH")
        if (stay != null && again == null) throw Refusal("$UNKNOWN $STAY")
        if (pull != null && again == null) throw Refusal("$UNKNOWN $PULL")
        if (end != null && hold == null && again == null) throw Refusal("$UNKNOWN $END")
        if (rise != null && (form != TAP || hold != null || edge || band || free)) throw Refusal("$UNKNOWN $RISE")
        if (away(b)) throw Refusal(AWAY)
        val root = b.window.root ?: throw Refusal(NOT_SHOWN)
        if (!root.hasWindowFocus()) throw Refusal(NO_FOCUS)
        val display = root.display?.displayId
        if (display != Display.DEFAULT_DISPLAY) throw Refusal(NOT_DISPLAY_0)
        val risen = rise?.let { rising(b, root, after, where, it) }
        if (risen == null) {
            val still = Still(b, after)
            var calm = still.step()
            repeat(2) {
                tick()
                calm = still.step()
            }
            if (!calm) throw Refusal(NOT_REST)
        }
        val rest = risen?.at ?: SystemClock.uptimeMillis()
        val f = Frame(root)
        val ns = nodes(b)
        val a = arbiterOf(b)
        val off = a?.rootOnScreen ?: Offset.Zero
        val wins = ownCounts(b)
        if (hold != null && wins) throw Refusal(OWN_HOLD)
        if (again != null && wins) throw Refusal(OWN_CATCH)
        val hosted = b.host.ownTop() || b.host.hostOverlay()
        kitOver(b)?.let { throw Refusal("$NOT_HIT $where $COVERED $it") }
        val plan = when {
            free -> free(a, wins, f, off, ns, where.substringAfter(':', "").ifEmpty { null })
            edge -> edge(a, hosted, f, off, ns, where.removePrefix(EDGE))
            band -> band(a, wins, f, off, ns, where.removePrefix(BAND))
            form == SHOW -> if (wins) ownShow(f, ns, where) else show(b, a, f, off, ns, where)
            else -> target(a, wins, f, off, ns, where)
        }
        fun ppu(): Float = (a ?: b.host.arbiter?.takeIf { hosted })?.scale?.touchPpu ?: throw Refusal(NOT_SHOWN)
        val pts = when (form) {
            TAP -> press(plan.p, TAP_MS)
            LONG -> press(plan.p, Tok.input_keyHoldMs.toLong() + LONG_PAD_MS)
            PRESS -> press(plan.p, args.getOrNull(0)?.toLongOrNull()?.takeIf { it > 0 } ?: throw Refusal("$UNKNOWN $PRESS"))
            SWIPE -> {
                val dir = args.getOrNull(0) ?: inward(where)
                val u = args.getOrNull(1)?.let { it.toFloatOrNull() ?: throw Refusal("$UNKNOWN $it") } ?: (Tok.gesture_swipe * SWIPE_TIMES)
                val ms = args.getOrNull(2)?.let { it.toLongOrNull()?.takeIf { v -> v > 0 } ?: throw Refusal("$UNKNOWN $it") } ?: SWIPE_MS
                drag(plan.p, inside(f, plan.p, vec(dir, px(u, ppu()).toFloat())), ms, if (hold != null) SAMPLE_MS else 0L)
            }
            FLING -> {
                val dir = args.getOrNull(0) ?: inward(where)
                val v = args.getOrNull(1)?.toFloatOrNull()?.takeIf { it > 0f } ?: throw Refusal("$UNKNOWN $FLING")
                drag(plan.p, inside(f, plan.p, vec(dir, px(v * FLING_MS / MS_PER_S, ppu()).toFloat())), FLING_MS, 0L)
            }
            else -> drag(plan.p, plan.by, SWIPE_MS, HOLD_MS)
        }
        val second = again?.let { ms ->
            secondOf(a ?: throw Refusal(NOT_SHOWN), f, off, pts, ms, stay ?: TAP_MS, pull, end ?: UP)
        }
        seq += 1
        val n = seq
        if (second != null) seq += 1
        Watch.arm(n, if (wins) plan.p else plan.p - off, plan.expect, plan.ok, plan.quiet, second?.to)
        Trace.add("aim", "$n $where $form ${plan.expect}", rest)
        return json {
            name("seq").value(n)
            name("display").value(display)
            name("at")
            at?.let { value(it) } ?: nullValue()
            hold?.let { name("hold").value(it) }
            points(pts)
            name("expect")
            beginObject()
            name("down").value(plan.expect)
            name("end").value(end?.takeIf { second == null } ?: if (edge) CANCEL else UP)
            endObject()
            second?.let {
                name("catch")
                beginObject()
                name("seq").value(n + 1)
                name("ms").value(it.to.ms)
                name("list").value(it.to.list)
                name("end").value(it.to.end)
                points(it.pts)
                endObject()
            }
            plan.band?.let {
                name("band")
                beginObject()
                name("side").value(it.side)
                name("armed").value(it.armed)
                name("rect")
                rect(it.rect)
                endObject()
            }
            risen?.let {
                name("rise")
                beginObject()
                name("start").value(it.start)
                name("end").value(it.end)
                name("at").value(it.at)
                name("version").value(it.version)
                endObject()
            }
            name("rest").value(rest)
            epoch(c)
        }
    }

    private fun msOf(w: String, key: String, max: Long): Long {
        val v = w.removePrefix(key).toLongOrNull() ?: throw Refusal("$UNKNOWN $w")
        return if (v in 1..max) v else throw Refusal(BAD_BOUND)
    }

    private fun JsonWriter.points(pts: List<Pt>) {
        name("points")
        beginArray()
        for (p in pts) {
            beginArray()
            value(p.ms)
            value(p.action)
            value(p.x.toDouble())
            value(p.y.toDouble())
            endArray()
        }
        endArray()
    }

    private fun taken(a: Arbiter, rp: Offset): String? =
        if (a.bands()?.let { it.bottom && it.floor.contains(rp) } == true) null else a.listRead(rp)?.name

    private fun secondOf(
        a: Arbiter,
        f: Frame,
        off: Offset,
        pts: List<Pt>,
        ms: Long,
        stay: Long,
        pull: Float?,
        end: String,
    ): Second {
        val p = Offset(pts.first().x, pts.first().y)
        val e = Offset(pts.last().x, pts.last().y)
        if (e.x != p.x) throw Refusal("$UNKNOWN $CATCH")
        f.check(e)
        val list = taken(a, p - off) ?: throw Refusal("$NOT_LIST start")
        if (taken(a, e - off) != list) throw Refusal("$NOT_LIST end")
        val out = if (pull == null) {
            press(e, stay)
        } else {
            val by = vec(if (e.y < p.y) DIR_UP else DIR_DOWN, px(pull, a.scale.touchPpu).toFloat())
            val q = e + by
            if (a.slop.tap(e.x, e.y, q.x, q.y) || stay + PULL_MS > Tok.input_keyHoldMs - LONG_PAD_MS) throw Refusal(BAD_BOUND)
            f.check(q)
            val way = drag(e, by, PULL_MS, HOLD_MS).drop(1).map { Pt(stay + it.ms, it.action, it.x, it.y) }
            listOf(Pt(0L, DOWN, e.x, e.y)) + way
        }
        val last = out.last()
        return Second(Again(e - off, list, ms, end), out.dropLast(1) + Pt(last.ms, end, last.x, last.y))
    }

    private fun target(a: Arbiter?, wins: Boolean, f: Frame, off: Offset, ns: List<Node>, where: String): Plan {
        val same = ns.filter { it.id == where }
        val n = same.firstOrNull { it.hit } ?: same.firstOrNull() ?: throw Refusal(NOT_SHOWN)
        val r = n.rect.intersect(f.bounds)
        if (r.isEmpty) throw Refusal(NOT_SHOWN)
        val p = r.center
        f.check(p)
        val rp = p - off
        if (n.kind == OWN) {
            if (!wins) throw Refusal("$NOT_HIT $where $COVERED ${a?.resolve(rp)?.let(::hitId) ?: a?.listName(rp) ?: NONE}")
            return Plan(p, hitWord(hitOf(where), null), ok = chain(over(ns, p, n), where))
        }
        if (wins) throw Refusal("$NOT_HIT $where $COVERED ${ownAt(ns, p)?.id ?: NONE}")
        a ?: throw Refusal(NOT_SHOWN)
        val h = a.resolve(rp)
        val list = if (h == null) a.listName(rp) else null
        val ok = when (n.kind) {
            Target.LIST -> if (h == null) list == where else ns.any { it.kind == Target.ROW && it.id == h.target && n.rect.contains(it.rect.center) }
            Target.PART -> h != null && hitId(h) == where
            else -> h != null && h.target == where
        }
        if (!ok) throw Refusal("$NOT_HIT $where $COVERED ${h?.let(::hitId) ?: list ?: NONE}")
        return Plan(p, hitWord(h, list))
    }

    private fun grid(r: Rect, step: Float): List<Offset> {
        val out = ArrayList<Offset>()
        var y = r.top + step / HALF
        while (y < r.bottom) {
            var x = r.left + step / HALF
            while (x < r.right) {
                out += Offset(x, y)
                x += step
            }
            y += step
        }
        return out
    }

    private fun over(ns: List<Node>, p: Offset, n: Node): Node {
        val top = ownAt(ns, p)
        if (top == null || !holds(n, top)) throw Refusal("$NOT_HIT ${n.id} $COVERED ${top?.id ?: NONE}")
        return top
    }

    private fun chain(top: Node, up: String): Set<String> = if (top.id == up) setOf(up) else (listOf(top.id) + top.under.takeWhile { it != up } + up).toSet()

    private fun free(a: Arbiter?, wins: Boolean, f: Frame, off: Offset, ns: List<Node>, list: String?): Plan {
        if (wins || a == null) throw Refusal(NO_FREE)
        val step = px(STEP_U, a.scale.touchPpu).coerceAtLeast(1).toFloat()
        val c = list?.let { l -> ns.firstOrNull { it.kind == Target.LIST && it.id == l }?.rect?.center ?: throw Refusal(NOT_SHOWN) } ?: f.bounds.center
        val w = f.bounds.width.toInt()
        val np = ns.filter { it.id.startsWith("$NP_ID/") }.map { it.rect }
        val floor = f.bounds.height - px(Tok.gesture_bottom, a.scale.touchPpu)
        for (p in grid(f.bounds, step).sortedBy { (it - c).getDistanceSquared() }) {
            if (!f.aimable(p) || np.any { it.contains(p) }) continue
            val rp = p - off
            if (a.edgeAt(rp.x, w) != Gesture.Edge.None || rp.y >= floor) continue
            if (a.resolve(rp) != null) continue
            val l = a.listName(rp)
            if (list != null && l != list) continue
            return Plan(p, hitWord(null, l))
        }
        throw Refusal(NO_FREE)
    }

    private fun edge(a: Arbiter?, hosted: Boolean, f: Frame, off: Offset, ns: List<Node>, side: String): Plan {
        val zone = when (side) {
            Frame.LEFT -> f.gestures.left
            Frame.RIGHT -> f.gestures.right
            else -> throw Refusal("$UNKNOWN $EDGE$side")
        }
        if (zone <= 0) throw Refusal(EXCLUDED)
        val x = if (side == Frame.LEFT) f.bounds.left + zone / HALF else f.bounds.right - zone / HALF
        val step = (a?.let { px(STEP_U, it.scale.touchPpu) } ?: zone).coerceAtLeast(1).toFloat()
        val mid = f.bounds.center.y
        var y = f.bounds.top + step / HALF
        val ys = ArrayList<Float>()
        while (y < f.bounds.bottom) {
            ys += y
            y += step
        }
        for (yy in ys.sortedBy { abs(it - mid) }) {
            val p = Offset(x, yy)
            if (f.excluded(p) || f.mandatory(p) || f.inIme(p) || f.inBars(p)) continue
            if (hosted) {
                val t = ownAt(ns, p)
                return Plan(p, t?.let { hitWord(hitOf(it.id), null) } ?: HIT_NONE, ok = t?.let { it.under.toSet() + it.id }.orEmpty(), quiet = true)
            }
            val rp = p - off
            val h = a?.resolve(rp)
            return Plan(p, hitWord(h, if (h == null) a?.listName(rp) else null))
        }
        throw Refusal(EXCLUDED)
    }

    private fun band(a: Arbiter?, wins: Boolean, f: Frame, off: Offset, ns: List<Node>, side: String): Plan {
        if (side != Frame.LEFT && side != Frame.RIGHT) throw Refusal("$UNKNOWN $BAND$side")
        a ?: throw Refusal(NOT_SHOWN)
        val bs = a.bands() ?: throw Refusal(NOT_SHOWN)
        val r = if (side == Frame.LEFT) bs.left else bs.right
        val step = px(STEP_U, a.scale.touchPpu).coerceAtLeast(1).toFloat()
        val x = r.center.x + off.x
        val mid = f.bounds.center.y
        val ys = ArrayList<Float>()
        var y = r.top + step / HALF
        while (y < r.bottom) {
            ys += y + off.y
            y += step
        }
        for (yy in ys.sortedBy { abs(it - mid) }) {
            val p = Offset(x, yy)
            if (!f.aimable(p)) continue
            if (wins) throw Refusal("$NOT_HIT $BAND$side $COVERED ${ownAt(ns, p)?.id ?: NONE}")
            val rp = p - off
            val h = a.resolve(rp)
            return Plan(p, hitWord(h, if (h == null) a.listName(rp) else null), band = BandAt(side, bs.edges, r.translate(off)))
        }
        throw Refusal(NO_BAND)
    }

    private suspend fun rising(b: Bound, root: View, after: Int?, where: String, ms: Long): RiseAt {
        val until = SystemClock.uptimeMillis() + ms
        var was: Overlay? = null
        var last: Int? = null
        var same = 0
        var at: Offset? = null
        var atV: Int? = null
        while (true) {
            val now = SystemClock.uptimeMillis()
            val s = b.host.stack
            val o = s?.overlay?.takeIf { it.kind == OverKind.Sheet && !it.closing && it.moving(now) }
            if (o != null) {
                was = o
            } else if (was != null) {
                throw Refusal(if (s?.overlay === was && !was.closing) RISEN else NOT_REST)
            }
            val m = b.host.menu
            val v = m?.version
            same = if (v != null && v == last) same + 1 else 0
            last = v
            if (o != null && m != null && v != null && same >= STILL && calm(b, after, true)) {
                if (at == null || atV != v) {
                    at = centre(b, root, where)
                    atV = v
                }
                val p = at
                val h = arbiterOf(b)?.rootSize?.height
                if (p != null && h != null && !m.backTarget(p.x, p.y, o, now, h)) return RiseAt(o.start, o.start + o.dur(), now, v)
            }
            if (now >= until) throw Refusal(if (was != null) NOT_REST else NOT_RISING)
            tick()
        }
    }

    private fun centre(b: Bound, root: View, where: String): Offset? {
        val on = arbiterOf(b)?.rootOnScreen ?: return null
        val same = nodes(b).filter { it.id == where }
        val n = same.firstOrNull { it.hit } ?: same.firstOrNull() ?: return null
        val r = n.rect.intersect(Frame(root).bounds)
        return if (r.isEmpty) null else r.center - on
    }

    private fun show(b: Bound, a: Arbiter?, f: Frame, off: Offset, ns: List<Node>, where: String): Plan {
        a ?: throw Refusal(NOT_SHOWN)
        val lists = ns.filter { it.kind == Target.LIST && !it.modal }
        val n = ns.firstOrNull { it.id == where && it.kind != Target.LIST }
        val list: Node
        val up: Boolean
        if (n != null) {
            val c = n.rect.center
            list = lists.filter { it.rect.contains(c) }.maxByOrNull { it.layer } ?: throw Refusal(NOT_SHOWN)
            up = c.y > list.rect.center.y
        } else {
            val order = b.host.music?.let(::read)?.rows?.map { it.id }.orEmpty()
            val i = order.indexOf(where)
            if (i < 0) throw Refusal(NOT_SHOWN)
            val seen = ns.filter { it.kind == Target.ROW }.mapNotNull { r -> order.indexOf(r.id).takeIf { it >= 0 }?.let { it to r } }
            val mid = seen.firstOrNull()?.second?.rect?.center ?: throw Refusal(NOT_SHOWN)
            list = lists.filter { it.rect.contains(mid) }.maxByOrNull { it.layer } ?: throw Refusal(NOT_SHOWN)
            up = i > seen.minOf { it.first }
        }
        val box = list.rect.intersect(f.bounds)
        val start = ns.filter { it.kind == Target.ROW && it.hit && box.contains(it.rect.center) && f.aimable(it.rect.center) }
            .minByOrNull { abs(it.rect.center.y - box.center.y) }?.rect?.center ?: throw Refusal(NOT_SHOWN)
        val d = box.height * SHOW_SPAN
        val endY = (start.y + if (up) -d else d).coerceIn(box.top + INSIDE, box.bottom - INSIDE)
        f.check(start)
        val rp = start - off
        val h = a.resolve(rp)
        return Plan(start, hitWord(h, if (h == null) a.listName(rp) else null), Offset(0f, endY - start.y))
    }

    private fun ownShow(f: Frame, ns: List<Node>, where: String): Plan {
        ns.firstOrNull { it.id == where && it.kind != OWN }?.let { throw Refusal("$NOT_HIT $where $COVERED ${ownAt(ns, it.rect.intersect(f.bounds).center)?.id ?: NONE}") }
        val page = where.substringBefore('/')
        val lists = ns.filter { it.kind == OWN && it.list && it.id.substringBefore('/') == page }
        val n = ns.firstOrNull { it.id == where && it.kind == OWN && !it.list && !it.rect.isEmpty }
        val list = if (n == null) lists.singleOrNull() else lists.lastOrNull { it.rect.inflate(INSIDE).contains(n.rect.center) }
        list ?: throw Refusal(NOT_SHOWN)
        if (n == null && list.scroll == SCROLL_FITS) throw Refusal(NOT_SHOWN)
        if (n != null || list.scroll == SCROLL_START) back = null else if (list.scroll == SCROLL_END) back = where
        val up = if (n == null) back != where else n.rect.center.y > list.rect.center.y
        val box = list.rect.intersect(f.bounds)
        if (box.height < INSIDE * HALF) throw Refusal(NOT_SHOWN)
        val start = box.center
        f.check(start)
        val top = over(ns, start, list)
        val d = box.height * SHOW_SPAN
        val endY = (start.y + if (up) -d else d).coerceIn(box.top + INSIDE, box.bottom - INSIDE)
        return Plan(start, hitWord(hitOf(list.id), null), Offset(0f, endY - start.y), chain(top, list.id))
    }

    private fun inward(where: String): String = when (where.removePrefix(EDGE).removePrefix(BAND)) {
        Frame.LEFT -> DIR_RIGHT
        Frame.RIGHT -> DIR_LEFT
        else -> throw Refusal("$UNKNOWN direction")
    }

    private fun vec(dir: String, d: Float): Offset = when (dir) {
        DIR_UP -> Offset(0f, -d)
        DIR_DOWN -> Offset(0f, d)
        DIR_LEFT -> Offset(-d, 0f)
        DIR_RIGHT -> Offset(d, 0f)
        else -> throw Refusal("$UNKNOWN $dir")
    }

    private fun inside(f: Frame, p: Offset, by: Offset): Offset {
        val e = Offset((p.x + by.x).coerceIn(f.bounds.left + INSIDE, f.bounds.right - INSIDE), (p.y + by.y).coerceIn(f.bounds.top + INSIDE, f.bounds.bottom - INSIDE))
        return e - p
    }

    private fun press(p: Offset, ms: Long): List<Pt> = listOf(Pt(0L, DOWN, p.x, p.y), Pt(ms, UP, p.x, p.y))

    private fun drag(p: Offset, by: Offset, ms: Long, hold: Long): List<Pt> {
        val out = ArrayList<Pt>()
        out += Pt(0L, DOWN, p.x, p.y)
        var t = SAMPLE_MS
        while (t < ms) {
            val k = t.toFloat() / ms
            out += Pt(t, MOVE, p.x + by.x * k, p.y + by.y * k)
            t += SAMPLE_MS
        }
        val e = p + by
        var h = ms
        while (h < ms + hold) {
            out += Pt(h, MOVE, e.x, e.y)
            h += SAMPLE_MS
        }
        out += Pt(ms + hold, UP, e.x, e.y)
        return out
    }
}
