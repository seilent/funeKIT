package net.seilent.funekit.kit.np

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import net.seilent.funekit.Landscape
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.gen.TokBoard
import net.seilent.funekit.gen.TokLandscape
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.motion.Part
import net.seilent.funekit.kit.pen64
import net.seilent.funekit.kit.ringHalo
import net.seilent.funekit.kit.rolePx
import net.seilent.funekit.px
import net.seilent.funekit.textPx
import kotlin.math.max
import kotlin.math.min

const val NP_RINGS = 3
const val NP_BACK = 3
const val NP_MARK = 4
const val NP_PRESSES = 5
const val NP_HEART = NP_RINGS - 1
private const val HALF = 2f
private const val THIRD = 3f

enum class NpRingPlace { AboveBar, Units }

enum class NpWakeBand { Top, Text, Art, Times, Title, Next, Rings }

class NpRect(val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
    val w: Int get() = x1 - x0
    val h: Int get() = y1 - y0
}

data class NpDrop(val from: Int, val artist: Int, val album: Int, val art: Int, val over: Int) {
    companion object {
        val none = NpDrop(0, 0, 0, 0, 0)
    }
}

internal fun npDy(ls: Landscape): Float = ls.npArtTopLand + Tok.capHeight * Roles.npViewArtist.size - ls.npArtistYLand

class NpLayout(val s: Scale, private val place: NpRingPlace = NpRingPlace.AboveBar, private val album: Boolean = true, private val drop: NpDrop = NpDrop.none) {
    val p: Float = s.stdPpu
    private val b = s.board
    private val ls = s.landscape
    val landscape: Boolean = ls != null
    private val dy: Float = if (ls != null) npDy(ls) else 0f
    private val lift: Float = if (album && b.canvasH > TokBoard.a105.canvasH) max(0f, (TokBoard.a105.npAlbumY - TokBoard.a105.npArtistY) - (b.npAlbumY - b.npArtistY)) else 0f
    private val artDyU: Float = drop.art / p
    private val textXU: Float = ls?.npTextXLand ?: Tok.npTextX
    private val artU: Float = ls?.npArtLand ?: b.npArt
    private val artXU: Float = ls?.npArtXLand ?: Tok.npArtX
    private val artTopU: Float = ls?.npArtTopLand ?: b.npArtTop
    private val progressU: Float = ls?.npProgressYLand ?: b.npProgressY
    private val titleYU: Float = if (ls != null) ls.npTitleYLand + dy else b.npTitleY
    private val seekX0U: Float = ls?.npSeekBandX0Land ?: Tok.npSeekBandX0
    private val seekX1U: Float = ls?.npSeekBandX1Land ?: b.npSeekBandX1
    private val seekBottomU: Float = ls?.npSeekBandBottomLand ?: b.npSeekBandBottom
    val lyricX: Float = ls?.npTextXLand ?: Tok.edge
    val lyricCap: Float = if (ls != null) s.canvasW - Tok.scrollbar_width else Tok.scrollbar_x

    val backSize: Int = px(Tok.npBackRing, p)
    val backClip: NpRect = NpRect(0, 0, px(Tok.npBackRingX + Tok.npBackRing, p) + ringHalo(backSize), px(Tok.npBackRingY + Tok.npBackRing, p) + ringHalo(backSize))
    val backCx: Int = px(Tok.npBackRingX + Tok.npBackRing / HALF, p)
    val backCy: Int = px(Tok.npBackRingY + Tok.npBackRing / HALF, p)
    val backStroke: Int = px(Tok.npBackRingStroke, p)
    val backStrokeIdle: Int = px(Tok.ringStrokeIdle, p)
    val backGlyph: Int = px(Tok.npBackGlyph, p)

