package net.seilent.funekit.fake

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import net.seilent.funekit.api.Card
import net.seilent.funekit.api.Down
import net.seilent.funekit.api.EngineEvent
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.engine.Dac

class Fake(
    scope: CoroutineScope,
    clock: () -> Long,
    set: FakeSet,
    latencyMs: Long,
    leaseMs: Long,
    val pinCap: Int? = null,
    val eqCap: Int? = null,
    trackRefs: Boolean = false,
    services: Boolean = false,
    lyricsCarried: Boolean = false,
    offersQuickplay: Boolean = true,
) {
    private val bus = MutableSharedFlow<EngineEvent>(extraBufferCapacity = EVENTS, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val store = Store(set, services)
    private val shelf = Fixture.shelf(set)

    val library = FakeLibrary(scope, clock, set, latencyMs, leaseMs, store, bus, trackRefs)
    val player = FakePlayer(scope, clock, library, store, bus)
    val quickplay = FakeQuickplay(store, library, pinCap, offersQuickplay)
    val favorites = FakeFavorites(store, library, latencyMs)
    val playlists = FakePlaylists(store, library)
    val settings = FakeSettings(player)
    private val eqBook = FakeEq.Book(eqCap)
    val eq = FakeEq(eqBook)
    val correction = FakeEq(eqBook)
    val bluetoothEq = FakeEq(eqBook)
    val bluetoothCorrection = FakeEq(eqBook)
    val lyrics = FakeLyrics(set, latencyMs, lyricsCarried)
    val scrobbling = FakeScrobbling()
    val modes = FakeModes()

    init {
        library.dropped = player::drop
        playlists.deleted = player::unorigin
    }

    suspend fun loseOutput() = player.loseOutput()

    suspend fun routeTimeout() = player.routeTimeout()

    suspend fun xrun() = player.xrun()

    suspend fun attachDac(dac: Dac, dop: Boolean = false) = settings.attachDac(dac, dop)

    suspend fun detachDac() = settings.detachDac()

    fun failNextScan() = library.failNextScan()

    suspend fun ask(): Long = library.ask()

    fun notReadNextScan(n: Int) = library.notReadNextScan(n)

    fun dropAtRescan(album: Long) = library.dropAtRescan(album)

    fun busyNext(text: String, listing: Listing? = null) = library.busyNext(text, listing)

    fun card(card: Card) = library.card(card)

    fun down(down: Down) = library.down(down)

    suspend fun artists(byAlbum: Boolean) = library.artists(byAlbum)

    fun lyricTrack(shape: String): Long? = shelf.lyricShapes[shape]

    private companion object {
        const val EVENTS = 64
    }
}
