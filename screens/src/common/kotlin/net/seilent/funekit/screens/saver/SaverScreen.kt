package net.seilent.funekit.screens.saver

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.seilent.funekit.Kit
import net.seilent.funekit.Scale
import net.seilent.funekit.kit.StatusInk
import net.seilent.funekit.kit.art.KitImage
import net.seilent.funekit.kit.hostGround
import net.seilent.funekit.kit.pxSize
import net.seilent.funekit.kit.rememberCovers
import net.seilent.funekit.kit.saver.SaverGlyphs
import net.seilent.funekit.kit.saver.SaverLay
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.SaverTiles
import net.seilent.funekit.kit.saver.Worker
import net.seilent.funekit.kit.saver.saverLanes
import net.seilent.funekit.screens.host.Bleed
import net.seilent.funekit.screens.host.NpFeeds
import net.seilent.funekit.screens.host.npHasTrack
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.nowplaying.NowPlayingModel
import net.seilent.funekit.screens.music.nowplaying.NpBackdrop
import net.seilent.funekit.screens.music.nowplaying.NpInks
import net.seilent.funekit.screens.music.nowplaying.NpMeasure
import net.seilent.funekit.screens.music.nowplaying.NpPaint
import net.seilent.funekit.screens.music.nowplaying.NpPicture
import net.seilent.funekit.screens.music.nowplaying.NpShown
import net.seilent.funekit.screens.music.nowplaying.npFlat
import net.seilent.funekit.screens.music.nowplaying.npNanosAt
import kotlin.coroutines.CoroutineContext

internal const val SAVER_HZ = 60f

private const val DREAM_WAIT_MS = 500L

private data class TrackAsk(val shown: NpShown, val phone: Boolean, val art: ImageBitmap?, val key: Long?, val starts: Int, val playing: Boolean, val running: Boolean)

internal class SaverParts(val e: SaverScenes, val text: SaverGlyphs, val tiles: SaverTiles, val ground: SaverGround, val store: SaverFrames, val lay: SaverLay)

@Composable
internal fun rememberSaverParts(
    r: SaverRun,
    s: Scale,
    fonts: FontFamily.Resolver,
    work: CoroutineContext,
    scope: CoroutineScope,
    np: NowPlayingModel,
    photo: () -> NpPicture?,
    now: () -> Long,
    onSkip: (Int) -> Unit = {},
    onSeek: (Int, () -> Boolean) -> Unit = { _, _ -> },
    grow: Bleed = Bleed(),
): SaverParts {
    val text = remember(fonts, s.board.fontHanMinPx) { Kit.host.saverGlyphs(fonts, s.board.fontHanMinPx) }
    val w = s.widthPx + grow.left + grow.right
    val h = s.heightPx + grow.top + grow.bottom
    val e = remember(s.board, s.stdPpu, w, h, text) { SaverScenes(s.board, s.stdPpu, w, h, text, r.scenes) }
    val tiles = remember(e, work) { SaverTiles(e, work, r::poke) }
    val ground = remember(s.board) { SaverGround(s.board.backdropRows) }
    val store = remember { SaverFrames(r::poke) }
    val lay = remember(e, tiles) { SaverLay(e, Worker { run -> scope.launch(work) { run() } }, tiles::ask) }
    DisposableEffect(e, lay) {
        r.land(now())
        r.scenes = e
        r.lay = lay
        r.tiles = tiles
        r.ground = ground
        r.store = store
        r.photo = photo
        r.onSkip = onSkip
        r.onSeek = onSeek
        r.unidle = np::unidle
        e.setPositionAt { t -> saverPositionAt(np, t, ::npNanosAt) }
        onDispose {
            r.land(now())
            tiles.drop()
            if (r.scenes === e) {
                r.words.drop(e)
                r.scenes = null
                r.lay = null
                r.tiles = null
                r.ground = null
                r.store = null
                r.photo = { null }
                r.onSkip = {}
                r.onSeek = { _, _ -> }
                r.unidle = {}
            }
        }
    }
    DisposableEffect(store) {
        onDispose { store.drop() }
    }
    return remember(e, text, tiles, ground, store, lay) { SaverParts(e, text, tiles, ground, store, lay) }
}

internal fun saverGround(r: SaverRun, s: Scale, work: CoroutineContext, soon: Boolean, grow: Bleed = Bleed(), pad: Bleed = NO_INSET) {
    val f = r.store ?: return
    val g = r.gate?.value
    val shown = r.up && !r.hiding
    val live = shown || (g != null && g.mode != SaverMode.Off)
    f.tick(r.photo()?.takeIf { g?.blur == true && live && !r.mvDue }, s.widthPx + grow.left + grow.right, s.heightPx + grow.top + grow.bottom, pad, (shown || soon) && !r.groundHeld, s, work)
}

