package net.seilent.funekit.screens.saver

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import net.seilent.funekit.fxInt
import net.seilent.funekit.fxProgress
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.Scheme
import net.seilent.funekit.kit.np.NP_OPAQUE
import net.seilent.funekit.kit.saver.SaverLeg
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.SaverStage
import net.seilent.funekit.kit.saver.t16Parts
import net.seilent.funekit.kit.saver.wakeLeg
import net.seilent.funekit.screens.host.Bleed
import net.seilent.funekit.screens.music.nowplaying.NpBackdrop
import net.seilent.funekit.screens.music.nowplaying.NpLayerTo
import net.seilent.funekit.screens.music.nowplaying.NpPicture
import net.seilent.funekit.screens.music.nowplaying.npLayer
import net.seilent.funekit.screens.music.nowplaying.npShade
import net.seilent.funekit.screens.music.nowplaying.npShadeIn
import net.seilent.funekit.screens.music.nowplaying.npSource
import kotlin.math.min
import kotlin.math.roundToInt

internal const val GROUND_LEAD_MS = 500L

internal val NO_INSET = Bleed()

private const val BANDS = 2

private val ONE = fxInt(1)
private val FADE = Tok.motion_saverFade.toLong()
private val BACKDROP_FADE = Tok.motion_backdropFade.toLong()
private val CONTENT_DELAY = Tok.motion_npWakeContentDelay.toLong()
private val CONTENT_MS = Tok.motion_npWakeContent.toLong()

private enum class GLeg { None, Content, Landing }

internal enum class GroundShown { Bg, Cover, Photo, Blur }

private fun shownOf(p: NpPicture): GroundShown = if (p.whole) GroundShown.Cover else GroundShown.Photo

private class SaverSource {
    private var pic: NpPicture? = null
    private var w = 0
    private var h = 0
    private var texels = NO_INSET
    private var src: Pair<IntOffset, IntSize>? = null

    fun of(p: NpPicture, w: Int, h: Int, texels: Bleed = NO_INSET): Pair<IntOffset, IntSize>? {
        if (p !== pic || w != this.w || h != this.h || texels != this.texels) {
            pic = p
            this.w = w
            this.h = h
            this.texels = texels
            src = if (texels == NO_INSET) {
                npSource(p, w, h)
            } else {
                IntOffset(texels.left, texels.top) to IntSize(p.image.width - texels.left - texels.right, p.image.height - texels.top - texels.bottom)
            }
        }
        return src
    }

    fun drop() {
        pic = null
        src = null
    }
}

internal class SaverGround(private val rows: Boolean) : NpLayerTo {
    private val laidSrc = SaverSource()
    private val frameSrc = SaverSource()
    private val sources = arrayOf(SaverSource(), SaverSource())
    private val fade = Paint()
    private val fillPaint = Paint()
    private val behindSrc = SaverSource()
    private var scope: DrawScope? = null
    private var n = 0
    private var src: NpPicture? = null
    private var srcOwn = false
    private var fsrc: NpPicture? = null
    private var fsrcTexels = NO_INSET
    private var srcSet = false
    private var byFrame = false
    private var laid: NpPicture? = null
    private var laidOwn = false
    private var latched: NpPicture? = null
    private var sharp = false
    private var stepped = false
    private var leg = GLeg.None
    private var legAt = -1L
    private var laidAt = -1L
    private var shownAt = -1L
    private var scene = Long.MIN_VALUE
    private var cuts = 0
    private var cutSeen = false
    private var wasStale = false
    private var bandOf: NpPicture? = null
    private var bandN = -1
    private var bandAt = Long.MIN_VALUE
    private var srcBehind: NpPicture? = null
    private var groundBehind: NpPicture? = null
    private var behindAt = -1L
    private var frameTexels = NO_INSET
    private var shadeBrush: Brush? = null
    private var shadeTop = 0f
    private var shadeBottom = 0f
    private var shadeHeight = 0f
    private var shadeScheme: Scheme? = null

    var frame: NpPicture? = null
        private set

    var cover: (NpPicture) -> NpPicture = { it }

    var behind: () -> NpPicture? = { null }

    val laidGround: NpPicture? get() = laid ?: frame

    val paired: Boolean get() = laid != null && frame != null

