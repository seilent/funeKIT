package net.seilent.funekit.screens.music.nowplaying

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import net.seilent.funekit.BidiBase
import net.seilent.funekit.CharDir
import net.seilent.funekit.Kit
import net.seilent.funekit.Para
import net.seilent.funekit.Role
import net.seilent.funekit.core.Lrc
import net.seilent.funekit.core.charCount
import net.seilent.funekit.core.codeAt
import net.seilent.funekit.fx
import net.seilent.funekit.fxOfPx
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Covers
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.ThumbRect
import net.seilent.funekit.kit.Word
import net.seilent.funekit.kit.WordSeg
import net.seilent.funekit.kit.bidiPlain
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.pen64
import net.seilent.funekit.kit.penPx
import net.seilent.funekit.kit.pxAt
import net.seilent.funekit.kit.pxSize
import net.seilent.funekit.kit.readyHan
import net.seilent.funekit.kit.rememberLights
import net.seilent.funekit.kit.roleStyle
import net.seilent.funekit.kit.textWidth
import net.seilent.funekit.kit.thumb
import net.seilent.funekit.kit.thumbOf
import net.seilent.funekit.kit.touch.AimRunner
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.Kind
import net.seilent.funekit.kit.touch.ListTouch
import net.seilent.funekit.kit.touch.RowSpec
import net.seilent.funekit.kit.touch.listTarget
import net.seilent.funekit.kit.touch.rememberCoast
import net.seilent.funekit.kit.word
import net.seilent.funekit.kit.wordSegs
import net.seilent.funekit.kit.wrapRanges
import net.seilent.funekit.px
import net.seilent.funekit.px64
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val PEN = 64f
private const val A256 = 256f
private const val WRAP_NS = 5000000L
private const val ROW_TURNS = 1
private const val ROLE_ROWS = 2

private fun lyricWords(s: String): String {
    var t = s
    while (true) {
        t = t.trimStart(' ', '\t')
        if (t.isEmpty()) return t
        val e = if (t[0] == '[') t.indexOf(']') else -1
        if (e < 0) return t
        t = t.substring(e + 1)
    }
}

private fun strong(s: String): Int? {
    val t = lyricWords(s)
    val x = Kit.host.text
    var i = 0
    var iso = 0
    while (i < t.length) {
        val c = t.codeAt(i)
        i += charCount(c)
        when (x.direction(c)) {
            CharDir.POP_DIRECTIONAL_ISOLATE -> if (iso > 0) iso--
            CharDir.LEFT_TO_RIGHT_ISOLATE, CharDir.RIGHT_TO_LEFT_ISOLATE,
            CharDir.FIRST_STRONG_ISOLATE -> iso++
            CharDir.LEFT_TO_RIGHT -> if (iso == 0) return BidiBase.LTR
            CharDir.RIGHT_TO_LEFT, CharDir.RIGHT_TO_LEFT_ARABIC -> if (iso == 0) return BidiBase.RTL
        }
    }
    return null
}

fun lyricDir(texts: List<String>): Int = texts.firstNotNullOfOrNull(::strong) ?: BidiBase.LTR

fun lyricLineDir(line: String, dir: Int): Int = strong(line) ?: dir

internal class PlainMark(val line: Int, val at: Int)

internal class PlainRows(val texts: List<String>) {
    val rows = ArrayList<Word?>()
    val marks = ArrayList<PlainMark>()
    var at = 0
}

private class MadeFor(var track: Long? = null)

internal class LyricLine(val rows: List<Word>, val segs: List<List<WordSeg>> = emptyList()) {
    val drawn: IntArray = segs.flatMap { r -> r.map { it.word } }.distinct().sorted().toIntArray()
}

private fun turns(p: Para, from: Int, to: Int): Int = (from + 1 until to).count { p.levelAt(it) != p.levelAt(it - 1) }

