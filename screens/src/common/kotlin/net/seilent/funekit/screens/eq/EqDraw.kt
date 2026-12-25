package net.seilent.funekit.screens.eq

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import net.seilent.funekit.Scale
import net.seilent.funekit.kit.Covers
import net.seilent.funekit.kit.RowGlow
import net.seilent.funekit.kit.ThumbRect
import net.seilent.funekit.kit.pen64
import net.seilent.funekit.kit.settingMeasure
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.clipped
import net.seilent.funekit.kit.stack.shifted
import net.seilent.funekit.kit.thumb as drawThumb
import net.seilent.funekit.kit.thumbOf
import net.seilent.funekit.px
import net.seilent.funekit.screens.music.PageSideOf
import net.seilent.funekit.screens.music.pageSideOf
import net.seilent.funekit.screens.settings.RowsDraw
import net.seilent.funekit.screens.settings.SettingLook

class EqDraw(
    override val m: EqModel,
    override val s: Scale,
    val measure: EqMeasure,
    private val paneOf: () -> EqPane,
    override val accent: Color,
    override val side: PageSideOf? = null,
) : RowsDraw<EqLine, EqLook> {
    override val top: Int = px(s.board.page_contentTop, s.ppu)
    override val bottom: Int = px(s.stdContentBottom, s.stdPpu)
    override val view: Int = bottom - top
    private val inks = HashMap<EqLine, EqInk>()
    private var inked: EqPane? = null

    fun ink(r: EqLine): EqInk {
        val pane = paneOf()
        if (pane !== inked) {
            inks.clear()
            inked = pane
        }
        return inks.getOrPut(r) { pane.ink(r, measure) }
    }

    override fun keep() {
        inks.keys.retainAll((m.groups.flatMap { it.rows } + m.move?.leaves.orEmpty().map { it.row }).toSet())
    }

    override fun thumbAt(p: Int, off: Int): ThumbRect? = thumbOf(s, top, bottom, view.toLong(), m.content(p).toLong(), off.toLong())

    override fun look(p: Int, i: Int, now: Long): EqLook {
        val look = m.look(p, i, now)
        val line = m.rows(p).getOrNull(i) ?: return EqLook(look, RowEnter.Rest)
        val e = paneOf().enter(m.groups[p].name, line, now)
        if (e != RowEnter.Rest) m.poke()
        return EqLook(look, e)
    }

    override fun DrawScope.row(r: EqLine, look: EqLook, rec: DrawRecord?, name: String) {
        val k = ink(r)
        with(paneOf()) { line(r, k, look, look.look.glow?.let { RowGlow(m.glow, it) }, rec, name) }
    }

    override fun DrawScope.content(p: Int, off: Int, rec: DrawRecord?, name: String, look: (Int) -> EqLook) {
        val rows = m.rows(p)
        val tops = m.tops(p)
        clipped(rec, 0f, top.toFloat(), size.width, bottom.toFloat()) {
            for (i in rows.indices) {
                val h = ink(rows[i]).height
                val y = top + tops[i] - off
                if (y + h <= top || y >= bottom) continue
                shifted(rec, 0f, y.toFloat()) { row(rows[i], look(i), rec, "$name.row$i") }
            }
        }
    }

    override fun DrawScope.move(p: Int, off: Int, now: Long) {
        val mv = m.move
        val rows = m.rows(p)
        val tops = m.tops(p)
        if (mv?.drawn(m.clock(), m.covered()) == true) m.fade.show(m.clock())
        clipped(null, 0f, top.toFloat(), size.width, bottom.toFloat()) {
            if (mv != null) for (q in mv.leaves) moved(q.row, q.y - off, q.look, mv.leaveAlpha(q), mv.leaveX(q))
            for (i in rows.indices) moved(rows[i], (mv?.y(i) ?: tops[i]) - off, m.look(p, i, now), mv?.alpha(i) ?: 1f, mv?.x(i) ?: 0f)
        }
        val bar = thumbAt(p, off)
        (if (mv == null) bar else mv.thumb(bar))?.let { drawThumb(it, m.fade.at(now)) }
    }

    private fun DrawScope.moved(r: EqLine, y: Int, look: SettingLook, alpha: Float, x: Float) {
        if (alpha <= 0f || y + ink(r).height <= 0 || y >= view) return
        shifted(null, 0f, (top + y).toFloat()) { row(r, EqLook(look, RowEnter(alpha, pen64(x, s.ppu))), null, "") }
    }
}

fun eqDraw(
    m: EqModel,
    s: Scale,
    measurer: TextMeasurer,
    fonts: FontFamily.Resolver,
    density: Density,
    covers: Covers?,
    accent: Color,
    accentOff: Boolean,
    pane: () -> EqPane,
): EqDraw {
    val rows = settingMeasure(s, fonts, density, covers, accentOff)
    val d = EqDraw(m, s, EqMeasure(s, measurer, fonts, density, covers, rows, accent, accentOff), pane, accent, pageSideOf(measurer, fonts, s, density, covers))
    m.heightOf = { d.ink(it).height }
    m.view = d.view
    m.scale(s.ppu)
    m.thumbOf = { p, off -> d.thumbAt(p, off) }
    return d
}
