package net.seilent.funekit.screens.music.nowplaying

import net.seilent.funekit.Case
import net.seilent.funekit.Role
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.core.Lrc
import net.seilent.funekit.fx
import net.seilent.funekit.fxInt
import net.seilent.funekit.fxMul
import net.seilent.funekit.fxOfPx
import net.seilent.funekit.fxU
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.InkReach
import net.seilent.funekit.px64
import net.seilent.funekit.textPx
import kotlin.math.max
import kotlin.math.min

const val LYRIC_NONE = -2
const val LYRIC_TITLE = -1
private const val HALF = 2L
private const val A256 = 256
private const val CLEAR_U = 4L
private val ONE = fxInt(1)

fun lyricAlpha(a: Long): Int = px64(a.coerceIn(0L, ONE), fxInt(A256))

fun lyricEdge(u: Long, ppu: Long): Int = -(-fxMul(u, ppu)).floorDiv(ONE).toInt()

private fun lerp(a: Long, b: Long, t: Long): Long = a + fxMul(b - a, t)

private fun mixed(r: Role) = Role(r.size, r.weight, Case.Mixed, r.alpha, r.tracking)

enum class LyricKind(val role: Lrc.RoleKind? = null, val sings: Boolean = false) {
    Small,
    Big(sings = true),
    Reading(Lrc.RoleKind.Translit, true),
    Back(Lrc.RoleKind.Background, true),
    Translation(Lrc.RoleKind.Translation),
}

class LyricTable(
    val big: Role,
    val next: Role,
    val plain: Role,
    val cp: Long,
    val np: Long,
    val vp: Long,
    val ap: Long,
    val top: Long,
    val bottom: Long,
    private val reach: InkReach? = null,
    private val voices: InkReach? = null,
) {
    fun role(kind: LyricKind): Role = if (kind == LyricKind.Big) big else next

    fun end(pitch: Long): Long = top + (bottom - top) / pitch * pitch

    fun baseline(pitch: Long, size: Float, slot: Long, ppu: Long, voice: Boolean = false): Int {
        val at = px64(slot + (pitch + fxMul(fx(Tok.capHeight), fx(size))) / HALF, ppu)
        val r = (if (voice) voices else reach) ?: return at
        val n = textPx(size, fxU(ppu), 0f)
        return max(px64(slot, ppu) + r.up(n), min(at, px64(slot + pitch, ppu) - r.under(n) - 1))
    }

    fun holding(r: InkReach?, v: InkReach?, ppu: Long): LyricTable {
        if (r == null && v == null) return this
        fun pitch(p: Long, role: Role, r: InkReach?) = if (r == null) p else max(p, fxOfPx(r.pitch(textPx(role.size, fxU(ppu), 0f)).toFloat(), ppu))
        return LyricTable(big, next, plain, pitch(cp, big, r), pitch(np, next, r), pitch(vp, next, v), pitch(ap, plain, r), top, bottom, r, v)
    }

    companion object {
        fun of(s: Scale): LyricTable {
            val ls = s.landscape
            val top = fx(ls?.npLyricTopLand ?: Tok.npTextTop)
            return LyricTable(
                Roles.npTitle, Roles.npNext, mixed(Roles.npAlbum), fx(Tok.npLyricPitch), fx(Tok.npNextPitch), fx(Tok.npNextPitch),
                fx(Tok.npAlbumBaseline) - fx(Tok.npTextTop), top, fx(ls?.npLyricBottomLand ?: s.board.npLyricBottom),
            )
        }
    }
}

interface LyricInk {
    fun rows(line: Int, kind: LyricKind): Int

    fun sung(line: Int, kind: LyricKind): Boolean

    fun rides(line: Int): Boolean

    fun top(line: Int, kind: LyricKind): Int

    fun bottom(line: Int, kind: LyricKind, row: Int): Int
}

data class LyricBlock(val line: Int, val kind: LyricKind, val top: Long, val rows: Int, val pitch: Long, val alpha: Long, val blank: Boolean = false) {
    val h: Long get() = rows * pitch
    val big: Boolean get() = kind == LyricKind.Big
    val role: Lrc.RoleKind? get() = kind.role

    fun same(o: LyricBlock): Boolean = line == o.line && role == o.role
}

class LyricBlocks(val list: List<LyricBlock>, val vis: Long)

data class LyricForm(val block: LyricBlock, val alpha: Long)

data class LyricDraw(val line: Int, val top: Long, val h: Long, val y0: Int, val y1: Int, val old: LyricForm?, val new: LyricForm?, val change: Boolean)

class LyricColumn(val draws: List<LyricDraw>, val bottom: Long)

private class Span(val fa: LyricBlock?, val fb: LyricBlock?, var top: Long, var h: Long, var held: Boolean = false, var cut: Boolean = false)