    private fun sync(e: SaverScenes): Boolean {
        val show = e.shownAt != shownAt
        if (show) {
            shownAt = e.shownAt
            stepped = false
            leg = GLeg.None
            scene = e.sceneStart
            cuts = e.cuts
        }
        if (e.cuts != cuts) {
            cuts = e.cuts
            cutSeen = true
            drop()
        }
        return show
    }

    private fun set(p: NpPicture?, own: Boolean) {
        if (srcSet && !byFrame && src === p) return
        src = p
        srcOwn = own
        fsrc = null
        fsrcTexels = NO_INSET
        srcSet = true
        byFrame = false
    }

    private fun setFrame(f: NpPicture?, texels: Bleed) {
        if (srcSet && byFrame && fsrc === f) return
        fsrc = f
        fsrcTexels = texels
        src = null
        srcOwn = false
        srcSet = true
        byFrame = true
    }

    fun feed(e: SaverScenes, now: Long, b: NpBackdrop, made: SaverFrame?, blur: Boolean, staged: Boolean, stale: Boolean) {
        val show = sync(e)
        if (stale && !wasStale) drop()
        wasStale = stale
        val raw = b.shown
        val shown = raw?.let(cover)
        val own = shown != null && shown !== raw
        val p = if (stale) null else shown
        val f = if (stale) null else made?.picture
        if (!blur || shown == null || shown.whole) {
            set(p, own && p != null)
        } else if (e.startAt >= 0 && frame == null && (f == null || e.stage(now) != SaverStage.Black)) {
            set(p, own && p != null)
        } else if (f != null && !(staged && !show && frame !== f)) {
            setFrame(f, made?.texels ?: NO_INSET)
        } else if (f == null && (show || stale)) {
            setFrame(null, NO_INSET)
        } else if (byFrame && fsrc !== frame && fsrc !== f) {
            fsrc = null
            fsrcTexels = NO_INSET
        }
        val fed = if (byFrame) fsrc else src
        srcBehind = if (fed != null && (byFrame || !srcOwn)) behind() else null
    }

    fun step(e: SaverScenes, now: Long, hiding: Boolean) {
        sync(e)
        val cut = cutSeen
        cutSeen = false
        if (!e.visible(now) || hiding) return
        val st = e.stage(now)
        val held = if (byFrame) (laid == null || frame != null) && fsrc === frame else frame == null && src === latched
        val same = held && (srcBehind == null || srcBehind === groundBehind)
        val fill = (laid == null || (byFrame && sharp)) && frame == null &&
            (st == SaverStage.Gap || st == SaverStage.Scene || st == SaverStage.Whoosh)
        val ilude = st == SaverStage.Cut || st == SaverStage.In || st == SaverStage.Hold || st == SaverStage.Out
        if (!same && (fill || st == SaverStage.Black || (st == SaverStage.Scene && scene != e.sceneStart) || (ilude && !byFrame))) {
            if (held) {
                latch(laidGround, srcBehind, now)
            } else if (!byFrame && (ilude || st == SaverStage.Black)) {
                band(e, now, cut)
            } else {
                lay(now)
                if (laidGround != null) {
                    laidAt = now
                    grounded(e, now)
                }
            }
        }
        if (paired && pairF(now) >= NP_OPAQUE) {
            laid = null
            laidOwn = false
            latched = null
            sharp = false
        }
        if (st == SaverStage.Scene) scene = e.sceneStart
    }

    private fun latch(was: NpPicture?, to: NpPicture?, now: Long) {
        if (to === groundBehind) return
        behindAt = if (groundBehind == null && laidGround === was) now else -1
        groundBehind = to
    }

    private fun lay(now: Long) {
        val was = laidGround
        if (byFrame) {
            val f = fsrc
            if (laid == null || !sharp || f == null) {
                laid = null
                laidOwn = false
                latched = null
                sharp = false
            }
            frame = f
            frameTexels = fsrcTexels
            latch(was, srcBehind, now)
            return
        }
        frame = null
        frameTexels = NO_INSET
        laid = src
        laidOwn = srcOwn
        latched = src
        sharp = false
        bandN = -1
        latch(was, srcBehind, now)
    }

