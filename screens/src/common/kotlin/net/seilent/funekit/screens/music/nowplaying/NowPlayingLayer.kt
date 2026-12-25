package net.seilent.funekit.screens.music.nowplaying

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.toIntSize
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import net.seilent.funekit.fxU
import net.seilent.funekit.kit.Covers
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.StatusInk
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.pxSize
import net.seilent.funekit.kit.RowGlow
import net.seilent.funekit.kit.rememberLook
import net.seilent.funekit.kit.stack.PageLayer
import net.seilent.funekit.kit.statusRow
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.Tap
import net.seilent.funekit.kit.touch.tapTarget
import net.seilent.funekit.screens.host.Bleed
import net.seilent.funekit.screens.host.bleed

private const val HIDDEN = -1

private class VariantHold(old0: GraphicsLayer, live0: GraphicsLayer) {
    var old = old0
    var live = live0
    var drawn: Boolean? = null

    fun swap() {
        val o = old
        old = live
        live = o
        drawn = null
    }
}

enum class NpStill { Live, Show, Hide }

private class PageHold(val layer: GraphicsLayer) {
    var drawn: NpStill? = null
}

private fun seekEdges(h: NpHalf, bandX: Int): Edges {
    val r = h.g.seekBand
    val top = h.y - h.dy
    val x = h.x + bandX
    return Edges(x + r.x0, maxOf(h.y, top + r.y0), x + r.x1, minOf(h.y + h.clip, top + r.y1))
}

const val NP_ID = "np"
const val NP_LYRICS = "np/lyrics"

fun npPartAt(m: NowPlayingModel, halves: List<NpHalf>, x: Float, y: Float, now: Long): String? {
    val h = halves.at(x, y) ?: return null
    return m.partAt(h.g, h.ux(x), h.uy(y), now)?.id
}

class NpTouch(private val m: NowPlayingModel, private val halves: List<NpHalf>, private val act: (NpAct) -> Unit, private val seek: (Long) -> Unit, private val artHold: () -> Boolean = { false }) {
    private var fresh = false
    private var cur: NpHalf? = null

    fun press() {
        fresh = true
    }

    fun at(x: Float, y: Float, now: Long) {
        if (fresh) {
            fresh = false
            val h = halves.at(x, y)
            cur = h
            if (h != null) m.down(h.g, h.ux(x), h.uy(y), now) else m.wake(now)
            return
        }
        val h = cur ?: return
        if (m.seeking) m.seekMove(h.g, h.ux(x))
    }

    fun cancel(now: Long) {
        fresh = false
        cur = null
        m.cancel(now)
    }

    fun hold(): Boolean {
        val h = cur ?: return false
        if (m.mvHost && m.markHold()) {
            cur = null
            fresh = false
            act(NpAct.LyricsOther)
            return true
        }
        if (!m.hold(h.g)) return m.artHit(h.g, NpPart.Art in h.parts) && artHold()
        cur = null
        fresh = false
        act(NpAct.Info)
        return true
    }

    fun tap(now: Long) {
        fresh = false
        val h = cur ?: return
        cur = null
        if (m.seeking) {
            m.seekUp(h.g, m.seekX)?.let(seek)
            return
        }
        val a = m.tap(h.g, now)
        if (a != NpAct.None) act(a)
    }
}

