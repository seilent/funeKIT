package net.seilent.funekit.kit.saver.mv

import net.seilent.funekit.Case
import net.seilent.funekit.Weight
import net.seilent.funekit.core.charCount
import net.seilent.funekit.core.codeAt
import net.seilent.funekit.core.codeCount
import net.seilent.funekit.fx
import net.seilent.funekit.fxInt
import net.seilent.funekit.fxMul
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.gen.TokBoard
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.repeatCp
import net.seilent.funekit.kit.saver.BITS
import net.seilent.funekit.kit.saver.GlyphRun
import net.seilent.funekit.kit.saver.IDEO_SPACE
import net.seilent.funekit.kit.saver.ONE
import net.seilent.funekit.kit.saver.PARA_MAX
import net.seilent.funekit.kit.saver.PX64_BITS
import net.seilent.funekit.kit.saver.PX64_HALF
import net.seilent.funekit.kit.saver.SUB
import net.seilent.funekit.kit.saver.SUB_HALF
import net.seilent.funekit.kit.saver.SUB_BITS
import net.seilent.funekit.kit.saver.SaverBreaks
import net.seilent.funekit.kit.saver.SaverGlyphs
import net.seilent.funekit.kit.saver.SaverRect
import net.seilent.funekit.kit.saver.SaverStyle
import net.seilent.funekit.kit.saver.SaverWords
import net.seilent.funekit.kit.saver.Utf8Next
import net.seilent.funekit.kit.saver.blankCp
import net.seilent.funekit.kit.saver.bytesOf
import net.seilent.funekit.kit.saver.cjkCp
import net.seilent.funekit.kit.saver.cjkStop
import net.seilent.funekit.kit.saver.clusterStop
import net.seilent.funekit.kit.saver.cpAt
import net.seilent.funekit.kit.saver.edgeBlank
import net.seilent.funekit.kit.saver.fxTextPx
import net.seilent.funekit.kit.saver.fxToPx
import net.seilent.funekit.kit.saver.letterCp
import net.seilent.funekit.kit.saver.markCp
import net.seilent.funekit.kit.saver.ms
import net.seilent.funekit.kit.saver.phraseCp
import net.seilent.funekit.kit.saver.rnd
import net.seilent.funekit.kit.saver.rtl
import net.seilent.funekit.kit.saver.saverBreaks
import net.seilent.funekit.kit.saver.stopCp
import net.seilent.funekit.kit.saver.stripped
import net.seilent.funekit.kit.saver.utf8
import net.seilent.funekit.kit.saver.utf8Next
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val SMALL_ROWS = 2
private const val UNITS = 10
private const val PAD_MORE = 2
private const val BUSY = 1.5
private const val PER_BAND = 4
private const val CELL_SPLIT = 16
private const val VIEW_MID = 0.5
private const val VIEW_TINY = 1e-6
private const val HALF_TURN = 180.0
private const val TWO = 2
private const val DOTS = "…"
internal const val ARROWS = 0x2190
internal const val ARROWS_END = 0x2BFF
internal const val PICTS = 0x1F000
internal const val PICTS_END = 0x1FAFF
private const val FULL_DIGIT = 0xFF10
private const val FULL_LATIN_END = 0xFF5A
private const val SUB_RUN = 8
private const val RUNS = 32
private const val COL_KEY = 16
private const val HASH_A = 0x9E3779B1.toInt()
private const val HASH_B = 0x85EBCA77.toInt()
private const val HASH_C = 0x2C1B3C6D
private const val HASH_S1 = 15
private const val HASH_S2 = 12
private const val HASH_S3 = 7
private const val SIDES = 3
private const val TAIL = 4
private const val FIFTHS = 5
private const val NO_RANK = 2

private val bottomMargin = fx(Tok.saverBottomMargin)
private val chorusU = fx(Tok.mvChorus)
private val lyricU = fx(Tok.mvLyric)
private val subU = fx(Tok.mvSub)
private val bigMaxU = fx(Tok.mvBigMax)
private val stepU = fx(Tok.mvStep)
private val bigBand = fx(Tok.mvBigBand)
private val bigRows = (fx(Tok.mvBigRows) shr BITS).toInt()
private val widen = fx(Tok.mvWiden)
private val bigY = fx(Tok.mvBigY)
private val smallY = fx(Tok.mvSmallY)
private val blurU = fx(Tok.mvBlur)
private val leadU = fx(Tok.mvLead)
private val leadGap = fx(Tok.mvLeadGap)
private val blockX = fx(Tok.mvBlockX)
private val blockY = fx(Tok.mvBlockY)
private val ruleOverU = fx(Tok.mvRuleOver)
private val ruleGapU = fx(Tok.mvRuleGap)
private val ruleW = max(1, rnd(fx(Tok.mvRule)))
private val vertTrack = fx(Tok.mvVertTrack)
private val subjectFar = (fx(Tok.mvSubject) shr BITS).toInt()

class MvFrame(val x: Int, val y: Int, val w: Int, val h: Int, val ppu: Float, val board: TokBoard.Board) {
    private val ppu64 = fx(ppu)
    private val minText = fx(board.minTextPx)

    internal fun px(u: Long): Int = rnd(fxToPx(u, ppu64))

    internal fun pxf(u: Long): Double = fxToPx(u, ppu64) / ONE.toDouble()

    internal fun to64(u: Long): Int = ((fxToPx(u, ppu64) + PX64_HALF) shr PX64_BITS).toInt()

    internal val minPx: Int get() = rnd(minText)

    internal fun textPx(u: Long): Int = fxTextPx(u, ppu64, minText)

    internal fun small(u: Long): Boolean = fxToPx(u, ppu64) > minText
}

internal class MvRow(val b: Int, val run: GlyphRun)

internal class MvGlyph(
    val face: Int,
    val gid: Int,
    val byte: Int,
    val px: Int,
    val ox: Int,
    val oy: Int,
    val box: SaverRect,
    val run: Int,
    val sub: Boolean,
    val angle: Int = 0,
) {
    var at = 0L
    var mid = 0
    var along = 0
    var sx = 0
    var sy = 0
}

internal class MvSlot {
    var phrase = -1
    var plan: MvPlan? = null
    val g = ArrayList<MvGlyph>()
    val mate = ArrayList<MvGlyph>()
    var held = false
    var x = 0
    var y = 0
    var lead = 0
    var colx = 0
    var top = 0
    var vert = false
    var ink = SaverRect.NONE
    var glyphs = SaverRect.NONE
    var px = 0
    var kind = MvKind.Small
    var rows = 0
    var cut = false
    var reveal = 0L
    var layout = MvClassic.Row
    var grow = 0L
    var widen = false
    var lag = 0L
    var leave = -1L
    var cutE = 0L
    var pick: MvPick? = null
    var lower: MvPick? = null
    var grouped = false
    var settle = 0L
    var job: MvAtlas? = null
    var wide: MvAtlas? = null
    var posted = false
    var ready = false
    var wait = 0L
    var inAt = -1L
    var inPos = -1L
    var lift = 0L

    fun clear() {
        phrase = -1
        plan = null
        g.clear()
        mate.clear()
        held = false
        x = 0
        y = 0
        lead = 0
        colx = 0
        top = 0
        vert = false
        ink = SaverRect.NONE
        glyphs = SaverRect.NONE
        px = 0
        kind = MvKind.Small
        rows = 0
        cut = false
        reveal = 0
        layout = MvClassic.Row
        grow = 0
        widen = false
        lag = 0
        leave = -1
        cutE = 0
        pick = null
        lower = null
        grouped = false
        settle = 0
        job = null
        wide = null
        posted = false
        ready = false
        wait = 0
        inAt = -1
        inPos = -1
        lift = 0
    }
}

