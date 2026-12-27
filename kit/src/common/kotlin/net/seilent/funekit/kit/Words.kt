package net.seilent.funekit.kit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import net.seilent.funekit.BidiBase
import net.seilent.funekit.CharDir
import net.seilent.funekit.Fonts
import net.seilent.funekit.Kit
import net.seilent.funekit.Role
import net.seilent.funekit.core.CharType
import net.seilent.funekit.core.Host
import net.seilent.funekit.core.charCount
import net.seilent.funekit.core.codeAt
import net.seilent.funekit.core.codeBefore
import net.seilent.funekit.gen.FontCover
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.saver.cjkCp
import net.seilent.funekit.kit.saver.hanCp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

class WordRun(val layout: TextLayoutResult, val x: Float, val dx: Float, val dy: Float, val at: Int)

class WordSeg(val word: Int, val x64: Int)

class Stretch internal constructor(private val from: Float, private val to: Float) {
    fun left(x: Float, box: Rect): Float = box.edge(x + from)

    fun right(x: Float, box: Rect): Float = box.edge(x + to)
}

class Word(
    val text: String,
    val runs: List<WordRun>,
    val width: Float,
    val inkLeft: Float,
    val inkRight: Float,
    val inkTop: Float,
    val inkBottom: Float,
    val joined: List<Stretch> = emptyList(),
    val colored: Boolean = false,
) {
    val inked: Boolean get() = inkRight > inkLeft && inkBottom > inkTop

    companion object {
        val none = Word("", emptyList(), 0f, 0f, 0f, 0f, 0f)
    }
}

private const val HALF = 2f
private const val EDGE_PROBE = "x"
private const val ALM = 0x061C
private const val CGJ = 0x034F
private const val BOM = 0xFEFF
private const val ZWSP = 0x200B
internal const val LRM = 0x200E
internal const val RLM = 0x200F
private const val LRE = 0x202A
private const val RLO = 0x202E
private const val WJ = 0x2060
private const val INVISIBLE_PLUS = 0x2064
private const val LRI = 0x2066
private const val PDI = 0x2069
private const val VS1 = 0xFE00
private const val VS16 = 0xFE0F
private const val VS17 = 0xE0100
private const val VS256 = 0xE01EF
private const val CASELESS = 0x0590
private const val HAN_KEPT = 512
private const val CLEAR = 2
private const val CUT_INSIDE = 2f
private const val PICTOGRAPHS = 0x1F000
private const val PICTOGRAPHS_END = 0x1FBFF
const val BAND = "HO"

fun clearOf(above: Word, below: Word): Int =
    if (above.text.none(::tallLetter) && below.text.none(::tallLetter)) 0 else ceil(above.inkBottom).toInt() + ceil(-below.inkTop).toInt() + CLEAR

class InkLine(val word: Word, val style: TextStyle, val x: Float, val base: Int)

class InkRows(top: Float, bottom: Float) {
    val top = floor(top).toInt()
    val bottom = ceil(bottom).toInt()
}

fun inkRows(w: Word): InkRows = InkRows(w.inkTop, w.inkBottom)

fun inkRows(l: InkLine, left: Int, right: Int, role: Role, fonts: FontFamily.Resolver, density: Density, covers: Covers?, hanMinPx: Float, base: Int = BidiBase.DEFAULT_LTR): InkRows {
    val w = l.word
    if (l.x + w.inkLeft >= left && l.x + w.inkRight <= right) return inkRows(w)
    val g = glyphInks(w.text, role, l.style, fonts, density, covers, hanMinPx, base).filter { l.x + it.right > left && l.x + it.left < right }
    return if (g.isEmpty()) InkRows(0f, 0f) else InkRows(g.minOf { it.top }, g.maxOf { it.bottom })
}

fun TextMeasurer.liftLines(lines: List<InkLine>, left: Int, right: Int, role: Role, fonts: FontFamily.Resolver, density: Density, covers: Covers?, hanMinPx: Float, base: Int = BidiBase.DEFAULT_LTR): List<Int> {
    val at = IntArray(lines.size) { lines[it].base }
    fun seen(l: InkLine) = inkRows(l, left, right, role, fonts, density, covers, hanMinPx, base)
    fun band(l: InkLine) = inkRows(word(BAND, role, l.style, fonts, density, covers, hanMinPx))
    for (i in lines.lastIndex downTo 1) {
        fun need(a: InkRows, b: InkRows) = Tok.markClearPx.roundToInt() - (at[i] + b.top - at[i - 1] - a.bottom)
        val above = lines[i - 1]
        val below = lines[i]
        if (need(inkRows(above.word), inkRows(below.word)) <= 0) continue
        val a = seen(above)
        val b = seen(below)
        val lift = need(a, b)
        if (lift <= 0 || (b.top >= band(below).top && a.bottom <= band(above).bottom)) continue
        for (k in 0 until i) at[k] -= lift
    }
    return at.toList()
}

