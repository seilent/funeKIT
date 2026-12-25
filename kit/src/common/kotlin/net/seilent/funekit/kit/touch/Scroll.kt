package net.seilent.funekit.kit.touch

import androidx.compose.animation.core.FloatDecayAnimationSpec
import net.seilent.funekit.kit.motion.Curves
import net.seilent.funekit.kit.motion.lerp
import net.seilent.funekit.core.msToNanos
import net.seilent.funekit.core.nanosToMs
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.px
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign

private const val MS_PER_S = 1000f
private const val SAMPLES = 32
private const val NO_TIME = Long.MIN_VALUE
private const val TWO = 2
private const val QP_FLING_STOP = 33f
private const val RISE = 3600.0

private class Ms(val keep: Float, val travel: Float)

private fun oneMs(k: Double): Ms {
    val f = exp(-k / MS_PER_S)
    return Ms(f.toFloat(), ((1 - f) / k).toFloat())
}

private val listDecay = MS_PER_S / Tok.motion_flingTick * -ln(Tok.motion_listFlingRetention.toDouble())
private val coastDecay = MS_PER_S / Tok.motion_flingTick * -ln(Tok.motion_listFlingHardRetention.toDouble())
private val rise = RISE * -ln(1 - Tok.motion_listFlingOnsetStep.toDouble())
private val easeMs = ((listDecay - coastDecay) / rise * MS_PER_S).toInt()
private val hardMs = oneMs(coastDecay)
private val ease = Array(easeMs + 1) { oneMs(listDecay - rise * it / MS_PER_S) }

enum class Kind { List, Quickplay, Grid }

enum class Edge { Follow, Lead }

sealed interface Fling {
    data object Board : Fling

    class Platform internal constructor(val decay: FloatDecayAnimationSpec, val cap: Float) : Fling
}

interface Track {
    val canMove: Boolean
    val max: Int get() = 0

    fun by(delta: Float): Float

    fun atEnd(forward: Boolean): Boolean
}

class Velocity(private val windowMs: Long) {
    private val ms = ArrayDeque<Long>()
    private val y = ArrayDeque<Float>()

    fun add(t: Long, v: Float) {
        while (ms.size > 1 && ms[1] < t - TWO * windowMs) {
            ms.removeFirst()
            y.removeFirst()
        }
        if (ms.size == SAMPLES) {
            ms.removeFirst()
            y.removeFirst()
        }
        ms.addLast(t)
        y.addLast(v)
    }

    private fun moved(): Int {
        var e = ms.size - 1
        while (e > 0 && y[e] == y[e - 1]) e--
        return e
    }

    fun movedAt(): Long = if (ms.isEmpty()) 0L else ms[moved()]

    fun lastAt(): Long = if (ms.isEmpty()) 0L else ms.last()

    fun stilled(): Boolean = moved() < ms.size - TWO

    fun perS(): Float {
        val e = moved()
        if (e < 1 || ms.last() - ms[e] > TWO * windowMs) return 0f
        val lt = ms[e]
        val at = lt - windowMs
        var tAt = ms.first()
        var yAt = y.first()
        if (tAt < at) {
            for (i in 0 until e) {
                if (ms[i] <= at && ms[i + 1] >= at) {
                    yAt = if (ms[i + 1] > ms[i]) y[i] + (y[i + 1] - y[i]) * (at - ms[i]) / (ms[i + 1] - ms[i]) else y[i]
                    tAt = at
                    break
                }
            }
        }
        val dt = lt - tAt
        if (dt <= 0) return 0f
        return (y[e] - yAt) * MS_PER_S / dt
    }
}

