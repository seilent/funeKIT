package net.seilent.funekit.kit.saver.mv

import net.seilent.funekit.core.charCount
import net.seilent.funekit.core.codeAt
import net.seilent.funekit.fx
import net.seilent.funekit.fxInt
import net.seilent.funekit.fxMul
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.saver.BITS
import net.seilent.funekit.kit.saver.HALF
import net.seilent.funekit.kit.saver.LATIN_END
import net.seilent.funekit.kit.saver.SUB
import net.seilent.funekit.kit.saver.SaverBreaks
import net.seilent.funekit.kit.saver.SaverWords
import net.seilent.funekit.kit.saver.Utf8Next
import net.seilent.funekit.kit.saver.blankCp
import net.seilent.funekit.kit.saver.cjkCp
import net.seilent.funekit.kit.saver.cjkStop
import net.seilent.funekit.kit.saver.latinCp
import net.seilent.funekit.kit.saver.letterCp
import net.seilent.funekit.kit.saver.markCp
import net.seilent.funekit.kit.saver.ms
import net.seilent.funekit.kit.saver.openCp
import net.seilent.funekit.kit.saver.pauseCp
import net.seilent.funekit.kit.saver.phraseCp
import net.seilent.funekit.kit.saver.quoteCp
import net.seilent.funekit.kit.saver.rnd
import net.seilent.funekit.kit.saver.rtl
import net.seilent.funekit.kit.saver.stopCp
import net.seilent.funekit.kit.saver.stripped
import net.seilent.funekit.kit.saver.utf8
import net.seilent.funekit.kit.saver.utf8Next
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val HIRAGANA = 0x3041
private const val HIRAGANA_END = 0x309F
private const val KATAKANA = 0x30A1
private const val KATAKANA_END = 0x30FF
private const val KATAKANA_EXT = 0x31F0
private const val KATAKANA_EXT_END = 0x31FF
private const val HALF_KANA = 0xFF66
private const val HALF_KANA_END = 0xFF9F
private const val GREEK = 0x370
private const val CYRILLIC_END = 0x52F
private const val LATIN_EXT = 0x1E00
private const val GREEK_EXT_END = 0x1FFF
private const val SIGNS = 0x2000
private const val HYPHEN = 0x2010
private const val APOSTROPHE = 0x2019
private const val EN_DASH = 0x2013
private const val EM_DASH = 0x2014
private const val RUN_MIN = 2
private const val SPLIT_MIN = 4
private const val TWO = 2

private val gapMs = ms(fx(Tok.motion_mvGap)).toLong()
private val openMs = ms(fx(Tok.motion_mvOpen)).toLong()
private val denseMs = ms(fx(Tok.motion_mvDense)).toLong()
private val staggerMs = ms(fx(Tok.motion_mvStagger)).toLong()
private val leadTypeMs = ms(fx(Tok.motion_mvLeadType)).toLong()
private val shotMinMs = ms(fx(Tok.motion_mvShotMin)).toLong()
private val shotMaxMs = ms(fx(Tok.motion_mvShotMax)).toLong()
private val spread = fx(Tok.mvSpread)
private val denseSpread = fx(Tok.mvDenseSpread)
private val chorusRun = (fx(Tok.mvChorusRun) shr BITS).toInt()
internal val mvOverlapMs = ms(fx(Tok.motion_mvOverlap)).toLong()
private val marginU = fx(Tok.saverBottomMargin)
private val lyricU = fx(Tok.mvLyric)
private val ruleOverU = fx(Tok.mvRuleOver)
private val vertTrack = fx(Tok.mvVertTrack)

internal enum class MvKind { Vert, Lead, Big, Small }

internal class MvLine(val ms: Long) {
    var hold = 0L
    var sung = 0L
    var reveal = 0L
    var main = -1
    var sub = -1
    var pair = -1
    var kind = MvKind.Small
    var role = MvRole.Verse
    var layout = MvClassic.Row
    var chorus = false
    var entry = false
    var gap = false
    var blank = true
    var cut = false
    var half = false
    var tall = 0
    var low = 0
}

internal class MvSpan(val a: Long, var b: Long)

internal class MvBlock(val ms: Long, val line: Int, val hard: Boolean)

private class Run(val a: Int, var b: Int, val seg: Int)

internal class MvPlan {
    val lines = ArrayList<MvLine>()
    var of = IntArray(0)
    var gaps = ArrayList<MvSpan>()
    val sections = ArrayList<Long>()
    val chorus = ArrayList<Boolean>()
    val blocks = ArrayList<MvBlock>()
    var median = 0L
    var end = 0L
    var first = -1
    var last = -1
    var dense = false
    var kana = false
}