fun inkGap(above: InkLine, below: InkLine, left: Int, right: Int, enough: Int, role: Role, fonts: FontFamily.Resolver, density: Density, covers: Covers?, hanMinPx: Float, base: Int = BidiBase.DEFAULT_LTR): Int {
    val pitch = below.base - above.base
    if (pitch + inkRows(below.word).top - inkRows(above.word).bottom >= enough) return enough
    fun signs(l: InkLine) = glyphInks(l.word.text, role, l.style, fonts, density, covers, hanMinPx, base)
    val low = signs(below)
    var gap = enough
    for (a in signs(above)) for (b in low) {
        val x0 = max(left, floor(max(above.x + a.left, below.x + b.left)).toInt())
        val x1 = min(right, ceil(min(above.x + a.right, below.x + b.right)).toInt())
        if (x0 < x1) gap = min(gap, pitch + floor(b.top).toInt() - ceil(a.bottom).toInt())
    }
    return gap
}

class InkReach(private val up: Float, private val under: Float) {
    fun up(px: Int): Int = ceil(up * px).toInt()

    fun under(px: Int): Int = ceil(under * px).toInt()

    fun pitch(px: Int): Int = up(px) + under(px) + CLEAR
}

fun inkReach(texts: List<String>, style: TextStyle, fonts: FontFamily.Resolver, density: Density): InkReach? {
    val s = tallSteps(texts)
    if (s.isEmpty()) return null
    val m = Kit.parts.words()
    val f = m.flat(m.face(style.copy(fontWeight = FontWeight.Normal), fonts, density))
    val b = inkOf(m, f, s)
    return InkReach(max(0f, -b.top) / m.size(f), max(0f, b.bottom) / m.size(f))
}

private val shifts = HashMap<List<Any?>, Float>()

private fun inkOf(m: WordMetrics, f: WordFace, s: String): Rect = m.ink(f, s, 0, s.length)

private fun union(a: Rect, b: Rect): Rect {
    if (!(b.left < b.right && b.top < b.bottom)) return a
    if (!(a.left < a.right && a.top < a.bottom)) return b
    return Rect(
        if (a.left > b.left) b.left else a.left,
        if (a.top > b.top) b.top else a.top,
        if (a.right < b.right) b.right else a.right,
        if (a.bottom < b.bottom) b.bottom else a.bottom,
    )
}

private class Lead(val c: String, val before: Int)

private fun inked(m: WordMetrics, p: WordFace, t: String, start: Int, end: Int, backward: Boolean, before: Int): Lead? {
    var i = if (backward) end else start
    var n = before
    while (if (backward) i > start else i < end) {
        val cp = if (backward) t.codeBefore(i) else t.codeAt(i)
        val size = charCount(cp)
        val at = if (backward) i - size else i
        val c = t.substring(at, at + size)
        if (!inkOf(m, p, c).isEmpty) return Lead(c, n)
        if (!bidiIgnorable(cp)) n++
        i = if (backward) at else at + size
    }
    return null
}

private fun leftInked(m: WordMetrics, p: WordFace, t: String, base: Int): Lead? {
    val x = Kit.host.text
    if (base != BidiBase.RTL && !x.needsBidi(t)) return inked(m, p, t, 0, t.length, false, 0)
    val bidi = x.para(t, base)
    val order = x.reorder(ByteArray(bidi.runCount) { bidi.runLevel(it).toByte() })
    var before = 0
    for (i in order) {
        val s = bidi.runStart(i)
        val e = bidi.runLimit(i)
        inked(m, p, t, s, e, (bidi.runLevel(i) and 1) == 1, before)?.let { return it }
        before += tracked(t, s, e)
    }
    return null
}

private val edges = HashMap<Any, Boolean>()

private fun advance(m: WordMetrics, p: WordFace, t: String, start: Int, end: Int, rtl: Boolean): Float = m.advance(p, t, start, end, start, end, rtl, end)

private fun spacedAtEnds(m: WordMetrics, p: WordFace): Boolean = edges.getOrPut(m.key(p)) {
    val probe = m.spaced(p, 1f)
    val flat = m.flat(p)
    abs(m.measure(probe, EDGE_PROBE) - m.measure(flat, EDGE_PROBE)) >= m.size(probe) / HALF
}

