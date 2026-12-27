package net.seilent.funekit.kit.stack

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import net.seilent.funekit.Case
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.core.roundHalfUp
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Chrome
import net.seilent.funekit.kit.ChromePart
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.Word
import net.seilent.funekit.kit.cased
import net.seilent.funekit.kit.chrome
import net.seilent.funekit.kit.foot
import net.seilent.funekit.kit.motion.ContentForm
import net.seilent.funekit.kit.motion.MorphKind
import net.seilent.funekit.kit.motion.MoveEnds
import net.seilent.funekit.kit.motion.MoveForms
import net.seilent.funekit.kit.motion.MoveKind
import net.seilent.funekit.kit.motion.NpForm
import net.seilent.funekit.kit.motion.NpLeave
import net.seilent.funekit.kit.motion.lerp
import net.seilent.funekit.kit.motion.PageMove
import net.seilent.funekit.kit.motion.Part
import net.seilent.funekit.kit.motion.Prop
import net.seilent.funekit.kit.pen64
import net.seilent.funekit.kit.penPx
import net.seilent.funekit.kit.proj.M3
import net.seilent.funekit.kit.proj.camTurn
import net.seilent.funekit.kit.proj.facing
import net.seilent.funekit.kit.proj.inverse
import net.seilent.funekit.kit.proj.t6
import net.seilent.funekit.kit.proj.turn
import net.seilent.funekit.kit.quickplay.menuPeek
import net.seilent.funekit.kit.rolePx
import net.seilent.funekit.kit.sprite
import net.seilent.funekit.kit.wordBottom
import net.seilent.funekit.px
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private const val HALF = 2f
private const val MID = 2
private const val SLIDE_X = 200f
private const val SLIDE_W = 480f
private const val TAIL_STEP = 4L
private const val REACH_PAD = 2
private const val NP_LEAVE_BANDS = 9
private const val PANE_TILES = 2

class Bands(val first: Int, val y: IntArray, val dy: IntArray, val dx: Float)

class Place(val s: Float, val dx: Float, val dy: Float, val xa: Float, val ya: Float)

sealed interface Content {
    data object Rest : Content

    class Zoom(val s: Float, val origin: Offset) : Content

    class Rows(val sy: Float, val ya: Float, val dx: Float) : Content

    class Frozen(val bands: Bands) : Content

    class Lift(val bands: Bands?, val at: Place, val cut: Float?, val tail: Int = 0, val barX: Float = Float.MAX_VALUE, val lineTop: Int = -1) : Content
}

class WordSide(
    val text: String,
    val s: Float,
    val look: Float,
    val x: Float,
    val y: Float,
    val pivot: Int,
    val header: Boolean,
    val word: Word,
    val size: Float = Roles.pageHeader.size,
    val measure: ((Float) -> WordSide)? = null,
)

class TileHide(val album: Long, val ring: Boolean)

enum class NpRole { Plane, Sub, Tile, Row }

class NpBands(val form: NpLeave, val bands: List<Pair<Edges, Part>>)

class KeyTile(val reach: Int, val tile: Edges?)

class HomeMove(val items: Float, val sel: Int, val selAlpha: Float, val sub: Float, val off: Float, val watermark: Boolean = true)

interface HomePaint {
    val quickplay: Boolean

    fun peekAlpha(at: Long): Float

    fun baseline(item: Int): Float

    fun DrawScope.peek(alpha: Float, now: Long, rec: DrawRecord?)

    fun DrawScope.home(look: HomeMove, now: Long, rec: DrawRecord?)

    fun frontPane(): Edges? = null

    fun DrawScope.front(now: Long) {}

    fun DrawScope.frontPeek(alpha: Float, now: Long) {}

    fun itemWord(item: Int): Word? = null

    fun keyTile(): KeyTile? = null

    fun peekRect(): Edges? = null
}

interface PagePaint {
    val chrome: Chrome?
    val header: Word?
    val item: Int
    val grounded: Boolean
    val kind: PageKind
    val top: Int
    val bottom: Int
    val count: Int
    val scroll: Int get() = 0
    val above: Int get() = 0
    val barred: Boolean get() = true

    fun rowY(i: Int): Int

    fun DrawScope.ground(leave: Float, arrive: Float)

    fun DrawScope.row(i: Int, y: Int, now: Long, rec: DrawRecord?, name: String)

    fun wordSide(pivot: Boolean): WordSide? = null

    fun rowSide(row: Int): WordSide? = null

    fun hideRow(row: Int) {}

    val tapsRow: Boolean get() = true

    val nowPlaying: Boolean get() = false
    val queue: Boolean get() = false
    val albumCol: Boolean get() = false

    fun tileRect(album: Long): Edges? = null

    fun DrawScope.tile(album: Long, side: Float, cx: Float, cy: Float, alpha: Float, rec: DrawRecord?) {
        val h = side / HALF
        drawRect(Ink.tile, Offset(cx - h, cy - h), Size(side, side), alpha = alpha)
    }

    fun thumbRect(row: Int): Edges? = null

    fun hide(h: TileHide?) {}

    fun pivotRow(): Edges? = null

    fun lineBand(): Edges? = null

    fun DrawScope.pivotRowInk(rec: DrawRecord?) {}

    fun thumbFade(at: Long): Float = 0f

    fun DrawScope.thumb(fade: Float, rec: DrawRecord?, name: String) {}

    fun DrawScope.rest(now: Long, rec: DrawRecord?, name: String) = restRows(this@PagePaint, now, rec, name)

    fun DrawScope.content(c: Content, now: Long, rec: DrawRecord?, name: String, fade: Float = 0f) = contentRows(this@PagePaint, c, now, rec, name, fade)

    fun DrawScope.bands(b: Bands, now: Long, rec: DrawRecord?, name: String) = bandRows(this@PagePaint, b, now, rec, name)

    fun npRoles(part: Part, now: Long): Set<NpRole> = if (part == Part.NpIn || part == Part.NpOut) NP_PLANE else emptySet()

    fun DrawScope.npPart(part: Part, now: Long, rec: DrawRecord?, role: NpRole? = null) {
        if (part == Part.NpIn) content(Content.Rest, now, rec, "arrive")
        if (part == Part.NpOut) content(Content.Rest, now, rec, "leave")
    }

    fun DrawScope.npStillRing(now: Long, rec: DrawRecord?) = npPart(Part.NpRing, now, rec)

    fun npRing(): Edges? = null

    fun npLeaveBands(): NpBands? = null

    val npArtTop: Int get() = -1
    val npLinesTop: Int get() = -1
    val npHeaderRight: Int get() = -1
    val npRowsLeft: Int get() = -1
    val npLinesMid: Int get() = -1
}

fun PagePaint.rowTop(i: Int): Int = rowY(i) - scroll

fun PagePaint.clipTopPx(): Int = top - above

fun PagePaint.first(): Int {
    val t = clipTopPx()
    var lo = 0
    var hi = count
    while (lo < hi) {
        val m = (lo + hi) ushr 1
        if (rowTop(m + 1) > t) hi = m else lo = m + 1
    }
    return if (lo < count) lo else -1
}

fun PagePaint.last(): Int {
    val f = first()
    if (f < 0 || rowTop(f) >= bottom) return -1
    var lo = f
    var hi = count - 1
    while (lo < hi) {
        val m = (lo + hi + 1) ushr 1
        if (rowTop(m) < bottom) lo = m else hi = m - 1
    }
    return lo
}

fun DrawScope.restRows(p: PagePaint, now: Long, rec: DrawRecord?, name: String) {
    clipped(rec, 0f, p.clipTopPx().toFloat(), size.width, p.bottom.toFloat()) {
        val f = p.first()
        if (f >= 0) for (i in f..p.last()) with(p) { row(i, rowTop(i), now, rec, name) }
    }
}

fun DrawScope.contentRows(p: PagePaint, c: Content, now: Long, rec: DrawRecord?, name: String, fade: Float = 0f) {
    fun DrawScope.bar() {
        if (fade > 0f) with(p) { thumb(fade, rec, name) }
    }
    when (c) {
        Content.Rest -> {
            with(p) { rest(now, rec, name) }
            bar()
        }
        is Content.Zoom -> zoomed(rec, c.s, c.origin.x, c.origin.y) {
            with(p) { rest(now, rec, name) }
            bar()
        }
        is Content.Rows -> p.bandsOf(c.sy, c.ya, c.dx)?.let { with(p) { bands(it, now, rec, name) } } ?: with(p) { rest(now, rec, name) }
        is Content.Frozen -> with(p) { bands(c.bands, now, rec, name) }
        is Content.Lift -> cut(rec, c.cut) {
            val b = c.bands
            fun DrawScope.tail(y1: Float, bx: Float) {
                if (c.tail <= 0 || c.at.s == 1f) return
                clipped(rec, 0f, 0f, size.width, y1) { placed(rec, c.at) { clipped(rec, 0f, y1, bx, y1 + c.tail) { tailRows(p, y1, c.tail, now, rec, name) } } }
            }
            if (b == null) {
                placed(rec, c.at) {
                    if (c.lineTop >= 0) {
                        clipped(rec, 0f, c.lineTop.toFloat(), size.width, size.height) {
                            with(p) { rest(now, rec, name) }
                            bar()
                        }
                    } else {
                        with(p) { rest(now, rec, name) }
                        bar()
                    }
                }
                tail(p.bottom.toFloat(), min(c.barX, size.width))
            } else {
                val y0 = b.y.first().toFloat()
                val y1 = b.y.last().toFloat()
                val bx = min(c.barX, size.width)
                placed(rec, c.at) {
                    clipped(rec, 0f, y0, bx, y1) {
                        if (b.first < 0) {
                            with(p) { rest(now, rec, name) }
                        } else {
                            with(p) { bands(b, now, rec, name) }
                        }
                    }
                }
                tail(y1, bx)
                if (bx < size.width) clipped(rec, bx, y0, size.width, y1) { bar() }
            }
        }
    }
}

private fun DrawScope.cut(rec: DrawRecord?, y: Float?, block: DrawScope.() -> Unit) = if (y == null) block() else clipped(rec, 0f, 0f, size.width, y, block)

private fun DrawScope.placed(rec: DrawRecord?, at: Place, block: DrawScope.() -> Unit) {
    if (at.s == 1f) {
        shifted(rec, roundHalfUp(at.dx).toFloat(), roundHalfUp(at.dy).toFloat(), block)
    } else {
        shifted(rec, at.dx, at.dy) { zoomed(rec, at.s, at.xa, at.ya, block) }
    }
}

