package net.seilent.funekit.screens.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import net.seilent.funekit.core.roundHalfUp
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.ThumbRect
import net.seilent.funekit.kit.motion.Curves
import net.seilent.funekit.kit.motion.lerp
import kotlin.math.abs
import kotlin.math.ceil

private const val MS_PER_S = 1000f

internal class RowTurn(val focus: String?)

internal class RowStep(val at: Float, val alpha: Float, val x: Float)

internal data class RowPose<R>(
    val row: R,
    val look: SettingLook,
    val mix: Float,
    val y: Int,
    val alpha: Float,
    val x: Float,
    val step: RowStep?,
)

internal class RowPoses<R>(val rows: Map<String, RowPose<R>>, val focus: String?, val thumb: ThumbRect?)

private fun ease(ms: Float): Float = Curves.easeOut.at((ms / Tok.motion_listChange).coerceIn(0f, 1f))

private fun slid(off: Int, ms: Float): Int = roundHalfUp(off * (1 - ease(ms)))

private fun level(a: ThumbRect?, b: ThumbRect?): Boolean = a?.y0 == b?.y0 && a?.y1 == b?.y1

internal class RowMove<R : Any>(
    was: RowPoses<R>,
    private val keys: List<String>,
    private val tops: IntArray,
    private val focus: String?,
    px: Int,
    thumb: ThumbRect?,
    private val held: Boolean,
) {
    private val left = was.focus
    private val bar = was.thumb
    private val grown = bar == null && thumb != null
    private val old = keys.map { was.rows[it] }
    private val off = IntArray(keys.size) { i -> old[i]?.let { it.y + px - tops[i] } ?: 0 }
    private val slides = off.any { it != 0 }
    val leaves: List<RowPose<R>> = (was.rows - keys.toSet()).values.map { it.copy(look = it.look.copy(glow = null, edit = false), y = it.y + px) }
    private val out = leaves.maxOfOrNull { ceil(it.alpha * Tok.motion_pivotOut) } ?: 0f
    private val steps = keys.indices.map { i -> old[i].let { if (it == null) RowStep(out + clear(i), 0f, Tok.motion_listChangeShift) else it.step } }
    private val into = steps.getOrNull(keys.indexOf(focus))?.at?.coerceAtLeast(0f) ?: 0f
    private val fades = keys.indices.any { i -> old[i]?.let { if (keys[i] == focus) it.mix < 1f else it.mix > 0f } == true }
    val still = leaves.isEmpty() && steps.all { it == null } && !slides && level(bar, thumb)
    private val end = maxOf(
        if (slides || !level(bar, thumb)) out + Tok.motion_listChange else out,
        steps.maxOfOrNull { s -> if (s == null) 0f else s.at + Tok.motion_listChange } ?: 0f,
        if (fades) into + Tok.motion_focusAlpha else 0f,
    )
    private val shows = steps.minOfOrNull { it?.at ?: Float.MAX_VALUE } ?: Float.MAX_VALUE
    private var ms by mutableFloatStateOf(0f)
    private var last = -1L

    private fun clear(i: Int): Float {
        var w = 0f
        for (r in off.indices) {
            val o = off[r]
            val gap = if (o < 0) tops[r] - tops[i + 1] else tops[i] - tops[r + 1]
            while (o != 0 && gap >= 0 && abs(slid(o, w)) > gap) w++
        }
        return w
    }

    fun stops(covered: Boolean): Boolean = covered && ms <= shows

    fun drawn(now: Long, covered: Boolean): Boolean {
        if (stops(covered)) {
            last = -1L
            return false
        }
        if (last >= 0) return false
        last = now
        return grown
    }

    fun tick(frame: Long, covered: Boolean): Boolean {
        if (stops(covered)) last = -1L
        if (last < 0) return false
        ms = (ms + maxOf(0L, frame - last)).coerceAtMost(end)
        last = frame
        return ms >= end
    }

    fun y(i: Int): Int = tops[i] + slid(off[i], ms - out)

    fun alpha(i: Int): Float = steps[i]?.let { lerp(it.alpha, 1f, ease(ms - it.at)) } ?: 1f

    fun x(i: Int): Float = steps[i]?.let { it.x * (1 - ease(ms - it.at)) } ?: 0f

    fun step(i: Int): RowStep? = steps[i]?.let { RowStep(it.at - ms, it.alpha, it.x) }

    fun leaveAlpha(q: RowPose<R>): Float = (q.alpha - ms / Tok.motion_pivotOut).coerceAtLeast(0f)

    fun leaveX(q: RowPose<R>): Float = q.x - Tok.motion_pivotPaneSpeed * ms / MS_PER_S

    fun mix(i: Int, to: Float, focused: String?): Float {
        val a = old.getOrNull(i)?.mix ?: return to
        if (focused != focus) return to
        val by = if (held) 1f else (ms / Tok.motion_focusAlpha).coerceAtMost(1f)
        return when (keys[i]) {
            focus -> minOf(1f, a + by)
            left -> maxOf(to, minOf(1f, a + by) - ((ms - into) / Tok.motion_focusAlpha).coerceIn(0f, 1f))
            else -> maxOf(to, a - by)
        }
    }

    fun thumb(to: ThumbRect?): ThumbRect? {
        val e = ms - out
        if (bar == null || to == null) return if (e > 0) to else bar
        return ThumbRect(to.x0, to.y0 + slid(bar.y0 - to.y0, e), to.x1, to.y1 + slid(bar.y1 - to.y1, e))
    }

    fun rowAt(c: Int): Int = keys.indices.firstOrNull { i -> alpha(i) > 0f && c - y(i) in 0 until tops[i + 1] - tops[i] } ?: -1
}