    val textX64: Int = pen64(textXU, p)
    val textClip: NpRect = NpRect(px(textXU, p), 0, px(if (ls != null) s.canvasW - Tok.edge else Tok.npTextRight, p), s.heightPx)
    val artistY: Int = px(if (ls != null) ls.npArtistYLand + dy else b.npArtistY - lift, p) + drop.artist
    val albumY: Int = px(if (ls != null) ls.npAlbumYLand + dy else b.npAlbumY, p) + drop.album
    val fromY: Int = px(if (ls != null) ls.npFromBaselineLand + dy else b.npFromBaseline - lift, p) + drop.from
    private val artistTop: Int = artistY - Metrics.ascent(rolePx(Roles.npViewArtist, s, p)) - drop.over
    private val fromTop: Int = fromY - Metrics.ascent(rolePx(Roles.sectionLabel, s, p))

    val artSide: Int = px(artU, p)
    val artX: Int = px(artXU, p)
    val artY: Int = px(artTopU, p) + drop.art
    val btGlyph: Int = px(Tok.npBtGlyph, p)

    val bar: NpRect = run {
        val y0 = artY + artSide + px(if (ls != null) ls.npProgressYLand - ls.npArtTopLand - ls.npArtLand else Tok.npBarGap, p)
        NpRect(artX, y0, artX + artSide, y0 + px(Tok.npBarHeight, p))
    }

    val seekBand: NpRect = NpRect(px(seekX0U, p), px(progressU, p) + drop.art, px(seekX1U, p), px(seekBottomU, p))

    val timeBase: Int = px(progressU + (ls?.npTimeBaselineLand ?: Tok.npTimeBaseline), p) + drop.art
    val timeX64: Int = pen64(artXU, p)
    val timeRight64: Int = pen64(artXU + artU, p)
    val timeWideRight64: Int = pen64(if (ls != null) (artXU + artU + textXU) / HALF else s.w - Tok.edge, p)
    val timePair64: Int = pen64(Tok.npTimePairGap, p)
    val art64: Int = pen64(artU, p)

    val titleY: Int = px(titleYU, p)
    val nextTracks: Int = (ls?.npNextCountLand ?: b.npNextCount).toInt()
    val nextX64: Int = pen64(if (ls != null) ls.npTextXLand + ls.npNextIndentLand else Tok.npTextX + Tok.npNextIndent, p)
    private val ringY: Float = ls?.npRingYLand ?: b.npRingY
    private val ringNavY: Float = if (ls != null) ls.npRingYLand - b.npRingY + b.npRingNavY else b.npRingNavY
    val ringYU: Float = if (!s.navOn) ringY else if (place == NpRingPlace.AboveBar) ringY + s.stdContentBottom - s.stdH else ringNavY
    private val navLines: Int = (if (ls != null) ls.npNextCountLand else if (s.navOn) b.npNextNavCount else b.npNextCount).toInt()
    val nextLines: Int = if (s.navOn && place == NpRingPlace.AboveBar) (0 until navLines).count { nextBaseU(it) < ringYU - Tok.npRing / HALF } else navLines

    fun nextBaseU(i: Int): Float = if (ls != null) ls.npNextBaselineLand + dy + i * ls.npNextLinePitchLand else b.npTitleY + Tok.npNextDrop + i * Tok.npNextLinePitch

    fun nextBase(i: Int): Int = px(nextBaseU(i), p)

    val titleTopU: Float = titleYU - Tok.capHeight * Roles.npViewTitle.size
    val wakeTitleX: Float = ls?.npTextXLand ?: Tok.npWakeTitleX
    val wakeTitleY: Float = titleYU + Tok.npWakeTitleDrop
    val titleBottomU: Float = nextBaseU(max(nextLines - 1, 0))

    val ringD: Int = px(Tok.npRing, p)
    val ringCy: Int = px(ringYU, p)
    val ringStroke: Int = px(Tok.npRingStroke, p)
    val ringStrokeFocused: Int = px(Tok.ringStrokeFocused, p)
    val repeatOne: Int = px(Tok.npRepeatOne, p)

    fun ringCxU(i: Int): Float = when (i) {
        0 -> ls?.npRingCx0Land ?: Tok.npRingCx0
        1 -> if (ls != null) ls.npRingCx1Land + (s.canvasW - TokLandscape.canvasW) / HALF else Tok.npRingCx1
        else -> if (ls != null) ls.npRingCx2Land + (s.canvasW - TokLandscape.canvasW) else Tok.npRingCx2
    }

