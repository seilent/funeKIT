package net.seilent.funekit.kit.saver

import net.seilent.funekit.fx
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

private const val TWO = 2
private const val CLEAR = 0.4444f
private const val STEP_MS = 250L
private const val EASE = 6
private const val QUARTER = 4
private const val THIRD = 3
private const val TALL = 0.75

private val NAMES = setOf(Src.Title, Src.Artist, Src.Album)

private class Row(val l: Lane, val ink: List<Box>, val cap: Long, h: Int) {
    val y = l.rest.y
    val mid = y * ONE + cap / TWO
    val top = ink.minOf { it.v0 }
    val foot = ink.maxOf { it.v1 }
    private val tall = ink.map { y - it.v0 }.sorted()
    private val full = tall.filter { it >= -cap * TALL / ONE }
    private val line = (if (l.spec.top) l.across else y * ONE + cap) / ONE.toDouble()
    val latin = (h - line).coerceIn(0.0, max(0.0, -cap / ONE.toDouble()))
    val body = (full.getOrNull(full.size / QUARTER) ?: tall.last()).coerceAtLeast(0.0)
    val shown = h - y + body
    val hidden = body > 0.0 && shown < min(body, latin / THIRD)
    val copies = IntArray(TWO)
}

private fun SaverScenes.rowOf(l: Lane): Row? {
    val y = l.rest.y.toDouble()
    val ink = if (l.spec.src == Src.Art) listOf(Box(0.0, l.t.ink1.toDouble(), y + l.t.top, y + l.t.bottom))
    else l.t.g.filter { !it.box.empty }.mapNotNull { g ->
        glyphs.vbox(g.face, l.t.st.px, g.gid)?.let {
            val v = y + g.oy
            Box((g.ox + g.box.x0).toDouble(), (g.ox + g.box.x1).toDouble(), v + it[0] / SUB.toDouble(), v + it[1] / SUB.toDouble())
        }
    }
    return if (ink.isEmpty()) null else Row(l, ink, capTop(l), heightPx)
}

internal fun SaverScenes.hidden(l: Lane): Boolean = rowOf(l)?.hidden == true

private fun gone(m: Int, i: Int): Boolean = ((m shr i) and 1) != 0

private class Seats(val s: SaverScenes, val from: Long, val rows: List<Row>, val art: List<Row>) {
    val d = LongArray(rows.size)
    private val giant = rows.indexOf(rows.maxBy { it.l.spec.size })
    private val clear = max(1.0, round(s.pxOf(fx(CLEAR))))
    private val known = HashMap<Triple<Row, Row, Long>, Long>()

    private fun moves(i: Int): Boolean = rows[i].l.t0 > from

    private val low = moves(giant) && rows[giant].hidden
    private val keep = rows[giant].run { if (low) min(body, latin / TWO) else min(shown.coerceIn(0.0, body) / TWO, latin / THIRD) }

    private fun up(i: Int, want: Long): Long {
        val over = art.filter { it.mid < rows[i].mid }.maxOfOrNull { miss(it, rows[i], -want) - clear.toLong() } ?: 0L
        return max(0L, min(want - max(0L, over), floor(rows[i].top).toLong()))
    }

    private fun at(r: Row, t: Long): Double = s.along(r.l, t) / ONE.toDouble()

