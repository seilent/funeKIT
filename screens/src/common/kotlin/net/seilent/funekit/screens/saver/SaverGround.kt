package net.seilent.funekit.screens.saver

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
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

private class Laid(val picture: NpPicture, val own: Boolean)

internal class SaverGround(private val rows: Boolean) : NpLayerTo {
    private val laidSrc = SaverSource()
    private val frameSrc = SaverSource()
    private val sources = arrayOf(SaverSource(), SaverSource())
    private val fade = Paint()
    private val fillPaint = Paint()
    private val behindSrc = SaverSource()
    private val wasSrc = SaverSource()
    private var scope: DrawScope? = null
    private var n = 0
    private var src: Laid? = null
    private var fsrc: SaverFrame? = null
    private var srcSet = false
    private var byFrame = false
    private var laid: Laid? = null
    private var framed: SaverFrame? = null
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
    private var showDue = false
    private var bandOf: NpPicture? = null
    private var bandN = -1
    private var bandAt = Long.MIN_VALUE
    private var srcBehind: NpPicture? = null
    private var groundBehind: NpPicture? = null
    private var behindAt = -1L
    private var behindWas: NpPicture? = null
    private var wasA = 0
    private var layerRect = Rect.Zero
    private var drawnInner = NO_INSET
    var drawnWord = GroundShown.Bg
        private set
    var drawnAt = -1L
        private set
    private var shadeBrush: Brush? = null
    private var shadeTop = 0f
    private var shadeBottom = 0f
    private var shadeHeight = 0f
    private var shadeScheme: Scheme? = null

    val frame: NpPicture? get() = framed?.picture

    var cover: (NpPicture) -> NpPicture? = { it }

    var behind: () -> NpPicture? = { null }

    val laidGround: NpPicture? get() = laid?.picture ?: frame