internal fun kana(s: String): Boolean {
    var i = 0
    while (i < s.length) {
        val c = s.codeAt(i)
        i += charCount(c)
        if (c in HIRAGANA..HIRAGANA_END || c in KATAKANA..KATAKANA_END || c in KATAKANA_EXT..KATAKANA_EXT_END ||
            c in HALF_KANA..HALF_KANA_END
        ) return true
    }
    return false
}

internal fun mvNorm(v: String): String {
    val o = StringBuilder()
    var space = false
    for (c in stripped(v)) {
        if (c <= ' ') {
            space = true
            continue
        }
        if (space && o.isNotEmpty()) o.append(' ')
        space = false
        o.append(if (c in 'A'..'Z') c + ('a' - 'A') else c)
    }
    return o.toString()
}

private fun greekCp(c: Int): Boolean = c in GREEK..CYRILLIC_END || c in LATIN_EXT..GREEK_EXT_END

private fun wordCp(c: Int): Boolean = latinCp(c) || greekCp(c)

private fun otherCp(c: Int): Boolean = c > LATIN_END && !greekCp(c) && !cjkCp(c) && letterCp(c)

private fun signCp(c: Int): Boolean = c in ARROWS..ARROWS_END || c in PICTS..PICTS_END

private fun dashCp(c: Int): Boolean = c == '-'.code || c == HYPHEN || c == EN_DASH || c == EM_DASH || c == '/'.code

internal fun mvWhole(s: String): Boolean {
    val bidi = rtl(s)
    var i = 0
    while (i < s.length) {
        val c = s.codeAt(i)
        i += charCount(c)
        if (cjkCp(c) || (!bidi && otherCp(c) && c !in SIGNS..ARROWS_END && c !in PICTS..PICTS_END)) return false
    }
    return true
}

internal fun mvBreak(back: Int, prev: Int, c: Int, bidi: Boolean): Boolean {
    if (blankCp(prev) || cjkStop(prev) || cjkCp(prev) != cjkCp(c)) return true
    if (stopCp(prev) && (openCp(c) || signCp(c))) return true
    if ((pauseCp(prev) || (prev == '.'.code && back == '.'.code)) && (wordCp(c) || (bidi && otherCp(c)))) return true
    return dashCp(prev) && wordCp(back) && wordCp(c)
}

internal fun mvBack(back: Int, prev: Int, c: Int): Int = if (dashCp(prev) && dashCp(c)) back else prev

private fun inkCp(c: Int, bidi: Boolean): Boolean = wordCp(c) || digitCp(c) || (bidi && otherCp(c))

private fun digitCp(c: Int): Boolean = c in '0'.code..'9'.code

private fun apostropheCp(c: Int): Boolean = c == '\''.code || c == APOSTROPHE

internal fun mvSplit(back: Int, prev: Int, c: Int, next: Int, bidi: Boolean): Boolean {
    if (inkCp(c, bidi)) {
        val number = (prev == ','.code || prev == '.'.code || prev == ':'.code) && digitCp(back) && digitCp(c)
        val opener = quoteCp(prev) && (back == 0 || blankCp(back) || openCp(back))
        val initials = prev == '.'.code && next == '.'.code && wordCp(back) && wordCp(c)
        return inkCp(prev, bidi) || (apostropheCp(prev) && inkCp(back, bidi)) || number || opener || initials
    }
    if (blankCp(prev) || openCp(c) || signCp(c)) return false
    return !quoteCp(c) || !inkCp(next, bidi) || (apostropheCp(c) && inkCp(prev, bidi))
}

internal fun mvCut(s: String, br: SaverBreaks, whole: Boolean, bidi: Boolean): Pair<Int, Boolean> {
    val b = utf8(s)
    var best = 0
    var word = 0
    var mid = 0
    var cost = Long.MAX_VALUE
    var close = Long.MAX_VALUE
    var near = Long.MAX_VALUE
    var back = 0
    var prev = 0
    var prevCjk = false
    val o = Utf8Next(0, 0)
    var p = 0
    while (p < b.size) {
        val at = p
        utf8Next(b, p, o)
        p = o.at
        val c = o.cp
        val cjk = cjkCp(c)
        val d = abs(at.toLong() * TWO - b.size)
        if (at > 0 && !blankCp(c) && br.letter[at]) {
            if (d < near) {
                near = d
                mid = at
            }
            if (br.word[at] && d < close) {
                close = d
                word = at
            }
            val edge = if (whole) mvBreak(back, prev, c, bidi)
            else blankCp(prev) || phraseCp(prev) || cjkStop(prev) || stopCp(prev) || cjk != prevCjk
            if (edge && d < cost) {
                cost = d
                best = at
            }
        }
        if (whole && markCp(c)) continue
        back = mvBack(back, prev, c)
        prev = c
        prevCjk = cjk
    }
    return (if (best != 0) best else if (word != 0) word else mid) to (best != 0)
}