    fun ringCx(i: Int): Int = px(ringCxU(i), p)

    val markX: Int = if (ls != null) px(s.canvasW - Tok.edge - Tok.npRing, p) + ringD / HALF.toInt() else artX + artSide + px(Tok.tileLGutter, p) + ringD / HALF.toInt()
    val markY: Int = if (ls != null) px(ls.npNextBaselineLand + dy, p) - (ringD + 1) / HALF.toInt() else artY + artSide - (ringD + 1) / HALF.toInt()
    private val markXU: Float = if (ls != null) s.canvasW - Tok.edge - Tok.npRing + Tok.npRing / HALF else Tok.npArtX + b.npArt + Tok.tileLGutter + Tok.npRing / HALF
    private val markYU: Float = if (ls != null) ls.npNextBaselineLand + dy - Tok.npRing / HALF else b.npArtTop + artDyU + b.npArt - Tok.npRing / HALF

    val markClip: Int = if (ls != null) px(s.canvasW - Tok.edge - Tok.npRing - Tok.statusGap, p) else textClip.x1
    val statusClip: Int = px(Tok.npStatusTop + Tok.npStatusHeight, p)

    fun backHit(x: Float, y: Float): Boolean = x < Tok.npBackRingX + Tok.npBackRing && y < Tok.npBackRingY + Tok.npBackRing

    val backRect: Rect get() = Rect(0f, 0f, Tok.npBackRingX + Tok.npBackRing, Tok.npBackRingY + Tok.npBackRing)

    fun ringRect(i: Int, bottomBand: Boolean = true): Rect {
        val c0 = ringCxU(0)
        val c1 = ringCxU(1)
        val c2 = ringCxU(NP_HEART)
        val lo = if (ls != null) max(c0 - (c1 - c0) / HALF, columnU) else c0 - (c1 - c0) / HALF
        val hi = c2 + (c2 - c1) / HALF
        val top = titleBottomU
        val bottom = if (bottomBand) min(HALF * ringYU - top, s.stdH - Tok.gesture_bottom) else HALF * ringYU - top
        val x0 = when (i) {
            0 -> lo
            1 -> max(lo, (c0 + c1) / HALF)
            else -> max(lo, (c1 + c2) / HALF)
        }
        val x1 = when (i) {
            0 -> (c0 + c1) / HALF
            1 -> (c1 + c2) / HALF
            else -> hi
        }
        return Rect(x0, top, x1, bottom)
    }

    fun ringHit(x: Float, y: Float, rings: Int, bottomBand: Boolean = true): Int {
        val o = Offset(x, y)
        val i = (0 until NP_RINGS).firstOrNull { ringRect(it, bottomBand).contains(o) } ?: return -1
        return if (i < rings) i else -1
    }

    val markRect: Rect
        get() {
            val half = Tok.npMarkHit / HALF
            return Rect(max(markXU - half, artXU + artU), markYU - half, min(markXU + half, s.w), markYU + half)
        }

    fun markHit(x: Float, y: Float): Boolean = markRect.contains(Offset(x, y))

    val titleRect: Rect get() = Rect(textXU, titleTopU, s.w - Tok.edge, titleBottomU)

    fun titleHit(x: Float, y: Float): Boolean = titleRect.contains(Offset(x, y))

    val artRect: Rect get() = Rect(artXU, artTopU + artDyU, artXU + artU, artTopU + artDyU + artU)

    fun artHit(x: Float, y: Float): Boolean = artRect.contains(Offset(x, y))

    val seekRect: Rect get() = Rect(seekX0U, progressU + artDyU, seekX1U, seekBottomU)

    fun seekHit(x: Float, y: Float): Boolean = seekRect.contains(Offset(x, y))

    fun seekAt(x: Float, durationMs: Long): Long {
        val c = x.coerceIn(artXU, artXU + artU)
        return (durationMs * ((c - artXU) / artU)).toLong()
    }

