package net.seilent.funekit.screens.music.nowplaying

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntRect
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.Lights
import net.seilent.funekit.kit.Word
import net.seilent.funekit.kit.WordSeg
import net.seilent.funekit.kit.box
import net.seilent.funekit.kit.penPx
import net.seilent.funekit.kit.word
import kotlin.math.max
import kotlin.math.min

internal const val RISES = 8
private const val SLACK_MS = 2L
private const val A256 = 256f
private const val FULL = 255f
private const val HALF = 0.5f

private fun byteOf(level: Int): Int = (level / A256 * FULL + HALF).toInt()

private fun joinedOver(w: Word, x: Float, box: Rect, x0: Int, x1: Int): Boolean? {
    for (s in w.joined) {
        val from = s.left(x, box)
        val to = s.right(x, box)
        if (x1 <= from || x0 >= to) continue
        return if (from <= x0 && x1 <= to) true else null
    }
    return false
}

private class RiseRun(val light: LyricLight, val seg: WordSeg, val box: IntRect, val joined: Boolean) {
    val from: Long = light.riseFrom(seg.word)
}

internal class LyricLast {
    var rise: Rise? = null
    var stands = false
    var seen = false
    var lit: LyricView = LyricView.Blank
}

internal class Rise(private val lights: Lights) {
    private var ink: LyricsInk? = null
    private var column: LyricView.Column? = null
    private var open = false
    private var from = 0L
    private var until = 0L
    private var runs: List<RiseRun> = emptyList()
    private var levels = IntArray(0)

    private fun keep(k: LyricsInk?, v: LyricView.Column?) {
        ink = k
        column = v
        open = false
        runs = emptyList()
    }

    fun none() = keep(null, null)

    fun drew(k: LyricsInk, v: LyricView.Column): Boolean = ink === k && column == v

    fun holds(k: LyricsInk, v: LyricView.Column): Boolean {
        val c = column
        if (ink !== k || c == null || c.from != v.from || c.to != v.to || c.p != v.p) return false
        return open && v.at >= from && v.at < until
    }

    fun record(d: DrawScope, k: LyricsInk, v: LyricView.Column, rows: List<LyricRowDraw>, stands: Boolean): Boolean {
        keep(k, v)
        if (!stands || !with(lights) { d.ready() }) return false
        val own = ArrayList<RiseRun>()
        var end = Long.MAX_VALUE
        for (r in rows) {
            val l = r.light
            if (l == null || r.y1 <= r.y0 || r.x1 <= r.x0) continue
            if (l.out != null) {
                if (v.at >= outTo(l.out)) continue
                end = min(end, l.out)
            }
            end = min(end, rising(r, l, v.at, own))
        }
        own.sortBy { it.from }
        if (own.size > RISES) end = min(end, own[RISES].from)
        if (end <= v.at) return false
        runs = own.take(RISES)
        levels = IntArray(runs.size)
        from = v.at - SLACK_MS
        until = end
        open = true
        return true
    }

    private fun rising(r: LyricRowDraw, l: LyricLight, at: Long, own: MutableList<RiseRun>): Long {
        val x = penPx(r.x64)
        val b = r.word.box(x, r.base.toFloat())
        val y0 = max(r.y0, b.top.toInt())
        val y1 = min(r.y1, b.bottom.toInt())
        var end = Long.MAX_VALUE
        for ((i, s) in l.segs.withIndex()) {
            if (l.riseTo(s.word) <= at) continue
            val x0 = max(b.left.toInt(), if (i == 0) r.x0 else max(r.x0, r.cut(s)))
            val x1 = min(b.right.toInt(), if (i == l.segs.lastIndex) r.x1 else r.cut(l.segs[i + 1]))
            if (x1 <= x0 || y1 <= y0) continue
            val joined = joinedOver(r.word, x, b, x0, x1)
            if (joined == null) end = min(end, l.riseFrom(s.word)) else own += RiseRun(l, s, IntRect(x0, y0, x1, y1), joined)
        }
        return end
    }

    fun nodeOf(l: LyricLight, s: WordSeg): Int = runs.indexOfFirst { it.light === l && it.seg === s }

    fun put(d: DrawScope, node: Int, r: LyricRowDraw, level: Int) {
        val run = runs[node]
        with(lights) {
            d.put(node, run.box, run.joined, byteOf(level)) { word(r.word, penPx(r.x64), r.base.toFloat(), Ink.white, 1f) }
        }
    }

    fun light(at: Long) {
        for ((i, run) in runs.withIndex()) levels[i] = byteOf(run.light.levelAt(run.light.rowAt(at), run.seg.word, at))
        lights.light(levels)
    }
}
