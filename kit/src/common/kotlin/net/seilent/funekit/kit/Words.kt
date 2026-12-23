package net.seilent.funekit.kit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import net.seilent.funekit.core.Script
import net.seilent.funekit.core.charCount
import net.seilent.funekit.core.codeAt
import net.seilent.funekit.core.codeBefore
import net.seilent.funekit.gen.FontCover
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.saver.hanCp
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

class WordRun(val layout: TextLayoutResult, val x: Float, val dx: Float, val dy: Float = 0f)

class Word(
    val text: String,
    val runs: List<WordRun>,
    val width: Float,
    val inkLeft: Float,
    val inkRight: Float,
    val inkTop: Float,
    val inkBottom: Float,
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
private const val ARABIC = 0x0600
private const val ARABIC_END = 0x06FF
private const val ARABIC_SUPPLEMENT = 0x0750
private const val ARABIC_SUPPLEMENT_END = 0x077F
private const val ARABIC_EXTENDED = 0x0870
private const val ARABIC_EXTENDED_END = 0x08FF
private const val ARABIC_FORMS_A = 0xFB50
private const val ARABIC_FORMS_A_END = 0xFDFF
private const val ARABIC_FORMS_B = 0xFE70
private const val ARABIC_FORMS_B_END = 0xFEFF
private const val ARABIC_EXTENDED_C = 0x10EFD
private const val ARABIC_EXTENDED_C_END = 0x10EFF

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

private fun joinedArabic(cp: Int): Boolean = cp in ARABIC..ARABIC_END || cp in ARABIC_SUPPLEMENT..ARABIC_SUPPLEMENT_END ||
    cp in ARABIC_EXTENDED..ARABIC_EXTENDED_END || cp in ARABIC_FORMS_A..ARABIC_FORMS_A_END || cp in ARABIC_FORMS_B..ARABIC_FORMS_B_END ||
    cp in ARABIC_EXTENDED_C..ARABIC_EXTENDED_C_END

private fun scriptOf(ps: Paints, t: String, start: Int, end: Int): Int? {
    var i = start
    while (i < end) {
        val cp = t.codeAt(i)
        if (joinedArabic(cp)) return ps.arabic
        val s = Host.sys.script(cp)
        if (s != ps.inherited) return s
        i += charCount(cp)
    }
    return null
}

private class ScriptRun(val start: Int, val end: Int, val script: Int?)

private fun scriptRuns(ps: Paints, t: String, start: Int, end: Int): List<ScriptRun> {
    val b = Kit.host.text.clusters(t.substring(start, end))
    val out = ArrayList<ScriptRun>()
    var from = start
    var script: Int? = null
    for (k in 0 until b.size - 1) {
        val at = b[k]
        val next = b[k + 1]
        val s = scriptOf(ps, t, start + at, start + next)
        if (s != null) {
            if (script != null && s != script) {
                out += ScriptRun(from, start + at, script)
                from = start + at
            }
            script = s
        }
    }
    out += ScriptRun(from, end, script)
    return out
}

private val spacedScripts = HashMap<Pair<Any, Int?>, Boolean>()

private fun spacedRuns(ps: Paints, p: WordFace, flat: WordFace, track: Float, t: String, start: Int, end: Int, rtl: Boolean): List<ScriptRun> {
    if (track == 0f) return emptyList()
    val m = ps.m
    return scriptRuns(ps, t, start, end).filter { r ->
        tracked(t, r.start, r.end) > 0 && r.script != ps.arabic && spacedScripts.getOrPut(Pair(m.key(p), r.script)) {
            abs(advance(m, p, t, r.start, r.end, rtl) - advance(m, flat, t, r.start, r.end, rtl)) >= abs(track) / HALF
        }
    }
}

private fun reportedTracks(m: WordMetrics, p: WordFace, flat: WordFace, track: Float, t: String, rtl: Boolean, start: Int = 0, end: Int = t.length, at: Int = end): Int =
    if (track == 0f) 0 else ((m.advance(p, t, start, end, start, end, rtl, at) - m.advance(flat, t, start, end, start, end, rtl, at)) / track).roundToInt()

private fun width64Of(ps: Paints, p: WordFace, flat: WordFace, track: Float, t: String, start: Int, end: Int, rtl: Boolean): Float =
    advance(ps.m, flat, t, start, end, rtl) + spacedRuns(ps, p, flat, track, t, start, end, rtl).sumOf { tracked(t, it.start, it.end) } * track

private enum class Cjk { None, Han, Noto, Korean, Blank }

private class Piece(val start: Int, val end: Int, val covered: Boolean, val rtl: Boolean, val cjk: Cjk = Cjk.None) {
    val han: Boolean get() = cjk == Cjk.Han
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

private fun whole(t: String, base: Int): List<Piece> = visual(t, listOf(CoverRun(0, t.length, true)), base)

private class Paints(val m: WordMetrics, val paint: WordFace, val regular: WordFace, style: TextStyle, fonts: FontFamily.Resolver, density: Density) {
    val arabic = Host.sys.scriptId(Script.ARABIC)
    val inherited = Host.sys.scriptId(Script.INHERITED)
    val flat = m.flat(paint)
    val flatRegular = if (regular === paint) flat else m.flat(regular)
    val cjk by lazy { m.face(style.copy(fontFamily = Fonts.cjk), fonts, density) }
    val han by lazy { m.scaled(cjk, Tok.fontHanEm) }
    val hangul by lazy { m.face(style.copy(fontFamily = Fonts.hangul), fonts, density) }
    val flatCjk by lazy { m.flat(cjk) }
    val flatHan by lazy { m.flat(han) }
    val flatHangul by lazy { m.flat(hangul) }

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

private fun runTracks(ps: Paints, r: Piece, t: String, track: Float, last: Boolean): Int {
    if (track == 0f) return 0
    fun upTo(at: Int) = reportedTracks(ps.m, ps.paintFor(r), ps.flatFor(r), track, t, r.rtl, r.start, r.end, at)
    if (!last) return upTo(r.end)
    val b = Kit.host.text.clusters(t.substring(r.start, r.end))
    val seen = (0 until b.size - 1).filter { tracked(t, r.start + b[it], r.start + b[it + 1]) > 0 }
    return if (r.rtl) upTo(r.end) - upTo(r.start + b[seen.first() + 1]) else upTo(r.start + b[seen.last()])
}

private fun widthOf(pieces: List<Piece>, t: String, ps: Paints, track: Float, run: Boolean): Float {
    val last = if (run) pieces.lastOrNull { !it.blank && tracked(t, it.start, it.end) > 0 } else null
    return pieces.fold(0f) { w, r ->
        if (r.blank) return@fold w + blankAdvance(t, r, ps.m.size(ps.paint), track)
        val flat = ps.flatFor(r)
        val full = if (run) {
            advance(ps.m, flat, t, r.start, r.end, r.rtl) + runTracks(ps, r, t, track, r === last) * track
        } else {
            width64Of(ps, ps.paintFor(r), flat, track, t, r.start, r.end, r.rtl)
        }
        if (!r.han) return@fold w + full
        val adv = advance(ps.m, flat, t, r.start, r.end, r.rtl)
        w.roundToInt() + adv.roundToInt() + full - adv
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
    val lacked = if (style.fontWeight == FontWeight.Normal) null else covers?.at(style.fontWeight)?.runs(t)?.takeIf { r -> r.any { !it.covered } }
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
    for ((i, r) in pieces.withIndex()) {
        if (r.blank) {
            pen += blankAdvance(t, r, m.size(paint), track)
            continue
        }
        if (r.han) pen = pen.roundToInt().toFloat()
        val p = ps.paintFor(r)
        val part = t.substring(r.start, r.end)
        val face = when (r.cjk) {
            Cjk.Han -> style.copy(fontFamily = Fonts.cjk, fontSize = style.fontSize * Tok.fontHanEm)
            Cjk.Noto -> style.copy(fontFamily = Fonts.cjk)
            Cjk.Korean -> style.copy(fontFamily = Fonts.hangul)
            Cjk.None, Cjk.Blank -> if (r.covered) style else regularStyle
        }
        val dy = if (r.han) -rise else 0f
        val own = one && !fixed
        val st = if (own) face.copy(textDirection = TextDirection.ContentOrLtr) else face.copy(textDirection = if (r.rtl) TextDirection.Rtl else TextDirection.Ltr)
        val fp = ps.flatFor(r)
        val adv = if (one) levels.fold(0f) { w, q -> w + advance(m, fp, t, q.start, q.end, q.rtl) } else advance(m, fp, part, 0, part.length, r.rtl)
        val room = floor(adv + abs(track)).toInt() + 1
        val layout = measure(part, st, softWrap = false, maxLines = 1, constraints = Constraints.fitPrioritizingWidth(minWidth = room, maxWidth = Constraints.Infinity, minHeight = 0, maxHeight = Constraints.Infinity), density = density, fontFamilyResolver = fonts)
        val lead = leftInked(m, p, part, if (own) base else if (r.rtl) BidiBase.RTL else BidiBase.LTR)
        var dx = 0f
        if (lead != null) {
            val b = if (own) inkOf(m, p, part) else m.markInk(p, part, r.rtl, lead.c)
            if (spacedAtEnds(m, p)) dx = (if (own) inkOf(m, fp, part) else m.markInk(fp, part, r.rtl, lead.c)).left - b.left + lead.before * track
            val at = Rect(pen + b.left + dx, b.top + dy, pen + b.right + dx, b.bottom + dy)
            ink = ink?.let { union(it, at) } ?: at
        }
        out += WordRun(layout, pen, dx - layout.getLineLeft(0), dy)
        if (i < pieces.lastIndex) pen += (if (r.han) adv.roundToInt().toFloat() else adv) + reportedTracks(m, p, fp, track, part, r.rtl) * track
    }
    val width = widthOf(if (lacked == null) levels else pieces, t, ps, track, run || !bidiPlain(t, base))
    val b = ink ?: return Word(t, out, width, 0f, width, 0f, 0f)
    return Word(t, out, width, b.left, b.right, b.top, b.bottom)
}

fun glyphInks(text: String, role: Role, style: TextStyle, fonts: FontFamily.Resolver, density: Density, hanMinPx: Float): List<Rect> {
    val t = cased(text, role)
    val m = Kit.parts.words()
    val paint = m.face(style, fonts, density)
    val track = m.letterSpacing(paint) * m.size(paint)
    val ps = Paints(m, paint, paint, style, fonts, density)
    val pieces = shown(t, whole(t, BidiBase.DEFAULT_LTR), ps, hanMinPx)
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
            val g = inkOf(m, p, c)
            if (!g.isEmpty) {
                val x = pen - shiftOf(m, p, c) + if (r.rtl) full - m.advance(p, part, 0, n, 0, n, true, next) else m.advance(p, part, 0, n, 0, n, false, at)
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

fun DrawScope.word(w: Word, x: Float, baseline: Float, color: Color, alpha: Float) {
    for (r in w.runs) drawText(r.layout, color, Offset(x + r.x + r.dx, baseline - r.layout.firstBaseline + r.dy), alpha)
}
