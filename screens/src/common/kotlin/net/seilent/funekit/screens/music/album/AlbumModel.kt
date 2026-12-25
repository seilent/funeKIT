package net.seilent.funekit.screens.music.album

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import net.seilent.funekit.Kit
import net.seilent.funekit.kit.art.HeldArt
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.fx
import net.seilent.funekit.fxDiv
import net.seilent.funekit.fxInt
import net.seilent.funekit.fxMul
import net.seilent.funekit.fxOfPx
import net.seilent.funekit.fxU
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.keptU
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.FocusTrack
import net.seilent.funekit.kit.GlowPair
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.PressSlots
import net.seilent.funekit.kit.RowModel
import net.seilent.funekit.kit.Rows
import net.seilent.funekit.kit.ThumbFade
import net.seilent.funekit.kit.ThumbRect
import net.seilent.funekit.kit.art.Art
import net.seilent.funekit.kit.art.ArtKey
import net.seilent.funekit.kit.art.cover
import net.seilent.funekit.kit.focusAfterScroll
import net.seilent.funekit.kit.pen64
import net.seilent.funekit.kit.ringHalo
import net.seilent.funekit.kit.rolePx
import net.seilent.funekit.kit.scrollInto
import net.seilent.funekit.kit.thumbOf
import net.seilent.funekit.kit.touch.Aim
import net.seilent.funekit.kit.touch.ListTouch
import net.seilent.funekit.kit.touch.RowSpec
import net.seilent.funekit.kit.touch.RowTrack
import net.seilent.funekit.narrowed
import net.seilent.funekit.px
import net.seilent.funekit.px64
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.api.BookSpot
import net.seilent.funekit.api.Busy
import net.seilent.funekit.api.Disconnected
import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.LibraryView
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Player
import net.seilent.funekit.api.PlayerState
import net.seilent.funekit.api.Row
import net.seilent.funekit.screens.music.CoverSize
import net.seilent.funekit.screens.music.overlay.SheetFrom
import net.seilent.funekit.screens.music.overlay.SheetKind
import net.seilent.funekit.screens.music.overlay.SheetTarget
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.artist.ArtistGeo
import net.seilent.funekit.screens.music.artist.RingLook
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.PageModel
import net.seilent.funekit.screens.music.Paging
import net.seilent.funekit.screens.music.nowplaying.npTime
import net.seilent.funekit.screens.music.staleIn

const val ALBUM_PLAY = 0
const val ALBUM_ADD = 1
const val ALBUM_SHUFFLE = 2
private const val A256 = 256
private const val SAVED_RINGS = 2
private const val SAVED_RING = 3
private const val SECOND = 1000L
private const val BOOK_RINGS = 2
private val ALBUM_RING_X = listOf(Tok.albumRingCx0, Tok.albumRingCx1, Tok.albumRingCx2)

internal fun albumHeaderRight(s: Scale): Int? = s.landscape?.let { px(it.albumTextXLand - Tok.statusGap, s.stdPpu) }

class AlbumGeo(val s: Scale, val rings: Boolean = true) {
    val ppu64: Long = fx(s.ppu)
    private val std64: Long = fx(s.stdPpu)

    private fun kept(v: Long): Long = if (ppu64 == std64) v else fxDiv(fxInt(px64(v, std64)), ppu64)