private fun DrawScope.tailRows(p: PagePaint, hb: Float, tail: Int, now: Long, rec: DrawRecord?, name: String) {
    val l = p.last()
    if (l < 0) return
    var i = l
    while (i < p.count && p.rowTop(i) < hb + tail) {
        if (p.rowTop(i + 1) > hb) with(p) { row(i, rowTop(i), now, rec, name) }
        i++
    }
}

fun DrawScope.bandRows(p: PagePaint, b: Bands, now: Long, rec: DrawRecord?, name: String) {
    val n = b.dy.size
    for (k in 0 until n) {
        val y0 = (b.y[k] + b.dy[k]).toFloat()
        val y1 = if (k + 1 < n) (b.y[k + 1] + b.dy[k + 1]).toFloat() else min((b.y[n] + b.dy[k]).toFloat(), size.height)
        clipped(rec, 0f, y0, size.width, y1) {
            shifted(rec, b.dx, b.dy[k].toFloat()) {
                val i = b.first + k
                with(p) { row(i, rowTop(i), now, rec, name) }
            }
        }
    }
}

fun PagePaint.bandTops(): IntArray? {
    val f = first()
    val l = last()
    if (f < 0 || l < f) return null
    val y = ArrayList<Int>()
    y += clipTopPx()
    for (r in f + 1..l) {
        val t = rowTop(r)
        if (t > y.last()) y += t
    }
    y += max(bottom, y.last() + 1)
    return y.toIntArray()
}

fun PagePaint.bandsOf(sy: Float, ya: Float, dx: Float): Bands? {
    val y = bandTops() ?: return null
    return Bands(first(), y, IntArray(y.size - 1) { roundHalfUp((1 - sy) * (ya - y[it])) }, dx)
}

fun PagePaint.bandsAt(): Bands? {
    val y = bandTops() ?: return null
    return Bands(first(), y, IntArray(y.size - 1), 0f)
}

private fun PagePaint.restBand(): IntArray = intArrayOf(clipTopPx(), max(bottom, clipTopPx() + 1))

internal fun foldWord(s: String): String = cased(cased(s, Case.Lower), Case.Upper)

fun PagePaint.bandsOrRest(): Bands = bandsAt() ?: Bands(-1, restBand(), IntArray(1), 0f)

class HomeSide(val scale: Scale, val paint: HomePaint, val off: Float)

class PageSide(val scale: Scale, val paint: PagePaint)

class Morph(val a: WordSide, val b: WordSide, val push: Boolean) {
    val word: WordSide get() = if (push) b else a
    val other: WordSide get() = if (push) a else b
}

class LeaveWord(val word: Word, val pen: Float, val base: Float, val alpha: Float)

class Fade(val word: Word, val s: Float, val x: Float, val y: Float, val a: Float)

private fun PageMove.progress(q: Prop, value: Float): Float {
    val l = span(Part.Word, q)
    return if (l != null && l.second != l.first) ((value - l.first) / (l.second - l.first)).coerceIn(0f, 1f) else 1f
}

class MoveCtx(
    val ends: MoveEnds,
    val kind: MoveKind,
    val home: HomeSide?,
    val from: PageSide?,
    val to: PageSide?,
    val rows: Boolean,
    val ya: Float,
    val word: Word?,
    val wordLook: Float,
    val item: Int,
    val zoom: Word?,
    val zoomPen: Float,
    val zoomBase: Float,
    val zoomAlpha: Float,
    val morph: Morph?,
    val morphLook: Float,
    val leaveBands: Bands? = null,
    val leaveWord: LeaveWord? = null,
    val fades: List<Fade> = emptyList(),
    val fadeAt: Long = 0L,
    val xa: Float = 0f,
    val cut: Float? = null,
    val leaveAt: Place? = null,
    val leaveCut: Float? = null,
    val leaveAnchor: Float = 0f,
    val thumbAt: Long = 0L,
    val leaveThumb: Float = 0f,
    val arriveThumb: Float = 0f,
    val leaveDx: Float = 0f,
    val face: Word? = null,
    val album: Long = NO_ALBUM,
    val tileSide: PageSide? = null,
    val barX: Float = Float.MAX_VALUE,
    val leaveBarX: Float = Float.MAX_VALUE,
    val pivotRow: Edges? = null,
    val hides: List<PageSide> = emptyList(),
    val rowHide: PageSide? = null,
    val hideRow: Int = -1,
    val rowBottom: Int = -1,
    val npBands: List<Pair<Edges, Part>> = emptyList(),
) {
    val scale: Scale? get() = (to ?: from)?.scale ?: home?.scale

    val left: Int get() = minOf(from?.scale?.left ?: Int.MAX_VALUE, to?.scale?.left ?: Int.MAX_VALUE, home?.scale?.left ?: Int.MAX_VALUE)

    val lift: Boolean get() = rows

    var tail: Int = -1
    var leaveTail: Int = -1
    var pivotLeft: Int = 0
    var pivotReach: Int = -1
    var leaveTab: Boolean = true

    fun carry(old: MoveCtx, v: PageMove, at: Long): MoveCtx {
        fun cur(p: Part, q: Prop) = v.at(p, q, at)
        val ca = cur(Part.Content, Prop.A)
        val oldTo = old.to?.paint
        val cs = cur(Part.Content, Prop.S)
        val cx = roundHalfUp(cur(Part.Content, Prop.X)).toFloat()
        val slid = old.kind == MoveKind.T2w && oldTo != null && ca > 0f
        val on = old.rows && oldTo != null && ca > 0f
        val bands = if (slid) leaveBands else if (!on || oldTo == null) null else oldTo.bandsOrRest()
        val at0 = leaveAt
        val held = if (slid && at0 != null) Place(1f, cx, 0f, at0.xa, at0.ya) else if (on) Place(cs, cx, 0f, old.xa, old.ya) else null
        val sc = scale
        val anchor = when {
            held == null || slid -> leaveAnchor
            oldTo != null && sc != null && bands != null -> PageMove.popAnchor(kind, oldTo.top, sc.heightPx, sc.stdPpu).toFloat()
            else -> 0f
        }
        val zw = old.zoom
        val zoomed = zw != null && cur(Part.Zoom, Prop.A) > 0f && cur(Part.Header, Prop.A) <= 0f
        val leave = if (zoomed && morph == null && zw != null) LeaveWord(zw, old.zoomPen, old.zoomBase, old.zoomAlpha) else leaveWord
        val om = old.morph
        val wasMorph = om != null && at < v.t0 + v.wordEnd
        val nm = morph
        val back = wasMorph && om != null && nm != null && nm.word.text == om.word.text && nm.other.text == om.other.text
        val (ws, wx, wy, wa) = listOf(Prop.S, Prop.X, Prop.Y, Prop.A).map { cur(Part.Word, it) }
        fun fade(w: Word, look: Float) = listOf(Fade(w, ws, wx, wy, look * wa))
        val gone = old.word?.takeIf { (old.kind == MoveKind.T4m || old.kind == MoveKind.T4a) && wa > 0f }
        val way = if (old.kind == MoveKind.T4m) min(v.progress(Prop.S, ws), v.progress(Prop.Y, wy)) else 0f
        val look = lerp(Roles.pivotActive.alpha, old.wordLook, 1 - way)
        val tab = gone != null && oldTo?.chrome?.let { it.pivots.getOrNull(it.active) }?.let { foldWord(it.active.text) } == foldWord(gone.text)
        val under = tab && old.kind == MoveKind.T4a && cur(Part.Pivots, Prop.A) > look * wa
        val fades = when {
            om != null && wasMorph && !back -> fade(om.word.word, old.morphLook)
            gone != null && !under -> fade(gone, look)
            else -> emptyList()
        }
        val flown = tileSide == null && old.ends.thumb && old.tileSide != null && v.has(Part.Tile, Prop.S) && cur(Part.Tile, Prop.A) > 0f
        val c = MoveCtx(
            ends.copy(morphBack = back), kind, home, from, to, rows, ya, word, wordLook, item, zoom, zoomPen, zoomBase, zoomAlpha, morph, morphLook,
            bands, leave, fades, at, xa, cut, held, if (held != null) old.cut else leaveCut, anchor,
            old.thumbAt, old.arriveThumb, old.leaveThumb, if (slid) cx else 0f,
            face, if (flown) old.album else album, if (flown) old.tileSide else tileSide, barX, if (bands != null) old.barX else leaveBarX, pivotRow, hides,
            rowHide = rowHide, hideRow = hideRow, rowBottom = rowBottom,
        )
        if (bands != null) c.leaveTail = max(old.tail, 0)
        c.leaveTab = !tab || under
        return c
    }

    companion object {
        val None = MoveCtx(MoveEnds(), MoveKind.None, null, null, null, false, 0f, null, 0f, -1, null, 0f, 0f, 0f, null, 0f)
    }
}

private fun formOf(kind: PageKind, f: MoveForms): ContentForm = when (kind) {
    PageKind.Grid -> f.content
    PageKind.Hub -> f.hubRows
    PageKind.Plain -> f.pageRows
}

private fun headerBase(s: Scale): Float = px(Tok.page_headerBaseline, s.stdPpu).toFloat() + s.headerDrop


private fun WordSide.at(drop: Int): WordSide = WordSide(text, s, look, x, y + drop, pivot, header, word, size, measure)

private fun WordSide.headerSize(): Float = if (header) size else 0f

private fun WordSide.based(base: Float): WordSide {
    if (base >= Roles.pageHeader.size) return this
    val m = measure?.invoke(base) ?: return this
    return WordSide(text, m.s, look, x, y, pivot, header, m.word, size, measure)
}

private fun stdPx(u: Float, s: Scale): Float = u * s.stdPpu

private fun whole(u: Float, ppu: Float): Float = px(u, ppu).toFloat()

private fun npZ(r: NpRole, p: Float): Float = when (r) {
    NpRole.Plane -> 0f
    NpRole.Sub -> whole(Tok.motion_depthSub, p)
    NpRole.Tile -> whole(Tok.motion_depthTile, p)
    NpRole.Row -> whole(Tok.motion_npRowZ, p)
}

fun npEnds(k: MoveKind, np: PageSide?, home: HomeSide?, form: NpForm, toHome: Boolean = false): MoveEnds {
    val p = (np?.scale ?: home?.scale)?.stdPpu ?: return MoveEnds(npForm = form)
    return MoveEnds(npForm = form, npCut = Tok.motion_npIn != NP_TURN, npHome = k == MoveKind.T8 && toHome, pxU = p)
}

private const val NP_TURN = "turn"

private val NP_PARTS = listOf(
    Part.NpStatus, Part.NpArtist, Part.NpAlbum, Part.NpIn, Part.NpBar, Part.NpTimeL, Part.NpTimeR, Part.NpTitle, Part.NpNext,
    Part.NpShuffle, Part.NpRings,
)

private val NP_PLANE = setOf(NpRole.Plane)

