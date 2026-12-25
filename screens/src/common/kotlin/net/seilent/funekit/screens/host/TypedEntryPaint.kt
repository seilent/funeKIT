package net.seilent.funekit.screens.host

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import net.seilent.funekit.Case
import net.seilent.funekit.Role
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Covers
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.Word
import net.seilent.funekit.kit.fieldLine
import net.seilent.funekit.kit.motion.PanelLook
import net.seilent.funekit.kit.roleStyle
import net.seilent.funekit.kit.rolePx
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.layer
import net.seilent.funekit.kit.stack.shifted
import net.seilent.funekit.kit.word
import net.seilent.funekit.px
import net.seilent.funekit.screens.music.hub.searchFrame
import kotlin.math.ceil
import kotlin.math.min

internal class EntryInk(val text: Word, val hint: Word, val unit: Word, val textPx: Int)

private fun entryRole(): Role = Roles.listPrimary.let { Role(Tok.kb_fieldText, it.weight, Case.Mixed, it.alpha, it.tracking) }

internal fun entryInk(m: TextMeasurer, ask: TypedAsk, text: String, k: Scale, fonts: FontFamily.Resolver, density: Density, covers: Covers?): EntryInk {
    val tr = entryRole()
    val ur = Roles.listCount
    fun word(t: String, r: Role) = m.word(t, r, roleStyle(r, k, density, Ink.white), fonts, density, covers, k.board.fontHanMinPx)
    val unit = if (ask.text || ask.unit.isEmpty()) Word.none else word(ask.unit, ur)
    return EntryInk(word(text, tr), word(ask.title, tr), unit, rolePx(tr, k))
}

internal fun entryField(k: Scale, dx: Int): Edges =
    Edges(dx + px(Tok.edge, k.ppu), px(Tok.kb_fieldTop, k.ppu), dx + px(k.w - Tok.edge, k.ppu), px(Tok.kb_fieldTop + Tok.kb_fieldH, k.ppu))

internal fun DrawScope.entryPanel(
    ink: EntryInk,
    k: Scale,
    dx: Int,
    look: PanelLook,
    accent: Color,
    bare: Boolean,
    paint: Paint,
    rec: DrawRecord? = null,
    b: Bleed = Bleed(),
) {
    drawRect(Ink.bg, alpha = look.alpha * Tok.motion_sheetScrim)
    clipRect(0f, b.top.toFloat(), size.width, size.height - b.bottom) {
        layer(rec, look.alpha, paint) {
            shifted(rec, 0f, px(look.dyU, k.ppu).toFloat()) {
                drawRect(Ink.elevated, Offset(0f, b.top.toFloat()), Size(size.width, size.height - b.top - b.bottom))
                inset(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat()) {
                    val f = entryField(k, dx)
                    if (rec == null) entryText(ink, k, dx, f, accent, bare, null) else rec.on(Ink.elevated) { entryText(ink, k, dx, f, accent, bare, rec) }
                }
            }
        }
    }
}

private fun DrawScope.entryText(ink: EntryInk, k: Scale, dx: Int, f: Edges, accent: Color, bare: Boolean, rec: DrawRecord?) {
    searchFrame(f, px(Tok.searchBoxBorder, k.ppu), rec, "entry.field")
    if (bare) return
    val pad = px(Tok.searchBoxInset, k.ppu)
    val up = Metrics.ascent(ink.textPx)
    val base = (f.y0 + ((f.h - up - Metrics.descent(ink.textPx)) shr 1) + up).toFloat()
    var right = f.x1 - pad
    if (ink.unit.text.isNotEmpty()) {
        val ux = right - ink.unit.width
        word(ink.unit, ux, base, Ink.white, Roles.listCount.alpha)
        rec?.word("entry.unit", ink.unit, ux, base, Roles.listCount.alpha)
        right = min(dx + px(k.w - Tok.edge - Tok.kb_keyW, k.ppu), right - ceil(ink.unit.width).toInt()) - pad
    }
    val left = f.x0 + pad
    fieldLine(ink.text, ink.hint, left, left, right, f.y0, f.y1, base, ink.textPx, accent, k.ppu, rec, "entry", Tok.alpha_full)
}
