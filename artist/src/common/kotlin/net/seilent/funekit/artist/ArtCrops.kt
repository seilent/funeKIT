package net.seilent.funekit.artist

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import net.seilent.funekit.core.Paths
import net.seilent.funekit.core.Tsv

class ArtCrops(private val file: String? = null, private val log: (String) -> Unit = {}) : SynchronizedObject() {
    private class Line(val key: String, val id: String, val at: Long, val x: Int, val y: Int) {
        fun of(p: ArtPicks.Pick) = key == p.key && id == p.id && at == p.at
    }

    private val lines = ArrayList<Line>()
    var skipped = 0
        private set

    init {
        load()
    }

    fun get(p: ArtPicks.Pick): Pair<Int, Int>? = synchronized(this) { if (p.kind != ArtPicks.IMAGE) null else lines.firstOrNull { it.of(p) }?.let { it.x to it.y } }

    fun set(p: ArtPicks.Pick, point: Pair<Int, Int>?) {
        synchronized(this) {
            lines.removeAll { it.of(p) }
            if (point != null) lines += Line(p.key, p.id, p.at, point.first, point.second)
        }
    }

    fun drop(p: ArtPicks.Pick) {
        synchronized(this) {
            lines.removeAll { it.of(p) }
        }
    }

    fun encode(): String = synchronized(this) {
        buildString {
            for (l in lines) {
                append(listOf("crop", l.key, l.id, l.at.toString(), l.x.toString(), l.y.toString()).joinToString("\t") { Tsv.escape(it) })
                append('\n')
            }
        }
    }

    fun save() {
        synchronized(this) {
            val f = file ?: return
            val text = encode()
            Paths.parent(f)?.let { fs.mkdirs(it) }
            syncedWrite(f, text, Paths.parent(f) ?: ".", {})
        }
    }

    private fun load() {
        synchronized(this) {
            val f = file ?: return
            if (!fs.isFile(f)) return
            for (l in readLines(f)) {
                if (l.isBlank()) continue
                val p = l.split('\t').map { Tsv.unescape(it) }
                val at = p.getOrNull(3)?.toLongOrNull()
                val x = p.getOrNull(4)?.toIntOrNull()?.takeIf { it in 0..PER_MILLE }
                val y = p.getOrNull(5)?.toIntOrNull()?.takeIf { it in 0..PER_MILLE }
                if (p[0] == "crop" && p.size == FIELDS && at != null && x != null && y != null) {
                    lines += Line(p[1], p[2], at, x, y)
                } else {
                    skipped++
                    log("artcrop skipped line of ${l.length}")
                }
            }
        }
    }

    private companion object {
        const val FIELDS = 6
        const val PER_MILLE = 1000
    }
}