object LyricRows {
    fun blocks(t: LyricTable, line: Int, lines: List<String>?, next: String, ink: LyricInk, lit: Boolean): LyricBlocks {
        val texts = if (line == LYRIC_NONE) null else lines
        val none = texts == null
        val blank = !none && line < 0
        var curN = if (blank) 1 else max(ink.rows(if (none) LYRIC_TITLE else line, LyricKind.Big), 1)
        var i = 0
        fun nextIndex(): Int {
            if (texts == null) return if (i++ == 0 && next.isNotEmpty()) LYRIC_TITLE else LYRIC_NONE
            while (i < texts.size) {
                val k = i++
                if (texts[k].isNotEmpty()) return k
            }
            return LYRIC_NONE
        }
        val room = t.bottom - t.top
        curN = min(curN.toLong(), room / t.cp).toInt()
        var reading = 0
        var back = 0
        var translation = 0
        var ride = 0
        if (!none && !blank) {
            val spare = (room - curN * t.cp) / t.vp
            reading = ink.rows(line, LyricKind.Reading)
            back = ink.rows(line, LyricKind.Back)
            translation = ink.rows(line, LyricKind.Translation)
            if (lit && ink.rides(line)) ride = ink.rows(line - 1, LyricKind.Back)
            if (reading + back + translation + ride > spare) translation = 0
            if (reading + back + ride > spare) ride = 0
            if (reading + back > spare) back = 0
            if (reading > spare) reading = 0
        }
        val used = curN * t.cp + (reading + back + translation + ride) * t.vp
        val prevN = if (!none && line >= 1) ink.rows(line - 1, LyricKind.Small) else 0
        val after = if (none) 0 else line + 1
        i = after
        val more = nextIndex() != LYRIC_NONE
        val out = ArrayList<LyricBlock>()
        var slot = t.top
        if (prevN > 0 && used + prevN * t.np + (if (more) t.np else 0L) <= room) {
            out += LyricBlock(line - 1, LyricKind.Small, slot, prevN, t.np, fx(Tok.alpha_low))
            slot += prevN * t.np
        }
        fun voice(line: Int, kind: LyricKind, rows: Int) {
            if (rows == 0) return
            out += LyricBlock(line, kind, slot, rows, t.vp, if (lit && ink.sung(line, kind)) ONE else fx(t.plain.alpha))
            slot += rows * t.vp
        }
        voice(line - 1, LyricKind.Back, ride)
        if (curN > 0) {
            out += LyricBlock(if (none) LYRIC_TITLE else line, LyricKind.Big, slot, curN, t.cp, if (blank) 0L else fx(t.big.alpha), blank)
            slot += curN * t.cp
        }
        voice(line, LyricKind.Reading, reading)
        voice(line, LyricKind.Back, back)
        voice(line, LyricKind.Translation, translation)
        i = after
        while (slot + t.np <= t.bottom) {
            val k = nextIndex()
            if (k == LYRIC_NONE) break
            val b = LyricBlock(k, LyricKind.Small, slot, ink.rows(k, LyricKind.Small), t.np, fx(t.next.alpha))
            out += b
            val fit = min(b.rows.toLong(), (t.bottom - slot) / t.np).toInt()
            if (fit < b.rows) return LyricBlocks(out, slot + fit * t.np)
            slot += b.h
        }
        return LyricBlocks(out, slot)
    }

    fun pair(a: List<LyricBlock>, b: List<LyricBlock>, t: LyricTable, ink: LyricInk): List<LyricBlock> {
        if (a.isEmpty()) return a
        val first = a.first { it.role == null }.line
        val last = a.last().line
        val out = ArrayList(a)
        val most = ((t.bottom - t.top) / t.np).toInt()
        fun off(line: Int) = LyricBlock(line, LyricKind.Small, 0L, min(ink.rows(line, LyricKind.Small), most), t.np, 0L)
        fun lacks(x: LyricBlock) = x.role == null && out.none { it.same(x) }
        for (x in b.asReversed()) {
            if (!x.blank && x.line < first && lacks(x)) {
                val v = off(x.line)
                out.add(0, v.copy(top = out.first().top - v.h))
            }
        }
        for (x in b) {
            if (x.line > last && lacks(x)) out += off(x.line).copy(top = out.last().top + out.last().h)
        }
        for (x in b) {
            if (x.line > first && x.line < last && lacks(x) && ink.rows(x.line, LyricKind.Small) == 0) {
                val at = out.indexOfFirst { it.line > x.line }
                out.add(at, off(x.line).copy(top = out[at].top))
            }
        }
        return out
    }

