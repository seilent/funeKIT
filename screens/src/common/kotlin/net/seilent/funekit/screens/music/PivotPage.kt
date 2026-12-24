package net.seilent.funekit.screens.music

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Chrome
import net.seilent.funekit.kit.touch.Pan
import net.seilent.funekit.kit.touch.Swipe
import kotlin.math.max

abstract class PivotPage(entry: Long, page: PageId) : PageModel(entry, page) {
    abstract val switchDir: Int

    abstract fun canSwitch(d: Int): Boolean

    open fun place(p: Int): Int = p

    open fun step(d: Int): Int = pivot + d

    abstract fun switchTo(p: Int, now: Long): Boolean

    abstract fun land()

    abstract fun motionActive(now: Long): Boolean

    open fun toTop(now: Long): Boolean = false

    abstract fun haltList()

    abstract fun poke()

    open fun unpress(now: Long) {}

    open fun dropUnpress() {}

    internal var pivotDrag = false
}

fun pivotSwitchEnd(): Long = (Tok.motion_pivotOut + max(Tok.motion_pivotRows, Tok.motion_pivotRowFade)).toLong()

fun pivotChromeAt(c: Chrome, now: Long): Long {
    val since = c.since(now) ?: return 0L
    val strip = Tok.motion_pivotStrip.toLong()
    return if (since < strip) now else now - since + strip
}

fun pivotLand(m: PivotPage, chrome: Chrome, now: Long) {
    if (!m.motionActive(now)) return
    m.land()
    chrome.select(m.place(m.pivot))
    m.poke()
}

fun pivotSwitch(m: PivotPage, chrome: Chrome, to: Int, now: Long) {
    if (to == m.pivot) {
        if (m.toTop(now)) m.poke()
        return
    }
    m.haltList()
    if (m.switchTo(to, now)) chrome.switchTo(m.place(m.pivot), now, m.switchDir)
    m.poke()
}

fun pivotDrop(m: PivotPage, chrome: Chrome, now: Long) {
    if (!m.pivotDrag) return
    m.pivotDrag = false
    pivotLand(m, chrome, now)
}

fun pivotBy(s: Swipe): Int = when (s) {
    Swipe.Left -> 1
    Swipe.Right -> -1
    else -> 0
}

fun pivotPan(m: PivotPage, chrome: Chrome, now: () -> Long, ok: () -> Boolean): Pan = object : Pan {
    override fun begin(x: Float, origin: Float, down: Offset): Boolean {
        if (!ok()) return false
        val t = now()
        m.unpress(t)
        pivotLand(m, chrome, t)
        m.pivotDrag = true
        m.poke()
        return true
    }

    override fun drag(x: Float) {}

    override fun end(s: Swipe) {
        if (!m.pivotDrag) return
        m.pivotDrag = false
        val d = pivotBy(s)
        if (d != 0 && m.canSwitch(d)) pivotSwitch(m, chrome, m.step(d), now())
    }
}

fun Modifier.pivotWatch(m: PivotPage, chrome: Chrome, live: Boolean, now: () -> Long): Modifier = if (live) {
    pointerInput(m, chrome) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            pivotLand(m, chrome, now())
        }
    }
} else {
    this
}