    private fun band(e: SaverScenes, now: Long, cut: Boolean) {
        val was = laidGround
        val b = src
        if (rows && b != null && cut) return
        if (b == null || rows) {
            bandN = -1
            latched = b
            if (b == null) return
        } else {
            if (now == bandAt) return
            if (bandN < 0 || bandOf !== b) {
                bandN = 0
                bandOf = b
            }
            bandAt = now
            bandN++
            if (bandN < BANDS) return
            bandN = -1
            latched = b
        }
        frame = null
        frameTexels = NO_INSET
        laid = b
        laidOwn = srcOwn
        if (srcBehind != null) latch(was, srcBehind, now)
        sharp = true
        laidAt = now
        grounded(e, now)
    }

    private fun grounded(e: SaverScenes, now: Long) {
        if (!stepped) return
        stepped = false
        val st = e.stage(now)
        val content = e.startAt >= 0 && (st == SaverStage.Cut || (st == SaverStage.In && now < e.npZoom() + CONTENT_DELAY))
        leg = if (content) GLeg.Content else GLeg.Landing
        legAt = if (content) -1 else now
    }

    private fun drop() {
        laid = null
        laidOwn = false
        frame = null
        frameTexels = NO_INSET
        latched = null
        src = null
        srcOwn = false
        fsrc = null
        fsrcTexels = NO_INSET
        srcSet = false
        sharp = false
        leg = GLeg.None
        legAt = -1
        stepped = true
        bandN = -1
        srcBehind = null
        groundBehind = null
        behindAt = -1
        behindSrc.drop()
    }

    fun release() {
        laid = null
        laidOwn = false
        frame = null
        frameTexels = NO_INSET
        latched = null
        src = null
        srcOwn = false
        fsrc = null
        fsrcTexels = NO_INSET
        srcSet = false
        stepped = false
        sharp = false
        leg = GLeg.None
        legAt = -1
        laidAt = -1
        bandN = -1
        srcBehind = null
        groundBehind = null
        behindAt = -1
        laidSrc.drop()
        frameSrc.drop()
        behindSrc.drop()
        for (s in sources) s.drop()
    }

    fun keep(e: SaverScenes, now: Long) {
        if (leg != GLeg.Content || legAt >= 0) return
        if (e.startAt < 0) leg = GLeg.None else legAt = if (e.lightAt >= 0 && e.stage(now) != SaverStage.Cut) e.npZoom() else now
    }

    fun turn(e: SaverScenes, now: Long) {
        groundBehind = null
        if (leg != GLeg.Content || legAt >= 0) return
        val st = e.stage(now)
        if (st == SaverStage.Out || st == SaverStage.Black) legAt = e.npZoom()
    }

    fun latches(photo: NpPicture?, made: NpPicture?): Boolean =
        (photo != null && laid != null && latched === photo) || (made != null && frame === made)

    fun groundA(e: SaverScenes, now: Long): Int {
        if (leg == GLeg.Landing) return ((fxProgress(now - legAt, BACKDROP_FADE) * NP_OPAQUE + (ONE shr 1)) / ONE).toInt()
        if (leg != GLeg.Content) return NP_OPAQUE
        var z = legAt
        if (z < 0) {
            if (e.startAt < 0) return NP_OPAQUE
            if (e.stage(now) == SaverStage.Cut) return 0
            z = e.npZoom()
        }
        return wakeLeg(SaverLeg.Content, now - z)
    }

    fun pairF(now: Long): Int {
        if (!paired || laidAt < 0) return 0
        return if (FADE > 0) ((now - laidAt) * NP_OPAQUE / FADE).coerceIn(0L, NP_OPAQUE.toLong()).toInt() else NP_OPAQUE
    }

    fun shown(e: SaverScenes, now: Long): GroundShown {
        val l = laid
        return when {
            laidGround == null || groundA(e, now) < NP_OPAQUE -> GroundShown.Bg
            l == null || (paired && pairF(now) >= NP_OPAQUE) -> GroundShown.Blur
            else -> shownOf(l)
        }
    }

