package net.seilent.funekit.screens.host

import androidx.compose.ui.geometry.Rect
import net.seilent.funekit.api.Card
import net.seilent.funekit.api.Down
import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Row
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.jumpCellId
import net.seilent.funekit.kit.pivotId
import net.seilent.funekit.kit.home.HomeEntry
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.motion.Overlay
import net.seilent.funekit.kit.np.NP_RINGS
import net.seilent.funekit.kit.overlay.VolumeHud
import net.seilent.funekit.kit.overlay.VolumeInk
import net.seilent.funekit.kit.overlay.VolumePart
import net.seilent.funekit.kit.overlay.eachLine
import net.seilent.funekit.kit.quickplay.qpTileId
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.stack.Phase
import net.seilent.funekit.kit.touch.Part
import net.seilent.funekit.kit.touch.idWord
import net.seilent.funekit.kit.touch.listRowId
import net.seilent.funekit.px
import net.seilent.funekit.screens.eq.EqId
import net.seilent.funekit.screens.eq.EqPaneLine
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.PageId
import net.seilent.funekit.screens.music.PageModel
import net.seilent.funekit.screens.music.albcol.AlbumColModel
import net.seilent.funekit.screens.music.album.AlbumModel
import net.seilent.funekit.screens.music.artist.ArtistModel
import net.seilent.funekit.screens.music.hub.HubModel
import net.seilent.funekit.screens.music.hub.hubCellPart
import net.seilent.funekit.screens.music.hub.hubRowId
import net.seilent.funekit.screens.music.lists.HistoryModel
import net.seilent.funekit.screens.music.lists.ListPane
import net.seilent.funekit.screens.music.lists.ListViewModel
import net.seilent.funekit.screens.music.lists.PlaylistsModel
import net.seilent.funekit.screens.music.nowplaying.NP_ID
import net.seilent.funekit.screens.music.nowplaying.NowPlayingModel
import net.seilent.funekit.screens.music.nowplaying.NpPart
import net.seilent.funekit.screens.music.nowplaying.NpRingsLook
import net.seilent.funekit.screens.music.nowplaying.NpSpot
import net.seilent.funekit.screens.music.nowplaying.at
import net.seilent.funekit.screens.music.nowplaying.holding
import net.seilent.funekit.screens.music.nowplaying.npReady
import net.seilent.funekit.screens.music.nowplaying.npRingsLook
import net.seilent.funekit.screens.music.pivots
import net.seilent.funekit.screens.music.queue.QueueModel
import net.seilent.funekit.screens.saver.GroundShown
import net.seilent.funekit.screens.settings.ArtBrowseId
import net.seilent.funekit.screens.settings.ArtPickId
import net.seilent.funekit.screens.settings.RescanId
import net.seilent.funekit.screens.settings.RowsPage
import net.seilent.funekit.screens.settings.SETTINGS
import net.seilent.funekit.screens.settings.SettingFlag
import net.seilent.funekit.screens.settings.SettingRow
import net.seilent.funekit.screens.settings.SettingsId

const val HOME_LIST = "home/list"
const val HOME_RING = "home/ring"
const val HOME_PEEK = "home/peek"
const val ENTRY_FIELD = "entry/field"
const val ADJUST = "adjust"
const val VOLUME = "volume"
const val SAVER = "saver"
const val PLAYER_PLAYING = "playing"
const val PLAYER_PAUSED = "paused"
const val PLAYER_NONE = "none"
const val LYRICS_PENDING = "pending"
const val LYRICS_SYNCED = "synced"
const val LYRICS_PLAIN = "plain"
const val LYRICS_NONE = "none"
const val ART_NONE = "none"
const val ART_TILE = "tile"
const val ART_COVER = "cover"
const val GROUND_BG = "bg"
const val GROUND_COVER = "cover"
const val GROUND_PHOTO = "photo"
const val GROUND_BLUR = "blur"
const val GROUND_MV = "mv"
const val IDLE_AWAKE = "awake"
const val IDLE_DIMMING = "dimming"
const val IDLE_IDLE = "idle"
const val IDLE_WAKING = "waking"
const val OVERLAY_NONE = "none"
const val LIBRARY_NONE = "none"
const val LIBRARY_DOWN = "down"
const val LIBRARY_SWITCHING = "switching"
const val LIBRARY_SCANNING = "scanning"
const val LIBRARY_READY = "ready"
const val TOAST_LINE = "line"
const val TOAST_TITLE = "title"
const val SIGNED_IN = "signed in"
const val DRAG_HOLD = "hold"
const val DRAG_VOLUME = "volume"
const val DRAG_SEEK = "seek"
const val DRAG_NONE = "none"

