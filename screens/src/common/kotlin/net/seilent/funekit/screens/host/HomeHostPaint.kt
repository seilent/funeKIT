package net.seilent.funekit.screens.host

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Word
import net.seilent.funekit.kit.home.HomeGeo
import net.seilent.funekit.kit.home.HomeInk
import net.seilent.funekit.kit.home.HomeLook
import net.seilent.funekit.kit.home.HomeMenu
import net.seilent.funekit.kit.home.homeMenu
import net.seilent.funekit.kit.home.homeRingRect
import net.seilent.funekit.kit.proj.qpProjection
import net.seilent.funekit.kit.quickplay.QpBoxes
import net.seilent.funekit.kit.quickplay.QpInk
import net.seilent.funekit.kit.quickplay.QpLayout
import net.seilent.funekit.kit.quickplay.QuickplayState
import net.seilent.funekit.kit.quickplay.layered
import net.seilent.funekit.kit.quickplay.qpFront
import net.seilent.funekit.kit.quickplay.qpMenu
import net.seilent.funekit.kit.quickplay.qpOff
import net.seilent.funekit.kit.quickplay.qpPanel
import net.seilent.funekit.kit.quickplay.qpPeekWords
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.HomeMove
import net.seilent.funekit.kit.stack.HomePaint
import net.seilent.funekit.kit.stack.KeyTile
import net.seilent.funekit.kit.touch.ListTouch
import net.seilent.funekit.px
import kotlin.math.min

private const val PEEK_GROW = 2

class LauncherHomePaint(
    private val geo: HomeGeo,
    private val ink: HomeInk,
    private val menu: HomeMenu,
    private val ringLit: Boolean,
    private val qpLayout: QpLayout,
    private val qpWords: QpInk,
    private val qp: QuickplayState,
    private val qpBox: QpBoxes,
    private val qpTouch: ListTouch,
    override val quickplay: Boolean = true,
    private val homeOff: () -> Float = { 0f },
) : HomePaint {
    override fun peekAlpha(at: Long): Float = if (quickplay) qpLayout.lay.peekAlpha * menu.peek(at) else 0f

    override fun baseline(item: Int): Float = geo.baseline(item)

    override fun itemWord(item: Int): Word? = ink.names.getOrNull(item)

    override fun frontPane(): Edges = Edges(0, 0, qpLayout.panelPx, geo.s.heightPx)

    override fun peekRect(): Edges? {
        if (!quickplay) return null
        val s = geo.s
        val b = projectedBounds(Edges(0, qpLayout.bandTop, qpLayout.panelPx, qpLayout.bandBottom(0f)), qpProjection(0f, s), PEEK_GROW).and(Edges(0, 0, s.widthPx, s.heightPx))
        val pk = Edges(0, b.y0, min(b.x1, px(geo.lay.textX, s.stdPpu)), b.y1)
        return if (pk.x1 <= pk.x0 || pk.y1 <= pk.y0) null else pk
    }

    override fun entryRings(off: Float): List<Edges> =
        if (ink.rings.isEmpty()) emptyList() else ink.rings.mapNotNull { r -> homeRingRect(geo.s, off, false, geo.entryRingY(r.item)).and(Edges(0, 0, geo.s.widthPx, geo.s.heightPx)).takeIf { it.w > 0 && it.h > 0 } }

    override fun keyTile(): KeyTile? {
        if (!qp.keyFocus) return null
        val tile = if (qp.focus in 0 until qpLayout.count) qpLayout.rect(qp.focus, qpOff(qpTouch, qp, qpLayout)) else null
        return KeyTile(px(Tok.focus_border, qpLayout.s.stdPpu), tile)
    }

    override fun DrawScope.front(now: Long) = qpFront(qpLayout, qpWords, qp, qpBox, qpTouch, qp.look(qpLayout, now))

    override fun DrawScope.frontPeek(alpha: Float, now: Long) {
        clipRect(qpLayout.panelPx.toFloat(), 0f, size.width, size.height) {
            layered(alpha / Tok.motion_quickplayAlpha) { qpMenu(ink, menu, geo, 1f, ringLit, now, homeOff()) }
        }
    }

    override fun DrawScope.peek(alpha: Float, now: Long, rec: DrawRecord?) {
        val off = qpOff(qpTouch, qp, qpLayout)
        qpPanel(qpLayout, qpWords, qp, qpBox, 0f, alpha, false, qp.look(qpLayout, now), off)
        if (rec != null && alpha > 0f) qpPeekWords(rec, qpLayout, qpWords, off, alpha, qp.waiting)
    }

    override fun DrawScope.home(look: HomeMove, now: Long, rec: DrawRecord?) =
        homeMenu(ink, menu, geo, menu.restAt(now, ringLit, ink.rings), HomeLook(look.items, look.sel, look.selAlpha, look.sub, mark = if (look.watermark) look.items else 0f, rings = if (look.rings) look.items else 0f), look.off, rec)
}
