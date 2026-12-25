package net.seilent.funekit.screens.music.nowplaying

import androidx.compose.runtime.SnapshotMutationPolicy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import net.seilent.funekit.Kit
import net.seilent.funekit.fx
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Glow
import net.seilent.funekit.kit.art.ArtKey
import net.seilent.funekit.kit.art.KitImage
import net.seilent.funekit.kit.motion.Curves
import net.seilent.funekit.kit.motion.Press
import net.seilent.funekit.kit.motion.VariantMotion
import net.seilent.funekit.kit.np.NP_BACK
import net.seilent.funekit.kit.np.NP_HEART
import net.seilent.funekit.kit.np.NP_MARK
import net.seilent.funekit.kit.np.NP_PRESSES
import net.seilent.funekit.kit.np.NP_RINGS
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.stack.PadKey
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.api.Favorites
import net.seilent.funekit.api.Heart
import net.seilent.funekit.api.Library
import net.seilent.funekit.api.Player
import net.seilent.funekit.api.PlayerState
import net.seilent.funekit.api.Repeat
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.math.ceil

class NpSlide {
    var touch = false
    var armed = false
    var locked = false
    var live = false
    var up = false
    var lock = 0f
    var d = 0f
    var from = 0f
    var w = 0f
    var start: Long? = null
    var next: Long? = null
    var prev: Long? = null
    var target: Long? = null
    var dir = 0
    var upAt = -1L
    var landAt = -1L
    var landedAt = -1L
    var shownAt = -1L
    var cap = 0L
    internal var sides: List<NpSide> = emptyList()
    internal var leaving: ImageBitmap? = null
}

private class SeekAsk(val track: Long?, val ms: Long)

private class RingAsk<T : Any>(val to: T, val track: Long? = null)

private class RingAsks<T : Any> {
    var now by mutableStateOf<RingAsk<T>?>(null)
    val turn = Mutex()
}

internal class HeartTurn(val from: Heart?, val to: Heart)

private fun nextHeart(h: Heart, three: Boolean): Heart = when (h) {
    Heart.None -> Heart.Favorite
    Heart.Favorite -> if (three) Heart.Disliked else Heart.None
    Heart.Disliked -> if (three) Heart.None else Heart.Favorite
}

enum class NpAct { None, Back, Queue, Favorite, Lyrics, LyricsSheet, Controls, Shuffle, Repeat, Toggle, Info, LyricsOther, SkipBack, Speed, SkipAhead }

sealed interface NpSpot {
    val id: String

    data object Seek : NpSpot {
        override val id: String get() = "seek"
    }

    data object Back : NpSpot {
        override val id: String get() = "back"
    }

    data object Mark : NpSpot {
        override val id: String get() = "mark"
    }

    data class Ring(val i: Int) : NpSpot {
        override val id: String get() = "ring/$i"
    }

    data object Title : NpSpot {
        override val id: String get() = "title"
    }

    data object Art : NpSpot {
        override val id: String get() = "art"
    }
}

private const val PERCENT = 100
private const val PHONE_ASK_MS = 1000L