class RowRead(
    val id: String,
    val text: String?,
    val sub: String?,
    val value: String?,
    val kind: String?,
    val focused: Boolean,
    val lit: Boolean,
    val dimmed: Boolean,
)

class RingRead(val id: String, val glyph: String, val lit: Boolean)

class MusicRead(
    val page: String?,
    val pivot: String?,
    val rows: List<RowRead>,
    val np: List<Part>,
    val npHasTrack: Boolean,
    val npTrack: Long?,
    val npLyrics: String,
    val npArt: String,
    val npReady: Int,
    val npIdle: String,
    val npIdleAt: Long?,
    val npStatus: Rect?,
    val npArtistY: Int?,
    val npAlbumY: Int?,
    val npFromY: Int?,
    val saverGround: String?,
    val volume: List<Part>,
    val volumeRest: Boolean,
    val adjust: List<Part>,
    val overlay: String,
    val searchOpen: Boolean,
    val player: String,
    val library: String,
    val toast: List<String>,
    val toastTrack: Boolean,
    val volumeLines: PlateLines?,
    val volumeSeek: Boolean,
    val volumeLevel: Int?,
    val saverScene: String?,
    val saverStage: String?,
    val saverSlotWant: Boolean,
    val saverSlot: Boolean,
    val saverTakes: Boolean,
    val saverTook: Int,
    val saverSceneAt: Long?,
    val saverSceneMs: Long?,
    val saverPin: String?,
    val focusRow: String?,
    val focusCell: String?,
    val focusRing: Int?,
    val jumpFocus: String?,
    val npRing: String?,
    val npTitleFocus: Boolean,
    val npKnob: Boolean,
    val npRings: List<RingRead>,
    val npPlace: Long?,
    val npLeft: String?,
    val npRight: String?,
    val volumeLeft: String?,
    val volumeRight: String?,
)

class PlateLine(val name: String, val ink: Rect?, val x: Float, val dx: Int, val base: Int, val size: Int, val alpha: Float)

class PlateLines(val at: Long, val rest: Boolean, val clip: Rect, val lines: List<PlateLine>)

enum class PlateKind { Move, Key, Step }

class PlateMove(
    val kind: PlateKind,
    val t: Long,
    val level: Int,
    val number: Int,
    val shown: Int,
    val keep: Int,
    val drag: String,
    val sets: Int,
    val stroke: Long? = null,
    val y: Float? = null,
    val act: VolumeHud.Act? = null,
    val step: Int? = null,
    val stride: Double? = null,
    val d: Int? = null,
    val stepped: Boolean? = null,
)

class HomeRead(val items: List<RowRead>, val front: Boolean, val tile: String?, val keyFocus: Boolean)

fun screenId(p: PageId?): String? = when (p) {
    MusicPage.Hub -> "music.hub"
    is MusicPage.Search -> "music.search"
    is MusicPage.Album -> "music.album:${p.id}"
    is MusicPage.AlbumCol -> (if (p.books) "music.bookcol:" else "music.albcol:") + p.letter
    is MusicPage.Artist -> "music.artist:${p.id}"
    MusicPage.Queue -> "music.queue"
    MusicPage.Playlists -> "music.playlists"
    is MusicPage.ListView -> "music.list:${listingKey(p.listing)}"
    MusicPage.History -> "music.history"
    MusicPage.NowPlaying -> NP_ID
    MusicPage.Books -> "music.books"
    is SettingsId -> if (p.header == SETTINGS) SETTINGS else "$SETTINGS.${idWord(p.header)}"
    is EqId -> "eq.${idWord(p.header)}"
    is ArtBrowseId -> "art.browse"
    ArtPickId -> "art.pick"
    is RescanId -> "rescan"
    else -> null
}