class LyricsInk(
    val t: LyricTable,
    private val g: NpLayout,
    private val measurer: TextMeasurer,
    private val fonts: FontFamily.Resolver,
    private val density: Density,
    private val covers: Covers?,
    val lines: List<String>?,
    internal val timed: List<Lrc.Line>,
    private val title: String,
    val next: String,
    private val plainTexts: List<String>,
    last: LyricsInk? = null,
    internal val gen: Int = 0,
) : LyricInk {
    val dir: Int = lyricDir(if (lines.isNullOrEmpty()) plainTexts else lines)
    val rtl: Boolean get() = dir == BidiBase.RTL
    private val width64 = pen64(g.s.canvasW - Tok.edge - g.lyricX, g.p)
    private val cache = HashMap<Pair<Int, LyricKind>, LyricLine>()
    private val bigRows = ((t.bottom - t.top) / t.cp).toInt()
    internal val held: PlainRows = last?.held?.takeIf { it.texts === plainTexts } ?: PlainRows(plainTexts)
    internal val plainWhole: Boolean get() = held.at == plainTexts.size
    private var readyAt = 0
    private var item: Pair<Int, LyricKind>? = null
    private var kept: LyricView.Column? = null
    private var keptRows: List<LyricRowDraw> = emptyList()
    private var spansLine = LYRIC_NONE
    private var spans: List<WordSpan> = emptyList()

    init {
        if (last != null && last.t === t && last.lines == lines) last.cache.filterTo(cache) { same(last, it.key.first) }
    }

    private fun same(last: LyricsInk, line: Int): Boolean =
        if (line < 0) last.title == title && last.next == next else places(last.timed[line]) == places(timed[line])

    private fun places(l: Lrc.Line) = l.words.map { it.byte } to l.roles.map { r -> Triple(r.kind, r.text, r.words.map { it.byte }) }

    private fun voice(line: Int, kind: LyricKind): Lrc.Role? = timed[line].roles.firstOrNull { it.kind == kind.role }

    private fun text(line: Int, kind: LyricKind): String = if (kind.role == null) lines.orEmpty()[line] else voice(line, kind)?.text.orEmpty()

    internal fun stamps(line: Int, kind: LyricKind): List<Lrc.Word> = if (kind.role == null) timed[line].words else voice(line, kind)?.words.orEmpty()

    private fun ready(s: String, role: Role, end: Long): Boolean {
        readyAt = measurer.readyHan(s, readyAt, roleStyle(role, g.s, density, Ink.white, ppu = g.p), fonts, density, g.s.board.fontHanMinPx, end)
        return readyAt >= s.length
    }

    private fun wrapNext() {
        readyAt = 0
        val line = held.at++
        val s = plainTexts[line]
        fun mark(at: Int) {
            held.marks += PlainMark(line, at)
        }
        if (s.isEmpty()) {
            mark(0)
            held.rows.add(null)
        } else {
            held.rows.addAll(wrap(s, t.plain, lyricLineDir(s, dir), from = ::mark))
        }
    }

    internal fun plainOf(texts: List<String>?): Boolean = plainTexts === texts

    internal fun plainHas(spec: RowSpec, to: Int): Boolean = plainWhole || spec.topOf(held.rows.size) >= to

    internal fun plain(spec: RowSpec, to: Int): List<Word?> {
        while (!plainHas(spec, to)) wrapNext()
        return held.rows
    }

    internal fun plainRow(m: PlainMark): Int {
        while (held.at <= m.line) wrapNext()
        return held.marks.indexOfLast { it.line < m.line || it.line == m.line && it.at <= m.at }
    }

    internal fun wrapSome() {
        val end = Kit.host.elapsedNs() + WRAP_NS
        while (!plainWhole && Kit.host.elapsedNs() < end) if (ready(plainTexts[held.at], t.plain, end)) wrapNext()
    }

    private fun wrap(text: String, role: Role, base: Int, maxRows: Int = Int.MAX_VALUE, sung: Boolean = false, from: (Int) -> Unit = {}): List<Word> {
        if (text.isEmpty()) return emptyList()
        val style = roleStyle(role, g.s, density, Ink.white, ppu = g.p)
        val run = !bidiPlain(text, base)
        val tw = textWidth(role, style, fonts, density, covers, g.s.board.fontHanMinPx, base, run)
        val para = if (sung && run) Kit.host.text.para(text, base) else null
        val rows = wrapRanges(text, width64, maxRows) { b, e ->
            if (e <= b) 0 else if (para != null && text.indexOf(' ', b) in b until e && turns(para, b, e) > ROW_TURNS) width64 + 1 else pen64(tw(text.substring(b, e)))
        }
        rows.forEach { from(it.first) }
        return rows.map { (b, e) -> measurer.word(text.substring(b, e), role, style, fonts, density, covers, g.s.board.fontHanMinPx, base, run) }
    }

    internal fun laid(line: Int, kind: LyricKind): LyricLine = cache.getOrPut(line to kind) {
        val big = kind == LyricKind.Big
        val maxRows = if (kind.role != null) ROLE_ROWS else if (big) bigRows else Int.MAX_VALUE
        if (line >= 0 && lines != null) {
            val s = text(line, kind)
            val words = stamps(line, kind)
            val base = lyricLineDir(s, dir)
            if (!kind.sings || words.isEmpty()) {
                LyricLine(wrap(s, t.role(kind), base, maxRows, words.isNotEmpty()))
            } else {
                val from = ArrayList<Int>()
                val rows = wrap(s, t.role(kind), base, maxRows, true) { from += it }
                val starts = wordStarts(s, words)
                LyricLine(rows, rows.mapIndexed { i, r -> wordSegs(r, from[i], starts) })
            }
        } else {
            LyricLine(wrap(if (big) title else next, t.role(kind), BidiBase.DEFAULT_LTR, maxRows))
        }
    }

    fun words(line: Int, kind: LyricKind): List<Word> = laid(line, kind).rows

    private fun spansOf(line: Int, kind: LyricKind): List<WordSpan> = wordSpans(timed[line].ms, stamps(line, kind), laid(line, kind).drawn)

    private fun spansAt(line: Int): List<WordSpan> {
        if (line != spansLine) {
            val out = backOut(timed, line - 1)
            spans = if (timed[line].roles.isEmpty() && out == null) {
                spansOf(line, LyricKind.Big)
            } else {
                LyricRows.blocks(t, line, lines, next, this, true).list.flatMap {
                    val own = spansOf(it.line, it.kind)
                    if (out != null && it.kind == LyricKind.Back && it.line < line) own + backSpan(out) else own
                }
            }
            spansLine = line
        }
        return spans
    }

    internal fun standAt(line: Int, at: Long): Long = wordStand(spansAt(line), timed[line].ms, at)

    internal fun waitAt(line: Int, at: Long): Long = wordWait(spansAt(line), at)

    internal fun column(v: LyricView.Column): LyricColumn = LyricRows.column(t, v.from, v.to, v.p, fx(g.p), lines, next, this, v.at != LYRIC_WHOLE)

    internal fun drawn(v: LyricView.Column): List<LyricRowDraw> {
        val k = kept
        if (k == null || k.from != v.from || k.to != v.to || k.p != v.p || (k.at == LYRIC_WHOLE) != (v.at == LYRIC_WHOLE)) {
            keptRows = lyricColumnRows(g, this, column(v))
            kept = v
        }
        return keptRows
    }

    private fun missing(at: Int): Pair<Int, LyricKind>? {
        if (at >= lines.orEmpty().size) return null
        var first: Pair<Int, LyricKind>? = null
        LyricRows.blocks(t, at, lines, next, object : LyricInk {
            override fun rows(line: Int, kind: LyricKind): Int =
                if (silent(line, kind)) 0 else cache[line to kind]?.rows?.size ?: 1.also { if (first == null) first = line to kind }

            override fun sung(line: Int, kind: LyricKind): Boolean = false

            override fun rides(line: Int): Boolean = this@LyricsInk.rides(line)

            override fun top(line: Int, kind: LyricKind): Int = 0

            override fun bottom(line: Int, kind: LyricKind, row: Int): Int = 0
        }, true)
        return first
    }

    internal fun pageMade(line: Int): Boolean = missing(line) == null

    internal fun makeSome(line: Int, next: Int): Boolean {
        val end = Kit.host.elapsedNs() + WRAP_NS
        while (true) {
            val k = missing(line) ?: missing(next) ?: return false
            if (Kit.host.elapsedNs() >= end) return true
            if (k != item) {
                item = k
                readyAt = 0
            }
            if (ready(text(k.first, k.second), t.role(k.second), end)) words(k.first, k.second)
        }
    }

    private fun silent(line: Int, kind: LyricKind): Boolean = kind.role != null && voice(line, kind) == null

    override fun rows(line: Int, kind: LyricKind): Int = if (silent(line, kind)) 0 else words(line, kind).size

    override fun sung(line: Int, kind: LyricKind): Boolean = kind.sings && stamps(line, kind).isNotEmpty()

    override fun rides(line: Int): Boolean = backOut(timed, line - 1) != null

    override fun top(line: Int, kind: LyricKind): Int = words(line, kind).firstOrNull()?.let { ceil(-it.inkTop).toInt() } ?: 0

    override fun bottom(line: Int, kind: LyricKind, row: Int): Int = ceil(words(line, kind)[row].inkBottom).toInt()
}