internal fun pitchOf(px: Int): Int = Metrics.ascent(px) + Metrics.descent(px)

internal fun style(px: Int, ja: Boolean): SaverStyle = SaverStyle(Weight.Light, px, 0, false, Case.Mixed, ja)

private fun trimmed(b: ByteArray, b0: Int, b1: Int): IntArray {
    var a = b0
    var z = b1
    fun wide(at: Int) = z - a >= WIDE_BYTES && cpAt(b, at) == IDEO_SPACE
    while (a < z) a += if ((b[a].toInt() and BYTE) <= SPACE) 1 else if (wide(a)) WIDE_BYTES else break
    while (z > a) z -= if ((b[z - 1].toInt() and BYTE) <= SPACE) 1 else if (wide(z - WIDE_BYTES)) WIDE_BYTES else break
    return intArrayOf(a, z)
}

private const val BYTE = 0xFF
private const val SPACE = 0x20
private const val WIDE_BYTES = 3

internal fun bidiPieces(b: ByteArray): List<IntArray> {
    val out = ArrayList<IntArray>()
    var start = 0
    val o = Utf8Next(0, 0)
    while (b.size - start > PARA_MAX) {
        var p = start
        var at = 0
        var edge = 0
        var space = 0
        while (at <= PARA_MAX) {
            if (at > 0) edge = at
            if (at > 0 && b[p] == ' '.code.toByte()) space = at
            utf8Next(b, p, o)
            p = o.at
            at = p - start
        }
        val cut = if (space != 0) space else edge
        out += intArrayOf(start, start + cut)
        start += if (space != 0) cut + 1 else cut
    }
    if (out.isEmpty() || start < b.size) out += intArrayOf(start, b.size)
    return out
}

private inline fun partition(n: Int, holds: (Int) -> Boolean): Int {
    var lo = 0
    var hi = n
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (holds(mid)) lo = mid + 1 else hi = mid
    }
    return lo
}

internal fun mvRows(
    glyphs: SaverGlyphs,
    st: SaverStyle,
    s: String,
    breaks: Lazy<SaverBreaks>,
    width: Int,
    whole: Boolean,
    out: ArrayList<MvRow>,
): Boolean {
    out.clear()
    val b = utf8(s)
    val wide = width.toLong() * SUB
    fun row(b0: Int, b1: Int): Boolean {
        val k = trimmed(b, b0, b1)
        out += MvRow(k[0], glyphs.run(st, bytesOf(b, k[0], k[1])))
        return out.last().run.width64 <= wide
    }
    if (b.size <= PARA_MAX) {
        val all = glyphs.run(st, s)
        if (all.width64 <= wide) {
            out += MvRow(0, all)
            return true
        }
        val (cut, edged) = mvCut(s, breaks.value, whole, whole && rtl(s))
        var fit = row(0, cut)
        fit = row(cut, b.size) && fit
        if (fit) return edged || !whole
        out.clear()
    }
    val br = breaks.value
    val bidi = rtl(s)
    var fit = true
    val o = Utf8Next(0, 0)
    val any = ArrayList<Int>()
    val word = ArrayList<Int>()
    val edge = ArrayList<Int>()
    for (piece in bidiPieces(b)) {
        val p0 = piece[0]
        val pe = piece[1]
        val all = glyphs.run(st, bytesOf(b, p0, pe))
        val at = all.g.map { (p0 + it.byte) to it.x64 }.sortedWith(compareBy<Pair<Int, Int>>({ it.first }, { it.second }))
        fun xAt(q: Int): Int {
            val i = partition(at.size) { at[it].first < q }
            return if (i == at.size) all.width64 else at[i].second
        }
        fun holds(b0: Int, q: Int): Boolean {
            val k = trimmed(b, b0, q)
            if (bidi) return glyphs.run(st, bytesOf(b, k[0], k[1])).width64 <= wide
            if (k[1] + WIDE_BYTES > q || cpAt(b, q - WIDE_BYTES) != IDEO_SPACE) return xAt(q) - xAt(b0) <= wide
            return xAt(k[1]) - xAt(b0) + glyphs.width64(st, " ") <= wide
        }
        var b0 = p0
        while (b0 < pe) {
            any.clear()
            word.clear()
            edge.clear()
            var back = 0
            var prev = 0
            var next = 0
            var prevCjk = false
            var p = b0
            while (p <= pe) {
                val q = p
                if (p == pe) {
                    any += q
                    edge += q
                    break
                }
                utf8Next(b, p, o)
                p = o.at
                val c = o.cp
                val cjk = cjkCp(c)
                if (q > b0 && !blankCp(c) && !markCp(c) && br.letter[q]) {
                    any += q
                    if (br.word[q]) word += q
                    if (whole) {
                        if (mvBreak(back, prev, c, bidi)) edge += q
                    } else if (blankCp(prev) || phraseCp(prev) || cjkStop(prev) || stopCp(prev) || cjk != prevCjk) edge += q
                }
                if (q == b0) next = p
                if (whole && markCp(c)) continue
                back = mvBack(back, prev, c)
                prev = c
                prevCjk = cjk
            }
            val start = b0
            val inAt = partition(any.size) { holds(start, any[it]) }
            var b1 = max(next, b0 + 1)
            var edged = false
            if (inAt > 0) {
                b1 = any[inAt - 1]
                val e = partition(edge.size) { edge[it] <= any[inAt - 1] }
                val w = partition(word.size) { word[it] <= any[inAt - 1] }
                if (e > 0) b1 = edge[e - 1] else if (w > 0) b1 = word[w - 1]
                edged = e > 0
            }
            fit = row(b0, b1) && (edged || !whole) && fit
            b0 = b1
            while (b0 < pe && (b[b0].toInt() and BYTE) <= SPACE) b0++
        }
    }
    return fit
}

private fun mvTorn(s: String, rows: List<MvRow>, bidi: Boolean): Boolean {
    val b = utf8(s)
    val o = Utf8Next(0, 0)
    var k = 1
    var back = 0
    var prev = 0
    while (k < rows.size && o.at < b.size) {
        val at = o.at
        utf8Next(b, at, o)
        val c = o.cp
        if (at == rows[k].b) {
            val n = Utf8Next(0, o.at)
            while (n.at < b.size && (n.cp == 0 || markCp(n.cp))) utf8Next(b, n.at, n)
            if (mvSplit(back, prev, c, n.cp, bidi)) return true
            k++
        }
        if (markCp(c)) continue
        back = mvBack(back, prev, c)
        prev = c
    }
    return false
}

internal fun mvDots(glyphs: SaverGlyphs, st: SaverStyle, t: String, width: Int): GlyphRun {
    val b = utf8(t)
    val br = saverBreaks(t)
    val at = ArrayList<Int>()
    val o = Utf8Next(0, 0)
    var p = 0
    while (p < b.size) {
        val q = p
        utf8Next(b, p, o)
        p = o.at
        if (q > 0 && !blankCp(o.cp) && !markCp(o.cp) && br.letter[q]) at += q
    }
    fun dots(q: Int): String {
        val k = trimmed(b, 0, q)
        return bytesOf(b, k[0], k[1]) + DOTS
    }
    val inAt = partition(at.size) { glyphs.run(st, dots(at[it])).width64 <= width.toLong() * SUB }
    return glyphs.run(st, dots(if (inAt == 0) 0 else at[inAt - 1]))
}

