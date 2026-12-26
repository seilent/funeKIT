package net.seilent.funekit.screens.music.nowplaying

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.withContext
import net.seilent.funekit.api.Lyrics
import net.seilent.funekit.core.Lrc
import net.seilent.funekit.fxInt
import net.seilent.funekit.fxMul
import net.seilent.funekit.fxOfPx
import net.seilent.funekit.fxProgress
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.ThumbFade
import net.seilent.funekit.kit.motion.Curves
import net.seilent.funekit.kit.motion.VariantMotion
import net.seilent.funekit.kit.touch.ListTouch
import net.seilent.funekit.kit.touch.RowSpec
import net.seilent.funekit.kit.touch.RowTrack
import net.seilent.funekit.px64
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs

private const val MIRROR = 2L
private const val WAKE_SLACK_MS = 25L
internal const val SPEED_PCT = 100
private val ONE = fxInt(1)

class LyricAt(val shown: Long?, val playing: Long?, val pos: Long, val variant: Boolean, val running: Boolean, val speedPct: Int = SPEED_PCT) {
    init {
        require(speedPct >= 1) { "speed $speedPct" }
    }
}

sealed interface LyricView {
    data object Blank : LyricView

    data object Plain : LyricView

    data class Column(val from: Int, val to: Int, val p: Long, val at: Long = LYRIC_WHOLE) : LyricView
}

private class Dim {
    var from = 0L
    var to = 0L
    var start = 0L
    var dur = 0L
    var back = -1L

    private fun value(t: Long): Long {
        val e = t - start
        if (dur <= 0 || e >= dur) return to
        if (e <= 0) return from
        return from + fxMul(to - from, Curves.decel.fx(fxProgress(e, dur)))
    }

    fun at(now: Long): Long = value(if (back < 0) now else MIRROR * back - now)

    fun run(now: Long, target: Long, ms: Long) {
        from = at(now)
        to = target
        start = now
        dur = ms
        back = -1
    }

    fun set(v: Long) {
        from = v
        to = v
        dur = 0
        back = -1
    }

    fun moving(now: Long): Boolean {
        val t = if (back < 0) now else MIRROR * back - now
        return dur > 0 && t >= start && t - start < dur
    }

    fun mirror(now: Long) {
        if (back >= 0) start += MIRROR * (now - back)
        back = if (back < 0) now else -1
    }
}

private class PlainPlace(val mark: PlainMark, val sub: Long, val q: Int)

class LyricsModel {
    var track: Long? = null
        private set
    var pending = false
        private set
    var lines: List<Lrc.Line> = emptyList()
        private set
    var plain: List<String> = emptyList()
        private set
    var offsetMs = 0
        private set
    var gen by mutableIntStateOf(0)
        private set
    var mode by mutableStateOf(false)
        private set
    var want by mutableStateOf(false)
        private set
    internal var blank by mutableStateOf(true)
    internal var quiet by mutableStateOf(false)
        private set
    internal var hand: Long? = null
    var style by mutableStateOf(LyricsStyle.Text)
        internal set
    var noSynced by mutableStateOf(NoSynced.Saver)
        internal set
    var offered by mutableStateOf(true)
        internal set
    private var otherOn by mutableStateOf(false)
    var other: Boolean
        get() = otherOn
        internal set(v) {
            otherOn = v
            if (!v) carry = false
        }
    internal var carry = false
    var phoneLyrics by mutableStateOf(false)
    var phoneMode by mutableStateOf(false)
        private set
    var revision by mutableIntStateOf(0)
        private set
    var lineShown = LYRIC_NONE
        private set
    var slideFrom = LYRIC_NONE
        private set
    var slideAt = 0L
        private set
    var slideD = 0L
        private set
    var nextDue by mutableLongStateOf(-1L)
        private set
    var slideEnd by mutableLongStateOf(-1L)
        private set
    private var slide = false
    internal var whole = false
        private set

    val plainTrack = RowTrack(1, 0)
    val plainFade = ThumbFade()
    internal var plainAim by mutableIntStateOf(-1)
        private set
    internal var plainAims by mutableIntStateOf(0)
        private set
    internal var plainAimed = 0
    internal var plainList: ListTouch? = null
    private var laid: PlainRows? = null
    private var place: PlainPlace? = null

