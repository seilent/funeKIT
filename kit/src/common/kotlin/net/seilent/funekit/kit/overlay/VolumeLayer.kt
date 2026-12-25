package net.seilent.funekit.kit.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.delay
import net.seilent.funekit.Fonts
import net.seilent.funekit.Kit
import net.seilent.funekit.Landscape
import net.seilent.funekit.Role
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.fx
import net.seilent.funekit.gen.Glyph
import net.seilent.funekit.gen.Glyphs
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.gen.TokBoard
import net.seilent.funekit.kit.Covers
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Glow
import net.seilent.funekit.kit.GlowCache
import net.seilent.funekit.kit.GlowMask
import net.seilent.funekit.kit.GlowText
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.Word
import net.seilent.funekit.kit.boxCenter
import net.seilent.funekit.kit.glyph
import net.seilent.funekit.kit.outline
import net.seilent.funekit.kit.pen64
import net.seilent.funekit.kit.pressGlow
import net.seilent.funekit.kit.proj.tiltMatrix
import net.seilent.funekit.kit.proj.tiltPoint
import net.seilent.funekit.kit.pxSize
import net.seilent.funekit.kit.rememberCovers
import net.seilent.funekit.kit.rememberLook
import net.seilent.funekit.kit.ring
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.Mark
import net.seilent.funekit.kit.word
import net.seilent.funekit.px
import net.seilent.funekit.textPx
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal interface Tilt {
    fun on(c: androidx.compose.ui.graphics.Canvas)
    fun off(c: androidx.compose.ui.graphics.Canvas)
}

private const val HALF = 2
private const val PEN = 64
private const val ARC_STEP = 24
private const val PADS = 3
private const val ALPHA_BITS = 24
private const val INK_TOP_MILLE = 1322
private const val MILLE = 1000
private const val SCRIM = "the HUD scrim darkens the whole page under it, so under the half contrast rule the page it darkens counts as ink"
private const val ON_RING = "the press disc fills the ring under the ring and its glyph, whose ink sits inside its box"
private const val UNDER_PRESS = "its press glow or press disc is drawn with it: the glow region masks its window, the disc's ink fills it"
private val FLAT = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)

enum class VolumePart { GlowPrev, GlowRing, GlowNext, GlowPlus, GlowMinus, Disc, Readout, Seek, Prev, Next, Ring, Play, Pause, Plus, Minus, Label, Number }

internal fun VolumePart.tilts(): Boolean = this != VolumePart.Number && this != VolumePart.Seek

data class VolumePlace(val scale: Float, val x: Float, val y: Float) {
    fun matrix(): DoubleArray = doubleArrayOf(scale.toDouble(), 0.0, x.toDouble(), 0.0, scale.toDouble(), y.toDouble(), 0.0, 0.0, 1.0)
}

data class VolumeShown(val place: VolumePlace, val alpha: Float)

data class VolumeText(val alpha: Float, val dx: Int)

data class VolumeDraw(
    val revision: Int,
    val scrim: Float,
    val plate: List<Double>?,
    val parts: List<VolumeShown>,
    val exit: Float,
    val exitGlow: Float,
    val left: Int,
    val cross: Boolean,
    val lines: List<VolumeText>,
    val old: List<VolumeText>,
)

class VolumeInk(
    val label: Word,
    val exit: Word,
    val number: Word,
    val numberPx: Int,
    val readout: Word,
    val artist: Word,
    val artistPx: Int,
    val title: Word,
    val titlePx: Int,
    val oldArtist: Word,
    val oldTitle: Word,
    val oldTitlePx: Int,
    val artistBase: Int,
    val titleBase: Int,
    val oldArtistBase: Int,
    val oldTitleBase: Int,
    val seekLeft: Word = Word.none,
    val seekRight: Word = Word.none,
)

class VolumeParts(val board: TokBoard.Board, val ppu: Float, val w: Float = Tok.canvasW, val landscape: Landscape? = null) {
    val minStem: Long = fx(board.minStemPx)
    private val band = volumeBand(board, landscape)
    val cx: Int get() = px(w, ppu) / HALF
    val ringY: Int get() = px(board.vol_ringY, ppu)

    fun rolePx(r: Role): Int = textPx(r.size, ppu, board.minTextPx)

    fun capMid(size: Int): Int = (size * Tok.capHeight / HALF).roundToInt()

    fun labelBase(): Int = px(board.vol_labelY, ppu) + (rolePx(Roles.volLabel) * Tok.capHeight).roundToInt()

    fun labelX(label: Word): Float = cx - label.width / HALF

    fun labelBox(label: Word): IntArray {
        val x = labelX(label)
        val b = labelBase()
        return intArrayOf((x + label.inkLeft).toInt(), (b + label.inkTop).toInt(), (x + label.inkRight).toInt(), (b + label.inkBottom).toInt())
    }

    fun exitX(exit: Word): Float = Tok.vol_exitX * ppu - (exit.inkLeft + exit.inkRight) / HALF

    fun exitBase(): Int = px(board.vol_exitY, ppu) + capMid(rolePx(Roles.volExit))

