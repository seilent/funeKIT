package net.seilent.funekit.screens.host

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import net.seilent.funekit.Kit
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.api.Busy
import net.seilent.funekit.api.Disconnected
import net.seilent.funekit.api.Heart
import net.seilent.funekit.api.LibraryState
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Lyrics
import net.seilent.funekit.api.NoCard
import net.seilent.funekit.api.PlayerState
import net.seilent.funekit.api.Repeat
import net.seilent.funekit.api.Row
import net.seilent.funekit.api.Stale
import net.seilent.funekit.kit.Play
import net.seilent.funekit.kit.Toast
import net.seilent.funekit.kit.art.KitImage
import net.seilent.funekit.kit.art.largeArt
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.stack.Turn
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.nowplaying.HeartTurn
import net.seilent.funekit.screens.music.nowplaying.NowPlayingModel
import net.seilent.funekit.screens.music.nowplaying.NpAct
import net.seilent.funekit.screens.music.nowplaying.NpFeed
import net.seilent.funekit.screens.music.nowplaying.NpInks
import net.seilent.funekit.screens.music.nowplaying.NpQueueRead
import net.seilent.funekit.screens.music.nowplaying.NpReadKey
import net.seilent.funekit.screens.music.nowplaying.NpScope
import net.seilent.funekit.screens.music.nowplaying.NpShown
import net.seilent.funekit.screens.music.nowplaying.NpSide
import net.seilent.funekit.screens.music.nowplaying.PhoneLyrics
import net.seilent.funekit.screens.music.nowplaying.PhoneRepeat
import net.seilent.funekit.screens.music.nowplaying.PhoneTrack
import net.seilent.funekit.screens.music.nowplaying.Variant
import net.seilent.funekit.screens.music.nowplaying.npReady
import net.seilent.funekit.screens.music.nowplaying.quietly
import net.seilent.funekit.screens.music.overlay.SheetDone
import net.seilent.funekit.screens.music.overlay.listEdit

const val FAV_ADDED = "added to favorites"
const val FAV_REMOVED = "removed from favorites"
const val DISLIKED = "disliked"
const val DISLIKE_REMOVED = "dislike removed"
private const val SKIP_MS = 30000L

private val noState = MutableStateFlow(PlayerState())
private val noLibrary = MutableStateFlow(LibraryState())
private val noRevision = MutableStateFlow(0L)
private val noDislikes = MutableStateFlow(false)

fun playOf(feed: NpFeed?): Play = when (feed) {
    is NpFeed.Own -> if (feed.state.queueSize == 0) Play.None else if (feed.state.playing) Play.Playing else Play.Paused
    is NpFeed.Phone -> if (feed.track.playing) Play.Playing else if (feed.track.paused) Play.Paused else Play.None
    null -> Play.None
}

internal fun leadOf(np: NowPlayingModel): String = if (np.variant) np.shown.from else np.shown.artist

fun nextRepeat(r: Repeat): Repeat = when (r) {
    Repeat.Off -> Repeat.All
    Repeat.All -> Repeat.One
    Repeat.One -> Repeat.Off
}

fun nextPhoneRepeat(r: PhoneRepeat): PhoneRepeat = when (r) {
    PhoneRepeat.Off -> PhoneRepeat.All
    PhoneRepeat.All -> PhoneRepeat.One
    PhoneRepeat.One -> PhoneRepeat.Off
}

fun npHasTrack(np: NowPlayingModel): Boolean = np.shown.track != null

internal fun npShowsTrack(np: NowPlayingModel): Boolean {
    val s = np.shown
    if (s.track == null) return false
    val art = np.phone?.let { it.art != null } ?: (s.art != null)
    return art || s.title.isNotBlank() || s.artist.isNotBlank() || s.album.isNotBlank()
}

internal fun npInfoTrack(np: NowPlayingModel): Long? = if (np.state.service != null) null else np.shown.track