internal fun mvFit(x: Int, lo: Int, hi: Int): Int = if (lo > hi) (lo + hi) / TWO else x.coerceIn(lo, hi)

private fun ofLine(w: SaverWords, k: Int): String = if (k >= 0 && k < w.lines.size) w.lines[k] else ""

internal class MvSizes(val sizes: List<Long>, val big: Int, val cols: Int)

internal fun mvSizes(f: MvFrame, big: Boolean): MvSizes {
    val sizes = ArrayList<Long>()
    if (big) {
        var z = bigMaxU
        while (z >= chorusU) {
            sizes += z
            z -= stepU
        }
    }
    val nbig = sizes.size
    var z = lyricU
    while (z > subU) {
        sizes += z
        z -= stepU
    }
    sizes += subU
    val cols = sizes.size
    z = subU
    while (f.small(z)) {
        z -= stepU
        sizes += z
    }
    return MvSizes(sizes, nbig, cols)
}

internal fun mvTall(f: MvFrame, l: MvLine, w: SaverWords, wide64: Int, shaped: Int, pitch: IntArray, subPitch: Int): Int {
    l.low = 0
    if (l.blank || l.main < 0 || l.kind == MvKind.Vert) return 0
    val m = f.px(bottomMargin)
    val span = f.h - TWO * m
    val width = f.w - TWO * m
    if (l.kind == MvKind.Lead) {
        val t = ofLine(w, l.main)
        var rest = stripped(t)
        var head = false
        var i = 0
        while (i < t.length) {
            val c = t.codeAt(i)
            i += charCount(c)
            if (!letterCp(c) || c in ARROWS..ARROWS_END || c in PICTS..PICTS_END) continue
            if (cjkCp(c) && c !in FULL_DIGIT..FULL_LATIN_END) {
                head = true
                rest = stripped(t.substring(clusterStop(t, i - charCount(c))))
            }
            break
        }
        val units = codeCount(rest, 0, rest.length)
        val es = f.textPx(subU)
        val el = f.textPx(leadU)
        val step = max(1, es + rnd(fxMul(vertTrack, fxInt(es))))
        val top = if (head) el + rnd(fxMul(leadGap, fxInt(el))) else 0
        if (units < TWO * max(0, (span - top) / step)) return 0
    }
    val big = l.kind == MvKind.Big
    val ladder = mvSizes(f, true)
    val sizes = ladder.sizes
    val nbig = ladder.big
    val sub = if (l.sub >= 0) subPitch else 0
    val room = span - sub
    val band = rnd(fxMul(bigBand, f.h.toLong() shl BITS)) - sub
    val lyric = f.textPx(lyricU)
    var rows = 0
    fun lay(wide: Int): Int {
        var tall = 0
        var k = if (big) 0 else nbig
        while (k < sizes.size && k < pitch.size) {
            val w64 = wide64.toLong() * f.textPx(sizes[k]) / max(1, lyric)
            val row = wide.toLong() * SUB
            val n = max(1L, (w64 + row - 1) / row)
            rows = (if (n > 1 && (w64 - (n - 1) * row) * FIFTHS > row * TAIL) n + 1 else n).toInt()
            tall = rows * pitch[k]
            if (if (big && k < nbig) rows <= bigRows && tall <= band else tall <= room) return tall
            if (k + 1 == sizes.size || k + 1 == pitch.size) {
                rows = min(rows, max(1, room / max(1, pitch[k])))
                tall = rows * pitch[k]
            }
            k++
        }
        return tall
    }
    val across = if (l.kind == MvKind.Small) (width.toLong() * ONE / (ONE + widen)).toInt() else width
    var tall = lay(across)
    if (l.kind == MvKind.Small && rows > SMALL_ROWS && across < width) tall = lay(width)
    if (nbig < pitch.size) l.low = if (shaped >= 0) shaped * pitch[nbig] + sub else span + 1
    return tall + sub
}

internal class MvRules(val plan: MvPlan, val phrase: Int, val top: Int, val until0: Long, val at: Long) {
    val rule = arrayOf(SaverRect.NONE, SaverRect.NONE)
    var from = -1L
    var until = until0
    lateinit var pick: MvPick
    var picked = false
    var on = false
    var x = 0
    var y = 0
    var job: MvAtlas? = null
}

internal class MvMarks {
    var plan: MvPlan? = null
    var phrase = -1
    var walk: MvWalk? = null
    var landed = -1L
    var lag = 0L
    val cells = ArrayList<SaverRect>()
    val faces = ArrayList<SaverRect>()
}

internal class MvColBox {
    var a0 = Int.MAX_VALUE
    var a1 = Int.MIN_VALUE
    var ol = 0
    var ok = false
}

private val bandCol = (fx(Tok.mvBandCol) shr BITS).toInt()
private val flashUpMs = ms(fx(Tok.motion_mvFlashUp)).toLong()
private val flashHoldMs = ms(fx(Tok.motion_mvFlashHold)).toLong()

internal fun mvBands(map: IntArray): IntArray {
    val n = mvBands
    val rest = n - bandCol
    val sum = LongArray(n)
    val got = BooleanArray(1)
    val subject = mvBusyOf(map, true, sum, got)
    if (subject < 0) return if (got[0] && sum[rest] > sum[n - 1 - rest]) intArrayOf(n - 1 - rest, rest) else intArrayOf(rest, n - 1 - rest)
    val out = (0 until n).filter { abs(it - subject) >= subjectFar }.sortedWith(compareBy<Int>({ sum[it] }, { -it })).toMutableList()
    if (out.isEmpty()) out += rest
    val other = (1 until out.size).firstOrNull { (out[it] < subject) != (out[0] < subject) }
    if (other != null) out.add(1, out.removeAt(other))
    return out.toIntArray()
}

internal fun mvSectionOf(p: MvPlan, ms: Long): Int {
    var k = 0
    while (k < p.sections.size && p.sections[k] <= ms) k++
    return max(0, k - 1)
}

internal fun mvSectionEnd(p: MvPlan, j: Int): Long {
    if (j >= p.sections.size) return p.end
    val a = p.sections[j]
    val b = if (j + 1 < p.sections.size) p.sections[j + 1] else max(p.end, a + 1)
    var cut = b
    for (s in p.gaps) if (a < s.a && s.a < b) cut = min(cut, s.a + flashUpMs)
    if (cut == b && j + 1 < p.sections.size && j + 1 < p.chorus.size && p.chorus[j + 1] && b >= flashUpMs + flashHoldMs) cut = b - flashHoldMs
    return max(a, cut)
}

internal class MvVertState {
    val rules = ArrayList<MvRules>()
    val cols = HashMap<Long, MvColBox>()
    var seed = 0
}

private fun turn(st: SaverStyle): SaverStyle = st.copy(track64 = rnd(fxMul(vertTrack, fxInt(st.px * SUB))))