    private val plusLeft by lazy(LazyThreadSafetyMode.NONE) {
        val slot = px(Tok.vol_plus, ppu).toFloat()
        val left = outline(Glyphs.plus.path).subs.flatten().minOf { it.x }
        floor(boxCenter(Offset(cx.toFloat(), 0f), slot).x + (left - Glyphs.box / HALF) * slot / Glyphs.box).toInt()
    }

    fun numberRoom64(): Int = plusLeft * PEN - pen64(Tok.vol_numberClear, ppu) - pen64(Tok.vol_numberX, ppu)

    fun numberX(number: Word): Float = Tok.vol_numberX * ppu - number.inkLeft

    fun numberFull(): Int = textPx(band.numberSize, ppu, board.minTextPx)

    fun numberBase(size: Int): Int = px(band.numberY, ppu) + capMid(size)

    fun readoutX(readout: Word): Float = cx - readout.width / HALF

    fun readoutBase(): Int = ringY + (rolePx(Roles.overlayNumber) * Tok.adjustNumberDrop).roundToInt()

    fun seekLeftX(left: Word): Float = Tok.vol_seekX * ppu - left.inkLeft

    fun seekRightX(right: Word): Float = (w - Tok.vol_seekRight) * ppu - right.inkRight

    fun seekBase(): Int = px(band.plusY + Tok.vol_seekDrop, ppu) + capMid(rolePx(Roles.volSeek))

    fun textTop(): Int {
        val label = labelBase() - capMid(rolePx(Roles.volLabel))
        return maxOf(px(board.vol_textY, ppu), label + px(board.vol_textGap, ppu))
    }

    fun artistBase(): Int = textTop() + capMid(rolePx(Roles.volArtist))

    fun titleBase(): Int = artistBase() + px(Tok.vol_textPitch, ppu)

    fun lineRight(): Int = px(w - Tok.edge, ppu)

    fun anchor(p: VolumePart, label: IntArray? = null): Pair<Int, Int> {
        val sx = px(Tok.vol_skipX, ppu)
        return when (p) {
            VolumePart.Prev, VolumePart.GlowPrev -> cx - sx to ringY
            VolumePart.Next, VolumePart.GlowNext -> cx + sx to ringY
            VolumePart.Plus, VolumePart.GlowPlus -> cx to px(band.plusY, ppu)
            VolumePart.Minus, VolumePart.GlowMinus -> cx to px(board.vol_minusY, ppu)
            VolumePart.Label -> label?.let { (l, t, r, b) -> (l + r) / HALF to (t + b) / HALF } ?: (cx to ringY)
            else -> cx to ringY
        }
    }

    fun flat(p: VolumePart, l: VolumeLook, label: IntArray? = null): VolumePlace {
        if (p == VolumePart.Number || p == VolumePart.Readout || p == VolumePart.Seek) return VolumePlace(1f, 0f, 0f)
        val (ax, ay) = anchor(p, label)
        val x = cx + (ax - cx) * l.k - l.size * ax
        val y = ringY + (ay - ringY) * l.k - l.size * ay
        if (l.size == 1f) return VolumePlace(1f, x.roundToInt().toFloat(), y.roundToInt().toFloat())
        return VolumePlace(l.size, x, y)
    }

    fun alpha(p: VolumePart, l: VolumeLook, hud: VolumeHud): Float {
        val lit = l.group * Tok.overlayLit
        val glow = { at: VolumeHud.Hit -> if (hud.pressed() == at) l.group * l.press * Tok.overlayLit else 0f }
        return when (p) {
            VolumePart.Number -> l.number * Tok.overlayLit
            VolumePart.Play -> if (hud.playing) 0f else lit
            VolumePart.Pause -> if (hud.playing) lit else 0f
            VolumePart.Readout -> if (hud.seeking && l.seek <= 0f) l.group * Tok.overlayDim else 0f
            VolumePart.Seek -> l.seek * Tok.overlayLit
            VolumePart.GlowPrev -> glow(VolumeHud.Hit.Prev)
            VolumePart.GlowRing -> glow(VolumeHud.Hit.Ring)
            VolumePart.GlowNext -> glow(VolumeHud.Hit.Next)
            VolumePart.GlowPlus -> glow(VolumeHud.Hit.Plus)
            VolumePart.GlowMinus -> glow(VolumeHud.Hit.Minus)
            VolumePart.Disc -> if (hud.pressed() == VolumeHud.Hit.Ring) l.group * l.press * Tok.vol_discAlpha else 0f
            else -> lit
        }
    }

    fun exitAlpha(l: VolumeLook): Float = l.exit * Tok.overlayLit

    fun exitGlowAlpha(l: VolumeLook): Float = l.exit * l.exitGlow * Tok.overlayLit

    fun lineLeft(l: VolumeLook): Int = px(if (l.cross) Tok.vol_textClip else Tok.vol_textX, ppu)

    fun lineAlpha(line: VolumeLine, r: Role): Float = line.a * Tok.overlayLit * r.alpha

