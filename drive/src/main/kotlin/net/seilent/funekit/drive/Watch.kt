package net.seilent.funekit.drive

import android.os.SystemClock
import android.util.JsonWriter
import android.view.Choreographer
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.Hit
import net.seilent.funekit.kit.touch.TouchPhase
import net.seilent.funekit.kit.touch.TouchWatch
import kotlin.math.abs

private const val KEEP = 64
private const val NEAR_PX = 2f
private const val MISSED = "missed"
private const val DOWN = "down"
private const val UP = "up"
private const val CANCEL = "cancel"

internal class Seen(val held: Boolean, val last: Long, val returned: Long, val photo: Boolean?)

internal class Aimed(val seq: Int, val at: Offset, val expect: String, val ok: Set<String>, val quiet: Boolean) {
    var down: String? = null
    var downAt = 0L
    var end: String? = null
    var endAt = 0L
    var atDown: Seen? = null
    var atEnd: Seen? = null
    val done = CompletableDeferred<Unit>()
}

internal object Watch : TouchWatch {
    var downs = 0
        private set
    var lastSeq = 0
        private set
    private var armed: Aimed? = null
    private val aims = LinkedHashMap<Int, Aimed>()
    private val live = LinkedHashMap<Long, Aimed>()
    internal val lastLive: Aimed? get() = live.values.lastOrNull()
    private val owned = LinkedHashMap<Pair<Long, Long>, Took>()

    private class Took(val r: Aimed?, val t: Long) {
        var hit: Hit? = null
    }

    fun hook(a: Arbiter?) {
        if (a != null && a.watch !== this) a.watch = this
    }

    fun unhook(a: Arbiter?) {
        if (a?.watch === this) a.watch = null
    }

    fun clear() {
        armed?.done?.complete(Unit)
        armed = null
        live.clear()
        owned.clear()
    }

    fun arm(seq: Int, at: Offset, expect: String, ok: Set<String>, quiet: Boolean) {
        armed?.done?.complete(Unit)
        val r = Aimed(seq, at, expect, ok, quiet)
        armed = r
        aims[seq] = r
        lastSeq = seq
        while (aims.size > KEEP) aims.remove(aims.keys.first())
    }

    fun ended(seq: Int): Boolean = aims[seq]?.end != null || seq <= lastSeq && seq !in aims

    override fun seen(phase: TouchPhase, hit: Hit?, at: Offset, downAt: Long, uptime: Long) {
        val list = if (hit == null) Drive.bound?.host?.arbiter?.listName(at) else null
        val s = hitWord(hit, list)
        val t = if (phase == TouchPhase.Cancel) SystemClock.uptimeMillis() else uptime
        Trace.add(phase.name.lowercase(), s, t)
        when (phase) {
            TouchPhase.Down -> down(at, downAt)?.let { r ->
                r.down = if (s == r.expect || hit == null) s else "$MISSED ${hitId(hit)}"
                live[downAt] = r
                while (live.size > KEEP) live.remove(live.keys.first())
            }
            TouchPhase.Up, TouchPhase.Cancel -> live.remove(downAt)?.let { end(it, phase, t) }
        }
    }

    fun own(phase: TouchPhase, at: Offset, downAt: Long, pointer: Long, uptime: Long) {
        val k = downAt to pointer
        if (phase == TouchPhase.Down) {
            val b = Drive.bound ?: return
            if (!ownCounts(b)) return
            owned[k] = Took(down(at, downAt), uptime)
            while (owned.size > KEEP) owned.remove(owned.keys.first())
            return
        }
        val o = owned.remove(k) ?: return
        if (o.hit == null) {
            Trace.add(DOWN, HIT_NONE, o.t)
            o.r?.let { it.down = if (it.quiet) it.expect else HIT_NONE }
        }
        Trace.add(phase.name.lowercase(), o.hit?.let { hitWord(it, null) } ?: HIT_NONE, uptime)
        o.r?.let { end(it, phase, uptime) }
    }

    fun took(tag: String, downAt: Long?, pointer: Long?) {
        val o = owned.entries.lastOrNull { (k, _) -> (downAt == null || k.first == downAt) && (pointer == null || k.second == pointer) }?.value
        if (o == null || o.hit != null) return
        val h = hitOf(tagId(tag))
        val s = hitWord(h, null)
        o.hit = h
        Trace.add(DOWN, s, o.t)
        o.r?.let { it.down = if (s == it.expect || h.target in it.ok) it.expect else "$MISSED ${hitId(h)}" }
    }

    private fun down(at: Offset, downAt: Long): Aimed? {
        downs++
        val r = armed ?: return null
        if (abs(at.x - r.at.x) > NEAR_PX || abs(at.y - r.at.y) > NEAR_PX) return null
        armed = null
        r.downAt = downAt
        later { r.atDown = seen() }
        return r
    }

    private fun end(r: Aimed, phase: TouchPhase, uptime: Long) {
        r.end = if (phase == TouchPhase.Up) UP else CANCEL
        r.endAt = uptime
        later {
            r.atEnd = seen()
            r.done.complete(Unit)
        }
    }

    private fun later(f: () -> Unit) = Choreographer.getInstance().postFrameCallback { f() }

    private fun seen(): Seen? = Drive.bound?.host?.let { h -> h.idle?.let { Seen(it.held, it.last, it.returned, h.photoSettled()) } }

    suspend fun resolved(c: Call, words: String): String {
        val t = words.split(' ').filter { it.isNotEmpty() }
        val seq = t.getOrNull(0)?.toIntOrNull() ?: throw Refusal("$UNKNOWN seq")
        val bound = t.getOrNull(1)?.toLongOrNull() ?: throw Refusal("$UNKNOWN bound")
        if (bound > MAX_WAIT) throw Refusal(BAD_BOUND)
        val r = aims[seq] ?: throw Refusal("$UNKNOWN seq $seq")
        withTimeoutOrNull(bound) { r.done.await() }
        if (armed === r) armed = null
        return json {
            name("seq").value(seq)
            name("down").value(r.down ?: NONE)
            name("downAt").value(r.downAt)
            name("end").value(r.end ?: NONE)
            name("endAt").value(r.endAt)
            name("atDown")
            seenJson(r.atDown)
            name("atEnd")
            seenJson(r.atEnd)
            epoch(c)
        }
    }

    private fun JsonWriter.seenJson(s: Seen?) {
        if (s == null) {
            nullValue()
            return
        }
        beginObject()
        name("held").value(s.held)
        name("last").value(s.last)
        uptime("returned", s.returned)
        name("photoSettled")
        s.photo?.let { value(it) } ?: nullValue()
        endObject()
    }
}