internal fun mvLay(
    f: MvFrame,
    glyphs: SaverGlyphs,
    p: MvPlan,
    w: SaverWords,
    s: MvSlot,
    phrase: Int,
    view: IntArray?,
    shown: List<SaverRect>,
    shownAt: IntArray,
    mv: SaverMv,
    lag: Long,
    from0: Int = 0,
): Boolean {
    s.phrase = phrase
    s.plan = p
    val vs = mv.vert
    val l = p.lines[phrase]
    val m = f.px(bottomMargin)
    val span = f.h - TWO * m
    val width = f.w - TWO * m
    val ja = p.kana
    var kind = l.kind
    var layId = l.layout
    var lay = mvClassic.layout(layId)
    var st = style(f.textPx(lay.size), ja)
    val ss = style(f.textPx(subU), ja)
    val main = ofLine(w, l.main)
    val sub = if (l.sub >= 0) ofLine(w, l.sub) else ""
    val breaks = lazy(LazyThreadSafetyMode.NONE) { saverBreaks(main) }
    val ladder = mvSizes(f, kind == MvKind.Big)
    val sizes = ladder.sizes
    val big = ladder.big
    val cols = ladder.cols
    val prior = if (l.pair in 0 until phrase) mv.find(l.pair) else null
    var from = from0
    if (from == 0 && (l.kind == MvKind.Vert || l.kind == MvKind.Lead) && prior != null && prior.vert) {
        while (from + 1 < cols && f.textPx(sizes[from]) > prior.px) from++
    }
    val none = SaverVertical(st, emptyList(), emptyList(), 0, 0, true)
    var head = ""
    var headAt = 0
    var rest = main
    var restAt = 0
    var ls = st
    var lv = none
    var v = none
    var twin = none
    var top = 0
    if (kind == MvKind.Lead) {
        var i = 0
        while (i < main.length) {
            val b = i
            val c = main.codeAt(i)
            i += charCount(c)
            if (!letterCp(c) || c in ARROWS..ARROWS_END || c in PICTS..PICTS_END) continue
            if (cjkCp(c) && c !in FULL_DIGIT..FULL_LATIN_END) {
                i = clusterStop(main, b)
                head = main.substring(b, i)
                headAt = utf8(main.substring(0, b)).size
                var r0 = i
                while (r0 < main.length && edgeBlank(main[r0])) r0++
                rest = stripped(main.substring(i))
                restAt = headAt + utf8(main.substring(b, r0)).size
                ls = st.copy(px = f.textPx(lay.lead))
                lv = mvVertical(glyphs, ls, head, 0, pitchOf(ls.px) * SUB)
                top = ((lv.height64 + SUB - 1) shr SUB_BITS) + rnd(fxMul(lay.leadGap, fxInt(ls.px)))
            }
            break
        }
    }
    var vert = false
    var used = from
    val sp = pitchOf(ss.px)
    val subl = if (sub.isEmpty() || kind != MvKind.Vert) none else mvVertical(glyphs, turn(ss), sub, span * SUB, sp * SUB)
    val subw = (subl.width64 + SUB - 1) shr SUB_BITS
    if (kind == MvKind.Vert || kind == MvKind.Lead) {
        var k = from
        while (k < cols && !vert) {
            used = k
            st = style(f.textPx(sizes[k]), ja)
            val over = if (kind == MvKind.Vert && lay.rules) TWO * f.px(ruleOverU) else 0
            val colp = if (kind == MvKind.Vert) rnd(fxMul(blockX, fxInt(st.px))) else pitchOf(st.px)
            v = if (rest.isEmpty()) none else mvVertical(glyphs, turn(st), rest, (span - top - over) * SUB, colp * SUB)
            val ruled = ((v.width64 + SUB - 1) shr SUB_BITS) + (if (l.pair >= 0) colp else 0) +
                (if (subw > 0) subw + pitchOf(st.px) - st.px else 0) + (if (lay.rules) TWO * (f.px(ruleGapU) + ruleW) else 0)
            vert = if (rest.isEmpty()) head.isNotEmpty() else v.fits && (kind != MvKind.Vert || ruled <= width)
            if (vert && kind == MvKind.Vert && l.pair > phrase) {
                val drop = rnd(fxMul(blockY, fxInt(st.px)))
                twin = mvVertical(glyphs, turn(st), ofLine(w, p.lines[l.pair].main), (span - top - over - drop) * SUB, colp * SUB)
                vert = twin.fits && twin.cols.size <= 1
            }
            k++
        }
    }
    if (!vert) {
        val back = lay.fallback
        if (back != null) {
            layId = back
            lay = mvClassic.layout(back)
            kind = mvKind(lay.form)
        }
        head = ""
        top = 0
    }
    s.grow = lay.widen
    val room = span - (if (sub.isEmpty()) 0 else sp)
    val rows = ArrayList<MvRow>()
    var cut = false
    val band = rnd(fxMul(bigBand, f.h.toLong() shl BITS)) - (span - room)
    val across = if (kind == MvKind.Small && s.grow != 0L) (width.toLong() * ONE / (ONE + s.grow)).toInt() else width
    val bandW = f.w / mvBands
    val bandH = f.h / mvBands
    val mk = mv.marks
    val walk = mv.walk
    if (mk.plan !== p || mk.phrase != phrase || mk.walk !== walk || mk.landed != walk.landed || mk.lag != lag) {
        mk.plan = p
        mk.phrase = phrase
        mk.walk = walk
        mk.landed = walk.landed
        mk.lag = lag
        mk.cells.clear()
        mk.faces.clear()
        val take = mv.takeOf(p, l.ms)
        if (take >= 0) {
            val takes = mv.takes(p)
            val at0 = l.ms + lag
            val end = max(at0 + 1, mv.offIn(p, phrase, lag) + mv.outIn(p, phrase, lag))
            val grid = takes[take].at
            val ps = MvPose()
            val was = MvPose()
            val uv = DoubleArray(TWO)
            val screen = SaverRect(0, 0, f.w, f.h)
            var at = at0
            while (true) {
                mv.camera.pose(p, takes, at, ps)
                if (at == at0 || !ps.same(was)) {
                    for (q in 0 until walk.subjects.size / TWO) {
                        mvToView(ps, walk.subjects[TWO * q].toDouble(), walk.subjects[TWO * q + 1].toDouble(), uv)
                        val qx = uv[0]
                        val qy = uv[1]
                        val box = SaverRect(qx.toInt() - bandW / TWO, qy.toInt() - bandH, qx.toInt() + bandW / TWO, qy.toInt() + bandH / TWO)
                        if (box.intersect(screen).empty) continue
                        val col = floor(qx / bandW).toInt().coerceIn(0, mvBands - 1)
                        val row = floor(qy / bandH).toInt().coerceIn(0, mvBands - 1)
                        val cell = SaverRect(col * bandW, max(0, row - 1) * bandH, (col + 1) * bandW, (row + 1) * bandH)
                        if (cell !in mk.cells) mk.cells += cell
                        if (box !in mk.faces) mk.faces += box
                    }
                }
                was.set(ps)
                if (at >= end - 1) break
                at = min(end - 1, grid + ((at - grid) / PATH_MS + 1) * PATH_MS)
            }
        }
    }
    val cells = ArrayList(mk.cells)
    val faces = mk.faces
    val busy = BooleanArray(mvBands)
    for (o in cells) {
        var r = o.y0 / bandH
        while (r < o.y1 / bandH && r < mvBands) {
            busy[r] = true
            r++
        }
    }
    val kindY = rnd(fxMul(if (kind == MvKind.Big) bigY else smallY, f.h.toLong() shl BITS))
    val below = if (sub.isEmpty()) 0 else sp
    fun split(r: List<MvRow>): Boolean = r.size > 1 && r.any { breaks.value.split.getOrElse(it.b) { false } }
    fun layRows(wide: Int, words: Boolean): Boolean {
        val end = if (words) cols else sizes.size
        var held = vert
        cut = false
        var k = 0
        var chose = 0
        while (!held && k < end) {
            chose = k
            st = style(f.textPx(sizes[k]), ja)
            val tall = if (mvRows(glyphs, st, main, breaks, wide, words, rows)) rows.size * pitchOf(st.px) else Int.MAX_VALUE
            held = if (k < big) rows.size <= bigRows && tall <= band else tall <= room
            k++
        }
        fun lower(ok: (List<MvRow>, Int) -> Boolean) {
            var q = chose + 1
            while (q <= big && q < sizes.size) {
                val at = style(f.textPx(sizes[q]), ja)
                val next = ArrayList<MvRow>()
                val tall = if (mvRows(glyphs, at, main, breaks, wide, words, next)) next.size * pitchOf(at.px) else Int.MAX_VALUE
                if ((if (q < big) next.size <= bigRows && tall <= band else tall <= room) && ok(next, tall)) {
                    chose = q
                    st = at
                    rows.clear()
                    rows.addAll(next)
                    return
                }
                q++
            }
        }
        if (held && !vert && chose < big && split(rows)) lower { r, _ -> !split(r) }
        if (held && !vert && cells.isNotEmpty() && !mvReach(busy, rows.size * pitchOf(st.px) + below, kindY, f)) {
            val whole = !split(rows)
            lower { r, tall -> mvReach(busy, tall + below, kindY, f) && !(whole && split(r)) }
        }
        val keep = max(1, room / pitchOf(st.px))
        if (!held && rows.size > keep) {
            while (rows.size > keep) rows.removeAt(rows.size - 1)
            val last = rows.removeAt(rows.size - 1)
            rows += MvRow(last.b, mvDots(glyphs, st, bytesOf(utf8(main), last.b, utf8(main).size), wide))
            cut = true
        }
        return held
    }
    var narrow = true
    fun tryRows(words: Boolean): Boolean {
        val held = layRows(across, words)
        narrow = vert || kind != MvKind.Small || rows.size <= SMALL_ROWS || across >= width
        return if (narrow) held else layRows(width, words)
    }
    tryRows(false)
    if (!vert && mvWhole(main) && mvTorn(main, rows, rtl(main)) && !tryRows(true)) tryRows(false)
    val pitch = pitchOf(st.px)
    val g = s.g
    g.clear()
    val rules = ArrayList<SaverRect>()
    fun put(ts: SaverStyle, face: Int, angle: Int, gid: Int, byte: Int, ox: Int, oy: Int, box: SaverRect, run: Int, part: Boolean) {
        val q = MvGlyph(face, gid, byte, ts.px, ox, oy, box, run, part, angle)
        q.along = if (vert) oy else ox
        g += q
    }
    fun at64(v64: Int): Int = (v64 + SUB_HALF) shr SUB_BITS
    var col0 = 0
    if (vert) {
        val lw = (lv.width64 + SUB - 1) shr SUB_BITS
        var dx = 0
        if (head.isNotEmpty()) {
            for (q in lv.g) if (!q.box.empty) put(ls, q.face, q.angle, q.gid, headAt + q.byte, at64(q.x64), at64(q.y64), q.box, 0, false)
            dx = lw / TWO - (if (v.cols.isEmpty()) lw / TWO else v.cols[0].x64 shr SUB_BITS)
            col0 = lw / TWO
        } else {
            col0 = if (v.cols.isEmpty()) 0 else v.cols[0].x64 shr SUB_BITS
        }
        val run0 = if (head.isEmpty()) 0 else 1
        for (q in v.g) {
            if (q.box.empty) continue
            put(st, q.face, q.angle, q.gid, restAt + q.byte, at64(q.x64) + dx, at64(q.y64) + top,
                SaverRect(q.box.x0 + dx, q.box.y0 + top, q.box.x1 + dx, q.box.y1 + top), run0 + q.col, false)
        }
        var left = Int.MAX_VALUE
        for (q in g) left = min(left, q.box.x0)
        var u = none
        if (sub.isNotEmpty() && left != Int.MAX_VALUE) {
            u = if (kind == MvKind.Vert) subl else mvVertical(glyphs, turn(ss), sub, span * SUB, sp * SUB)
            val ux = left - ((u.width64 + SUB - 1) / SUB) - (pitch - st.px)
            for (q in u.g) {
                if (q.box.empty) continue
                put(ss, q.face, q.angle, q.gid, q.byte, at64(q.x64) + ux, at64(q.y64) + top,
                    SaverRect(q.box.x0 + ux, q.box.y0 + top, q.box.x1 + ux, q.box.y1 + top), SUB_RUN + q.col, true)
            }
        }
        if (kind == MvKind.Vert && lay.rules && !(prior != null && !prior.ink.empty)) {
            val gap = f.px(ruleGapU)
            val over = f.px(ruleOverU)
            var len = 0
            var x0 = Int.MAX_VALUE
            var x1 = Int.MIN_VALUE
            for (c in v.cols) len = max(len, c.len64 shr SUB_BITS)
            for (c in u.cols) len = max(len, c.len64 shr SUB_BITS)
            for (q in g) {
                x0 = min(x0, q.box.x0)
                x1 = max(x1, q.box.x1)
            }
            val colp = rnd(fxMul(blockX, fxInt(st.px)))
            val dy = rnd(fxMul(blockY, fxInt(st.px)))
            if (l.pair > phrase) {
                val ddx = col0 - colp - (if (twin.cols.isEmpty()) 0 else twin.cols[0].x64 shr SUB_BITS)
                for (c in twin.cols) len = max(len, dy + (c.len64 shr SUB_BITS))
                for (q in twin.g) {
                    if (q.box.empty) continue
                    val c = MvGlyph(q.face, q.gid, q.byte, st.px, at64(q.x64) + ddx, at64(q.y64) + dy,
                        SaverRect(q.box.x0 + ddx, q.box.y0 + dy, q.box.x1 + ddx, q.box.y1 + dy), 0, false, q.angle)
                    s.mate += c
                    x0 = min(x0, c.box.x0)
                }
            }
            if (x0 < x1) {
                for (r in vs.rules) {
                    if (r.plan === p && r.phrase != phrase && mv.sameShot(p, r.phrase, phrase) && mv.ruleEnd(r) > l.ms &&
                        x1 - x0 + TWO * gap <= r.rule[1].x0 - r.rule[0].x1 && len + TWO * over <= r.rule[0].y1 - r.rule[0].y0
                    ) {
                        s.held = true
                        s.x = (r.rule[0].x1 + r.rule[1].x0 - x0 - x1) / TWO
                        s.y = r.top - top
                    }
                }
                var wide = x1 - x0
                var most = len
                fun box(t: SaverVertical, dx0: Int, dl: Int, c: MvColBox) {
                    for (q in t.g) {
                        if (q.box.empty) continue
                        c.a0 = min(c.a0, q.box.x0 + dx0)
                        c.a1 = max(c.a1, q.box.x1 + dx0)
                    }
                    for (cc in t.cols) c.ol = max(c.ol, dl + (cc.len64 shr SUB_BITS))
                }
                val takes = mv.takes(p)
                val sk = mv.takeOf(p, l.ms)
                val s0 = if (sk >= 0) takes[sk].at else l.ms
                val s1 = if (sk >= 0) takes[sk].end else l.ms
                var k = 0
                while (!s.held && k < p.lines.size && p.lines[k].ms < s1) {
                    val o = p.lines[k]
                    if (k == phrase || o.ms < s0 || o.blank || o.kind != MvKind.Vert || o.pair in 0 until k) {
                        k++
                        continue
                    }
                    val c = vs.cols.getOrPut((k.toLong() shl COL_KEY) or st.px.toLong()) {
                        val c = MvColBox()
                        val ov = mvVertical(glyphs, turn(st), ofLine(w, o.main), (span - TWO * over) * SUB, colp * SUB)
                        c.ok = ov.fits && ov.cols.isNotEmpty()
                        if (c.ok) box(ov, 0, 0, c)
                        if (c.ok && o.sub >= 0 && c.a0 < c.a1) {
                            val ou = mvVertical(glyphs, turn(ss), ofLine(w, o.sub), span * SUB, sp * SUB)
                            box(ou, c.a0 - ((ou.width64 + SUB - 1) / SUB) - (pitch - st.px), 0, c)
                        }
                        if (c.ok && o.pair > k) {
                            val ot = mvVertical(glyphs, turn(st), ofLine(w, p.lines[o.pair].main), (span - TWO * over - dy) * SUB, colp * SUB)
                            box(ot, (ov.cols[0].x64 shr SUB_BITS) - colp - (if (ot.cols.isEmpty()) 0 else ot.cols[0].x64 shr SUB_BITS), dy, c)
                        }
                        c
                    }
                    if (c.ok && c.a0 < c.a1 && c.a1 - c.a0 + TWO * (gap + ruleW) <= width) {
                        wide = max(wide, c.a1 - c.a0)
                        most = max(most, c.ol)
                    }
                    k++
                }
                val c0 = (x0 + x1 - wide) / TWO
                if (!s.held) {
                    rules += SaverRect(c0 - gap - ruleW, top - over, c0 - gap, top + most + over)
                    rules += SaverRect(c0 + wide + gap, top - over, c0 + wide + gap + ruleW, top + most + over)
                }
            }
        }
    } else {
        class Laid(val row: MvRow, val st: SaverStyle, val base: Int, val id: Int, val part: Boolean)
        val laid = ArrayList<Laid>()
        val asc = Metrics.ascent(st.px)
        for (r in rows.indices) laid += Laid(rows[r], st, asc + r * pitch, r, false)
        if (sub.isNotEmpty()) laid += Laid(MvRow(0, glyphs.run(ss, sub)), ss, rows.size * pitch + Metrics.ascent(ss.px), rows.size, true)
        var wide = 0
        for (r in laid) wide = max(wide, (r.row.run.width64 + SUB - 1) / SUB)
        for (r in laid) {
            val x0 = (wide - (r.row.run.width64 + SUB - 1) / SUB) / TWO
            for (q in r.row.run.g) {
                val b = glyphs.box(q.face, r.st.px, q.gid) ?: continue
                if (b.empty) continue
                val ox = x0 + ((q.x64 + q.dx64 + SUB_HALF) shr SUB_BITS)
                val oy = r.base + (q.dy64 shr SUB_BITS)
                put(r.st, q.face, 0, q.gid, r.row.b + q.byte, ox, oy, SaverRect(ox + b.x0, oy + b.y0, ox + b.x1, oy + b.y1), r.id, r.part)
            }
        }
    }
    s.px = st.px
    s.lead = if (head.isEmpty()) 0 else ls.px
    s.kind = kind
    s.rows = if (vert) v.cols.size else rows.size
    s.vert = vert
    s.cut = cut
    if (g.isEmpty()) return false
    val order = g.sortedWith(compareBy<MvGlyph>({ it.run }, { it.along }))
    g.clear()
    g.addAll(order)
    val after = prior != null && !prior.ink.empty
    val ruled = kind == MvKind.Vert && (rules.isNotEmpty() || s.held || after)
    val mid = LongArray(RUNS)
    val many = IntArray(RUNS)
    var lo = -1
    var hi = -1
    for (q in g) {
        if (q.run !in 0 until RUNS) continue
        mid[q.run] += (q.box.x0 + q.box.x1).toLong()
        many[q.run]++
    }
    for (r in 0 until RUNS) {
        if (many[r] == 0) continue
        if (lo < 0 || mid[r] / many[r] < mid[lo] / many[lo]) lo = r
        if (hi < 0 || mid[r] / many[r] > mid[hi] / many[hi]) hi = r
    }
    var prev = 0
    for (k in g.indices) {
        var h = vs.seed xor (phrase * HASH_A + k * HASH_B)
        h = h xor (h ushr HASH_S1)
        h *= HASH_C
        h = h xor (h ushr HASH_S2)
        val hb = h ushr HASH_S3
        var side = if (k > 0) (prev + 1 + (hb and 1)) % SIDES else hb % SIDES
        if (ruled) {
            val left = g[k].run == lo && s.mate.isEmpty()
            val right = g[k].run == hi && !after
            val allow = intArrayOf(if (left) 0 else 1, TWO)
            val n = if (left != right) TWO else 1
            if (n == 1) allow[0] = TWO
            val can = IntArray(TWO)
            var mm = 0
            for (i in 0 until n) if (k == 0 || allow[i] != prev) can[mm++] = allow[i]
            side = if (mm > 0) can[hb % mm] else allow[0]
        }
        prev = side
        g[k].sx = if (side == 0) 1 else if (side == 1) -1 else 0
        g[k].sy = if (side == TWO) 1 else 0
    }
    var ink = g[0].box
    for (q in g) ink = ink.unite(q.box)
    val bare = ink
    for (r in rules) ink = ink.unite(r)
    if (!vert) col0 = (ink.x0 + ink.x1) / TWO
    val mainBytes = g.filter { !it.sub }.map { it.byte }.toIntArray()
    val subBytes = g.filter { it.sub }.map { it.byte }.toIntArray()
    val at0 = mvStagger(w, l, kind, l.main, mainBytes, p.dense, p.median)
    val at1 = mvStagger(w, l, l.kind, l.sub, subBytes, p.dense, p.median)
    var k0 = 0
    var k1 = 0
    var last = 0L
    for (q in g) {
        q.at = if (q.sub) at1[k1++] else at0[k0++]
        last = max(last, q.at)
    }
    s.reveal = mvReveal(lay, kind, last)
    val move = s.reveal - last
    val starts = LongArray(g.size) { g[it].at }.also { it.sort() }
    var peak = 0
    var pb = 0
    for (pa in starts.indices) {
        while (pb < starts.size && starts[pb] < starts[pa] + move) pb++
        peak = max(peak, pb - pa)
    }
    val still = kind == MvKind.Small && (s.rows > SMALL_ROWS || !narrow)
    if (kind == MvKind.Small) peak = g.size
    val grouped = still || mv.offIn(p, phrase, 0L) - l.ms < s.reveal + mv.outIn(p, phrase, 0L) || peak > UNITS
    val mb = utf8(main)
    val sb = utf8(sub)
    val nx = Utf8Next(0, 0)
    fun cjkAt(q: MvGlyph): Boolean {
        val t = if (q.sub) sb else mb
        if (q.byte >= t.size) return false
        utf8Next(t, q.byte, nx)
        return cjkCp(nx.cp)
    }
    fun joined(x: MvGlyph, y: MvGlyph): Boolean {
        if (x.run != y.run || x.sub != y.sub || cjkAt(x) || cjkAt(y)) return false
        val t = if (x.sub) sb else mb
        if (kind == MvKind.Small && repeatCp(cpAt(t, y.byte))) return true
        var c = min(min(x.byte, y.byte), t.size)
        val e = min(max(x.byte, y.byte), t.size)
        while (c < e) {
            utf8Next(t, c, nx)
            c = nx.at
            if (blankCp(nx.cp)) return false
        }
        return true
    }
    val unit = IntArray(g.size)
    val ubox = ArrayList<SaverRect>()
    val urow = ArrayList<Int>()
    for (k in g.indices) {
        if (k > 0 && grouped && joined(g[k - 1], g[k])) {
            unit[k] = unit[k - 1]
            ubox[ubox.size - 1] = ubox.last().unite(g[k].box)
            continue
        }
        unit[k] = ubox.size
        ubox += g[k].box
        urow += g[k].run * TWO + if (g[k].sub) 1 else 0
    }
    val cap = if (still) 0 else UNITS
    while (grouped && ubox.size > cap) {
        var best = -1
        var thin = Int.MAX_VALUE
        for (u in 0 until ubox.size - 1) {
            val both = ubox[u].unite(ubox[u + 1])
            val bw = if (vert) both.y1 - both.y0 else both.x1 - both.x0
            if (urow[u] == urow[u + 1] && bw < thin) {
                thin = bw
                best = u
            }
        }
        if (best < 0) break
        ubox[best] = ubox[best].unite(ubox[best + 1])
        ubox.removeAt(best + 1)
        urow.removeAt(best + 1)
        for (i in unit.indices) if (unit[i] > best) unit[i]--
    }
    if (grouped && kind != MvKind.Small) {
        val first = LongArray(ubox.size) { Long.MAX_VALUE }
        for (k in g.indices) first[unit[k]] = min(first[unit[k]], g[k].at)
        var end = 0L
        for (k in g.indices) {
            g[k].at = first[unit[k]]
            end = max(end, g[k].at)
        }
        s.reveal = end + move
    }
    for (k in g.indices) g[k].mid = (ubox[unit[k]].x0 + ubox[unit[k]].x1) / TWO
    s.grouped = grouped
    s.widen = kind == MvKind.Small && s.grow > 0 && !still
    val mate = if (l.pair in 0 until phrase) mv.find(l.pair)?.takeIf { !it.ink.empty } else null
    val map = view ?: IntArray(0)
    var bands = IntArray(0)
    val spotX = ArrayList<Int>()
    val spotY = ArrayList<Int>()
    var opposite = Int.MAX_VALUE
    if (kind == MvKind.Vert && mate != null) {
        spotX += mate.colx - rnd(fxMul(blockX, fxInt(st.px))) - col0
        spotY += mate.top + rnd(fxMul(blockY, fxInt(st.px)))
    } else if (vert) {
        bands = mvBands(map)
        val low = kind == MvKind.Lead && mate != null
        if (mate != null && low) {
            val right = (mate.ink.x0 + mate.ink.x1) / TWO > f.w / TWO
            val (near, rest2) = bands.partition { ((TWO * it + 1) * f.w / (TWO * mvBands) > f.w / TWO) != right }
            bands = (near + rest2).toIntArray()
            opposite = near.size
        }
        for (b in bands) {
            spotX += (TWO * b + 1) * f.w / (TWO * mvBands) - col0
            spotY += if (low) f.h - m - ink.y1 else m - ink.y0
        }
        for (b in 0 until mvBands) {
            if (b in bands) continue
            spotX += (TWO * b + 1) * f.w / (TWO * mvBands) - col0
            spotY += if (low) f.h - m - ink.y1 else m - ink.y0
        }
    } else {
        val busiest = if (view != null) mvBusy(view) else -1
        if (cells.isEmpty() && busiest >= 0) cells += SaverRect(0, busiest * bandH, f.w, (busiest + 1) * bandH)
        val cx = (f.w - ink.x0 - ink.x1) / TWO
        val y0 = rnd(fxMul(lay.y, f.h.toLong() shl BITS)) - (ink.y0 + ink.y1) / TWO
        val lo0 = m - ink.y0
        val hi0 = f.h - m - ink.y1
        val rowsAt = (0 until mvBands).map { (TWO * it + 1) * f.h / (TWO * mvBands) - (ink.y0 + ink.y1) / TWO }
            .sortedBy { abs(mvFit(it, lo0, hi0) - y0) }
        spotX += cx
        spotY += mvFit(y0, lo0, hi0)
        for (y in rowsAt) {
            spotX += cx
            spotY += y
        }
    }
    val over0 = ArrayList<SaverRect>()
    for (i in shown.indices) if (!(kind == MvKind.Vert && shownAt[i] == l.pair && shownAt[i] >= 0)) over0 += shown[i]
    val subj = ArrayList<Int>()
    if (vert && !(kind == MvKind.Vert && mate != null)) {
        for (o in cells) if (o.x0 / bandW !in subj) subj += o.x0 / bandW
        val most = mvBusyOf(map, true, null, null)
        if (subj.isEmpty() && most >= 0) subj += most
    }
    fun off(x0: Int, x1: Int): Boolean {
        val c0 = (x0 * mvBands / f.w).coerceIn(0, mvBands - 1)
        val c1 = ((x1 - 1) * mvBands / f.w).coerceIn(0, mvBands - 1)
        return subj.all { c1 <= it - subjectFar || c0 >= it + subjectFar }
    }
    var text = bare
    for (q in s.mate) text = text.unite(q.box)
    fun apart(x: Int): Boolean = off(text.x0 + x, text.x1 + x)
    fun clean(x: Int, y: Int): Boolean {
        val self = SaverRect(ink.x0 + x, ink.y0 + y, ink.x1 + x, ink.y1 + y)
        return cells.all { self.intersect(it).empty }
    }
    val couple = kind == MvKind.Lead && vert && l.pair >= 0
    fun corner(x: Int, y: Int): Boolean {
        val self = SaverRect(ink.x0 + x, ink.y0 + y, ink.x1 + x, ink.y1 + y)
        val iw = ink.x1 - ink.x0
        val ih = ink.y1 - ink.y0
        val right = self.x0 + self.x1 > f.w
        for (b in bands) {
            val c = (TWO * b + 1) * f.w / (TWO * mvBands)
            if ((c > f.w / TWO) == right) continue
            val px0 = mvFit(c - iw / TWO, m, f.w - m - iw)
            val pal = SaverRect(px0, f.h - m - ih, px0 + iw, f.h - m)
            if (off(pal.x0, pal.x1) && pal.intersect(self).empty) return true
        }
        return false
    }
    fun pick(keep: (Int, Int, Int, Long) -> Boolean): Boolean {
        var least = -1L
        for (k in spotX.indices) {
            val x = mvFit(spotX[k], m - ink.x0, f.w - m - ink.x1)
            val y = mvFit(spotY[k], m - ink.y0, f.h - m - ink.y1)
            var over = 0L
            for (o in over0) {
                val ix = min(ink.x1 + x, o.x1) - max(ink.x0 + x, o.x0)
                val iy = min(ink.y1 + y, o.y1) - max(ink.y0 + y, o.y0)
                if (ix > 0 && iy > 0) over += ix.toLong() * iy
            }
            if (!keep(k, x, y, over)) continue
            if (least < 0 || over < least) {
                least = over
                s.x = x
                s.y = y
            }
            if (least == 0L) break
        }
        return least >= 0
    }
    var placed = s.held || pick { k, x, y, over -> k < opposite && apart(x) && clean(x, y) && (!couple || (if (mate != null) over == 0L else corner(x, y))) }
    if (!placed && couple) {
        placed = if (mate != null) {
            pick { _, x, y, over -> apart(x) && over == 0L && clean(x, y) } || pick { k, x, y, over -> k < opposite && over == 0L && clean(x, y) } ||
                pick { _, x, y, over -> over == 0L && clean(x, y) }
        } else {
            pick { _, x, y, _ -> apart(x) && clean(x, y) }
        }
    }
    fun main1(): Boolean {
        for (k in 0 until min(spotX.size, opposite)) if (apart(mvFit(spotX[k], m - ink.x0, f.w - m - ink.x1))) return true
        return false
    }
    if (!placed && vert && !couple && used + 1 < cols && !main1()) {
        s.clear()
        return mvLay(f, glyphs, p, w, s, phrase, view, shown, shownAt, mv, lag, used + 1)
    }
    placed = placed || pick { _, x, y, _ -> clean(x, y) }
    if (!placed && spotX.isNotEmpty()) {
        fun area(a: SaverRect, b: SaverRect): Long {
            val hit = a.intersect(b)
            return if (hit.empty) 0L else (hit.x1 - hit.x0).toLong() * (hit.y1 - hit.y0)
        }
        var bestRule = NO_RANK
        var bestOn = 0L
        var bestOver = 0L
        for (k in spotX.indices) {
            val x = mvFit(spotX[k], m - ink.x0, f.w - m - ink.x1)
            val y = mvFit(spotY[k], m - ink.y0, f.h - m - ink.y1)
            val self = SaverRect(ink.x0 + x, ink.y0 + y, ink.x1 + x, ink.y1 + y)
            var on = 0L
            var over = 0L
            for (o in faces) on += area(self, o)
            for (o in over0) over += area(self, o)
            val rule = if (k < opposite && (!couple || (if (mate != null) over == 0L else corner(x, y)))) 0 else 1
            if (rule < bestRule || (rule == bestRule && (on < bestOn || (on == bestOn && over < bestOver)))) {
                bestRule = rule
                bestOn = on
                bestOver = over
                s.x = x
                s.y = y
            }
        }
    }
    s.ink = SaverRect(ink.x0 + s.x, ink.y0 + s.y, ink.x1 + s.x, ink.y1 + s.y)
    s.glyphs = SaverRect(bare.x0 + s.x, bare.y0 + s.y, bare.x1 + s.x, bare.y1 + s.y)
    s.colx = s.x + col0
    s.top = s.y
    s.layout = layId
    if (rules.isNotEmpty()) {
        val r = MvRules(p, phrase, s.y + top, mvSectionEnd(p, mvSectionOf(p, l.ms)), g.firstOrNull { it.run == 0 }?.at ?: 0L)
        for (k in 0 until TWO) r.rule[k] = SaverRect(rules[k].x0 + s.x, rules[k].y0 + s.y, rules[k].x1 + s.x, rules[k].y1 + s.y)
        r.from = l.ms + r.at
        vs.rules.removeAll { it.plan !== p || it.phrase == phrase }
        if (vs.rules.size > MV_SLOTS) vs.rules.removeAt(0)
        vs.rules += r
    } else if (kind == MvKind.Small || kind == MvKind.Big) {
        for (r in vs.rules) if (r.plan === p && mv.sameShot(p, r.phrase, phrase)) r.until = min(r.until, l.ms)
    }
    val j = MvAtlas(ArrayList(g), bare)
    j.unit = unit
    j.ubox = ubox
    j.rules = rules
    if (s.widen) {
        val mx = (ink.x0 + ink.x1) / TWO
        var far = 0
        val wg = ArrayList<MvGlyph>(g.size)
        for (q in g) {
            val dx = rnd(fxMul(fxInt(q.mid - mx), s.grow))
            val c = MvGlyph(q.face, q.gid, q.byte, q.px, q.ox + dx, q.oy, SaverRect(q.box.x0 + dx, q.box.y0, q.box.x1 + dx, q.box.y1), q.run, q.sub, q.angle)
            c.at = q.at
            c.mid = q.mid
            c.along = q.along
            c.sx = q.sx
            c.sy = q.sy
            wg += c
            far = max(far, abs(q.mid - mx))
        }
        var wi = wg[0].box
        for (q in wg) wi = wi.unite(q.box)
        val tau = max(1L, lay.widenTime).toDouble()
        val reach = TWO.toDouble() * far * s.grow / ONE
        s.settle = if (reach > 1) ceil(tau * ln(reach)).toLong() else 0L
        s.wide = MvAtlas(wg, wi)
    }
    val r1 = max(1, f.px(blurU))
    for (lv2 in 0 until mvLevels) j.rad[lv2] = lv2 * r1
    j.pad = j.rad[mvLevels - 1] + PAD_MORE
    val wa = s.wide
    if (wa != null) {
        j.rad.copyInto(wa.rad)
        wa.pad = j.pad
    }
    s.job = j
    return true
}