    fun lineDx(line: VolumeLine): Int = (line.dx * ppu).roundToInt()

    fun plate(hud: VolumeHud, k: Float): DoubleArray =
        tiltMatrix(hud.poseAt(k), 1.0, px(w, ppu) / HALF.toDouble(), px(hud.h, ppu) / HALF.toDouble(), (Tok.motion_volumeTiltEye * w * ppu).toDouble())

    fun pausePx(): Int {
        val p = px(Tok.vol_pause, ppu)
        if ((p - px(Tok.vol_ring, ppu)) and 1 == 0) return p
        return if (Tok.vol_pause * ppu < p) p - 1 else p + 1
    }

    fun playPx(): Int {
        val want = Tok.vol_pause * ppu * Tok.vol_playScale
        val p = want.roundToInt()
        if ((p - px(Tok.vol_ring, ppu)) and 1 == 0) return p
        return if (want < p) p - 1 else p + 1
    }
}

fun screenBox(pts: List<Offset>, m: DoubleArray): Rect {
    var x0 = Double.MAX_VALUE
    var y0 = Double.MAX_VALUE
    var x1 = -Double.MAX_VALUE
    var y1 = -Double.MAX_VALUE
    for (o in pts) {
        val (sx, sy) = tiltPoint(m, o.x.toDouble(), o.y.toDouble())
        x0 = minOf(x0, sx)
        y0 = minOf(y0, sy)
        x1 = maxOf(x1, sx)
        y1 = maxOf(y1, sy)
    }
    return Rect(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat())
}

private fun whole(e: Rect): IntArray = intArrayOf(floor(e.left).toInt(), floor(e.top).toInt(), ceil(e.right).toInt(), ceil(e.bottom).toInt())

fun screenBox(box: IntArray, m: DoubleArray): IntArray {
    val (l, t, r, b) = box.map { it.toFloat() }
    return whole(screenBox(listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)), m))
}

private fun glyphPoints(g: Glyph, c: Offset, slot: Int): List<Offset> {
    val q = slot / Glyphs.box
    val half = Glyphs.box / HALF
    val at = boxCenter(c, slot.toFloat())
    val pad = if (g.fill) 0f else Glyphs.stroke / HALF
    val pads = listOf(-pad, pad)
    return outline(g.path).subs.flatten().flatMap { o ->
        pads.flatMap { dx -> pads.map { dy -> Offset(at.x + (o.x + dx - half) * q, at.y + (o.y + dy - half) * q) } }
    }
}

fun VolumeParts.partPoints(p: VolumePart, ink: VolumeInk): List<Offset>? {
    fun corners(l: Float, t: Float, r: Float, b: Float) = listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b))
    fun inkOf(w: Word, x: Float, base: Int) = if (w.inked) corners(x + w.inkLeft, base + w.inkTop, x + w.inkRight, base + w.inkBottom) else null
    val (ax, ay) = anchor(p)
    val c = Offset(ax.toFloat(), ay.toFloat())
    fun circle(side: Int): List<Offset> {
        val o = boxCenter(c, side.toFloat())
        val r = side / HALF.toFloat()
        return List(ARC_STEP * HALF) { i ->
            val t = PI * i / ARC_STEP
            Offset(o.x + r * cos(t).toFloat(), o.y + r * sin(t).toFloat())
        }
    }
    fun mask(m: GlowMask?) = m?.let { corners((ax + it.x).toFloat(), (ay + it.y).toFloat(), (ax + it.x + it.image.width).toFloat(), (ay + it.y + it.image.height).toFloat()) }
    val rpx = px(Tok.vol_ring, ppu)
    val stroke = px(Tok.vol_ringStroke, ppu)
    return when (p) {
        VolumePart.Label -> inkOf(ink.label, labelX(ink.label), labelBase())
        VolumePart.Number -> inkOf(ink.number, numberX(ink.number), numberBase(ink.numberPx))
        VolumePart.Readout -> inkOf(ink.readout, readoutX(ink.readout), readoutBase())
        VolumePart.Seek -> listOfNotNull(inkOf(ink.seekLeft, seekLeftX(ink.seekLeft), seekBase()), inkOf(ink.seekRight, seekRightX(ink.seekRight), seekBase())).flatten().ifEmpty { null }
        VolumePart.Ring -> circle(rpx)
        VolumePart.Disc -> (rpx - HALF * stroke).takeIf { it > 0 }?.let { circle(it) }
        VolumePart.GlowRing -> mask(GlowCache.halo(rpx, stroke, px(Tok.vol_glowRing, ppu)))
        VolumePart.GlowPrev, VolumePart.GlowNext, VolumePart.GlowPlus, VolumePart.GlowMinus -> mask(glyphGlow(p))
        else -> glyphOf(p)?.let { (g, slot) -> glyphPoints(g, c, slot) }
    }
}

fun VolumeParts.partBox(p: VolumePart, ink: VolumeInk): IntArray? = partPoints(p, ink)?.let { whole(screenBox(it, FLAT)) }

internal class PlateBox(val r: IntArray, val flat: Boolean)