private fun shiftOf(m: WordMetrics, p: WordFace, c: String): Float {
    if (m.letterSpacing(p) == 0f) return 0f
    val key = listOf(m.key(p), m.size(p), m.letterSpacing(p), c)
    return shifts.getOrPut(key) { inkOf(m, p, c).left - inkOf(m, m.flat(p), c).left }
}

fun bidiIgnorable(cp: Int): Boolean = cp == ALM || cp == CGJ || cp == BOM || cp in ZWSP..RLM || cp in LRE..RLO ||
    cp in WJ..INVISIBLE_PLUS || cp in LRI..PDI || cp in VS1..VS16 || cp in VS17..VS256

fun bidiPlain(t: String, base: Int): Boolean {
    if (base == BidiBase.RTL) return false
    val x = Kit.host.text
    var i = 0
    while (i < t.length) {
        val cp = t.codeAt(i)
        if (cp >= CGJ) {
            if (bidiIgnorable(cp)) return false
            when (x.direction(cp)) {
                CharDir.RIGHT_TO_LEFT, CharDir.RIGHT_TO_LEFT_ARABIC, CharDir.ARABIC_NUMBER -> return false
            }
        }
        i += charCount(cp)
    }
    return true
}

private fun tracked(t: String, start: Int, end: Int): Int {
    var n = 0
    var i = start
    while (i < end) {
        val cp = t.codeAt(i)
        if (!bidiIgnorable(cp)) n++
        i += charCount(cp)
    }
    return n
}

private fun reportedTracks(m: WordMetrics, p: WordFace, flat: WordFace, track: Float, t: String, rtl: Boolean, start: Int = 0, end: Int = t.length, at: Int = end): Int =
    if (track == 0f) 0 else ((m.advance(p, t, start, end, start, end, rtl, at) - m.advance(flat, t, start, end, start, end, rtl, at)) / track).roundToInt()

private enum class Cjk { None, Han, Noto, Korean, Blank }

private class Piece(val start: Int, val end: Int, val covered: Boolean, val rtl: Boolean, val cjk: Cjk = Cjk.None) {
    val han: Boolean get() = cjk == Cjk.Han
    val kept: Boolean get() = han && !rtl
    val blank: Boolean get() = cjk == Cjk.Blank
}

private fun hanOn(m: WordMetrics, p: WordFace, minPx: Float): Boolean = m.size(p) >= minPx

private fun blankCp(cp: Int): Boolean = when (Host.sys.charType(cp)) {
    CharType.CONTROL, CharType.LINE_SEPARATOR, CharType.PARAGRAPH_SEPARATOR -> true
    else -> false
}

private fun cjkOf(cp: Int, hanOn: Boolean): Cjk = when {
    blankCp(cp) || bidiIgnorable(cp) -> Cjk.Blank
    else -> when (FontCover.face(cp)) {
        FontCover.NOTO -> if (hanOn && hanCp(cp)) Cjk.Han else Cjk.Noto
        FontCover.NANUM -> Cjk.Korean
        else -> Cjk.None
    }
}

private fun cjkIn(t: String): Boolean {
    var i = 0
    while (i < t.length) {
        val cp = t.codeAt(i)
        val f = FontCover.face(cp)
        if (f == FontCover.NOTO || f == FontCover.NANUM || blankCp(cp)) return true
        i += charCount(cp)
    }
    return false
}

private fun caselessLetter(cp: Int): Boolean = cp >= CASELESS && if (charCount(cp) > 1) cjkCp(cp) else cp.toChar().isLetter()

internal fun caselessIn(t: String): Boolean {
    var i = 0
    while (i < t.length) {
        val cp = t.codeAt(i)
        if (caselessLetter(cp)) return true
        i += charCount(cp)
    }
    return false
}

private fun cjkSplit(t: String, pieces: List<Piece>, hanOn: Boolean): List<Piece> = pieces.flatMap { r ->
    val out = ArrayList<Piece>()
    val b = Kit.host.text.clusters(t.substring(r.start, r.end))
    for (q in 0 until b.size - 1) {
        val at = b[q]
        val next = b[q + 1]
        val k = cjkOf(t.codeAt(r.start + at), hanOn)
        val last = out.lastOrNull()
        if (last != null && last.cjk == k && k != Cjk.Han) out[out.lastIndex] = Piece(last.start, r.start + next, r.covered, r.rtl, k)
        else out += Piece(r.start + at, r.start + next, r.covered, r.rtl, k)
    }
    out
}

