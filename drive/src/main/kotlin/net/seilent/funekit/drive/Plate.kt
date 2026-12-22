package net.seilent.funekit.drive

import net.seilent.funekit.screens.host.PlateMove

private const val RING = 1024
private const val MOVE_CHARS = 256
private const val ON = "on"
private const val OFF = "off"
private const val READ = "read"

private class Logged(val seq: Long, val m: PlateMove)

internal object Plate {
    private val ring = ArrayDeque<Logged>()
    private var dropped = 0
    private var seq = 0L
    private var on = false

    fun add(m: PlateMove) {
        if (!on) return
        if (ring.size == RING) {
            ring.removeFirst()
            dropped++
        }
        ring.addLast(Logged(++seq, m))
    }

    fun call(c: Call, b: Bound, words: String): String {
        val t = words.split(' ').filter { it.isNotEmpty() }
        when (t.getOrNull(0)) {
            ON -> {
                val m = b.host.music ?: throw Refusal(NO_HOST)
                ring.clear()
                dropped = 0
                on = true
                m.plateLog = ::add
            }
            OFF -> {
                on = false
                b.host.music?.plateLog = null
            }
            READ -> return readPage(c, pageOf(t.getOrNull(1).orEmpty()))
            else -> throw Refusal("$UNKNOWN plate ${t.joinToString(" ")}".trimEnd())
        }
        return json {
            epoch(c)
            name("seq").value(seq)
        }
    }

    private fun readPage(c: Call, page: Int): String {
        val all = paged(ring.toList()) { MOVE_CHARS }
        val moves = all.getOrNull(page) ?: throw Refusal("$UNKNOWN page $page")
        return json {
            epoch(c)
            name("page").value(page)
            name("pages").value(all.size)
            name("dropped").value(dropped)
            name("moves")
            beginArray()
            for (e in moves) {
                val m = e.m
                beginObject()
                name("seq").value(e.seq)
                name("kind").value(m.kind.name.lowercase())
                name("t").value(m.t)
                name("stroke").value(m.stroke)
                name("y").value(m.y?.toDouble())
                name("act").value(m.act?.name?.lowercase())
                name("step").value(m.step)
                name("stride").value(m.stride)
                name("d").value(m.d)
                name("stepped")
                m.stepped?.let { value(it) } ?: nullValue()
                name("level").value(m.level)
                name("number").value(m.number)
                name("shown").value(m.shown)
                name("keep").value(m.keep)
                name("drag").value(m.drag)
                name("sets").value(m.sets)
                endObject()
            }
            endArray()
        }
    }
}