    internal var held: (Long) -> Int? = { null }

    private var src: List<Lrc.Line> = emptyList()
    private var carried = 0
    private var lineTrack: Long? = null
    private var slideTrack: Long? = null
    private var slideGen = -1
    private var fadeAt = -1L
    private var backAt = -1L
    private val dim = Dim()
    private var seeded by mutableStateOf(false)

    private fun bump() {
        revision++
    }

    private fun cut() {
        slide = false
        slideEnd = -1
    }

    internal fun sung(line: Int): Boolean = line >= 0 &&
        (lines[line].words.isNotEmpty() || lines[line].roles.any { it.kind != Lrc.RoleKind.Translation && it.words.isNotEmpty() } || backOut(lines, line - 1) != null)

    internal fun lightWhole(on: Boolean) {
        if (whole == on) return
        whole = on
        bump()
    }

    private fun changed() {
        gen++
        cut()
        laid = null
        place = null
        plainTrack.count(0, 0)
        plainFade.reset()
        bump()
    }

    fun begin(track: Long) {
        this.track = track
        pending = true
        src = emptyList()
        lines = emptyList()
        plain = emptyList()
        changed()
    }

    fun load(track: Long, text: String?, offsetMs: Int, carries: Boolean = false) {
        loaded(track, parsed(text), offsetMs, if (carries) offsetMs else 0)
    }

    private fun loaded(track: Long, p: Lrc.Parsed, served: Int, carried: Int) {
        if (this.track != track) return
        val same = !pending && p.lines.map { it.text } == src.map { it.text } && p.plain == plain
        val off = held(track) ?: served
        val shifted = Lrc.shift(p.lines, (off - carried).toLong())
        src = p.lines
        this.carried = carried
        offsetMs = off
        if (same && shifted == lines) return
        lines = shifted
        plain = p.plain
        pending = false
        if (track == hand && lines.isEmpty() && plain.isEmpty()) hand = null
        if (same) retimed() else changed()
    }

    private fun keeps(track: Long): Boolean = track == this.track && !pending

    fun read(shown: Long?, phone: Boolean): Boolean = !phone && shown != null && keeps(shown)

    fun timed(shown: Long?, phone: Boolean): Boolean = read(shown, phone) && lines.isNotEmpty()

    fun target(shown: Long?, phone: Boolean): Boolean = form(shown, phone) == LyricsForm.Text

    fun lyricsOn(): Boolean = want && !quiet

    fun styleNow(): LyricsStyle = if (!offered) LyricsStyle.Text else if (!other) style else if (style == LyricsStyle.Mv) LyricsStyle.Text else LyricsStyle.Mv

    fun any(shown: Long?, phone: Boolean): Boolean = read(shown, phone) && (lines.isNotEmpty() || plain.isNotEmpty())

    fun form(shown: Long?, phone: Boolean): LyricsForm = lyricsForm(styleNow(), noSynced, lyricsOn(), timed(shown, phone), any(shown, phone))

    internal fun wanted(on: Boolean): Boolean {
        if (on) quiet = false else other = false
        if (want == on) return false
        want = on
        return true
    }

    internal fun open(shown: Long?, variant: Boolean, quiet: Boolean = false) {
        this.quiet = quiet && !(carry && other)
        carry = false
        hand = null
        mode = target(shown, variant)
        lineTrack = null
        cut()
        land(variant)
    }

    suspend fun read(l: Lyrics, track: Long, on: CoroutineContext) {
        if (!keeps(track)) begin(track)
        val c = l.copy(track)
        val served = c?.carriedMs ?: l.offsetMs(track)
        val carried = c?.carriedMs ?: 0
        val p = withContext(on) { parsed(c?.text) }
        loaded(track, p, served, carried)
    }

    suspend fun readPhone(pl: PhoneLyrics, t: PhoneTrack, shown: Long, on: CoroutineContext) {
        if (!keeps(shown)) begin(shown)
        val text = pl.lyrics(t)
        val off = pl.offsetMs(t)
        val p = withContext(on) { parsed(text) }
        loaded(shown, p, off, 0)
    }