fun lyricAt(np: NowPlayingModel, now: Long, nanos: Long = npNanosAt(now)): LyricAt {
    val p = np.phone
    val pos = np.position(now, nanos)
    if (p != null) {
        val pct = p.speed * SPEED_PCT
        return LyricAt(np.shownAt(now).track, np.shown.track, pos, true, p.playing && !np.seeking, if (pct.isFinite()) pct.roundToInt().coerceAtLeast(1) else SPEED_PCT)
    }
    return LyricAt(np.shownAt(now).track, np.state.track, pos, false, np.state.playing && !np.seeking, np.state.anchor.speedPct)
}

class LyricLight(val ms: Long, val words: List<Lrc.Word>, val segs: List<WordSeg>, val alpha: Long, val low: Long, val out: Long?)

class LyricRowDraw(val word: Word, val x64: Int, val base: Int, val alpha: Float, val x0: Int, val y0: Int, val x1: Int, val y1: Int, val light: LyricLight? = null)

private fun rowDraw(w: Word, x64: Int, base: Int, a: Float, x0: Int, y0: Int, x1: Int, y1: Int, cap: Int, light: LyricLight? = null): LyricRowDraw =
    LyricRowDraw(w, x64, base, a, x0, y0, max(x1, min(cap, x1 + ceil(max(0f, w.inkRight - w.width)).toInt())), y1, light)