@Composable
internal fun SaverFeeds(
    r: SaverRun,
    p: SaverParts,
    gate: State<SaverGate>,
    np: NowPlayingModel,
    backdrop: NpBackdrop,
    src: MusicSource?,
    phoneArt: KitImage?,
    s: Scale,
    log: (String) -> Unit,
    now: () -> Long,
    mvDue: () -> Boolean = { false },
    mvKnown: () -> Boolean = { true },
    grow: Bleed = Bleed(),
    pad: Bleed = NO_INSET,
) {
    SaverTrackFeeds(r, p, gate, np, now, mvDue, mvKnown)
    SaverLaneFeeds(r, p, gate, np, backdrop, src, phoneArt, s, log, grow, pad)
}

@Composable
internal fun SaverTrackFeeds(
    r: SaverRun,
    p: SaverParts,
    gate: State<SaverGate>,
    np: NowPlayingModel,
    now: () -> Long,
    mvDue: () -> Boolean,
    mvKnown: () -> Boolean,
) {
    val e = p.e
    LaunchedEffect(e) {
        var seen: Long? = null
        snapshotFlow { np.state.let { s -> TrackAsk(np.shown, np.variant, np.shownArt, s.track, s.starts, s.playing, s.anchor.running) } }.collect { a ->
            val n = a.shown
            e.setTrack(n.title, n.artist, n.album, a.phone)
            e.setArt(a.art)
            val pending = a.playing && !a.running
            val again = r.starts.step(a.key, a.starts, pending, a.running) && !a.phone && n.track == a.key
            val moved = seen != null && n.track != seen
            if (moved) r.starts.shown(pending)
            if ((moved || (seen != null && again)) && r.up && !r.hiding) {
                val t = now()
                p.ground.turn(e, t)
                e.trackStart(t)
                val mv = mvDue()
                r.mvDue = mv
                if (r.words.feed(e, np, gate.value.lyricsScene, mv, mvKnown(), t) && !e.mvOnly) e.trackStart(t)
            }
            seen = n.track
            r.poke()
        }
    }
    LaunchedEffect(e) {
        snapshotFlow {
            val l = np.lyrics
            l.revision
            val mv = mvDue()
            Triple(saverLyrKey(l, np.shown.track, np.variant, gate.value.lyricsScene || mv, np.shown.durationMs), mv, mvKnown())
        }.collect { (_, mv, known) ->
            r.mvDue = mv
            val t = now()
            if (r.words.feed(e, np, gate.value.lyricsScene, mv, known, t) && !e.mvOnly) {
                p.ground.turn(e, t)
                e.trackStart(t)
            }
            r.poke()
        }
    }
}

@Composable
internal fun SaverLaneFeeds(
    r: SaverRun,
    p: SaverParts,
    gate: State<SaverGate>,
    np: NowPlayingModel,
    backdrop: NpBackdrop,
    src: MusicSource?,
    phoneArt: KitImage?,
    s: Scale,
    log: (String) -> Unit,
    grow: Bleed = Bleed(),
    pad: Bleed = NO_INSET,
) {
    val e = p.e
    var generation by remember(src) { mutableLongStateOf(0L) }
    LaunchedEffect(src) {
        val lib = src?.library ?: return@LaunchedEffect
        lib.generation.collect { generation = it }
    }
    val ahead = if (r.up) r.slotWant else if (s.board.saverGroundCut) r.groundSoon else r.soon
    SaverSlotFeed(e, ahead && !r.mvDue, np.shown.track, np.shown.art, generation, phoneArt, np.variant, src, log, r)
    LaunchedEffect(backdrop) {
        snapshotFlow { backdrop.revision }.collect { r.poke() }
    }
    val scale = rememberUpdatedState(s)
    val grown = rememberUpdatedState(grow)
    val padded = rememberUpdatedState(pad)
    LaunchedEffect(r) {
        snapshotFlow { listOf(gate.value, backdrop.revision, r.up, r.hiding, r.groundSoon, r.groundHeld, scale.value, grown.value, padded.value) }.collect {
            saverGround(r, scale.value, np.workContext, r.groundSoon, grown.value, padded.value)
            r.poke()
        }
    }
    LaunchedEffect(r) {
        snapshotFlow { np.artFor }.collect { r.poke() }
    }
}

internal fun SaverParts.frame(r: SaverRun, t: Long, backdrop: NpBackdrop, photo: NpPicture?, blur: Boolean, staged: Boolean, art: Boolean, current: (NpPicture) -> Boolean) {
    val shown = backdrop.shown
    ground.feed(e, t, backdrop, store.frameOf(photo), blur, staged, e.startAt >= 0 && shown != null && !r.hiding && !current(shown))
    e.step(t)
    r.slotWant = e.slotWanted(t)
    r.groundHeld = e.groundHeld(t)
    ground.step(e, t, r.hiding)
    r.npReady(t, art)
    r.tick = t
}