fun listingKey(l: Listing): String = when (l) {
    Listing.Artists -> "artists"
    Listing.Albums -> "albums"
    Listing.Songs -> "songs"
    Listing.Genres -> "genres"
    Listing.Playlists -> "playlists"
    is Listing.ArtistAlbums -> "artist.albums:${l.artist}"
    is Listing.ArtistTracks -> "artist.songs:${l.artist}"
    is Listing.AlbumTracks -> "album.songs:${l.album}"
    is Listing.GenreAlbums -> "genre.albums:${l.genre}"
    is Listing.GenreTracks -> "genre.songs:${l.genre}"
    is Listing.PlaylistTracks -> "playlist.songs:${l.playlist}"
    is Listing.Folder -> "folder:${l.folder}"
    is Listing.FolderTracks -> "folder.songs:${l.folder}"
    is Listing.Search -> "search"
    Listing.Favorites -> "favorites"
    Listing.Pins -> "pins"
    Listing.History -> "history"
    Listing.NewAlbums -> "new"
    Listing.Queue -> "queue"
    Listing.Books -> "books"
}

fun kindWord(k: Kind): String = when (k) {
    Kind.Artist -> "artists"
    Kind.Album -> "albums"
    Kind.Song -> "songs"
    Kind.Genre -> "genres"
    Kind.Folder -> "folders"
    Kind.Playlist -> "playlists"
    Kind.Service -> "services"
}

fun rowKey(r: Row): String = "${kindWord(r.kind)}:${r.id}"

fun rowId(page: PageId?, r: Row): String = "${screenId(page).orEmpty()}/row/${rowKey(r)}"

fun listId(page: PageId?): String = "${screenId(page).orEmpty()}/list"

fun homeItemId(e: HomeEntry): String = "home/item/${idWord(e.word)}"

fun <R : Any> settingRowId(m: RowsPage<R>, r: R): String = "${screenId(m.page).orEmpty()}/row/${idWord(m.keyOf(r))}"

fun pivotWords(m: PageModel): List<String> = when (m) {
    is RowsPage<*> -> m.names
    is HubModel -> m.set.pivots
    else -> (m.page as? MusicPage)?.pivots.orEmpty()
}

fun pagePivotId(m: PageModel, i: Int): String = pivotId(screenId(m.page).orEmpty(), pivotWords(m).getOrElse(i) { "" })

fun pagePivotId(page: PageId?, i: Int): String = pivotId(screenId(page).orEmpty(), (page as? MusicPage)?.pivots?.getOrNull(i).orEmpty())