private fun pageOf(s: Scale, drop: Int = 0): Edges = Edges(0, -drop, s.widthPx, s.heightPx)

private fun homeBands(s: Scale, pk: Edges?): List<Edges> {
    val h = s.heightPx
    val hy = min(px(s.board.pivotTop, s.stdPpu), h)
    val cuts = listOf(0, hy, pk?.y0 ?: 0, pk?.y1 ?: 0, h).sorted()
    val out = ArrayList<Edges>()
    for (i in 0 until cuts.size - 1) {
        val y0 = cuts[i].coerceIn(0, h)
        val y1 = cuts[i + 1].coerceIn(0, h)
        if (y1 <= y0) continue
        val beside = pk != null && y0 >= pk.y0 && y1 <= pk.y1
        out += Edges(if (beside && pk != null) pk.x1 else 0, y0, s.widthPx, y1)
    }
    return out
}

private fun underBands(to: PageSide, p: Float): List<Pair<Edges, Part>> {
    val s = to.scale
    val h = s.heightPx
    val hy = min(max(px(s.board.pivotTop, p), to.paint.chrome?.headerFoot ?: 0), h)
    val pp = to.paint
    val y = if (pp.kind == PageKind.Grid) null else pp.bandsOrRest().y
    val n = (y?.size ?: 1) - 1
    val top = if (n > 0) y!![0].coerceIn(hy, h) else h
    val out = ArrayList<Pair<Edges, Part>>()
    fun band(y0: Int, y1: Int, part: Part, x0: Int = 0, x1: Int = s.widthPx) {
        if (y1 > y0 && x1 > x0) out += Edges(x0, y0, x1, y1) to part
    }
    val land = pp.npArtTop >= 0 && s.landscape != null
    if (land) {
        val lt = pp.npLinesTop.coerceIn(-s.headerDrop, top)
        val art = pp.npArtTop.coerceIn(lt, top)
        val mid = pp.npLinesMid.coerceIn(lt, art)
        band(-s.headerDrop, lt, Part.NpUHeader)
        band(lt, mid, Part.NpUHeader, 0, pp.npHeaderRight)
        band(lt, mid, Part.NpUArtist, pp.npHeaderRight)
        band(mid, art, Part.NpUHeader)
        band(art, h, Part.NpUnder, 0, pp.npRowsLeft)
        band(art, top, Part.NpUnder, pp.npRowsLeft)
    } else {
        band(-s.headerDrop, hy, Part.NpUHeader)
        var head = hy
        if (pp.npArtTop >= 0) {
            val art = pp.npArtTop.coerceIn(hy, top)
            val mid = ((px(Tok.npTextTop, p) + px(Tok.npAlbumBaseline, p)) / MID).coerceIn(hy, art)
            band(hy, mid, Part.NpUArtist)
            band(mid, art, Part.NpUHeader)
            head = art
        }
        band(head, top, Part.NpUnder)
    }
    val x0 = if (land) pp.npRowsLeft else 0
    val rows = listOf(Part.NpURow0, Part.NpURow1, Part.NpURow2, Part.NpURow3, Part.NpURows)
    for (i in 0 until n) {
        val y0 = max(y!![i], top)
        val y1 = if (i + 1 == n) h else max(y[i + 1], y0)
        band(y0, y1, rows[min(i, rows.size - 1)], x0)
    }
    return out
}

class NpEye(val d: Float, val hinge: Float, val eye: Float)

internal const val NP_OUT = "np.out"
internal const val NP_PEEK = "np.peek"
internal const val NP_PANE = "np.pane"
internal const val NP_PANE_REACH = "np.pane.reach"
internal const val NP_PEEK_CUT = "np.peek.cut"
internal const val NP_LEAVE_REACH = "np.leave.reach"
internal const val NP_HOME = "np.home"
internal const val NP_SUB = "np.sub"
internal const val NP_UNDER = "np.under."
internal const val NP_LEAVE = "np.leave"
internal const val NP_LBAND = "np.lband."
internal const val NP_PART = "np.part."
internal const val NP_RING = "np.ring"

internal fun npCam(r: Float, slide: Float, hinge: Float, d: Float, eye: Float, cx: Float, z: Float = 0f): M3? {
    if (!facing(r, hinge, d, cx - slide, z)) return null
    return M3.translate(slide, 0f) * camTurn(r, hinge, eye, d, cx - slide, z)
}

internal class CarryAt(
    val kind: MoveKind,
    val toHome: Boolean,
    val rows: Boolean,
    val bar: Float,
    val contentTop: Float = 0f,
    val bandTop: Float = 0f,
    val pivotTop: Float = 0f,
    val pivotBottom: Float = 0f,
    val xa: Float = 0f,
    val ya: Float = 0f,
    val ox: Float = 0f,
    val oy: Float = 0f,
    val ca: Float = 0f,
    val cs: Float = 1f,
    val cx: Float = 0f,
    val pa: Float = 0f,
    val px: Float = 0f,
    val py: Float = 0f,
    val under: M3? = null,
)

internal fun carryOf(x: Float, y: Float, c: CarryAt): M3? {
    if (y >= c.bar || c.kind == MoveKind.T7) return null
    if (c.kind == MoveKind.T8) {
        val inv = c.under?.inverse() ?: return null
        val w = inv.g * x + inv.h * y + inv.i
        if (!(w > 0f)) return null
        val u = (inv.a * x + inv.b * y + inv.c) / w
        val v = (inv.d * x + inv.e * y + inv.f) / w
        return M3.translate(u - x, v - y)
    }
    if (c.toHome) return null
    val content = c.ca > 0f && y >= c.contentTop
    val pivots = c.pa > 0f && y >= c.pivotTop && y < c.pivotBottom
    return when {
        content && c.rows -> if (y >= c.ya + c.cs * (c.bandTop - c.ya)) carryPart(max(c.cs, 1f), c.xa, c.ya, roundHalfUp(c.cx).toFloat(), 0f) else null
        content -> carryPart(max(c.cs, 1f), c.ox, c.oy, 0f, 0f)
        pivots -> M3.translate(-roundHalfUp(c.px).toFloat(), -roundHalfUp(c.py).toFloat())
        else -> null
    }
}

private fun carryPart(s: Float, ox: Float, oy: Float, dx: Float, dy: Float): M3 = M3(1f / s, 0f, ox - (dx + ox) / s, 0f, 1f / s, oy - (dy + oy) / s, 0f, 0f, 1f)

internal fun npFrontUnder(r: Float, x: Float, hinge: Float, d: Float, eye: Float, cx: Float): M3? {
    if (!facing(r, hinge, d, cx)) return null
    return M3.translate(roundHalfUp(x).toFloat(), 0f) * camTurn(r, hinge, eye, d, cx)
}

internal fun t8PeekEye(h: HomeSide, rect: Edges): Float {
    val hs = h.scale
    val sp = hs.stdPpu
    val w = h.paint.itemWord(0) ?: return ((rect.y0 + rect.y1) / MID).toFloat()
    val m = t6(1f, hs)
    val y = px(h.paint.baseline(0) - h.off - Tok.capHeight * Roles.homeItem.size, sp).toFloat()
    val x0 = px(hs.homeLay.textX, sp).toFloat()
    val a = roundHalfUp(m.map(x0, y).y)
    val b = roundHalfUp(m.map(x0 + penPx(pen64(w.width)), y).y)
    return ((a + b) / MID + px(Tok.motion_t8PeekEye, sp)).toFloat()
}

internal fun npPeekRect(menu: Edges, pane: Edges, src: Edges): Edges = Edges(max(max(menu.x0, pane.x1), src.x1), menu.y0, menu.x1, menu.y1)

private fun meet(a: Edges, b: Edges): Edges? = a.and(b).takeIf { it.w > 0 && it.h > 0 }

fun npEye(s: Scale, hinge: Float, eye: Float): NpEye =
    NpEye(max(1f, whole(s.perspective, s.stdPpu)), whole(hinge, s.stdPpu), roundHalfUp(eye * s.heightPx).toFloat())

private fun quad(deg: Float, e: NpEye, x: Float, y: Float, z: Float = 0f): M3 = M3.translate(roundHalfUp(x).toFloat(), roundHalfUp(y).toFloat()) * turn(deg, e.hinge, e.eye, e.d, z)

private fun barOf(p: PageSide): Float = if (p.paint.barred) p.scale.run { px(w - Tok.scrollbar_width, ppu).coerceIn(0, widthPx).toFloat() } else Float.MAX_VALUE

private fun sameHeader(a: PageSide, b: PageSide): Boolean {
    val x = a.paint.header
    val y = b.paint.header
    return x != null && y != null && x.text == y.text
}

private fun leaveHead(from: PageSide, lit: Boolean, grown: String?): LeaveWord? {
    val c = from.paint.chrome ?: return null
    val hw = from.paint.header ?: return null
    if (hw.text == grown) return null
    return LeaveWord(hw, c.headerRestX(), headerBase(from.scale), if (lit) Tok.alpha_full else c.headerAlpha)
}

private class AlbumWord(val e: MoveEnds, val word: Word?, val look: Float)

private fun albumWord(e: MoveEnds, hub: PageSide, album: PageSide, grow: Boolean, pivot: Int): AlbumWord {
    val hs = hub.scale
    val ss = album.scale
    val ch = hub.paint.chrome
    val px0 = ch?.pivotX(pivot) ?: 0f
    val py0 = px(hs.board.page_pivotBaseline, hs.ppu).toFloat() + hs.headerDrop
    val sp = rolePx(Roles.pivotActive, hs, hs.ppu).toFloat() / max(1, rolePx(Roles.albumHeader, ss, ss.stdPpu))
    val ax = album.paint.chrome?.headerRestX() ?: Tok.page_albumHeaderX * ss.stdPpu
    val ay = headerBase(ss)
    val look = album.paint.chrome?.headerAlpha ?: Roles.albumHeader.alpha
    return AlbumWord(
        e.copy(
            word = true,
            wordS0 = if (grow) sp else 1f, wordS1 = if (grow) 1f else sp,
            wordX0 = if (grow) px0 else ax, wordX1 = if (grow) ax else px0,
            wordY0 = if (grow) py0 else ay, wordY1 = if (grow) ay else py0,
        ),
        album.paint.header, look,
    )
}

private fun tileEnds(e: MoveEnds, a: Edges, b: Edges): MoveEnds = e.copy(
    tileS0 = (a.x1 - a.x0).toFloat(), tileX0 = (a.x0 + a.x1) / HALF, tileY0 = (a.y0 + a.y1) / HALF,
    tileS1 = (b.x1 - b.x0).toFloat(), tileX1 = (b.x0 + b.x1) / HALF, tileY1 = (b.y0 + b.y1) / HALF,
)