private fun blankAdvance(t: String, r: Piece, size: Float, track: Float): Float {
    var w = 0f
    var i = r.start
    while (i < r.end) {
        val cp = t.codeAt(i)
        if (!bidiIgnorable(cp) && FontCover.face(cp) != FontCover.NONE) w += FontCover.controlEm(cp) * size + track
        i += charCount(cp)
    }
    return w
}

private fun hanRise(m: WordMetrics, p: WordFace): Float = Tok.fontHanRise * m.size(p)

private fun visual(t: String, runs: List<CoverRun>, base: Int): List<Piece> {
    val x = Kit.host.text
    if (base != BidiBase.RTL && !x.needsBidi(t)) return runs.map { Piece(it.start, it.end, it.covered, false) }
    val bidi = x.para(t, base)
    val pieces = ArrayList<Piece>()
    val levels = ArrayList<Byte>()
    for (r in runs) {
        var i = r.start
        while (i < r.end) {
            val level = bidi.levelAt(i)
            var j = i + 1
            while (j < r.end && bidi.levelAt(j) == level) j++
            pieces += Piece(i, j, r.covered, (level and 1) == 1)
            levels += level.toByte()
            i = j
        }
    }
    return x.reorder(levels.toByteArray()).map { pieces[it] }
}

private fun lackedRuns(t: String, style: TextStyle, covers: Covers?): List<CoverRun>? =
    if (style.fontWeight == FontWeight.Normal) null else covers?.at(style.fontWeight)?.runs(t)?.takeIf { r -> r.any { !it.covered } }

private fun whole(t: String, base: Int): List<Piece> = visual(t, listOf(CoverRun(0, t.length, true)), base)

private data class HanLook(val style: TextStyle, val face: Any, val density: Density, val locales: LocaleList) {
    private val hash = listOf(style, face, density, locales).hashCode()

    override fun hashCode(): Int = hash
}

private class Drawn(val layout: TextLayoutResult, val dx: Float, val ink: Rect?, val colored: Boolean)

private class Han(val adv: Float, val tracks: Int, val lastTracks: Int) {
    var drawn: Drawn? = null
}

private object Hans {
    private var recent = HashMap<Pair<HanLook, String>, Han>()
    private var older = HashMap<Pair<HanLook, String>, Han>()

    init {
        Kit.host.onTrim(::clear)
    }

    fun at(k: Pair<HanLook, String>, make: () -> Han): Han {
        recent[k]?.let { return it }
        val h = older.remove(k) ?: make()
        if (recent.size >= HAN_KEPT) {
            older = recent
            recent = HashMap()
        }
        recent[k] = h
        return h
    }

    private fun clear() {
        recent.clear()
        older.clear()
    }
}

private class Paints(val m: WordMetrics, val paint: WordFace, val regular: WordFace, style: TextStyle, fonts: FontFamily.Resolver, density: Density) {
    val flat = m.flat(paint)
    val flatRegular = if (regular === paint) flat else m.flat(regular)
    val cjk by lazy { m.face(style.copy(fontFamily = Fonts.cjk), fonts, density) }
    val han by lazy { m.scaled(cjk, Tok.fontHanEm) }
    val hangul by lazy { m.face(style.copy(fontFamily = Fonts.hangul), fonts, density) }
    val flatCjk by lazy { m.flat(cjk) }
    val flatHan by lazy { m.flat(han) }
    val flatHangul by lazy { m.flat(hangul) }
    val hanStyle by lazy { style.copy(color = Ink.white, fontFamily = Fonts.cjk, fontSize = style.fontSize * Tok.fontHanEm, textDirection = TextDirection.Ltr) }
    private val look by lazy { HanLook(hanStyle, m.key(han), density, LocaleList.current) }

    fun kept(c: String, track: Float): Han = Hans.at(look to c) {
        val r = Piece(0, c.length, true, false, Cjk.Han)
        val adv = advance(m, flatHan, c, 0, c.length, false)
        Han(adv, runTracks(this, r, c, track, adv, false), runTracks(this, r, c, track, adv, true))
    }

    fun paintFor(r: Piece): WordFace = when (r.cjk) {
        Cjk.Han -> han
        Cjk.Noto -> cjk
        Cjk.Korean -> hangul
        Cjk.None, Cjk.Blank -> if (r.covered) paint else regular
    }

    fun flatFor(r: Piece): WordFace = when (r.cjk) {
        Cjk.Han -> flatHan
        Cjk.Noto -> flatCjk
        Cjk.Korean -> flatHangul
        Cjk.None, Cjk.Blank -> if (r.covered) flat else flatRegular
    }
}

