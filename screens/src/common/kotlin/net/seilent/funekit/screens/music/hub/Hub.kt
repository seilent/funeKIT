package net.seilent.funekit.screens.music.hub

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import net.seilent.funekit.Kit
import net.seilent.funekit.core.Section
import net.seilent.funekit.kit.FocusTrack
import net.seilent.funekit.kit.GlowPair
import net.seilent.funekit.kit.JumpGrid
import net.seilent.funekit.kit.JumpScroll
import net.seilent.funekit.kit.PressSlots
import net.seilent.funekit.kit.ThumbFade
import net.seilent.funekit.kit.art.Art
import net.seilent.funekit.kit.art.ArtKey
import net.seilent.funekit.kit.art.HeldArt
import net.seilent.funekit.kit.art.cover
import net.seilent.funekit.kit.focusAfterScroll
import net.seilent.funekit.kit.motion.PivotMotion
import net.seilent.funekit.kit.stack.NO_ALBUM
import net.seilent.funekit.kit.stack.PageKind
import net.seilent.funekit.kit.touch.Aim
import net.seilent.funekit.kit.touch.ListTouch
import net.seilent.funekit.kit.touch.RowSpec
import net.seilent.funekit.kit.touch.RowTrack
import net.seilent.funekit.px
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.api.Busy
import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.LibraryCaps
import net.seilent.funekit.api.LibraryState
import net.seilent.funekit.api.LibraryView
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.PlayerState
import net.seilent.funekit.api.Row
import net.seilent.funekit.api.ScanProgress
import net.seilent.funekit.api.TrackIds
import net.seilent.funekit.screens.music.Anchor
import net.seilent.funekit.screens.music.CoverSize
import net.seilent.funekit.screens.music.HUB_ALBUMS
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.PageModel
import net.seilent.funekit.screens.music.Paging
import net.seilent.funekit.screens.music.PivotPage
import net.seilent.funekit.screens.music.albcol.AlbumColModel
import net.seilent.funekit.screens.music.album.AlbumModel
import net.seilent.funekit.screens.music.artist.ArtistModel
import net.seilent.funekit.screens.music.lists.HistoryModel
import net.seilent.funekit.screens.music.lists.ListViewModel
import net.seilent.funekit.screens.music.lists.PlaylistsModel
import net.seilent.funekit.screens.music.lists.favsAct
import net.seilent.funekit.screens.music.lists.favsTarget
import net.seilent.funekit.screens.music.lists.listAct
import net.seilent.funekit.screens.music.lists.listTarget
import net.seilent.funekit.screens.music.overlay.SheetFrom
import net.seilent.funekit.screens.music.overlay.SheetKind
import net.seilent.funekit.screens.music.overlay.SheetTarget
import net.seilent.funekit.screens.music.pivotSwitchEnd
import net.seilent.funekit.screens.music.pivots
import net.seilent.funekit.screens.music.queue.QueueModel
import net.seilent.funekit.screens.music.search.SearchQuery
import net.seilent.funekit.screens.music.search.searchBytes
import net.seilent.funekit.screens.music.staleIn
import kotlin.math.max
import kotlin.math.min

val HUB_ARTISTS: Int = MusicPage.Hub.pivots.indexOf("artists")
val HUB_PLAYLISTS: Int = MusicPage.Hub.pivots.indexOf("playlists")
val HUB_SONGS: Int = MusicPage.Hub.pivots.indexOf("songs")
val HUB_GENRES: Int = MusicPage.Hub.pivots.indexOf("genres")
val HUB_FOLDERS: Int = MusicPage.Hub.pivots.indexOf("folders")
val HUB_COUNT: Int = MusicPage.Hub.pivots.size

const val NO_CELL = Int.MAX_VALUE
const val LABEL_CELL = -1
const val NOW_CELL = LABEL_CELL - 1
const val FAVS_CELL = NOW_CELL - 1

fun letterCell(letter: Int): Int = Int.MIN_VALUE + letter

fun letterOf(cell: Int): Int = if (cell < Int.MIN_VALUE + Section.count) cell - Int.MIN_VALUE else -1

fun hubListing(pivot: Int, folder: Long): Listing = when (pivot) {
    HUB_ALBUMS -> Listing.Albums
    HUB_ARTISTS -> Listing.Artists
    HUB_PLAYLISTS -> Listing.Playlists
    HUB_SONGS -> Listing.Songs
    HUB_GENRES -> Listing.Genres
    else -> Listing.Folder(folder)
}

fun hubCollection(pivot: Int): Boolean = pivot == HUB_ARTISTS || pivot == HUB_GENRES || pivot == HUB_PLAYLISTS

fun hubGrid(pivot: Int): Boolean = pivot == HUB_ALBUMS

fun hubThumbs(pivot: Int): Boolean = pivot == HUB_ARTISTS || pivot == HUB_GENRES

fun songsLabel(n: Int): String = if (n == 1) "$n song" else "$n songs"

class HubMap(private val cells: IntArray, val cols: Int, private val first: IntArray, private val pos: IntArray, val lead: Int = 0) {
    val count: Int = lead + (cells.size - lead + cols - 1) / cols

    val size: Int get() = cells.size

    private fun start(row: Int): Int = if (row < lead) row else lead + (row - lead) * cols

    private fun rowOfCell(i: Int): Int = if (i < lead) i else lead + (i - lead) / cols

    private fun colOfCell(i: Int): Int = if (i < lead) 0 else (i - lead) % cols

    fun cells(row: Int): Int = if (row < 0) 0 else if (row < lead) 1 else (cells.size - start(row)).coerceIn(0, cols)

    fun at(row: Int, col: Int = 0): Int {
        if (row < 0 || col < 0 || col >= cols || col >= cells(row)) return NO_CELL
        return cells[start(row) + col]
    }