internal fun mvBytes(t: String): IntArray {
    val b = utf8(t)
    val out = ArrayList<Int>()
    val o = Utf8Next(0, 0)
    var p = 0
    while (p < b.size) {
        val at = p
        utf8Next(b, p, o)
        p = o.at
        if (!blankCp(o.cp) && !markCp(o.cp)) out += at
    }
    return out.toIntArray()
}

internal fun mvStagger(w: SaverWords, l: MvLine, kind: MvKind, main: Int, bytes: IntArray, dense: Boolean, median: Long): LongArray {
    val at = LongArray(bytes.size)
    if (bytes.isEmpty()) return at
    val order = bytes.indices.sortedBy { bytes[it] }
    val step = if (kind == MvKind.Lead) leadTypeMs else staggerMs
    val ws = if (main >= 0) w.words.getOrNull(main) ?: emptyList() else emptyList()
    if (ws.isNotEmpty()) {
        val of = IntArray(bytes.size)
        val count = LongArray(ws.size)
        val seen = LongArray(ws.size)
        for (k in order) {
            var c = 0
            while (c + 1 < ws.size && ws[c + 1].byte <= bytes[k]) c++
            of[k] = c
            count[c]++
        }
        val tail = if (l.gap) l.sung else l.hold
        for (k in order) {
            val c = of[k]
            val span = max(0L, (if (c + 1 < ws.size) ws[c + 1].ms.toLong() else tail) - ws[c].ms)
            at[k] = ws[c].ms + seen[c]++ * min(step, span / count[c])
        }
        return at
    }
    val sung = if (l.gap) (if (median > 0) min(l.sung, median) else l.sung) else l.hold
    val reach = (sung * (if (dense) denseSpread else spread) + HALF) shr BITS
    val gap = if (order.size > 1) min(step, reach / (order.size - 1)) else 0L
    for (k in order.indices) at[order[k]] = k * gap
    return at
}

internal fun mvKind(f: MvForm): MvKind = when (f) {
    MvForm.Column -> MvKind.Vert
    MvForm.Lead -> MvKind.Lead
    MvForm.BigRow -> MvKind.Big
    MvForm.Row -> MvKind.Small
}

internal fun mvReveal(lay: MvLayout, kind: MvKind, last: Long): Long =
    last + if (kind == MvKind.Small && lay.offsetEm == 0L) lay.inTime else lay.moveTime

internal fun mvGroup(w: SaverWords, p: MvPlan) {
    val n = w.lines.size
    p.of = IntArray(n) { -1 }
    var i = 0
    while (i < n) {
        val l = MvLine(w.ms[i])
        var j = i + 1
        while (j < n && w.ms[j] == l.ms) j++
        for (k in i until j) {
            if (stripped(w.lines[k]).isEmpty()) continue
            if (l.main < 0) l.main = k else if (l.sub < 0) l.sub = k
        }
        l.blank = l.main < 0
        if (l.blank) l.main = i
        for (k in i until j) p.of[k] = p.lines.size
        p.lines += l
        i = j
    }
}

internal fun mvKana(w: SaverWords, lines: List<MvLine>): Boolean {
    for (l in lines) for (k in intArrayOf(l.main, l.sub)) if (!l.blank && k >= 0 && kana(w.lines[k])) return true
    return false
}