fun npReadIn(np: NowPlayingModel, src: MusicSource): Boolean {
    val k = np.readKey ?: return false
    if (np.queueRead?.key != k) return false
    val s = src.player.state.value
    return k.track == s.track && k.index == s.index && k.queueRevision == s.queueRevision && k.queueSize == s.queueSize &&
        k.repeat == s.repeat && k.generation == src.library.generation.value && k.library == src.library.state.value
}

private class ArtRead(val img: KitImage?, val pic: Long?, val scope: NpScope)

private suspend fun artRead(source: MusicSource, ref: ArtRef, side: Int): ArtRead? {
    val revision = source.library.artRevision.value
    return quietly {
        withContext(Dispatchers.IO) {
            source.viewed { v ->
                var pic: Long? = null
                val img = largeArt(side, { pic = it }) { v.art(ref, side) }
                ArtRead(img, pic, NpScope(source.library, v.generation, revision))
            }
        }
    }
}

internal suspend fun npSideRead(np: NowPlayingModel, source: MusicSource, n: NpSide, log: (String) -> Unit) {
    if (!np.sideReads.add(n.key)) return
    try {
        val r = artRead(source, n.ref, n.px) ?: return
        when {
            r.pic == null -> npReady.drop(n.ref, n.px, r.scope)
            r.img == null -> log("now playing slide art copy failed at side ${n.px}")
            else -> np.sideLands(n, r.img, r.pic, r.scope)
        }
    } finally {
        np.sideReads -= n.key
    }
}

suspend fun queueRows(source: MusicSource, s: PlayerState, next: Int): Triple<Row?, List<Row>, Long?> {
    if (s.index < 0) return Triple(null, emptyList(), null)
    val from = if (s.index > 0) s.index - 1 else 0
    val page = source.viewed { it.page(Listing.Queue, from, s.index - from + 1 + next) }
    val got = page.rows
    val prev = when {
        s.index > 0 -> got.firstOrNull()
        s.repeat == Repeat.All && s.queueSize > 1 -> source.viewed { it.page(Listing.Queue, s.queueSize - 1, 1).rows }.firstOrNull()
        else -> null
    }
    val rows = got.drop(s.index - from).take(1 + next).toMutableList()
    val wrap = minOf(next, s.queueSize - 1) - (rows.size - 1)
    if (s.repeat == Repeat.All && rows.isNotEmpty() && wrap > 0) rows += source.viewed { it.page(Listing.Queue, 0, wrap).rows }.take(wrap)
    return Triple(prev, rows, page.generation)
}

internal suspend fun npQueueRead(np: NowPlayingModel, source: MusicSource, s: PlayerState, key: NpReadKey, log: (String) -> Unit, now: () -> Long) {
    val (prev, rows, generation) = try {
        queueRows(source, s, key.next)
    } catch (e: Exception) {
        if (e !is Busy && e !is Disconnected && e !is NoCard && e !is Stale) throw e
        log("now playing queue read at ${s.index}: ${e.message}")
        np.readEnds(NpQueueRead.Failed(key, e))
        return
    }
    np.prevId = prev?.id
    np.prevArt = prev?.art
    np.nextArt = rows.getOrNull(1)?.art
    np.shownScope = generation?.let { source.library to it }
    val n = NpShown.of(rows)
    if (np.shown.track == null) np.sync(n, now()) else np.changed(n, now())
    np.readEnds(if (rows.isEmpty()) NpQueueRead.NoRow(key) else NpQueueRead.Shown(key, rows))
}

internal suspend fun npMark(np: NowPlayingModel, l: Lyrics, track: Long): Boolean {
    if (!np.lyricsView) return l.lyrics(track) != null
    np.lyrics.read(l, track, np.workContext)
    return np.lyrics.has(track)
}

internal suspend fun npPhoneMark(np: NowPlayingModel, pl: PhoneLyrics, t: PhoneTrack, shown: Long): Boolean {
    if (!np.lyricsView) return pl.lyrics(t) != null
    np.lyrics.readPhone(pl, t, shown, np.workContext)
    return np.lyrics.has(shown)
}