    fun isLead(row: Int): Boolean = row in 0 until lead

    fun has(section: Int): Boolean = section in first.indices && first[section] >= 0

    fun rowOf(section: Int): Int = if (has(section)) rowOfCell(first[section]) else -1

    fun colOf(section: Int): Int = if (has(section)) colOfCell(first[section]) else 0

    fun avail(): BooleanArray = BooleanArray(Section.count) { has(it) }

    fun isLetter(row: Int, col: Int = 0): Boolean = letterOf(at(row, col)) >= 0

    fun rowOfIndex(index: Int): Int = if (index in pos.indices) rowOfCell(pos[index]) else -1

    fun colOfIndex(index: Int): Int = if (index in pos.indices) colOfCell(pos[index]) else 0

    fun indexAt(row: Int, col: Int = 0): Int = at(row, col).takeIf { it >= 0 && it != NO_CELL } ?: -1

    fun indices(firstRow: Int, lastRow: Int): IntRange? {
        var lo = Int.MAX_VALUE
        var hi = -1
        for (r in max(0, firstRow)..min(count - 1, lastRow)) {
            for (c in 0 until cells(r)) {
                val i = indexAt(r, c)
                if (i < 0) continue
                lo = min(lo, i)
                hi = max(hi, i)
            }
        }
        return if (hi < 0) null else lo..hi
    }

    fun sectionAt(row: Int, col: Int, sections: ByteArray): Int {
        val v = at(row, col)
        val l = letterOf(v)
        if (l >= 0) return l
        if (v >= 0 && v != NO_CELL) return sections.getOrNull(v)?.toInt() ?: 0
        return (row + 1 until count).firstNotNullOfOrNull { r -> letterOf(at(r, 0)).takeIf { it >= 0 } } ?: 0
    }
}

fun hubMap(sections: ByteArray, cols: Int = 1, lead: List<Int> = emptyList(), divided: Int = sections.size): HubMap {
    val cells = ArrayList<Int>(sections.size + lead.size)
    val first = IntArray(Section.count) { -1 }
    val pos = IntArray(sections.size)
    cells += lead
    var prev = -1
    for (i in sections.indices) {
        if (i < divided) {
            val sec = sections[i].toInt()
            if (sec != prev && sec in first.indices) {
                if (first[sec] < 0) first[sec] = cells.size
                cells += letterCell(sec)
                prev = sec
            }
        }
        pos[i] = cells.size
        cells += i
    }
    return HubMap(cells.toIntArray(), cols, first, pos, lead.size)
}

class HubPlaying(val track: Long? = null, val ids: TrackIds? = null, val origin: Listing? = null, val queue: Int = 0) {
    fun artist(id: Long): Boolean = ids?.lit?.contains(id) == true

    fun album(id: Long): Boolean = ids?.album == id

    fun genre(id: Long): Boolean = ids?.genre == id

    fun folder(id: Long): Boolean = ids?.folders?.contains(id) == true

    fun song(id: Long): Boolean = track == id

    fun list(id: Long): Boolean = queue > 0 && origin == Listing.PlaylistTracks(id)

    fun favorites(): Boolean = queue > 0 && origin == Listing.Favorites
}

class FolderLevel(val parent: Long, val offset: Int, val key: Long, val kind: Kind?, val name: String)

sealed interface HubAct {
    data object None : HubAct

    data class Jump(val letter: Int) : HubAct

    data class Play(val listing: Listing, val index: Int) : HubAct

    data class Enter(val folder: Long, val name: String) : HubAct

    data object NowPlaying : HubAct

    data class Artist(val id: Long) : HubAct

    data class Album(val id: Long) : HubAct

    data object Query : HubAct

    data class OpenList(val target: SheetTarget) : HubAct
}

enum class HubPick { Scroll, Defer }

fun hubPick(pivot: Int): HubPick = hubPick(HubSet.Music, pivot)

data class LibraryMark(val state: LibraryState, val running: Boolean, val failed: Boolean) {
    constructor(state: LibraryState, scan: ScanProgress) : this(state, scan.running, scan.failed)
}

class HubPane(val pivot: Int, first: Listing = hubListing(pivot, 0L)) {
    var listing: Listing by mutableStateOf(first)
        private set
    var sections: ByteArray? by mutableStateOf(null)
    var map: HubMap? by mutableStateOf(null)
    var paging: Paging by mutableStateOf(Paging(listing))
        private set
    var whole: List<Row>? by mutableStateOf(null)
    var pending: Anchor? by mutableStateOf(null)
    var heldAt = 0
    var heldOn: LibraryMark? = null
    var favorites by mutableIntStateOf(0)
    var folders = 0
    var loads by mutableIntStateOf(0)
        private set
    var gen = -1L
    val track = RowTrack(1, 0)
    val aim = Aim(track)
    var ppu = 0f
    var counted: HubMap? = null
    val focus = FocusTrack().also { it.attach() }
    var col by mutableIntStateOf(0)
    private var keptCol = 0
    val press = PressSlots()
    val glow = GlowPair()
    val thumbs = mutableStateMapOf<Long, List<ArtRef?>>()
    val firsts = HashMap<Long, Long>()
    internal val asked = HashMap<Long, Int>()
    var thumbsRead by mutableIntStateOf(0)
        private set
    var down = -1
    var downCol = 0
    var downX = 0f
    var ring = false
    private var downCell = NO_CELL
    private var downRow: Row? = null
    private var downMap: HubMap? = null

    var lists = -1L
    var favs = -1L

    fun stale() {
        gen = -1L
        loads++
    }