private fun noBox(): IntArray = intArrayOf(0, 0, 0, 0)

private fun unite(a: IntArray, b: IntArray): IntArray {
    val (l0, t0, r0, b0) = a
    val (l1, t1, r1, b1) = b
    if (r0 <= l0 || b0 <= t0) return b
    if (r1 <= l1 || b1 <= t1) return a
    return intArrayOf(min(l0, l1), min(t0, t1), max(r0, r1), max(b0, b1))
}

private fun wordBox(w: Word, x: Float, base: Int): IntArray =
    if (w.inked) intArrayOf((x + w.inkLeft).toInt(), (base + w.inkTop).toInt(), (x + w.inkRight).toInt(), (base + w.inkBottom).toInt()) else noBox()

internal fun VolumeParts.plateBoxes(hud: VolumeHud, ink: VolumeInk): List<PlateBox> {
    fun box(p: VolumePart): IntArray = partBox(p, ink) ?: noBox()
    val number = if (hud.seekShown) unite(box(VolumePart.Number), box(VolumePart.Seek)) else box(VolumePart.Number)
    val play = if (hud.playing) VolumePart.Pause else VolumePart.Play
    val row = listOf(VolumePart.Next, VolumePart.Ring, play).fold(box(VolumePart.Prev)) { r, p -> unite(r, box(p)) }
    val x = Tok.vol_textX * ppu
    return listOf(
        PlateBox(wordBox(ink.exit, exitX(ink.exit), exitBase()), true),
        PlateBox(number, true),
        PlateBox(box(VolumePart.Plus), false),
        PlateBox(if (hud.seeking) unite(row, box(VolumePart.Readout)) else row, false),
        PlateBox(box(VolumePart.Minus), false),
        PlateBox(box(VolumePart.Label), false),
        PlateBox(wordBox(ink.artist, x, ink.artistBase), true),
        PlateBox(wordBox(ink.title, x, ink.titleBase), true),
    )
}

private class PlateBoxes {
    private var key: List<Any>? = null
    private var boxes: List<PlateBox> = emptyList()

    fun of(v: VolumeParts, ink: VolumeInk, hud: VolumeHud): List<PlateBox> {
        val k = listOf(v, ink, hud.seekShown, hud.playing, hud.seeking)
        if (k != key) {
            boxes = v.plateBoxes(hud, ink)
            key = k
        }
        return boxes
    }
}

fun VolumeParts.drawn(hud: VolumeHud, ink: VolumeInk, now: Long): VolumeDraw? {
    if (now < 0 || !hud.visible(now)) return null
    val l = hud.look(now)
    val k = hud.tiltK(now)
    val plate = if (k != 0f) plate(hud, k).toList() else null
    val label = labelBox(ink.label)
    val still = VolumePlace(1f, 0f, 0f)
    val parts = VolumePart.entries.map { VolumeShown(if (plate == null) flat(it, l, label) else still, alpha(it, l, hud)) }
    val roles = listOf(Roles.volArtist, Roles.volTitle)
    fun texts(ls: List<VolumeLine>) = ls.zip(roles) { line, r -> VolumeText(lineAlpha(line, r), lineDx(line)) }
    return VolumeDraw(hud.revision, l.scrim * Tok.scrim_overlay_alpha, plate, parts, exitAlpha(l), exitGlowAlpha(l), lineLeft(l), l.cross, texts(l.line), texts(l.old))
}

private fun markOf(p: VolumePart): Mark = when (p) {
    VolumePart.GlowPrev, VolumePart.GlowRing, VolumePart.GlowNext, VolumePart.GlowPlus, VolumePart.GlowMinus -> Mark.Glow
    VolumePart.Disc, VolumePart.Ring -> Mark.Ring
    VolumePart.Readout, VolumePart.Seek, VolumePart.Label, VolumePart.Number -> Mark.Text
    VolumePart.Prev, VolumePart.Next, VolumePart.Play, VolumePart.Pause, VolumePart.Plus, VolumePart.Minus -> Mark.Glyph
}

private fun pressOf(p: VolumePart): VolumePart? = when (p) {
    VolumePart.Prev -> VolumePart.GlowPrev
    VolumePart.Next -> VolumePart.GlowNext
    VolumePart.Plus -> VolumePart.GlowPlus
    VolumePart.Minus -> VolumePart.GlowMinus
    VolumePart.Ring -> VolumePart.GlowRing
    VolumePart.Play, VolumePart.Pause -> VolumePart.Disc
    else -> null
}

private fun VolumeParts.record(rec: DrawRecord, p: VolumePart, ink: VolumeInk, d: VolumeDraw) {
    val (place, a) = d.parts[p.ordinal]
    if (a <= 0f) return
    val pts = partPoints(p, ink) ?: return
    val box = screenBox(pts, d.plate?.takeIf { p.tilts() }?.toDoubleArray() ?: place.matrix())
    val mark = { rec.box("volume.${p.name.lowercase()}", markOf(p), box, a) }
    val pressed = pressOf(p)?.let { d.parts[it.ordinal].alpha > 0f } == true
    when {
        p == VolumePart.Disc -> rec.skip(ON_RING, mark)
        pressed -> rec.skip(UNDER_PRESS, mark)
        else -> mark()
    }
}