    fun stagedShown(now: Long, t16: Long, blur: Boolean, photo: Boolean): GroundShown {
        val a = NP_OPAQUE - t16Parts(now - t16).content
        val l = laid
        return when {
            blur -> if (a < NP_OPAQUE) GroundShown.Photo else if (frame != null) GroundShown.Blur else GroundShown.Bg
            laidGround == null || (!photo && a < NP_OPAQUE) -> GroundShown.Bg
            l == null -> GroundShown.Blur
            else -> shownOf(l)
        }
    }

    fun moving(e: SaverScenes, now: Long): Boolean {
        if (behindAt >= 0 && now - behindAt < FADE) return true
        if (paired && pairF(now) < NP_OPAQUE) return true
        if (leg == GLeg.Landing) return now - legAt < BACKDROP_FADE
        if (leg != GLeg.Content) return false
        val z = if (legAt >= 0) legAt else if (e.startAt >= 0 && e.lightAt >= 0) e.npZoom() else -1
        return z >= 0 && now < z + CONTENT_DELAY + CONTENT_MS
    }

    private fun under(g: Int, f: Int): Int {
        val fg = f * g
        val all = NP_OPAQUE * NP_OPAQUE
        return if (fg >= all) 0 else (g.toLong() * (NP_OPAQUE - f) * NP_OPAQUE / (all - fg)).toInt()
    }

    private fun over(g: Int, f: Int): Int = f * g / NP_OPAQUE

    private fun join(now: Long): Int =
        if (behindAt < 0) NP_OPAQUE else ((fxProgress(now - behindAt, FADE) * NP_OPAQUE + (ONE shr 1)) / ONE).toInt()

    override fun layer(p: NpPicture, alpha: Float) {
        val d = scope ?: return
        val src = sources[n].of(p, d.size.width.roundToInt(), d.size.height.roundToInt())
        n++
        if (src != null) d.npLayer(p.image, src, alpha)
    }

    private fun DrawScope.faded(a: Int, paint: Paint = fade, block: DrawScope.() -> Unit) {
        if (a >= NP_OPAQUE) {
            block()
            return
        }
        paint.alpha = a / NP_OPAQUE.toFloat()
        drawContext.canvas.saveLayer(Rect(0f, 0f, size.width, size.height), paint)
        block()
        drawContext.canvas.restore()
    }

    private fun sourceOf(p: NpPicture): SaverSource = if (p === frame) frameSrc else laidSrc