    internal fun scaleTo(to: Float, spec: RowSpec) {
        if (ppu > 0f && ppu != to) {
            aim.land()
            track.rescale(ppu, to, spec)
        }
        ppu = to
        track.resize(spec)
    }

    fun readThumbs(id: Long, refs: List<ArtRef?>, first: Long = NO_ALBUM) {
        firsts[id] = first
        thumbs[id] = refs
        thumbsRead++
    }

    internal fun cut(id: Long, most: Int): Boolean {
        val n = asked[id] ?: return false
        return most > n && thumbs[id].orEmpty().size >= n
    }

    fun row(index: Int): Row? = if (index < 0) null else whole?.getOrNull(index) ?: paging.window?.row(index)

    fun drawn(generation: Long): Boolean {
        val m = map ?: return false
        if (gen != generation || counted !== m) return false
        if (whole != null) return true
        val r = m.indices(track.drawFirst, track.rowAt(track.q + track.view - 1)) ?: return true
        val w = paging.window ?: return false
        return w.generation == generation && w.has(r.first, r.last)
    }

    fun cell(row: Int, col: Int): Int = map?.at(row, col) ?: NO_CELL

    fun into(l: Listing, bump: Boolean = true) {
        aim.end()
        listing = l
        paging = Paging(l)
        sections = null
        map = null
        whole = null
        pending = null
        heldOn = null
        thumbs.clear()
        firsts.clear()
        asked.clear()
        counted = null
        if (bump) loads++
    }

    fun item(row: Int, col: Int): Int = row * (map?.cols ?: 1) + col

    internal fun grab(r: Int, c: Int) {
        down = r
        downCol = c
        downCell = cell(r, c)
        downRow = row(downCell)
        downMap = map
    }

    internal fun seat(): Int {
        val m = map ?: return -1
        if (m === downMap) return down
        val l = letterOf(downCell)
        val i = downRow?.let(::indexOf) ?: -1
        val r = when {
            l >= 0 -> m.rowOf(l)
            downCell < 0 -> (0 until m.lead).firstOrNull { m.at(it) == downCell } ?: -1
            else -> m.rowOfIndex(i)
        }
        if (r >= 0) {
            down = r
            downCol = if (l >= 0) m.colOf(l) else m.colOfIndex(i)
        }
        return r
    }

    private fun indexOf(r: Row): Int {
        val rows = whole ?: paging.window?.rows ?: return -1
        val i = rows.indexOfFirst { it.kind == r.kind && it.id == r.id }
        return if (i < 0 || whole != null) i else i + (paging.window?.offset ?: 0)
    }

    internal fun reseat() {
        val r = down
        val c = downCol
        if (!press.held || (seat() == r && downCol == c)) return
        press.reset()
        glow.off()
    }

    fun setFocus(row: Int, col: Int, now: Long, animate: Boolean) {
        val m = map ?: return
        if (m.count == 0) {
            focus.attach()
            this.col = 0
            return
        }
        val r = row.coerceIn(0, m.count - 1)
        focus.set(r, m.count, now, animate)
        this.col = col.coerceIn(0, max(0, m.cells(r) - 1))
    }

    fun focusDown(row: Int, col: Int, now: Long) {
        val r = focus.row
        val c = this.col
        setFocus(row, col, now, true)
        focus.setUnpress(r)
        keptCol = c
    }

    fun unpress(now: Long) {
        val m = map ?: return
        if (focus.unpress(m.count, now)) col = min(keptCol, max(0, m.cells(focus.row) - 1))
    }

    fun afterScroll(now: Long) {
        focus.dropUnpress()
        val m = map ?: return
        val r = focusAfterScroll(focus.row, track)
        if (r == focus.row) return
        focus.set(r, m.count, now, false)
        col = min(col, max(0, m.cells(r) - 1))
    }
}

class HubState(first: HubSet = HubSet.Music) {
    var set: HubSet by mutableStateOf(first)
    var lists by mutableStateOf(true)
    val panes: List<HubPane> = List(first.pivots.size) { HubPane(it, first.listing(it, 0L)) }
    var folder by mutableLongStateOf(0L)
    var base = 0L
    val levels = ArrayList<FolderLevel>()
    var settle: FolderLevel? = null
    var settleFrom = 0L
    var entered = false
    var songs by mutableIntStateOf(-1)
    var books by mutableIntStateOf(0)
    val fade = ThumbFade()
    internal var home = false

    fun open() {
        for (pn in panes) {
            pn.press.reset()
            pn.glow.off()
            pn.down = -1
        }
        val a = panes[set.grid]
        a.setFocus(0, 0, 0L, false)
        a.col = 0
        a.aim.end()
        a.track.at(0)
        if (set == HubSet.Music) panes[HUB_PLAYLISTS].gen = -1L
        if (!home) return
        home = false
        if (folder == base) return
        levels.clear()
        folder = base
        settle = FolderLevel(base, -1, -1L, null, "")
        settleFrom = -1L
        entered = false
        panes[HUB_FOLDERS].into(Listing.Folder(base))
    }
}

internal class HubFollow(val id: Long, val index: Int, val off: Float, val pivots: Int)

data class HubPlace(val row: Int, val q: Int)

