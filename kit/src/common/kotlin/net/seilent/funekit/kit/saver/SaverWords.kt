package net.seilent.funekit.kit.saver

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal const val WORD_SLACK_MS = 250L
private const val TRIES = 4
private const val OPENER_MIN = 4
private const val INITIAL_PASSES = 2
private const val LINE_PASSES = 2
private const val TWO = 2

class SaverWord(val byte: Int, val ms: Int)

class SaverWords(
    val lines: List<String>,
    val ms: List<Long>,
    val dur: Long,
    val ends: List<Long> = emptyList(),
    val words: List<List<SaverWord>> = emptyList(),
)

internal fun startLine(w: SaverWords, p: Long): Int {
    val n = w.lines.size
    if (n <= 0) return -1
    var i = 0
    if (p >= 0 && w.ms.isNotEmpty()) {
        var lo = 0
        var hi = w.ms.size
        while (lo < hi) {
            val mid = (lo + hi) / TWO
            if (w.ms[mid] <= p) lo = mid + 1 else hi = mid
        }
        i = max(0, lo - 1)
    } else if (p >= 0 && w.dur > 0) {
        i = (p * n / w.dur).coerceIn(0L, n - 1L).toInt()
    }
    i = min(i, n - 1)
    for (k in 0 until n) if (!bare(w.lines[(i + k) % n])) return (i + k) % n
    return -1
}

internal fun SaverScenes.wordLanes(): Boolean = worded && lanes.isNotEmpty()

internal fun SaverScenes.laneWord(i: Int, part: Int): Int = if (has(i) && part >= 0 && part < TWO) lanes[i].w[part].line else -1

internal fun SaverScenes.inkRun(r: GlyphRun, px: Int): Boolean {
    for (g in r.g) {
        val b = glyphs.box(g.face, px, g.gid)
        if (b != null && !b.empty) return true
    }
    return false
}

internal fun SaverScenes.shapeWord(sp: Spec, part: Int, s: String, line: Int): Verse? {
    val st = partStyle(sp, part, cjk)
    wordShapes++
    val w = Verse()
    val lay = glyphs.layout(st, s)
    w.lay = lay
    w.s = s
    w.line = line
    w.shaped = true
    return if (inkRun(glyphs.run(st, lay, 0, utf8(s).size), st.px)) w else null
}

internal fun SaverScenes.inkLen(lay: SaverLayout, st: SaverStyle, b0: Int, b1: Int): Int {
    val r = glyphs.run(st, lay, b0, b1)
    var x0 = Int.MAX_VALUE
    var x1 = Int.MIN_VALUE
    for (g in r.g) {
        val box = glyphs.box(g.face, st.px, g.gid)
        if (box == null || box.empty) continue
        val x = (g.x64 + g.dx64 + SUB_HALF) shr SUB_BITS
        x0 = min(x0, x + box.x0)
        x1 = max(x1, x + box.x1)
    }
    return if (x1 > x0) x1 - x0 else 0
}

internal fun SaverScenes.initial(s: String, st: SaverStyle): String {
    val b = utf8(s)
    val br = saverBreaks(s)
    for (pass in 0 until INITIAL_PASSES) {
        var at = 0
        var tries = 0
        while (at < b.size && tries < TRIES) {
            val next = letterEnd(b, at, br)
            if (pass != 0 || !leadCp(cpAt(b, at))) {
                tries++
                val c = bytesOf(b, at, next)
                if (inkRun(glyphs.run(st, c), st.px)) return c
            }
            at = next
        }
    }
    return ""
}

internal fun SaverScenes.breakAt(w: Verse, lay: SaverLayout, st: SaverStyle, b0: Int, b1: Int, head: Boolean, fits: (Int) -> Boolean): Int {
    val s = utf8(w.s)
    val br = saverBreaks(w.s)
    val at = ArrayList<Int>()
    var b = clusterEnd(s, b0)
    while (b < b1) {
        if (br == null || br.letter[b]) at += b
        b = clusterEnd(s, b)
    }
    var lo = -1
    var hi = at.size
    while (hi - lo > 1) {
        val mid = (lo + hi) / TWO
        if (fits(at[mid]) == head) lo = mid else hi = mid
    }
    val k = if (head) lo else hi
    if (k < 0 || k >= at.size) return if (head) b0 else b1
    fun before(i: Int): Int = if (i > 0) at[i - 1] else b0
    fun len(i: Int): Int = inkLen(lay, st, if (head) b0 else at[i], if (head) at[i] else b1)
    val full = len(k)
    val way = if (head) -1 else 1
    var pick = -1
    var i = k
    while (i >= 0 && i < at.size && pick < 0) {
        if (phraseCp(cpAt(s, before(i)))) {
            if (len(i) * TWO < full) break
            pick = i
        }
        i += way
    }
    i = k
    while (i >= 0 && i < at.size && pick < 0) {
        if (blankCp(cpAt(s, if (head) at[i] else before(i)))) pick = i
        i += way
    }
    i = k
    while (br != null && i >= 0 && i < at.size && pick < 0) {
        if (br.word[at[i]]) {
            if (len(i) * TWO < full) break
            pick = i
        }
        i += way
    }
    var x = at[if (pick < 0) k else pick]
    if (head) {
        while (x > b0 && (s[x - 1] == ' '.code.toByte() || s[x - 1] == '\t'.code.toByte())) x--
    } else {
        while (x < b1 && blankCp(cpAt(s, x))) x = clusterEnd(s, x)
    }
    return if (if (head) x > b0 else x < b1) x else at[k]
}

