package net.seilent.funekit.drive

import android.os.Looper
import android.os.SystemClock
import android.util.JsonWriter
import android.view.Choreographer
import androidx.compose.ui.geometry.Offset
import androidx.core.os.HandlerCompat
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.Hit
import net.seilent.funekit.kit.touch.TouchPhase
import net.seilent.funekit.kit.touch.TouchWatch

private const val KEEP = 64
private const val NEAR_PX = 2f
private const val MISSED = "missed"
private const val DOWN = "down"
private const val UP = "up"
private const val CANCEL = "cancel"
private const val NOT_SEEN = "not-seen"
private const val LIST_GONE = "list-gone"
private const val CATCH_LATE_MS = 2000L
private const val NS_PER_MS = 1_000_000L

internal class Seen(val held: Boolean, val last: Long, val returned: Long, val photo: Boolean?)

internal class Again(val at: Offset, val list: String, val ms: Long, val end: String)

internal class ListSeen(val at: Long, val list: Arbiter.ListRead)

internal open class Aimed(val seq: Int, val at: Offset, val expect: String, val ok: Set<String>, val quiet: Boolean) {
    var down: String? = null
    var downAt = 0L
    var end: String? = null
    var endAt = 0L
    var atDown: Seen? = null
    var atEnd: Seen? = null
    var next: Caught? = null
    val done = CompletableDeferred<Unit>()
}

internal class Caught(val first: Aimed, val to: Again) : Aimed(first.seq + 1, to.at, to.list, emptySet(), false) {
    var before: ListSeen? = null
    var after: ListSeen? = null
    val read = CompletableDeferred<Unit>()

    fun miss(): String? {
        val d = down
        return when {
            first.down != first.expect -> "first ${first.down ?: NONE}"
            first.end != UP -> "first end ${first.end ?: NONE}"
            d == null -> NOT_SEEN
            d.startsWith(MISSED) || d == HIT_NONE -> d
            before == null || after == null -> LIST_GONE
            end != to.end -> "end ${end ?: NONE}"
            else -> null
        }
    }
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
    private val main = HandlerCompat.createAsync(Looper.getMainLooper())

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

    fun arm(seq: Int, at: Offset, expect: String, ok: Set<String>, quiet: Boolean, again: Again? = null) {
        armed?.done?.complete(Unit)
        val r = Aimed(seq, at, expect, ok, quiet)
        armed = r
        aims[seq] = r
        lastSeq = seq
        again?.let {
            val c = Caught(r, it)
            r.next = c
            aims[c.seq] = c
            lastSeq = c.seq
        }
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
                val met = if (r is Caught) read(r) != null else s == r.expect || hit == null
                r.down = if (met) s else "$MISSED ${hit?.let(::hitId) ?: list ?: NONE}"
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
        armed = r.next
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
        r.next?.let {
            it.before = look(it, uptime)
            follow(it)
        }
    }

    private fun read(r: Caught): Arbiter.ListRead? =
        Drive.bound?.host?.arbiter?.listRead(r.at)?.takeIf { it.name == r.to.list }

    private fun look(r: Caught, at: Long): ListSeen? = read(r)?.let { ListSeen(at, it) }

    private fun follow(r: Caught) {
        Choreographer.getInstance().postFrameCallback { ns ->
            val landed = r.down != null
            main.post {
                val l = look(r, ns / NS_PER_MS)
                val late = SystemClock.uptimeMillis() > r.first.endAt + r.to.ms + CATCH_LATE_MS
                when {
                    landed -> r.after = l
                    r.down == null -> r.before = l
                }
                if (landed || r.down == null && (late || armed !== r)) {
                    if (armed === r) armed = null
                    r.read.complete(Unit)
                } else {
                    follow(r)
                }
            }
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
        withTimeoutOrNull(bound) {
            r.done.await()
            (r as? Caught)?.read?.await()
        }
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
            if (r is Caught) {
                name("before")
                listJson(r.before)
                name("after")
                listJson(r.after)
                name("miss").value(r.miss())
            }
            epoch(c)
        }
    }

    private fun JsonWriter.listJson(s: ListSeen?) {
        if (s == null) {
            nullValue()
            return
        }
        beginObject()
        name("at").value(s.at)
        name("row").value(s.list.row)
        name("sub").value(s.list.sub)
        name("over").value(s.list.over.toDouble())
        name("returning").value(s.list.returning)
        endObject()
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