class HubModel(entry: Long, page: MusicPage = MusicPage.Hub, private val st: HubState = HubState()) : PivotPage(entry, page) {
    val panes: List<HubPane> get() = st.panes
    val pane: HubPane get() = panes[pivot]
    val set: HubSet get() = st.set
    private val every = panes.indices.toList()
    private val unlisted = every - HUB_PLAYLISTS
    val shown: List<Int> get() = if (set == HubSet.Music && !st.lists) unlisted else every
    val folder: Long get() = st.folder
    val atRoot: Boolean get() = st.folder == st.base
    val path: List<String> get() = st.levels.map { it.name }
    var playing by mutableStateOf(HubPlaying())
    var scanning by mutableStateOf(false)
    val carded: Boolean get() = set !is HubSet.Search && statusWord(card, down).isNotEmpty()
    var found by mutableIntStateOf(0)
    var songs: Int
        get() = st.songs
        set(v) {
            st.songs = v
        }
    var books: Int
        get() = st.books
        set(v) {
            st.books = v
        }
    val scanOn: Boolean get() = scanShown(scanning, scanTracks(generation, if (songs < 0) -1 else songs + books))
    var generation by mutableLongStateOf(-1L)
    var revisions = -1L to -1L
    var restoring = true
    var cols = st.panes[st.set.grid].map?.cols ?: 1
    val jump = JumpGrid()
    val fade: ThumbFade get() = st.fade
    var switchAt: Long? by mutableStateOf(null)
        private set
    var switchFrom by mutableIntStateOf(0)
        private set
    override var switchDir by mutableIntStateOf(1)
        private set
    var switchFade = 1f
        private set
    val motion = PivotMotion()
    var jumpPick = -1
    var colPick = -1
    var hidden by mutableLongStateOf(NO_ALBUM)
    val art = mutableStateMapOf<ArtKey, HeldArt?>()
    internal val tile = CoverSize()
    internal val thumb = CoverSize()
    internal var cache: Art? = null
    override var lists: List<ListTouch> = emptyList()
    override val aims: List<Aim> get() = panes.map { it.aim }
    val wake = Channel<Unit>(Channel.CONFLATED)
    internal var noted: HubFollow? = null
        private set
    private var pivots = 0

    override val kind: PageKind get() = set.kind(pivot)

    fun role(p: Int): Int = set.role(p)

    fun grid(p: Int): Boolean = p == set.grid

    fun leadRow(p: Int, r: Int): Boolean = panes[p].map?.isLead(r) == true

    fun gridRow(p: Int, r: Int): Boolean = grid(p) && !leadRow(p, r)

    val search: SearchQuery? = (st.set as? HubSet.Search)?.let { SearchQuery(it.query) }

    fun committed(): String = (set as? HubSet.Search)?.query.orEmpty()

    private var carry = -1

    internal fun searchPivot(): Int = if (set != HubSet.Music) -1 else when (pivot) {
        HUB_ARTISTS -> SEARCH_ARTISTS
        HUB_ALBUMS -> SEARCH_ALBUMS
        else -> SEARCH_SONGS
    }

    internal fun openOn(p: Int) {
        if (search == null || p !in panes.indices) return
        carry = p
        select(p)
    }

    fun queryText(): String = search?.let { if (it.open) it.text else committed() }.orEmpty()

    fun openField() {
        val q = search ?: return
        if (q.open) return q.show()
        q.openField(committed())
    }

    fun typed(t: String) {
        val q = search ?: return
        q.text = t
        q.fresh = false
    }

    fun blur() {
        search?.shut(committed())
    }

    fun closeField(): Boolean {
        val q = search ?: return false
        q.shut(committed())
        return committed().isEmpty()
    }

    private fun swap(t: String) {
        dropNote()
        st.set = HubSet.Search(t)
        for (p in panes.indices) panes[p].into(set.listing(p, 0L))
    }

    fun done(): Boolean {
        val q = search ?: return false
        val t = q.text
        if (searchBytes(t) < 1) return false
        val same = t == committed()
        if (!same) swap(t)
        q.shut(t)
        q.committed(true)
        return true
    }

    fun hits(p: Int): Int = panes[p].sections?.size ?: -1

    fun found(p: Int): String = if (search != null && panes[p].map != null && hits(p) == 0) "no " + set.pivots[p] + " found" else ""

    suspend fun landAll(v: LibraryView, rows: Int) {
        for (p in panes.indices) {
            if (panes[p].map == null || panes[p].gen != v.generation) load(v, p)
            show(v, p, 0, rows)
        }
    }

    fun land(now: Long): Boolean {
        val q = search ?: return false
        if (!q.landing || panes.any { it.map == null }) return false
        val to = carry.takeIf { it >= 0 && hits(it) > 0 } ?: panes.indices.firstOrNull { hits(it) > 0 } ?: 0
        select(to)
        pane.setFocus(0, 0, now, false)
        pane.col = 0
        pane.track.at(0)
        q.landing = false
        return true
    }

    override fun state(): List<Any>? = search?.let { listOf(committed(), carry) }

    override fun restoreState(v: List<*>) {
        val q = search ?: return
        carry = (v.getOrNull(1) as? Int)?.takeIf { it in panes.indices } ?: -1
        val t = v.firstOrNull() as? String ?: return
        if (t == committed()) return
        swap(t)
        q.shut(t)
    }

    fun line(p: Int): String = if (carded) statusWord(card, down) else hubLine(set, p, scanOn, found, songs, panes[p].map?.count ?: 0)

    override val ready: Boolean
        get() {
            if (search != null && committed().isEmpty()) return true
            if (carded || scanOn) return true
            val pn = pane
            val m = pn.map ?: return false
            for (row in pn.track.first until m.count) {
                val i = m.indices(row, row)?.first ?: continue
                return pn.row(i) != null
            }
            return true
        }

    override fun poke() {
        wake.trySend(Unit)
    }

    fun animating(now: Long): Boolean {
        val pn = pane
        return switching(now) || motion.active(now) || pn.focus.animating(now) || pn.press.staleIn(pn.track.drawFirst, pn.track.rowAt(pn.track.q + pn.track.view - 1), pn.map?.cols ?: 1, now) || pn.glow.glow.moving(now) || pn.glow.back.moving(now) || fade.fading(now)
    }