private val npHeadParts = setOf(Part.NpLHead, Part.NpLPivot, Part.NpLName)

private fun artistBands(to: PageSide): List<Pair<Edges, Part>> {
    val nb = to.paint.npLeaveBands() ?: return emptyList()
    if (nb.form != NpLeave.Detail) return emptyList()
    val s = to.scale
    val out = ArrayList<Pair<Edges, Part>>()
    var end = 0
    for ((r, part) in nb.bands) {
        if (out.any { (b, _) -> b.and(r).let { it.w > 0 && it.h > 0 } }) continue
        out += r to if (part in npHeadParts) Part.NpUnder else Part.NpURows
        end = max(end, r.y1)
    }
    if (end < s.heightPx) out += Edges(0, end, s.widthPx, s.heightPx) to Part.NpURows
    return if (out.size <= NP_LEAVE_BANDS) out else emptyList()
}

fun moveCtx(t: Turn<*>, home: HomeSide?, from: PageSide?, to: PageSide?, forms: MoveForms, npForm: NpForm = NpForm.Page): MoveCtx {
    val k = t.kind
    if (k == MoveKind.T7 || k == MoveKind.T8) {
        var ne = npEnds(k, if (k == MoveKind.T7) to else from, home, npForm, k == MoveKind.T8 && to == null)
        val nb = if (k == MoveKind.T7 && npForm == NpForm.Page) from?.paint?.npLeaveBands() else null
        val leaves = nb != null && nb.form != NpLeave.Pane && nb.bands.isNotEmpty() && nb.bands.size <= NP_LEAVE_BANDS
        if (leaves && nb != null) ne = ne.copy(npLeave = nb.form)
        val artist = if (k == MoveKind.T8 && to != null) artistBands(to) else emptyList()
        if (artist.isNotEmpty()) ne = ne.copy(npArtist = true)
        val bands = if (leaves && nb != null) nb.bands else artist
        return MoveCtx(ne, k, home, from, to, false, 0f, null, 0f, -1, null, 0f, 0f, 0f, null, 0f, npBands = bands)
    }
    val side = to ?: from ?: return MoveCtx.None
    val s = side.scale
    val leaveG = from?.paint?.grounded == true
    val arriveG = to?.paint?.grounded == true
    val toChrome = to?.paint?.chrome
    var e = MoveEnds(
        pivotX = Tok.motion_pivotInX * s.ppu,
        pivotY = Tok.motion_pivotInY * s.ppu,
        grounds = leaveG != arriveG,
        pivots = (side.paint.chrome?.count ?: 0) > 0,
        zoom = to != null && to.paint.header != null,
        rowsDx = Tok.motion_rowsDx * s.stdPpu,
        sub = Roles.homeSubtitle.alpha,
        npQueue = from != null && to != null && from.paint.nowPlaying && to.paint.queue,
        pxU = s.ppu,
        sw = s.widthPx.toFloat(),
        sh = s.heightPx.toFloat(),
        zoomX = Tok.motion_headerZoomX * s.ppu,
        zoomY = Tok.motion_headerZoomY * s.ppu + s.headerDrop,
        zoomBase = to?.let { headerBase(it.scale) } ?: 0f,
    )
    val lit = from?.paint?.chrome?.lit(Chrome.HEADER, t.at) == true
    var word: Word? = null
    var face: Word? = null
    var look = 0f
    var item = -1
    val p = if (k == MoveKind.T2) to else if (k == MoveKind.T4h) from else null
    if (p != null && home != null) {
        val t2 = k == MoveKind.T2
        val hs = home.scale
        val c = p.paint.chrome
        item = if (c != null && p.paint.header != null) p.paint.item else -1
        if (item >= 0 && c != null) {
            val ps = p.scale
            val hw = p.paint.header
            face = home.paint.itemWord(item)
            val fw = face?.let { it.inkRight - it.inkLeft } ?: 0f
            val ww = hw?.let { it.inkRight - it.inkLeft } ?: 0f
            val sm = if (fw > 0f && ww > 0f) fw / ww else rolePx(Roles.homeItem, hs, hs.stdPpu).toFloat() / rolePx(Roles.pageHeader, ps, ps.stdPpu)
            val hx = c.headerRestX()
            val hy = headerBase(ps)
            val tx = hs.homeLay.textX
            val ix = if (t2) penPx(pen64(tx, hs.stdPpu)) else tx * hs.stdPpu
            val iy = roundHalfUp((home.paint.baseline(item) - home.off) * hs.stdPpu).toFloat()
            look = if (lit && !t2) Tok.alpha_full else c.headerAlpha
            e = e.copy(
                word = true,
                wordS0 = if (t2) sm else 1f, wordS1 = if (t2) 1f else sm,
                wordX0 = if (t2) ix else hx, wordX1 = if (t2) hx else ix,
                wordY0 = if (t2) iy else hy, wordY1 = if (t2) hy else iy,
                look = if (t2) e.look else look,
            )
            word = hw
        }
        if (t2) e = e.copy(zoom = false)
    }
    if (home != null && (k == MoveKind.T2 || k == MoveKind.T2n || k == MoveKind.T2w)) e = e.copy(peek0 = home.paint.peekAlpha(t.at))
    if (k == MoveKind.T2w) e = e.copy(zoom = false, slideX = SLIDE_X / SLIDE_W * s.widthPx)
    if (home != null && (k == MoveKind.T4h || k == MoveKind.T4n)) e = e.copy(peek1 = if (home.paint.quickplay) home.scale.homeLay.peekAlpha else 0f)
    val album = t.album
    var tileSide: PageSide? = null
    var colHold = false
    var leaveWord: LeaveWord? = null
    if (from != null && to != null && (k == MoveKind.T3m || k == MoveKind.T3c || k == MoveKind.T4m)) {
        val pop = k == MoveKind.T4m
        val hub = if (pop) to else from
        val aw = albumWord(e, hub, if (pop) from else to, !pop, hub.paint.chrome?.active ?: 0)
        e = aw.e
        word = aw.word
        look = aw.look
        if (pop) e = e.copy(colBack = from.paint.albumCol)
        if (!pop) {
            e = e.copy(zoom = false)
            if (forms.wordMorph) leaveWord = leaveHead(from, lit, word?.text)
            val a = from.paint.tileRect(album)
            val b = to.paint.tileRect(album)
            if (k == MoveKind.T3m && a != null && b != null) {
                e = tileEnds(e, a, b)
                tileSide = to
            }
        }
    }
    if (from != null && to != null && (k == MoveKind.T3a || k == MoveKind.T4a)) {
        val a = from.paint.tileRect(album)
        val b = to.paint.tileRect(album)
        if (a != null && b != null) {
            e = tileEnds(e, a, b)
            tileSide = to
        }
        colHold = sameHeader(from, to)
        e = e.copy(colHold = colHold, tileBack = k == MoveKind.T4a && a != null && b != null)
        if (k == MoveKind.T3a || (colHold && !t.retarget)) e = e.copy(zoom = false)
        if (!colHold) {
            val aw = if (k == MoveKind.T3a) albumWord(e, from, to, true, 0) else albumWord(e, to, from, false, 0)
            e = aw.e
            word = aw.word
            look = aw.look
        }
    }
    var morph: Morph? = null
    var morphLook = 0f
    var pivotPush = false
    var rowHide: PageSide? = null
    var hideRow = -1
    var rowBottom = -1
    if ((k == MoveKind.T3 || k == MoveKind.T4) && forms.wordMorph && from != null && to != null) {
        val push = k == MoveKind.T3
        val rp = if (push) from else to
        val hp = if (push) to else from
        val rs = if (t.row >= 0) rp.paint.rowSide(t.row)?.takeIf { push || it.text == t.rowWord }?.at(rp.scale.headerDrop) else null
        if (push) e = e.copy(rowWord = rs?.text)
        val hs = if (rs != null) hp.paint.wordSide(false)?.at(hp.scale.headerDrop) else null
        val byRow = rs != null && hs != null && hs.header && foldWord(rs.text) == foldWord(hs.text)
        val a0 = if (byRow) (if (push) rs else hs) else from.paint.wordSide(push)?.at(from.scale.headerDrop)
        val b0 = if (byRow) (if (push) hs else rs) else to.paint.wordSide(!push)?.at(to.scale.headerDrop)
        if (a0 != null && b0 != null && (byRow || !(a0.text == b0.text && a0.header == b0.header)) && (a0.header || b0.header)) {
            val big = max(a0.headerSize(), b0.headerSize())
            val a = a0.based(big)
            val b = b0.based(big)
            val m = Morph(a, b, push)
            morph = m
            morphLook = if (!push && !byRow && lit && a.header) Tok.alpha_full else m.word.look
            if (byRow && rs != null) {
                rowHide = rp
                hideRow = t.row
                rowBottom = roundHalfUp(rs.y) + max(1, Metrics.descent(roundHalfUp(rs.s * rolePx(Roles.pageHeader, hp.scale, hp.scale.stdPpu))))
            }
            e = e.copy(
                morph = true, morphKind = if (byRow) MorphKind.Row else MorphKind.Pivot,
                morphS0 = a.s, morphS1 = b.s,
                morphX0 = a.x, morphX1 = b.x, morphY0 = a.y, morphY1 = b.y,
                morphHeaderOut = a.header, morphHeaderIn = b.header,
                zoom = e.zoom && !(push && b.header),
            )
            if (push) {
                pivotPush = !byRow
                if (byRow || !a.header) leaveWord = leaveHead(from, lit, if (byRow) null else m.word.text)
                if (!byRow) {
                    val fp = from.paint
                    var tapY = s.heightPx / HALF
                    if (fp.tapsRow && t.row >= 0 && t.row < fp.count) tapY = fp.rowTop(t.row) + (fp.rowY(t.row + 1) - fp.rowY(t.row)) / HALF
                    e = e.copy(tapX = s.widthPx / HALF, tapY = tapY)
                    val th = if (t.row >= 0) fp.thumbRect(t.row) else null
                    val tr = if (th != null) to.paint.tileRect(album) else null
                    if (th != null && tr != null) {
                        e = tileEnds(e, th, tr).copy(thumb = true)
                        tileSide = from
                    }
                }
            }
        }
    }
    leaveWord?.let { e = e.copy(lhead = true, lheadBase = it.base) }
    val parts = from?.takeIf { k == MoveKind.T4 && e.morph && e.morphKind == MorphKind.Pivot && !t.retarget && it.paint.lineBand() != null }
    if (parts != null) {
        val fs = parts.scale
        e = e.copy(
            leaveParts = true,
            leavePx = parts.paint.chrome?.let { it.pivotX(it.active) } ?: 0f,
            leavePy = (fs.board.page_pivotBaseline - Tok.capHeight * Roles.pivotActive.size / HALF) * fs.ppu,
        )
    }
    val ts = to?.scale
    val rows = to != null && to.paint.kind != PageKind.Grid && formOf(to.paint.kind, forms) != ContentForm.Rest &&
        (k == MoveKind.T2 || k == MoveKind.T2n || k == MoveKind.T3) && !pivotPush
    val ya = if (ts == null) 0f else ts.heightPx - stdPx(Tok.motion_rowsYa, ts)
    val xa = stdPx(Tok.hubEdge, s)
    if (ts != null) e = e.copy(rowsDx = stdPx(Tok.motion_rowsDx, ts))
    val cut = if (rows && ts != null && ts.navOn) px(ts.stdContentBottom, ts.stdPpu).toFloat() else null
    val zoom = if (e.zoom && toChrome != null) toChrome.header else null
    val bandsOut = ((k == MoveKind.T4h || k == MoveKind.T4n) && to == null) || (k == MoveKind.T4 && e.morph && e.morphKind == MorphKind.Row)
    val leaving = if (bandsOut && from != null && from.paint.kind != PageKind.Grid) from else null
    val leaveBands = leaving?.paint?.bandsOrRest()
    val anchor = if (leaving == null) 0f else PageMove.popAnchor(k, leaving.paint.top, leaving.scale.heightPx, leaving.scale.stdPpu).toFloat()
    val leaveAt = if (leaving != null) Place(1f, 0f, 0f, xa, anchor) else null
    val leaveCut = if (leaving != null && leaving.scale.navOn) px(leaving.scale.stdContentBottom, leaving.scale.stdPpu).toFloat() else null
    if (leaving != null) e = e.copy(leaveRows = true)
    val hides = if (tileSide != null) listOfNotNull(from, to) else emptyList()
    return MoveCtx(
        e, k, home, from, to, rows, ya, word, look, item,
        zoom, toChrome?.headerRestX() ?: 0f, to?.let { headerBase(it.scale) } ?: 0f, toChrome?.headerAlpha ?: 0f,
        morph, morphLook, leaveBands = leaveBands, leaveWord = leaveWord, xa = xa, cut = cut, leaveAt = leaveAt, leaveCut = leaveCut, leaveAnchor = anchor,
        thumbAt = t.at, leaveThumb = from?.paint?.thumbFade(t.at) ?: 0f, arriveThumb = if (to != null) 1f else 0f,
        face = face, album = album, tileSide = tileSide, barX = to?.let(::barOf) ?: Float.MAX_VALUE,
        leaveBarX = (leaving ?: parts)?.let(::barOf) ?: Float.MAX_VALUE, pivotRow = to?.paint?.pivotRow(), hides = hides,
        rowHide = rowHide, hideRow = hideRow, rowBottom = rowBottom,
    )
}