    private val ls = s.landscape
    val landscape: Boolean = ls != null
    private val rowsX: Float = ls?.albumRowsXLand ?: 0f
    val artistBase: Int = if (ls != null) px(Tok.page_headerBaseline, s.stdPpu) + Metrics.under(rolePx(Roles.albumHeader, s, s.stdPpu)) + px(Tok.statusGap, s.stdPpu) + Metrics.ascent(rolePx(Roles.npArtist, s, s.stdPpu)) else px(Tok.npTextTop, s.stdPpu)
    val albumBase: Int = if (ls != null) artistBase + px(ls.albumTitleBaselineLand - ls.albumArtistBaselineLand, s.stdPpu) else px(Tok.npAlbumBaseline, s.stdPpu)
    val ring: Int = px(Tok.detailBlockRing, s.stdPpu)
    private val rowsTopU: Float = if (ls != null) (albumBase + Metrics.deep(rolePx(Roles.npAlbum, s, s.stdPpu)) + px(Tok.statusGap, s.stdPpu) + ringHalo(ring)) / s.stdPpu else Tok.albumRowsTop
    private val shrink: Long = kept(fx(Tok.tileL) - fx(Tok.tileS))
    private val dockU: Long = fx(Tok.albumArtTop) - fx(Tok.npTextTop) + fxMul(fx(Tok.capHeight), fx(Tok.type_npArtist_size))
    private val docked: Long = kept(dockU)
    private val band: Long = if (rings) fx(Tok.detailBlockRing) + fx(Tok.albumRowsGap) else 0L
    val lift64: Long = if (ls != null) kept(band) else kept(fx(Tok.tileL) - fx(Tok.tileS) + dockU + band)
    val ringTop: Int = px64(keptU(rowsTopU, s), ppu64)
    val top: Int = px64(kept(fx(rowsTopU) + band), ppu64)
    val pitch: Int = Rows.pitch(s, false)
    val above: Int = px64(lift64, ppu64)
    val bottom: Int = px(s.stdContentBottom, s.stdPpu)
    val view: Int = bottom - top
    private val fade: Long = kept(fx(Tok.albumRingFade))
    private val fadeStart: Long = max(0L, kept(fx(rowsTopU) + fx(Tok.detailBlockRing)) - fxDiv(fxInt(bottom), ppu64))
    val fadeEnd: Int = px64(fadeStart + fade, ppu64)
    val artX: Int = px(Tok.albumArtX, s.stdPpu)
    val grid: Int = px(ls?.gridTileLand ?: Tok.gridTile, s.stdPpu)
    val large: Int = px(Tok.tileL, s.stdPpu)
    val edge: Int = px(Tok.edge, s.stdPpu)
    val clipRight: Int = s.widthPx - edge
    val rowsLeft: Int = px(rowsX, s.stdPpu)
    val rowScale: Scale = if (ls != null) s.narrowed(rowsLeft) else s
    val pivotTop: Int = min(px(s.board.pivotTop, s.stdPpu), s.heightPx)
    val headerRight: Int = albumHeaderRight(s) ?: s.widthPx
    val linesTop: Int = artistBase - Metrics.ascent(rolePx(Roles.npArtist, s, s.stdPpu))
    val bandTop: Int = max(linesTop, px(Tok.page_headerBaseline, s.stdPpu))
    private val linesBottom: Int = albumBase + Metrics.descent(rolePx(Roles.npAlbum, s, s.stdPpu))
    private val rise: Long = max(1L, kept(fx(Tok.albumArtTop) - fx(Tok.npAlbumBaseline)) - fxDiv(fxInt(Metrics.descent(rolePx(Roles.npAlbum, s, s.stdPpu))), ppu64))

    fun spec(): RowSpec = RowSpec(pitch, view, above, collapse = true)

    fun liftU(liftPx: Int): Long = fxOfPx(liftPx.toFloat(), ppu64)

    fun dock(l: Long): Long = (l - shrink).coerceIn(0L, docked)

    fun side(l: Long): Long = kept(fx(Tok.tileL)) - min(l, shrink)

    fun artTop(l: Long): Long = kept(fx(ls?.let { it.albumArtTopLand + rowsTopU - it.albumRowsTopLand } ?: Tok.albumArtTop)) - dock(l)

    fun rowsTop(l: Long): Long = if (landscape) kept(fx(rowsTopU)) else artTop(l) + side(l) + kept(fx(Tok.albumRowsGap))

    fun textX(l: Long): Long {
        ls?.let { return kept(fx(it.albumTextXLand)) }
        val end = max(1L, rise)
        return kept(fx(Tok.edge)) + kept(fx(Tok.albumArtX) + fx(Tok.tileS) + fx(Tok.tileLGutter) - fx(Tok.edge)) * min(dock(l), end) / end
    }

    fun textX64(liftPx: Int): Int = pen64(fxU(textX(liftU(liftPx))), s.ppu)

    fun textXPx(liftPx: Int): Int = px64(textX(liftU(liftPx)), fx(s.ppu))

    fun textClip(liftPx: Int): Int = px64(textX(liftU(liftPx)), ppu64)

