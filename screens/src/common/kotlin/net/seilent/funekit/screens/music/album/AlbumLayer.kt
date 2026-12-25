package net.seilent.funekit.screens.music.album

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.seilent.funekit.Kit
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.core.roundHalfUp
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Chrome
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.PageChrome
import net.seilent.funekit.kit.ThumbLayer
import net.seilent.funekit.kit.ThumbRect
import net.seilent.funekit.kit.listThumbOf
import net.seilent.funekit.kit.motion.Curves
import net.seilent.funekit.kit.motion.lerp
import net.seilent.funekit.kit.penPx
import net.seilent.funekit.kit.pxAt
import net.seilent.funekit.kit.pxSize
import net.seilent.funekit.kit.rememberLook
import net.seilent.funekit.kit.stack.PageLayer
import net.seilent.funekit.kit.thumbProps
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.FuneList
import net.seilent.funekit.kit.touch.Kind
import net.seilent.funekit.kit.touch.ListAim
import net.seilent.funekit.kit.touch.ListTouch
import net.seilent.funekit.kit.touch.RowSpec
import net.seilent.funekit.kit.touch.Tap
import net.seilent.funekit.kit.touch.rememberCoast
import net.seilent.funekit.kit.touch.tapTarget
import net.seilent.funekit.kit.word
import net.seilent.funekit.api.FailFast
import net.seilent.funekit.screens.host.listId
import net.seilent.funekit.screens.host.pagePivotId
import net.seilent.funekit.screens.host.rowId
import net.seilent.funekit.screens.host.screenId
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.accentShown
import net.seilent.funekit.screens.music.lists.quiet
import net.seilent.funekit.screens.music.overlay.SheetTarget
import net.seilent.funekit.screens.music.pivotChromeAt

private const val HIDDEN = -1
private const val AHEAD_ROWS = 2

@Composable
private fun albumTouch(m: AlbumModel, geo: AlbumGeo, spec: RowSpec): ListTouch {
    val s = geo.s
    val state = remember(m) { LazyListState(m.track.drawFirst, 0) }
    val scope = rememberCoroutineScope()
    val coast = rememberCoast(Kind.List, s)
    val touch = remember(m, state, s.touchPpu, s.stdPpu, s.ppu, spec.pitch, coast) { ListTouch(Kind.List, state, s, scope, m.track, spec.pitch, coast) }
    DisposableEffect(touch) { onDispose { touch.stop() } }
    SideEffect {
        if (m.ppu > 0f && m.ppu != s.ppu) m.track.rescale(m.ppu, s.ppu, spec)
        m.ppu = s.ppu
        m.geometry(geo)
        if (!touch.moving && state.firstVisibleItemIndex != m.track.drawFirst) state.requestScrollToItem(m.track.drawFirst)
    }
    return touch
}