class MovePaint(private val move: PageMove) {
    var ctx: MoveCtx = MoveCtx.None
        private set
    var npForm: NpForm = NpForm.Page
    private var forms = MoveForms()
    private val layerPaint = Paint()

    fun ends(t: Turn<*>, home: HomeSide?, from: PageSide?, to: PageSide?, forms: MoveForms): MoveEnds {
        this.forms = forms
        val c = moveCtx(t, home, from, to, forms, npForm)
        for (h in ctx.hides) h.paint.hide(null)
        ctx.rowHide?.paint?.hideRow(-1)
        ctx = if (t.retarget) c.carry(ctx, move, t.at) else c
        val hide = TileHide(ctx.album, ctx.ends.thumb)
        for (h in ctx.hides) h.paint.hide(hide)
        ctx.rowHide?.paint?.hideRow(ctx.hideRow)
        return ctx.ends
    }

    fun landed() {
        for (h in ctx.hides) h.paint.hide(null)
        ctx.rowHide?.paint?.hideRow(-1)
        ctx = MoveCtx.None
    }

    private fun tailNeed(v: PageMove, hb: Int, anchor: Float, s0: Float, oy: Float): Int {
        var need = 0f
        var t = v.t0
        while (t <= v.endAt) {
            val ls = v.at(Part.Leave, Prop.S, t)
            if (ls > 0f && s0 * ls < 1f && v.at(Part.Leave, Prop.A, t) > 0f) {
                val y = ((hb - oy) / s0 - v.at(Part.Leave, Prop.Y, t) - (1 - ls) * anchor) / ls
                need = max(need, y - hb)
            }
            t += TAIL_STEP
        }
        return ceil(need).toInt()
    }

    private fun arriveTail(m: MoveCtx, forms: MoveForms): Int {
        val to = m.to ?: return 0
        val b = to.paint.bandsAt() ?: return 0
        val hb = b.y.last()
        val lift = hb - m.ya
        if (!m.rows || lift <= 0f || hb > to.scale.heightPx) return 0
        val dy = Tok.motion_rowsDy
        var need = ceil(lift * (1 - dy) / dy).toInt()
        val back = when {
            move.kind != MoveKind.T3 -> MoveKind.T4h
            move.cut && m.from?.paint?.nowPlaying != true -> MoveKind.T4
            else -> MoveKind.None
        }
        if (back != MoveKind.None) {
            val p = PageMove()
            p.start(back, 0L, MoveEnds(leaveRows = true, morph = back == MoveKind.T4, morphKind = MorphKind.Row, pxU = to.scale.ppu), forms)
            val anchor = PageMove.popAnchor(back, to.paint.top, to.scale.heightPx, to.scale.stdPpu).toFloat()
            need = max(need, tailNeed(p, hb, anchor, dy, (1 - dy) * m.ya))
        }
        return need
    }

    private fun pivotSpan(m: MoveCtx, w: Float) {
        val v = move
        var left = 0
        var right = floor(w).toInt()
        for (l in v.legs) {
            if (l.part != Part.Pivots || (l.prop != Prop.S && l.prop != Prop.X)) continue
            for (e in intArrayOf(l.delay, l.end)) {
                val t = v.t0 + e
                val s = v.at(Part.Pivots, Prop.S, t)
                val ox = v.at(Part.Pivots, Prop.PX, t)
                val x = v.at(Part.Pivots, Prop.X, t)
                left = min(left, floor(ox - (x + ox) / s).toInt() - REACH_PAD)
                right = max(right, floor(ox + (w - x - ox) / s).toInt() + REACH_PAD)
            }
        }
        m.pivotLeft = left
        m.pivotReach = right
    }

    private fun pointOf(p: Part, w: Float, h: Float, now: Long): Offset {
        val x = move.at(p, Prop.PX, now)
        val y = move.at(p, Prop.PY, now)
        return if (x == 0f && y == 0f) Offset(Tok.motion_contentX * w, Tok.motion_contentY * h) else Offset(x, y)
    }

    private fun leaveTail(m: MoveCtx): Int {
        if (m.ends.leaveParts) {
            val f = m.from ?: return 0
            val foot = f.paint.bottom
            if (f.paint.last() < 0 || foot > f.scale.heightPx) return 0
            return tailNeed(move, foot, roundHalfUp(move.at(Part.Leave, Prop.PY, move.t0)).toFloat(), 1f, 0f)
        }
        val b = m.leaveBands ?: return 0
        val held = m.leaveAt ?: return 0
        val from = m.from ?: return 0
        val hb = b.y.last()
        if (hb > from.scale.heightPx) return 0
        val oy = held.dy + (1 - held.s) * held.ya
        return tailNeed(move, hb, m.leaveAnchor, held.s, oy)
    }

    private fun DrawScope.spriteAt(rec: DrawRecord?, name: String, wd: Word, sc: Float, x: Float, y: Float, a: Float, bottom: Int) {
        val cut = wd.foot()?.let { max(bottom, ceil(y + it * sc).toInt()) } ?: bottom
        sprite(wd, sc, x, y, a, cut)
        if (rec != null) rec.clip(0f, 0f, size.width, cut.coerceIn(0, size.height.toInt()).toFloat()) { rec.move(x, y) { rec.zoom(sc, 0f, 0f) { rec.word(name, wd, 0f, 0f, a) } } }
    }

    private fun DrawScope.chromeOf(side: PageSide, leave: Boolean, m: MoveCtx, now: Long, morphing: Boolean, drawn: Boolean, rec: DrawRecord?, pivrow: Boolean = false) {
        val c = side.paint.chrome ?: return
        val v = move
        val k = v.kind
        var ha = v.at(if (leave) Part.LeaveHeader else Part.Header, Prop.A, now)
        val start = leave && m.word != null && (k == MoveKind.T4h || k == MoveKind.T4m || k == MoveKind.T3m)
        if (start && k != MoveKind.T3m) ha = 0f
        var hp = ChromePart(alpha = ha, hidden = ha <= 0f)
        val pp = if (leave) Part.LeavePivots else Part.Pivots
        val pa = v.at(pp, Prop.A, now)
        val ps = if (leave) v.at(pp, Prop.S, now) else 1f
        val pdx = v.at(pp, Prop.X, now)
        val pdy = v.at(pp, Prop.Y, now)
        val pv = if (ps == 1f) {
            ChromePart(roundHalfUp(pdx).toFloat(), roundHalfUp(pdy), pa, pa <= 0f)
        } else {
            ChromePart(alpha = pa, hidden = pa <= 0f, s = ps, ox = (1 - ps) * v.at(pp, Prop.PX, now) + pdx, oy = (1 - ps) * v.at(pp, Prop.PY, now) + pdy)
        }
        val mo = m.morph
        val sd = if (mo == null) null else if (leave) mo.a else mo.b
        val ma = v.at(Part.Word, Prop.A, now)
        if (morphing && sd != null && sd.header && (leave || k != MoveKind.T4)) {
            val a = if (drawn) 0f else ma
            hp = ChromePart(alpha = a, hidden = a <= 0f)
        }
        c.headerPart = hp
        for (i in 0 until c.count) {
            var q = pv
            if (k == MoveKind.T3m && leave) q = ChromePart(hidden = true)
            if (k == MoveKind.T4m && !leave && i == c.active && ma > 0f) q = ChromePart(q.dx, q.dy, q.alpha, true)
            if (leave && i == c.active && !m.leaveTab) q = ChromePart(hidden = true)
            if (sd != null && i == sd.pivot && (morphing || leave) && (leave || drawn || k != MoveKind.T4)) {
                val a = if (morphing && !drawn) ma else 0f
                q = ChromePart(alpha = a, hidden = a <= 0f)
            }
            if (pivrow && !leave) q = ChromePart(q.dx, q.dy, q.alpha, true)
            c.pivotParts[i] = q
        }
        chrome(c, now)
        rec?.chrome(if (leave) "leave.chrome" else "arrive.chrome", c, now, size.width.toInt())
        c.clearParts()
    }

