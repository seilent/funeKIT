package net.seilent.funekit.screens.music.nowplaying

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas as ImageCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.flow.first
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.Scheme
import kotlin.math.roundToInt

private const val HALF = 0.5f

data class NpFocus(val x: Float, val y: Float) {
    companion object {
        val Center = NpFocus(HALF, HALF)
    }
}

data class NpPicture(val image: ImageBitmap, val focus: NpFocus = NpFocus.Center, val whole: Boolean = false)

class NpLayer(val picture: NpPicture, val alpha: Float)

internal fun interface NpLayerTo {
    fun layer(p: NpPicture, alpha: Float)
}

fun npCrop(srcW: Int, srcH: Int, dstW: Int, dstH: Int, f: NpFocus): Pair<IntOffset, IntSize>? {
    val w: Int
    val h: Int
    if (srcW.toLong() * dstH >= srcH.toLong() * dstW) {
        h = srcH
        w = (srcH.toLong() * dstW / dstH).toInt()
    } else {
        w = srcW
        h = (srcW.toLong() * dstH / dstW).toInt()
    }
    if (w <= 0 || h <= 0) return null
    val x = (f.x * srcW - w * HALF).toInt()
    val y = (f.y * srcH - h * HALF).toInt()
    return IntOffset(x.coerceIn(0, srcW - w), y.coerceIn(0, srcH - h)) to IntSize(w, h)
}

class NpBackdrop {
    var shown: NpPicture? = null
        private set
    var revision by mutableIntStateOf(0)
        private set

    private var was: NpLayer? = null
    private var frame: ImageBitmap? = null
    private var fadeAt = 0L
    private var fade = false
    private var w = 0
    private var h = 0
    private val dur = Tok.motion_backdropFade.toLong()

    private fun mix(now: Long): Float = if (!fade) 1f else ((now - fadeAt).toFloat() / dur).coerceIn(0f, 1f)

    fun size(w: Int, h: Int) {
        this.w = w
        this.h = h
    }

    fun fading(now: Long): Boolean = fade && now - fadeAt < dur

    fun layers(now: Long): List<NpLayer> {
        val out = ArrayList<NpLayer>()
        each(now) { p, a -> out += NpLayer(p, a) }
        return out
    }

    internal fun each(now: Long, to: NpLayerTo) {
        val p = shown
        val f = mix(now)
        val old = was?.takeIf { fading(now) }
        if (old != null) to.layer(old.picture, if (p == null) old.alpha * (1 - f) else old.alpha)
        if (p != null) to.layer(p, f)
    }

    private fun freeze(cur: List<NpLayer>): NpLayer? {
        if (w <= 0 || h <= 0) return null
        val f = frame?.takeIf { it.width == w && it.height == h }
        val img = f ?: ImageBitmap(w, h).also { frame = it }
        val held = cur[0]
        val over = held.picture.image === img
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, ImageCanvas(img), Size(w.toFloat(), h.toFloat())) {
            if (over) {
                if (held.alpha < 1f) drawRect(Ink.bg, alpha = 1f - held.alpha)
                npLayers(cur.drop(1))
            } else {
                drawRect(Ink.bg)
                npLayers(cur)
            }
        }
        return NpLayer(NpPicture(img, whole = true), 1f)
    }

    fun set(p: NpPicture?, now: Long, cut: Boolean = false) {
        if (p == shown) return
        if (cut) {
            was = null
            fade = false
        } else {
            val cur = layers(now).filter { it.alpha > 0f }
            was = when {
                cur.isEmpty() -> null
                cur.size == 1 && cur[0].alpha >= 1f -> cur[0]
                else -> freeze(cur)
            }
            fade = was != null || p != null
            fadeAt = now
        }
        shown = p
        revision++
    }

    fun swap(p: NpPicture?) {
        if (p == shown) return
        shown = p
        revision++
    }

    fun stepTo(now: Long) {
        if (!fade || fading(now)) return
        fade = false
        was = null
        if (shown == null) frame = null
        revision++
    }
}

private val shades = HashMap<Scheme, Brush>()

internal val npShade: Brush
    get() = shades.getOrPut(Ink.scheme) {
        Brush.verticalGradient(
            Tok.backdrop_stop0_pos to Ink.bg.copy(alpha = Tok.backdrop_stop0_alpha),
            Tok.backdrop_stop1_pos to Ink.bg.copy(alpha = Tok.backdrop_stop1_alpha),
            Tok.backdrop_stop2_pos to Ink.bg.copy(alpha = Tok.backdrop_stop2_alpha),
        )
    }

