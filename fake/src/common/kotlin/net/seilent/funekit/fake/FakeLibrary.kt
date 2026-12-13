package net.seilent.funekit.fake

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.api.Busy
import net.seilent.funekit.api.Card
import net.seilent.funekit.api.Down
import net.seilent.funekit.api.EngineEvent
import net.seilent.funekit.api.Expired
import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.Library
import net.seilent.funekit.api.LibraryState
import net.seilent.funekit.api.LibraryView
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.NoCard
import net.seilent.funekit.api.Page
import net.seilent.funekit.api.Refused
import net.seilent.funekit.api.Row
import net.seilent.funekit.api.ScanProgress
import net.seilent.funekit.api.TrackIds
import net.seilent.funekit.api.TrackInfo
import net.seilent.funekit.api.TrackSet
import net.seilent.funekit.api.engine.Root
import net.seilent.funekit.core.Section
import kotlin.concurrent.Volatile

class FakeLibrary internal constructor(
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val set: FakeSet,
    private val latencyMs: Long,
    leaseMs: Long,
    private val store: Store,
    private val bus: MutableSharedFlow<EngineEvent>,
    private val trackRefs: Boolean,
) : Library {
    private class Jumps : SynchronizedObject() {
        private var seq = 0L
        val lock = Mutex()

        fun next(): Long = synchronized(this) { ++seq }

        fun last(): Long = synchronized(this) { seq }
    }

    private inner class Snap(val generation: Long, val catalog: Catalog) {
        @Volatile
        var supersededAt: Long? = null

        val view: LibraryView = View(this)
    }

    private val lock = Mutex()
    private val leaseNanos = leaseMs * MILLI
    private var nextRoot = 1L
    private val known = Fixture.shelf(set).roots
    private var rootList: List<FakeRoot> = if (set == FakeSet.Empty) emptyList() else known.mapIndexed { i, uri -> FakeRoot(nextRoot++, uri, i) }
    private val unavailable = if (set == FakeSet.Unavailable) setOf(Fixture.UNAVAILABLE_ROOT) else emptySet()
    private val guard = SynchronizedObject()
    private val snaps = HashMap<Long, Snap>()
    private var cut: Set<Long> = emptySet()
    private var byAlbum = true

    @Volatile
    private var current = Snap(1, catalog()).also { synchronized(guard) { snaps[it.generation] = it } }
    private val _generation = MutableStateFlow(current.generation)
    private val _roots = MutableStateFlow(rootsOf(rootList))
    private val _scan = MutableStateFlow(ScanProgress(false, current.catalog.trackCount, false))
    private val _state = MutableStateFlow(LibraryState())
    private var scanJob: Job? = null

    @Volatile
    private var failNext = false

    @Volatile
    private var notReadNext = 0

    @Volatile
    private var asked = 0L

    @Volatile
    private var answered = 0L

    @Volatile
    private var good = true
    private var fails = 0L
    private var notRead = 0
    private var built = 0L
    private var loads = 0L
    private var busy: Pair<String, Listing?>? = null
    private var dropsOwed: Set<Long> = emptySet()

    internal var dropped: suspend (Set<Long>) -> Unit = {}

    override val generation: StateFlow<Long> = _generation.asStateFlow()
    override val roots: StateFlow<List<Root>> = _roots.asStateFlow()
    override val scan: StateFlow<ScanProgress> = _scan.asStateFlow()
    override val state: StateFlow<LibraryState> = _state.asStateFlow()

    val rowsBuilt: Long get() = synchronized(guard) { built }
    val pageLoads: Long get() = synchronized(guard) { loads }

    override fun view(): LibraryView = current.view

    override fun view(generation: Long): LibraryView =
        synchronized(guard) { snaps[generation] }?.view ?: Snap(generation, current.catalog).also { it.supersededAt = clock() - leaseNanos }.view

    override suspend fun addRoot(treeUri: String) {
        lock.withLock {
            if (rootList.none { it.uri == treeUri }) {
                rootList = rootList + FakeRoot(nextRoot++, treeUri, known.indexOf(treeUri).takeIf { it >= 0 })
                _roots.value = rootsOf(rootList)
            }
        }
        rescan()
    }

    override suspend fun removeRoot(treeUri: String) {
        val gone = lock.withLock {
            val root = rootList.firstOrNull { it.uri == treeUri } ?: return
            val before = current.catalog.trackIds
            rootList = rootList - root
            _roots.value = rootsOf(rootList)
            publish(catalog())
            before - current.catalog.trackIds
        }
        dropped(gone)
    }

    override suspend fun rescan() {
        ask()
    }

    internal suspend fun ask(): Long = lock.withLock {
        asked++
        progress(_scan.value)
        if (scanJob?.isActive != true) scanJob = scope.launch { scan() }
        asked
    }

    private suspend fun scan() {
        var gone = emptySet<Long>()
        val total = lock.withLock { catalog().trackCount }
        val first = current.catalog.trackCount == 0
        _state.update { it.copy(first = first) }
        progress(ScanProgress(true, 0, false, notRead))
        for (step in 1..SCAN_STEPS) {
            delay(latencyMs)
            progress(ScanProgress(true, total * step / SCAN_STEPS, false, notRead))
        }
        val found = lock.withLock {
            if (failNext) {
                failNext = false
                null
            } else {
                val before = current.catalog.trackIds
                cut = cut + synchronized(guard) { dropsOwed.also { dropsOwed = emptySet() } }
                publish(catalog())
                gone = before - current.catalog.trackIds
                notRead = notReadNext
                notReadNext = 0
                current.catalog.trackCount
            }
        }
        if (gone.isNotEmpty()) dropped(gone)
        _state.update { it.copy(first = false) }
        lock.withLock {
            answered = asked
            good = found != null
            if (found == null) fails++
            scanJob = null
            progress(ScanProgress(false, found ?: total, found == null, notRead))
        }
    }

    internal fun failNextScan() {
        failNext = true
    }

    internal fun notReadNextScan(n: Int) {
        notReadNext = n
    }

    internal fun busyNext(text: String, listing: Listing?) {
        synchronized(guard) { busy = text to listing }
    }

    internal fun dropAtRescan(album: Long) {
        synchronized(guard) { dropsOwed = dropsOwed + album }
    }

    private fun takeBusy(listing: Listing?) {
        val b = synchronized(guard) {
            val held = busy ?: return
            if (held.second != null && held.second != listing) return
            busy = null
            held
        }
        throw Busy(b.first)
    }

    internal suspend fun artists(byAlbum: Boolean) {
        lock.withLock {
            if (this.byAlbum == byAlbum) return
            this.byAlbum = byAlbum
            publish(catalog())
        }
    }

    internal fun card(card: Card) {
        _state.update { it.copy(card = card) }
    }

    internal fun down(down: Down) {
        _state.update { it.copy(down = down) }
    }

    internal fun present() {
        if (_state.value.card != Card.Present) throw NoCard()
    }

    internal val books: Boolean = set == FakeSet.Books

    internal fun track(id: Long): Track? = current.catalog.track(id)

    internal fun book(album: Long): Album? = current.catalog.bookAlbum(album)

    internal fun service(id: Long): Boolean = store.services && id == Fixture.SERVICE

    internal fun resolves(pin: Pin): Boolean = current.catalog.resolve(pin) != null

    internal fun ids(listing: Listing, generation: Long, books: Boolean = true): List<Long> {
        if (listing == Listing.Playlists) throw Refused()
        val snap = if (live(listing)) current else synchronized(guard) { snaps[generation] }?.takeUnless { expired(it) } ?: throw Expired(generation)
        if (listing == Listing.Genres || listing == Listing.NewAlbums || !books && snap.catalog.bookListing(listing)) throw Refused()
        if (live(listing)) {
            val rows = snap.catalog.rows(listing, store)
            return (0 until rows.size).filter { rows.kind(it) == Kind.Song }.map(rows::id)
        }
        val fixed = when (listing) {
            is Listing.Folder -> Listing.FolderTracks(listing.folder)
            is Listing.ArtistAlbums -> Listing.ArtistTracks(listing.artist)
            is Listing.Search -> listing.copy(kind = listing.kind ?: Kind.Song)
            else -> listing
        }
        val rows = snap.catalog.rows(fixed, store)
        return (0 until rows.size).flatMap { snap.catalog.tracks(rows.kind(it), rows.id(it)) }
    }

    internal fun ids(tracks: TrackSet, books: Boolean = true): List<Long> = when (tracks) {
        is TrackSet.Ids -> tracks.ids.filter { track(it) != null }
        is TrackSet.Listed -> ids(tracks.listing, tracks.generation, books)
    }

    private fun live(listing: Listing): Boolean = when (listing) {
        Listing.Queue, Listing.Pins, Listing.History, Listing.Favorites, Listing.Playlists, is Listing.PlaylistTracks -> true
        else -> false
    }

    private fun revision(listing: Listing): Long = when (listing) {
        Listing.Queue -> store.queue.revision
        Listing.Pins, Listing.History -> store.revision.value
        Listing.Favorites -> store.favoritesRevision.value
        Listing.Playlists -> store.playlistsRevision.value
        is Listing.PlaylistTracks -> listRevision(store.playlists.firstOrNull { it.id == listing.playlist }?.revision ?: store.playlistsRevision.value)
        else -> 0
    }

    internal fun listRevision(docRevision: Long): Long = current.generation shl GENERATION_SHIFT or docRevision

    private fun catalog() = Catalog(set, rootList, trackRefs, cut, byAlbum)

    private fun rootsOf(list: List<FakeRoot>) = list.map { Root(it.id, it.uri, it.fixture == null || it.fixture !in unavailable) }

    private fun progress(p: ScanProgress) {
        val now = p.copy(asked = asked, done = answered, good = good, fails = fails)
        _scan.value = now
        bus.tryEmit(EngineEvent.Scan(now))
    }

    private fun publish(catalog: Catalog) {
        val old = current
        val snap = Snap(old.generation + 1, catalog)
        val now = clock()
        old.supersededAt = now
        synchronized(guard) { snaps[snap.generation] = snap }
        current = snap
        val stale = synchronized(guard) { snaps.values.toList() }.filter { expired(it) }
        synchronized(guard) { stale.forEach { if (snaps[it.generation] === it) snaps.remove(it.generation) } }
        store.updatePins { pins -> pins.filter { catalog.resolve(it) != null || !byAlbum && it == Pin(Kind.Artist, Fixture.VARIOUS) } }
        _generation.value = snap.generation
    }

    private fun expired(snap: Snap): Boolean = snap.supersededAt?.let { clock() - it >= leaseNanos } ?: false

    private inner class View(private val snap: Snap) : LibraryView {
        private val viewLock = SynchronizedObject()
        private val bytes = HashMap<Listing, ByteArray>()
        private val jumps = HashMap<Listing, Jumps>()

        override val generation: Long get() = snap.generation

        private suspend fun answer() {
            delay(latencyMs)
            takeBusy(null)
            if (expired(snap)) throw Expired(snap.generation)
        }

        private suspend fun answer(listing: Listing): Snap {
            delay(latencyMs)
            takeBusy(listing)
            if (live(listing)) return current
            if (expired(snap)) throw Expired(snap.generation)
            return snap
        }

        private fun load(at: Snap, listing: Listing, offset: Int, count: Int): Page {
            val revision = revision(listing)
            val rows = at.catalog.rows(listing, store)
            val from = offset.coerceIn(0, rows.size)
            val to = (from.toLong() + count.coerceAtLeast(0)).coerceAtMost(rows.size.toLong()).toInt()
            val list = (from until to).map { rows.row(it) }
            synchronized(guard) {
                loads++
                built += list.size.toLong()
            }
            return Page(at.generation, from, rows.size, list, revision)
        }

        override suspend fun page(listing: Listing, offset: Int, count: Int): Page = load(answer(listing), listing, offset, count)

        override suspend fun sections(listing: Listing): ByteArray = answer(listing).catalog.sections(listing, store)

        override suspend fun jump(listing: Listing, letter: Int, count: Int): Page? {
            val j = synchronized(viewLock) { jumps.getOrPut(listing) { Jumps() } }
            val mine = j.next()
            return j.lock.withLock {
                if (mine != j.last()) return@withLock null
                val at = answer(listing)
                val s = if (live(listing)) at.catalog.sections(listing, store) else synchronized(viewLock) { bytes[listing] } ?: snap.catalog.sections(listing, store).let { b -> synchronized(viewLock) { bytes.getOrPut(listing) { b } } }
                val page = load(at, listing, Section.first(s, letter), count)
                if (mine != j.last()) null else page
            }
        }

        override suspend fun indexOf(listing: Listing, kind: Kind, id: Long): Int? {
            val rows = answer(listing).catalog.rows(listing, store)
            return (0 until rows.size).firstOrNull { rows.id(it) == id && rows.kind(it) == kind }
        }

        override suspend fun trackInfo(track: Long): TrackInfo? {
            answer()
            return snap.catalog.info(track)
        }

        override suspend fun trackIds(track: Long): TrackIds? {
            answer()
            return snap.catalog.ids(track)
        }

        override suspend fun artist(id: Long): Row? {
            answer()
            return snap.catalog.artist(id)
        }

        override suspend fun pinned(kind: Kind, id: Long): Boolean {
            delay(latencyMs)
            return Pin(kind, id) in store.pins
        }

        override suspend fun artRef(track: Long): ArtRef? {
            answer()
            return snap.catalog.artRef(track)
        }

        override suspend fun art(ref: ArtRef, maxSide: Int): ByteArray? {
            answer()
            return snap.catalog.art(ref, maxSide)
        }
    }

    private companion object {
        const val MILLI = 1_000_000L
        const val SCAN_STEPS = 10
        const val GENERATION_SHIFT = 32
    }
}