fun numberFit(full: Int, room64: Int, ink64: (Int) -> Int): Int {
    var size = full
    val w = ink64(size)
    if (w > room64 && w > 0) size = size * room64 / w
    while (size > 1 && ink64(size) > room64) size--
    return size
}

class LineInk(private val m: IntArray, private val w: Int, val h: Int, val up: Int) {
    fun at(x: Int, y: Int): Boolean = x in 0 until w && y in 0 until h && m[y * w + x] != 0

    fun rows(x0: Int, x1: Int): Pair<Int, Int> {
        var top = -1
        var bottom = -1
        for (y in 0 until h) {
            if ((x0 until x1).any { at(it, y) }) {
                if (top < 0) top = y
                bottom = y
            }
        }
        return top to bottom
    }

    fun low(): Int = (h - 1 downTo 0).firstOrNull { y -> (0 until w).any { at(it, y) } } ?: -1

    fun topAt(x: Int): Int = (0 until h).firstOrNull { at(x, it) } ?: -1

    fun bottomAt(x: Int): Int = (h - 1 downTo 0).firstOrNull { at(x, it) } ?: -1
}

class VolumeLines(val artistBase: Int, val titleBase: Int, val titlePx: Int)

private class LastLines {
    var key: List<Any?> = emptyList()
    var lines: VolumeLines? = null
}

fun VolumeParts.lineInk(line: Word, size: Int, d: Density): LineInk {
    val w = px(this.w - Tok.edge + Tok.motion_volumeTextOutShift, ppu)
    val up = max(Metrics.ascent(size) + Metrics.descent(size), (INK_TOP_MILLE * size + MILLE - 1) / MILLE)
    val h = up + PADS * Metrics.descent(size) + PADS
    val img = ImageBitmap(w, h)
    if (line.inked) {
        CanvasDrawScope().draw(d, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(img), Size(w.toFloat(), h.toFloat())) {
            word(line, Tok.vol_textX * ppu, up.toFloat(), Ink.white, 1f)
        }
    }
    val pixels = IntArray(w * h)
    img.readPixels(pixels)
    return LineInk(IntArray(w * h) { pixels[it] ushr ALPHA_BITS }, w, h, up)
}

fun VolumeParts.placeLines(
    artist: LineInk,
    artistTop: Int,
    artistBottom: Int,
    labelBottom: Int,
    h: Int,
    titlePx: Int,
    title: (Int) -> LineInk,
    titleRows: (Int) -> Pair<Int, Int>,
): VolumeLines {
    val x0 = px(Tok.vol_textX, ppu)
    val x1 = lineRight()
    var g = px(Tok.vol_textClear, ppu)
    val (a0, a1) = artist.rows(x0, x1)
    val au = artist.up
    val abot = IntArray(max(0, x1))
    val ttop = IntArray(max(0, x1))
    var a = 0
    var t = 0
    fun place(size: Int): Boolean {
        val ti = title(size)
        val tu = ti.up
        val (t0, t1) = ti.rows(x0, x1)
        val low = ti.low()
        abot.fill(-1)
        ttop.fill(-1)
        for (x in x0 until x1) {
            val y = artist.bottomAt(x)
            if (y >= 0) for (u in max(x0, x - g)..min(x1 - 1, x + g)) abot[u] = max(abot[u], y)
            ttop[x] = ti.topAt(x)
        }
        fun shared(d: Int): Boolean {
            if (a0 < 0 || t0 < 0) return false
            for (y in a0..a1) {
                val ty = y - au + tu - d
                if (ty in t0..t1 && (x0 until x1).any { artist.at(it, y) && ti.at(it, ty) }) return true
            }
            return false
        }
        fun clear(d: Int): Boolean {
            if (g == 0) return !shared(d)
            for (x in x0 until x1) if (ttop[x] >= 0 && abot[x] >= 0 && ttop[x] - tu + d <= abot[x] - au + g) return false
            return true
        }
        a = artistBase()
        t = titleBase()
        var d = t - a
        if (size != titlePx || shared(d)) while (!clear(d)) d++
        val drop = if (low < 0) 0 else low - tu + 1
        val need = if (low < 0) 0 else max(0, a + d + drop - h)
        val room = max(0, a + artistTop - labelBottom - g)
        if (need <= room) {
            a -= need
            t = a + d
            return true
        }
        a -= room
        var e = 1
        while (e < d && a + e + drop <= h) {
            if ((a0 < 0 || (e + t0 - tu > a0 - au && e + t1 - tu > a1 - au)) && clear(e)) {
                t = a + e
                return true
            }
            e++
        }
        t = a + d
        return false
    }
    if (place(titlePx)) return VolumeLines(a, t, titlePx)
    var good = titlePx
    var top = titlePx
    var wa = a
    var wt = t
    var proven = false
    while (true) {
        var lo = min(titlePx, board.minTextPx.roundToInt())
        var hi = titlePx
        var lift = artistBase()
        lift -= max(0, lift + artistTop - labelBottom - g)
        while (hi - lo > 1) {
            val mid = (lo + hi) / HALF
            val (tt, tb) = titleRows(mid)
            if (lift + max(px(Tok.vol_textPitch, ppu), artistBottom - tt + g) + tb <= h) lo = mid else hi = mid
        }
        good = lo
        var bad = top
        if (!place(good)) {
            if (g == 0) break
            g--
            top = titlePx + 1
            continue
        }
        proven = true
        wa = a
        wt = t
        while (bad - good > 1) {
            val mid = (good + bad) / HALF
            if (place(mid)) {
                good = mid
                wa = a
                wt = t
            } else {
                bad = mid
            }
        }
        break
    }
    if (proven) {
        a = wa
        t = wt
    }
    return VolumeLines(a, t, good)
}