internal fun npShadeIn(top: Float, bottom: Float, height: Float): Brush {
    val rh = bottom - top
    val p0 = Tok.backdrop_stop0_pos
    val p1 = Tok.backdrop_stop1_pos
    val p2 = Tok.backdrop_stop2_pos
    val a0 = Tok.backdrop_stop0_alpha
    val a1 = Tok.backdrop_stop1_alpha
    val a2 = Tok.backdrop_stop2_alpha
    val y0 = ((top + p0 * rh) / height).coerceIn(0f, 1f)
    val y1 = ((top + p1 * rh) / height).coerceIn(y0, 1f)
    val y2 = ((top + p2 * rh) / height).coerceIn(y1, 1f)
    val first = a0 + (a1 - a0) * (-top / rh - p0) / (p1 - p0)
    val last = a1 + (a2 - a1) * ((height - top) / rh - p1) / (p2 - p1)
    val stops = ArrayList<Pair<Float, Color>>()
    if (first in 0f..1f) {
        stops += 0f to Ink.bg.copy(alpha = first)
    } else {
        val b = first.coerceIn(0f, 1f)
        stops += 0f to Ink.bg.copy(alpha = b)
        stops += ((top + (p0 + (b - a0) * (p1 - p0) / (a1 - a0)) * rh) / height).coerceIn(0f, y0) to Ink.bg.copy(alpha = b)
    }
    stops += y0 to Ink.bg.copy(alpha = a0)
    stops += y1 to Ink.bg.copy(alpha = a1)
    stops += y2 to Ink.bg.copy(alpha = a2)
    if (last in 0f..1f) {
        stops += 1f to Ink.bg.copy(alpha = last)
    } else {
        val b = last.coerceIn(0f, 1f)
        stops += ((top + (p1 + (b - a1) * (p2 - p1) / (a2 - a1)) * rh) / height).coerceIn(y2, 1f) to Ink.bg.copy(alpha = b)
        stops += 1f to Ink.bg.copy(alpha = b)
    }
    return Brush.verticalGradient(*stops.toTypedArray())
}

internal fun npSource(p: NpPicture, w: Int, h: Int): Pair<IntOffset, IntSize>? =
    if (p.whole) IntOffset.Zero to IntSize(p.image.width, p.image.height) else npCrop(p.image.width, p.image.height, w, h, p.focus)

internal fun DrawScope.npLayer(img: ImageBitmap, src: Pair<IntOffset, IntSize>, alpha: Float) =
    drawImage(img, src.first, src.second, IntOffset.Zero, IntSize(size.width.roundToInt(), size.height.roundToInt()), alpha)

private fun DrawScope.npLayers(layers: List<NpLayer>) {
    val w = size.width.roundToInt()
    val h = size.height.roundToInt()
    for (l in layers) {
        val src = npSource(l.picture, w, h) ?: continue
        npLayer(l.picture.image, src, l.alpha)
    }
}

fun DrawScope.npBackdrop(layers: List<NpLayer>, dim: Float) {
    if (layers.isEmpty()) return
    if (size.width.roundToInt() <= 0 || size.height.roundToInt() <= 0) return
    drawRect(Ink.bg)
    npLayers(layers)
    drawRect(npShade)
    if (dim > 0f) drawRect(Ink.bg, alpha = dim * Tok.scrim_sheet_alpha)
}

@Composable
fun NpBackdropLayer(b: NpBackdrop, now: () -> Long, dim: (Long) -> Float = { 0f }, dimming: (Long) -> Boolean = { false }, watch: () -> Any? = { null }) {
    var frame by remember { mutableLongStateOf(now()) }
    LaunchedEffect(b) {
        while (true) {
            withFrameMillis { at ->
                b.stepTo(at)
                frame = at
            }
            if (b.fading(frame) || dimming(frame)) continue
            val seen = b.revision to watch()
            snapshotFlow { b.revision to watch() }.first { it != seen }
        }
    }
    Canvas(Modifier.fillMaxSize().onSizeChanged { b.size(it.width, it.height) }) { npBackdrop(b.layers(frame), dim(frame)) }
}