    fun wakeAt(now: Long): Long? = listOfNotNull(pane.press.due(now), fade.wakeAt(now).takeIf { it >= 0 }).minOrNull()

    fun tick(now: Long, thumb: Boolean, moving: Boolean) {
        fade.track(thumb, moving, now)
        val pn = pane
        for (g in listOf(pn.glow.glow, pn.glow.back)) {
            val i = pn.item(g.key ?: continue, 0)
            if (!pn.press.framed(i, now) && pn.press.lit(i, now) == 0f) g.clear()
        }
    }

    fun switching(now: Long): Boolean = switchAt?.let { now - it < pivotSwitchEnd() } == true

    override fun canSwitch(d: Int): Boolean = place(pivot) + d in shown.indices

    override fun place(p: Int): Int = shown.indexOf(p)

    override fun step(d: Int): Int = shown.getOrElse(place(pivot) + d) { pivot }

    override fun motionActive(now: Long): Boolean = motion.active(now)

    override fun haltList() {
        lists.getOrNull(pivot)?.halt()
    }

    override fun switchTo(p: Int, now: Long): Boolean {
        val to = p.coerceIn(0, panes.size - 1)
        if (to == pivot) return false
        carry = -1
        dropNote()
        pane.press.reset()
        pane.glow.off()
        switchFrom = pivot
        switchDir = if (to > pivot) 1 else -1
        switchFade = fade.at(now)
        pivot = to
        fade.show(now)
        switchAt = now
        motion.begin(now, switchDir)
        return true
    }

    override fun land() {
        switchAt = null
        motion.end()
    }

    fun select(p: Int) {
        val to = p.coerceIn(0, panes.size - 1)
        if (to != pivot) dropNote()
        pivot = to
        land()
    }

    private fun dropNote() {
        noted = null
        pivots++
    }

    internal fun followFrom(id: Long, ppu: Float): Pair<Long, HubFollow>? {
        if (set != HubSet.Music) return null
        val pn = panes[HUB_PLAYLISTS]
        val m = pn.map ?: return null
        val row = (0 until m.count).firstOrNull { pn.row(m.indexAt(it))?.let { r -> r.kind == Kind.Playlist && r.id == id } == true } ?: return null
        return pn.lists to HubFollow(id, m.indexAt(row), (pn.track.q - pn.track.topOf(row)) / ppu, pivots)
    }

    internal fun follow(f: HubFollow, r0: Long) {
        if (set != HubSet.Music || f.pivots != pivots) return
        noted = f
        val pn = panes[HUB_PLAYLISTS]
        if (pn.gen >= 0 && pn.lists > r0) pn.stale()
    }

    override fun unpress(now: Long) = pane.unpress(now)

    override fun dropUnpress() = panes.forEach { it.focus.dropUnpress() }

    override fun toTop(now: Long): Boolean {
        val pn = pane
        val m = pn.map ?: return false
        if (m.count == 0) return false
        val lead = if (onLabel(pivot, 0)) 1 else 0
        val t = lists.getOrNull(pivot)
        if (pn.focus.row == lead && pn.col == 0 && pn.track.q == 0 && t?.moving != true && !pn.aim.armed) return false
        haltList()
        pn.setFocus(lead, 0, now, false)
        aimTo(0)
        return true
    }

    fun aimTo(q: Int) = pane.aim.at(q)

    fun jumpAim(j: JumpScroll, u: Float) = pane.aim.jump(j, u)

    override fun aimsLand() {
        if (aims.none { it.armed }) return
        super.aimsLand()
        if (pane.ppu > 0f) anchorAt(pivot, pane.track, pane.ppu)?.let { anchor = it }
    }

    internal fun resetPresses() {
        for (p in panes) {
            p.press.reset()
            p.glow.off()
        }
        poke()
    }

    fun onLabel(p: Int, row: Int): Boolean = role(p) == HUB_FOLDERS && panes[p].cell(row, 0) == LABEL_CELL

    fun jumpTo(section: Int, now: Long): Int? {
        val pn = pane
        val m = pn.map ?: return null
        val row = m.rowOf(section)
        if (row < 0) return null
        pn.setFocus(row, m.colOf(section), now, false)
        return row
    }

    fun focusSection(): Int {
        val pn = pane
        val m = pn.map ?: return -1
        if (m.count == 0) return -1
        return m.sectionAt(pn.focus.row, pn.col, pn.sections ?: ByteArray(0))
    }

    fun avail(): BooleanArray = pane.map?.avail() ?: BooleanArray(Section.count)

    fun revised(lists: Long, favs: Long): Boolean {
        if (set != HubSet.Music) return false
        val pn = panes[HUB_PLAYLISTS]
        if (pn.map == null || pn.gen < 0 || (lists == pn.lists && favs == pn.favs)) return false
        pn.stale()
        return true
    }

    fun act(p: Int, row: Int, col: Int, ring: Boolean): HubAct {
        val pn = panes[p]
        val v = pn.cell(row, col)
        val l = letterOf(v)
        if (l >= 0) return HubAct.Jump(l)
        if (v == QUERY_CELL) return HubAct.Query
        if (v == NO_CELL || v == LABEL_CELL) return HubAct.None
        val k = role(p)
        if (k == HUB_PLAYLISTS) {
            return when (v) {
                NOW_CELL -> HubAct.NowPlaying
                FAVS_CELL -> favsAct(pn.favorites, pn.gen, set.from)
                else -> pn.row(v)?.let { listAct(it, pn.gen, SheetFrom.Hub) } ?: HubAct.None
            }
        }
        val r = pn.row(v) ?: return HubAct.None
        return when (k) {
            HUB_ALBUMS -> HubAct.Album(r.id)
            HUB_ARTISTS -> if (ring) HubAct.Play(Listing.ArtistTracks(r.id), 0) else HubAct.Artist(r.id)
            HUB_SONGS -> HubAct.Play(pn.listing, v)
            HUB_GENRES -> HubAct.Play(Listing.GenreTracks(r.id), -1)
            else -> if (r.kind == Kind.Folder) HubAct.Enter(r.id, r.title) else HubAct.Play(Listing.FolderTracks(folder), folderStart(pn, v))
        }
    }