private fun TextMeasurer.volWord(v: VolumeParts, text: String, r: Role, size: Int, fonts: FontFamily.Resolver, density: Density, covers: Covers?): Word =
    word(text, r, Fonts.style(r, size, density, r.tracking * v.ppu, v.minStem).merge(TextStyle(color = Ink.white)), fonts, density, covers, v.board.fontHanMinPx)

fun TextMeasurer.volumeLines(v: VolumeParts, fonts: FontFamily.Resolver, density: Density, covers: Covers?, artist: String, title: String, h: Float): VolumeLines {
    val label = volWord(v, "volume", Roles.volLabel, v.rolePx(Roles.volLabel), fonts, density, covers)
    val a = volWord(v, artist, Roles.volArtist, v.rolePx(Roles.volArtist), fonts, density, covers)
    fun t(size: Int) = volWord(v, title, Roles.volTitle, size, fonts, density, covers)
    return v.placeLines(
        v.lineInk(a, v.rolePx(Roles.volArtist), density),
        floor(a.inkTop).toInt(),
        ceil(a.inkBottom).toInt(),
        v.labelBase() + ceil(label.inkBottom).toInt(),
        px(h, v.ppu),
        v.rolePx(Roles.volTitle),
        { size -> v.lineInk(t(size), size, density) },
        { size -> t(size).let { floor(it.inkTop).toInt() to ceil(it.inkBottom).toInt() } },
    )
}

fun TextMeasurer.volumeInk(
    hud: VolumeHud,
    v: VolumeParts,
    fonts: FontFamily.Resolver,
    density: Density,
    covers: Covers?,
    old: Pair<String, String>? = null,
    lines: VolumeLines = volumeLines(v, fonts, density, covers, hud.artist, hud.title, hud.h),
    oldLines: VolumeLines? = null,
): VolumeInk {
    fun of(text: String, r: Role, size: Int = v.rolePx(r)) = volWord(v, text, r, size, fonts, density, covers)
    val num = VolumeHud.numberText(hud.percent)
    val full = v.numberFull()
    val size = numberFit(full, v.numberRoom64()) { s -> of(num, Roles.volNumber, s).let { ((it.inkRight - it.inkLeft) * PEN).roundToInt() } }
    val label = of("volume", Roles.volLabel)
    val artist = of(hud.artist, Roles.volArtist)
    val title = of(hud.title, Roles.volTitle, lines.titlePx)
    val oldPx = oldLines?.titlePx ?: v.rolePx(Roles.volTitle)
    val ab = lines.artistBase
    val tb = lines.titleBase
    return VolumeInk(
        label = label,
        exit = of("exit", Roles.volExit),
        number = of(num, Roles.volNumber, size),
        numberPx = size,
        readout = if (hud.seeking) of(hud.readout, Roles.overlayNumber) else Word.none,
        artist = artist,
        artistPx = v.rolePx(Roles.volArtist),
        title = title,
        titlePx = lines.titlePx,
        oldArtist = old?.let { of(it.first, Roles.volArtist) } ?: Word.none,
        oldTitle = old?.let { of(it.second, Roles.volTitle, oldPx) } ?: Word.none,
        oldTitlePx = oldPx,
        artistBase = ab,
        titleBase = tb,
        oldArtistBase = oldLines?.artistBase ?: ab,
        oldTitleBase = oldLines?.titleBase ?: tb,
        seekLeft = if (hud.seekLeft.isEmpty()) Word.none else of(hud.seekLeft, Roles.volSeek),
        seekRight = if (hud.seekRight.isEmpty()) Word.none else of(hud.seekRight, Roles.volSeek),
    )
}

private fun VolumeParts.glyphOf(p: VolumePart) = when (p) {
    VolumePart.Plus, VolumePart.GlowPlus -> Glyphs.plus to px(Tok.vol_plus, ppu)
    VolumePart.Minus, VolumePart.GlowMinus -> Glyphs.minus to px(Tok.vol_minus, ppu)
    VolumePart.Prev, VolumePart.GlowPrev -> Glyphs.skipPrevious to px(Tok.vol_skip, ppu)
    VolumePart.Next, VolumePart.GlowNext -> Glyphs.skipNext to px(Tok.vol_skip, ppu)
    VolumePart.Play -> Glyphs.play to playPx()
    VolumePart.Pause -> Glyphs.pauseWide to pausePx()
    else -> null
}