private fun runTracks(ps: Paints, r: Piece, t: String, track: Float, adv: Float, last: Boolean): Int {
    if (track == 0f) return 0
    val p = ps.paintFor(r)
    if (!last) return ((advance(ps.m, p, t, r.start, r.end, r.rtl) - adv) / track).roundToInt()
    fun upTo(at: Int) = reportedTracks(ps.m, p, ps.flatFor(r), track, t, r.rtl, r.start, r.end, at)
    val b = Kit.host.text.clusters(t.substring(r.start, r.end))
    val seen = (0 until b.size - 1).filter { tracked(t, r.start + b[it], r.start + b[it + 1]) > 0 }
    return if (r.rtl) upTo(r.end) - upTo(r.start + b[seen.first() + 1]) else upTo(r.start + b[seen.last()])
}

private fun widthOf(pieces: List<Piece>, t: String, ps: Paints, track: Float, run: Boolean): Float {
    val last = if (run) pieces.lastOrNull { !it.blank && tracked(t, it.start, it.end) > 0 } else null
    return pieces.fold(0f) { w, r ->
        if (r.blank) return@fold w + blankAdvance(t, r, ps.m.size(ps.paint), track)
        val h = if (r.kept) ps.kept(t.substring(r.start, r.end), track) else null
        val adv = h?.adv ?: advance(ps.m, ps.flatFor(r), t, r.start, r.end, r.rtl)
        val tracks = if (h == null) runTracks(ps, r, t, track, adv, r === last) else if (r === last) h.lastTracks else h.tracks
        val full = adv + tracks * track
        if (r.han) w.roundToInt() + adv.roundToInt() + full - adv else w + full
    }
}

private fun shown(t: String, pieces: List<Piece>, ps: Paints, hanMinPx: Float): List<Piece> = if (cjkIn(t)) cjkSplit(t, pieces, hanOn(ps.m, ps.paint, hanMinPx)) else pieces

fun textWidth(role: Role, style: TextStyle, fonts: FontFamily.Resolver, density: Density, covers: Covers?, hanMinPx: Float, base: Int = BidiBase.DEFAULT_LTR, run: Boolean = false): (String) -> Float {
    val m = Kit.parts.words()
    val paint = m.face(style, fonts, density)
    val track = m.letterSpacing(paint) * m.size(paint)
    val cover = if (style.fontWeight == FontWeight.Normal) null else covers?.at(style.fontWeight)
    if (cover == null) {
        val ps = Paints(m, paint, paint, style, fonts, density)
        return { cased(it, role).let { t -> widthOf(shown(t, whole(t, base), ps, hanMinPx), t, ps, track, run || !bidiPlain(t, base)) } }
    }
    val ps = Paints(m, paint, m.face(style.copy(fontWeight = FontWeight.Normal), fonts, density), style, fonts, density)
    return { s ->
        val t = cased(s, role)
        widthOf(shown(t, visual(t, cover.runs(t), base), ps, hanMinPx), t, ps, track, run || !bidiPlain(t, base))
    }
}

private fun TextMeasurer.drawn(m: WordMetrics, p: WordFace, fp: WordFace, part: String, st: TextStyle, adv: Float, track: Float, rtl: Boolean, own: Boolean, base: Int, fonts: FontFamily.Resolver, density: Density): Drawn {
    val room = floor(adv + abs(track)).toInt() + 1
    val layout = measure(part, st, softWrap = false, maxLines = 1, constraints = Constraints.fitPrioritizingWidth(minWidth = room, maxWidth = Constraints.Infinity, minHeight = 0, maxHeight = Constraints.Infinity), density = density, fontFamilyResolver = fonts)
    val marks = if (own) null else rtl
    val lead = leftInked(m, p, part, if (own) base else if (rtl) BidiBase.RTL else BidiBase.LTR)
        ?: return m.picture(p, part, Rect.Zero, marks).let { Drawn(layout, 0f, if (it.isEmpty) null else it, !it.isEmpty) }
    val b = if (own) inkOf(m, p, part) else m.markInk(p, part, rtl, lead.c)
    val dx = if (spacedAtEnds(m, p)) (if (own) inkOf(m, fp, part) else m.markInk(fp, part, rtl, lead.c)).left - b.left + lead.before * track else 0f
    val picture = m.picture(p, part, b, marks, lead.c)
    return Drawn(layout, dx, union(b, picture), !picture.isEmpty)
}