fun <S : Any> MusicHost<S>.describe(): MusicRead {
    val top = if (stackSet) stack.top else null
    val pm = modelOf(top)
    val page = pm?.page ?: entryOf(top)?.page
    val t = now()
    val st = src?.player?.state?.value
    val shown = toast.visible(t)
    val over = if (stackSet) stack.overlay else null
    val vol = over?.kind == OverKind.Volume
    val half = if (page == MusicPage.NowPlaying && !npCovered && !np.lyricsShown() && stackSet && stack.phase == Phase.Rest) npPlaced(t).holding(NpPart.Top) else null
    val live = saverLive()
    val drawn = live?.takeIf { it.current != null && it.startAt < 0 }
    val row = focusRow(pm)
    val times = npDrawn?.times
    val seek = volumeSeekInk()
    return MusicRead(
        page = screenId(page),
        pivot = pivotWord(pm),
        rows = (pm as? RowsPage<*>)?.let { rowsRead(it, t) }.orEmpty(),
        np = if (page == MusicPage.NowPlaying) npSpots(t) else emptyList(),
        npHasTrack = npHasTrack(np),
        npTrack = np.shown.takeIf { !it.fromPhone }?.track,
        npLyrics = npLyricsWord(np),
        npArt = npArtWord(np),
        npReady = npReady.count(),
        npIdle = npIdleWord(np, t),
        npIdleAt = np.idleAt.takeIf { it >= 0 },
        npStatus = if (page == MusicPage.NowPlaying && !npCovered) npStatusRect() else null,
        npArtistY = half?.let { it.y - it.dy + it.g.artistY },
        npAlbumY = half?.let { it.y - it.dy + it.g.albumY },
        npFromY = half?.takeIf { np.variant }?.let { it.y - it.dy + it.g.fromY },
        saverGround = saverGroundWord(),
        volume = if (vol) volSpots(t) else emptyList(),
        volumeRest = vol && hud.visible(t) && !hud.moving(t),
        adjust = adjustSpots(over),
        overlay = over?.kind?.name?.lowercase() ?: OVERLAY_NONE,
        searchOpen = hubOf(top)?.search?.open == true || browseOf(top)?.query?.open == true,
        player = when {
            st == null || st.track == null -> PLAYER_NONE
            st.playing -> PLAYER_PLAYING
            else -> PLAYER_PAUSED
        },
        library = libraryWord(hubOf(top)),
        toast = if (shown && !toast.isTrack) toastWords(listOf(toast.artist, toast.title)) else emptyList(),
        toastTrack = shown && toast.isTrack,
        volumeLines = if (vol) volLines(t) else null,
        volumeSeek = vol && hud.pendingSeek() != null && volSeekDue(),
        volumeLevel = if (vol && hud.visible(t)) hud.percent else null,
        saverScene = drawn?.current?.name,
        saverStage = live?.stage(saver.tick)?.name?.lowercase(),
        saverSlotWant = saver.up && saver.slotWant && !saver.mvDue,
        saverSlot = saver.slot != null,
        saverTakes = saver.up && !saver.hiding && !vol,
        saverTook = saver.took,
        saverSceneAt = drawn?.sceneStart,
        saverSceneMs = drawn?.let { saver.tick - it.sceneStart },
        saverPin = saver.scenes?.pinned?.name,
        focusRow = row,
        focusCell = (pm as? HubModel)?.takeIf { row != null && it.gridRow(it.pivot, it.pane.focus.row) }?.let { "$row/${hubCellPart(it.pane.col)}" },
        focusRing = when (pm) {
            is AlbumModel -> pm.ring.takeIf { pm.onRings }
            is ArtistModel -> pm.ring.takeIf { pm.onRings }
            else -> null
        },
        jumpFocus = if (over?.kind == OverKind.Jump && !over.closing) jumpGrid()?.let { jumpCellId(it.focus) } else null,
        npRing = if (page == MusicPage.NowPlaying && np.ring < np.rings() && np.ringLive(np.ring)) "$NP_ID/${NpSpot.Ring(np.ring).id}" else null,
        npTitleFocus = page == MusicPage.NowPlaying && np.titleFocus,
        npKnob = page == MusicPage.NowPlaying && np.knobShown(t),
        npRings = if (page == MusicPage.NowPlaying) ringsRead(npRingsLook(np, t, stack.hideFocus)) else emptyList(),
        npPlace = times?.let { npDrawn?.place },
        npLeft = times?.left,
        npRight = times?.right,
        volumeLeft = seek?.seekLeft?.text,
        volumeRight = seek?.seekRight?.text,
    )
}

private fun ringsRead(l: NpRingsLook): List<RingRead> = l.rings.mapIndexedNotNull { i, r ->
    if (r.shown) RingRead("$NP_ID/${NpSpot.Ring(i).id}", r.face ?: r.glyph, r.lit) else null
}

private fun focusRow(pm: PageModel?): String? {
    val n = when (pm) {
        is HubModel -> pm.pane.map?.count ?: 0
        is AlbumModel -> pm.count
        is ArtistModel -> pm.pane.count
        is AlbumColModel -> pm.count
        is QueueModel -> pm.rowsShown
        is PlaylistsModel -> pm.size
        is ListViewModel -> pm.total
        is HistoryModel -> pm.count(pm.pivot)
        else -> 0
    }
    if (n == 0) return null
    val page = pm?.page
    fun named(r: Int, row: Row?): String = row?.let { rowId(page, it) } ?: listRowId(listId(page), r)
    fun pane(p: ListPane): String = named(p.focus.row, p.row(p.focus.row))
    return when (pm) {
        is HubModel -> hubRowId(pm, pm.pivot, pm.pane.focus.row) ?: named(pm.pane.focus.row, null)
        is AlbumModel -> if (pm.onRings) null else named(pm.focus.row, pm.row(pm.focus.row))
        is ArtistModel -> if (pm.onRings) null else named(pm.pane.focus.row, pm.pane.row(pm.pane.focus.row))
        is AlbumColModel -> named(pm.focus.row, pm.row(pm.focus.row))
        is QueueModel -> pane(pm.pane)
        is PlaylistsModel -> pane(pm.pane)
        is ListViewModel -> pane(pm.pane)
        is HistoryModel -> pane(pm.pane)
        else -> null
    }
}