fun VolumeParts.glyphGlow(p: VolumePart): GlowMask? {
    val (g, size) = glyphOf(p) ?: return null
    return GlowCache.glyph(g, size, 0, px(Tok.vol_glowSkip, ppu))
}

private fun DrawScope.volumePart(v: VolumeParts, ink: VolumeInk, p: VolumePart, a: Float) {
    if (a <= 0f) return
    val (ax, ay) = v.anchor(p)
    val c = Offset(ax.toFloat(), ay.toFloat())
    val rpx = px(Tok.vol_ring, v.ppu)
    val stroke = px(Tok.vol_ringStroke, v.ppu)
    when (p) {
        VolumePart.Ring -> ring(c, rpx.toFloat(), stroke.toFloat(), Ink.white, a)
        VolumePart.Disc -> {
            val d = rpx - HALF * stroke
            if (d > 0) ring(c, d.toFloat(), (d / HALF).toFloat(), Ink.white, a)
        }
        VolumePart.GlowRing -> GlowCache.halo(rpx, stroke, px(Tok.vol_glowRing, v.ppu))?.let { drawImage(it.image, Offset((ax + it.x).toFloat(), (ay + it.y).toFloat()), alpha = a) }
        VolumePart.GlowPrev, VolumePart.GlowNext, VolumePart.GlowPlus, VolumePart.GlowMinus ->
            v.glyphGlow(p)?.let { drawImage(it.image, Offset((ax + it.x).toFloat(), (ay + it.y).toFloat()), alpha = a) }
        VolumePart.Label -> word(ink.label, v.labelX(ink.label), v.labelBase().toFloat(), Ink.white, a)
        VolumePart.Number -> word(ink.number, v.numberX(ink.number), v.numberBase(ink.numberPx).toFloat(), Ink.white, a)
        VolumePart.Readout -> word(ink.readout, v.readoutX(ink.readout), v.readoutBase().toFloat(), Ink.white, a)
        VolumePart.Seek -> {
            word(ink.seekLeft, v.seekLeftX(ink.seekLeft), v.seekBase().toFloat(), Ink.white, a)
            word(ink.seekRight, v.seekRightX(ink.seekRight), v.seekBase().toFloat(), Ink.white, a)
        }
        else -> {
            val (g, size) = v.glyphOf(p) ?: return
            glyph(g, c, size.toFloat(), Ink.white, a)
        }
    }
}

fun DrawScope.volumePlate(hud: VolumeHud, v: VolumeParts, ink: VolumeInk, glow: Glow, now: Long, rec: DrawRecord? = null) {
    val d = v.drawn(hud, ink, now) ?: return
    volumePlate(v, ink, glow, d, rec)
}

fun DrawScope.volumePlate(v: VolumeParts, ink: VolumeInk, glow: Glow, d: VolumeDraw, rec: DrawRecord? = null, scrim: Edges? = null) {
    val sr = scrim?.let { Rect(it.x0.toFloat(), it.y0.toFloat(), it.x1.toFloat(), it.y1.toFloat()) } ?: Rect(0f, 0f, size.width, size.height)
    drawRect(Ink.black, sr.topLeft, sr.size, d.scrim)
    if (rec != null) rec.skip(SCRIM) { rec.box("volume.scrim", Mark.Bar, sr, d.scrim, Ink.black) }
    val plate = d.plate
    if (plate != null) {
        val tilt = Kit.parts.tilt(plate.map { it.toFloat() }.toFloatArray())
        val c = drawContext.canvas
        for (p in VolumePart.entries) {
            val a = d.parts[p.ordinal].alpha
            if (!p.tilts()) {
                volumePart(v, ink, p, a)
                continue
            }
            tilt.on(c)
            volumePart(v, ink, p, a)
            tilt.off(c)
        }
    } else {
        for (p in VolumePart.entries) {
            val (f, a) = d.parts[p.ordinal]
            withTransform({ translate(f.x, f.y); scale(f.scale, f.scale, Offset.Zero) }) { volumePart(v, ink, p, a) }
        }
    }
    if (rec != null) for (p in VolumePart.entries) v.record(rec, p, ink, d)
    val ex = v.exitX(ink.exit)
    val eb = v.exitBase()
    val screen = Edges(0, 0, size.width.toInt(), size.height.toInt())
    if (d.exitGlow > 0f) {
        val texts = listOf(GlowText(ink.exit, pen64(ex), eb, v.rolePx(Roles.volExit)))
        pressGlow(glow, texts, screen, v.ppu, d.exitGlow)
        if (rec != null) glow.mask(this, texts, screen, v.ppu)?.let { m ->
            rec.box("volume.exit.glow", Mark.Glow, Rect(m.x.toFloat(), m.y.toFloat(), (m.x + m.image.width).toFloat(), (m.y + m.image.height).toFloat()), d.exitGlow)
        }
    }
    word(ink.exit, ex, eb.toFloat(), Ink.white, d.exit)
    rec?.word("volume.exit", ink.exit, ex, eb.toFloat(), d.exit)
    val left = d.left.toFloat()
    val right = v.lineRight().toFloat()
    clipRect(left, 0f, right, size.height) {
        v.eachLine(ink, d) { _, w, x, _, base, _, a -> word(w, x, base.toFloat(), Ink.white, a) }
    }
    if (rec != null) rec.clip(left, 0f, right, size.height) {
        v.eachLine(ink, d) { name, w, x, _, base, _, a -> rec.word(name, w, x, base.toFloat(), a) }
    }
}