private fun TextMeasurer.han(h: Han, ps: Paints, c: String, track: Float, fonts: FontFamily.Resolver, density: Density): Drawn =
    h.drawn ?: drawn(ps.m, ps.han, ps.flatHan, c, ps.hanStyle, h.adv, track, false, false, BidiBase.LTR, fonts, density).also { h.drawn = it }

fun TextMeasurer.readyHan(text: String, from: Int, style: TextStyle, fonts: FontFamily.Resolver, density: Density, hanMinPx: Float, until: Long): Int {
    val m = Kit.parts.words()
    val paint = m.face(style, fonts, density)
    if (!hanOn(m, paint, hanMinPx)) return text.length
    val ps = Paints(m, paint, paint, style, fonts, density)
    val track = m.letterSpacing(paint) * m.size(paint)
    var i = from
    while (i < text.length && Kit.host.elapsedNs() < until) {
        val cp = text.codeAt(i)
        val next = i + charCount(cp)
        if (cjkOf(cp, true) == Cjk.Han) text.substring(i, next).let { han(ps.kept(it, track), ps, it, track, fonts, density) }
        i = next
    }
    return i
}

fun TextMeasurer.word(
    text: String,
    role: Role,
    style: TextStyle,
    fonts: FontFamily.Resolver,
    density: Density,
    covers: Covers?,
    hanMinPx: Float,
    base: Int = BidiBase.DEFAULT_LTR,
    run: Boolean = false,
): Word {
    val t = cased(text, role)
    if (t.isEmpty()) return Word.none
    val lacked = lackedRuns(t, style, covers)
    val fixed = base == BidiBase.LTR || base == BidiBase.RTL
    val m = Kit.parts.words()
    val paint = m.face(style, fonts, density)
    val track = m.letterSpacing(paint) * m.size(paint)
    val regularStyle = style.copy(fontWeight = FontWeight.Normal)
    val ps = Paints(m, paint, if (lacked == null) paint else m.face(regularStyle, fonts, density), style, fonts, density)
    val split = cjkIn(t)
    val levels = if (lacked == null) shown(t, whole(t, base), ps, hanMinPx) else emptyList()
    val one = lacked == null && !split
    val pieces = when {
        lacked != null -> shown(t, visual(t, lacked, base), ps, hanMinPx)
        split -> levels
        else -> listOf(Piece(0, t.length, true, base == BidiBase.RTL))
    }
    val rise = hanRise(m, paint)
    val out = ArrayList<WordRun>(pieces.size)
    var pen = 0f
    var ink: Rect? = null
    var colored = false
    for ((i, r) in pieces.withIndex()) {
        if (r.blank) {
            pen += blankAdvance(t, r, m.size(paint), track)
            continue
        }
        if (r.han) pen = pen.roundToInt().toFloat()
        val p = ps.paintFor(r)
        val part = t.substring(r.start, r.end)
        val dy = if (r.han) -rise else 0f
        val fp = ps.flatFor(r)
        val h = if (r.kept) ps.kept(part, track) else null
        val adv = h?.adv ?: if (one) levels.fold(0f) { w, q -> w + advance(m, fp, t, q.start, q.end, q.rtl) } else advance(m, fp, part, 0, part.length, r.rtl)
        val d = if (h != null) {
            han(h, ps, part, track, fonts, density)
        } else {
            val own = one && !fixed
            val face = when (r.cjk) {
                Cjk.Han -> ps.hanStyle
                Cjk.Noto -> style.copy(fontFamily = Fonts.cjk)
                Cjk.Korean -> style.copy(fontFamily = Fonts.hangul)
                Cjk.None, Cjk.Blank -> if (r.covered) style else regularStyle
            }
            val st = if (own) face.copy(textDirection = TextDirection.ContentOrLtr) else face.copy(textDirection = if (r.rtl) TextDirection.Rtl else TextDirection.Ltr)
            drawn(m, p, fp, part, st, adv, track, r.rtl, own, base, fonts, density)
        }
        d.ink?.let { b ->
            val at = Rect(pen + b.left + d.dx, b.top + dy, pen + b.right + d.dx, b.bottom + dy)
            ink = ink?.let { union(it, at) } ?: at
        }
        if (d.colored) colored = true
        out += WordRun(d.layout, pen, d.dx - d.layout.getLineLeft(0), dy, r.start)
        if (i < pieces.lastIndex) pen += (if (r.han) adv.roundToInt().toFloat() else adv) + (h?.tracks ?: reportedTracks(m, p, fp, track, part, r.rtl)) * track
    }
    val width = widthOf(if (lacked == null) levels else pieces, t, ps, track, run || !bidiPlain(t, base))
    val joined = joinedIn(t, out)
    val b = ink ?: return Word(t, out, width, 0f, width, 0f, 0f, joined)
    return Word(t, out, width, b.left, b.right, b.top, b.bottom, joined, colored)
}

