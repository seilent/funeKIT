package net.seilent.funekit.core

object Lrc {
    const val CAP = 64 shl 10
    const val LINE_MAX = 4096
    const val MAX_STAMP_MS = 100L * 3600 * 1000
    private const val MAX_OFFSET_MS = 3600L * 1000
    private const val MAX_LINES = 1024
    private const val SPACE = ' '.code
    private const val TAB = '\t'.code
    private const val CR = '\r'.code
    private const val LF = '\n'.code
    private const val OPEN = '['.code
    private const val CLOSE = ']'.code
    private const val LT = '<'.code
    private const val GT = '>'.code
    private const val COLON = ':'.code
    private const val DOT = '.'.code
    private const val BAD = 0xFFFD
    private const val PARSE_CAP = 96 shl 10
    internal const val SYL_MAX = 256
    private const val SYL_COST = 16
    private const val LINE_COST = 128
    private const val ROLE_COST = 96
    internal val ROLE_TAGS = listOf("[ro:]" to RoleKind.Translit, "[tr:]" to RoleKind.Translation, "[bg:]" to RoleKind.Background)

    enum class Have { None, Synced, Plain }

    enum class RoleKind { Translit, Translation, Background }

    data class Word(val byte: Int, val ms: Int, val end: Int, val joins: Boolean)

    data class Role(val kind: RoleKind, val text: String, val words: List<Word>)

    data class Line(val ms: Long, val text: String, val words: List<Word> = emptyList(), val endMs: Int = -1, val roles: List<Role> = emptyList())

    data class Parsed(val lines: List<Line>, val plain: List<String>, val cut: Boolean = false) {
        val have: Have get() = if (lines.isNotEmpty()) Have.Synced else if (plain.isNotEmpty()) Have.Plain else Have.None
    }

    private class Bytes(val b: ByteArray, val from: Int, val to: Int) {
        val size: Int get() = to - from

        operator fun get(i: Int): Int = b[from + i].toInt() and 0xFF

        fun sub(a: Int, z: Int = size) = Bytes(b, from + a, from + minOf(z, size))

        fun indexOf(c: Int, start: Int = 0): Int {
            for (i in start until size) if (get(i) == c) return i
            return -1
        }

        fun text() = b.decodeToString(from, to)

        fun trim(): Bytes {
            var a = 0
            var z = size
            while (a < z && get(a) <= SPACE) a++
            while (z > a && get(z - 1) <= SPACE) z--
            return sub(a, z)
        }
    }

    private class Main(val at: Int, val copies: Int, val stamps: List<Long>, val base: Long)

    private class RoleLine(val main: Int, val kind: RoleKind, val body: Bytes)

    private class Made(var size: Int, val text: StringBuilder, var utf8: Int, val words: MutableList<Word>)