    fun target(p: Int, row: Int, col: Int): SheetTarget? {
        if (carded || scanOn) return null
        val pn = panes[p]
        val v = pn.cell(row, col)
        if (letterOf(v) >= 0 || v == NO_CELL || v == LABEL_CELL || v == NOW_CELL) return null
        val g = pn.gen
        val k = role(p)
        val from = set.from
        if (k == HUB_PLAYLISTS && v == FAVS_CELL) return favsTarget(pn.favorites, g, from)
        val r = pn.row(v) ?: return null
        return when (k) {
            HUB_ALBUMS -> SheetTarget(if (r.book) SheetKind.Book else SheetKind.Album, r.title, Listing.AlbumTracks(r.id), g, pin = Kind.Album, id = r.id, from = from)
            HUB_ARTISTS -> SheetTarget(SheetKind.Artist, r.title, Listing.ArtistTracks(r.id), g, pin = Kind.Artist, id = r.id, from = from)
            HUB_SONGS -> SheetTarget(if (r.book) SheetKind.Chapter else SheetKind.Song, r.title, pn.listing, g, v, r.id, Kind.Song, r.id, from = from)
            HUB_GENRES -> SheetTarget(SheetKind.Genre, r.title, Listing.GenreTracks(r.id), g, id = r.id, from = SheetFrom.Hub)
            HUB_PLAYLISTS -> listTarget(r, g, SheetFrom.Hub)
            else -> if (r.kind == Kind.Folder) {
                SheetTarget(SheetKind.Folder, r.title, Listing.FolderTracks(r.id), g, id = r.id, from = SheetFrom.Hub)
            } else {
                SheetTarget(if (r.book) SheetKind.Chapter else SheetKind.Song, r.title, Listing.FolderTracks(folder), g, folderStart(pn, v), r.id, Kind.Song, r.id, from = SheetFrom.Hub)
            }
        }
    }

    private fun folderStart(pn: HubPane, index: Int): Int {
        val rows = pn.whole ?: return 0
        val folders = rows.filter { it.kind == Kind.Folder }
        return folders.sumOf { it.count ?: 0 } + index - folders.size
    }

    fun enter(id: Long, name: String) {
        val pn = panes[HUB_FOLDERS]
        val r = pn.row(pn.cell(pn.focus.row, 0))
        st.levels += FolderLevel(st.folder, pn.track.q, r?.id ?: -1L, r?.kind, name)
        st.folder = id
        st.settle = null
        st.entered = true
        pn.into(Listing.Folder(id))
    }

    fun up(): Boolean {
        if (set != HubSet.Music || pivot != HUB_FOLDERS || atRoot) return false
        land()
        val at = st.levels.removeLastOrNull()
        st.settleFrom = st.folder
        st.folder = at?.parent ?: st.base
        st.settle = at ?: FolderLevel(st.folder, -1, -1L, null, "")
        st.entered = false
        panes[HUB_FOLDERS].into(Listing.Folder(st.folder))
        return true
    }

    fun settleFolder(view: Int, pitch: Int, now: Long): Int? {
        val pn = panes[HUB_FOLDERS]
        if (pn.map == null) return null
        val at = st.settle
        st.settle = null
        val lead = if (atRoot) 0 else 1
        if (st.entered) {
            st.entered = false
            pn.setFocus(lead, 0, now, false)
            return max(0, (pn.focus.row + 1) * pitch - view)
        }
        if (at == null) return null
        val back = if (at.kind == null) -1 else rowOfId(pn, at.key, at.kind)
        if (at.offset >= 0 && back >= 0 && back.toLong() * pitch >= at.offset && (back + 1).toLong() * pitch <= at.offset + view) {
            pn.setFocus(back, 0, now, false)
            return at.offset
        }
        val row = rowOfId(pn, st.settleFrom, Kind.Folder).takeIf { it >= 0 } ?: lead
        pn.setFocus(row, 0, now, false)
        return max(0, (pn.focus.row + 1) * pitch - view)
    }

    private fun rowOfId(pn: HubPane, id: Long, kind: Kind): Int {
        val rows = pn.whole ?: return -1
        return pn.map?.rowOfIndex(rows.indexOfFirst { it.id == id && it.kind == kind }) ?: -1
    }

    private fun folderOrder(a: String, b: String): Boolean {
        fun fold(t: String): String = buildString { for (c in t) append(if (c in 'A'..'Z') c + ('a' - 'A') else c) }
        val c = Section.compare(Section.key(a).sort, Section.key(b).sort)
        if (c != 0) return c < 0
        val f = Section.compare(fold(a), fold(b))
        return if (f != 0) f < 0 else Section.compare(a, b) < 0
    }

    private class FolderAt(val base: Long, val folder: Long, val depth: Int, val gone: String?)

    private class HubRead(val sections: ByteArray, val divided: Int, val whole: List<Row>? = null, val favorites: Int = 0, val at: FolderAt? = null)

    private suspend fun base(v: LibraryView): Long {
        val roots = v.page(Listing.Folder(0L), 0, 1)
        return roots.rows.firstOrNull()?.takeIf { roots.total == 1 && it.kind == Kind.Folder }?.id ?: 0L
    }

