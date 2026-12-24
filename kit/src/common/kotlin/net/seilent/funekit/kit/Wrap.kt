package net.seilent.funekit.kit

import net.seilent.funekit.Kit
import net.seilent.funekit.core.charCount
import net.seilent.funekit.core.codeAt

private fun leads(c: Char): Boolean = c in '\u0E40'..'\u0E44' || c in '\u0EC0'..'\u0EC4'

private fun trails(c: Char): Boolean = c == '\u0E30' || c == '\u0E32' || c == '\u0E45' || c == '\u0EB0' || c == '\u0EB2'

private fun joined(a: Char, b: Char): Boolean = leads(a) || (a != b && trails(b))

private fun stops(s: String): IntArray {
    val b = Kit.host.text.clusters(s)
    val out = IntArray(s.length)
    var stop = s.length
    for (k in b.lastIndex - 1 downTo 0) {
        out.fill(stop, b[k], b[k + 1])
        if (k > 0 && !joined(s[b[k - 1]], s[b[k]])) stop = b[k]
    }
    return out
}

private fun pointEnd(s: String, p: Int): Int = p + charCount(s.codeAt(p))

fun wrapRanges(s: String, width64: Int, maxRows: Int, width: (Int, Int) -> Int): List<Pair<Int, Int>> {
    val stop by lazy(LazyThreadSafetyMode.NONE) { stops(s) }
    val out = mutableListOf<Pair<Int, Int>>()
    var lb = 0
    var le = 0
    var i = 0
    var line = false
    while (i < s.length && out.size < maxRows) {
        val sp = s.indexOf(' ', i)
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
        var p = i
        var pb = i
        var pe = i
        var part = false
        var split = i
        while (p < we) {
            val end = minOf(we, stop[p])
            val one = pointEnd(s, p)
            if (!part && end > maxOf(one, split) && width(p, end) > width64) split = end
            val q = if (p < split) one else end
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

fun wrapAt(s: String, width64: Int, width: (String) -> Int): Int {
    val first = wrapRanges(s, width64, 1) { b, e -> width(s.substring(b, e)) }.firstOrNull()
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
    return fitPrefix(s, width64, width)
}

