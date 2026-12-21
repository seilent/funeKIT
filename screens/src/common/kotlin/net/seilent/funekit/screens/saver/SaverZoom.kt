package net.seilent.funekit.screens.saver

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import net.seilent.funekit.fxU
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.motion.Part
import net.seilent.funekit.kit.np.NP_OPAQUE
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.np.NpParts
import net.seilent.funekit.kit.np.NpWakeBand
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.SaverStage
import net.seilent.funekit.kit.saver.SaverZoom
import net.seilent.funekit.kit.saver.t16Page
import net.seilent.funekit.kit.saver.t16Scale
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.px
import net.seilent.funekit.screens.music.nowplaying.NpPaint
import net.seilent.funekit.screens.music.nowplaying.NpZoom

private const val HALVES = 2
private const val SAVER_NP = "saver.np"
private val CONTENT_DELAY = Tok.motion_npWakeContentDelay.toLong()

private val PARTS = listOf(
    Part.NpStatus, Part.NpArtist, Part.NpAlbum, Part.NpIn, Part.NpBar, Part.NpTimeL, Part.NpTimeR, Part.NpTitle, Part.NpNext,
    Part.NpShuffle, Part.NpRings,
)

private fun opacity(a: Int): Float = a / NP_OPAQUE.toFloat()

private fun artY(g: NpLayout): Float = g.artY + g.artSide / HALVES.toFloat()

private fun artX(g: NpLayout): Float = g.artX + g.artSide / HALVES.toFloat()

private fun midX(g: NpLayout): Float = if (g.landscape) artX(g) else (g.s.widthPx / HALVES).toFloat()

internal fun t16Xf(g: NpLayout, part: Part, e: Long): NpZoom = when (part) {
    Part.NpRing -> NpZoom(fxU(t16Page(e)), Tok.npT16BackX * g.p, Tok.npT16BackY * g.p)
    Part.NpIn, Part.NpBar -> NpZoom(fxU(t16Scale(e)), midX(g), artY(g))
    else -> NpZoom(fxU(t16Page(e)), artX(g), artY(g) + Tok.npT16PageDrop * g.p)
}

internal fun DrawScope.npZoomOps(p: NpPaint, q: NpParts, e: Long, now: Long) {
    with(p) {
        npPartZoom(Part.NpRing, opacity(q.back), { g -> t16Xf(g, Part.NpRing, e) }, now, null)
        for (part in PARTS) {
            val by = when (part) {
                Part.NpStatus -> q.status
                Part.NpTitle, Part.NpNext -> q.title
                Part.NpArtist, Part.NpAlbum -> q.top
                else -> NP_OPAQUE
            }
            val a = if (part == Part.NpShuffle || part == Part.NpRings) q.rings else q.content * by / NP_OPAQUE
            npPartZoom(part, opacity(a), { g -> t16Xf(g, part, e) }, now, null)
        }
    }
}

private fun columnK(g: NpLayout, variant: Boolean, k: Float, s0: Float): Float {
    val y = px(g.wakeTitleY, g.p).toFloat()
    val top = g.lineTop(variant).toFloat()
    if (s0 <= 1f || y <= top) return k
    val cap = (y / (y - top)).coerceAtLeast(1f)
    return if (cap >= s0) k else 1f + (k - 1f) * (cap - 1f) / (s0 - 1f)
}

internal fun wakeXf(g: NpLayout, z: SaverZoom, b: NpWakeBand, now: Long, variant: Boolean): NpZoom {
    val title = b == NpWakeBand.Title || b == NpWakeBand.Next
    if (g.landscape && !z.back && (title || b == NpWakeBand.Text)) {
        val k = columnK(g, variant, fxU(z.scale(NpWakeBand.Title, now + Tok.motion_npZoomLead.toLong())), fxU(z.scale(NpWakeBand.Title, z.zoomAt)))
        return NpZoom(k, px(g.wakeTitleX, g.p).toFloat(), px(g.wakeTitleY, g.p).toFloat())
    }
    if (title && g.landscape && z.fromAt >= 0) return wakeXf(g, z, NpWakeBand.Text, now, variant)
    if (title) {
        return NpZoom(fxU(z.scale(NpWakeBand.Title, now)), px(g.wakeTitleX, g.p).toFloat(), px(g.wakeTitleY, g.p).toFloat())
    }
    if (b == NpWakeBand.Art) return NpZoom(fxU(z.scale(b, now)), midX(g), artY(g))
    val back = z.back
    val s = fxU(z.scale(b, if (back) now else now + Tok.motion_npZoomLead.toLong()))
    if (b == NpWakeBand.Top) {
        return if (back) NpZoom(s, Tok.npT16BackX * g.p, Tok.npT16BackY * g.p) else NpZoom(s, Tok.npWakeBackX * g.p, Tok.npWakeBackY * g.p)
    }
    return if (back) NpZoom(s, artX(g), artY(g) + Tok.npT16PageDrop * g.p) else NpZoom(s, midX(g), artY(g) + Tok.npWakePageDrop * g.p)
}

internal fun DrawScope.wakeOps(p: NpPaint, z: SaverZoom, now: Long, layer: GraphicsLayer) {
    val ilude = z.stage == SaverStage.In || z.stage == SaverStage.Hold
    val v = p.variant
    with(p) {
        npBands(if (ilude) null else z, if (ilude) z.zoomAt else -1L, if (ilude) z.fromAt else -1L, z.t0 >= 0 && now < z.t0 + CONTENT_DELAY, now, layer)
        for (b in NpWakeBand.entries) npBandZoom(b, opacity(z.alpha(b, now)), { g -> wakeXf(g, z, b, now, v) })
    }
}

internal fun iludeZoom(e: SaverScenes): SaverZoom {
    val turned = e.fromScale > 0
    return if (turned) SaverZoom(-1, SaverStage.In, e.npZoom(), fromScale = e.fromScale, fromPage = e.fromPage, fromAt = e.fromAt) else SaverZoom(-1, SaverStage.In, e.npZoom())
}

internal fun iludeRests(e: SaverScenes, now: Long): Boolean {
    val z = e.npZoom()
    return z >= 0 && now >= maxOf(z, if (e.fromScale > 0) e.fromAt else -1) + Tok.motion_npWake.toLong()
}

internal fun DrawScope.iludeOps(p: NpPaint, e: SaverScenes, st: SaverStage, t: Long, rec: DrawRecord?, layer: GraphicsLayer): Boolean {
    when (st) {
        SaverStage.Out -> npZoomOps(p, e.npParts(t), t - e.outAt(), e.outAt())
        SaverStage.In, SaverStage.Hold -> if (iludeRests(e, t)) {
            p.dropBands()
            with(p) { rest(t, rec, SAVER_NP) }
        } else {
            wakeOps(p, iludeZoom(e), t, layer)
        }
        else -> return false
    }
    return true
}