internal suspend fun SaverParts.settle(r: SaverRun, t: Long, staged: Boolean): Boolean {
    if (!e.visible(t)) {
        r.faded()
        return false
    }
    r.full = !r.hiding && (staged || e.progress(t) >= 1f)
    if (!r.full || staged || e.npShown(t) || ground.moving(e, t)) return true
    val w = r.wakeAt(t)
    if (w < 0) r.frames.receive() else if (w > t) withTimeoutOrNull(w - t) { r.frames.receive() }
    return true
}

internal fun DrawScope.saverScene(p: SaverParts, paint: NpPaint, t: Long, layer: GraphicsLayer) {
    with(p.ground) { ground(p.e, t, NO_INSET) }
    if (!iludeOps(paint, p.e, p.e.stage(t), t, null, layer)) saverLanes(p.e, t, null)
}

internal fun DrawScope.saverScene(p: SaverParts, paint: NpPaint, t: Long, layer: GraphicsLayer, grow: Bleed, inner: Bleed, cut: Rect) {
    with(p.ground) { ground(p.e, t, inner) }
    var ilude = false
    inset(grow.left.toFloat(), grow.top.toFloat(), grow.right.toFloat(), grow.bottom.toFloat()) {
        clipRect(cut.left, cut.top, cut.right, cut.bottom) { ilude = iludeOps(paint, p.e, p.e.stage(t), t, null, layer) }
    }
    if (!ilude) clipRect { saverLanes(p.e, t, null) }
}

@Composable
internal fun SaverShow(
    feeds: NpFeeds,
    accent: Color,
    accentOff: Boolean,
    blur: Boolean,
    lyricsScene: Boolean,
    status: () -> StatusInk?,
    rate: @Composable () -> Modifier,
    now: () -> Long,
    log: (String) -> Unit,
    current: (track: Long?, shown: NpPicture) -> Boolean = { _, _ -> true },
) {
    val r = remember { SaverRun() }
    val gate = rememberUpdatedState(SaverGate(blur = blur, lyricsScene = lyricsScene))
    SideEffect { r.gate = gate }
    val np = feeds.np
    val b = feeds.backdrop
    val g = feeds.g
    val s = g.s
    val fonts = LocalFontFamilyResolver.current
    val scope = rememberCoroutineScope()
    val photo = remember(b) { { b.shown?.takeIf { !it.whole } } }
    val p = rememberSaverParts(r, s, fonts, np.workContext, scope, np, photo, now)
    SaverFeeds(r, p, gate, np, b, feeds.src, null, s, log, now)
    LaunchedEffect(p) {
        snapshotFlow { r.scenes === p.e && npHasTrack(np) }.first { it }
        val n = np.shown
        p.e.setTrack(n.title, n.artist, n.album, np.variant)
        val due = now() + DREAM_WAIT_MS
        r.soon = true
        r.groundSoon = true
        try {
            while (true) {
                val t = now()
                if (t >= due) break
                p.lay.ahead(t, due)
                withTimeoutOrNull(due - t) { r.frames.receive() }
            }
            r.showAt(now(), due, false, b, photo(), gate.value.blur)
        } finally {
            r.soon = false
            r.groundSoon = false
        }
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val covers = rememberCovers()
    val st by rememberUpdatedState(status)
    val cur by rememberUpdatedState(current)
    val half = remember(g) { npFlat(g) }
    val inks = remember(half, np, measurer, fonts, density, covers) { NpInks(NpMeasure(half.g, measurer, fonts, density, covers), np) }
    LaunchedEffect(inks) { snapshotFlow { np.revision }.collect { inks.prime(now()) } }
    val paint = remember(g, np, half, inks, accent, accentOff) {
        NpPaint(g, np, listOf(half to inks), { np.shownArt }, accent, hideFocus = { false }, status = { st() }, accentOff = accentOff, drawTimes = true)
    }
    val bands = rememberGraphicsLayer()
    Box(Modifier.fillMaxSize().hostGround()) {
        if (r.up) {
            val voted = rate()
            LaunchedEffect(p) {
                val drawn = { q: NpPicture -> if (q.whole) np.artFor == np.shown.track && feeds.coverShown === np.artId else cur(np.shown.track, q) }
                while (true) {
                    val t = withFrameMillis { now() }
                    p.frame(r, t, b, photo(), gate.value.blur, false, np.artFor == np.shown.track, drawn)
                    if (!p.settle(r, t, false)) break
                }
            }
            Canvas(Modifier.offset { IntOffset(s.left, 0) }.pxSize(s.widthPx, s.heightPx).graphicsLayer { alpha = p.e.progress(r.tick) }.then(voted)) {
                saverScene(p, paint, r.tick, bands)
            }
        }
    }
}
