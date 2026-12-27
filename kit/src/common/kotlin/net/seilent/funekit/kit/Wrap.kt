package net.seilent.funekit.kit

import net.seilent.funekit.Kit
import net.seilent.funekit.core.charCount
import net.seilent.funekit.core.codeAt

private fun leads(c: Char): Boolean = c in '\u0E40'..'\u0E44' || c in '\u0EC0'..'\u0EC4'

private fun sign(c: Char): Boolean = c.category == CharCategory.COMBINING_SPACING_MARK

private fun trails(c: Char): Boolean = c == '\u0E30' || c == '\u0E32' || c == '\u0E45' || c == '\u0EB0' || c == '\u0EB2' || sign(c)

private fun stacks(c: Char): Boolean = c in "\u17D2\u1039\u094D\u09CD\u0A4D\u0ACD\u0B4D\u0C4D\u0CCD\u0D4D"

private val pairs = listOf("\u0B95\u0BCD\u0BB7", "\u0BB8\u0BCD\u0BB0", "\u0BB6\u0BCD\u0BB0")

private fun under(s: String, at: Int): Boolean {
    val p = if (s[at - 1] == '\u200D') at - 1 else at
    return p > 0 && s[at].isLetter() &&
        (stacks(s[p - 1]) || (p < at && s[p - 1] == '\u0DCA') || pairs.any { at >= it.lastIndex && s.startsWith(it, at - it.lastIndex) })
}

internal fun hangs(s: String, at: Int): Boolean = under(s, at) || sign(s[at])

private fun joined(a: Char, b: Char): Boolean = leads(a) || (a != b && trails(b))

internal fun repeatCp(c: Int): Boolean = c == '\u0E46'.code || c == '\u0EC6'.code || c == '\u17D7'.code

private fun again(s: String, at: Int): Boolean = at < s.length && repeatCp(s[at].code)

private fun tied(s: String, at: Int): Boolean = again(s, at) || (s[at] == ' ' && again(s, at + 1))

private fun stops(s: String): IntArray {
    val b = Kit.host.text.clusters(s)
    val out = IntArray(s.length)
    var stop = s.length
    for (k in b.lastIndex - 1 downTo 0) {
        out.fill(stop, b[k], b[k + 1])
        if (k > 0 && !joined(s[b[k - 1]], s[b[k]]) && !under(s, b[k]) && !tied(s, b[k])) stop = b[k]
    }
    return out
}

internal fun tallSteps(texts: List<String>): String {
    val out = LinkedHashSet<String>()
    for (s in texts) {
        if (s.none(::tallLetter)) continue
        val stop = stops(s)
        var i = 0
        while (i < s.length) {
            if (tallLetter(s[i])) out += s.substring(i, stop[i])
            i = stop[i]
        }
    }
    return out.joinToString(" ")
}

internal fun spaceless(c: Char): Boolean = c in '\u0E00'..'\u0EFF' || c in '\u1000'..'\u109F' || c in '\u1780'..'\u17FF'

internal fun tallLetter(c: Char): Boolean = (c in '\u0900'..'\u109F' || c in '\u1780'..'\u17FF') && c.isLetter()

internal fun joinedLetter(c: Char): Boolean = c >= '\u0591' && (
    c in '\u0600'..'\u109F' || c <= '\u05C7' || c in '\u1700'..'\u1AAF' || c in '\u1B00'..'\u1C7F' ||
        c in '\u1CC0'..'\u1CFF' || c in '\uA800'..'\uA95F' || c in '\uA980'..'\uAAFF' || c in '\uABC0'..'\uABFF' ||
        c in '\uFB1D'..'\uFDFF' || c in '\uFE70'..'\uFEFC' || c in '\uD802'..'\uD807' || c == '\uD83A' || c == '\uD83B'
    )

fun hasCrossingLetters(text: String): Boolean = text.any(::joinedLetter)

private fun repeats(c: Char): Boolean = repeatCp(c.code) || c == '\u0EAF'

private fun wordEnds(s: String, from: Int, to: Int, stop: IntArray): IntArray {
    val b = Kit.host.text.lineBreaks(s.substring(from, to))
    val out = IntArray(to)
    var end = to
    for (k in b.lastIndex - 1 downTo 0) {
        val at = from + b[k]
        out.fill(end, at, from + b[k + 1])
        if (k > 0 && stop[at - 1] == at && !repeats(s[at])) end = at
    }
    return out
}

