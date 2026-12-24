package net.seilent.funekit.screens.host

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import net.seilent.funekit.kit.quickplay.QpData
import net.seilent.funekit.kit.quickplay.QpItem
import net.seilent.funekit.kit.quickplay.QpKind
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.api.Expired
import net.seilent.funekit.api.Kind as ApiKind
import net.seilent.funekit.api.Library
import net.seilent.funekit.api.LibraryView
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.PlayRequest
import net.seilent.funekit.api.Player
import net.seilent.funekit.api.Quickplay
import net.seilent.funekit.api.Row
import net.seilent.funekit.api.TrackSet
import net.seilent.funekit.api.history
import net.seilent.funekit.api.newAlbums
import net.seilent.funekit.api.pins

private val qpArtFixed: StateFlow<Long> = MutableStateFlow(0L).asStateFlow()

interface QpSource {
    val changes: Flow<Any>

    val ready: Flow<Boolean> get() = flowOf(true)

    val artRevision: StateFlow<Long> get() = qpArtFixed

    suspend fun load(tiles: Int): QpData

    suspend fun art(ref: ArtRef, maxSide: Int): ByteArray?

    suspend fun play(item: QpItem): Boolean

    suspend fun resume() {}

    suspend fun request(item: QpItem): PlayRequest? = null

    suspend fun commit(request: Long): Boolean = false

    suspend fun veto(request: Long) {}

    suspend fun appArt(item: QpItem, maxSide: Int): ByteArray? = null

    suspend fun unpin(item: QpItem): Boolean = false
}

class ApiQuickplay(private val library: Library, private val player: Player, private val quickplay: Quickplay) : QpSource {
    override val changes: Flow<Any> = combine(
        library.generation,
        quickplay.revision,
        player.state.map { Triple(it.track, it.index, it.playing) }.distinctUntilChanged(),
        quickplay.historyOn,
    ) { g, r, t, h -> listOf(g, r, t, h) }

    override val ready: Flow<Boolean> = library.generation.map { it > 0 }.distinctUntilChanged()

    override val artRevision: StateFlow<Long> get() = library.artRevision

    private suspend fun <T> viewed(block: suspend (LibraryView) -> T): T {
        while (true) {
            try {
                return block(library.view())
            } catch (e: Expired) {
                continue
            }
        }
    }

    private fun item(r: Row) = if (r.kind == ApiKind.Service) null else QpItem(r.kind.qp(), r.id, r.title, r.art)

    override suspend fun load(tiles: Int): QpData = viewed { v ->
        val pins = v.pins(0, Int.MAX_VALUE).rows.mapNotNull(::item)
        val historyOn = quickplay.historyOn.value
        val history = if (historyOn) v.history(0, tiles).rows.mapNotNull(::item) else emptyList()
        val newest = v.newAlbums(0, tiles).rows.mapNotNull(::item)
        val s = player.state.value
        val track = s.track
        val playing = if (track == null) null else {
            val title = v.page(Listing.Queue, s.index, 1).rows.firstOrNull()?.title ?: ""
            QpItem(QpKind.Song, track, title, v.artRef(track))
        }
        QpData(playing, pins, history, newest, v.generation, playing != null && !s.playing, historyOn)
    }

    override suspend fun resume() {
        val s = player.state.value
        if (s.track != null && !s.playing) player.resume()
    }

    override suspend fun art(ref: ArtRef, maxSide: Int): ByteArray? = viewed { it.art(ref, maxSide) }

    override suspend fun play(item: QpItem): Boolean {
        if (item.kind == QpKind.Song) {
            player.play(listOf(item.id), 0, 0)
            return true
        }
        val listing = when (item.kind) {
            QpKind.Album -> Listing.AlbumTracks(item.id)
            QpKind.Artist -> Listing.ArtistTracks(item.id)
            else -> return false
        }
        val g = library.generation.value
        if (library.view(g).page(listing, 0, 0).total == 0) return false
        player.play(listing, g, -1, 0)
        return true
    }

    override suspend fun request(item: QpItem): PlayRequest? {
        if (item.kind == QpKind.Song) return player.request(TrackSet.Ids(listOf(item.id)), 0)
        val listing = when (item.kind) {
            QpKind.Album -> Listing.AlbumTracks(item.id)
            QpKind.Artist -> Listing.ArtistTracks(item.id)
            else -> return null
        }
        val g = library.generation.value
        if (library.view(g).page(listing, 0, 0).total == 0) return null
        return player.request(TrackSet.Listed(listing, g), -1)
    }

    override suspend fun commit(request: Long): Boolean = player.commit(request)

    override suspend fun veto(request: Long) = player.veto(request)
}

fun ApiKind.qp(): QpKind = when (this) {
    ApiKind.Artist -> QpKind.Artist
    ApiKind.Album -> QpKind.Album
    ApiKind.Song -> QpKind.Song
    ApiKind.Genre -> QpKind.Genre
    ApiKind.Folder -> QpKind.Folder
    ApiKind.Playlist -> QpKind.Playlist
    ApiKind.Service -> throw IllegalStateException("quickplay $this")
}

fun QpKind.api(): ApiKind? = when (this) {
    QpKind.Artist -> ApiKind.Artist
    QpKind.Album -> ApiKind.Album
    QpKind.Song -> ApiKind.Song
    QpKind.Genre -> ApiKind.Genre
    QpKind.Folder -> ApiKind.Folder
    QpKind.Playlist -> ApiKind.Playlist
    QpKind.App -> null
}