private inline fun eachSign(runs: List<WordRun>, to: (r: WordRun, start: Int, end: Int, left: Float, right: Float) -> Unit) {
    for (r in runs) {
        val b = Kit.host.text.clusters(r.layout.layoutInput.text.text)
        for (k in 0 until b.size - 1) {
            var left = Float.POSITIVE_INFINITY
            var right = Float.NEGATIVE_INFINITY
            for (i in b[k] until b[k + 1]) {
                val g = r.layout.getBoundingBox(i)
                left = min(left, g.left)
                right = max(right, g.right)
            }
            if (right > left) to(r, b[k], b[k + 1], left, right)
        }
    }
}

private fun wordAt(starts: IntArray, at: Int): Int = starts.indices.maxBy { if (starts[it] <= at) starts[it] else -1 - starts[it] }

fun wordSegs(row: Word, from: Int, starts: IntArray): List<WordSeg> {
    val all = ArrayList<WordSeg>()
    eachSign(row.runs) { r, start, _, left, _ -> all += WordSeg(wordAt(starts, from + r.at + start), pen64(r.x + r.dx + left)) }
    all.sortBy { it.x64 }
    return all.filterIndexed { i, s -> i == 0 || all[i - 1].word != s.word }
}

private enum class SignKind { Joined, Plain, Space, Other }

private class Sign(val left: Float, val right: Float, val kind: SignKind) {
    val inside: Float get() = min(CUT_INSIDE, (right - left) / HALF)
}

private val WHOLE = listOf(Stretch(Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY))

private fun plainIn(t: String): Boolean {
    var i = 0
    while (i < t.length) {
        val cp = t.codeAt(i)
        val letter = if (charCount(cp) > 1) cp !in PICTOGRAPHS..PICTOGRAPHS_END else t[i].isLetter()
        if (letter && !joinedLetter(t[i])) return true
        i += charCount(cp)
    }
    return false
}

private fun kindOf(t: String): SignKind = when {
    hasCrossingLetters(t) -> SignKind.Joined
    plainIn(t) -> SignKind.Plain
    t.isBlank() -> SignKind.Space
    else -> SignKind.Other
}

private fun cutBetween(signs: List<Sign>, a: Int, b: Int): Float {
    val after = signs[a].kind == SignKind.Joined
    for (i in if (after) a + 1 until b else b - 1 downTo a + 1) {
        val s = signs[i]
        if (s.kind == SignKind.Space) return (s.left + s.right) / HALF
    }
    return if (after) signs[a].right - signs[a].inside else signs[b].left + signs[b].inside
}

private fun joinedIn(t: String, runs: List<WordRun>): List<Stretch> {
    if (runs.isEmpty() || !hasCrossingLetters(t)) return emptyList()
    if (!plainIn(t)) return WHOLE
    val signs = ArrayList<Sign>()
    eachSign(runs) { r, start, end, left, right ->
        signs += Sign(r.x + r.dx + left, r.x + r.dx + right, kindOf(r.layout.layoutInput.text.text.substring(start, end)))
    }
    signs.sortBy { it.left }
    val out = ArrayList<Stretch>()
    var from = Float.NEGATIVE_INFINITY
    var last = -1
    for ((i, s) in signs.withIndex()) {
        if (s.kind != SignKind.Joined && s.kind != SignKind.Plain) continue
        if (last >= 0 && signs[last].kind != s.kind) {
            val at = cutBetween(signs, last, i)
            if (s.kind == SignKind.Joined) from = at else out += Stretch(from, at)
        }
        last = i
    }
    if (last >= 0 && signs[last].kind == SignKind.Joined) out += Stretch(from, Float.POSITIVE_INFINITY)
    return out
}