fun MusicHost<*>.volumeSeekInk(): VolumeInk? = volDrawn?.let { h -> h.ink?.takeIf { (h.draw?.parts?.get(VolumePart.Seek.ordinal)?.alpha ?: 0f) > 0f } }

fun MusicHost<*>.entryIs(text: String): Boolean? = entry?.takeIf { stackSet && stack.overlay === it.over && !it.over.closing }?.let { it.text == text }

fun toastWords(lines: List<String>): List<String> = lines.mapIndexedNotNull { i, l -> if (l.isEmpty()) null else if (i == 0) TOAST_LINE else TOAST_TITLE }

fun HomeState.describe(): HomeRead {
    val t = now()
    val m = menu
    return HomeRead(inks.keys.mapIndexed { i, e -> RowRead(homeItemId(e), null, null, null, null, m.focus.row == i, m.lit.on(i, t), false) }, front, qpLayout.tiles.getOrNull(qp.focus)?.let(::qpTileId), qp.keyFocus)
}

private fun npLyricsWord(np: NowPlayingModel): String {
    val shown = np.shown.track ?: return LYRICS_NONE
    if (!np.lyricsView) return LYRICS_NONE
    val l = np.lyrics
    return when {
        l.pending || l.track != shown -> LYRICS_PENDING
        l.lines.isNotEmpty() -> LYRICS_SYNCED
        l.plain.isNotEmpty() -> LYRICS_PLAIN
        else -> LYRICS_NONE
    }
}

private fun npArtWord(np: NowPlayingModel): String = when {
    np.shown.track == null -> ART_NONE
    np.shownArt == null -> ART_TILE
    else -> ART_COVER
}

private fun npIdleWord(np: NowPlayingModel, now: Long): String = when {
    np.idle && np.idleDone(now) -> IDLE_IDLE
    np.idle -> IDLE_DIMMING
    np.idleDone(now) -> IDLE_AWAKE
    else -> IDLE_WAKING
}

private fun MusicHost<*>.saverLive(): SaverScenes? {
    val r = saver
    val e = r.scenes
    if (!r.up || r.hiding || e == null || r.ground == null) return null
    if (e.mvOn || e.mvOnly) return null
    return e
}

private fun <S : Any> MusicHost<S>.saverGroundWord(): String? {
    val r = saver
    val e = r.scenes
    val g = r.ground
    if (!r.up || r.hiding || e == null || g == null) return null
    if (e.mvOn || e.mvOnly) return GROUND_MV
    val t16 = r.t16At
    if (t16 < 0 && e.progress(r.tick) < 1f || g.drawnAt != r.tick && g.drawnAt != r.tickWas) return null
    return when (g.drawnWord) {
        GroundShown.Bg -> GROUND_BG
        GroundShown.Cover -> GROUND_COVER
        GroundShown.Photo -> GROUND_PHOTO
        GroundShown.Blur -> GROUND_BLUR
    }
}

private fun <S : Any> MusicHost<S>.libraryWord(hub: HubModel?): String {
    val l = src?.library ?: return LIBRARY_NONE
    val st = l.state.value
    if (st.down != Down.None) return LIBRARY_DOWN
    if (st.seenCard != Card.Present) return LIBRARY_NONE
    val g = l.generation.value
    return when {
        st.switching || g <= 0 || (hub != null && !hub.pane.drawn(g)) -> LIBRARY_SWITCHING
        l.scan.value.running -> LIBRARY_SCANNING
        else -> LIBRARY_READY
    }
}

internal fun volumePart(h: VolumeHud.Hit): String? = h.takeIf { it != VolumeHud.Hit.None }?.name?.lowercase()

private fun pivotWord(m: PageModel?): String? = m?.let { pivotWords(it).getOrNull(it.pivot) }?.takeIf { it.isNotEmpty() }?.let(::idWord)

private fun <R : Any> rowsRead(m: RowsPage<R>, now: Long): List<RowRead> = m.rows(m.pivot).mapIndexed { i, r ->
    val s = r as? SettingRow
    val e = r as? EqPaneLine
    val name = s?.takeIf { SettingFlag.Account in it.flags }?.value
    val sub = s?.sub?.let { if (!name.isNullOrEmpty() && name in it) SIGNED_IN else it }
    val value = if (name != null) SIGNED_IN else s?.value ?: e?.value
    RowRead(settingRowId(m, r), s?.title ?: e?.title, sub, value, s?.kind?.name?.lowercase(), m.pane.focus.row == i, m.lit.on(i, now), s != null && SettingFlag.ReadOnly in s.flags)
}