    val paired: Boolean get() = laid != null && framed != null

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
        if (srcSet && !byFrame && src?.picture === p) return
        src = p?.let { Laid(it, own) }
        fsrc = null
        srcSet = true
        byFrame = false
    }

    private fun setFrame(f: SaverFrame?) {
        if (srcSet && byFrame && fsrc?.picture === f?.picture) return
        fsrc = f
        src = null
        srcSet = true
        byFrame = true
    }

    fun feed(e: SaverScenes, now: Long, b: NpBackdrop, made: SaverFrame?, blur: Boolean, staged: Boolean, stale: Boolean) {
        val show = sync(e) || showDue
        showDue = false
        if (stale && !wasStale) drop()
        wasStale = stale
        val raw = b.shown
        val shown = raw?.let(cover)
        if (raw != null && shown == null && !stale) {
            showDue = show
            return
        }
        val own = shown != null && shown !== raw
        val p = if (stale) null else shown
        val f = if (stale) null else made
        if (!blur || shown == null || shown.whole) {
            set(p, own && p != null)
        } else if (e.startAt >= 0 && frame == null && (f == null || e.stage(now) != SaverStage.Black)) {
            set(p, own && p != null)
        } else if (f != null && !(staged && !show && frame !== f.picture)) {
            setFrame(f)
        } else if (f == null && (show || stale)) {
            setFrame(null)
        } else if (byFrame && fsrc?.picture !== frame && fsrc?.picture !== f?.picture) {
            fsrc = null
        }
        val fed = if (byFrame) fsrc?.picture else src?.picture
        srcBehind = if (fed != null && (byFrame || src?.own != true)) behind() else null
    }

    fun step(e: SaverScenes, now: Long, hiding: Boolean) {
        sync(e)
        if (behindWas != null && join(now) >= NP_OPAQUE) {
            behindWas = null
            wasSrc.drop()
        }
        val cut = cutSeen
        cutSeen = false
        if (!e.visible(now) || hiding) return
        val st = e.stage(now)
        val held = if (byFrame) (laid == null || frame != null) && fsrc?.picture === frame else frame == null && src?.picture === latched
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
            latched = null
            sharp = false
        }
        if (st == SaverStage.Scene) scene = e.sceneStart
    }

    private fun latch(was: NpPicture?, to: NpPicture?, now: Long) {
        if (to === groundBehind) return
        behindTo(to, now, laidGround === was)
    }

    private fun behindTo(to: NpPicture?, now: Long, fade: Boolean) {
        val cur = groundBehind
        val j = join(now)
        if (!fade) {
            behindWas = null
            wasSrc.drop()
            behindAt = -1
        } else if (cur != null) {
            val under = if (behindWas != null && j < NP_OPAQUE) wasA * (NP_OPAQUE - j) / NP_OPAQUE else 0
            if (under <= j) behindWas = cur
            wasA = j + under
            behindAt = now
        } else if (behindWas != null && j < NP_OPAQUE) {
            wasA = wasA * (NP_OPAQUE - j) / NP_OPAQUE
            behindAt = now
        } else {
            behindWas = null
            wasSrc.drop()
            behindAt = if (to != null) now else -1
        }
        groundBehind = to
    }

    private fun lay(now: Long) {
        val was = laidGround
        if (byFrame) {
            val f = fsrc
            if (laid == null || !sharp || f == null) {
                laid = null
                latched = null
                sharp = false
            }
            framed = f
            latch(was, srcBehind, now)
            return
        }
        framed = null
        laid = src
        latched = src?.picture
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
            latched = b?.picture
            if (b == null) return
        } else {
            if (now == bandAt) return
            if (bandN < 0 || bandOf !== b.picture) {
                bandN = 0
                bandOf = b.picture
            }
            bandAt = now
            bandN++
            if (bandN < BANDS) return
            bandN = -1
            latched = b.picture
        }
        framed = null
        laid = b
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
        framed = null
        latched = null
        src = null
        fsrc = null
        srcSet = false
        sharp = false
        leg = GLeg.None
        legAt = -1
        stepped = true
        bandN = -1
        srcBehind = null
        groundBehind = null
        behindAt = -1
        behindWas = null
        laidSrc.drop()
        frameSrc.drop()
        behindSrc.drop()
        wasSrc.drop()
        for (s in sources) s.drop()
    }

    fun release() {
        drop()
        stepped = false
        laidAt = -1
    }

    fun keep(e: SaverScenes, now: Long) {
        if (leg != GLeg.Content || legAt >= 0) return
        if (e.startAt < 0) leg = GLeg.None else legAt = if (e.lightAt >= 0 && e.stage(now) != SaverStage.Cut) e.npZoom() else now
    }

    fun turn(e: SaverScenes, now: Long) {
        behindTo(null, now, true)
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

    private fun wordOf(p: NpPicture): GroundShown = if (p === frame) GroundShown.Blur else shownOf(p)

    private fun begin(inner: Bleed, now: Long) {
        drawnInner = inner
        drawnWord = GroundShown.Bg
        drawnAt = now
    }

    fun forget() {
        drawnAt = -1L
    }

    fun moving(e: SaverScenes, now: Long): Boolean {
        if (behindAt >= 0 && now - behindAt < FADE && fillRead()) return true
        if (paired && pairF(now) < NP_OPAQUE) return true
        if (leg == GLeg.Landing) return now - legAt < BACKDROP_FADE
        if (leg != GLeg.Content) return false
        val z = if (legAt >= 0) legAt else if (e.startAt >= 0 && e.lightAt >= 0) e.npZoom() else -1
        return z >= 0 && now < z + CONTENT_DELAY + CONTENT_MS
    }

    private fun fillRead(): Boolean = laid != null || framed?.let { it.texels == NO_INSET || drawnInner != NO_INSET && it.pad != drawnInner } == true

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

    private inline fun DrawScope.faded(a: Int, paint: Paint = fade, block: DrawScope.() -> Unit) {
        if (a >= NP_OPAQUE) {
            block()
            return
        }
        paint.alpha = a / NP_OPAQUE.toFloat()
        drawContext.canvas.saveLayer(layerOf(size), paint)
        block()
        drawContext.canvas.restore()
    }

    private fun layerOf(s: Size): Rect {
        val r = layerRect
        if (r.width == s.width && r.height == s.height) return r
        return Rect(0f, 0f, s.width, s.height).also { layerRect = it }
    }

    private fun sourceOf(p: NpPicture): SaverSource = if (p === frame) frameSrc else laidSrc

    private inline fun DrawScope.into(r: Bleed, block: DrawScope.() -> Unit) {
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

    private fun DrawScope.carried(f: SaverFrame, r: Bleed) {
        if (size.width - r.left - r.right <= 0f || size.height - r.top - r.bottom <= 0f) {
            drawRect(Ink.bg)
            return
        }
        val t = f.texels
        val img = f.picture.image
        val sx = (size.width - r.left - r.right) / (img.width - t.left - t.right)
        val sy = (size.height - r.top - r.bottom) / (img.height - t.top - t.bottom)
        val x0 = r.left - t.left * sx
        val y0 = r.top - t.top * sy
        if (x0 > 0f || y0 > 0f || x0 + img.width * sx < size.width || y0 + img.height * sy < size.height) drawRect(Ink.bg)
        val s = IntSize(img.width, img.height)
        clipRect {
            withTransform({
                translate(x0, y0)
                scale(sx, sy, Offset.Zero)
            }) {
                drawImage(img, IntOffset.Zero, s, IntOffset.Zero, s)
            }
        }
        drawRect(shadeIn(r.top.toFloat(), size.height - r.bottom, size.height))
    }

    private fun DrawScope.shaded(p: NpPicture, a: Int, inner: Bleed, fill: Int, now: Long) {
        val l = laid
        val r = if (l != null && l.own && p === l.picture) NO_INSET else inner
        val fr = framed?.takeIf { it.picture === p }
        if (fr != null && r != NO_INSET && fr.texels != NO_INSET && fr.pad == r) {
            faded(a) { carried(fr, r) }
            if (a >= NP_OPAQUE) drawnWord = wordOf(p)
            return
        }
        val src = sourceOf(p).of(p, size.width.roundToInt() - r.left - r.right, size.height.roundToInt() - r.top - r.bottom, fr?.texels ?: NO_INSET) ?: return
        faded(a) {
            drawRect(Ink.bg)
            val filled = fillBeside(r, fill, now)
            into(r) {
                if (filled) drawRect(Ink.bg)
                npLayer(p.image, src, 1f)
                drawRect(npShade)
            }
        }
        if (a >= NP_OPAQUE) drawnWord = wordOf(p)
    }

    private fun DrawScope.fillBeside(inner: Bleed, fill: Int, now: Long): Boolean {
        if (inner == NO_INSET || fill <= 0) return false
        val w = size.width.roundToInt()
        val h = size.height.roundToInt()
        val j = join(now)
        val to = groundBehind
        val from = behindWas?.takeIf { j < NP_OPAQUE }
        val fa = if (from == null) 0 else if (to == null) wasA * (NP_OPAQUE - j) / NP_OPAQUE else wasA
        val fs = if (from != null && fa > 0) wasSrc.of(from, w, h) else null
        val ts = if (to != null) behindSrc.of(to, w, h) else null
        if (from != null && fs != null) {
            faded(fill * fa / NP_OPAQUE, fillPaint) {
                npLayer(from.image, fs, 1f)
                drawRect(npShade)
            }
        }
        if (to != null && ts != null && j > 0) {
            faded(fill * j / NP_OPAQUE, fillPaint) {
                npLayer(to.image, ts, 1f)
                drawRect(npShade)
            }
        }
        return fs != null || ts != null
    }

    private fun DrawScope.backdrop(b: NpBackdrop, now: Long, a: Int, inner: Bleed, fill: Int) {
        faded(a) {
            drawRect(Ink.bg)
            val filled = fillBeside(inner, fill, now)
            into(inner) {
                if (filled) drawRect(Ink.bg)
                n = 0
                scope = this
                b.each(now, this@SaverGround)
                scope = null
                if (n > 0) drawRect(npShade)
            }
        }
        if (a >= NP_OPAQUE) drawnWord = if (n > 0) GroundShown.Photo else GroundShown.Bg
    }

    private fun DrawScope.ops(e: SaverScenes, b: NpBackdrop?, now: Long, fv: Int, inner: Bleed, fill: Int) {
        val g = laidGround ?: return
        val pair = paired
        val bd = fv >= 0 && !pair
        val ga = groundA(e, now)
        val f = if (fv < 0) pairF(now) else fv
        val a1 = under(ga, f)
        val a2 = over(ga, f)
        if (a1 > 0) {
            if (bd && b != null) backdrop(b, now, a1, inner, fill) else shaded(g, a1, inner, fill, now)
        }
        val fr = frame
        if ((pair || bd) && a2 > 0 && fr != null) shaded(fr, a2, inner, fill, now)
    }

    fun DrawScope.ground(e: SaverScenes, now: Long, inner: Bleed = NO_INSET) {
        begin(inner, now)
        val st = e.stage(now)
        val scene = st == SaverStage.Scene || st == SaverStage.Whoosh || st == SaverStage.Gap
        val g = laidGround
        val ga = groundA(e, now)
        val f = pairF(now)
        if (g != null && under(ga, f) >= NP_OPAQUE && over(ga, f) <= 0) {
            shaded(g, NP_OPAQUE, inner, NP_OPAQUE, now)
            return
        }
        drawRect(if (scene || g != null) Ink.bg else Ink.black)
        ops(e, null, now, -1, inner, NP_OPAQUE)
    }

    fun DrawScope.staged(b: NpBackdrop, now: Long, t16: Long, blur: Boolean, photo: Boolean, inner: Bleed = NO_INSET) {
        begin(inner, now)
        drawRect(Ink.bg)
        val content = t16Parts(now - t16).content
        val fill = NP_OPAQUE - content
        if (blur) {
            val fr = frame
            if (b.shown != null) backdrop(b, now, NP_OPAQUE, inner, 0)
            val a = NP_OPAQUE - content
            if (a <= 0) return
            if (fr != null) {
                shaded(fr, a, inner, fill, now)
                return
            }
            drawRect(Ink.bg, alpha = a / NP_OPAQUE.toFloat())
            if (a >= NP_OPAQUE) drawnWord = GroundShown.Bg
            return
        }
        val g = laidGround ?: return
        val a = if (photo) NP_OPAQUE else NP_OPAQUE - content
        if (a > 0) shaded(g, a, inner, if (photo) fill else NP_OPAQUE, now)
    }

    fun DrawScope.wake(e: SaverScenes, b: NpBackdrop, now: Long, w: SaverWakeGround, art: Int, inner: Bleed = NO_INSET) {
        begin(inner, now)
        if (!w.keep || groundA(e, now) <= 0) return
        if (!w.blur) {
            ops(e, b, now, -1, inner, 0)
            return
        }
        ops(e, b, now, min(w.groundF, NP_OPAQUE - art).coerceIn(0, NP_OPAQUE), inner, 0)
    }
}

internal fun DrawScope.saverStrip(a: Int, grow: Bleed, inner: Bleed) {
    if (a <= 0 || grow == inner) return
    clipRect(grow.left.toFloat(), grow.top.toFloat(), size.width - grow.right, size.height - grow.bottom, ClipOp.Difference) {
        inset(inner.left.toFloat(), inner.top.toFloat(), inner.right.toFloat(), inner.bottom.toFloat()) { drawRect(Ink.bg, alpha = a / NP_OPAQUE.toFloat()) }
    }
}

internal class SaverWakeGround(val keep: Boolean, val blur: Boolean, val groundF: Int) {
    companion object {
        val NONE = SaverWakeGround(false, false, NP_OPAQUE)
    }
}