    private fun DrawScope.into(r: Bleed, block: DrawScope.() -> Unit) {
        if (r == NO_INSET) block() else inset(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), block)
    }

    private fun shadeIn(top: Float, bottom: Float, height: Float): Brush {
        val b = shadeBrush
        if (b != null && top == shadeTop && bottom == shadeBottom && height == shadeHeight && Ink.scheme == shadeScheme) return b
        return npShadeIn(top, bottom, height).also {
            shadeBrush = it
            shadeTop = top
            shadeBottom = bottom
            shadeHeight = height
            shadeScheme = Ink.scheme
        }
    }

    private fun DrawScope.carried(p: NpPicture, r: Bleed) {
        drawRect(Ink.bg)
        val t = frameTexels
        val img = p.image
        val sx = (size.width - r.left - r.right) / (img.width - t.left - t.right)
        val sy = (size.height - r.top - r.bottom) / (img.height - t.top - t.bottom)
        val s = IntSize(img.width, img.height)
        clipRect {
            withTransform({
                translate(r.left - t.left * sx, r.top - t.top * sy)
                scale(sx, sy, Offset.Zero)
            }) {
                drawImage(img, IntOffset.Zero, s, IntOffset.Zero, s)
            }
        }
        drawRect(shadeIn(r.top.toFloat(), size.height - r.bottom, size.height))
    }

    private fun DrawScope.shaded(p: NpPicture, a: Int, inner: Bleed, fill: Int, carry: Boolean) {
        val r = if (laidOwn && p === laid) NO_INSET else inner
        if (carry && p === frame && r != NO_INSET && frameTexels != NO_INSET) {
            faded(a) { carried(p, r) }
            return
        }
        val src = sourceOf(p).of(p, size.width.roundToInt() - r.left - r.right, size.height.roundToInt() - r.top - r.bottom, if (p === frame) frameTexels else NO_INSET) ?: return
        val u = groundBehind?.takeIf { r != NO_INSET && fill > 0 }
        val us = if (u != null) behindSrc.of(u, size.width.roundToInt(), size.height.roundToInt()) else null
        faded(a) {
            drawRect(Ink.bg)
            if (u != null && us != null) {
                faded(fill, fillPaint) {
                    npLayer(u.image, us, 1f)
                    drawRect(npShade)
                }
            }
            into(r) {
                if (u != null && us != null) drawRect(Ink.bg)
                npLayer(p.image, src, 1f)
                drawRect(npShade)
            }
        }
    }

    private fun DrawScope.backdrop(b: NpBackdrop, now: Long, a: Int, inner: Bleed, fill: Int) {
        val u = groundBehind?.takeIf { inner != NO_INSET && fill > 0 }
        val us = if (u != null) behindSrc.of(u, size.width.roundToInt(), size.height.roundToInt()) else null
        faded(a) {
            drawRect(Ink.bg)
            if (u != null && us != null) {
                faded(fill, fillPaint) {
                    npLayer(u.image, us, 1f)
                    drawRect(npShade)
                }
            }
            into(inner) {
                if (u != null && us != null) drawRect(Ink.bg)
                n = 0
                scope = this
                b.each(now, this@SaverGround)
                scope = null
                if (n > 0) drawRect(npShade)
            }
        }
    }

    private fun DrawScope.ops(e: SaverScenes, b: NpBackdrop?, now: Long, fv: Int, inner: Bleed, fill: Int, carry: Boolean) {
        val g = laidGround ?: return
        val pair = paired
        val bd = fv >= 0 && !pair
        val ga = groundA(e, now)
        val f = if (fv < 0) pairF(now) else fv
        val a1 = under(ga, f)
        val a2 = over(ga, f)
        if (a1 > 0) {
            if (bd && b != null) backdrop(b, now, a1, inner, fill) else shaded(g, a1, inner, fill, carry)
        }
        val fr = frame
        if ((pair || bd) && a2 > 0 && fr != null) shaded(fr, a2, inner, fill, carry)
    }

    fun DrawScope.ground(e: SaverScenes, now: Long, inner: Bleed = NO_INSET) {
        val st = e.stage(now)
        val scene = st == SaverStage.Scene || st == SaverStage.Whoosh || st == SaverStage.Gap
        val g = laidGround
        val ga = groundA(e, now)
        val f = pairF(now)
        if (g != null && under(ga, f) >= NP_OPAQUE && over(ga, f) <= 0) {
            shaded(g, NP_OPAQUE, inner, join(now), true)
            return
        }
        drawRect(if (scene || g != null) Ink.bg else Ink.black)
        ops(e, null, now, -1, inner, join(now), true)
    }

    fun DrawScope.staged(b: NpBackdrop, now: Long, t16: Long, blur: Boolean, photo: Boolean, inner: Bleed = NO_INSET) {
        drawRect(Ink.bg)
        val content = t16Parts(now - t16).content
        val fill = (NP_OPAQUE - content) * join(now) / NP_OPAQUE
        if (blur) {
            val fr = frame
            if (b.shown != null) backdrop(b, now, NP_OPAQUE, inner, 0)
            val a = NP_OPAQUE - content
            if (a > 0) if (fr != null) shaded(fr, a, inner, fill, true) else drawRect(Ink.bg, alpha = a / NP_OPAQUE.toFloat())
            return
        }
        val g = laidGround ?: return
        val a = if (photo) NP_OPAQUE else NP_OPAQUE - content
        if (a > 0) shaded(g, a, inner, if (photo) fill else join(now), true)
    }

    fun DrawScope.wake(e: SaverScenes, b: NpBackdrop, now: Long, w: SaverWakeGround, art: Int, inner: Bleed = NO_INSET) {
        if (!w.keep || groundA(e, now) <= 0) return
        if (!w.blur) {
            ops(e, b, now, -1, inner, 0, false)
            return
        }
        ops(e, b, now, min(w.groundF, NP_OPAQUE - art).coerceIn(0, NP_OPAQUE), inner, 0, false)
    }
}

internal class SaverWakeGround(val keep: Boolean, val blur: Boolean, val groundF: Int) {
    companion object {
        val NONE = SaverWakeGround(false, false, NP_OPAQUE)
    }
}