    private fun DrawScope.restOf(side: PageSide, now: Long, rec: DrawRecord?, name: String, fade: Float = 0f) {
        val p = side.paint
        if (p.grounded) with(p) { ground(1f, 0f) }
        with(p) { content(Content.Rest, now, rec, name, fade) }
        val c = p.chrome ?: return
        chrome(c, now)
        rec?.chrome("$name.chrome", c, now, size.width.toInt())
        c.clearParts()
    }

    private fun DrawScope.npHomeAt(h: HomeSide, at: Long, now: Long) {
        with(h.paint) {
            if (quickplay) peek(peekAlpha(at), now, null)
            home(HomeMove(1f, -1, 0f, Roles.homeSubtitle.alpha, h.off, watermark = false), now, null)
        }
    }

    private fun cam(p: Part, d: Float, eye: Float, cx: Float, at: Long, z: Float = 0f): M3? {
        val v = move
        return npCam(v.at(p, Prop.R, at), roundHalfUp(v.at(p, Prop.X, at)).toFloat(), roundHalfUp(v.at(p, Prop.PX, at)).toFloat(), d, eye, cx, z)
    }

    private fun DrawScope.quadAt(rec: DrawRecord?, name: String, a: Float, t: M3?, src: Edges? = null, drop: Int = 0, block: DrawScope.() -> Unit) {
        if (a <= 0f || t == null) return
        val d = drop.toFloat()
        val bounded = a < 1f && src != null
        val m = if (rec != null || bounded) t * M3.translate(0f, d) else null
        val box = if (bounded && m != null) screenBox(m, src) else null
        if (box != null && box.isEmpty && rec == null) return
        val draw = {
            layer(null, a, layerPaint, box) {
                withTransform({
                    transform(t.compose())
                    inset(0f, d, 0f, 0f)
                }) {
                    if (src == null) block() else clipRect(src.x0.toFloat(), src.y0.toFloat(), src.x1.toFloat(), src.y1.toFloat()) { block() }
                }
            }
        }
        if (rec == null || m == null) draw() else rec.quad(name, a, m, src, draw)
    }

    private fun DrawScope.screenBox(m: M3, src: Edges): Rect? {
        val x0 = src.x0.toFloat()
        val y0 = src.y0.toFloat()
        val x1 = src.x1.toFloat()
        val y1 = src.y1.toFloat()
        if (m.g * x0 + m.h * y0 + m.i <= 0f || m.g * x1 + m.h * y0 + m.i <= 0f || m.g * x1 + m.h * y1 + m.i <= 0f || m.g * x0 + m.h * y1 + m.i <= 0f) return null
        val p0 = m.map(x0, y0)
        val p1 = m.map(x1, y0)
        val p2 = m.map(x1, y1)
        val p3 = m.map(x0, y1)
        val l = floor(min(min(p0.x, p1.x), min(p2.x, p3.x)))
        val t = floor(min(min(p0.y, p1.y), min(p2.y, p3.y)))
        val r = ceil(max(max(p0.x, p1.x), max(p2.x, p3.x)))
        val b = ceil(max(max(p0.y, p1.y), max(p2.y, p3.y)))
        val box = Rect(max(0f, l), max(0f, t), min(size.width, r), min(size.height, b))
        return if (box.isEmpty) Rect.Zero else box
    }

    private inline fun DrawScope.dropped(rec: DrawRecord?, side: PageSide, crossinline block: DrawScope.() -> Unit) {
        val x = (side.scale.left - ctx.left).toFloat()
        val y = side.scale.headerDrop.toFloat()
        if (x == 0f && y == 0f) {
            block()
            return
        }
        if (x == 0f) {
            inset(0f, y, 0f, 0f) {
                val d = this
                if (rec == null) d.block() else rec.move(0f, y) { d.block() }
            }
            return
        }
        translate(x, 0f) {
            inset(0f, y, 0f, 0f) {
                val d = this
                if (rec == null) d.block() else rec.move(x, y) { d.block() }
            }
        }
    }

    private fun npX(m: MoveCtx): Float {
        val k = move.kind
        val np = (if (k == MoveKind.T7) m.to else m.from) ?: return 0f
        return (np.scale.left - m.left).toFloat()
    }

    private fun atNp(t: M3?, nx: Float): M3? = if (nx == 0f || t == null) t else M3.translate(nx, 0f) * t * M3.translate(-nx, 0f)

    private fun onNp(t: M3?, nx: Float): M3? = if (nx == 0f || t == null) t else M3.translate(nx, 0f) * t

    private fun inD(s: Scale): Float = if (s.landscape != null) Tok.motion_t8InD * s.canvasW / Tok.canvasW else Tok.motion_t8InD

    private fun underXf(m: MoveCtx, now: Long): M3? {
        val v = move
        val s = (m.from ?: return null).scale
        val p = s.stdPpu
        val h = m.home
        val ineye = roundHalfUp(Tok.motion_t8InEye * s.heightPx).toFloat()
        return when {
            m.ends.npForm == NpForm.Front && h != null && h.paint.frontPane() != null -> {
                val x1 = px(h.scale.homeLay.qpEdge, p)
                npFrontUnder(
                    v.at(Part.NpUnder, Prop.R, now), v.at(Part.NpUnder, Prop.X, now), x1 + whole(Tok.motion_t8QpHinge, p),
                    max(1f, whole(Tok.motion_t8QpD, p)), roundHalfUp(Tok.motion_t8QpEye * s.heightPx).toFloat(), x1 + whole(Tok.motion_t8QpCam, p),
                )
            }
            m.to != null -> M3.translate(roundHalfUp(v.at(Part.NpUnder, Prop.X, now)).toFloat(), 0f) * turn(v.at(Part.NpUnder, Prop.R, now), 0f, ineye, max(1f, whole(inD(s), p)))
            else -> {
                val eye = roundHalfUp(s.board.motion_t7EyeY * s.heightPx).toFloat()
                atNp(cam(Part.NpUnder, max(1f, whole(Tok.motion_t7Persp, p)), eye, roundHalfUp(Tok.motion_t7EyeX * s.widthPx).toFloat(), now), npX(m))
            }
        }
    }

    fun carry(x: Float, y: Float, now: Long): M3? {
        val m = ctx
        val v = move
        val k = v.kind
        if (m === MoveCtx.None) return null
        val to = m.to
        val s = (to ?: m.from ?: return null).scale
        val d = s.headerDrop.toFloat()
        val ox = to?.let { (it.scale.left - m.left).toFloat() } ?: 0f
        val bar = if (s.navOn) px(s.stdContentBottom, s.stdPpu).toFloat() else Float.MAX_VALUE
        val c = if (k == MoveKind.T8) {
            CarryAt(k, true, false, bar + d, under = if (v.at(Part.NpUnder, Prop.A, now) > 0f) underXf(m, now) else null)
        } else if (to == null) {
            CarryAt(k, true, false, bar)
        } else {
            val ts = to.scale
            val top = px(ts.board.page_contentTop, ts.ppu).toFloat()
            val at = pointOf(Part.Content, ts.widthPx.toFloat(), ts.heightPx.toFloat(), now)
            CarryAt(
                k, false, m.rows, bar, top, if (to.paint.bandsAt() == null) top else to.paint.top.toFloat(),
                px(ts.board.pivotTop, ts.ppu).toFloat(), px(ts.board.pivotBottom, ts.ppu).toFloat(),
                m.xa, m.ya, at.x, at.y,
                v.at(Part.Content, Prop.A, now), v.at(Part.Content, Prop.S, now), v.at(Part.Content, Prop.X, now),
                v.at(Part.Pivots, Prop.A, now), v.at(Part.Pivots, Prop.X, now), v.at(Part.Pivots, Prop.Y, now),
            )
        }
        return if (k == MoveKind.T8) carryOf(x, y, c) else carryOf(x - ox, y - d, c)?.let { if (d == 0f && ox == 0f) it else M3.translate(ox, d) * it * M3.translate(-ox, -d) }
    }