internal suspend fun <T> quietly(block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

fun speedFace(pct: Int): String {
    val whole = pct / PERCENT
    val part = pct % PERCENT
    return if (part == 0) whole.toString() else "$whole." + (PERCENT + part).toString().drop(1).trimEnd('0')
}

private fun progress(e: Long, d: Long): Float = if (d > 0) (e.toFloat() / d).coerceIn(0f, 1f) else 1f

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private val sameEdges = object : SnapshotMutationPolicy<Edges?> {
    override fun equivalent(a: Edges?, b: Edges?): Boolean = if (a == null || b == null) a === b else a.same(b)
}

internal class NpWarm(val track: Long, val ref: ArtRef, val side: Int, val image: KitImage, val pic: Long, val scope: NpScope)

internal class NpSide(val track: Long, val ref: ArtRef, val px: Int, val asked: NpScope) {
    var art: ImageBitmap? by mutableStateOf(null)
        private set
    private var pic = 0L
    private var scope: NpScope? = null
    val key: Pair<ArtKey.Cover, NpScope> get() = ArtKey.Cover(ref, px) to asked

    fun land(img: ImageBitmap, p: Long, s: NpScope) {
        art = img
        pic = p
        scope = s
    }

    fun got(s: NpScope?): Pair<Long, ImageBitmap>? = art?.takeIf { scope == s }?.let { pic to it }
}

class NowPlayingModel {
    var shown by mutableStateOf(NpShown.None)
        private set
    internal var shownScope: Pair<Library, Long>? = null
    var readKey by mutableStateOf<NpReadKey?>(null)
        private set
    var queueRead by mutableStateOf<NpQueueRead?>(null)
        private set
    private var starts = 0L
    var state by mutableStateOf(PlayerState())
        private set
    internal var speedsOf: () -> List<Int> = { emptyList() }
    private var facesKey: List<Int>? = null
    private var facesHeld: List<String> = emptyList()
    var phone: PhoneTrack? by mutableStateOf(null)
        private set
    var heart by mutableStateOf(Heart.None)
        private set
    private var heartTrack: Long? by mutableStateOf(null)
    private var heartEdits = 0
    var mark by mutableStateOf(false)
    var art: ImageBitmap? by mutableStateOf(null)
    var artKey: Any? = null
    internal var artFor: Long? by mutableStateOf(null)
    internal var bare: Long? = null
    private var artLate: Long? = null
    private var artFrom = -1L
    var artPhone = false
    internal var artPic = 0L
    internal var artRef: ArtRef? = null
    internal var artId: Any? = null
    internal var artSide = 0
    internal var warm: NpWarm? = null
    var ring by mutableIntStateOf(0)
        private set
    var titleFocus by mutableStateOf(false)
        private set
    var revision by mutableIntStateOf(0)
        private set
    var seeking by mutableStateOf(false)
        private set
    var seekX by mutableStateOf(0f)
        private set
    var phoneShuffle by mutableStateOf(false)
    var phoneRepeat by mutableStateOf(false)
    var seekBand by mutableStateOf<Edges?>(null, sameEdges)
        private set
    private var bandOwner: Any? = null

    val variant: Boolean get() = phone != null
    val lyrics = LyricsModel()
    var lyricsView by mutableStateOf(false)
    var workContext: CoroutineContext = Dispatchers.Default

    fun lyricsShown(): Boolean = lyricsView && lyrics.shown(variant)
    val press = Array(NP_PRESSES) { i -> Press().also { it.scaled = i == NP_MARK } }
    val titleGlow = Glow()

    private var held = NpShown.None
    private var heldMark = false
    private var varEdge = false
    private var varIn = false
    private var varAt = -1L
    var heldPos = 0L
        private set
    var bottomBand = true
    private var heldNout = false
    internal var keySeekPos by mutableLongStateOf(-1L)
        private set
    internal var keySeekDur by mutableLongStateOf(0L)
        private set
    internal val keySeeking: Boolean get() = keySeekPos >= 0
    private var asked by mutableStateOf<SeekAsk?>(null)
    private val shuffles = RingAsks<Boolean>()
    private val repeats = RingAsks<Repeat>()
    private val hearts = RingAsks<Heart>()
    private val phoneShuffles = RingAsks<Boolean>()
    private val phoneRepeats = RingAsks<PhoneRepeat>()
    private var inputAt = 0L
    internal var knobAt = -1L
    internal var idle = false
        private set
    internal var idleAt = -1L
        private set
    private var idleFrom = 1f
    private var idleTo = 1f
    private var touchDown = false
    private var markDown = false
    internal var mvHost = false
    private var downX = 0f
    private var downY = 0f
    private var seekTrack: Long? = null
    private var geoSeek = 0L
    private var cancelled = false

    private fun bump() {
        revision++
    }

    internal var variantDue: (Long, Boolean) -> Boolean = { _, _ -> true }

    private fun phoneIs(p: PhoneTrack?) {
        val edge = (p == null) != (phone == null)
        phone = p
        if (!edge) return
        lyrics.land(p != null)
        for (k in press) k.reset()
        varEdge = true
    }

    internal val variantHeld: Boolean get() = varEdge

    internal fun variantRuns(now: Long, gate: Boolean, held: Boolean): Boolean {
        if (!varEdge) return false
        varEdge = false
        val f = variantFade(now)
        val run = gate && (f != null || held)
        varIn = variant
        varAt = if (run) now else -1L
        bump()
        return run && f?.from != true
    }

    internal fun variantLand() {
        if (!varEdge && varAt < 0) return
        varEdge = false
        varAt = -1L
        bump()
    }

    internal fun variantFade(now: Long): VariantMotion.Frame? {
        if (varAt < 0) return null
        val d = if (varIn) VariantMotion.Dir.In else VariantMotion.Dir.Out
        val e = now - varAt
        return if (e < VariantMotion.total(d)) VariantMotion.frame(d, e) else null
    }

    internal fun variantFading(now: Long): Boolean = varEdge || variantFade(now) != null

    fun feed(s: PlayerState) {
        if (s == state && phone == null) return
        state = s
        phoneIs(null)
        bump()
    }

    fun feed(p: PhoneTrack) {
        if (p == phone) return
        phoneIs(p)
        bump()
    }

    internal fun readStarts(key: (Long) -> NpReadKey): NpReadKey = key(++starts).also { readKey = it }

    internal fun noRead() {
        readKey = null
    }

    internal fun readEnds(r: NpQueueRead) {
        queueRead = r
    }

    internal fun landArt(img: ImageBitmap?, pic: Long, ref: ArtRef?) {
        when {
            img != null && pic == artPic && art != null && !artPhone -> Unit
            img != null && ref == artRef -> {
                art = img
                artPic = pic
            }
            else -> {
                art = img
                artPic = pic
                artId = Any()
            }
        }
        artPhone = false
        artRef = ref
    }

    private fun scopeNow(): NpScope? = shownScope?.let { (library, generation) -> NpScope(library, generation, library.artRevision.value) }

    private fun readyArt(ref: ArtRef, s: NpScope?): Pair<Long, ImageBitmap>? {
        val held = art
        if (ref == artRef && held != null && !artPhone) return artPic to held
        if (s == null || artSide <= 0) return null
        return npReady.ready(ref, artSide, s)?.let { (pic, img) -> pic to Kit.host.raster.compose(img) }
    }

    private fun take(n: NpShown): Boolean {
        val ref = n.art ?: return false
        if (variant) return false
        val s = scopeNow()
        val (pic, img) = readyArt(ref, s) ?: slide.sides.firstOrNull { it.track == n.track && it.px == artSide }?.got(s) ?: return false
        landArt(img, pic, ref)
        artFor = n.track
        return true
    }

    private fun show(n: NpShown) {
        take(n)
        shown = n
    }

    private fun sideOf(track: Long?, ref: ArtRef?, s: NpScope): NpSide? {
        if (track == null || ref == null || track == shown.track) return null
        return NpSide(track, ref, artSide, s).also { n ->
            readyArt(ref, s)?.takeIf { (_, img) -> img.width == artSide }?.let { (pic, img) -> n.land(img, pic, s) }
        }
    }

    private fun sidesOf(): List<NpSide> {
        val s = scopeNow() ?: return emptyList()
        if (variant || artSide <= 0) return emptyList()
        return listOfNotNull(sideOf(slide.prev, prevArt, s), sideOf(slide.next, nextArt, s))
    }

    internal fun coverOf(track: Long): ImageBitmap? =
        shownArt.takeIf { track == shown.track } ?: slide.sides.firstOrNull { it.track == track }?.art

    internal fun sideLands(from: NpSide, img: KitImage, pic: Long, s: NpScope) {
        val drawn = Kit.host.raster.compose(npReady.put(from.ref, from.px, img, pic, s))
        for (n in slide.sides) if (n.key == from.key) n.land(drawn, pic, s)
        if (shownArt == null && take(shown)) bare = null
    }

    fun sync(n: NpShown, now: Long) {
        show(n)
        val tg = slide.target
        if (tg != null && n.track == tg && slide.shownAt < 0) slide.shownAt = now
        else if (tg != null && n.track != tg && n.track != slide.start) slide = NpSlide()
        bump()
        stepTo(now, false)
    }

    fun changed(n: NpShown, now: Long) {
        val tg = slide.target
        if (tg != null && n.track == tg) {
            if (shown.track != tg) slide.leaving = shownArt
            show(n)
            if (slide.shownAt < 0) slide.shownAt = now
            bump()
            return
        }
        if (tg != null) slide = NpSlide()
        if (slide.armed && n.track != slide.start) {
            if (slide.live || slide.d != 0f) {
                slide.up = true
                slide.upAt = now
                slide.landAt = now
                slide.from = slide.d
            }
            slide.armed = false
            slide.live = false
            slide.start = null
            slide.next = null
            slide.prev = null
        }
        if (n != shown) show(n)
        bump()
    }

    fun shownAt(now: Long): NpShown = if (slideHeld(now)) held else shown

    fun markAt(now: Long): Boolean = if (slideHeld(now)) heldMark else mark

    fun stepTo(now: Long, idles: Boolean = true) {
        if (idles && !idle && now - inputAt >= IDLE) {
            idle = true
            fadeIdle(now, Tok.motion_idleAlpha)
        }
        for (k in 0 until NP_PRESSES) press[k].draw(now.toFloat())
        slideStep(now)
        lyrics.stepTo(now)
        if (artLate != null) artIn(now)
        if (varAt >= 0 && variantFade(now) == null) {
            varAt = -1L
            bump()
        }
    }

    fun touching(): Boolean = touchDown

    private fun fadeIdle(now: Long, to: Float) {
        idleFrom = idleAlpha(now)
        idleTo = to
        idleAt = now
        bump()
    }

    fun idleAlpha(now: Long): Float {
        if (idleAt < 0) return idleTo
        return lerp(idleFrom, idleTo, Curves.decel.at(progress(now - idleAt, IDLE_FADE)))
    }

    fun idleDone(now: Long): Boolean = idleAt < 0 || now - idleAt >= IDLE_FADE

    fun idleWake(): Long = inputAt + IDLE

    internal fun knobShown(now: Long): Boolean = knobAt >= 0 && now - knobAt < IDLE

    fun resetFocus(now: Long) {
        ring = 0
        titleFocus = false
        knobAt = -1L
        idle = false
        idleAt = -1L
        idleFrom = 1f
        idleTo = 1f
        inputAt = now
        bump()
    }

    fun touched(now: Long) {
        inputAt = now
        if (idle) {
            idle = false
            fadeIdle(now, 1f)
        }
    }

    internal fun unidle(now: Long) {
        inputAt = now
        idle = false
        idleAt = -1L
        idleTo = 1f
        bump()
    }

    fun wake(now: Long) {
        touched(now)
        bump()
    }

    fun clearTitleFocus() {
        if (!titleFocus) return
        titleFocus = false
        bump()
    }

    fun cancelTouch() {
        for (p in press) p.drop()
        titleGlow.off()
        touchDown = false
        seeking = false
        if (slide.target != null) {
            slide.touch = false
            slide.armed = false
            slide.live = false
            slide.locked = false
        } else {
            slide = NpSlide()
        }
        bump()
    }

    fun keyed(now: Long) {
        touched(now)
        cancelTouch()
        clearTitleFocus()
    }

    fun clear() {
        phoneIs(null)
        state = PlayerState()
        shown = NpShown.None
        readKey = null
        queueRead = null
        slide = NpSlide()
        heartIs(null, null)
        mark = false
        bump()
    }

    fun ticking(): Boolean = phone?.let { it.playing && it.durationMs > 0 } ?: state.playing

    fun wakeAt(now: Long): Long? {
        val at = mutableListOf<Long>()
        if (!idle) at += idleWake()
        if (knobShown(now)) at += knobAt + IDLE
        for (p in press) p.due(now.toFloat())?.let { at += ceil(it.toDouble()).toLong() }
        return at.filter { it > now }.minOrNull()
    }

    fun gestureUp() {
        if (!cancelled) return
        cancelled = false
        clearTitleFocus()
    }

    fun ringAt(g: NpLayout, x: Float, y: Float): Int {
        val i = g.ringHit(x, y, rings(), bottomBand)
        return if (i >= 0 && !ringLive(i)) -1 else i
    }

    internal fun ringDead(i: Int): Boolean = variant && ((i == 1 && !phoneShuffle) || (i > 1 && !phoneRepeat))

    internal fun ringLive(i: Int): Boolean = ringShown(i) && !ringDead(i)

    internal fun knobOn(now: Long) {
        knobAt = now
        bump()
    }

    private fun plainShown(now: Long): Boolean = lyricsShown() && lyrics.lineShown == LYRIC_NONE && lyrics.has(shownAt(now).track)

    internal fun pad(k: PadKey, now: Long): NpAct {
        touched(now)
        val last = rings() - 1
        ring = ring.coerceAtMost(last)
        when (k) {
            PadKey.Up, PadKey.Down -> when {
                plainShown(now) -> lyrics.plainBy(if (k == PadKey.Down) 1 else -1)
                k == PadKey.Down -> {
                    clearTitleFocus()
                    knobAt = now
                }
                !lyricsShown() && !titleFocus -> titleFocus = true
            }
            PadKey.Left, PadKey.Right -> if (!titleFocus) {
                val d = if (k == PadKey.Right) 1 else -1
                val r = (ring + d).coerceIn(0, last)
                val s = if (ringLive(r)) r else (r + d).coerceIn(0, last)
                if (!ringDead(s)) ring = s
                knobAt = now
            }
            PadKey.Accept -> {
                if (titleFocus) return NpAct.Queue
                val armed = knobShown(now)
                knobAt = now
                bump()
                if (!armed || ringDead(ring)) return NpAct.None
                if (bookRings()) return if (ring == 1) NpAct.Speed else if (ring == 0) NpAct.SkipBack else NpAct.SkipAhead
                if (variant) return if (ring == 0) NpAct.Toggle else if (ring == 1) NpAct.Shuffle else NpAct.Repeat
                return if (ring == NP_HEART) NpAct.Favorite else if (ring == 0) NpAct.Shuffle else NpAct.Repeat
            }
            else -> Unit
        }
        bump()
        return NpAct.None
    }

    val speeds: List<Int> get() = speedsOf()

    fun bookRings(): Boolean = !variant && shown.book && speeds.isNotEmpty()

    fun ringShown(i: Int): Boolean = !bookRings() || i != 1 || (state.stretch && state.track == shown.track)

    fun heartShown(): Boolean = !bookRings() && (variant || (shown.track != null && state.service == null))

    fun rings(): Int = if (bookRings() || heartShown()) NP_RINGS else NP_RINGS - 1

    fun face(i: Int): String? = if (!bookRings()) null else when (i) {
        0 -> BACK_FACE
        1 -> speedFace(speeds.minByOrNull { abs(it - state.anchor.speedPct) } ?: state.anchor.speedPct)
        else -> AHEAD_FACE
    }

    fun faces(): List<String> {
        val key = speeds.takeIf { bookRings() }
        if (key == facesKey) return facesHeld
        facesKey = key
        facesHeld = key?.let { listOf(BACK_FACE, AHEAD_FACE) + it.map(::speedFace) }.orEmpty()
        return facesHeld
    }

    fun ringFocus(): Int = if (titleFocus) -1 else ring

    fun on(i: Int): Boolean {
        if (bookRings()) return false
        val p = phone
        if (p != null) return when (i) {
            0 -> false
            1 -> phoneShuffleOn
            else -> phoneRepeatOn != PhoneRepeat.Off
        }
        return when (i) {
            0 -> shuffleOn
            1 -> repeatOn != Repeat.Off
            else -> heartNow != Heart.None
        }
    }

    fun glyph(i: Int): String {
        val p = phone
        if (p != null) return when (i) {
            0 -> if (p.playing) PAUSE else PLAY
            1 -> SHUFFLE
            else -> if (phoneRepeatOn == PhoneRepeat.One) REPEAT_ONE else REPEAT
        }
        return when (i) {
            0 -> SHUFFLE
            1 -> if (repeatOn == Repeat.One) REPEAT_ONE else REPEAT
            else -> if (heartNow == Heart.Disliked) HEART_BROKEN else HEART
        }
    }

    fun position(now: Long, elapsedNanos: Long): Long {
        val p = phone
        if (p != null) return p.position(elapsedNanos / NANOS_MS)
        if (seeking) return geoSeek
        if (keySeeking) return keySeekPos
        return askedMs(state.track) ?: state.anchor.ms(elapsedNanos)
    }

    internal fun askedMs(track: Long?): Long? = asked?.takeIf { it.track == track }?.ms

    internal suspend fun seek(p: Player, ms: Long, after: Job? = null) {
        val ask = SeekAsk(p.state.value.track, ms)
        asked = ask
        bump()
        try {
            yield()
            after?.join()
            if (asked !== ask) return
            p.seek(ms)
            caughtUp(p) { asked !== ask || state.track != ask.track || ask.track == null }
        } finally {
            if (asked === ask) {
                asked = null
                bump()
            }
        }
    }

    private suspend fun caughtUp(p: Player, lost: (PlayerState) -> Boolean = { false }, over: () -> Boolean) {
        val shown = snapshotFlow { (over() || phone != null) to state }
        p.state.combine(shown) { s, (done, seen) -> done || seen == s || (seen.track == null && lost(s)) }.first { it }
    }

    internal val shuffleOn: Boolean get() = shuffles.now?.to ?: state.shuffle
    internal val repeatOn: Repeat get() = repeats.now?.to ?: state.repeat
    internal val heartKnown: Boolean get() = heartTrack == shown.track || hearts.now?.track == shown.track
    internal val heartNow: Heart
        get() = hearts.now?.takeIf { it.track == shown.track }?.to
            ?: if (heart == Heart.Disliked && heartTrack != shown.track) Heart.None else heart

    private suspend fun <T : Any, R> asking(r: RingAsks<T>, ask: RingAsk<T>, send: suspend () -> R): R {
        r.now = ask
        bump()
        try {
            yield()
            return r.turn.withLock { send() }
        } finally {
            if (r.now === ask) {
                r.now = null
                bump()
            }
        }
    }

    private suspend fun <T : Any> mode(r: RingAsks<T>, to: T, call: suspend (T) -> Unit, settle: suspend (() -> Boolean) -> Unit) {
        val ask = RingAsk(to)
        asking(r, ask) {
            if (r.now === ask) {
                call(to)
                settle { r.now !== ask }
            }
        }
    }

    internal suspend fun shuffle(p: Player) {
        val to = !shuffleOn
        mode(shuffles, to, p::shuffle) { over -> caughtUp(p, { it.shuffle != to }, over) }
    }

    internal suspend fun repeat(p: Player, to: Repeat) = mode(repeats, to, p::repeat) { over -> caughtUp(p, { it.repeat != to }, over) }

    internal val phoneShuffleOn: Boolean get() = phoneShuffles.now?.to ?: (phone?.shuffle == true)
    internal val phoneRepeatOn: PhoneRepeat get() = phoneRepeats.now?.to ?: phone?.repeat ?: PhoneRepeat.Off

    private suspend fun <T : Any> phoneMode(r: RingAsks<T>, to: T, call: (T) -> Unit, says: (PhoneTrack) -> T) {
        val from = phone ?: return
        val was = says(from)
        val alone = r.now == null
        fun heard(t: PhoneTrack): Boolean = if (alone) says(t) != was else was != to && says(t) == to
        mode(r, to, { call(it) }) { over ->
            withTimeoutOrNull(PHONE_ASK_MS) {
                snapshotFlow { over() || phone.let { it == null || it.app != from.app || heard(it) } }.first { it }
            }
        }
    }

    internal suspend fun shufflePhone(call: (Boolean) -> Unit) = phoneMode(phoneShuffles, !phoneShuffleOn, call) { it.shuffle }

    internal suspend fun repeatPhone(to: PhoneRepeat, call: (PhoneRepeat) -> Unit) = phoneMode(phoneRepeats, to, call) { it.repeat }

    internal fun heartIs(track: Long?, h: Heart?) {
        if (track != shown.track) return
        heart = h ?: Heart.None
        heartTrack = track.takeIf { h != null }
    }

    internal suspend fun heartRead(f: Favorites, track: Long) {
        val edits = heartEdits
        val h = quietly { f.heart(track) }
        if (heartEdits == edits) heartIs(track, h)
    }

    private suspend fun heartTurn(f: Favorites, track: Long, from: Heart?, to: Heart?): HeartTurn {
        val now = if (to != null) to.also { f.setHeart(track, it) } else if (f.toggle(track)) Heart.Favorite else Heart.None
        if (track == shown.track) heartEdits++ else if (heartTrack == track) heartTrack = null
        heartIs(track, now)
        return HeartTurn(from, now)
    }

    internal suspend fun heart(f: Favorites, track: Long): HeartTurn? {
        val three = f.dislikes.value
        if (heartTrack != track) heartRead(f, track)
        val was = hearts.now?.takeIf { it.track == track }?.to ?: if (heartTrack == track) heart else if (three) f.heart(track) else null
        if (was == null) return heartTurn(f, track, null, null)
        val ask = RingAsk(nextHeart(was, three), track)
        return asking(hearts, ask) {
            val newer = hearts.now?.takeIf { it !== ask && it.track == track } != null
            if (newer) return@asking null
            val at = if (heartTrack == track) heart else quietly { f.heart(track) }
            if (at == ask.to) null else heartTurn(f, track, at ?: was, ask.to.takeIf { three })
        }
    }

    internal fun keySeek(dir: Int, pos: Long, dur: Long) {
        keySeekPos = if (dir == 0) -1 else pos
        keySeekDur = if (dir == 0) 0 else dur
    }

    fun down(g: NpLayout, x: Float, y: Float, now: Long) {
        touched(now)
        knobAt = -1L
        seeking = false
        val holding = slide.target != null
        if (holding) {
            if (slide.landedAt < 0) slide.landedAt = now
            slide.touch = false
            slide.armed = false
            slide.live = false
        } else {
            slide = NpSlide()
        }
        val lyr = lyricsShown()
        val part = partAt(g, x, y, now)
        if (part == NpSpot.Seek) {
            seeking = true
            seekX = x
            seekTrack = shown.track
            geoSeek = g.seekAt(x, shown.durationMs)
            bump()
            return
        }
        touchDown = true
        downX = x
        downY = y
        slide.armed = !lyr && !holding && !variant && shown.track != null && (!bottomBand || y < g.s.stdH - Tok.gesture_bottom)
        slide.touch = slide.armed
        if (!holding) slide.start = if (slide.armed) shown.track else null
        markDown = part == NpSpot.Mark
        val t = now.toFloat()
        when (part) {
            NpSpot.Back -> press[NP_BACK].down(t)
            NpSpot.Mark -> press[NP_MARK].down(t)
            is NpSpot.Ring -> {
                press[part.i].down(t)
                ring = part.i
                titleFocus = false
            }
            else -> {}
        }
        if (!lyr && g.titleHit(x, y) && !titleFocus) titleFocus = true
        if (titleHeld(g)) titleGlow.down(0, now)
        bump()
    }

    fun partAt(g: NpLayout, x: Float, y: Float, now: Long): NpSpot? {
        val lyr = lyricsShown()
        if (!lyr && seekable(g, x, y)) return NpSpot.Seek
        if (g.backHit(x, y)) return NpSpot.Back
        if (markLive(now) && g.markHit(x, y)) return NpSpot.Mark
        val i = ringAt(g, x, y)
        if (i >= 0) return NpSpot.Ring(i)
        if (lyr) return null
        if (g.titleHit(x, y)) return NpSpot.Title
        if (g.artHit(x, y)) return NpSpot.Art
        return null
    }

    private fun titleHeld(g: NpLayout): Boolean = touchDown && !seeking && !variant && !lyricsShown() && shown.track != null && g.titleHit(downX, downY)

    private fun markLive(now: Long): Boolean = !lyricsShown() && !lyrics.fading(now) && !variantFading(now) && markAt(now) && (!variant || lyrics.phoneLyrics)

    fun seekShown(): Boolean = !variant && shown.track != null && shown.durationMs > 0

    private fun seekable(g: NpLayout, x: Float, y: Float): Boolean = seekShown() && g.seekHit(x, y)

    internal fun band(owner: Any, e: Edges?) {
        if (e != null) bandOwner = owner else if (owner !== bandOwner) return
        seekBand = e
    }

    fun seekMove(g: NpLayout, x: Float) {
        if (!seeking) return
        seekX = x
        geoSeek = g.seekAt(x, shown.durationMs)
        bump()
    }

    fun seekUp(g: NpLayout, x: Float): Long? {
        if (!seeking) return null
        seekMove(g, x)
        seeking = false
        bump()
        return if (state.track == seekTrack) geoSeek else null
    }

    fun seekCancel() {
        if (!seeking) return
        seeking = false
        bump()
    }

    fun cancel(now: Long) {
        if (seeking) return
        if (!touchDown) return
        touchDown = false
        titleGlow.off()
        val t = now.toFloat()
        for (p in press) p.cancel(t)
        cancelled = true
        bump()
    }

    fun tap(g: NpLayout, now: Long): NpAct {
        if (seeking) return NpAct.None
        if (!touchDown) return NpAct.None
        touchDown = false
        titleGlow.off()
        val t = now.toFloat()
        for (p in press) p.tap(t)
        bump()
        val x = downX
        val y = downY
        if (g.backHit(x, y)) return NpAct.Back
        if (markDown && markLive(now) && g.markHit(x, y)) return NpAct.Lyrics
        val i = ringAt(g, x, y)
        if (i >= 0) {
            ring = i
            titleFocus = false
            bump()
            if (variant) return if (i == 0) NpAct.Toggle else if (i == 1) NpAct.Shuffle else NpAct.Repeat
            if (bookRings()) return if (i == 0) NpAct.SkipBack else if (i == 1) NpAct.Speed else NpAct.SkipAhead
            if (i == NP_HEART) return NpAct.Favorite
            return if (i == 0) NpAct.Shuffle else NpAct.Repeat
        }
        if (lyricsShown()) return NpAct.LyricsSheet
        if (g.titleHit(x, y)) return NpAct.Queue
        if (g.artHit(x, y)) return NpAct.Controls
        return NpAct.None
    }

    fun markHold(): Boolean {
        if (!touchDown || seeking || !markDown) return false
        markDown = false
        return true
    }

    fun hold(g: NpLayout): Boolean {
        if (!titleHeld(g)) return false
        touchDown = false
        titleFocus = false
        titleGlow.off()
        slide.armed = false
        slide.touch = false
        bump()
        return true
    }

    fun artHit(g: NpLayout, column: Boolean): Boolean {
        if (!touchDown || seeking) return false
        val x = downX
        val y = downY
        if (g.backHit(x, y) || g.seekHit(x, y) || ringAt(g, x, y) >= 0) return false
        if (!lyricsShown()) return !g.titleHit(x, y)
        if (!column) return true
        val t = LyricTable.of(g.s)
        val u = fx(y)
        return u < t.top || u >= t.end(lyrics.plainTrack.let { if (it.count > 0) it.pitch64 else t.ap })
    }

    fun pressing(now: Long): Boolean = press.any { it.stale(now.toFloat()) }

    fun animating(now: Long): Boolean =
        !idleDone(now) || pressing(now) || slideBusy() || lyrics.fading(now) || titleGlow.moving(now) || artFading(now) || variantFading(now)

    internal val shownArt: ImageBitmap? get() = art?.takeIf { if (variant) artPhone else !artPhone && artFor == shown.track }
    internal val artStart: Long get() = artFrom
    internal val artPending: Boolean get() = artLate != null

    internal fun lateArt(track: Long?) {
        artLate = track
        artFrom = -1
        bump()
    }

    internal fun artFade(now: Long): Float {
        if (artLate == null || artLate != shown.track || variant) return 1f
        if (artFrom < 0) return 0f
        val d = Tok.motion_t7Fade.toLong()
        return if (now - artFrom >= d) 1f else Curves.easeOut.at(progress(now - artFrom, d))
    }

    internal fun artIn(now: Long): Float {
        if (artLate == null) return 1f
        if (artFrom < 0) artFrom = now
        return artFade(now).also { if (it >= 1f) artLate = null }
    }

    internal fun artFading(now: Long): Boolean =
        artLate != null && artLate == shown.track && !variant && artFrom >= 0 && now - artFrom < Tok.motion_t7Fade.toLong()

    var slide = NpSlide()
        private set
    var prevId: Long? = null
    internal var nextArt: ArtRef? = null
    internal var prevArt: ArtRef? = null
    internal val sideReads = HashSet<Pair<ArtKey.Cover, NpScope>>()

    fun slideBusy(): Boolean = slide.live || slide.up || slide.landAt >= 0 || slide.target != null

    fun slideLock(x: Float, nanos: Long): Boolean {
        if (!slide.armed) return false
        slide.live = true
        slide.locked = true
        slide.lock = x
        slide.d = 0f
        slide.next = shown.nextId
        slide.prev = prevId?.takeIf { state.anchor.ms(nanos) < RESTART_MS } ?: shown.track
        slide.sides = sidesOf()
        titleFocus = false
        bump()
        return true
    }

    fun slideDrag(x: Float, w: Float) {
        if (!slide.live) return
        slide.d = (x - slide.lock).coerceIn(-w, w)
        bump()
    }

    fun slideUp(now: Long, dir: Int, w: Float, nanos: Long): Boolean {
        touchDown = false
        if (slide.armed && slide.live) {
            slide.up = true
            slide.upAt = now
        }
        slide.armed = false
        slide.live = false
        slide.w = w
        bump()
        if (dir == 0 || !slide.touch || state.track != slide.start) return false
        return slideCommit(dir, w, HOLD_CAP, position(now, nanos))
    }

    fun slideLand(now: Long, w: Float) {
        if (slide.live) slide.touch = false
        if (slide.armed || slide.live) slideUp(now, 0, w, 0L)
    }

    private fun slideCommit(dir: Int, w: Float, cap: Long, pos: Long): Boolean {
        if (!slide.up || slide.target != null || slide.landAt >= 0) return false
        val to = (if (dir > 0) slide.next else slide.prev) ?: return false
        slide.target = to
        slide.dir = if (dir > 0) 1 else -1
        slide.from = slide.d + if (dir > 0) w else -w
        slide.landAt = slide.upAt
        slide.landedAt = -1L
        slide.cap = cap
        slide.shownAt = if (shown.track == to) slide.upAt else -1L
        held = shown
        heldMark = mark
        heldPos = pos
        heldNout = noOutputShown()
        bump()
        return true
    }

    fun slideOffset(now: Long): Float {
        if (slide.landAt >= 0) {
            if (slide.landedAt >= 0) return 0f
            return slide.from * (1 - Curves.expOut6.at(progress(now - slide.landAt, SLIDE_LAND)))
        }
        return if (slide.live || slide.up) slide.d else 0f
    }

    internal fun noOutputShown(): Boolean = !seeking && !keySeeking && state.noOutput

    fun noOutAt(now: Long): Boolean = if (slideHeld(now)) heldNout else noOutputShown()

    fun slideHeld(now: Long): Boolean {
        val tg = slide.target ?: return false
        return slide.shownAt < 0 || shown.track != tg || now < maxOf(slide.upAt + SLIDE_TEXT_DELAY, slide.shownAt)
    }

    private fun slideStep(now: Long) {
        val sl = slide
        if (sl.up && sl.target == null && sl.landAt < 0) {
            sl.landAt = sl.upAt
            sl.from = sl.d
        }
        if (sl.landAt >= 0 && sl.landedAt < 0 && abs(slideOffset(now)) < SLIDE_REST) sl.landedAt = now
        if (sl.landedAt < 0) return
        val tg = sl.target
        if (tg != null) {
            if (shown.track == tg && sl.shownAt >= 0) {
                if (!slideHeld(now)) slide = NpSlide()
                bump()
                return
            }
            if (now >= sl.landedAt + sl.cap) {
                val back = NpSlide()
                back.up = true
                back.upAt = now
                back.landAt = now
                back.from = if (sl.dir > 0) -sl.w else sl.w
                if (sl.dir > 0) back.next = tg else back.prev = tg
                back.sides = sl.sides
                slide = back
                bump()
            }
            return
        }
        val keep = touchDown && sl.touch
        val start = sl.start
        slide = NpSlide()
        if (keep) {
            slide.touch = true
            slide.start = start
        }
        bump()
    }

    companion object {
        val IDLE: Long = Tok.motion_idle.toLong()
        val IDLE_FADE: Long = Tok.motion_idleFade.toLong()
        val TICK: Long = Tok.motion_progress.toLong()
        val SLIDE_LAND: Long = Tok.motion_npSlideLand.toLong()
        val SLIDE_TEXT_DELAY: Long = Tok.motion_npSlideTextDelay.toLong()
        const val SLIDE_REST = 1f
        const val HOLD_CAP = 500L
        const val RESTART_MS = 3000L
        const val NANOS_MS = 1000000L
        const val SHUFFLE = "shuffle"
        const val REPEAT = "repeat"
        const val REPEAT_ONE = "repeatOne"
        const val HEART = "heart"
        const val HEART_BROKEN = "heartBroken"
        const val BACK_FACE = "-30"
        const val AHEAD_FACE = "+30"
        const val PLAY = "play"
        const val PAUSE = "pause"
    }
}