inline fun VolumeParts.eachLine(ink: VolumeInk, d: VolumeDraw, f: (name: String, word: Word, x: Float, dx: Int, base: Int, size: Int, alpha: Float) -> Unit) {
    val x = Tok.vol_textX * ppu
    val (artist, title) = d.lines
    val (oldArtist, oldTitle) = d.old
    if (d.cross) {
        f("volume.title.old", ink.oldTitle, x + oldTitle.dx, oldTitle.dx, ink.oldTitleBase, ink.oldTitlePx, oldTitle.alpha)
        f("volume.artist.old", ink.oldArtist, x + oldArtist.dx, oldArtist.dx, ink.oldArtistBase, ink.artistPx, oldArtist.alpha)
    }
    f("volume.title", ink.title, x + title.dx, title.dx, ink.titleBase, ink.titlePx, title.alpha)
    f("volume.artist", ink.artist, x + artist.dx, artist.dx, ink.artistBase, ink.artistPx, artist.alpha)
}

class VolumeDrawn {
    var parts: VolumeParts? = null
        private set
    var ink: VolumeInk? = null
        private set
    var draw: VolumeDraw? = null
        private set
    var height = 0f
        private set
    var at = 0L
        private set

    fun set(parts: VolumeParts, ink: VolumeInk, draw: VolumeDraw, height: Float, at: Long) {
        this.parts = parts
        this.ink = ink
        this.draw = draw
        this.height = height
        this.at = at
    }

    fun clear() {
        parts = null
        ink = null
        draw = null
    }
}

@Composable
fun VolumeLayer(hud: VolumeHud, s: Scale, modifier: Modifier = Modifier, scrim: Edges? = null, drawn: VolumeDrawn? = null) {
    val rev = hud.revision
    val m = rememberTextMeasurer()
    val fonts = LocalFontFamilyResolver.current
    val density = LocalDensity.current
    val covers = rememberCovers()
    val v = remember(hud.board, hud.w, hud.landscape, s.ppu) { VolumeParts(hud.board, s.ppu, hud.w, hud.landscape) }
    val glow = remember { Glow() }
    val cur = hud.artist to hud.title
    val old = hud.oldArtist to hud.oldTitle
    val last = remember { LastLines() }
    val oldLines = remember(v, density, fonts, covers, old, hud.h) {
        val key = listOf(v, density, fonts, covers, old, hud.h)
        if (old.second.isEmpty()) null else if (last.key == key) last.lines else m.volumeLines(v, fonts, density, covers, old.first, old.second, hud.h)
    }
    val lines = remember(v, density, fonts, covers, cur, hud.h) { m.volumeLines(v, fonts, density, covers, cur.first, cur.second, hud.h) }
    SideEffect {
        last.key = listOf(v, density, fonts, covers, cur, hud.h)
        last.lines = lines
    }
    val ink = remember(v, density, fonts, covers, cur, old, hud.percent, hud.seeking, hud.readout, hud.seekLeft, hud.seekRight, hud.h, lines, oldLines) {
        m.volumeInk(hud, v, fonts, density, covers, old, lines, oldLines)
    }
    var frameAt by remember { mutableLongStateOf(-1L) }
    val parts = rememberUpdatedState(v)
    val inks = rememberUpdatedState(ink)
    val boxes = remember { PlateBoxes() }
    LaunchedEffect(hud, rev) {
        while (true) {
            withFrameMillis {
                frameAt = it
                hud.tiltFrame(it)
                hud.seekFrame(it)
                if (hud.visible(it)) hud.drawn(it, parts.value) { boxes.of(parts.value, inks.value, hud) }
            }
            if (!hud.visible(frameAt)) break
            if (!hud.moving(frameAt)) {
                val w = hud.wakeAt(frameAt) ?: break
                delay(w - frameAt)
            }
        }
    }
    val look = rememberLook(hud, v, ink, covered = false) { v.drawn(hud, ink, frameAt) }
    if (drawn != null) DisposableEffect(drawn) { onDispose { drawn.clear() } }
    Canvas(modifier.pxSize(s.widthPx, s.heightPx)) {
        val d = look.value
        d?.let { volumePlate(v, ink, glow, it, scrim = scrim) }
        drawn?.let { h -> if (d == null) h.clear() else h.set(v, ink, d, size.height, Snapshot.withoutReadObservation { frameAt }) }
    }
}