    private fun DrawScope.npMove(m: MoveCtx, now: Long, rec: DrawRecord?) {
        val v = move
        val e = m.ends
        val np = (if (v.kind == MoveKind.T8) m.from else m.to) ?: return
        val s = np.scale
        val npPage = pageOf(s)
        val p = s.stdPpu
        val h = m.home
        val nx = npX(m)
        val w = s.widthPx.toFloat()
        val d = max(1f, whole(s.perspective, p))
        val peye = roundHalfUp(s.board.motion_t7EyeY * s.heightPx).toFloat()
        val cx = roundHalfUp(Tok.motion_t7EyeX * w).toFloat()
        val q = (h?.scale ?: s).homeLay
        val x1 = px(q.qpEdge, p)
        val x2 = px(q.qpEdge + q.qpTile + Tok.qpGutter, p)
        val side = px(q.qpTile, p)
        val key = h?.paint?.keyTile()
        val reach = key?.reach ?: 0
        val end = max(x2 + side, x1 + px(if (q.landscape) q.cols * q.qpTile + (q.cols - 1) * Tok.qpGutter else PANE_TILES * q.qpTile + Tok.qpGutter, p))
        val src = Edges(max(0, x1 - reach), 0, min(s.widthPx, end + reach), s.heightPx)
        val pane = h?.paint?.frontPane()
        val front = e.npForm == NpForm.Front && h != null && pane != null
        val pk = if (v.kind == MoveKind.T8 && m.to == null && !front) h?.paint?.peekRect() else null
        val peekR = if (front && h != null && pane != null) npPeekRect(menuPeek(h.scale, pane.x1), pane, src) else pk
        val band = if (peekR != null && pane != null && src.x1 > pane.x1) Edges(pane.x1, 0, src.x1, s.heightPx) else null
        val paneSrc = if (band != null) Edges(src.x0, src.y0, band.x0, src.y1) else src
        val g = key?.tile?.let { Edges(it.x0 - reach, it.y0 - reach, it.x1 + reach, it.y1 + reach) }
        val reachR = if (band == null || g == null || g.x1 <= band.x0) null else meet(band, Edges(band.x0, g.y0, band.x1, g.y1))
        val cuts = if (band == null || peekR == null) {
            emptyList()
        } else {
            val y0 = reachR?.y0?.coerceIn(peekR.y0, peekR.y1) ?: peekR.y1
            val y1 = reachR?.y1?.coerceIn(peekR.y0, peekR.y1) ?: peekR.y1
            listOf(meet(band, Edges(band.x0, peekR.y0, band.x1, y0)), meet(band, Edges(band.x0, y1, band.x1, peekR.y1)))
        }
        fun DrawScope.peek() {
            if (h == null || peekR == null) return
            val r = v.at(Part.NpPeek, Prop.R, now)
            val sh = M3.translate(roundHalfUp(v.at(Part.NpPeek, Prop.X, now)).toFloat(), roundHalfUp(v.at(Part.NpPeek, Prop.Y, now)).toFloat())
            val t = when {
                r == 0f -> sh
                v.kind == MoveKind.T8 && front -> sh * turn(r, x1 + whole(Tok.motion_t8PeekHinge, p), t8PeekEye(h, peekR), max(1f, whole(Tok.motion_t8PeekD, p)))
                else -> sh * turn(r, peekR.x0.toFloat(), ((peekR.y0 + peekR.y1) / MID).toFloat(), d)
            }
            val a = v.at(Part.NpPeek, Prop.A, now)
            if (pk != null) {
                quadAt(rec, NP_PEEK, a, t, pk) { with(h.paint) { peek(peekAlpha(now), now, null) } }
                return
            }
            quadAt(rec, NP_PEEK, a, t, peekR) { with(h.paint) { frontPeek(Tok.motion_quickplayAlpha, now) } }
            cuts.forEachIndexed { i, c -> if (c != null) quadAt(rec, NP_PEEK_CUT + i, a, t, c) { with(h.paint) { frontPeek(Tok.motion_quickplayAlpha, now) } } }
        }
        fun DrawScope.backRing() {
            val ring = np.paint.npRing() ?: return
            val rs = v.at(Part.NpRing, Prop.S, now).let { if (it > 0f) it else 1f }
            val rcx = ((ring.x0 + ring.x1) / MID).toFloat()
            val rcy = ((ring.y0 + ring.y1) / MID).toFloat()
            val t = M3.translate((1 - rs) * rcx + v.at(Part.NpRing, Prop.X, now), (1 - rs) * rcy + v.at(Part.NpRing, Prop.Y, now)) *
                M3.scale(rs) * turn(v.at(Part.NpRing, Prop.R, now), rcx, rcy, d)
            quadAt(rec, NP_RING, v.at(Part.NpRing, Prop.A, now), onNp(t, nx), ring) { with(np.paint) { npStillRing(now, null) } }
        }
        val roles = NpRole.entries.sortedBy { npZ(it, p) }
        if (v.kind == MoveKind.T8) {
            val out = npEye(s, Tok.motion_t8OutHinge, Tok.motion_t8OutEye)
            val oa = v.at(Part.NpOut, Prop.A, now)
            val rot = v.at(Part.NpOut, Prop.R, now)
            val drawn = np.paint.npRoles(Part.NpOut, now)
            for (r in roles) {
                if (r in drawn) quadAt(rec, NP_OUT + "." + r.name, oa, onNp(quad(rot, out, 0f, 0f, npZ(r, p)), nx), npPage) { with(np.paint) { npPart(Part.NpOut, now, null, r) } }
            }
            backRing()
            val to = m.to
            val ua = v.at(Part.NpUnder, Prop.A, now)
            when {
                front && h != null -> {
                    peek()
                    val t = underXf(m, now)
                    quadAt(rec, NP_PANE, ua, t, paneSrc) { with(h.paint) { front(now) } }
                    if (reachR != null) quadAt(rec, NP_PANE_REACH, ua, t, reachR) { with(h.paint) { front(now) } }
                }
                to != null && e.npArtist -> {
                    val t = underXf(m, now)
                    val flat = M3.translate(0f, 0f)
                    m.npBands.forEachIndexed { i, (b, part) ->
                        quadAt(rec, NP_UNDER + part.name + i, v.at(part, Prop.A, now), if (part == Part.NpURows) flat else t, b, to.scale.headerDrop) { restOf(to, now, null, "arrive") }
                    }
                }
                to != null -> {
                    val t = underXf(m, now)
                    for ((b, part) in underBands(to, p)) quadAt(rec, NP_UNDER + part.name, v.at(part, Prop.A, now), t, b, to.scale.headerDrop) { restOf(to, now, null, "arrive") }
                }
                h != null -> {
                    peek()
                    val t = underXf(m, now)
                    homeBands(h.scale, pk).forEachIndexed { i, b ->
                        quadAt(rec, NP_HOME + i, ua, t, b) { with(h.paint) { home(HomeMove(1f, -1, 0f, 0f, h.off), now, null) } }
                    }
                    quadAt(rec, NP_SUB, v.at(Part.Sub, Prop.A, now), t, pageOf(h.scale)) { with(h.paint) { home(HomeMove(0f, -1, 0f, Roles.homeSubtitle.alpha, h.off, watermark = false), now, null) } }
                }
                else -> Unit
            }
            return
        }
        val leave: DrawScope.() -> Unit = leave@{
            val lf = m.from
            if (lf != null && m.npBands.isNotEmpty()) {
                for ((b, part) in m.npBands) {
                    val t = M3.translate(roundHalfUp(v.at(part, Prop.X, now)).toFloat(), roundHalfUp(v.at(part, Prop.Y, now)).toFloat())
                    quadAt(rec, NP_LBAND + part.name, v.at(part, Prop.A, now), t, b, lf.scale.headerDrop) { restOf(lf, now, null, "leave") }
                }
                return@leave
            }
            val la = v.at(Part.NpLeave, Prop.A, now)
            val t = atNp(cam(Part.NpLeave, max(1f, whole(Tok.motion_t7PaneD, p)), peye, cx, now), nx)
            val from = m.from
            when {
                front && h != null -> {
                    quadAt(rec, NP_LEAVE, la, t, paneSrc) { with(h.paint) { front(now) } }
                    if (reachR != null) quadAt(rec, NP_LEAVE_REACH, la, t, reachR) { with(h.paint) { front(now) } }
                }
                from != null -> quadAt(rec, NP_LEAVE, la, t, pageOf(from.scale, from.scale.headerDrop), from.scale.headerDrop) { restOf(from, now, null, "leave") }
                h != null -> quadAt(rec, NP_LEAVE, la, t, pageOf(h.scale)) { npHomeAt(h, v.t0, now) }
                else -> Unit
            }
            peek()
        }
        val opaque = e.npForm == NpForm.Page
        if (opaque) leave()
        val pd = max(1f, whole(Tok.motion_t7Persp, p))
        val held = NP_PARTS.map { np.paint.npRoles(it, now) }
        for (r in roles) {
            val camIn = onNp(cam(Part.NpIn, pd, peye, cx, now, npZ(r, p)), nx)
            NP_PARTS.forEachIndexed { i, part ->
                if (r in held[i]) quadAt(rec, NP_PART + part.name + "." + r.name, v.at(part, Prop.A, now), camIn, npPage) { with(np.paint) { npPart(part, now, null, r) } }
            }
        }
        backRing()
        if (!opaque) leave()
    }

    private fun leaveAt(held: Place, anchor: Float, now: Long): Place {
        val v = move
        val ls = v.at(Part.Leave, Prop.S, now)
        val lx = roundHalfUp(v.at(Part.Leave, Prop.X, now)).toFloat()
        val ly = v.at(Part.Leave, Prop.Y, now)
        if (ls == 1f && lx == 0f && ly == 0f) return held
        val ix = lx + (1 - ls) * held.xa
        val iy = ly + (1 - ls) * anchor
        val hs = held.s
        return Place(hs * ls, held.dx + (1 - hs) * held.xa + hs * ix, held.dy + (1 - hs) * held.ya + hs * iy, 0f, 0f)
    }

    private fun DrawScope.slide(m: MoveCtx, now: Long, rec: DrawRecord?) {
        val v = move
        val h = m.home
        val ha = v.at(Part.Home, Prop.A, now)
        if (h != null && ha > 0f) {
            layer(rec, ha, layerPaint) {
                shifted(rec, roundHalfUp(v.at(Part.Home, Prop.X, now)).toFloat(), 0f) {
                    with(h.paint) {
                        peek(v.at(Part.Peek, Prop.A, now), now, rec)
                        home(HomeMove(1f, -1, 0f, m.ends.sub, h.off), now, rec)
                    }
                }
            }
        }
        val to = m.to
        val ca = v.at(Part.Content, Prop.A, now)
        if (to != null && ca > 0f) {
            layer(rec, ca, layerPaint) {
                shifted(rec, roundHalfUp(v.at(Part.Content, Prop.X, now)).toFloat(), 0f) { dropped(rec, to) { restOf(to, now, rec, "arrive", m.arriveThumb) } }
            }
        }
    }

    private fun DrawScope.leaving(rec: DrawRecord?, dx: Float, block: DrawScope.() -> Unit) =
        if (dx == 0f) block() else clipped(rec, 0f, 0f, size.width, size.height) { shifted(rec, dx, 0f, block) }

