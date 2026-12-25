package net.seilent.funekit.kit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import net.seilent.funekit.BidiBase
import net.seilent.funekit.Kit
import net.seilent.funekit.Role
import net.seilent.funekit.Scale
import net.seilent.funekit.fx
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.px
import net.seilent.funekit.px64

private const val HALF = 2
private const val PEN = 64

class BoxInk(val lines: List<Word>, val rtl: Boolean, val x64: Int, private val ups: List<Int>) {
    fun base(t: Edges, i: Int): Int = t.y1 - ups[i]

    fun x(w: Word): Float = penPx(if (rtl) x64 - pen64(w.width) else x64)
}

object Tiles {
    fun inner(t: Edges, ppu: Float): Edges {
        val g = px(Tok.boxInset + Tok.boxLine / HALF, ppu)
        return Edges(t.x0 + g, t.y0 + g, t.x1 - g, t.y1 - g)
    }

    private val captionBase = fx(Tok.boxInset) + fx(Tok.boxCaptionBase)
    private val captionPitch = fx(Tok.boxCaptionPitch)
    private val libSize = fx(Tok.type_boxCaptionLib_size)

    fun pitch(role: Role): Long = captionPitch * fx(role.size) / libSize

    internal fun up(role: Role, under: Int, ppu: Float): Int = px64(captionBase + under * pitch(role), fx(ppu))

    fun line(t: Edges, ppu: Float): List<Edges> = Rows.insetRing(t, Tok.boxInset, Tok.boxLine, ppu)
}

fun boxInk(m: TextMeasurer, fonts: FontFamily.Resolver, name: String, role: Role, style: TextStyle, t: Edges, lines: Int, ppu: Float, density: Density, covers: Covers?, hanMinPx: Float): BoxInk {
    val text = cased(name, role)
    val rtl = text.isNotEmpty() && !Kit.host.text.para(text, BidiBase.DEFAULT_LTR).baseLtr()
    val inset64 = pen64(Tok.boxInset + Tok.boxCaptionX, ppu)
    val inner = Tiles.inner(t, ppu)
    val x64 = if (rtl) t.x1 * PEN - inset64 else t.x0 * PEN + inset64
    if (text.isEmpty() || lines <= 0) return BoxInk(emptyList(), rtl, x64, emptyList())
    val avail = if (rtl) x64 - inner.x0 * PEN else inner.x1 * PEN - x64
    val base = if (rtl) BidiBase.RTL else BidiBase.LTR
    val w = textWidth(role, style, fonts, density, covers, hanMinPx, base, true)
    val rows = wrapRanges(text, avail, lines) { b, e -> if (e > b) pen64(w(text.substring(b, e))) else 0 }
    val words = rows.mapIndexed { i, r -> m.word(text.substring(r.first, if (i == rows.lastIndex) text.length else r.second), role, style, fonts, density, covers, hanMinPx, base) }
    val even = BoxInk(words, rtl, x64, List(words.size) { Tiles.up(role, words.lastIndex - it, ppu) })
    val bases = m.liftLines(words.mapIndexed { i, r -> InkLine(r, style, even.x(r), even.base(t, i)) }, inner.x0, inner.x1, role, fonts, density, covers, hanMinPx, base)
    return BoxInk(words, rtl, x64, bases.map { t.y1 - it })
}

private fun DrawScope.fill(e: Edges, alpha: Float, color: Color = Ink.white) =
    drawRect(color, Offset(e.x0.toFloat(), e.y0.toFloat()), Size(e.w.toFloat(), e.h.toFloat()), alpha)

fun DrawScope.boxTile(t: Edges, ink: BoxInk, role: Role, ppu: Float) {
    Tiles.line(t, ppu).forEach { fill(it, Tok.boxLineAlpha) }
    if (ink.lines.isEmpty()) return
    val inner = Tiles.inner(t, ppu)
    clipRect(inner.x0.toFloat(), inner.y0.toFloat(), inner.x1.toFloat(), inner.y1.toFloat()) {
        ink.lines.forEachIndexed { i, w ->
            word(w, ink.x(w), ink.base(t, i).toFloat(), Ink.white, role.alpha)
        }
    }
}

fun DrawScope.artTile(t: Edges, art: ImageBitmap?, box: BoxInk?, role: Role, border: Int, s: Scale) {
    when {
        art != null -> drawImage(art, dstOffset = IntOffset(t.x0, t.y0), dstSize = IntSize(t.w, t.h))
        box != null -> boxTile(t, box, role, s.stdPpu)
        else -> fill(t, 1f, Ink.tile)
    }
    if (border > 0) Rows.ringRects(t, border).forEach { fill(it, 1f) }
}