@Composable
fun NowPlayingFeed(np: NowPlayingModel, g: NpLayout, src: MusicSource?, phone: PhoneSession?, phoneLyrics: PhoneLyrics? = null, log: (String) -> Unit, now: () -> Long): NpFeed? {
    val own by (src?.player?.state ?: noState).collectAsState()
    val generation by (src?.library?.generation ?: noRevision).collectAsState()
    val library by (src?.library?.state ?: noLibrary).collectAsState()
    val lyricsRevision by (src?.lyrics?.revision ?: noRevision).collectAsState()
    val favoritesRevision by (src?.favorites?.revision ?: noRevision).collectAsState()
    val dislikes by (src?.favorites?.dislikes ?: noDislikes).collectAsState()
    val phoneRevision by (phoneLyrics?.revision ?: noRevision).collectAsState()
    val pick = Variant.pick(if (src != null) own else null, phone?.track)
    val edge = (pick is NpFeed.Phone) != np.variant
    var due by remember(np) { mutableStateOf(false) }
    var last by remember(np) { mutableStateOf<NpFeed?>(np.phone?.let { NpFeed.Phone(it) }) }
    LaunchedEffect(edge, np, phone?.track) {
        due = false
        if (!edge) return@LaunchedEffect
        var t = now()
        var held = false
        while (!np.variantDue(t, held)) {
            t = withFrameMillis { now() }
            held = true
        }
        due = true
    }
    val feed = when {
        !edge || due -> pick
        np.variant -> phone?.track?.let { NpFeed.Phone(it) } ?: last
        src != null -> NpFeed.Own(own)
        else -> null
    }
    LaunchedEffect(feed, src) {
        last = feed
        when (feed) {
            is NpFeed.Own -> {
                np.speedsOf = { src?.player?.caps?.speeds.orEmpty() }
                np.feed(feed.state)
            }
            is NpFeed.Phone -> {
                np.feed(feed.track)
                val n = NpShown.of(feed.track)
                if (np.shown.track == null) np.sync(n, now()) else np.changed(n, now())
            }
            null -> np.clear()
        }
    }
    val fed = (feed as? NpFeed.Own)?.state
    LaunchedEffect(fed?.track, fed?.index, fed?.queueRevision, fed?.queueSize, fed?.repeat, src, g.nextTracks, generation, library) {
        val s = fed
        val source = src
        if (s == null || source == null) {
            np.noRead()
            return@LaunchedEffect
        }
        val key = np.readStarts { NpReadKey(it, s.track, s.index, s.queueRevision, s.queueSize, s.repeat, generation, library, g.nextTracks) }
        npQueueRead(np, source, s, key, log, now)
    }
    val track = np.shown.track
    LaunchedEffect(track, src, np.variant, np.lyricsView, lyricsRevision, favoritesRevision, dislikes, phoneLyrics, phoneRevision) {
        val source = src
        val pl = phoneLyrics
        val p = np.phone
        if (np.variant && pl != null && track != null && p != null) {
            np.heartIs(track, null)
            np.mark = quietly { npPhoneMark(np, pl, p, track) } == true
            return@LaunchedEffect
        }
        if (track == null || source == null || np.variant) {
            np.heartIs(track, null)
            np.mark = false
            return@LaunchedEffect
        }
        np.heartRead(source.favorites, track)
        np.mark = quietly { npMark(np, source.lyrics, track) } == true
    }
    val ref = np.shown.art
    val phoneArt = phone?.track?.art
    val variant = np.variant
    LaunchedEffect(track, ref, g.artSide, phoneArt, variant) {
        np.artSide = g.artSide
        val key = listOf(track, ref, g.artSide, phoneArt, variant)
        if (np.artKey == key) return@LaunchedEffect
        val source = src
        var pic = 0L
        fun shows() = np.shown.track == track && np.shown.art == ref
        fun failed() {
            if (!shows()) return
            if (ref != np.artRef || np.art == null || np.artPhone) {
                np.art = null
                np.artKey = null
            }
            np.artFor = track
        }
        val warm = np.warm?.takeIf { it.track == track && it.ref == ref && it.side == g.artSide }
        val img = when {
            variant -> phoneArt?.let { p -> withContext(Dispatchers.Default) { Kit.host.raster.let { it.compose(it.square(p, g.artSide)) } } }
            ref == null || source == null -> null
            warm != null -> {
                np.warm = null
                pic = warm.pic
                Kit.host.raster.compose(npReady.put(ref, g.artSide, warm.image, warm.pic, warm.scope))
            }
            else -> {
                var got: ArtRead? = null
                source.artWalk {
                    got = artRead(source, ref, g.artSide)
                    if (got == null) failed()
                    got == null
                }
                val r = checkNotNull(got) { "an art walk ends on an answered read" }
                when {
                    r.pic == null -> {
                        npReady.drop(ref, g.artSide, r.scope)
                        null
                    }
                    r.img == null -> {
                        log("now playing art copy failed at side ${g.artSide}")
                        failed()
                        return@LaunchedEffect
                    }
                    else -> {
                        pic = r.pic
                        Kit.host.raster.compose(npReady.put(ref, g.artSide, r.img, r.pic, r.scope))
                    }
                }
            }
        }
        if (variant) {
            np.artPhone = true
            np.art = img
            np.artKey = key
            np.artRef = null
            np.artFor = track
            return@LaunchedEffect
        }
        if (!shows()) return@LaunchedEffect
        val drawn = track?.let(np::coverOf)
        np.landArt(img, pic, ref)
        if (img != null && drawn == null && np.bare == track) np.lateArt(track)
        np.artKey = key
        np.artFor = track
    }
    return pick
}