internal fun mvPlan(w: SaverWords, f: MvFrame, wide64: IntArray): MvPlan {
    val p = MvPlan()
    val n = w.lines.size
    if (n <= 0 || w.ms.size != n) return p
    mvGroup(w, p)
    val gap = gapMs
    val m = p.lines.size
    p.end = max(w.dur, p.lines.last().ms + gap)
    if (p.lines[0].ms > gap) p.gaps += MvSpan(0, p.lines[0].ms)
    for (k in 0 until m) {
        val l = p.lines[k]
        val stamp = max(1L, (if (k + 1 < m) p.lines[k + 1].ms else p.end) - l.ms)
        var next = p.end
        var q = k + 1
        while (q < m && next == p.end) {
            if (!p.lines[q].blank) next = p.lines[q].ms
            q++
        }
        val end = if (l.blank || l.main >= w.ends.size) -1L else w.ends[l.main]
        l.gap = !l.blank && next - l.ms > gap
        l.hold = if (end >= 0) end.coerceIn(1L, stamp) else stamp
        l.sung = if (l.blank) 0L else if (l.gap && end < 0) min(stamp, gap / TWO) else l.hold
        if (l.gap) p.gaps += MvSpan(l.ms + l.sung, next)
        if (!l.blank) {
            if (p.first < 0) p.first = k
            p.last = k
        }
    }
    val spans = ArrayList<MvSpan>()
    for (s in p.gaps) {
        if (p.first < 0 || s.a <= p.lines[p.first].ms) continue
        if (spans.isNotEmpty() && s.a <= spans.last().b) spans.last().b = max(spans.last().b, s.b) else spans += MvSpan(s.a, s.b)
    }
    p.gaps = spans
    val full = p.lines.filter { !it.blank }
    val key = full.map { mvNorm(w.lines[it.main]) }
    val run = max(RUN_MIN, chorusRun)
    for (a in full.indices) {
        var b = a + 1
        while (b < full.size) {
            var len = 0
            while (b + len < full.size && a + len < b && key[a + len] == key[b + len]) len++
            var keys = 1
            for (k in 1 until len) if (key[a + k] != key[a]) keys++
            if (len >= run && keys >= TWO) {
                for (k in 0 until len) {
                    full[a + k].chorus = true
                    full[b + k].chorus = true
                }
            }
            b++
        }
    }
    val deltas = ArrayList<Long>()
    var was = false
    var after = true
    var prev = -1
    p.sections += 0L
    for (k in 0 until m) {
        val l = p.lines[k]
        if (l.blank) {
            after = after || l.gap
            continue
        }
        l.entry = l.chorus && (!was || after)
        l.role = if (l.chorus) MvRole.Chorus else MvRole.Verse
        if (prev >= 0 && (l.chorus != was || after)) p.sections += l.ms
        if (prev >= 0 && !after) deltas += l.ms - p.lines[prev].ms
        was = l.chorus
        after = l.gap
        prev = k
    }
    val sorted = p.sections.distinct().sorted()
    p.sections.clear()
    p.sections.addAll(sorted)
    for (s in p.gaps) {
        val at = mvLineFrom(p, s.b)
        if (s.b < p.end && at < m && p.lines[at].ms == s.b) p.lines[at].cut = !p.lines[at].entry
    }
    if (p.first >= 0 && p.lines[p.first].ms > openMs) p.lines[p.first].cut = !p.lines[p.first].entry
    for (a in p.sections) {
        val at = p.lines.firstOrNull { !it.blank && it.ms >= a }
        if (at != null && a > 0) at.cut = !at.entry
        p.chorus += at != null && at.chorus
    }
    var s = 0
    while (s < p.sections.size) {
        if (!p.chorus[s]) {
            s++
            continue
        }
        val to = if (s + 1 < p.sections.size) p.sections[s + 1] else Long.MAX_VALUE
        val seq = (0 until m).filter { !p.lines[it].blank && p.lines[it].ms >= p.sections[s] && p.lines[it].ms < to }
        if (seq.size < SPLIT_MIN) {
            s++
            continue
        }
        val l = p.lines[seq[seq.size / TWO]]
        l.entry = true
        l.half = true
        p.sections.add(s + 1, l.ms)
        p.chorus.add(s + 1, true)
        s += TWO
    }
    if (deltas.isNotEmpty()) p.median = deltas.sorted()[deltas.size / TWO]
    p.dense = p.median > 0 && p.median < denseMs
    p.kana = mvKana(w, p.lines)
    val em = f.textPx(lyricU)
    val step = max(1, em + rnd(fxMul(vertTrack, fxInt(em))))
    val cap = (f.h - TWO * f.px(marginU) - TWO * f.px(ruleOverU)) / step
    fun glyphs(k: Int): Int {
        val t = w.lines[k]
        var c = 0
        var i = 0
        while (i < t.length) {
            val cp = t.codeAt(i)
            if (!blankCp(cp) && !markCp(cp)) c++
            i += charCount(cp)
        }
        return c
    }
    for (l in p.lines) if (!l.blank) {
        l.layout = mvClassic.roleLayout(l.role, p.kana && mvVerticalText(w.lines[l.main]))
        l.kind = mvKind(mvClassic.layout(l.layout).form)
    }
    fun nextOf(i: Int): Int {
        var k = i + 1
        while (k < m && p.lines[k].blank) k++
        return k
    }
    fun until(i: Int): Long {
        val l = p.lines[i]
        val k = nextOf(i)
        return if (l.gap) l.ms + l.sung else if (k < m) p.lines[k].ms else p.end
    }
    for (i in 0 until m - 1) {
        val x = p.lines[i]
        val y = p.lines[i + 1]
        if (x.blank || y.blank || x.pair >= 0 || x.gap || y.entry || x.kind != y.kind || (x.kind != MvKind.Vert && x.kind != MvKind.Lead) ||
            until(i + 1) - x.ms > shotMaxMs
        ) continue
        if (x.kind == MvKind.Vert && (x.sub >= 0 || y.sub >= 0 || glyphs(x.main) > cap || glyphs(y.main) > cap)) continue
        x.pair = i + 1
        y.pair = i
    }
    val row64 = TWO.toLong() * (f.w - TWO * f.px(marginU)) * SUB
    fun wide(i: Int): Boolean {
        val l = p.lines[i]
        if (l.kind == MvKind.Vert || l.kind == MvKind.Lead) return glyphs(l.main) > cap
        return l.main >= 0 && l.main < wide64.size && wide64[l.main] > row64
    }
    fun opens(i: Int): Boolean = i == p.first || p.sections.binarySearch(p.lines[i].ms) >= 0
    val runs = ArrayList<Run>()
    var i = nextOf(-1)
    var seg = -1
    while (i < m) {
        if (opens(i)) seg++
        val j = nextOf(i)
        var b = i
        val two = !wide(i) && j < m && !opens(j) && p.lines[j].pair < j && !wide(j)
        if (p.lines[i].pair > i) {
            b = p.lines[i].pair
        } else if (two && until(j) - p.lines[i].ms > shotMaxMs) {
            runs += Run(i, i, seg)
            i = j
            b = j
        } else if (two) {
            b = j
        }
        runs += Run(i, b, seg)
        i = nextOf(b)
    }
    fun span(a: Int, b: Int): Long = until(runs[b].b) - p.lines[runs[a].a].ms
    val merged = ArrayList<Run>()
    var q = 0
    while (q < runs.size) {
        var r = q
        if (span(q, q) < shotMinMs) {
            while (r + 1 < runs.size && runs[r + 1].seg == runs[q].seg && span(q, r + 1) <= shotMaxMs && span(q, r) < shotMinMs) r++
            if (span(q, r) < shotMinMs) r = q
            if (r == q && merged.isNotEmpty() && merged.last().seg == runs[q].seg && until(runs[q].b) - p.lines[merged.last().a].ms <= shotMaxMs) {
                merged.last().b = runs[q].b
                q++
                continue
            }
        }
        merged += Run(runs[q].a, runs[r].b, runs[q].seg)
        q = r + 1
    }
    for (r in merged) p.blocks += MvBlock(p.lines[r.a].ms, r.a, !opens(r.a))
    for (l in p.lines) {
        if (l.blank) continue
        val at = mvStagger(w, l, l.kind, l.main, mvBytes(w.lines[l.main]), p.dense, p.median)
        l.reveal = mvReveal(mvClassic.layout(l.layout), l.kind, at.maxOrNull() ?: 0L)
    }
    return p
}

internal fun mvLineFrom(p: MvPlan, ms: Long): Int {
    var lo = 0
    var hi = p.lines.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (p.lines[mid].ms < ms) lo = mid + 1 else hi = mid
    }
    return lo
}

internal fun mvLineAt(p: MvPlan, pos: Long): Int {
    var lo = 0
    var hi = p.lines.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (pos < p.lines[mid].ms) hi = mid else lo = mid + 1
    }
    return lo - 1
}

internal fun mvOffAt(p: MvPlan, i: Int): Long {
    val l = p.lines[i]
    if (l.pair > i) return mvOffAt(p, l.pair)
    if (l.gap || i + 1 >= p.lines.size) return l.ms + l.sung
    val n = p.lines[i + 1]
    return if (n.blank) n.ms else max(l.ms, n.ms + mvOverlapMs - mvOut(p, i))
}

internal fun mvOut(p: MvPlan, i: Int): Long = mvClassic.layout(p.lines[i].layout).outTime