@Composable
fun NowPlayingLayer(
    m: NowPlayingModel,
    g: NpLayout,
    covers: Covers?,
    art: ImageBitmap?,
    status: StatusInk?,
    a: Arbiter,
    accent: Color,
    accentOff: Boolean,
    now: () -> Long,
    live: Boolean,
    visible: Boolean,
    frozen: Boolean,
    hideFocus: Boolean,
    snap: Int,
    onAct: (NpAct) -> Unit,
    onSeek: (Long) -> Unit,
    split: NpSplit? = null,
    backdrop: NpBackdrop? = null,
    onArtHold: () -> Boolean = { false },
    asleep: Boolean = false,
    variantFade: Boolean = false,
    bandX: Int = 0,
    grow: Bleed = Bleed(),
    halfInks: List<NpInks>,
    under: () -> Boolean = { false },
    still: NpStill = NpStill.Live,
    drawn: NpDrawn? = null,
) {
    val s = g.s
    val halves = remember(g, split) { split?.halves ?: listOf(npFlat(g)) }
    val measurer = rememberTextMeasurer()
    val fonts = LocalFontFamilyResolver.current
    val density = LocalDensity.current
    val measures = remember(halves, measurer, fonts, density, covers) { halves.map { NpMeasure(it.g, measurer, fonts, density, covers) } }
    var frame by remember { mutableLongStateOf(now()) }
    val beat = remember { LongArray(1) { npNanosAt(now()) } }
    val woke = remember(asleep) { if (asleep) -1L else now() }
    val clock = remember(woke) { { maxOf(frame, woke) } }
    val artNow by rememberUpdatedState(art)
    val visibleNow by rememberUpdatedState(visible)
    val asleepNow by rememberUpdatedState(asleep)
    val frozenNow by rememberUpdatedState(frozen)
    val underNow by rememberUpdatedState(under)
    val nowNow by rememberUpdatedState(now)
    val halvesNow by rememberUpdatedState(halves)
    val inksNow by rememberUpdatedState(halfInks)
    val held = remember(m) { derivedStateOf { frozenNow && !underNow() } }
    LaunchedEffect(m) {
        fun seen() = listOf(m.revision, m.lyrics.revision, held.value, visibleNow, m.lyricsShown(), m.keySeeking, m.art, artNow, inksNow)
        while (true) {
            if (asleepNow) snapshotFlow { asleepNow }.first { !it }
            var more = false
            val was = withFrameMillis { at ->
                if (visibleNow && (m.art == null || artNow != null)) m.bare = if (artNow == null) m.shown.track else null
                m.stepTo(at, !held.value)
                beat[0] = npNanosAt(at)
                frame = at
                more = visibleNow && inksNow.any { it.wrapLyrics(at) }
                seen()
            }
            if (more || m.animating(frame)) continue
            val due = npTimesDue(halvesNow.holding(NpPart.Times).g, m, frame, beat[0])
            val wake = listOfNotNull(m.wakeAt(frame), due).minOrNull()
            val wait = suspend { snapshotFlow { seen() }.first { it != was } }
            if (wake == null) wait() else withTimeoutOrNull(maxOf(1L, wake - nowNow())) { wait() }
        }
    }
    val shown by remember(m, clock) { derivedStateOf { m.shownAt(clock()) } }
    val variant = m.variant
    val faces = m.faces()
    val inks = remember(shown, variant, measures, faces) { measures.map { it.ink(shown, variant, faces) } }
    val times by remember(m, halves, clock) {
        derivedStateOf {
            val t = clock()
            val n = if (t == frame) beat[0] else npNanosAt(t)
            halves.map { npTimes(it.g, m, t, n) }
        }
    }
    val time = remember(times, measures) { measures.zip(times) { me, t -> me.time(t) } }
    val act by rememberUpdatedState(onAct)
    val seek by rememberUpdatedState(onSeek)
    val artHold by rememberUpdatedState(onArtHold)
    val touch = remember(m, halves) { NpTouch(m, halves, { act(it) }, { seek(it) }, { artHold() }) }
    val liveNow by rememberUpdatedState(live)
    val owner = remember { Any() }
    LaunchedEffect(m, owner, bandX) {
        snapshotFlow { if (liveNow && !m.lyricsShown() && m.seekShown()) seekEdges(halvesNow.holding(NpPart.Times), bandX) else null }.collect { m.band(owner, it) }
    }
    DisposableEffect(m, owner) { onDispose { m.band(owner, null) } }
    val page = rememberGraphicsLayer()
    val pageHold = remember(page) { PageHold(page) }
    val stillNow by rememberUpdatedState(still)
    PageLayer(visible, frozen, Modifier.pxSize(s.widthPx, s.heightPx)) {
        Box(
            Modifier.pxSize(s.widthPx, s.heightPx).drawWithContent {
                val st = stillNow
                if (st == NpStill.Live) {
                    pageHold.drawn = st
                    drawContent()
                } else {
                    if (st != pageHold.drawn || pageHold.layer.size != size.toIntSize()) {
                        pageHold.layer.record { this@drawWithContent.drawContent() }
                        pageHold.drawn = st
                    }
                    drawLayer(pageHold.layer)
                }
            },
        ) {
            if (backdrop != null) {
                Box(Modifier.fillMaxSize().drawWithContent { clipRect { this@drawWithContent.drawContent() } }.bleed(grow)) {
                    NpBackdropLayer(backdrop, now, dim = { t -> fxU(m.lyrics.dim(t)) }, dimming = { t -> m.lyrics.dimming(t) }, watch = { m.lyrics.revision })
                }
            }
            val lyr = m.lyricsView
            val fade = remember(m, clock) {
                derivedStateOf {
                    m.lyrics.revision
                    if (m.lyricsView) m.lyrics.fade(clock()) else null
                }
            }.value
            val on = m.lyrics.on(variant)
            val lyricsNow = lyr && (!variant || m.lyrics.phoneLyrics) && (if (fade != null && fade.from) !on else on)
            val k = fade?.alpha ?: 1f
            val cut = held.value
            val back = rememberLook(m, hideFocus, snap, covered = cut) { npBackLook(m, clock(), hideFocus) }
            val text = rememberLook(m, halves, covered = cut) { halves.map { npTextLook(m, it.g, clock()) } }
            val mark = rememberLook(m, covered = cut) { npMarkLook(m, clock()) }
            val rings = rememberLook(m, hideFocus, snap, covered = cut) { npRingsLook(m, clock(), hideFocus) }
            val statusAlpha = rememberLook(m, covered = cut) { npStatusAlpha(m, clock()) }
            val glow = rememberLook(m, covered = cut) { npTitleGlow(m, clock()) }
            val fading = remember(m, clock) { derivedStateOf { npFadeLook(m, clock()) } }
            val artFade = remember(m, clock) { derivedStateOf { npArtFade(m, clock()) } }
            val full = Modifier.pxSize(s.widthPx, s.heightPx)
            val one = rememberGraphicsLayer()
            val two = rememberGraphicsLayer()
            val hold = remember(one, two) { VariantHold(one, two) }
            val gate by rememberUpdatedState(variantFade)
            LaunchedEffect(m) {
                snapshotFlow { gate }.collect { if (!it) m.variantLand() }
            }
            LaunchedEffect(m) {
                snapshotFlow { m.revision }.collect {
                    if (!m.variantHeld) return@collect
                    val t = withFrameMillis { it }
                    if (m.variantRuns(t, gate, hold.drawn == !m.variant)) hold.swap()
                }
            }
            Box(
                full.drawWithContent {
                    val look = fading.value
                    val v = look.frame
                    val live = hold.live
                    val old = hold.old
                    old.scaleX = 1f
                    old.scaleY = 1f
                    if (v != null && v.from) {
                        old.alpha = v.alpha
                        drawLayer(old)
                        return@drawWithContent
                    }
                    if (!look.held) {
                        live.record { this@drawWithContent.drawContent() }
                        hold.drawn = m.variant
                    }
                    if (v != null) {
                        old.alpha = 0f
                        drawLayer(old)
                    }
                    val z = v?.scale ?: 1f
                    live.alpha = v?.alpha ?: 1f
                    live.scaleX = z
                    live.scaleY = z
                    if (v != null) live.pivotOffset = Offset(v.ox * size.width, v.oy * size.height)
                    drawLayer(live)
                },
            ) {
                Canvas(full) { npBackRings(halves, back.value, k) }
                if (lyricsNow) {
                    val lh = halves.holding(NpPart.Art)
                    NpLyrics(m.lyrics, m, lh.g, halfInks[halves.indexOf(lh)].lyrics(), a, now, lh, { visibleNow }) { k }
                } else {
                    Canvas(full) {
                        halves.forEachIndexed { i, h ->
                            val t = text.value[i]
                            npHalf(h) {
                                fun drawArt() { if (NpPart.Art in h.parts) npArt(h.g, art, variant, k, artFade.value, t.covers) }
                                if (h.g.landscape) drawArt()
                                if (NpPart.Top in h.parts) npTop(h.g, inks[i], variant, k, null)
                                if (!h.g.landscape) drawArt()
                                if (NpPart.Title in h.parts) npTitle(h.g, inks[i], variant, k, null, glow.value?.let { RowGlow(m.titleGlow, it) }, mark.value.shown)
                            }
                        }
                    }
                    Canvas(full) { halves.forEach { h -> if (NpPart.Mark in h.parts) npHalf(h) { npMark(h.g, mark.value, k, null) } } }
                    if (drawn != null) DisposableEffect(drawn, visible) { onDispose { drawn.clear() } }
                    val drew: ((NpTimes) -> Unit)? = if (drawn == null) {
                        null
                    } else {
                        { t ->
                            if (visibleNow && k > 0f && t.shown) {
                                drawn.set(t, Snapshot.withoutReadObservation { clock().let { npPlace(m, it, if (it == frame) beat[0] else npNanosAt(it)) } })
                            } else {
                                drawn.clear()
                            }
                        }
                    }
                    Canvas(full) {
                        halves.forEachIndexed { i, h ->
                            val t = text.value[i]
                            if (NpPart.Times in h.parts) {
                                npHalf(h) { npTimeBand(h.g, time[i], t.shown.durationMs, accent, k, null) }
                                drew?.invoke(time[i].t)
                            }
                        }
                    }
                }
                Canvas(full) { halves.forEachIndexed { i, h -> if (NpPart.Rings in h.parts) npHalf(h) { npRings(h.g, rings.value, k, null, inks[i].faces) } } }
                if (status != null) Canvas(full) { halves.forEach { h -> if (NpPart.Status in h.parts) npHalf(h) { statusRow(status, accent, accentOff, statusAlpha.value * k) } } }
                Box(
                    full.tapTarget(
                        a,
                        Tap(
                            onPress = { touch.press() },
                            onCancel = { touch.cancel(now()) },
                            onTap = { touch.tap(now()) },
                            onLong = { touch.hold() },
                            onAt = { o -> touch.at(o.x - bandX, o.y, now()) },
                        ),
                        if (live) 0 else HIDDEN,
                        name = { NP_ID },
                        part = { o -> npPartAt(m, halves, o.x - bandX, o.y, now()) },
                    ),
                )
            }
        }
    }
}