internal val mvBands = (fx(Tok.mvBands) shr BITS).toInt()

internal fun mvBusy(map: IntArray): Int = mvBusyOf(map, false, null, null)

internal fun mvBusyOf(map: IntArray, cols: Boolean, sums: LongArray?, got: BooleanArray?): Int {
    val n = mvBands
    if (map.size != n * n || map.min() == map.max()) return -1
    val sum = LongArray(n)
    for (k in 0 until n) for (o in 0 until n) sum[k] += map[if (cols) o * n + k else k * n + o].toLong()
    var subject = 0
    for (k in 1 until n) if (sum[k] > sum[subject]) subject = k
    val sorted = sum.copyOf().also { it.sort() }
    if (sums != null) sum.copyInto(sums)
    if (got != null) got[0] = true
    return if (sum[subject] < BUSY * sorted[n / TWO]) -1 else subject
}

internal fun mvUnview(ps: MvPose, qx: Double, qy: Double, out: DoubleArray) {
    val one = ONE.toDouble()
    val s = max(VIEW_TINY, ps.scale / one)
    val r = ps.roll / one * PI / HALF_TURN
    val c = cos(r)
    val n = sin(r)
    val vx = (qx - ps.ax / one) / s
    val vy = (qy - ps.ay / one) / s
    out[0] = ps.sx / one + c * vx - n * vy
    out[1] = ps.sy / one + n * vx + c * vy
}