    fun parse(p: ByteArray): Parsed {
        if (p.size > CAP) return Parsed(emptyList(), emptyList())
        val skip = if (p.size >= 3 && p[0] == 0xEF.toByte() && p[1] == 0xBB.toByte() && p[2] == 0xBF.toByte()) 3 else 0
        val raw = p.copyOfRange(skip, p.size)
        val bytes = if (utf8Valid(raw)) raw else latin1ToUtf8(raw)
        val text = Bytes(bytes, 0, bytes.size)
        val out = ArrayList<Line>()
        val plain = ArrayList<String>()
        val mains = ArrayList<Main>()
        val roles = ArrayList<RoleLine>()
        var shift = 0L
        var a = 0
        var kept = 0L
        var parent = -1
        var stamped = false
        var over = false
        while (a < text.size) {
            var b = a
            while (b < text.size && text[b] != CR && text[b] != LF) b++
            val line = text.sub(a, b)
            a = if (b >= text.size) text.size else b + 1 + if (text[b] == CR && b + 1 < text.size && text[b + 1] == LF) 1 else 0
            val stamps = ArrayList<Long>()
            var i = 0
            while (i < line.size && (line[i] == SPACE || line[i] == TAB)) i++
            val kind = if (stamped) roleKind(line, i) else null
            if (kind != null) {
                if (parent >= 0) roles += RoleLine(parent, kind, line.sub(i + 5))
                continue
            }
            var tags = 0
            var ids = 0
            while (i < line.size && line[i] == OPEN) {
                val e = line.indexOf(CLOSE, i)
                if (e < 0) break
                val tag = line.sub(i + 1, e)
                val st = stamp(tag)
                i = e + 1
                if (st != null) {
                    stamps += st
                    var j = i
                    while (j < line.size && line[j] <= SPACE) j++
                    val f = if (j < line.size && line[j] == OPEN) line.indexOf(CLOSE, j) else -1
                    if (f >= 0 && stamp(line.sub(j + 1, f)) != null) i = j
                } else {
                    offset(tag)?.let { shift = it }
                }
                tags++
                if (idTag(tag)) ids++
            }
            if (stamps.isEmpty()) {
                val rest = line.sub(i).trim()
                if ((rest.size > 0 || ids < tags || tags == 0) && plain.size < MAX_LINES) plain += (if (tags > 0) line.trim() else rest).text()
                continue
            }
            stamped = true
            parent = -1
            if (over) continue
            val s = strip(line.sub(i))
            val base = if (s.first < 0) -1L else baseOf(stamps, s.first)
            val words = place(s.syls, base)
            val end = if (s.trail < 0) -1 else maxOf(if (words.isEmpty()) 0 else words.last().ms, rel(s.trail, base))
            val cost = (s.size + words.size.toLong() * SYL_COST + LINE_COST) * stamps.size
            if (out.size + stamps.size > MAX_LINES || kept + cost > PARSE_CAP) {
                over = true
                continue
            }
            kept += cost
            parent = mains.size
            mains += Main(out.size, stamps.size, stamps, base)
            for (v in stamps) out += Line(v, s.text, words, end)
        }
        for (k in listOf(RoleKind.Background, RoleKind.Translit, RoleKind.Translation)) {
            val made = arrayOfNulls<Made>(mains.size)
            for (r in roles) {
                if (r.kind != k) continue
                val m = mains[r.main]
                val s = strip(r.body, k != RoleKind.Background)
                if (s.size == 0) continue
                val words = place(s.syls, if (m.base >= 0 || s.first < 0) m.base else baseOf(m.stamps, s.first))
                val g = made[r.main]
                if (g == null) {
                    made[r.main] = Made(s.size, StringBuilder(s.text), s.text.encodeToByteArray().size, words)
                    continue
                }
                if (k != RoleKind.Background) continue
                if (g.words.isNotEmpty()) {
                    val last = g.words.indices.maxBy { g.words[it].byte }
                    g.words[last] = g.words[last].copy(joins = false)
                }
                val at = g.utf8 + 1
                g.text.append(' ').append(s.text)
                g.size += 1 + s.size
                g.utf8 += 1 + s.text.encodeToByteArray().size
                for (w in words) g.words += w.copy(byte = w.byte + at)
                g.words.sortBy { it.ms }
                if (g.words.size > SYL_MAX) {
                    var e = -1
                    for (q in SYL_MAX - 1 until g.words.size) e = maxOf(e, g.words[q].end)
                    g.words.subList(SYL_MAX, g.words.size).clear()
                    g.words[SYL_MAX - 1] = g.words[SYL_MAX - 1].copy(end = e)
                }
            }
            var total = 0L
            for (q in mains.indices) {
                val g = made[q] ?: continue
                total += (g.size + g.words.size.toLong() * SYL_COST + ROLE_COST) * mains[q].copies
            }
            if (total == 0L) continue
            if (kept + total > PARSE_CAP) {
                over = true
                continue
            }
            kept += total
            for (q in mains.indices) {
                val g = made[q] ?: continue
                val role = Role(k, g.text.toString(), g.words)
                for (c in mains[q].at until mains[q].at + mains[q].copies) {
                    val to = out[c].roles.toMutableList()
                    val i = to.indexOfFirst { it.kind > k }
                    to.add(if (i < 0) to.size else i, role)
                    out[c] = out[c].copy(roles = to)
                }
            }
        }
        if (out.isNotEmpty()) plain.clear()
        while (plain.isNotEmpty() && plain.last().isEmpty()) plain.removeAt(plain.size - 1)
        val first = plain.indexOfFirst { it.isNotEmpty() }
        val sorted = out.map { it.copy(ms = (it.ms - shift).coerceAtMost(MAX_STAMP_MS)) }.sortedBy { it.ms }
        val lines = sorted.mapIndexed { q, l ->
            val next = if (q + 1 < sorted.size) sorted[q + 1].ms - l.ms else -1L
            l.copy(words = ends(l.words, l.endMs, next), roles = l.roles.map { it.copy(words = ends(it.words, l.endMs, next)) })
        }
        return Parsed(lines, if (first < 0) emptyList() else plain.subList(first, plain.size).toList(), over)
    }