    fun DrawScope.drawMove(now: Long, rec: DrawRecord?) {
        val m = ctx
        val v = move
        val k = v.kind
        if (k == MoveKind.T7 || k == MoveKind.T8) {
            npMove(m, now, rec)
            return
        }
        val s = m.scale ?: return
        if (k == MoveKind.T2w) {
            slide(m, now, rec)
            return
        }
        if (m.tail < 0) m.tail = arriveTail(m, forms)
        if (m.leaveTail < 0) m.leaveTail = leaveTail(m)
        val from = m.from
        val to = m.to
        val leaveG = from?.paint?.grounded == true
        val arriveG = to?.paint?.grounded == true
        var lg = if (leaveG) v.at(Part.LeaveGround, Prop.A, now) else 0f
        val ag = if (!arriveG || (leaveG && !v.has(Part.Ground, Prop.A))) 0f else v.at(Part.Ground, Prop.A, now)
        if (leaveG && arriveG && !v.has(Part.Ground, Prop.A)) lg = 1f
        val grounder = if (arriveG) to else if (leaveG) from else null
        if (grounder != null) leaving(rec, if (grounder === from) m.leaveDx else 0f) { dropped(rec, grounder) { with(grounder.paint) { ground(lg, ag) } } }
        val la = v.at(Part.Leave, Prop.A, now)
        val line = from?.paint?.lineBand()
        val lineOn = line != null && m.leaveAt == null && (m.ends.leaveParts || v.at(Part.Leave, Prop.S, now) == 1f)
        if (from != null && la > 0f) {
            val lb = m.leaveBands
            val held = m.leaveAt
            val ls = v.at(Part.Leave, Prop.S, now)
            layer(rec, la, layerPaint) {
                dropped(rec, from) {
                    val c = if (held != null) {
                        Content.Lift(lb, leaveAt(held, m.leaveAnchor, now), m.leaveCut, m.leaveTail, m.leaveBarX)
                    } else {
                        val o = pointOf(Part.Leave, size.width, size.height, now)
                        val at = Place(ls, o.x - o.x * ls, o.y - o.y * ls + v.at(Part.Leave, Prop.Y, now), 0f, 0f)
                        Content.Lift(null, at, null, if (m.ends.leaveParts) m.leaveTail else 0, m.leaveBarX, if (lineOn && line != null) line.y1 else -1)
                    }
                    with(from.paint) { content(c, now, rec, "leave", m.leaveThumb) }
                }
            }
        }
        val lpa = if (lineOn) v.at(Part.LeavePivots, Prop.A, now) else 0f
        if (from != null && line != null && lpa > 0f) {
            layer(rec, lpa, layerPaint) {
                dropped(rec, from) {
                    val sc = v.at(Part.LeavePivots, Prop.S, now)
                    val ox = (1 - sc) * v.at(Part.LeavePivots, Prop.PX, now) + v.at(Part.LeavePivots, Prop.X, now)
                    val oy = (1 - sc) * v.at(Part.LeavePivots, Prop.PY, now) + v.at(Part.LeavePivots, Prop.Y, now)
                    placed(rec, Place(sc, ox, oy, 0f, 0f)) {
                        clipped(rec, line.x0.toFloat(), line.y0.toFloat(), line.x1.toFloat(), line.y1.toFloat()) { with(from.paint) { rest(now, rec, "leave.line") } }
                    }
                }
            }
        }
        val mo = m.morph
        val morphing = mo != null && now < v.t0 + v.wordEnd
        val wa = if (mo != null) m.morphLook * v.at(Part.Word, Prop.A, now) else 0f
        val drawn = morphing && wa > 0f
        if (from != null) leaving(rec, m.leaveDx) { dropped(rec, from) { chromeOf(from, true, m, now, morphing, drawn, rec) } }
        val hs = m.home
        if (hs != null && (from == null || to == null)) {
            val look = HomeMove(v.at(Part.Home, Prop.A, now), if (m.word != null) m.item else -1, if (to == null) v.at(Part.Look, Prop.A, now) else 0f, v.at(Part.Sub, Prop.A, now), hs.off)
            with(hs.paint) {
                peek(v.at(Part.Peek, Prop.A, now), now, rec)
                home(look, now, rec)
            }
        }
        val ca = v.at(Part.Content, Prop.A, now)
        val pr = m.pivotRow
        val pivrow = to != null && pr != null && v.has(Part.Pivots, Prop.S)
        val pva = if (pivrow) v.at(Part.Pivots, Prop.A, now) else 0f
        if (m.ends.thumb) tileOf(m, now, rec)
        if (to != null && ca > 0f) {
            val cs = v.at(Part.Content, Prop.S, now)
            val cx = roundHalfUp(v.at(Part.Content, Prop.X, now)).toFloat()
            val image = k == MoveKind.T3z
            layer(rec, ca, layerPaint) {
                dropped(rec, to) {
                    val c = if (m.rows) {
                        Content.Lift(to.paint.bandsOrRest(), Place(cs, cx + (1 - cs) * m.xa, (1 - cs) * m.ya, 0f, 0f), m.cut, m.tail, m.barX)
                    } else {
                        val o = pointOf(Part.Content, size.width, size.height, now)
                        val aline = to.paint.lineBand()
                        val acut = pva > 0f && aline != null && !image && cs == 1f && v.at(Part.Content, Prop.Y, now) == 0f
                        Content.Lift(null, Place(cs, o.x - o.x * cs, o.y - o.y * cs + v.at(Part.Content, Prop.Y, now), 0f, 0f), if (cs > 1f && to.scale.navOn) px(to.scale.stdContentBottom, to.scale.stdPpu).toFloat() else null, lineTop = if (acut && aline != null) aline.y1 else -1)
                    }
                    if (image) {
                        placed(rec, c.at) {
                            val d = to.scale.headerDrop.toFloat()
                            drawRect(Ink.bg, Offset(0f, -d), Size(size.width, size.height + d))
                            if (to.paint.grounded) with(to.paint) { ground(1f, 0f) }
                        }
                    }
                    with(to.paint) { content(c, now, rec, "arrive", m.arriveThumb) }
                }
            }
        }
        if (!m.ends.thumb) tileOf(m, now, rec)
        val tc = to?.paint?.chrome
        if (pivrow && m.pivotReach < 0) pivotSpan(m, size.width)
        if (to != null && pr != null && tc != null && pva > 0f) {
            val lx = min(pr.x0, m.pivotLeft).toFloat()
            val rx = max(pr.x1, m.pivotReach).toFloat()
            val sc = v.at(Part.Pivots, Prop.S, now)
            val px = v.at(Part.Pivots, Prop.PX, now)
            val py = v.at(Part.Pivots, Prop.PY, now)
            layer(rec, pva, layerPaint) {
                dropped(rec, to) {
                    placed(rec, Place(sc, px - px * sc + v.at(Part.Pivots, Prop.X, now), py - py * sc, 0f, 0f)) {
                        clipped(rec, lx, pr.y0.toFloat(), rx, pr.y1.toFloat()) {
                            tc.headerPart = ChromePart(hidden = true)
                            chrome(tc, now, lx, rx)
                            rec?.chrome("pivrow.chrome", tc, now, size.width.toInt())
                            tc.clearParts()
                            with(to.paint) { pivotRowInk(rec) }
                        }
                    }
                }
            }
        }
        if (to != null) dropped(rec, to) { chromeOf(to, false, m, now, morphing, drawn, rec, pivrow) }
        val hext = (px(s.board.pivotTop, s.stdPpu) - px(Tok.page_headerBaseline, s.stdPpu)).toFloat()
        if (mo != null && morphing && drawn) {
            val sc = v.at(Part.Word, Prop.S, now)
            val y = v.at(Part.Word, Prop.Y, now)
            var bottom = if (!mo.push && m.rowBottom >= 0) m.rowBottom else wordBottom(s, y, sc, v.progress(Prop.S, sc), mo.b.header)
            val tabs = v.at(Part.Pivots, Prop.A, now)
            if (to != null && mo.b.header && !pivrow && tabs > 0f) {
                val ts = to.scale
                val top = Metrics.capTop(px(ts.board.page_pivotBaseline, ts.ppu), rolePx(Roles.pivotActive, ts)) - ceil(ts.ppu).toInt()
                bottom = min(bottom, top + ts.headerDrop + roundHalfUp(v.at(Part.Pivots, Prop.Y, now)))
            }
            spriteAt(rec, "morph", mo.word.word, sc, v.at(Part.Word, Prop.X, now), y, wa, bottom)
        }
        if (to != null && mo != null && !mo.push && !morphing && m.ends.morphKind == MorphKind.Row) {
            val r = mo.b
            val ra = r.look * ca
            if (ra > 0f) spriteAt(rec, "row", r.word, r.s, r.x, r.y, ra, size.height.toInt())
        }
        val span = max(1, Tok.motion_leave.toInt())
        val e = (now - m.fadeAt).coerceIn(0L, span.toLong())
        for ((i, f) in m.fades.withIndex()) {
            val a = f.a * (1 - e.toFloat() / span)
            if (a > 0f) spriteAt(rec, if (i == 0) "fade.leave" else "fade.arrive", f.word, f.s, f.x, f.y, a, roundHalfUp(f.y + hext * f.s))
        }
        val wd = m.word
        if (mo == null && wd != null && v.at(Part.Word, Prop.A, now) > 0f) wordOf(m, wd, s, now, rec)
        val lw = m.leaveWord
        if (lw != null && v.at(Part.LeaveWord, Prop.A, now) > 0f) {
            val sc = v.at(Part.LeaveWord, Prop.S, now)
            val px = v.at(Part.LeaveWord, Prop.PX, now)
            val py = v.at(Part.LeaveWord, Prop.PY, now)
            val x = px + (lw.pen - px) * sc + v.at(Part.LeaveWord, Prop.X, now)
            val y = py + (lw.base - py) * sc + v.at(Part.LeaveWord, Prop.Y, now)
            spriteAt(rec, "leave.zoom", lw.word, sc, x, y, lw.alpha * v.at(Part.LeaveWord, Prop.A, now), roundHalfUp(y + hext * sc))
        }
        val zw = m.zoom
        if (zw != null && v.at(Part.Zoom, Prop.A, now) > 0f && v.at(Part.Header, Prop.A, now) <= 0f) {
            val sc = v.at(Part.Zoom, Prop.S, now)
            val px = v.at(Part.Zoom, Prop.PX, now)
            val py = v.at(Part.Zoom, Prop.PY, now)
            val y = py + (m.zoomBase - py) * sc
            spriteAt(rec, "zoom", zw, sc, px + (m.zoomPen - px) * sc, y, m.zoomAlpha * v.at(Part.Zoom, Prop.A, now), roundHalfUp(y + hext * sc))
        }
    }

    private fun DrawScope.tileOf(m: MoveCtx, now: Long, rec: DrawRecord?) {
        val ts = m.tileSide ?: return
        val v = move
        val a = v.at(Part.Tile, Prop.A, now)
        if (a > 0f) dropped(rec, ts) { with(ts.paint) { tile(m.album, v.at(Part.Tile, Prop.S, now), v.at(Part.Tile, Prop.X, now), v.at(Part.Tile, Prop.Y, now), a, rec) } }
    }

    private fun DrawScope.wordOf(m: MoveCtx, wd: Word, s: Scale, now: Long, rec: DrawRecord?) {
        val v = move
        val k = v.kind
        val sc = v.at(Part.Word, Prop.S, now)
        val y = v.at(Part.Word, Prop.Y, now)
        val wx = v.at(Part.Word, Prop.X, now)
        val p = min(v.progress(Prop.S, sc), v.progress(Prop.Y, y))
        var look = m.wordLook
        if (k == MoveKind.T3m || k == MoveKind.T3c || k == MoveKind.T4m) look = lerp(Roles.pivotActive.alpha, look, if (k == MoveKind.T4m) 1 - p else p)
        val a = look * v.at(Part.Word, Prop.A, now) * (1 - v.at(Part.Look, Prop.A, now))
        val bottom = wordBottom(s, y, sc, p, k == MoveKind.T2 || k == MoveKind.T3m)
        val fw = m.face
        val faceA = if (fw != null && v.has(Part.Word, Prop.S)) v.at(Part.Face, Prop.A, now) else 0f
        val l = v.span(Part.Word, Prop.S)
        val itemS = if (l == null) 0f else if (k == MoveKind.T2) l.first else l.second
        val fa = a * faceA
        val faced = fw != null && faceA > 0f && itemS > 0f
        if (faced && fw != null) spriteAt(rec, "face", fw, sc / itemS, wx, y, fa, bottom)
        val wl = if (!faced) a else if (faceA >= 1f) 0f else a * (1 - faceA) / (1 - fa)
        if (!faced || wl > 0f) spriteAt(rec, "word", wd, sc, wx, y, wl, bottom)
    }
}