fun lyricColumnRows(g: NpLayout, ink: LyricsInk, c: LyricColumn, keep: (LyricBlock) -> Boolean = { true }): List<LyricRowDraw> {
    val t = ink.t
    val ppu = fx(g.p)
    val x0 = px(g.lyricX, g.p)
    val x1 = px(g.s.canvasW - Tok.edge, g.p)
    val left64 = pen64(g.lyricX, g.p)
    val right64 = pen64(g.s.canvasW - Tok.edge, g.p)
    val cap = px(g.lyricCap, g.p)
    val out = ArrayList<LyricRowDraw>()
    for (d in c.draws) {
        for (f in listOfNotNull(d.old, d.new)) {
            val a8 = lyricAlpha(f.alpha)
            if (a8 <= 0) continue
            val k = f.block
            if (!keep(k)) continue
            val l = ink.laid(k.line, k.kind)
            val w = l.rows
            val n = if (k.big) min(w.size, k.rows) else w.size
            val dy = px64(d.top - k.top, ppu)
            val gone = if (k.kind == LyricKind.Back) backOut(ink.timed, k.line) else null
            for (i in 0 until n) {
                val x = if (ink.rtl && k.line >= 0) right64 - pen64(w[i].width) else left64
                val light = if (l.segs.isEmpty()) null else LyricLight(ink.timed[k.line].ms, ink.stamps(k.line, k.kind), l.segs[i], f.alpha, fx(t.next.alpha), gone)
                out += rowDraw(w[i], x, dy + t.baseline(k.pitch, t.role(k.kind).size, k.top + i * k.pitch, ppu, k.role != null), a8 / A256, x0, d.y0, x1, d.y1, cap, light)
            }
        }
    }
    return out
}

class LyricPlain(val y0: Int, val y1: Int, val spec: RowSpec, private val fling: Int) {
    internal fun shown(q: Int): Int = q + spec.view

    internal fun ahead(q: Int): Int = shown(q) + max(spec.view, fling)
}