    fun level(lines: List<Line>): Int {
        val words = lines.any { it.words.isNotEmpty() }
        val roles = lines.any { it.roles.isNotEmpty() }
        return if (!words) 0 else if (roles) 2 else 1
    }

    private class Syl(val byte: Int, val ms: Long) {
        var end = -1L
        var joins = false
    }

    private class Strip(val size: Int, val text: String, val syls: List<Syl>, val first: Long, val trail: Long)

    private fun strip(s: Bytes, ahead: Boolean = true): Strip {
        val text = ByteArray(s.size)
        val gap = ByteArray(s.size)
        val syls = ArrayList<Syl>()
        var n = 0
        var g = 0
        var at = 0
        var to = 0
        var first = -1L
        var open = -1L
        var last = -1L
        var pend = false
        var k = 0
        while (k < s.size && s[k] <= SPACE) k++
        while (k < s.size) {
            val c = s[k]
            val w = if (c == LT || c == OPEN) wordStamp(s, k) else null
            if (w != null) {
                if (first < 0) first = w.second
                if (!pend) open = w.second
                last = w.second
                pend = true
                k = w.first
                continue
            }
            if (c <= SPACE) {
                gap[g++] = c.toByte()
                k++
                continue
            }
            if (ahead && pend && syls.isEmpty() && n > 0) syls += Syl(0, 0)
            if (pend && syls.isNotEmpty()) {
                syls.last().end = open
                syls.last().joins = g == 0
            }
            if (!pend) {
                gap.copyInto(text, n, 0, g)
                n += g
            } else if (n > 0 && g > 0) {
                text[n++] = SPACE.toByte()
            }
            g = 0
            if (pend && syls.size < SYL_MAX) {
                to += text.decodeToString(at, n).encodeToByteArray().size
                at = n
                syls += Syl(to, last)
            } else if (pend) {
                syls.last().end = -1
            }
            pend = false
            text[n++] = c.toByte()
            k++
        }
        if (pend && syls.isNotEmpty()) syls.last().end = open
        return Strip(n, text.decodeToString(0, n), syls, first, if (pend) last else -1)
    }

    private fun baseOf(stamps: List<Long>, first: Long): Long {
        var base = -1L
        for (v in stamps) if (v <= first && v > base) base = v
        return if (base < 0) stamps[0] else base
    }

    private fun rel(v: Long, base: Long): Int = (v - base).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()

    private fun place(syls: List<Syl>, base: Long): MutableList<Word> {
        val out = ArrayList<Word>(syls.size)
        var prev = 0
        for (y in syls) {
            prev = maxOf(prev, rel(y.ms, base))
            out += Word(y.byte, prev, if (y.end < 0) -1 else maxOf(prev, rel(y.end, base)), y.joins)
        }
        return out
    }

    private fun wordStamp(r: Bytes, at: Int): Pair<Int, Long>? {
        val shut = if (r[at] == LT) GT else CLOSE
        var e = at + 1
        while (e < r.size && (r[e] in '0'.code..'9'.code || r[e] == COLON || r[e] == DOT)) e++
        if (e >= r.size || r[e] != shut) return null
        val ms = stamp(r.sub(at + 1, e)) ?: return null
        return e + 1 to ms
    }

    private fun moveWords(words: List<Word>, by: Long): List<Word> = words.map {
        it.copy(ms = (it.ms + by).coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), end = (it.end + by).coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
    }

    private fun rebase(l: Line, by: Long): Line {
        val end = if (l.endMs < 0) l.endMs else if (l.endMs + by >= 0) (l.endMs + by).toInt() else -1
        return l.copy(words = moveWords(l.words, by), endMs = end, roles = l.roles.map { it.copy(words = moveWords(it.words, by)) })
    }

    private fun ends(words: List<Word>, lineEnd: Int, next: Long): List<Word> = words.mapIndexed { k, w ->
        val e = when {
            w.end >= 0 -> w.end.toLong()
            k + 1 < words.size -> words[k + 1].ms.toLong()
            lineEnd >= 0 -> lineEnd.toLong()
            next >= 0 -> next
            else -> w.ms.toLong()
        }
        val cap = if (k + 1 < words.size) maxOf(w.ms, words[k + 1].ms) else Int.MAX_VALUE
        w.copy(end = e.coerceIn(w.ms.toLong(), cap.toLong()).toInt())
    }

