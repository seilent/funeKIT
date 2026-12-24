package net.seilent.funekit.screens.host

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import net.seilent.funekit.Scale
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.nowplaying.CoverBlur
import net.seilent.funekit.screens.music.nowplaying.NowPlayingModel
import net.seilent.funekit.screens.music.nowplaying.NpBackdrop
import net.seilent.funekit.screens.music.nowplaying.NpFeed
import net.seilent.funekit.screens.music.nowplaying.NpPicture
import kotlin.coroutines.CoroutineContext

class NpFeeds(val np: NowPlayingModel, val g: NpLayout, val backdrop: NpBackdrop, val src: MusicSource?) {
    var feed: NpFeed? by mutableStateOf(null)
        internal set
    var coverShown: Any? = null
        internal set
}

@Composable
fun NpGround(
    b: NpBackdrop,
    cover: Boolean,
    art: ImageBitmap?,
    artId: Any?,
    backdrop: StateFlow<NpPicture?>,
    scale: Scale,
    work: CoroutineContext,
    now: () -> Long,
    cut: (same: Boolean) -> Boolean,
    grow: Bleed = Bleed(),
    onShown: (id: Any?, same: Boolean) -> Unit = { _, _ -> },
): Boolean = NpCoverGround(b, cover, art, artId, backdrop, scale, work, now, cut, grow, grow, null, false, false, onShown)

@Composable
internal fun NpCoverGround(
    b: NpBackdrop,
    cover: Boolean,
    art: ImageBitmap?,
    artId: Any?,
    backdrop: StateFlow<NpPicture?>,
    scale: Scale,
    work: CoroutineContext,
    now: () -> Long,
    cut: (same: Boolean) -> Boolean,
    grow: Bleed,
    saverGrow: Bleed,
    covers: SaverCover?,
    under: Boolean,
    pre: Boolean,
    onShown: (id: Any?, same: Boolean) -> Unit,
): Boolean {
    val pic by backdrop.collectAsState()
    var blurred by remember { mutableStateOf<Blurred?>(null) }
    var showing by remember { mutableStateOf<Any?>(null) }
    var applied by remember { mutableStateOf<NpPicture?>(null) }
    LaunchedEffect(art, cover, under, pre, scale, grow, saverGrow) {
        val paged = cover || pre
        if (!paged && !under || art == null || blurred?.of(art, scale, grow, saverGrow, paged) == true) return@LaunchedEffect
        fun w(g: Bleed): Int = scale.widthPx + g.left + g.right
        fun h(g: Bleed): Int = scale.heightPx + g.top + g.bottom
        val prev = blurred
        val keepPage = prev?.takeIf { it.art === art && it.scale == scale && w(it.grow) == w(grow) && h(it.grow) == h(grow) }?.picture
        val keepSaver = prev?.takeIf { it.art === art && it.scale == scale && w(it.saverGrow) == w(saverGrow) && h(it.saverGrow) == h(saverGrow) }?.saver
        val same = w(saverGrow) == w(grow) && h(saverGrow) == h(grow)
        val (page, saver) = withContext(work) {
            val src = if (paged && keepPage == null || saverGrow != grow && !same && keepSaver == null) CoverBlur.pixels(art) else null
            val page = keepPage ?: if (paged) src?.let { CoverBlur.blurred(it, art.width, art.height, w(grow), h(grow), scale) }?.let { NpPicture(it, whole = true) } else null
            ensureActive()
            val saver = when {
                saverGrow == grow -> null
                same -> page
                else -> keepSaver ?: src?.let { CoverBlur.blurred(it, art.width, art.height, w(saverGrow), h(saverGrow), scale) }?.let { NpPicture(it, whole = true) }
            }
            page to saver
        }
        blurred = Blurred(art, scale, grow, page, artId, saverGrow, saver, paged || keepPage != null)
    }
    val done = blurred?.takeIf { it.of(art, scale, grow, saverGrow, cover) }
    val wait = cover && art != null && done == null
    val want = (if (cover) done?.picture else null) ?: pic
    LaunchedEffect(want, wait) {
        if (wait) return@LaunchedEffect b.end(now)
        covers?.shown(want, done?.takeIf { saverGrow != grow && want != null && want === it.picture }?.saver, scale.widthPx + saverGrow.left + saverGrow.right, scale.heightPx + saverGrow.top + saverGrow.bottom)
        val id = done?.takeIf { want != null && it.picture === want }?.artId
        val t = now()
        val same = id != null && id === showing
        if (same && b.fading(t)) b.swap(want) else b.set(want, t, cut = cut(same))
        showing = id
        applied = want
        onShown(id, same)
        b.end(now)
    }
    SideEffect { covers?.behind = done?.takeIf { under }?.saver }
    return wait || want != applied
}