internal fun mvToView(ps: MvPose, px: Double, py: Double, out: DoubleArray) {
    val one = ONE.toDouble()
    val z = ps.scale / one
    val r = ps.roll / one * PI / HALF_TURN
    val c = cos(r)
    val n = sin(r)
    val dx = px - ps.sx / one
    val dy = py - ps.sy / one
    out[0] = ps.ax / one + z * (c * dx + n * dy)
    out[1] = ps.ay / one + z * (c * dy - n * dx)
}

internal fun mvReach(busy: BooleanArray, h: Int, mid: Int, f: MvFrame): Boolean {
    val m = f.px(bottomMargin)
    val bh = f.h / mvBands
    if (h > f.h - TWO * m) return false
    for (b in -1 until mvBands) {
        val c = if (b < 0) mid else (TWO * b + 1) * f.h / (TWO * mvBands)
        val top = (c - h / TWO).coerceIn(m, f.h - m - h)
        var clear = true
        var r = top / bh
        while (clear && r < mvBands && r * bh < top + h) {
            clear = !busy[r]
            r++
        }
        if (clear) return true
    }
    return false
}

internal fun mvView(f: MvFrame, map: IntArray, ps: MvPose, out: IntArray, uv: DoubleArray): IntArray? {
    val n = mvGrid
    val b = mvBands
    val g = f.h
    if (map.size != n * n) return null
    out.fill(0)
    val q = b * PER_BAND
    for (y in 0 until q) for (x in 0 until q) {
        mvUnview(ps, (x + VIEW_MID) * f.w / q, (y + VIEW_MID) * f.h / q, uv)
        val px = uv[0]
        val py = uv[1]
        if (px < 0 || py < 0 || px >= g || py >= g) continue
        out[(y / PER_BAND) * b + x / PER_BAND] += map[(py * n / g).toInt() * n + (px * n / g).toInt()] / CELL_SPLIT
    }
    return out
}