fun lyricPlain(g: NpLayout, t: LyricTable): LyricPlain {
    val ppu = fx(g.p)
    val y0 = px64(t.top, ppu)
    val y1 = px64(t.end(t.ap), ppu)
    val fling = px(Tok.flingCap * (Tok.motion_flingWindow + Tok.motion_flingMaxStep) / SECOND, g.s.touchPpu)
    return LyricPlain(y0, y1, RowSpec(px64(t.ap, ppu) + 1, y1 - y0, 0, t.ap, ppu), fling)
}

fun lyricPlainRows(g: NpLayout, t: LyricTable, rows: List<Word?>, q: Int, end: Boolean, rtl: Boolean): List<LyricRowDraw> {
    val ppu = fx(g.p)
    val pitch = t.ap
    val top = t.top
    val bottom = t.end(pitch)
    val plain = lyricPlain(g, t)
    val off = fxOfPx(q.toFloat(), ppu)
    val x0 = px(g.lyricX, g.p)
    val x1 = px(g.s.canvasW - Tok.edge, g.p)
    val left64 = pen64(g.lyricX, g.p)
    val right64 = pen64(g.s.canvasW - Tok.edge, g.p)
    val cap = px(g.lyricCap, g.p)
    val roomY1 = px64(t.bottom, ppu)
    val a = lyricAlpha(fx(t.plain.alpha)) / A256
    val out = ArrayList<LyricRowDraw>()
    var i = max(0, (off / pitch).toInt())
    while (i < rows.size) {
        val slot = top + i * pitch - off
        if (slot >= bottom) break
        val w = rows[i]
        if (w != null) {
            val base = t.baseline(pitch, t.plain.size, slot, ppu)
            val ry1 = if (end && i + 1 == rows.size) max(plain.y1, min(roomY1, base + ceil(w.inkBottom).toInt())) else plain.y1
            val at = plain.y0 + px64(i * pitch, ppu) - q
            val gone = max(0, plain.y0 - at)
            val ry0 = max(min(plain.y0, base + floor(w.inkTop).toInt() + gone + gone), at + at - plain.y1)
            out += rowDraw(w, if (rtl) right64 - pen64(w.width) else left64, base, a, x0, ry0, x1, ry1, cap)
        }
        i++
    }
    return out
}

fun lyricPlainBar(g: NpLayout, p: LyricPlain, m: LyricsModel): ThumbRect? {
    val track = m.plainTrack
    return thumbOf(g.s, p.y0, p.y1, (p.y1 - p.y0).toLong(), track.topOf(track.count).toLong(), track.q.toLong(), g.p)
}

private fun DrawScope.lyricPart(r: LyricRowDraw, x0: Int, x1: Int, alpha: Float) =
    clipRect(x0.toFloat(), r.y0.toFloat(), x1.toFloat(), r.y1.toFloat()) { word(r.word, r.x64 / PEN, r.base.toFloat(), Ink.white, alpha) }

internal fun LyricRowDraw.cut(s: WordSeg): Int = min(x1, penPx(x64 + s.x64).roundToInt())

private fun DrawScope.sungPart(r: LyricRowDraw, x0: Int, x1: Int, level: Int, alpha: Float, rise: Rise?, node: Int) =
    if (rise == null || node < 0) lyricPart(r, x0, x1, level / A256 * alpha) else rise.put(this, node, r, level)

private fun DrawScope.sungRow(r: LyricRowDraw, l: LyricLight, at: Long, alpha: Float, rise: Rise?) {
    val row = l.rowAt(at)
    var x = r.x0
    var a = -1
    var node = -1
    for (s in l.segs) {
        val k = l.levelAt(row, s.word, at)
        val n = rise?.nodeOf(l, s) ?: -1
        val to = r.cut(s)
        if (a >= 0 && (k != a || n != node) && to > x) {
            sungPart(r, x, to, a, alpha, rise, node)
            x = to
        }
        a = k
        node = n
    }
    if (a >= 0 && r.x1 > x) sungPart(r, x, r.x1, a, alpha, rise, node)
}

fun DrawScope.lyricRows(rows: List<LyricRowDraw>, alpha: Float, at: Long = LYRIC_WHOLE) {
    lyricRows(rows, alpha, at, null)
}