    fun retime(track: Long, ms: Int) {
        if (track != this.track || pending || ms == offsetMs) return
        offsetMs = ms
        lines = Lrc.shift(src, (ms - carried).toLong())
        retimed()
    }

    private fun retimed() {
        lineTrack = null
        cut()
        gen++
        bump()
    }

    fun has(shown: Long?): Boolean = shown != null && track == shown && !pending && (lines.isNotEmpty() || plain.isNotEmpty())

    fun on(variant: Boolean): Boolean = if (variant && phoneLyrics) phoneMode else mode

    fun shown(variant: Boolean): Boolean = on(variant) && (!variant || phoneLyrics)

    fun index(at: LyricAt): Int {
        if ((at.variant && !phoneLyrics) || at.shown == null || track != at.shown || at.playing != at.shown) return LYRIC_NONE
        if (pending) return LYRIC_TITLE
        if (lines.isEmpty()) return LYRIC_NONE
        return lineAt(at.pos)
    }

    internal fun after(line: Int): Int = if (line + 1 < lines.size) lineAt(lines[line + 1].ms) else lines.size

    private fun lineAt(ms: Long): Int {
        var lo = 0
        var hi = lines.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (ms < lines[mid].ms) hi = mid else lo = mid + 1
        }
        return lo - 1
    }

    fun due(at: LyricAt, seenAt: Long, now: Long): Long = if (shown(at.variant)) lineDue(at, seenAt, now) else -1

    fun lineDue(at: LyricAt, seenAt: Long, now: Long): Long {
        if (!at.running || index(at) == LYRIC_NONE) return -1
        val i = lineAt(at.pos)
        if (i + 1 >= lines.size) return -1
        val due = seenAt + maxOf(1L, (lines[i + 1].ms - at.pos) * SPEED_PCT / at.speedPct)
        if (due > now) return due
        return if (due + WAKE_SLACK_MS > now) due + WAKE_SLACK_MS else -1
    }

    fun step(now: Long, at: LyricAt) {
        if (slide && now - slideAt >= slideD) cut()
        val fresh = at.shown != lineTrack
        val line = index(at)
        if (!fresh && line == lineShown) return
        cut()
        val drawn = !fresh && !pending && track != null && track == slideTrack && gen == slideGen
        if (drawn && line >= 0 && line == lineShown + 1) {
            val stamp = lines[line].ms
            val late = maxOf(0L, at.pos - stamp)
            var d = Tok.motion_lyricSlide.toLong()
            if (line + 1 < lines.size) d = minOf(d, lines[line + 1].ms - stamp)
            if (d - late >= Tok.motion_scroll.toLong()) {
                slideFrom = lineShown
                slideAt = now - late
                slideD = d
                slide = true
                slideEnd = slideAt + slideD
            }
        }
        lineTrack = at.shown
        lineShown = line
        nextDue = due(at, now, now)
        bump()
    }

    fun view(now: Long, at: LyricAt, waits: (Int) -> Boolean = { false }): LyricView {
        step(now, at)
        val v = shownView(now, at).let { if (it is LyricView.Column && waits(it.to)) LyricView.Blank else it }
        slideTrack = if (v is LyricView.Column && lineShown != LYRIC_NONE) track else null
        if (slideTrack != null) slideGen = gen
        return v
    }

    internal fun shownView(now: Long, at: LyricAt): LyricView {
        if (at.shown != null && track == at.shown && pending) return LyricView.Blank
        val line = lineShown
        if (line == LYRIC_NONE && has(at.shown)) return LyricView.Plain
        if (line != LYRIC_NONE && (track != at.shown || line >= lines.size)) return LyricView.Blank
        val moving = slide && line >= 0
        val p = if (moving) Curves.expOut6.fx(fxProgress(now - slideAt, slideD)) else ONE
        return LyricView.Column(if (moving) slideFrom else line, line, p)
    }

    fun sliding(now: Long): Boolean = slide && now - slideAt < slideD

    internal fun turn(on: Boolean, variant: Boolean) {
        if (variant && phoneLyrics) phoneMode = on else mode = on
        lineTrack = null
        cut()
        bump()
    }

    fun echo(on: Boolean, variant: Boolean) {
        if (on == phoneMode) return
        phoneMode = on
        lineTrack = null
        cut()
        if (variant) land(true) else bump()
    }

    fun toggle(now: Long, variant: Boolean = false) {
        turn(!on(variant), variant)
        dim.run(now, if (shown(variant)) ONE else 0L, Tok.motion_variantFade.toLong())
        fadeAt = now
        backAt = -1
    }

    fun reverse(now: Long, variant: Boolean = false) {
        turn(!on(variant), variant)
        dim.mirror(now)
        if (backAt < 0) {
            backAt = now
        } else {
            fadeAt += MIRROR * (now - backAt)
            backAt = -1
        }
    }

    internal fun close() {
        quiet = false
        hand = null
        mode = false
        lineTrack = null
        cut()
        land()
    }

    internal fun seed(on: Boolean) {
        if (seeded) return
        seeded = true
        want = on
        open(track, false)
    }

    fun land(variant: Boolean = false) {
        dim.set(if (shown(variant)) ONE else 0L)
        fadeAt = -1
        backAt = -1
        bump()
    }

    private fun fadeE(now: Long): Long = if (backAt < 0) now - fadeAt else MIRROR * backAt - fadeAt - now

    fun fading(now: Long): Boolean {
        if (fadeAt < 0) return false
        val e = fadeE(now)
        return if (backAt < 0) e < VariantMotion.total(VariantMotion.Dir.Out) else e > 0
    }

    fun fade(now: Long): VariantMotion.Frame? {
        if (!fading(now)) return null
        val f = VariantMotion.frame(VariantMotion.Dir.Out, fadeE(now))
        return if (backAt < 0) f else f.copy(from = !f.from)
    }

    fun stepTo(now: Long) {
        if (fadeAt < 0 || fading(now)) return
        fadeAt = -1
        backAt = -1
        bump()
    }

    fun dim(now: Long): Long = dim.at(now)

    fun dimming(now: Long): Boolean = dim.moving(now)

    fun plainRows(spec: RowSpec, rows: Int) {
        plainTrack.resize(spec)
        if (plainTrack.count != rows) plainTrack.count(rows, plainTrack.first)
    }

    internal fun plainStand(p: LyricPlain, k: LyricsInk) {
        val was = laid
        if (was === k.held || !k.plainOf(plain)) return
        laid = k.held
        val t = plainTrack
        if (was == null || t.count == 0) return
        plainList?.aim = null
        plainList?.land()
        if (plainAims > plainAimed) {
            t.at(plainAim)
            plainAimed = ++plainAims
        }
        val at = place?.takeIf { it.q == t.q } ?: PlainPlace(was.marks[t.first], fxOfPx(t.sub.toFloat(), t.ppu64), t.q)
        val to = p.spec.topOf(k.plainRow(at.mark)) + px64(at.sub, p.spec.ppu64)
        t.resize(p.spec)
        t.count(k.plain(p.spec, p.shown(to)).size, 0)
        t.at(to)
        place = PlainPlace(at.mark, at.sub, t.q)
    }

    fun scrolled() {
        bump()
    }

    internal fun wrapped() {
        bump()
    }

    internal fun plainBy(d: Int) {
        val l = plainList ?: return
        if (l.pressed) return
        val t = plainTrack
        val from = if (plainAims > plainAimed) plainAim else t.q
        val to = (from + d * t.topOf(1)).coerceIn(0, t.max)
        if (to == from) return
        l.freeze()
        plainAim = to
        plainAims++
    }

    fun moving(now: Long): Boolean = sliding(now) || fading(now) || plainFade.fading(now)

    fun wakeAt(at: LyricAt, now: Long): Long {
        val d = due(at, now, now)
        val f = plainFade.wakeAt(now)
        return if (d < 0) f else if (f < 0) d else minOf(d, f)
    }

    fun rest(at: LyricAt, now: Long): Long {
        val d = due(at, now, now)
        if (abs(d - nextDue) > WAKE_SLACK_MS) nextDue = d
        return wakeAt(at, now)
    }

    fun unseen() {
        blank = true
        nextDue = -1
        plainFade.reset()
        cut()
    }
}

private fun parsed(text: String?): Lrc.Parsed = if (text == null) Lrc.Parsed(emptyList(), emptyList()) else Lrc.parse(text.encodeToByteArray())