@Composable
fun AlbumLayer(
    m: AlbumModel,
    draw: AlbumDraw,
    chrome: Chrome,
    source: MusicSource?,
    a: Arbiter,
    now: () -> Long,
    live: Boolean,
    visible: Boolean,
    frozen: Boolean,
    hideFocus: Boolean,
    snap: Int,
    onBack: () -> Unit,
    leavesLit: () -> Boolean = { false },
    pageCovered: Boolean = false,
    onPlay: ((Int) -> Boolean)? = null,
    onSheet: (SheetTarget) -> Boolean = { false },
    onRing: (Int) -> Boolean = { false },
) {
    val geo = draw.geo
    val s: Scale = geo.s
    val scope = rememberCoroutineScope()
    var frame by remember { mutableLongStateOf(now()) }
    val focusShown = accentShown(hideFocus, pageCovered)
    val frozenNow = rememberUpdatedState(frozen)
    val t = albumTouch(m, geo, geo.spec())
    SideEffect {
        m.lists = listOf(t)
        t.band = { geo.band(m.track.lift) }
        t.onScroll = { at ->
            m.afterScroll(at)
            m.fadeFocus()
            m.poke()
        }
        if (m.counted != m.count) {
            t.count(m.count, t.first)
            m.counted = m.count
            if (m.song != null && m.count > 0) {
                m.song = null
                m.aimTo(m.intoView(m.focus.row))
            }
        }
        m.restoreAt(now())
    }
    DisposableEffect(m) {
        onDispose {
            m.lists = emptyList()
            m.keyTap = null
            m.keyRing = null
        }
    }

    LaunchedEffect(m, geo) {
        while (true) {
            withFrameMillis { at ->
                m.press.look(at)
                m.rings.look(at)
                frame = at
                m.tick(at, geo.thumb(m.track) != null, t.moving || t.scroll.dragging)
            }
            if (m.animating(frame) || t.moving || t.scroll.dragging) continue
            val w = m.wakeAt(frame)
            if (w == null) m.wake.receive() else withTimeoutOrNull(w - frame) { m.wake.receive() }
        }
    }
    LaunchedEffect(m, t) { snapshotFlow { t.px to t.moving }.collect { m.poke() } }

    suspend fun rest() {
        snapshotFlow { frozenNow.value || t.moving || t.pressed }.first { !it }
    }

    val gen = source?.library?.generation?.collectAsState()?.value ?: -1L
    LaunchedEffect(m, source, gen) {
        val src = source ?: return@LaunchedEffect
        if (gen <= 0L || m.gen == gen) return@LaunchedEffect
        if (m.total >= 0) {
            rest()
            quiet { src.viewed { v -> m.migrate(v, now()) } }
            t.count(m.count, t.first)
            m.counted = m.count
        } else {
            quiet {
                src.viewed { v ->
                    if (m.head == null) m.readHead(v)
                    m.load(v)
                }
            }
        }
        m.poke()
    }
    LaunchedEffect(m, source, geo, m.loads) {
        val src = source ?: return@LaunchedEffect
        snapshotFlow { m.track.drawFirst to m.track.rowAt(m.track.q + geo.view - 1) }.distinctUntilChanged().conflate().collect { (f, l) ->
            quiet { m.show(m.pageView(src), f - AHEAD_ROWS, l + AHEAD_ROWS) }
            m.poke()
        }
    }
    val loads = m.loads
    LaunchedEffect(m, source, m.head?.art, geo, loads) {
        val src = source ?: return@LaunchedEffect
        val ref = m.head?.art ?: return@LaunchedEffect
        if (loads == 0) return@LaunchedEffect
        val cache = Kit.host.art
        src.artWalk {
            val refused = quiet {
                withContext(Dispatchers.IO) {
                    m.pageView(src).let { v -> m.loadArt(v, cache, ref, geo.large) or m.loadArt(v, cache, ref, geo.grid) }
                }
            } == true
            m.poke()
            refused
        }
    }
    LaunchedEffect(m, source) {
        val src = source ?: return@LaunchedEffect
        src.player.state.collect { st -> m.play(st) }
    }
    LaunchedEffect(m, source, m.loads) {
        val src = source ?: return@LaunchedEffect
        src.player.state.collectLatest { st -> m.follow(src.player, st) }
    }
    LaunchedEffect(m, m.aims) {
        if (m.aims == 0) return@LaunchedEffect
        val n = m.aims
        val cuts = t.cuts
        val from = m.track.q.toFloat()
        val aim = ListAim(m.aim)
        val to = aim.to.toFloat()
        val d = Tok.motion_scroll
        var t0 = -1L
        var e = 0f
        t.aim = aim
        try {
            while (e < d) {
                if (t.scroll.dragging || t.moving || t.cuts != cuts || t.aim !== aim) break
                withFrameMillis { at ->
                    if (t0 < 0) t0 = at
                    e = (at - t0).toFloat()
                    if (t.cuts == cuts && t.aim === aim) t.toPx(roundHalfUp(lerp(from, to, Curves.easeIn.at((e / d).coerceIn(0f, 1f)))))
                }
            }
        } finally {
            if (t.aim === aim) t.aim = null
            if (n > m.aimed) m.aimed = n
        }
    }

    fun play(r: Int): Boolean {
        val open = onPlay
        val src = source
        if (open != null) return open(r)
        if (src != null) scope.launch(FailFast) { quiet { m.tap(r, src) } }
        return true
    }
    val keyTap: (Int) -> Unit = { r -> play(r) }
    val keyRing: (Int) -> Unit = { i -> onRing(i) }
    SideEffect {
        m.keyTap = keyTap
        m.keyRing = keyRing
    }

    val rowTap: (Int) -> Tap? = { r ->
        if (!live) {
            null
        } else {
            var started = false
            var valid = false
            Tap(
                onPress = {},
                onCancel = {
                    if (valid) {
                        m.press.cancel(now())
                        m.poke()
                    }
                },
                onCut = {
                    m.press.drop()
                    m.glow.off()
                    m.poke()
                },
                onTap = {
                    if (valid) {
                        m.press.tap(now())
                        m.aimTo(m.intoView(r))
                        if (!play(r)) m.press.untap(now())
                        m.poke()
                    }
                },
                onLong = {
                    val target = if (valid) m.target(r) else null
                    if (target != null && onSheet(target)) {
                        m.press.reset()
                        m.glow.off()
                        m.poke()
                        true
                    } else {
                        false
                    }
                },
                onAt = {
                    if (!started) {
                        started = true
                        val at = now()
                        if (r < m.count && m.row(r) != null) {
                            valid = true
                            m.focus.set(r, m.count, at, true)
                            m.onRings = false
                            m.press.down(r, at)
                            m.glow.arm(r, at)
                            m.poke()
                        }
                    }
                },
            )
        }
    }

    fun headTap(): Tap {
        var started = false
        var i = -1
        var head = false
        var art = false
        return Tap(
            onPress = { started = false },
            onCancel = {
                if (i >= 0) m.rings.cancel(now())
                m.poke()
            },
            onCut = {
                m.rings.drop()
                m.poke()
            },
            onTap = {
                if (i >= 0) {
                    m.rings.tap(now())
                    if (!onRing(i)) m.rings.untap(now())
                }
                if (art) m.artTap()
                m.poke()
            },
            onLong = {
                val target = if (i >= 0 || head) m.albumTarget() else null
                if (target != null && onSheet(target)) {
                    m.rings.reset()
                    m.poke()
                    true
                } else {
                    false
                }
            },
            onAt = { o ->
                if (!started) {
                    started = true
                    val y = o.y - s.headerDrop
                    i = m.ringAt(o.x, y)
                    head = i < 0 && m.headAt(o.x, y)
                    art = head && m.artAt(o.x, y)
                    if (i >= 0) m.ringDown(i, now())
                    m.poke()
                }
            },
        )
    }

    PageLayer(visible, frozen, Modifier.pxSize(s.widthPx, s.heightPx), drop = s.headerDrop) { covered ->
        val art = rememberLook(m, geo, covered = covered) {
            val l = m.track.lift
            Triple(m.source(l), m.block(l).art, m.hidden && !m.gone)
        }
        Box(
            Modifier.pxAt(Edges(geo.artX, 0, geo.artX + geo.large, geo.large)).graphicsLayer {
                val l = m.track.lift
                val e = geo.artRect(l)
                val src = art.value.first.coerceAtLeast(1)
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = e.w.toFloat() / src
                scaleY = e.h.toFloat() / src
                translationY = e.y0.toFloat()
            },
        ) {
            Canvas(Modifier.pxSize(geo.large, geo.large)) {
                val (side, img, hide) = art.value
                if (hide) return@Canvas
                if (img == null) {
                    drawRect(Ink.tile, Offset.Zero, Size(side.toFloat(), side.toFloat()))
                } else {
                    drawImage(img, dstOffset = IntOffset.Zero, dstSize = IntSize(side, side))
                }
            }
        }
        val lines = rememberLook(m, draw, covered = covered) { m.head to m.gone }
        Box(Modifier.pxSize(geo.clipRight, s.heightPx).graphicsLayer { clip = true }) {
            Box(
                Modifier.pxSize(geo.clipRight, s.heightPx).graphicsLayer {
                    translationX = geo.textXPx(m.track.lift).toFloat()
                    clip = true
                },
            ) {
                Canvas(
                    Modifier.pxSize(geo.clipRight, s.heightPx).graphicsLayer {
                        val l = m.track.lift
                        translationX = penPx(geo.textX64(l)) - geo.textXPx(l) - geo.edge
                    },
                ) {
                    lines.value
                    val l = draw.lines() ?: return@Canvas
                    val x = geo.edge.toFloat()
                    word(l.first, x, geo.artistBase.toFloat(), Ink.white, Roles.npArtist.alpha)
                    word(l.second, x, geo.albumBase.toFloat(), Ink.white, Roles.npAlbum.alpha)
                }
            }
        }
        Column(if (geo.landscape) Modifier.pxAt(Edges(geo.rowsLeft, 0, s.widthPx, s.heightPx)) else Modifier) {
            Box(Modifier.pxSize(s.widthPx - geo.rowsLeft, geo.top - geo.above))
            FuneList(
                a, t, Modifier.pxSize(s.widthPx - geo.rowsLeft, geo.view + geo.above), if (live) 0 else HIDDEN, rowTap,
                name = { listId(m.page) },
                rowName = { r -> m.row(r)?.let { rowId(m.page, it) } },
            ) {
                items(m.count) { r ->
                    val look = rememberLook(r, m, hideFocus, pageCovered, snap, covered = covered) { m.look(r, frame, focusShown) }
                    val data = rememberLook(r, m, covered = covered) { m.rowModel(r) }
                    val ink = remember(data.value, draw) { data.value?.let(draw::ink) }
                    Canvas(Modifier.pxSize(s.widthPx - geo.rowsLeft, geo.pitch)) { with(draw) { row(look.value, ink, null, "", focusShown) } }
                }
            }
        }
        val ringRow = rememberLook(m, hideFocus, snap, covered = covered) { Triple(m.ringLooks(frame, hideFocus), m.track.lift, m.track.q) }
        Canvas(Modifier.pxSize(s.widthPx, s.heightPx)) {
            val (looks, lift, q) = ringRow.value
            with(draw) { rings(looks, lift, q, null, "album") }
        }
        if (live) Box(Modifier.pxAt(geo.headBand).tapTarget(a, headTap(), name = { "${screenId(m.page)}/head" }))
        if (live && geo.landscape) Box(Modifier.pxAt { geo.artBand(m.track.lift) }.tapTarget(a, headTap(), name = { "${screenId(m.page)}/head/art" }))
        val tb = geo.textBand
        if (live && tb != null) Box(Modifier.pxAt(tb).tapTarget(a, headTap(), name = { "${screenId(m.page)}/head/text" }))
        val count = m.count
        val bar = listThumbOf(geo.s, geo.top - geo.above, geo.bottom, count, geo.pitch, 0L)
        val len by remember(geo, m, count) { derivedStateOf { geo.thumb(m.track)?.let { it.y1 - it.y0 } } }
        val n = len
        if (bar != null && n != null) key(count, n) { ThumbLayer(ThumbRect(bar.x0, 0, bar.x1, n), covered, snap) { thumbProps(geo.thumb(m.track), m.fade.at(frame)) } }
        PageChrome(chrome, a, { pivotChromeAt(chrome, frame) }, onPivot = {}, onHeader = if (live) onBack else null, leavesLit = leavesLit, pivotName = { pagePivotId(m, it) })
    }
}