internal fun DrawScope.lyricRows(rows: List<LyricRowDraw>, alpha: Float, at: Long, rise: Rise?) {
    for (r in rows) {
        if (r.y1 <= r.y0 || r.x1 <= r.x0) continue
        val l = r.light
        if (l == null || at == LYRIC_WHOLE) lyricPart(r, r.x0, r.x1, r.alpha * alpha) else sungRow(r, l, at, alpha, rise)
    }
}

fun DrawScope.npLyricPlain(g: NpLayout, m: LyricsModel, ink: LyricsInk, now: Long, alpha: Float) {
    val track = m.plainTrack
    val p = lyricPlain(g, ink.t)
    lyricRows(lyricPlainRows(g, ink.t, ink.plain(p.spec, p.shown(track.q)), track.drawn, ink.plainWhole && track.drawn >= track.max, ink.rtl), alpha)
    if (!ink.plainWhole) return
    val bar = lyricPlainBar(g, p, m) ?: return
    thumb(bar, m.plainFade.at(now) * alpha)
}

@Composable
private fun plainTouch(m: LyricsModel, g: NpLayout, spec: RowSpec): ListTouch {
    val s = g.s
    val state = remember(m) { LazyListState(m.plainTrack.drawFirst, 0) }
    val scope = rememberCoroutineScope()
    val coast = rememberCoast(Kind.List, s)
    val touch = remember(m, state, s.touchPpu, s.stdPpu, s.ppu, spec.pitch, coast) { ListTouch(Kind.List, state, s, scope, m.plainTrack, spec.pitch, coast) }
    DisposableEffect(touch) {
        onDispose {
            touch.stop()
            touch.aim = null
            if (m.plainList === touch) m.plainList = null
        }
    }
    SideEffect {
        touch.onScroll = { m.scrolled() }
        m.plainList = touch
    }
    return touch
}