    private suspend fun read(v: LibraryView, p: Int): HubRead {
        val l = panes[p].listing
        return when (if (set == HubSet.Music) role(p) else -1) {
            HUB_FOLDERS -> {
                var depth = st.levels.size
                var folder = st.folder
                var gone: String? = null
                while (depth > 0 && v.page(Listing.Folder(folder), 0, 0).total == 0) {
                    val up = st.levels[--depth]
                    gone = up.name
                    folder = up.parent
                }
                val b = if (depth == 0) base(v) else st.base
                val at = if (b == st.base) FolderAt(b, folder, depth, gone) else FolderAt(b, b, 0, null)
                val f = Listing.Folder(at.folder)
                val total = v.page(f, 0, 0).total
                val rows = v.page(f, 0, total).rows
                HubRead(v.sections(f).copyOf(rows.size), rows.count { it.kind == Kind.Folder }, rows, at = at)
            }
            HUB_PLAYLISTS -> {
                val total = v.page(l, 0, 0).total
                HubRead(ByteArray(total), 0, favorites = v.page(Listing.Favorites, 0, 0).total)
            }
            HUB_GENRES -> HubRead(ByteArray(v.page(l, 0, 0).total), 0)
            else -> v.sections(l).let { HubRead(it, it.size) }
        }
    }

    private fun write(p: Int, r: HubRead, generation: Long) {
        val pn = panes[p]
        r.at?.let {
            while (st.levels.size > it.depth) st.levels.removeAt(st.levels.lastIndex)
            st.base = it.base
            if (it.folder != st.folder) {
                st.folder = it.folder
                pn.into(Listing.Folder(it.folder), bump = false)
            }
            pn.folders = r.divided
            val gone = it.gone
            if (gone != null) {
                val rows = r.whole.orEmpty()
                var k = 0
                while (k < r.divided && folderOrder(rows[k].title, gone)) k++
                st.settleFrom = rows.getOrNull(min(k, r.divided - 1))?.id ?: -1L
                st.settle = FolderLevel(st.folder, -1, -1L, null, "")
                st.entered = false
            }
        }
        if (set == HubSet.Music && role(p) == HUB_PLAYLISTS) {
            pn.lists = revisions.first
            pn.favs = revisions.second
            pn.favorites = r.favorites
        }
        pn.whole = r.whole
        pn.sections = r.sections
        pn.map = hubMap(r.sections, if (grid(p)) cols else 1, set.lead(p, atRoot), r.divided)
        pn.firsts.clear()
        pn.gen = generation
        pn.reseat()
    }

    suspend fun load(v: LibraryView, p: Int) = write(p, read(v, p), v.generation)

    suspend fun migrate(v: LibraryView, p: Int, ppu: Float, caps: LibraryCaps = LibraryCaps()): HubPlace? {
        val pn = panes[p]
        val old = pn.map ?: return null
        pn.pending = null
        val fr = pn.focus.row
        val fc = pn.col
        val cell = old.at(fr, fc)
        val i = old.indexAt(fr, fc)
        val held = pn.row(i)
        val top = set is HubSet.Search
        fun d(): Int = if (top) 0 else pn.track.q - pn.track.topOf(fr)
        val got = read(v, p)
        val whole = got.whole
        val f = noted?.takeIf { set == HubSet.Music && role(p) == HUB_PLAYLISTS && whole == null }
        if (f != null) noted = null
        val moved = when {
            whole != null -> null
            f != null -> pn.paging.migrate(v, Kind.Playlist, f.id, f.index, caps)
            held != null -> pn.paging.migrate(v, held.kind, held.id, i, caps)
            else -> {
                pn.paging.reload(v, union = false)
                null
            }
        }
        write(p, got, v.generation)
        val m = pn.map ?: return null
        if (f != null && moved != null) {
            if (moved.busy) pn.pending = Anchor(Kind.Playlist, f.id, f.off, moved.at)
            val row = m.rowOfIndex(moved.at).takeIf { it >= 0 } ?: return null
            pn.setFocus(row, 0, 0L, false)
            return HubPlace(row, pn.track.topOf(row) + px(f.off, ppu))
        }
        val at = held?.let { r ->
            if (whole != null) {
                whole.indexOfFirst { it.kind == r.kind && it.id == r.id }
            } else {
                moved?.let { mv ->
                    if (mv.busy) pn.pending = Anchor(r.kind, r.id, d() / ppu, mv.at)
                    mv.at.takeIf { mv.found || mv.busy || !caps.indexOf(pn.listing) }
                }
            }
        }?.takeIf { m.rowOfIndex(it) >= 0 } ?: -1
        if (pn.focus.row != fr || pn.col != fc) return HubPlace(pn.focus.row, pn.track.q)
        val l = letterOf(cell)
        val (row, col) = when {
            at >= 0 -> m.rowOfIndex(at) to m.colOfIndex(at)
            l >= 0 && m.has(l) -> m.rowOf(l) to m.colOf(l)
            top -> 0 to 0
            else -> {
                pn.setFocus(fr, fc, 0L, false)
                return HubPlace(pn.focus.row, pn.track.q)
            }
        }
        pn.setFocus(row, col, 0L, false)
        return HubPlace(pn.focus.row, pn.track.topOf(pn.focus.row) + d())
    }

    fun anchorAt(p: Int, t: RowTrack, ppu: Float): Anchor? {
        val pn = panes[p]
        val m = pn.map ?: return null
        val q = t.q
        val row = (t.rowAt(q) until m.count).firstOrNull { pn.row(m.indexAt(it)) != null } ?: return null
        val r = pn.row(m.indexAt(row)) ?: return null
        return Anchor(r.kind, r.id, (q - t.topOf(row)) / ppu, m.indexAt(row))
    }