    private fun roleKind(line: Bytes, i: Int): RoleKind? {
        if (i + 5 > line.size) return null
        for ((tag, kind) in ROLE_TAGS) if ((0 until 5).all { line[i + it] == tag[it].code }) return kind
        return null
    }

    fun shift(lines: List<Line>, ms: Long): List<Line> = lines.map {
        val at = it.ms - ms
        val l = it.copy(ms = at.coerceIn(0, MAX_STAMP_MS))
        if (at < 0) rebase(l, at) else l
    }

    fun cut(text: String): String {
        val b = text.encodeToByteArray()
        if (b.size <= LINE_MAX) return text
        var n = LINE_MAX
        while (n > 0 && (b[n].toInt() and 0xC0) == 0x80) n--
        return b.decodeToString(0, if (n > 0) n else LINE_MAX)
    }

    private fun digits(s: Bytes, lo: Int, hi: Int): Long? {
        if (s.size < lo || s.size > hi) return null
        var v = 0L
        for (i in 0 until s.size) {
            val c = s[i]
            if (c < '0'.code || c > '9'.code) return null
            v = v * 10 + (c - '0'.code)
        }
        return v
    }

    private fun stamp(t: Bytes): Long? {
        val c = t.indexOf(COLON)
        if (c < 0) return null
        val rest = t.sub(c + 1)
        var f = -1
        for (i in 0 until rest.size) if (rest[i] == DOT || rest[i] == COLON) {
            f = i
            break
        }
        val m = digits(t.sub(0, c), 1, 4) ?: return null
        val s = digits(if (f < 0) rest else rest.sub(0, f), 1, 2) ?: return null
        if (s >= 60) return null
        var frac = 0L
        if (f >= 0) {
            val fs = rest.sub(f + 1)
            frac = digits(fs, 1, 3) ?: return null
            for (k in fs.size until 3) frac *= 10
        }
        return (m * 60 + s) * 1000 + frac
    }

    private fun offset(t: Bytes): Long? {
        if (t.size < 7) return null
        val want = "offset:"
        for (i in 0 until 7) {
            val c = t[i]
            val low = if (c in 'A'.code..'Z'.code) c + 32 else c
            if (low != want[i].code) return null
        }
        var v = t.sub(7)
        while (v.size > 0 && v[0] == SPACE) v = v.sub(1)
        val neg = v.size > 0 && v[0] == '-'.code
        if (v.size > 0 && (v[0] == '-'.code || v[0] == '+'.code)) v = v.sub(1)
        val n = digits(v, 1, 7) ?: return null
        return (if (neg) -n else n).coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)
    }

    private fun idTag(t: Bytes): Boolean {
        val c = t.indexOf(COLON)
        if (c <= 0) return false
        for (i in 0 until c) if (t[i] !in 'A'.code..'Z'.code && t[i] !in 'a'.code..'z'.code) return false
        return true
    }

    private fun next(b: ByteArray, at: Int): Pair<Int, Int> {
        var p = at
        var c = b[p++].toInt() and 0xFF
        if (c >= 0xF8 || c in 0x80 until 0xC0) return BAD to p
        var n = 0
        when {
            c >= 0xF0 -> {
                c = c and 0x07
                n = 3
            }
            c >= 0xE0 -> {
                c = c and 0x0F
                n = 2
            }
            c >= 0xC0 -> {
                c = c and 0x1F
                n = 1
            }
        }
        while (n > 0) {
            if (p >= b.size || (b[p].toInt() and 0xC0) != 0x80) {
                c = BAD
                break
            }
            c = (c shl 6) or (b[p++].toInt() and 0x3F)
            n--
        }
        return c to p
    }

    private fun utf8Valid(b: ByteArray): Boolean {
        var i = 0
        while (i < b.size) {
            if ((b[i].toInt() and 0x80) == 0) {
                i++
                continue
            }
            val before = i
            val (c, p) = next(b, i)
            i = p
            val replacement = b.size - before >= 3 && b[before] == 0xEF.toByte() && b[before + 1] == 0xBF.toByte() && b[before + 2] == 0xBD.toByte()
            if (c == BAD && !replacement) return false
        }
        return true
    }

    private fun latin1ToUtf8(b: ByteArray): ByteArray {
        val out = ByteBuilder(b.size)
        for (x in b) {
            val c = x.toInt() and 0xFF
            if (c == 0) break
            if (c < 0x80) {
                out.write(c)
            } else {
                out.write(0xC0 or (c shr 6))
                out.write(0x80 or (c and 0x3F))
            }
        }
        return out.toByteArray()
    }
}