internal fun breakEnds(s: String): Pair<IntArray, IntArray> {
    val stop = stops(s)
    return stop to if (s.any(::spaceless)) wordEnds(s, 0, s.length, stop) else IntArray(s.length)
}

private fun pointEnd(s: String, p: Int): Int = p + charCount(s.codeAt(p))

fun wrapRanges(s: String, width64: Int, maxRows: Int, width: (Int, Int) -> Int): List<Pair<Int, Int>> {
    if (s.any(::spaceless)) {
        val rows = rowsOf(s, width64, maxRows, true, width)
        if (rows.isNotEmpty() && (rows.last().second until s.length).all { s[it] == ' ' }) return rows
    }
    return rowsOf(s, width64, maxRows, false, width)
}

private fun rowsOf(
    s: String,
    width64: Int,
    maxRows: Int,
    words: Boolean,
    width: (Int, Int) -> Int,
): List<Pair<Int, Int>> {
    val stop by lazy(LazyThreadSafetyMode.NONE) { stops(s) }
    val out = mutableListOf<Pair<Int, Int>>()
    var lb = 0
    var le = 0
    var i = 0
    var line = false
    while (i < s.length && out.size < maxRows) {
        var sp = s.indexOf(' ', i)
        while (sp > i && again(s, sp + 1)) sp = s.indexOf(' ', sp + 1)
        val we = if (sp < 0) s.length else sp
        val next = if (sp < 0) s.length else sp + 1
        val cb = if (line) lb else i
        if (width(cb, we) <= width64) {
            lb = cb
            le = we
            line = le > lb
            i = next
            continue
        }
        if (line) {
            out += lb to le
            line = false
            if (out.size >= maxRows) break
        }
        val ends = if (words && (i until we).any { spaceless(s[it]) }) wordEnds(s, i, we, stop) else stop
        var p = i
        var pb = i
        var pe = i
        var part = false
        var split = i
        var wide = i
        while (p < we) {
            val whole = minOf(we, ends[p])
            val end = minOf(we, stop[p])
            val one = pointEnd(s, p)
            if (!part && whole > maxOf(end, wide) && width(p, whole) > width64) wide = whole
            val to = if (p < wide) end else whole
            if (!part && to == end && end > maxOf(one, split) && width(p, end) > width64) split = end
            val q = if (p < split) one else to
            if (part && width(pb, q) > width64) {
                out += pb to pe
                part = false
                if (out.size >= maxRows) break
                continue
            }
            if (!part) pb = p
            part = true
            pe = q
            p = q
        }
        lb = pb
        le = pe
        line = part
        i = next
    }
    if (line && out.size < maxRows) out += lb to le
    return out
}

fun fitPrefix(s: String, width64: Int, width: (String) -> Int): Int {
    fun fit(step: (Int) -> Int): Int {
        var fit = 0
        while (fit < s.length) {
            val q = step(fit)
            if (width(s.substring(0, q)) > width64) break
            fit = q
        }
        return fit
    }
    val stop = stops(s)
    return fit { stop[it] }.takeIf { it > 0 } ?: fit { pointEnd(s, it) }
}

private fun cutAt(s: String, width64: Int, words: Boolean, width: (String) -> Int): Int {
    val first = rowsOf(s, width64, 1, words) { b, e -> width(s.substring(b, e)) }.firstOrNull()
    val line = first?.let { s.substring(it.first, it.second) } ?: ""
    val k = line.length
    if (k > 0 && k < s.length && s.startsWith(line)) {
        val r = (k until s.length).firstOrNull { s[it] != ' ' }
        if (r != null && s[r] == '>') {
            val w = s.lastIndexOf(' ', s.substring(0, k).trimEnd(' ').length - 1)
            val e = if (w < 0) -1 else s.substring(0, w).trimEnd(' ').length - 1
            if (e >= 0 && width(s.substring(w + 1)) <= width64) return e + 1
        }
        if (r == null || width(s.substring(r)) <= width64) return k
    }
    return 0
}

fun wrapAt(s: String, width64: Int, width: (String) -> Int): Int {
    val worded = if (s.any(::spaceless)) cutAt(s, width64, true, width) else 0
    val k = if (worded > 0) worded else cutAt(s, width64, false, width)
    return if (k > 0) k else fitPrefix(s, width64, width)
}