    fun artRect(liftPx: Int): Edges {
        val l = liftU(liftPx)
        val y = px64(artTop(l), ppu64)
        val side = px64(artTop(l) + side(l), ppu64) - y
        return Edges(artX, y, artX + side, y + side)
    }

    fun rowsTopPx(liftPx: Int): Int = px64(rowsTop(liftU(liftPx)), ppu64)

    fun ringCx(i: Int): Int = px(ALBUM_RING_X[i] + rowsX, s.stdPpu)

    fun ringCy(q: Int): Int = ringTop - q + ring / ArtistGeo.RING_HALF

    fun pressTopPx(liftPx: Int): Int = px64(rowsTop(liftU(liftPx)) - kept(fx(Tok.albumRowsGap)), ppu64)

    fun band(liftPx: Int): Int = max(0, top - liftPx - rowsTopPx(liftPx))

    val headBand: Edges get() = Edges(0, max(px(Tok.headerBand, s.stdPpu), min(linesTop, artRect(above).y0)), s.widthPx, top)

    fun artBand(liftPx: Int): Edges {
        val a = artRect(liftPx)
        return Edges(a.x0, top, a.x1, max(top, a.y1))
    }
    val textBand: Edges? get() = if (landscape) Edges(headerRight, linesTop, s.widthPx, px(Tok.headerBand, s.stdPpu)) else null

    fun ringAlpha(liftPx: Int): Int = if (!rings) 0 else (A256 * (fade - (liftU(liftPx) - fadeStart).coerceIn(0L, fade)) / fade).toInt()

    fun ringAt(x: Float, y: Float, liftPx: Int, q: Int): Int = ringAt(x, y, liftPx, q, ALBUM_RING_X.size)

    internal fun ringAt(x: Float, y: Float, liftPx: Int, q: Int, n: Int): Int {
        if (ringAlpha(liftPx) <= 0 || y < rowsTopPx(liftPx) || y >= min(top - q, bottom)) return -1
        val half = (Tok.detailBlockRing + Tok.detailRingGap) / ArtistGeo.RING_HALF
        val sx = x / s.stdPpu
        return (0 until n).lastOrNull { sx >= ALBUM_RING_X[it] + rowsX - half && sx < ALBUM_RING_X[it] + rowsX + half } ?: -1
    }

    fun artAt(x: Float, y: Float, liftPx: Int): Boolean {
        val a = artRect(liftPx)
        return x >= a.x0 && x < a.x1 && y >= a.y0 && y < a.y1
    }

    fun headAt(x: Float, y: Float, liftPx: Int): Boolean =
        artAt(x, y, liftPx) || (x >= textClip(liftPx) && x < clipRight && y >= linesTop && y < linesBottom)

    fun thumb(t: RowTrack): ThumbRect? {
        if (t.max <= above) return null
        val lift = t.lift
        val y = top - lift
        return thumbOf(s, y, bottom, (bottom - y).toLong(), t.topOf(t.count).toLong(), (t.q - lift).toLong())
    }
}

data class AlbumLook(val alpha: Float, val focused: Boolean, val glow: Float?, val back: Boolean = false)

data class AlbumBlock(val sideU: Long, val art: ImageBitmap?, val gone: Boolean)

class AlbumModel(entry: Long, val id: Long, val book: Boolean = false) : PageModel(entry, MusicPage.Album(id, book)) {
    var head: Row? by mutableStateOf(null)
    var gone by mutableStateOf(false)
        private set
    var paging by mutableStateOf(Paging(Listing.AlbumTracks(id)))
        private set
    var total by mutableIntStateOf(-1)
        private set
    var loads by mutableIntStateOf(0)
        private set
    var gen = -1L
        private set
    val track = RowTrack(1, 0)
    var ppu = 0f
    var counted = -1
    val focus = FocusTrack().also { it.attach() }
    val press = PressSlots()
    val glow = GlowPair()
    val fade = ThumbFade()
    var onRings by mutableStateOf(true)
    var ring by mutableIntStateOf(ALBUM_PLAY)
    val rings = PressSlots()
    var playing by mutableStateOf<Long?>(null)
    internal var spot by mutableStateOf<BookSpot?>(null)
        private set
    var hidden by mutableStateOf(false)
    val art = mutableStateMapOf<ArtKey, HeldArt?>()
    internal val cover = CoverSize()
    var arts by mutableIntStateOf(0)
        private set
    val aim = Aim(track)
    internal var song: Long? = null
    var geo: AlbumGeo? = null
    override var lists: List<ListTouch> = emptyList()
    override val aims: List<Aim> get() = listOf(aim)
    val wake = Channel<Unit>(Channel.CONFLATED)
    internal var keyRing: ((Int) -> Unit)? = null

