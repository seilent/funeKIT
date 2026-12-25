package net.seilent.funekit.drive

import android.os.SystemClock
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.seilent.funekit.screens.host.VOLUME
import net.seilent.funekit.screens.host.volumeSeekInk
import net.seilent.funekit.screens.music.nowplaying.NP_ID

private const val RING = 4096
private const val EVENT_CHARS = 64
private const val ON = "on"
private const val OFF = "off"
private const val READ = "read"
private const val PLACE = "place"

private class Ev(val t: Long, val e: String, val s: String)

private data class TraceLook(
    val turn: String?,
    val overlay: String?,
    val returned: Long,
    val away: Boolean,
    val shown: Boolean,
    val player: String?,
    val track: Boolean,
    val menu: Int?,
)

internal object Trace {
    private val ring = ArrayDeque<Ev>()
    private var dropped = 0
    private var job: Job? = null

    fun add(e: String, s: String, t: Long) {
        if (job == null) return
        if (ring.size == RING) {
            ring.removeFirst()
            dropped++
        }
        ring.addLast(Ev(t, e, s))
    }

    fun call(c: Call, words: String): String {
        val t = words.split(' ').filter { it.isNotEmpty() }
        when (t.getOrNull(0)) {
            ON -> start()
            OFF -> {
                job?.cancel()
                job = null
            }
            READ -> return readPage(c, pageOf(t.getOrNull(1).orEmpty()))
            else -> throw Refusal("$UNKNOWN trace")
        }
        return json { epoch(c) }
    }

    private fun look(b: Bound?): TraceLook? {
        val h = b?.host ?: return null
        val s = h.stack
        val i = h.idle
        val m = h.music?.let { read(it) }
        return TraceLook(s?.turn?.kind?.name, s?.overlay?.kind?.name?.lowercase(), i?.returned ?: Long.MIN_VALUE, i?.away ?: true, i?.shown == true, m?.player, m?.npHasTrack == true, h.menu?.version)
    }

    private fun start() {
        job?.cancel()
        ring.clear()
        dropped = 0
        job = (Drive.main ?: throw Refusal(NO_HOST)).launch {
            var was: TraceLook? = null
            launch {
                var last: Long? = null
                var page: String? = null
                var plate: String? = null
                while (true) {
                    val l = Drive.bound?.host?.idle?.last
                    if (l != null && l != last) add("last", l.toString(), SystemClock.uptimeMillis())
                    last = l
                    val m = Drive.bound?.host?.music
                    val np = m?.npDrawn?.times?.left
                    if (np != null && np != page) add(PLACE, "$NP_ID $np", SystemClock.uptimeMillis())
                    page = np
                    val vol = m?.volumeSeekInk()?.seekLeft?.text
                    if (vol != null && vol != plate) add(PLACE, "$VOLUME $vol", SystemClock.uptimeMillis())
                    plate = vol
                    withTimeoutOrNull(TICK_MS) { withFrameMillis { } }
                }
            }
            snapshotFlow { look(Drive.bound) }.collect { now ->
                val t = SystemClock.uptimeMillis()
                val p = was
                if (now != null) {
                    if (p == null || p.turn != now.turn) add("turn", now.turn ?: NONE, t)
                    if (p == null || p.overlay != now.overlay) add("overlay", now.overlay ?: NONE, t)
                    if (p == null || p.returned != now.returned) add("returned", now.returned.toString(), t)
                    if (p == null || p.away != now.away) add(AWAY, now.away.toString(), t)
                    if (p == null || p.shown != now.shown) add("shown", now.shown.toString(), t)
                    if (p == null || p.player != now.player || p.track != now.track) add("player", "${now.player ?: NONE} ${now.track}", t)
                    if (p == null || p.menu != now.menu) add("menu", now.menu?.toString() ?: NONE, t)
                } else if (p != null) {
                    add(NO_HOST, "", t)
                }
                was = now
            }
        }
    }

    private fun readPage(c: Call, page: Int): String {
        val all = paged(ring.toList()) { EVENT_CHARS + it.e.length + it.s.length }
        val evs = all.getOrNull(page) ?: throw Refusal("$UNKNOWN page $page")
        return json {
            epoch(c)
            name("page").value(page)
            name("pages").value(all.size)
            name("dropped").value(dropped)
            name("events")
            beginArray()
            for (e in evs) {
                beginObject()
                name("t").value(e.t)
                name("e").value(e.e)
                name("s").value(e.s)
                endObject()
            }
            endArray()
        }
    }
}