    val ringRect: NpRect = run {
        val d = px(Tok.npBackRing, p)
        val r = px(Tok.npBackRing / HALF, p)
        val side = d + r - d / HALF.toInt()
        val x0 = px(Tok.npBackRingX + Tok.npBackRing / HALF, p) - r
        val y0 = px(Tok.npBackRingY + Tok.npBackRing / HALF, p) - r
        NpRect(x0, y0, x0 + side, y0 + side)
    }

    private val columnU: Float = (artXU + artU + textXU) / HALF
    private val columnX: Int = px(columnU, p)

    fun with(d: NpDrop): NpLayout = if (d == drop) this else NpLayout(s, place, album, d)

    fun lineTop(variant: Boolean): Int = if (variant) min(artistTop, fromTop) else artistTop

    private val linesBands: Map<NpWakeBand, NpRect> = bandsOf(lineTop(false))
    private val fromBands: Map<NpWakeBand, NpRect> = bandsOf(lineTop(true))

    fun wakeBands(variant: Boolean): Map<NpWakeBand, NpRect> = if (variant) fromBands else linesBands

    private fun bandsOf(lineTop: Int): Map<NpWakeBand, NpRect> {
        val w = s.widthPx
        val h = s.heightPx
        var last = 0
        fun next(v: Int): Int {
            last = min(max(v, last), h)
            return last
        }
        if (ls != null) {
            val top = next(min(backClip.y1, lineTop))
            val ring = next(px(ringYU - Tok.npRing / HALF - Tok.npRingStroke, p))
            val title = albumCut(ls).coerceIn(top, ring)
            val next = nextCut().coerceIn(title, ring)
            val times = bar.y1.coerceIn(top, ring)
            return mapOf(
                NpWakeBand.Top to NpRect(0, 0, w, top),
                NpWakeBand.Text to NpRect(columnX, top, w, title),
                NpWakeBand.Art to NpRect(0, top, columnX, times),
                NpWakeBand.Times to NpRect(0, times, columnX, ring),
                NpWakeBand.Title to NpRect(columnX, title, w, next),
                NpWakeBand.Next to NpRect(columnX, next, w, ring),
                NpWakeBand.Rings to NpRect(0, ring, w, h),
            )
        }
        val e = intArrayOf(
            0,
            next(min(backClip.y1, lineTop)),
            next(artY),
            next(bar.y1),
            next(px((b.npProgressY + artDyU + Tok.npTimeBaseline + titleTopU) / HALF, p)),
            next(px(b.npTitleY + Tok.npNextDrop / THIRD, p)),
            next(px(ringYU - Tok.npRing / HALF - Tok.npRingStroke, p)),
            next(h),
        )
        return NpWakeBand.entries.associateWith { NpRect(0, e[it.ordinal], w, e[it.ordinal + 1]) }
    }