private fun <S : Any> MusicHost<S>.npSpots(now: Long): List<Part> {
    val m = np
    val halves = npPlaced(now)
    val dx = npX
    val out = ArrayList<Part>()
    for (h in halves) {
        val g = h.g
        val p = g.p
        val y0 = h.y - h.dy
        val bounds = Rect((h.x + dx).toFloat(), maxOf(h.y.toFloat(), y0 + h.from * p), (h.x + g.s.widthPx + dx).toFloat(), minOf((h.y + h.clip).toFloat(), y0 + h.to * p))
        val spots = listOf(NpSpot.Seek to g.seekRect, NpSpot.Back to g.backRect, NpSpot.Mark to g.markRect) +
            (0 until NP_RINGS).map { NpSpot.Ring(it) to g.ringRect(it, m.bottomBand) } +
            listOf(NpSpot.Title to g.titleRect, NpSpot.Art to g.artRect)
        for ((spot, u) in spots) {
            if (u.isEmpty) continue
            val c = u.center
            if (halves.at(h.x + c.x * p, y0 + c.y * p) !== h || m.partAt(g, c.x, c.y, now) != spot) continue
            val e = bounds.intersect(Rect(h.x + u.left * p + dx, y0 + u.top * p, h.x + u.right * p + dx, y0 + u.bottom * p))
            if (!e.isEmpty) out += Part("$NP_ID/${spot.id}", e)
        }
    }
    return out
}

private fun <S : Any> MusicHost<S>.npStatusRect(): Rect? {
    val ink = npStatus ?: return null
    val h = npHalves.holding(NpPart.Status)
    val l = ink.line
    val x = (h.x + npX).toFloat()
    val y = (h.y - h.dy).toFloat()
    val top = minOf(l.top, l.baseline - Metrics.ascent(l.textPx))
    val bottom = maxOf(l.top + l.size, l.baseline + Metrics.descent(l.textPx))
    val clip = Rect(x, h.y.toFloat(), x + h.g.s.widthPx, (h.y + h.clip).toFloat())
    val r = clip.intersect(Rect(x + px(ink.box.left, ink.scale.stdPpu) + l.gap, y + top, x + l.right, y + bottom))
    return r.takeIf { !it.isEmpty }
}

private fun <S : Any> MusicHost<S>.volSpots(now: Long): List<Part> {
    if (!hud.visible(now) || hud.closing(now)) return emptyList()
    val a = volArea
    val area = Rect(a.x0.toFloat(), a.y0.toFloat(), a.x1.toFloat(), a.y1.toFloat())
    val out = ArrayList<Part>()
    for ((part, r) in volRects(now)) {
        val e = area.intersect(r)
        if (!e.isEmpty && volHit(e.center, now) == part) out += Part("$VOLUME/${volumePart(part)}", e)
    }
    return out
}

private fun <S : Any> MusicHost<S>.adjustSpots(over: Overlay?): List<Part> {
    val h = adjustShown(over) ?: return emptyList()
    val out = ArrayList<Part>()
    for ((part, r) in adjustRects(h)) {
        if (!r.isEmpty && adjustHit(h, r.center) == part) out += Part("$ADJUST/$part", r)
    }
    return out
}

private fun <S : Any> MusicHost<S>.volLines(now: Long): PlateLines? {
    if (!hud.visible(now) || hud.closing(now)) return null
    val h = volDrawn ?: return null
    val v = h.parts ?: return null
    val ink = h.ink ?: return null
    val d = h.draw ?: return null
    if (d.revision != hud.revision) return null
    val ox = npX.toFloat()
    val out = ArrayList<PlateLine>()
    v.eachLine(ink, d) { name, w, x, dx, base, size, a ->
        val px = ox + x
        val box = if (w.inked) Rect(px + w.inkLeft, base + w.inkTop, px + w.inkRight, base + w.inkBottom) else null
        out += PlateLine(name.removePrefix("$VOLUME."), box, px, dx, base, size, a)
    }
    return PlateLines(h.at, !hud.moving(h.at), Rect(ox + d.left, 0f, ox + v.lineRight(), h.height), out)
}
