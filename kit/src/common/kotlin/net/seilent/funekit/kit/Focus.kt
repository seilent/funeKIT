package net.seilent.funekit.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.motion.Leg
import net.seilent.funekit.kit.motion.lerp
import net.seilent.funekit.kit.touch.ListTouch
import net.seilent.funekit.kit.touch.RowTrack
import kotlin.math.max

private const val LONG_AGO = Long.MIN_VALUE shr 1

fun focusAfterScroll(row: Int, count: Int, off: Long, view: Long, pitch: Long, collapse: Long = 0L): Int {
    if (count == 0) return row
    val top = row.toLong() * pitch
    val band = off - off.coerceIn(0L, collapse)
    if (top >= band && top + pitch <= off + view) return row
    val first = ((band + pitch - 1) / pitch).toInt()
    val last = max(first, ((off + view) / pitch).toInt() - 1)
    return (if (top < band) first else last).coerceIn(0, count - 1)
}

fun focusAfterScroll(row: Int, t: RowTrack, collapse: Int = if (t.collapse) t.above else 0): Int {
    if (t.count == 0) return row
    val band = t.q - t.q.coerceIn(0, collapse)
    val end = t.q + t.view
    if (t.topOf(row) >= band && t.topOf(row + 1) <= end) return row
    val at = t.rowAt(band)
    val first = if (t.topOf(at) < band) at + 1 else at
    val last = max(first, t.rowAt(end) - 1)
    return (if (t.topOf(row) < band) first else last).coerceIn(0, t.count - 1)
}

fun scrollInto(top: Int, extent: Int, t: RowTrack, off: Int = t.q, firstDocks: Boolean = false): Int {
    val collapse = if (t.collapse) t.above else 0
    val want = when {
        top < off - off.coerceIn(0, collapse) || (top == 0 && off > 0 && !firstDocks) -> if (top != 0 || firstDocks) top + collapse else 0
        top + extent > off + t.view -> top + extent - t.view
        else -> off
    }
    return want.coerceIn(0, t.max)
}

fun keyRow(row: Int, delta: Int, count: Int, skip: (Int) -> Boolean = { false }): Int {
    var to = row + delta
    while (to in 0 until count && skip(to)) to += delta
    return if (to in 0 until count) to else -1
}

fun keyInto(row: Int, list: ListTouch, firstDocks: Boolean = false): Int? {
    val t = checkNotNull(list.rows)
    val off = list.aim?.to ?: t.q
    val want = scrollInto(t.topOf(row), t.topOf(row + 1) - t.topOf(row), t, off, firstDocks)
    if (want == off) return null
    list.freeze()
    return want
}

fun keyTo(to: Int, focus: FocusTrack, list: ListTouch, count: Int, now: Long, press: PressSlots? = null, firstDocks: Boolean = false): Int? {
    focus.set(to, count, now, true)
    press?.focus(to, true, now)
    return keyInto(to, list, firstDocks)
}

fun keyStep(delta: Int, focus: FocusTrack, list: ListTouch, count: Int, now: Long, press: PressSlots? = null, firstDocks: Boolean = false, skip: (Int) -> Boolean = { false }): Int? {
    if (count == 0) return null
    val to = keyRow(focus.row.coerceIn(0, count - 1), delta, count, skip)
    if (to < 0) return if (delta < 0) keyInto(0, list, firstDocks) else null
    return keyTo(to, focus, list, count, now, press, firstDocks)
}

fun keyPage(dir: Int, focus: FocusTrack, list: ListTouch, count: Int, now: Long, press: PressSlots? = null, firstDocks: Boolean = false, skip: (Int) -> Boolean = { false }): Int? {
    if (count == 0) return null
    val t = checkNotNull(list.rows)
    var to = (focus.row + dir * max(1, t.view / max(1, t.pitch))).coerceIn(0, count - 1)
    val skipped = skip(to)
    if (skipped) to = keyRow(to, dir, count, skip).takeIf { it >= 0 } ?: keyRow(to, -dir, count, skip)
    if (skipped && dir < 0 && to == focus.row) return keyInto(0, list, firstDocks)
    if (to < 0 || to == focus.row) return null
    return keyTo(to, focus, list, count, now, press, firstDocks)
}

class FocusTrack {
    var revision by mutableIntStateOf(0)
        private set
    var row = 0
        private set
    private var prev = -1
    private var into = Leg(1f, 1f, 0f, 0f)
    private var intoAt = 0L
    private var out = Leg(0f, 0f, 0f, 0f)
    private var outAt = 0L
    private var kept = -1

    fun attach() {
        revision++
        row = 0
        prev = -1
        kept = -1
        into = Leg(1f, 1f, 0f, 0f)
        out = Leg(0f, 0f, 0f, 0f)
    }

    fun rowAlpha(r: Int, now: Long, focused: Float, other: Float): Float = when (r) {
        row -> lerp(other, focused, into.at((now - intoAt).toFloat()))
        prev -> lerp(other, focused, out.at((now - outAt).toFloat()))
        else -> other
    }

    fun set(r: Int, count: Int, now: Long, animate: Boolean) {
        kept = -1
        if (count == 0) return
        val to = r.coerceIn(0, count - 1)
        if (to == row) return
        revision++
        val a = if (animate) Tok.motion_focusAlpha else 0f
        val at = if (animate) now else LONG_AGO
        val was = into.at((now - intoAt).toFloat())
        prev = row
        out = Leg(was, 0f, 0f, a)
        outAt = at
        into = Leg(0f, 1f, 0f, a)
        intoAt = at
        row = to
    }

    fun setUnpress(r: Int) {
        kept = r
    }

    fun dropUnpress() {
        kept = -1
    }

    fun unpress(count: Int, now: Long): Boolean {
        if (kept < 0) return false
        set(kept, count, now, false)
        into = Leg(1f, 1f, 0f, 0f)
        out = Leg(0f, 0f, 0f, 0f)
        revision++
        return count > 0
    }

    fun afterScroll(count: Int, off: Long, view: Long, pitch: Long, now: Long) =
        set(focusAfterScroll(row, count, off, view, pitch), count, now, false)

    fun afterScroll(t: RowTrack, now: Long) = set(focusAfterScroll(row, t), t.count, now, false)

    fun animating(now: Long): Boolean = now - intoAt < into.end || now - outAt < out.end
}