    fun partRects(variant: Boolean, lyrics: Boolean): Map<Part, NpRect> {
        val w = s.widthPx
        val h = s.heightPx
        val half = HALF.toInt()
        val ap = rolePx(Roles.npViewArtist, s, p)
        val lp = rolePx(Roles.npViewAlbum, s, p)
        val top = lineTop(variant)
        val mid = (artistY + Metrics.descent(ap) + albumY - Metrics.ascent(lp) + 1) / half
        var last = 0
        fun next(v: Int): Int {
            last = min(max(v, last), h)
            return last
        }
        val eTop = next(top)
        val eMid = next(mid)
        val tx = artX + artSide / half
        val rx = px((ringCxU(0) + ringCxU(1)) / HALF, p)
        val st = px(Tok.npStatusTop, p)
        val sh = px(Tok.npStatusHeight, p)
        val tp = textPx(Tok.npStatusText, p, b.minTextPx)
        val sb = st + (sh - Metrics.ascent(tp) - Metrics.descent(tp)) / half + Metrics.ascent(tp)
        val statusBottom = max(st + sh, sb + Metrics.descent(tp))
        if (ls != null) return landParts(ls, top, mid, statusBottom, tx, rx, lyrics)
        val eArt = next(artY)
        val eBar0 = next(bar.y0)
        val eBar1 = next(bar.y1)
        val eTime = next(px((b.npProgressY + artDyU + Tok.npTimeBaseline + titleTopU) / HALF, p))
        val eTitle = next(px(b.npTitleY + Tok.npNextDrop / THIRD, p))
        val eRing = next(px(ringYU - Tok.npRing / HALF - Tok.npRingStroke, p))
        val eEnd = next(h)
        fun row(y0: Int, y1: Int) = NpRect(0, y0, w, y1)
        val none = NpRect(0, 0, 0, 0)
        val out = mutableMapOf(
            Part.NpStatus to NpRect(0, 0, w, min(statusBottom, eTop)),
            Part.NpArtist to none, Part.NpAlbum to none, Part.NpIn to none, Part.NpBar to none, Part.NpTimeL to none,
            Part.NpTimeR to none, Part.NpTitle to none, Part.NpNext to none,
            Part.NpShuffle to NpRect(0, eRing, rx, eEnd),
            Part.NpRings to NpRect(rx, eRing, w, eEnd),
        )
        if (lyrics) {
            out[Part.NpTitle] = NpRect(0, min(statusBottom, eTop), w, eRing)
            return out
        }
        out[Part.NpArtist] = row(eTop, eMid)
        out[Part.NpAlbum] = row(eMid, eArt)
        out[Part.NpIn] = row(eArt, eBar0)
        out[Part.NpBar] = row(eBar0, eBar1)
        out[Part.NpTimeL] = NpRect(0, eBar1, tx, eTime)
        out[Part.NpTimeR] = NpRect(tx, eBar1, w, eTime)
        out[Part.NpTitle] = row(eTime, eTitle)
        out[Part.NpNext] = row(eTitle, eRing)
        return out
    }

    private fun landParts(l: Landscape, top: Int, mid: Int, statusBottom: Int, tx: Int, rx: Int, lyrics: Boolean): Map<Part, NpRect> {
        val w = s.widthPx
        val h = s.heightPx
        val c = columnX
        val eRing = px(ringYU - Tok.npRing / HALF - Tok.npRingStroke, p).coerceIn(0, h)
        val eTop = top.coerceIn(0, eRing)
        val eMid = mid.coerceIn(eTop, eRing)
        val eAlbum = albumCut(l).coerceIn(eMid, eRing)
        val eNext = nextCut().coerceIn(eAlbum, eRing)
        val eBar0 = bar.y0.coerceIn(eTop, eRing)
        val eTimes = bar.y1.coerceIn(eBar0, eRing)
        val none = NpRect(0, 0, 0, 0)
        val out = mutableMapOf(
            Part.NpStatus to NpRect(0, 0, w, min(statusBottom, eTop)),
            Part.NpArtist to none, Part.NpAlbum to none, Part.NpNext to none,
            Part.NpIn to NpRect(0, eTop, c, eBar0),
            Part.NpBar to NpRect(0, eBar0, c, eTimes),
            Part.NpTimeL to NpRect(0, eTimes, tx, eRing),
            Part.NpTimeR to NpRect(tx, eTimes, c, eRing),
            Part.NpTitle to NpRect(c, eTop, w, eRing),
            Part.NpShuffle to NpRect(0, eRing, rx, h),
            Part.NpRings to NpRect(rx, eRing, w, h),
        )
        if (lyrics) {
            out[Part.NpTitle] = NpRect(c, min(statusBottom, eTop), w, eRing)
            return out
        }
        out[Part.NpArtist] = NpRect(c, eTop, w, eMid)
        out[Part.NpAlbum] = NpRect(c, eMid, w, eAlbum)
        out[Part.NpTitle] = NpRect(c, eAlbum, w, eNext)
        out[Part.NpNext] = NpRect(c, eNext, w, eRing)
        return out
    }

    private fun nextCut(): Int = px(nextBaseU(0) + (nextBaseU(1) - nextBaseU(0)) / THIRD, p)

    private fun albumCut(l: Landscape): Int = px((l.npAlbumYLand + dy + titleTopU) / HALF, p)

}