    fun poke() {
        wake.trySend(Unit)
    }

    internal fun resetPresses() {
        rings.reset()
        press.reset()
        glow.off()
        poke()
    }

    fun row(i: Int): Row? = paging.window?.row(i)

    internal fun rowOf(song: Long): Int {
        val w = paging.window ?: return -1
        val i = w.rows.indexOfFirst { it.id == song }
        return if (i < 0) -1 else w.offset + i
    }

    internal val isBook: Boolean get() = paging.window?.rows?.firstOrNull()?.book ?: book

    internal val ringCount: Int get() = if (isBook) BOOK_RINGS else ALBUM_RING_X.size

    private suspend fun headOf(v: LibraryView): Row? {
        val b = v.page(Listing.AlbumTracks(id), 0, 1).rows.firstOrNull()?.book ?: book
        val l = if (b) Listing.Books else Listing.Albums
        val at = v.indexOf(l, Kind.Album, id) ?: return null
        return v.page(l, at, 1).rows.firstOrNull()
    }

    val count: Int get() = if (gone) 0 else max(0, total)

    override val ready: Boolean
        get() = gone || (total >= 0 && (total == 0 || kept == null && row(track.drawFirst) != null))

    fun geometry(g: AlbumGeo) {
        geo = g
        cover.take(g.large)
        track.resize(g.spec())
    }

    fun target(i: Int): SheetTarget? {
        val r = row(i) ?: return null
        if (r.book) return SheetTarget(SheetKind.Chapter, r.title, Listing.AlbumTracks(id), gen, i, r.id, Kind.Album, id, from = SheetFrom.Album)
        return SheetTarget(SheetKind.Song, r.title, Listing.AlbumTracks(id), gen, i, r.id, Kind.Song, r.id, from = SheetFrom.Album)
    }

    fun albumTarget(): SheetTarget? {
        val h = head ?: return null
        if (gone || gen < 0) return null
        return SheetTarget(if (isBook) SheetKind.Book else SheetKind.Album, h.title, Listing.AlbumTracks(id), gen, pin = Kind.Album, id = id, from = SheetFrom.Album)
    }

    fun rowModel(i: Int): RowModel? {
        val r = row(i) ?: return null
        val d = r.durationMs?.takeIf { it > 0 }
        val at = spot?.takeIf { r.book && it.track == r.id }
        val time = when {
            d == null -> ""
            at != null -> "-" + npTime(d - min(at.ms, d))
            else -> npTime(d)
        }
        val no = if (r.book) i + 1 else r.no?.takeIf { it > 0 } ?: (i + 1)
        return RowModel(primary = r.title, number = no.toString(), trailing = time, accent = playing == r.id)
    }

    fun look(i: Int, now: Long, focusShown: Boolean): AlbumLook {
        focus.revision
        press.revision
        val alpha = if (onRings) Tok.type_listPrimary_alphaDim else focus.rowAlpha(i, now, Tok.type_listPrimary_alpha, Tok.type_listPrimary_alphaDim)
        val back = glow.glow.key != i && glow.back.key == i
        return AlbumLook(alpha, focusShown && !onRings && i == focus.row, if (glow.glow.key == i || back) press.lit(i, now) else null, back)
    }

    fun ringLooks(now: Long, hideFocus: Boolean): List<RingLook> {
        rings.revision
        return List(ringCount) { RingLook(onRings && ring == it && !hideFocus, rings.lit(it, now)) }
    }

    fun ringA(liftPx: Int): Float = if (count == 0) 0f else (geo?.ringAlpha(liftPx) ?: 0) / A256.toFloat()

