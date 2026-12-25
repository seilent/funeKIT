package net.seilent.funekit.screens.music.artist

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
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.seilent.funekit.Kit
import net.seilent.funekit.Scale
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Chrome
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.PageChrome
import net.seilent.funekit.kit.ThumbLayer
import net.seilent.funekit.kit.art.ArtKey
import net.seilent.funekit.kit.listThumbOf
import net.seilent.funekit.kit.pxAt
import net.seilent.funekit.kit.pxSize
import net.seilent.funekit.kit.rememberLook
import net.seilent.funekit.kit.scrollInto
import net.seilent.funekit.kit.stack.NO_ALBUM
import net.seilent.funekit.kit.stack.PageLayer
import net.seilent.funekit.kit.thumbProps
import net.seilent.funekit.kit.touch.AimRunner
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.FuneList
import net.seilent.funekit.kit.touch.Kind
import net.seilent.funekit.kit.touch.ListTouch
import net.seilent.funekit.kit.touch.RowSpec
import net.seilent.funekit.kit.touch.RowTrack
import net.seilent.funekit.kit.touch.Tap
import net.seilent.funekit.kit.touch.rememberCoast
import net.seilent.funekit.kit.touch.tapTarget
import net.seilent.funekit.px
import net.seilent.funekit.api.Row
import net.seilent.funekit.screens.host.listId
import net.seilent.funekit.screens.host.pagePivotId
import net.seilent.funekit.screens.host.rowId
import net.seilent.funekit.screens.host.screenId
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.hub.tileLights
import net.seilent.funekit.screens.music.lists.quiet
import net.seilent.funekit.screens.music.overlay.SheetTarget
import net.seilent.funekit.screens.music.pivotChromeAt
import net.seilent.funekit.screens.music.pivotSwitch
import net.seilent.funekit.screens.music.pivotWatch

private const val HIDDEN = -1
private const val AHEAD_ROWS = 2

@Composable
private fun artistTouch(pane: ArtistPane, s: Scale, spec: RowSpec): ListTouch {
    val state = remember(pane) { LazyListState(pane.track.drawFirst, 0) }
    val scope = rememberCoroutineScope()
    val coast = rememberCoast(Kind.List, s)
    val touch = remember(pane, state, s.touchPpu, s.stdPpu, s.ppu, spec.pitch, coast) { ListTouch(Kind.List, state, s, scope, pane.track, spec.pitch, coast) }
    DisposableEffect(touch) { onDispose { touch.stop() } }
    SideEffect {
        pane.scaleTo(s.ppu, spec)
        if (!touch.moving && state.firstVisibleItemIndex != pane.track.drawFirst) state.requestScrollToItem(pane.track.drawFirst)
    }
    return touch
}

fun artistSwitch(m: ArtistModel, chrome: Chrome, to: Int, now: Long) = pivotSwitch(m, chrome, to, now)

fun artistSide(m: ArtistModel, now: Long): Int {
    if (m.switchAt == null || !m.switching(now)) return m.pivot
    return if (m.motion.entering(now)) m.pivot else m.switchFrom
}

