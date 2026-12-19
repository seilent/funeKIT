package net.seilent.funekit.kit.home

import net.seilent.funekit.Scale
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.gen.TokLandscape
import kotlin.math.floor

internal const val COLUMNS = 2
private const val QP_PEEK_ABOVE = 152f

class HomeLay(s: Scale) {
    private val l = s.landscape
    val landscape: Boolean = l != null
    val cols: Int = if (l != null) floor((s.canvasW - (l.qpEdgeLand - Tok.qpGutter) - (l.homeMenuXLand - l.qpWLand) - (TokLandscape.canvasW - l.homeMenuXLand)) / (l.qpTileLand + Tok.qpGutter)).toInt() else COLUMNS
    val qpW: Float = if (l != null) l.qpEdgeLand - Tok.qpGutter + cols * (l.qpTileLand + Tok.qpGutter) else Tok.qpW
    val menuX: Float = if (l != null) qpW + l.homeMenuXLand - l.qpWLand else 0f
    val first: Float = l?.homeFirstBaselineLand ?: Tok.homeFirstBaseline
    val pitch: Float = l?.homePitchLand ?: Tok.homePitch
    val watermark: Float = l?.homeWatermarkBaselineLand ?: s.board.homeWatermarkBaseline
    val textX: Float = if (l != null) menuX + Tok.homeTextX else Tok.homeTextX
    val barX: Float = if (l != null) menuX + Tok.homeBarX else Tok.homeBarX
    val ringX: Float = if (l != null) menuX + Tok.homeRingX else Tok.homeRingX
    val ringY: Float = if (l != null) Tok.homeRingY - Tok.homeFirstBaseline + first else Tok.homeRingY
    val ringHitBottom: Float = if (l != null) Tok.homeRingHitBottom - Tok.homeFirstBaseline + first else Tok.homeRingHitBottom
    val qpEdge: Float = l?.qpEdgeLand ?: Tok.qpEdge
    val qpTile: Float = l?.qpTileLand ?: Tok.qpTile
    val qpTextX: Float = if (l != null) Tok.qpTextX + qpEdge - Tok.qpEdge else Tok.qpTextX
    val peekX: Float = if (l != null) 0f else Tok.qpPeekX
    val peekY: Float = if (l != null) 0f else Tok.qpPeekY
    val peekScale: Float = if (l != null) 1f else Tok.qpPeekScale
    val peekAbove: Float = if (l != null) 0f else QP_PEEK_ABOVE
    val peekAlpha: Float = if (l != null) Tok.motion_quickplayAlpha else Tok.qpPeekAlpha
    val menuPx: Float = if (l != null) 0f else Tok.motion_quickplayMenuX
    val menuPy: Float = if (l != null) 0f else Tok.motion_quickplayMenuY
    val menuScale: Float = if (l != null) 1f else Tok.motion_quickplayScale
    val menuAngle: Float = if (l != null) 0f else Tok.motion_quickplayAngle
    val subtitleTailDrop: Float = Tok.homeSubtitleTailDrop
}