    fun ringAt(x: Float, y: Float): Int = if (count == 0) -1 else geo?.ringAt(x, y, track.lift, track.drawn, ringCount) ?: -1

    fun headAt(x: Float, y: Float): Boolean = geo?.headAt(x, y, track.lift) == true

    fun artAt(x: Float, y: Float): Boolean = geo?.artAt(x, y, track.lift) == true

    fun artTap() {
        val g = geo ?: return
        val docked = min(g.above, track.max)
        if (scrollTarget < docked) aimTo(docked)
    }

    fun ringDown(i: Int, now: Long) {
        onRings = true
        ring = i
        rings.down(i, now)
    }

    fun fadeFocus() {
        val g = geo ?: return
        if (onRings && g.ringAlpha(track.lift) <= 0 && scrollTarget >= g.fadeEnd) onRings = false
    }

    val scrollTarget: Int get() = if (aim.armed) aim.to else track.q

    fun image(px: Int): ImageBitmap? {
        arts
        return head?.art?.let { art[ArtKey.Cover(it, px)]?.draw }
    }

    override fun boxed(head: Row): Boolean? {
        val ref = (this.head ?: head).art ?: return true
        val g = geo ?: return null
        val got = listOf(g.large, g.grid).map { ArtKey.Cover(ref, it) }.filter { it in art }
        if (got.isEmpty()) return null
        return got.all { art[it] == null }
    }

    fun block(liftPx: Int): AlbumBlock {
        val g = geo ?: return AlbumBlock(0L, null, gone)
        val side = g.side(g.liftU(liftPx))
        val sidePx = g.artRect(liftPx).w
        val own = if (sidePx <= g.grid) image(g.grid) ?: image(g.large) else image(g.large) ?: image(g.grid)
        val img = own ?: head?.art?.let { cover.of(art, it, g.large) }
        return AlbumBlock(side, if (hidden || gone) null else img, gone)
    }

    fun source(liftPx: Int): Int {
        val g = geo ?: return 0
        return if (g.artRect(liftPx).w <= g.grid && image(g.grid) != null) g.grid else if (image(g.large) != null) g.large else g.grid
    }

    fun animating(now: Long): Boolean = focus.animating(now) || press.staleIn(track.drawFirst, track.rowAt(track.q + track.view - 1), 1, now) || glow.glow.moving(now) || glow.back.moving(now) || fade.fading(now) || rings.stale(now)

    fun wakeAt(now: Long): Long? = listOfNotNull(press.due(now), rings.due(now), fade.wakeAt(now).takeIf { it >= 0 }).minOrNull()

    fun tick(now: Long, thumb: Boolean, moving: Boolean) {
        fade.track(thumb, moving, now)
        fadeFocus()
        for (g in listOf(glow.glow, glow.back)) {
            val k = g.key ?: continue
            if (!press.framed(k, now) && press.lit(k, now) == 0f) g.clear()
        }
    }

    suspend fun load(v: LibraryView) {
        val l = Listing.AlbumTracks(id)
        val n = paging.open(v)
        val at = song?.let { s -> v.page(l, 0, n).rows.indexOfFirst { it.id == s }.takeIf { it >= 0 } }
        total = n
        if (total == 0) onRings = false
        if (at == null) {
            song = null
        } else {
            onRings = false
            focus.set(at, total, 0L, false)
        }
        gen = v.generation
        loads++
    }

    fun pageView(src: MusicSource): LibraryView = src.library.view(gen)

    suspend fun show(v: LibraryView, first: Int, last: Int) {
        if (gone || total <= 0) return
        paging.show(v, max(0, first), last)
    }

    suspend fun migrate(v: LibraryView, now: Long): Boolean {
        val h = headOf(v)
        if (h == null) {
            gone = true
            total = 0
            gen = v.generation
            paging = Paging(Listing.AlbumTracks(id))
            focus.set(0, 0, now, false)
            press.reset()
            rings.reset()
            onRings = false
            glow.off()
            loads++
            return false
        }
        val old = paging.window
        val n = v.page(Listing.AlbumTracks(id), 0, 0).total
        paging.show(v, 0, max(0, n - 1))
        aim.land()
        head = h
        gone = false
        total = n
        gen = v.generation
        val key = old?.row(focus.row)?.id
        val off = track.topOf(focus.row) - track.q
        val w = paging.window
        val r = (key?.let { k -> w?.rows?.indexOfFirst { it.id == k }?.takeIf { it >= 0 }?.plus(w.offset) } ?: focus.row).coerceIn(0, max(0, total - 1))
        press.reset()
        glow.off()
        if (total > 0) {
            focus.set(r, total, now, false)
            track.count(total, r)
            track.at(track.topOf(r) - off)
        }
        loads++
        return true
    }