private suspend fun NpBackdrop.end(now: () -> Long) {
    while (fading(now())) delay(Tok.motion_backdropFade.toLong())
    stepTo(now())
}

@Composable
fun rememberNpFeeds(
    src: MusicSource?,
    phone: StateFlow<PhoneSession?>,
    backdrop: StateFlow<NpPicture?>,
    scale: Scale,
    work: CoroutineContext,
    log: (String) -> Unit,
    now: () -> Long,
    lyrics: Boolean,
    cover: (NpPicture?) -> Boolean = { it == null },
    cut: (same: Boolean) -> Boolean = { true },
): NpFeeds {
    val g = remember(scale) { NpLayout(scale) }
    val np = remember { NowPlayingModel() }
    val b = remember { NpBackdrop() }
    np.workContext = work
    np.lyricsView = lyrics
    val p by phone.collectAsState()
    val feed = NowPlayingFeed(np, g, src, p, null, log, now)
    val pic by backdrop.collectAsState()
    val feeds = remember(g, src) { NpFeeds(np, g, b, src) }
    NpGroundFeed(b, cover(pic), np.art?.takeIf { !np.artPhone }, np.artId, backdrop, g.s, work, now, cut) { id, _ -> feeds.coverShown = id }
    feeds.feed = feed
    return feeds
}

@Composable
private fun NpGroundFeed(
    b: NpBackdrop,
    cover: Boolean,
    art: ImageBitmap?,
    artId: Any?,
    backdrop: StateFlow<NpPicture?>,
    scale: Scale,
    work: CoroutineContext,
    now: () -> Long,
    cut: (same: Boolean) -> Boolean,
    onShown: (id: Any?, same: Boolean) -> Unit,
) {
    NpGround(b, cover, art, artId, backdrop, scale, work, now, cut, onShown = onShown)
}

internal class SaverCover {
    var page: NpPicture? = null
        private set
    var saver: NpPicture? = null
        private set
    var behind: NpPicture? by mutableStateOf<NpPicture?>(null, referentialEqualityPolicy())
    private var wantW = -1
    private var wantH = -1
    private var builtW = -1
    private var builtH = -1

    fun want(w: Int, h: Int) {
        wantW = w
        wantH = h
    }

    fun shown(page: NpPicture?, saver: NpPicture?, w: Int, h: Int) {
        this.page = page
        this.saver = saver
        builtW = w
        builtH = h
    }

    fun of(p: NpPicture): NpPicture? = if (p !== page) p else if (saver != null && (builtW != wantW || builtH != wantH)) null else saver ?: p
}

private class Blurred(val art: ImageBitmap, val scale: Scale, val grow: Bleed, val picture: NpPicture?, val artId: Any?, val saverGrow: Bleed, val saver: NpPicture?, val paged: Boolean) {
    fun of(a: ImageBitmap?, s: Scale, g: Bleed, sg: Bleed, c: Boolean): Boolean = art === a && scale == s && grow == g && (sg == g || saverGrow == sg) && (paged || !c)
}