    suspend fun restoreRow(v: LibraryView, p: Int, caps: LibraryCaps = LibraryCaps()): Int? {
        if (!restoring) return null
        restoring = false
        val a = anchor ?: return null
        val pn = panes[p]
        val l = pn.listing
        suspend fun saved(): Int? = a.index.takeIf { it >= 0 }?.coerceAtMost(max(0, v.page(l, 0, 0).total - 1))
        val i = if (caps.indexOf(l)) {
            try {
                v.indexOf(l, a.kind, a.id) ?: return null
            } catch (e: Busy) {
                val at = saved()
                pn.pending = a.copy(index = at ?: -1)
                at ?: return null
            }
        } else {
            saved() ?: return null
        }
        val m = pn.map ?: return null
        val row = m.rowOfIndex(i).takeIf { it >= 0 } ?: return null
        pn.setFocus(row, m.colOfIndex(i), 0L, false)
        return row
    }

    fun hold(p: Int, on: LibraryMark? = null) {
        val pn = panes[p]
        if (pn.pending == null) return
        pn.heldAt = pn.track.q
        pn.heldOn = on
    }

    fun kept(p: Int): Boolean {
        val pn = panes[p]
        if (pn.track.q != pn.heldAt) pn.pending = null
        return pn.pending != null
    }

    suspend fun retry(v: LibraryView, p: Int): Int? {
        val pn = panes[p]
        if (!kept(p)) return null
        val a = pn.pending ?: return null
        if (v.generation != pn.gen) {
            pn.pending = null
            return null
        }
        val i = try {
            v.indexOf(pn.listing, a.kind, a.id)
        } catch (e: Busy) {
            return null
        }
        if (v.generation != pn.gen || pn.pending !== a) return null
        val at = i?.takeIf { (pn.map?.rowOfIndex(it) ?: -1) >= 0 }
        if (at == null) pn.pending = null
        return at
    }

    fun regrid(c: Int) {
        if (c == cols) return
        cols = c
        val pn = panes[set.grid]
        pn.aim.land()
        val s = pn.sections ?: return
        val old = pn.map
        val cell = old?.at(pn.focus.row, pn.col) ?: NO_CELL
        val i = old?.indexAt(pn.focus.row, pn.col) ?: -1
        val m = hubMap(s, c, set.lead(set.grid, atRoot))
        pn.map = m
        val l = letterOf(cell)
        when {
            i >= 0 -> pn.setFocus(m.rowOfIndex(i), m.colOfIndex(i), 0L, false)
            l >= 0 && m.has(l) -> pn.setFocus(m.rowOf(l), m.colOf(l), 0L, false)
            else -> pn.afterScroll(0L)
        }
    }

    suspend fun show(v: LibraryView, p: Int, firstRow: Int, lastRow: Int) {
        val pn = panes[p]
        if (pn.whole != null) return
        val m = pn.map ?: return
        val r = m.indices(firstRow, lastRow) ?: return
        pn.paging.show(v, r.first, r.last)
    }

    suspend fun thumbs(v: LibraryView, p: Int, firstRow: Int, lastRow: Int, most: Int, caps: LibraryCaps = LibraryCaps()) {
        if (!hubThumbs(role(p))) return
        if (role(p) == HUB_GENRES && !caps.genreAlbums) return
        val pn = panes[p]
        val m = pn.map ?: return
        for (row in max(0, firstRow)..min(m.count - 1, lastRow)) {
            val r = pn.row(m.indexAt(row)) ?: continue
            if (r.id in pn.firsts && !pn.cut(r.id, most)) continue
            val l = if (role(p) == HUB_ARTISTS) Listing.ArtistAlbums(r.id) else Listing.GenreAlbums(r.id)
            val rows = v.page(l, 0, most).rows
            pn.asked[r.id] = most
            pn.readThumbs(r.id, rows.map { it.art }, rows.firstOrNull()?.id ?: NO_ALBUM)
        }
    }

    suspend fun art(v: LibraryView, cache: Art, ref: ArtRef, px: Int): Boolean {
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
        return false
    }

    suspend fun play(act: HubAct.Play, src: MusicSource) = src.player.play(act.listing, pane.gen, act.index, 0L)

    suspend fun play(v: LibraryView, state: PlayerState) {
        val t = state.track
        playing = HubPlaying(t, t?.let { v.trackIds(it) }, state.origin, state.queueSize)
    }

    internal fun sized(g: HubGeo) {
        tile.take(g.grid.tile)
        thumb.take(g.thumb)
    }

    fun keepArt(keys: Set<ArtKey>) {
        for (k in art.keys.toList()) if (k !in keys) art.remove(k)
    }

    override fun drop() {
        lists = emptyList()
        art.clear()
    }
}

fun musicModel(entry: Long, page: MusicPage, hub: HubState = HubState()): PageModel = when (page) {
    MusicPage.Hub -> {
        hub.open()
        HubModel(entry, MusicPage.Hub, hub)
    }
    MusicPage.Queue -> QueueModel(entry)
    is MusicPage.Album -> AlbumModel(entry, page.id, page.book)
    is MusicPage.AlbumCol -> AlbumColModel(entry, page.letter, page.books)
    is MusicPage.Artist -> ArtistModel(entry, page.id)
    MusicPage.Playlists -> PlaylistsModel(entry)
    is MusicPage.ListView -> ListViewModel(entry, page.listing)
    is MusicPage.Search -> HubModel(entry, page, HubState(HubSet.Search(page.query)))
    MusicPage.History -> HistoryModel(entry)
    MusicPage.NowPlaying -> PageModel(entry, page)
    MusicPage.Books -> HubModel(entry, page, HubState(HubSet.Books))
}