    suspend fun loadArt(v: LibraryView, cache: Art, ref: ArtRef?, px: Int): Boolean {
        if (ref == null) return false
        val k = ArtKey.Cover(ref, px)
        if (k in art) return false
        val b = try {
            cache.cover(ref, px) { v.art(ref, px) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return true
        }
        art[k] = b?.let { HeldArt(it, Kit.host.raster.compose(it)) }
        arts++
        return false
    }

    fun tileArt(cache: Art, ref: ArtRef?, tile: Int): ImageBitmap? {
        val g = geo ?: return null
        if (ref == null) return null
        val l = cache[ArtKey.Cover(ref, g.large)]
        if (l != null && g.large > tile) return Kit.host.raster.compose(l)
        return cache[ArtKey.Cover(ref, g.grid)]?.let { Kit.host.raster.compose(it) }
    }

    fun play(state: PlayerState) {
        playing = state.track
    }

    internal suspend fun readHead(v: LibraryView) {
        headOf(v)?.let { head = it }
    }

    internal suspend fun follow(player: Player, state: PlayerState) {
        if (player.caps.speeds.isEmpty()) return
        while (isBook) {
            val s = try {
                player.spot(id)
            } catch (_: Disconnected) {
                return
            } catch (_: Busy) {
                return
            }
            if (!sameSpot(s, spot)) spot = s
            val t = state.track
            if (!state.playing || t == null || paging.window?.rows?.any { it.id == t } == false) return
            delay(SECOND)
        }
    }

    private fun sameSpot(a: BookSpot?, b: BookSpot?): Boolean {
        if (a == null || b == null) return a == b
        return a.track == b.track && a.speed == b.speed && secondsLeft(a) == secondsLeft(b)
    }

    private fun secondsLeft(s: BookSpot): Long {
        val d = paging.window?.rows?.firstOrNull { it.id == s.track }?.durationMs ?: return s.ms / SECOND
        return (d - min(s.ms, d)) / SECOND
    }

    fun afterScroll(now: Long) {
        if (count == 0) return
        val r = focusAfterScroll(focus.row, track)
        if (r != focus.row) focus.set(r, count, now, false)
    }

    fun intoView(i: Int): Int = scrollInto(track.topOf(i), track.topOf(i + 1) - track.topOf(i), track, firstDocks = geo?.rings ?: true)

    fun aimTo(q: Int) = aim.at(q)

    suspend fun tap(i: Int, src: MusicSource): Boolean {
        if (gone || row(i) == null) return false
        src.player.play(Listing.AlbumTracks(id), gen, i, 0L)
        return true
    }

    fun reopen() {
        ring = ALBUM_PLAY
    }

    private var kept: List<*>? = null

    override fun state(): List<Any>? = if (ppu > 0f) listOf(focus.row, track.q / ppu, onRings, ring) else null

    override fun restoreState(v: List<*>) {
        kept = v
    }

    fun restoreAt(now: Long) {
        val v = kept ?: return
        if (count == 0 || ppu <= 0f) return
        kept = null
        val row = v.getOrNull(0) as? Int ?: return
        val off = v.getOrNull(1) as? Float ?: return
        lists.firstOrNull()?.toPx(px(off, ppu)) ?: track.at(px(off, ppu))
        focus.set(row.coerceIn(0, count - 1), count, now, false)
        (v.getOrNull(SAVED_RINGS) as? Boolean)?.let { onRings = it }
        (v.getOrNull(SAVED_RING) as? Int)?.let { ring = it.coerceIn(ALBUM_PLAY, ringCount - 1) }
        fadeFocus()
    }

    override fun drop() {
        lists = emptyList()
        art.clear()
    }
}