fun glyphInks(text: String, role: Role, style: TextStyle, fonts: FontFamily.Resolver, density: Density, covers: Covers?, hanMinPx: Float, base: Int = BidiBase.DEFAULT_LTR): List<Rect> {
    val t = cased(text, role)
    val lacked = lackedRuns(t, style, covers)
    val m = Kit.parts.words()
    val paint = m.face(style, fonts, density)
    val track = m.letterSpacing(paint) * m.size(paint)
    val ps = Paints(m, paint, if (lacked == null) paint else m.face(style.copy(fontWeight = FontWeight.Normal), fonts, density), style, fonts, density)
    val pieces = shown(t, if (lacked == null) whole(t, base) else visual(t, lacked, base), ps, hanMinPx)
    val rise = hanRise(m, paint)
    val out = ArrayList<Rect>()
    var pen = 0f
    for ((i, r) in pieces.withIndex()) {
        if (r.blank) {
            pen += blankAdvance(t, r, m.size(paint), track)
            continue
        }
        if (r.han) pen = pen.roundToInt().toFloat()
        val p = ps.paintFor(r)
        val part = t.substring(r.start, r.end)
        val n = part.length
        val full = m.advance(p, part, 0, n, 0, n, r.rtl, n)
        val dy = if (r.han) -rise else 0f
        val b = Kit.host.text.clusters(part)
        for (k in 0 until b.size - 1) {
            val at = b[k]
            val next = b[k + 1]
            val c = part.substring(at, next)
            val picture = m.picture(ps.flatFor(r), c, Rect.Zero)
            val g = if (picture.isEmpty) inkOf(m, p, c) else picture
            if (!g.isEmpty) {
                val x = pen - (if (picture.isEmpty) shiftOf(m, p, c) else 0f) + if (r.rtl) full - m.advance(p, part, 0, n, 0, n, true, next) else m.advance(p, part, 0, n, 0, n, false, at)
                out += Rect(x + g.left, g.top + dy, x + g.right, g.bottom + dy)
            }
        }
        if (i < pieces.lastIndex) {
            val fp = ps.flatFor(r)
            val adv = advance(m, fp, part, 0, n, r.rtl)
            pen += (if (r.han) adv.roundToInt().toFloat() else adv) + reportedTracks(m, p, fp, track, part, r.rtl) * track
        }
    }
    return out
}

fun Word.box(x: Float, baseline: Float): Rect {
    var left = if (inked) x + inkLeft else Float.POSITIVE_INFINITY
    var top = if (inked) baseline + inkTop else Float.POSITIVE_INFINITY
    var right = if (inked) x + inkRight else Float.NEGATIVE_INFINITY
    var bottom = if (inked) baseline + inkBottom else Float.NEGATIVE_INFINITY
    for (r in runs) {
        val lx = x + r.x + r.dx
        val ly = baseline - r.layout.firstBaseline + r.dy
        left = min(left, lx)
        top = min(top, ly)
        right = max(right, lx + r.layout.size.width)
        bottom = max(bottom, ly + r.layout.size.height)
    }
    return Rect(floor(left - 1f), floor(top - 1f), ceil(right + 1f), ceil(bottom + 1f))
}

private val fading by lazy { Paint() }

private fun Rect.edge(x: Float): Float = round(x.coerceIn(left, right))

private inline fun DrawScope.between(from: Float, to: Float, box: Rect, block: DrawScope.() -> Unit) {
    if (to > from) clipRect(from, box.top - box.height, to, box.bottom + box.height) { block() }
}

private fun DrawScope.once(w: Word, x: Float, baseline: Float, color: Color, alpha: Float, box: Rect) {
    fading.alpha = alpha
    drawContext.canvas.saveLayer(box, fading)
    letters(w, x, baseline, color, 1f)
    drawContext.canvas.restore()
}

fun DrawScope.word(w: Word, x: Float, baseline: Float, color: Color, alpha: Float) {
    if (w.joined.isEmpty()) return letters(w, x, baseline, color, alpha)
    val a = color.alpha * alpha
    if (a <= 0f || a >= 1f) return letters(w, x, baseline, color, alpha)
    val box = w.box(x, baseline)
    var at = box.left
    for (s in w.joined) {
        val from = s.left(x, box)
        val to = s.right(x, box)
        between(at, from, box) { letters(w, x, baseline, color, alpha) }
        between(from, to, box) { once(w, x, baseline, color.copy(alpha = 1f), a, box) }
        at = to
    }
    between(at, box.right, box) { letters(w, x, baseline, color, alpha) }
}

internal fun DrawScope.title(w: Word, x: Float, baseline: Float, color: Color, alpha: Float) {
    if (!w.colored) return word(w, x, baseline, color, alpha)
    val a = color.alpha * alpha
    if (a <= 0f || a >= 1f) return letters(w, x, baseline, color, alpha)
    once(w, x, baseline, color.copy(alpha = 1f), a, w.box(x, baseline))
}

private fun DrawScope.letters(w: Word, x: Float, baseline: Float, color: Color, alpha: Float) {
    for (r in w.runs) drawText(r.layout, color, Offset(x + r.x + r.dx, baseline - r.layout.firstBaseline + r.dy), alpha)
}