suspend fun npSkip(d: Int, np: NowPlayingModel, src: MusicSource?, phone: PhoneSession?) {
    if (np.variant) {
        val p = phone ?: return
        p.skip(d)
        return
    }
    val player = src?.player ?: return
    if (d > 0) player.next() else player.prev()
}

private fun heartToast(t: HeartTurn): String = when (t.to) {
    Heart.Favorite -> FAV_ADDED
    Heart.Disliked -> DISLIKED
    Heart.None -> if (t.from == Heart.Disliked) DISLIKE_REMOVED else FAV_REMOVED
}

suspend fun npAct(a: NpAct, np: NowPlayingModel, src: MusicSource?, phone: PhoneSession?, toast: Toast, now: () -> Long) {
    if (np.variant) {
        val p = phone ?: return
        when (a) {
            NpAct.Toggle -> p.toggle()
            NpAct.Shuffle -> p.shuffle?.let { np.shufflePhone(it) }
            NpAct.Repeat -> p.repeat?.let { np.repeatPhone(nextPhoneRepeat(np.phoneRepeatOn), it) }
            else -> Unit
        }
        return
    }
    val source = src ?: return
    when (a) {
        NpAct.Favorite -> {
            val t = np.shown.track ?: return
            val title = np.shown.title
            var turn: HeartTurn? = null
            listEdit(true, "") { turn = np.heart(source.favorites, t) }?.let {
                if (it is SheetDone.Toast) toast.show(now(), it.line, it.title)
                return
            }
            toast.show(now(), heartToast(turn ?: return), title)
        }
        NpAct.Shuffle -> np.shuffle(source.player)
        NpAct.Repeat -> np.repeat(source.player, nextRepeat(np.repeatOn))
        NpAct.SkipBack -> if (np.bookRings()) source.player.skip(-SKIP_MS)
        NpAct.SkipAhead -> if (np.bookRings()) source.player.skip(SKIP_MS)
        else -> Unit
    }
}

fun <S : Any> npAtTurn(t: Turn<S>, inks: NpInks, isNp: (S) -> Boolean) {
    if (listOf(t.from, t.to).any { it != null && isNp(it) }) inks.prime(t.at)
}