    fun column(t: LyricTable, from: Int, to: Int, p: Long, ppu: Long, lines: List<String>?, next: String, ink: LyricInk, lit: Boolean): LyricColumn {
        val bb = blocks(t, to, lines, next, ink, lit)
        var a = bb.list
        var b = bb.list
        var visA = bb.vis
        if (from != to) {
            val ab = blocks(t, from, lines, next, ink, lit)
            visA = ab.vis
            a = pair(ab.list, b, t, ink)
            b = pair(b, a, t, ink)
        }
        val half = ONE / HALF
        val ds = ArrayList<Span>()
        fun drawn(k: LyricBlock) = ds.first { it.fa?.same(k) == true || it.fb?.same(k) == true }
        if (from == to) {
            for (x in b) ds += Span(x, x, x.top, x.h)
        } else {
            for (x in a) b.firstOrNull { it.same(x) }?.let { y -> ds += Span(x, y, lerp(x.top, y.top, p), lerp(x.h, y.h, p)) }
            val enter = ds.lastOrNull { it.fb!!.line == to && it.fb.role == null }
            val nx = ds.firstOrNull { it.fb!!.line > to }
            var end = t.bottom
            if (enter != null) {
                enter.cut = true
                if (nx != null && nx.fb!!.top > nx.fa!!.top) {
                    val ea = enter.fa!!
                    val eb = enter.fb!!
                    val rise = lerp(ea.top, eb.top, half) - eb.top
                    for (d in ds) {
                        if (d.fb!!.line <= to) continue
                        val k = if (p < half) d.fa!! else d.fb
                        d.held = true
                        d.h = k.h
                        d.top = k.top + enter.top - (if (p < half) ea.top else eb.top)
                        d.cut = if (p < half) lyricEdge(k.top + d.h, ppu) > lyricEdge(visA, ppu) else lyricEdge(k.top + rise + d.h, ppu) > lyricEdge(bb.vis, ppu)
                    }
                }
                end = nx?.top ?: t.bottom
                enter.h = min(enter.top + (if (p < half) enter.fa!! else enter.fb!!).h, end) - enter.top
            }
            for (i in a.indices.reversed()) {
                val x = a[i]
                if (b.any { it.same(x) }) continue
                val h = fxMul(x.h, ONE - p)
                val top = if (i + 1 < a.size) drawn(a[i + 1]).top - h else x.top
                ds += Span(x, null, top, h)
            }
            for (i in b.indices) {
                val y = b[i]
                if (a.any { it.same(y) }) continue
                if (enter != null && y.role != null && y.line == to) {
                    val at = y.top + enter.top - enter.fb!!.top
                    val h = max(0L, min(at + y.h, end) - at)
                    ds += Span(null, y, at, h, cut = h < y.h)
                    continue
                }
                val top = if (i > 0) {
                    val r = drawn(b[i - 1])
                    r.top + r.h + (y.top - (b[i - 1].top + b[i - 1].h))
                } else {
                    y.top
                }
                ds += Span(null, y, top, fxMul(y.h, p))
            }
        }
        val bottom = max(visA, bb.vis)
        val colY0 = lyricEdge(t.top, ppu)
        val colY1 = lyricEdge(bottom, ppu)
        val roomY1 = lyricEdge(t.bottom, ppu)
        fun pen(k: LyricBlock, top: Long, y: Long) = px64(top - k.top, ppu) + t.baseline(k.pitch, t.role(k.kind).size, k.top + y, ppu, k.role != null)
        fun rows(k: LyricBlock) = if (k.big) min(ink.rows(k.line, k.kind), k.rows) else ink.rows(k.line, k.kind)
        val draws = ds.map { d ->
            val fa = d.fa
            val fb = d.fb
            val change = fa != null && fb != null && fa.kind != fb.kind
            val swap = change || d.held
            var ao = 0L
            var an = 0L
            var fo: LyricBlock? = null
            var fn: LyricBlock? = null
            when {
                fa != null && fb != null && !swap -> {
                    an = lerp(fa.alpha, fb.alpha, p)
                    fn = fb
                }
                fa != null && fb != null -> {
                    ao = if (p < half) fxMul(fa.alpha, ONE - HALF * p) else 0L
                    an = if (p < half) 0L else fxMul(fb.alpha, HALF * p - ONE)
                    fo = fa
                    fn = fb
                }
                fa != null -> {
                    ao = fxMul(fa.alpha, if (fa.role == null) ONE - p else max(0L, ONE - HALF * p))
                    fo = fa
                }
                else -> {
                    an = fxMul(fb!!.alpha, if (fb.role == null || fb.line != to) p else (ONE - (fb.h - d.h) / CLEAR_U).coerceIn(0L, max(0L, HALF * p - ONE)))
                    fn = fb
                }
            }
            var y0 = max(colY0, lyricEdge(d.top, ppu))
            var y1 = max(y0, min(colY1, lyricEdge(d.top + d.h, ppu)))
            fun grow(k: LyricBlock) {
                val n = rows(k)
                if (n == 0) return
                val e = lyricEdge(d.top, ppu)
                if (e >= colY0 && e < colY1) y0 = min(y0, pen(k, d.top, 0L) - ink.top(k.line, k.kind))
                if (!d.cut && d.h == k.h && lyricEdge(d.top + d.h, ppu) <= colY1 && (fa == null || fa.alpha > 0)) {
                    val tail = pen(k, d.top, (n - 1) * k.pitch) + ink.bottom(k.line, k.kind, n - 1)
                    y1 = max(y1, min(roomY1, tail))
                }
            }
            if (fo != null && lyricAlpha(ao) > 0) grow(fo)
            if (fn != null && lyricAlpha(an) > 0) grow(fn)
            LyricDraw((fb ?: fa!!).line, d.top, d.h, y0, y1, fo?.let { LyricForm(it, ao) }, fn?.let { LyricForm(it, an) }, change)
        }
        return LyricColumn(draws, bottom)
    }
}