    private fun miss(a: Row, b: Row, by: Long): Long = known.getOrPut(Triple(a, b, by)) {
        val g = clear - by
        val worst = a.foot + g - b.top
        if (worst <= 0) return@getOrPut 0L
        val pa = a.ink.filter { it.v1 + g > b.top }.sortedByDescending { it.v1 }
        val pb = b.ink.filter { it.v0 < a.foot + g }.sortedBy { it.v0 }
        val end = min(a.l.out, b.l.out)
        var t = max(a.l.t0, b.l.t0)
        var ua = at(a, t)
        var ub = at(b, t)
        var most = 0.0
        while (true) {
            val va = at(a, t)
            val vb = at(b, t)
            s.laneCopyRange(a.l, t, a.copies)
            s.laneCopyRange(b.l, t, b.copies)
            for (i in a.copies[0]..a.copies[1]) for (j in b.copies[0]..b.copies[1]) {
                val oa = -sgn(a.l) * s.laneCopyOff(a.l, i).toDouble()
                val ob = -sgn(b.l) * s.laneCopyOff(b.l, j).toDouble()
                val r0 = min(ua - ub, va - vb) + oa - ob
                val r1 = max(ua - ub, va - vb) + oa - ob
                for (p in pa) {
                    if (p.v1 + g - b.top <= most) break
                    val x0 = max(0.0, p.u0 + oa + min(ua, va))
                    val x1 = min(s.widthPx.toDouble(), p.u1 + oa + max(ua, va))
                    if (x1 <= x0) continue
                    for (q in pb) {
                        val lack = p.v1 + g - q.v0
                        if (lack <= most) break
                        val seen = min(x1, q.u1 + ob + max(ub, vb)) > max(x0, q.u0 + ob + min(ub, vb))
                        if (seen && p.u0 + r0 < q.u1 && p.u1 + r1 > q.u0) most = lack
                    }
                }
            }
            if (t >= end || most >= worst) break
            ua = va
            ub = vb
            t = min(t + STEP_MS, end)
        }
        ceil(most).toLong()
    }

    fun outs(): List<Int> {
        fun names(l: Lane) = (0 until TWO).filter { l.w[it].line < 0 }.map { l.src(it) }
        fun kept(m: Int) = s.lanes.filter { l -> !l.skip && rows.indices.none { gone(m, it) && rows[it].l === l } }.flatMap { names(it) }.toSet()
        val all = kept(0) intersect NAMES
        return (1 until (1 shl rows.size)).filter { m -> rows.indices.none { gone(m, it) && (it == giant || !moves(it)) } }.sortedWith(
            compareBy<Int>(
                { m -> (all - kept(m)).any { it != Src.Album } },
                { it.countOneBits() },
                { (all - kept(it)).size },
                { m -> rows.indices.filter { gone(m, it) }.sumOf { rows[it].l.spec.size } },
            ),
        )
    }

    fun fits(out: Int, ease: Boolean): Boolean {
        val on = rows.indices.filter { !gone(out, it) }
        d.fill(0)
        if (low) d[giant] = -up(giant, ceil(keep - rows[giant].shown).toLong())
        for (i in on.filter { it < giant && moves(it) }.reversed()) {
            val want = on.filter { it in i + 1..giant }.maxOf { miss(rows[i], rows[it], d[it]) }
            if (want > 0) d[i] = -up(i, want)
        }
        for (i in on.drop(1).filter { moves(it) }) {
            val r = rows[i]
            val want = on.filter { it < i }.maxOf { miss(rows[it], r, d[i] - d[it]) }
            val foot = max(0L, s.heightPx - ceil(r.foot).toLong())
            val more = when {
                i == giant -> min(floor((s.heightPx - max(0.0, r.top)) / TWO), floor(r.shown - keep)).toLong()
                ease -> ((s.heightPx - r.y) * ONE - r.cap / EASE) shr BITS
                else -> 0L
            }
            if (want > 0) d[i] = max(d[i], min(d[i] + want, if (i == giant) more else max(foot, more)))
        }
        return on.all { i -> on.all { it <= i || !(moves(i) || moves(it)) || miss(rows[i], rows[it], d[it] - d[i]) == 0L } }
    }
}

internal fun SaverScenes.part(from: Long) {
    val level = lanes.filter { !it.skip && it.spec.angle == 0 }.mapNotNull { rowOf(it) }.sortedBy { it.mid }
    val (art, rows) = level.partition { it.l.spec.src == Src.Art }
    if (rows.size < TWO) return
    val seats = Seats(this, from, rows, art)
    fun fits(m: Int) = seats.fits(m, false) || seats.fits(m, true)
    val out = if (fits(0)) 0 else seats.outs().firstOrNull { fits(it) } ?: return
    for (i in rows.indices) {
        val l = rows[i].l
        if (gone(out, i)) {
            l.gave = true
            l.skip = true
        } else if (seats.d[i] != 0L) {
            l.oy += seats.d[i] * ONE
            l.rest = SaverPt(l.rest.x, l.rest.y + seats.d[i].toInt())
        }
    }
}