@Composable
fun NpLyrics(m: LyricsModel, np: NowPlayingModel, g: NpLayout, ink: LyricsInk, a: Arbiter, now: () -> Long, half: NpHalf = npFlat(g), visible: () -> Boolean = { true }, still: () -> NpStill = { NpStill.Live }, alpha: () -> Float = { 1f }) {
    val t = ink.t
    val plain = remember(g, t) { lyricPlain(g, t) }
    val touch = plainTouch(m, g, plain.spec)
    SideEffect { m.plainStand(plain, ink) }
    AimRunner(m, m.plainAims, m.plainAimed, m.plainAim, touch) { if (it > m.plainAimed) m.plainAimed = it }
    var plainFrame by remember { mutableLongStateOf(now()) }
    var view by remember { mutableStateOf<LyricView>(LyricView.Blank, neverEqualPolicy()) }
    val last = remember { LyricLast() }
    val plainUp by remember { derivedStateOf { view == LyricView.Plain } }
    var up by remember { mutableStateOf<List<String>?>(null, referentialEqualityPolicy()) }
    val made = remember(m) { MadeFor() }
    val inkNow by rememberUpdatedState(ink)
    val visibleNow by rememberUpdatedState(visible)
    val stillNow by rememberUpdatedState(still)
    val nowNow by rememberUpdatedState(now)
    DisposableEffect(m) { onDispose { m.unseen() } }
    LaunchedEffect(m, np, touch, plain) {
        var waited = false
        var frame = nowNow()
        fun waits(line: Int): Boolean {
            if (line == LYRIC_NONE || made.track == m.track) return false
            val k = inkNow
            if (k.gen != m.gen) return visibleNow()
            if (!visibleNow()) k.makeSome(line, m.after(line))
            waited = !k.pageMade(line)
            if (waited) return true
            made.track = m.track
            return false
        }
        fun seen() = listOf(m.revision, np.revision, inkNow, visibleNow(), touch.going)
        fun stands(v: LyricView.Column, at: Long): Boolean =
            v.from == v.to && v.at != LYRIC_WHOLE && last.seen && stillNow() != NpStill.Show && !m.moving(at) && !np.variantFading(at)
        fun show(v: LyricView, at: Long) {
            val rise = last.rise
            val column = (v as? LyricView.Column)?.takeIf { rise != null }
            last.lit = v
            last.seen = visibleNow()
            last.stands = column != null && stands(column, at)
            if (rise == null || column == null || !last.stands) {
                if (v != view || column != null && rise?.holds(inkNow, column) == true) view = v
            } else if (rise.holds(inkNow, column)) {
                rise.light(column.at)
            } else if (v != view || !rise.drew(inkNow, column)) {
                view = v
            }
        }
        while (true) {
            val was = withFrameMillis { at ->
                waited = false
                m.stepTo(at)
                var v = m.view(at, lyricAt(np, at), ::waits)
                if (v == LyricView.Plain) {
                    val k = inkNow
                    val mine = k.plainOf(m.plain)
                    val to = plain.ahead(m.plainTrack.q)
                    if (mine && (up === m.plain || !visibleNow() || k.plainHas(plain.spec, to))) {
                        up = m.plain
                        m.plainRows(plain.spec, k.plain(plain.spec, to).size)
                    } else {
                        v = LyricView.Blank
                    }
                    m.plainFade.track(mine && k.plainWhole && lyricPlainBar(g, plain, m) != null, touch.going, at)
                }
                if (v is LyricView.Column) v = v.lit(np, inkNow, at, visibleNow())
                show(v, at)
                m.blank = v == LyricView.Blank || v == LyricView.Plain && m.plain.isEmpty()
                if (v == LyricView.Plain) plainFrame = at
                frame = at
                seen()
            }
            if (waited || m.moving(frame) || touch.going) continue
            val at = lyricAt(np, frame)
            val due = m.rest(at, frame)
            val tick = if (visibleNow()) wordDue(np, inkNow, last.lit, at, frame) else -1L
            if (wordNear(tick, frame)) continue
            val wait = suspend { snapshotFlow { seen() }.first { it != was } }
            val line = if (due < 0) due else max(1L, due - frame)
            val word = if (tick < 0) tick else max(1L, tick - nowNow())
            val left = if (word >= 0 && (line < 0 || word < line)) word else line
            if (left < 0) wait() else withTimeoutOrNull(left) { wait() }
        }
    }
    val held = rememberGraphicsLayer()
    val hold = remember(held) { PageHold(held) }
    val w = half.x + g.s.widthPx
    val h = half.y + half.clip
    Box(Modifier.pxSize(w, h)) {
        key(np.variant) {
            val lights = rememberLights(RISES)
            val rise = remember(lights) { lights?.let(::Rise) }
            Canvas(Modifier.pxSize(w, h).graphicsLayer()) {
                val st = still()
                val live = st == NpStill.Live
                last.rise = rise
                val page: DrawScope.() -> Unit = {
                    npHalf(half) {
                        val v = view
                        if (v !is LyricView.Column) rise?.none()
                        when (v) {
                            LyricView.Blank -> {}
                            LyricView.Plain -> if (ink.plainOf(up)) npLyricPlain(g, m, ink, plainFrame, alpha())
                            is LyricView.Column -> {
                                val was = last.lit as? LyricView.Column ?: v
                                val back = live && was.at != LYRIC_WHOLE && !last.seen && visible()
                                val lit = if (back) Snapshot.withoutReadObservation { was.lit(np, ink, now()) } else was
                                val rows = ink.drawn(lit)
                                val stands = st != NpStill.Show && last.stands && alpha() == 1f
                                lyricRows(rows, alpha(), lit.at, rise?.takeIf { it.record(this, ink, lit, rows, stands) })
                            }
                        }
                    }
                }
                if (live) {
                    page()
                } else {
                    if (st != hold.drawn || hold.layer.size != IntSize(w, h)) hold.layer.record(IntSize(w, h), page)
                    drawLayer(hold.layer)
                }
                hold.drawn = st
            }
        }
        if (plainUp) Box(Modifier.pxAt(lyricTarget(half, plain)).listTarget(a, touch, name = { NP_LYRICS }))
    }
}

fun lyricTarget(h: NpHalf, plain: LyricPlain): Edges {
    val top = h.y - h.dy
    return Edges(h.x + px(h.g.lyricX, h.g.p), top + plain.y0, h.x + px(h.g.s.canvasW - Tok.edge, h.g.p), top + plain.y1)
}