private class Slot(val lane: Int, val part: Int)

internal fun SaverScenes.assign() {
    worded = false
    start = -1
    for (l in lanes) {
        l.w[0] = Verse()
        l.w[1] = Verse()
        l.pieced = false
    }
    val w = words
    startPos = pos?.at(sceneAt) ?: -1L
    start = if (w != null) startLine(w, startPos) else -1
    if (w == null || start < 0) return
    val slots = ArrayList<Slot>()
    for (i in lanes.indices) {
        for (k in 0 until TWO) {
            val sp = lanes[i].spec
            val part = if (sp.speed >= 0) 1 - k else k
            val src = if (part != 0) sp.src2 else sp.src
            if (src == Src.Title || src == Src.Artist || src == Src.Album) slots += Slot(i, part)
        }
    }
    slots.sortBy { lanes[it.lane].spec.inAt }
    val n = w.lines.size
    var cur = start
    val taken = ArrayList<String>()
    var text = ""
    fun next(): Int {
        for (pass in 0 until LINE_PASSES) {
            for (k in 0 until n) {
                val i = (cur + k) % n
                val t = stripped(w.lines[i])
                if (bare(t) || (pass == 0 && t in taken)) continue
                cur = (i + 1) % n
                text = t
                return i
            }
        }
        return -1
    }
    var rest = ""
    var restLine = -1
    for (sl in slots) {
        val l = lanes[sl.lane]
        val sp = l.spec
        fun take(t: String, line: Int): SaverLayout? {
            val v = shapeWord(sp, sl.part, plain(bounded(t, (sp.speed < 0) != rtl(t))), line)
            l.w[sl.part] = v ?: Verse()
            return v?.lay
        }
        var got = if (rest.isNotEmpty()) take(rest, restLine) else null
        rest = ""
        var tries = 0
        while (got == null && tries < TRIES) {
            val i = next()
            if (i < 0) break
            got = take(text, i)
            if (got != null) taken += text
            tries++
        }
        val lay = got ?: continue
        worded = true
        val wd = l.w[sl.part]
        val st = partStyle(sp, sl.part, cjk)
        val b = utf8(wd.s)
        val len = b.size
        if (sp.angle != UP || inkLen(lay, st, 0, len) <= heightPx) continue
        val x = breakAt(wd, lay, st, 0, len, true) { c -> inkLen(lay, st, 0, c) <= heightPx }
        if (x == 0 || x >= len) continue
        val y = breakAt(wd, lay, st, 0, len, true) { c -> inkLen(lay, st, 0, c) <= heightPx && clusters(b, c, len) >= OPENER_MIN }
        val moved = y > 0 && y < len && clusters(b, 0, y) >= OPENER_MIN
        l.span[sl.part] = Span(0, if (moved) y else x)
        if (moved) rest = stripped(bytesOf(b, y, len))
        restLine = wd.line
    }
    for (l in lanes) {
        if (l.spec.src != Src.First) continue
        var echo: Verse? = null
        var near = 0L
        for (k in lanes) {
            for (part in 0 until TWO) {
                val d = abs(k.spec.inAt - l.spec.inAt)
                if ((if (part != 0) k.spec.src2 else k.spec.src) == Src.Title && (echo == null || d < near)) {
                    echo = k.w[part]
                    near = d
                }
            }
        }
        val e = echo ?: continue
        val c = if (e.line >= 0) initial(e.s, partStyle(l.spec, 0, cjk)) else ""
        if (c.isEmpty()) continue
        l.w[0].line = e.line
        l.w[0].s = c
    }
}

internal fun SaverScenes.reshape(l: Lane, part: Int, lay: SaverLayout) {
    val w = l.w[part]
    val st = partStyle(l.spec, part, cjk)
    val n = utf8(w.s).size
    val b0 = min(l.span[part].b0, n)
    val b1 = min(l.span[part].b1, n)
    w.run = if (b1 > b0) glyphs.run(st, lay, b0, b1) else GlyphRun(emptyList(), 0)
    w.box = w.run.g.map { glyphs.box(it.face, st.px, it.gid) ?: SaverRect.NONE }
    w.led = w.run.g.isNotEmpty()
    w.lead = if (w.led) w.box[0] else SaverRect.NONE
    w.lead64 = if (w.led) w.run.g[0].x64 + w.run.g[0].dx64 else 0
    w.drop = Drop()
}