class Scroll(
    val kind: Kind,
    touchPpu: Float,
    stdPpu: Float,
    ppu: Float,
    private val track: Track,
    coast: FloatDecayAnimationSpec? = null,
    private val edge: Edge = Edge.Follow,
    fling: Fling = Fling.Board,
) {
    private val form = fling as? Fling.Platform
    private val curve = form?.decay ?: coast
    private val retention = when (kind) {
        Kind.List -> Tok.motion_listFlingRetention
        Kind.Quickplay -> Tok.motion_qpFlingRetention
        Kind.Grid -> Tok.motion_flingRetention
    }
    private val k = MS_PER_S / Tok.motion_flingTick * -ln(retention)
    private val stop = px(
        when (kind) {
            Kind.List -> Tok.motion_listFlingStop
            Kind.Quickplay -> QP_FLING_STOP
            Kind.Grid -> Tok.flingStop
        },
        touchPpu,
    ).toFloat()
    private val min = px(Tok.flingMin, touchPpu).toFloat()
    private val cap = form?.cap ?: px(Tok.flingCap, touchPpu).toFloat()
    private val room = px(Tok.motion_overscrollCap, stdPpu).toFloat()
    private val deep = px(Tok.motion_overscrollCapList, stdPpu).toFloat()
    private val shallow = px(Tok.motion_overscrollBackDepth, stdPpu).toFloat()
    private val land = Tok.motion_overscrollLand * ppu
    private val maxStep = Tok.motion_flingMaxStep.toLong()
    private val window = Tok.motion_flingWindow.toLong()
    private val knee = px(Tok.motion_listFlingKnee, touchPpu).toFloat()

    var over = 0f
        private set
    var v = 0f
        private set
    var flinging = false
        private set
    var returning = false
        private set
    var dragging = false
        private set

    private var raw = 0f
    private var finger = 0f
    private var last = NO_TIME
    private var v0 = 0f
    private var clock = 0L
    private var pos = 0f
    private var end = 0L
    private var past = false
    private var pull: Float? = null
    private var held = 0f
    private var sink = 0f
    private var sinkIn = 0f
    private var backAt = NO_TIME
    private var ago = 0f
    private var edgeAt = 0
    private var easeFrom = 0f
    private var easeAt = NO_TIME
    private var fromMove = false
    private var coastMs = 0
    private var easeLeft = 0

    val moving: Boolean get() = flinging || returning

    private fun lead(v: Float): Float = min(abs(v) * Tok.motion_overscrollLead / MS_PER_S, room)

    fun keep(dt: Float): Float = retention.pow(dt / Tok.motion_flingTick)

    fun travel(dt: Float): Float = (1 - keep(dt)) / k

    private fun nanos(ms: Long): Long = msToNanos(ms)

    private fun ends() = kind != Kind.Grid && track.canMove

    fun flingVelocity(fingerV: Float): Float {
        if (form == null && abs(fingerV) < min) return 0f
        if (form != null && abs(fingerV) <= 1f) return 0f
        return -fingerV.coerceIn(-cap, cap)
    }

    fun grab(at: Long): Boolean {
        if (kind == Kind.List) {
            loose()
            if (returning) return abs(over) > room || backAt != NO_TIME && at - backAt + ago < sinkIn
        }
        val c = curve
        val fast = flinging && when {
            c != null -> abs(c.getVelocityFromNanos(nanos(max(0L, clock + at - last)), 0f, v0)) >= min
            at < last -> abs(v) >= min * keep((last - at).toFloat())
            else -> abs(v) * keep((at - last).toFloat()) >= min
        }
        halt()
        return fast
    }

    fun halt() {
        over = 0f
        freeze()
    }

    fun freeze() {
        returning = false
        past = false
        pull = null
        easeAt = NO_TIME
        dragging = false
        flinging = false
        fromMove = false
        v = 0f
        coastMs = 0
        easeLeft = 0
    }

    fun loose() {
        if (over != 0f && !returning && !dragging) back(over, NO_TIME)
    }

    internal fun hold(depth: Float) {
        over = depth
        edgeAt = track.max
    }

    private fun back(depth: Float, at: Long, ago: Float = 0f, sinkIn: Float = 0f) {
        over = depth
        sink = depth
        this.sinkIn = sinkIn
        this.ago = ago
        backAt = at
        last = at
        edgeAt = track.max
        returning = depth != 0f
    }

    fun begin(y: Float) {
        val lead = returning && edge == Edge.Lead
        if (!lead) freeze()
        past = lead
        pull = if (lead) abs(over) else null
        held = abs(over)
        raw = over
        finger = y
        dragging = true
    }

    fun drag(y: Float, fingerV: Float = 0f) {
        var rest = finger - y
        finger = y
        if (raw != 0f && rest != 0f && rest.sign != raw.sign) {
            val take = min(abs(rest), abs(raw)) * rest.sign
            raw += take
            rest -= take
        }
        if (rest != 0f) {
            val used = track.by(rest)
            if (track.atEnd(rest > 0f)) raw += rest - used
        }
        val r = if (ends()) max(room, held) else held
        if (edge == Edge.Follow || r == 0f) {
            over = raw.coerceIn(-r, r)
            held = abs(over)
            return
        }
        if (raw == 0f) {
            over = 0f
            returning = false
            past = false
            pull = null
            return
        }
        if (past) {
            if (pull != null) pull = abs(raw)
            return
        }
        past = true
        back(lead(fingerV) * raw.sign, NO_TIME)
    }

    private fun letGo() {
        val p = pull
        if (returning && p != null && p <= abs(over)) back(over, NO_TIME)
        dragging = false
        past = false
        pull = null
    }

    fun endDrag() {
        if (!dragging) return
        letGo()
        loose()
    }

    fun release(now: Long, fingerV: Float) {
        if (past) {
            letGo()
            return
        }
        freeze()
        if (over != 0f) {
            back(over, now)
            if (kind == Kind.Quickplay) {
                easeFrom = over
                easeAt = now
            }
            return
        }
        val pv = flingVelocity(if (kind == Kind.Quickplay) fingerV * Tok.motion_qpFlingScale else fingerV)
        if (form == null && abs(pv) < stop) return
        if (form != null && pv == 0f) return
        v = pv
        last = now
        flinging = true
        if (kind == Kind.List && curve == null) {
            var n = 0
            var s = abs(pv)
            while (s > knee) {
                s *= hardMs.keep
                n++
            }
            coastMs = max(0, n - easeMs)
            easeLeft = min(n, easeMs)
        }
        val c = curve ?: return
        v0 = pv
        clock = 0L
        pos = 0f
        end = nanosToMs(c.getDurationNanos(0f, pv))
    }

    fun release(now: Long, vel: Velocity) {
        val at = vel.movedAt()
        release(now, vel.perS())
        if (!flinging || curve != null || vel.stilled() || at > now || vel.lastAt() - at > window) return
        last = at
        fromMove = true
    }

    private fun hit(delta: Float, dt: Long, now: Long, left: Long = 0L): Boolean {
        val used = track.by(delta)
        if (abs(used) >= abs(delta) || !track.atEnd(delta > 0f)) return false
        val speed = abs(v)
        freeze()
        if (!ends()) return true
        if (kind == Kind.List) {
            cross(speed, delta.sign, now, left + dt * (delta - used) / delta)
        } else {
            back(lead(speed) * delta.sign, now)
        }
        return true
    }

    private fun cross(speed: Float, side: Float, now: Long, ago: Float) {
        val depth = min(speed * Tok.motion_overscrollLeadList / MS_PER_S, deep)
        if (depth == 0f) return
        back(depth * side, now, ago, TWO * depth * MS_PER_S / speed)
        stepBack(now)
    }

    private fun backMs(): Float {
        val p = ((abs(sink) - shallow) / (deep - shallow)).coerceIn(0f, 1f)
        return lerp(Tok.motion_overscrollBackShort, Tok.motion_overscrollBackLong, p)
    }

    private fun stepBack(now: Long) {
        if (backAt == NO_TIME) backAt = now
        val t = max(0f, now - backAt + ago)
        val sinks = t < sinkIn
        var d = if (sinks) sink * Curves.easeOut.at(t / sinkIn) else sink * (1 - Curves.cubicOut.at((t - sinkIn) / backMs()))
        pull?.let { d = d.coerceIn(-it, it) }
        if (!sinks && abs(d) < land) d = 0f
        over = d
        returning = sinks || d != 0f
    }

    internal fun fit() {
        if (over == 0f || dragging || kind != Kind.List) return
        val was = over
        if (!track.atEnd(over > 0f)) {
            over -= track.by(over)
        } else if (over > 0f && track.max < edgeAt) {
            over = min(over + edgeAt - track.max, deep)
        }
        edgeAt = track.max
        if (over == was || !returning) return
        returning = false
        loose()
    }

    fun step(now: Long): Boolean {
        if (returning && easeAt != NO_TIME) {
            val e = (now - easeAt).toFloat() / Tok.motion_overscrollReleaseQp
            over = if (e >= 1f) 0f else easeFrom * (1 - Curves.sine.at(e.coerceAtLeast(0f)))
            returning = over != 0f
            if (!returning) easeAt = NO_TIME
            return true
        }
        if (returning && kind == Kind.List) {
            fit()
            if (returning) stepBack(now)
            return true
        }
        if (returning) {
            var dt = if (last == NO_TIME) 0L else max(0L, now - last)
            last = now
            var d = over
            while (dt > 0 && abs(d) >= land) {
                d *= exp(-min(dt, maxStep) / Tok.motion_overscrollBackQp)
                dt -= maxStep
            }
            over = if (abs(d) < land) 0f else d
            returning = over != 0f
            return true
        }
        if (!flinging) return false
        val c = curve
        if (c != null) {
            val dt = if (form == null) (now - last).coerceIn(0L, maxStep) else max(0L, now - last)
            last = now
            if (dt == 0L) return true
            clock += dt
            val p = c.getValueFromNanos(nanos(clock), 0f, v0)
            val delta = p - pos
            pos = p
            if (hit(delta, dt, now)) return true
            v = c.getVelocityFromNanos(nanos(clock), 0f, v0)
            if (clock >= end) halt()
            return true
        }
        var span = (now - last).coerceIn(0L, if (fromMove) window + maxStep else maxStep)
        last = now
        fromMove = false
        while (span > 0) {
            var dt = 1L
            val d: Float
            val nv: Float
            if (coastMs > 0 || easeLeft > 0) {
                val m = if (coastMs > 0) hardMs else ease[easeLeft]
                if (coastMs > 0) coastMs-- else easeLeft--
                d = v * m.travel
                nv = v * m.keep
            } else {
                dt = min(span, maxStep)
                d = v * travel(dt.toFloat())
                nv = v * keep(dt.toFloat())
            }
            span -= dt
            if (hit(d, dt, now, span)) return true
            v = nv
            if (abs(v) < stop) {
                halt()
                return true
            }
        }
        return true
    }
}