@Composable
fun ArtistLayer(
    m: ArtistModel,
    draw: ArtistDraw,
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
    onRing: (Int) -> Boolean,
    onAlbum: (Row) -> Unit,
    onPlay: (Int) -> Boolean,
    leavesLit: () -> Boolean = { false },
    pageCovered: Boolean = false,
    onSheet: (SheetTarget) -> Boolean = { false },
    onAlbumRing: (Row) -> Boolean = { false },
) {
    val geo = draw.geo
    val s: Scale = geo.s
    var frame by remember { mutableLongStateOf(now()) }
    val frozenNow = rememberUpdatedState(frozen)
    val touches = m.panes.map { artistTouch(it, s, geo.spec(it.pivot)) }
    val p = m.pivot
    val pn = m.pane
    val t = touches[p]
    for (k in m.panes.indices) AimRunner(m.panes[k].aim, touches[k])
    val switching by remember(m) { derivedStateOf { m.switching(frame) } }
    val side by remember(m) { derivedStateOf { artistSide(m, frame) } }
    SideEffect {
        m.geometry(geo)
        m.lists = touches
        for ((k, tk) in touches.withIndex()) {
            val pk = m.panes[k]
            tk.onScroll = { at ->
                if (k == m.pivot) m.afterScroll(at)
                m.poke()
            }
            if (pk.counted != pk.count) {
                tk.count(pk.count, tk.first)
                pk.counted = pk.count
            }
        }
        m.restoreAt(now())
        if (!switching && chrome.active != m.pivot) chrome.select(m.pivot)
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
                for (q in m.panes) q.press.look(at)
                m.rings.look(at)
                frame = at
                val tt = m.lists.getOrNull(m.pivot)
                m.tick(at, geo.thumb(m.pane.track) != null, tt?.moving == true || tt?.scroll?.dragging == true)
            }
            val tt = m.lists.getOrNull(m.pivot)
            if (m.animating(frame) || tt?.moving == true || tt?.scroll?.dragging == true) continue
            val w = m.wakeAt(frame)
            if (w == null) m.wake.receive() else withTimeoutOrNull(w - frame) { m.wake.receive() }
        }
    }
    LaunchedEffect(m, t) { snapshotFlow { t.px to t.moving }.collect { m.poke() } }

    suspend fun rest() {
        while (true) {
            snapshotFlow { frozenNow.value || m.lists.any { it.moving || it.pressed } }.first { !it }
            if (!m.switching(now())) return
            withFrameMillis {}
        }
    }

    val gen = source?.library?.generation?.collectAsState()?.value ?: -1L
    LaunchedEffect(m, source, gen) {
        val src = source ?: return@LaunchedEffect
        if (gen <= 0L || m.gen == gen) return@LaunchedEffect
        if (m.loads > 0) {
            rest()
            quiet { src.viewed { v -> m.migrate(v, now()) } }
        } else {
            quiet { src.viewed { v -> m.load(v) } }
        }
        m.poke()
    }
    LaunchedEffect(m, source, p, geo, m.loads) {
        val src = source ?: return@LaunchedEffect
        snapshotFlow { pn.track.drawFirst to pn.track.rowAt(pn.track.q + geo.view - 1) }.distinctUntilChanged().conflate().collect { (f, l) ->
            quiet { m.show(m.pageView(src), p, f - AHEAD_ROWS, l + AHEAD_ROWS) }
            m.poke()
        }
    }
    LaunchedEffect(m, source, geo, m.loads) {
        val src = source ?: return@LaunchedEffect
        val cache = Kit.host.art
        val albums = m.panes[ARTIST_ALBUMS]
        snapshotFlow { (albums.track.drawFirst to albums.track.rowAt(albums.track.q + geo.view - 1)) to albums.paging.window }.distinctUntilChanged().collectLatest { (rows, _) ->
            src.artWalk {
                val keys = HashSet<ArtKey>()
                var refused = false
                quiet {
                    withContext(Dispatchers.IO) {
                        m.pageView(src).let { v ->
                            for (r in maxOf(0, rows.first - AHEAD_ROWS)..minOf(albums.count - 1, rows.second + AHEAD_ROWS)) {
                                val ref = albums.row(r)?.art ?: continue
                                if (m.loadArt(v, cache, ref, geo.side)) refused = true
                                keys += m.cover.key(m.art, ref, geo.side)
                            }
                        }
                    }
                }
                if (keys.isNotEmpty()) m.keepArt(keys)
                val songs = m.panes[ARTIST_SONGS]
                val near = { t: RowTrack, n: Int -> maxOf(0, t.drawFirst - AHEAD_ROWS)..minOf(n - 1, t.rowAt(t.q + geo.view - 1) + AHEAD_ROWS) }
                draw.keep(near(albums.track, albums.count).mapNotNull { albums.row(it) }.toSet(), near(songs.track, songs.count).mapNotNull { m.songModel(it) }.toSet())
                m.poke()
                refused
            }
        }
    }
    LaunchedEffect(m, source) {
        val src = source ?: return@LaunchedEffect
        src.player.state.collectLatest { st ->
            val tr = st.track
            m.track = tr
            m.playing = if (tr == null) null else quiet { src.viewed { v -> v.trackIds(tr) } }
        }
    }

    val keyTap: (Int) -> Unit = { r ->
        if (p != ARTIST_ALBUMS) onPlay(r) else pn.row(r)?.let(onAlbum)
    }
    val keyRing: (Int) -> Unit = { i -> onRing(i) }
    SideEffect {
        m.keyTap = keyTap
        m.keyRing = keyRing
    }

    fun ringTap(): Tap {
        var started = false
        var i = -1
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
                m.poke()
            },
            onLong = {
                val target = m.ringTarget(i)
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
                    i = geo.ringAt(o.x, o.y - s.headerDrop)
                    if (i >= 0) m.ringDown(i, now())
                    m.poke()
                }
            },
        )
    }

    val rowTap: (Int) -> Tap? = { r ->
        if (!live) {
            null
        } else {
            var started = false
            var id: Long? = null
            var loads = -1
            fun held(): Int = if (id != null && m.loads == loads) r else id?.let(pn::rowOf) ?: -1
            Tap(
                onPress = {},
                onCancel = {
                    if (id != null) {
                        pn.press.cancel(now())
                        m.poke()
                    }
                },
                onCut = {
                    pn.press.drop()
                    pn.glow.off()
                    m.poke()
                },
                onTap = {
                    val at = held()
                    if (at >= 0) {
                        pn.press.tap(now())
                        pn.aimTo(scrollInto(pn.track.topOf(at), pn.track.topOf(at + 1) - pn.track.topOf(at), pn.track))
                        val row = pn.row(at)
                        if (p == ARTIST_ALBUMS) {
                            if (row != null && r == pn.ringRow) {
                                if (!onAlbumRing(row)) pn.press.untap(now())
                            } else if (row != null) {
                                onAlbum(row)
                            }
                        } else if (!onPlay(at)) {
                            pn.press.untap(now())
                        }
                        m.poke()
                    } else if (id != null) {
                        pn.press.cancel(now())
                        m.poke()
                    }
                },
                onLong = {
                    val target = m.target(p, held())
                    if (target != null && onSheet(target)) {
                        pn.press.reset()
                        pn.glow.off()
                        m.poke()
                        true
                    } else {
                        false
                    }
                },
                onAt = { o ->
                    if (!started) {
                        started = true
                        val at = now()
                        val row = if (r < pn.count) pn.row(r) else null
                        if (row != null) {
                            id = row.id
                            loads = m.loads
                            m.listDown()
                            val was = pn.focus.row
                            pn.focus.set(r, pn.count, at, true)
                            pn.focus.setUnpress(was)
                            pn.ringRow = if (p == ARTIST_ALBUMS && geo.rowRingAt(o.x, o.y - s.headerDrop - geo.boxTop + t.over + t.px - t.topOf(r))) r else -1
                            pn.press.down(r, at)
                            if (pn.ringRow != r) pn.glow.arm(r, at)
                            m.poke()
                        }
                    }
                },
            )
        }
    }

    val watch = Modifier.pivotWatch(m, chrome, live, now)
    val half = px((Tok.detailBlockRing + Tok.detailRingGap) / ArtistGeo.RING_HALF, s.stdPpu)
    val ringBand = Edges(0, geo.ringCy - half, geo.blockRight, geo.ringCy + half)
    PageLayer(visible, frozen, Modifier.pxSize(s.widthPx, s.heightPx), drop = s.headerDrop, watch = watch) { covered ->
        val block = rememberLook(m, draw, hideFocus, snap, covered = covered) { Triple(m.name, (0 until RINGS).map { m.ringLook(it, frame, hideFocus) }, m.gone) }
        Canvas(Modifier.pxSize(s.widthPx, s.heightPx)) {
            with(draw) { block(block.value.second, null, "artist") }
        }
        if (live && !geo.landscape) Box(Modifier.pxAt(ringBand).tapTarget(a, ringTap(), name = { "${screenId(m.page)}/rings" }))
        Column(
            (if (geo.landscape) Modifier.pxAt(Edges(geo.listLeft, 0, s.widthPx, s.heightPx)) else Modifier).graphicsLayer {
                alpha = if (switching) 0f else 1f
            },
        ) {
            Box(Modifier.pxSize(s.widthPx - geo.listLeft, geo.boxTop))
            key(p) {
                FuneList(
                    a, t, Modifier.pxSize(s.widthPx - geo.listLeft, geo.view), if (live) 0 else HIDDEN, rowTap,
                    name = { listId(m.page) },
                    rowName = { r -> pn.row(r)?.let { rowId(m.page, it) } },
                ) {
                    items(pn.count) { r ->
                        val look = rememberLook(p, r, m, hideFocus, pageCovered, snap, covered = covered) { m.look(p, r, frame, hideFocus) }
                        val data = rememberLook(p, r, m, covered = covered) {
                            val row = pn.row(r)
                            Triple(row, if (p == ARTIST_ALBUMS) row?.art?.let { m.cover.of(m.art, it, geo.side) } else null, m.hiddenAlbum to m.litAlbum(row?.id ?: NO_ALBUM))
                        }
                        Canvas(Modifier.pxSize(s.widthPx - geo.listLeft, t.rowHeight(r))) {
                            data.value
                            if (geo.listLeft == 0) {
                                with(draw) { row(p, r, look.value, null, "", !m.onRings && !hideFocus && !pageCovered) }
                            } else {
                                translate(-geo.listLeft.toFloat(), 0f) { with(draw) { row(p, r, look.value, null, "", !m.onRings && !hideFocus && !pageCovered) } }
                            }
                        }
                    }
                }
            }
        }
        if (live && geo.landscape) Box(Modifier.pxAt(ringBand).tapTarget(a, ringTap(), name = { "${screenId(m.page)}/rings" }))
        if (p == ARTIST_ALBUMS) {
            val lights = rememberLook(m, draw, hideFocus, covered = covered) { draw.restGlows(frame, hideFocus) }
            Canvas(
                Modifier.pxSize(s.widthPx, s.heightPx).graphicsLayer {
                    alpha = if (switching) 0f else 1f
                    translationY = -t.over
                },
            ) { lights.value?.let { tileLights(it, geo.bottom, s, null) } }
        }
        val at = m.switchAt
        if (switching && at != null) {
            val shownAt = if (side == m.pivot) at + Tok.motion_pivotOut.toLong() else at
            Box(
                Modifier.pxSize(s.widthPx, s.heightPx).graphicsLayer {
                    translationX = m.motion.dx(frame, s.ppu).toFloat()
                    alpha = m.motion.alpha(frame)
                },
            ) {
                key(side) {
                    val k = side
                    Canvas(Modifier.pxSize(s.widthPx, s.heightPx)) { with(draw) { content(k, shownAt, hideFocus, pageCovered, null, "artist") } }
                }
            }
        }
        val bar = listThumbOf(s, geo.boxTop, geo.bottom, m.panes[side].count, m.panes[side].track.pitch, 0L)
        if (bar != null) key(side, m.panes[side].count) { ThumbLayer(bar, covered, snap) { thumbProps(geo.thumb(m.panes[side].track), m.thumbAlpha(frame)) } }
        PageChrome(chrome, a, { pivotChromeAt(chrome, frame) }, onPivot = { artistSwitch(m, chrome, it, now()) }, onHeader = if (live) onBack else null, leavesLit = leavesLit, pivotName = { pagePivotId(m, it) })
    }
}
