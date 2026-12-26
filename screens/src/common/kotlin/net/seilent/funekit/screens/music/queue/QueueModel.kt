package net.seilent.funekit.screens.music.queue

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.FocusTrack
import net.seilent.funekit.kit.GlowPair
import net.seilent.funekit.kit.PressSlots
import net.seilent.funekit.kit.RowModel
import net.seilent.funekit.kit.ThumbFade
import net.seilent.funekit.kit.touch.Aim
import net.seilent.funekit.kit.touch.ListTouch
import net.seilent.funekit.kit.touch.RowSpec
import net.seilent.funekit.kit.touch.RowTrack
import net.seilent.funekit.api.Anchor
import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.LibraryView
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Player
import net.seilent.funekit.api.PlayerState
import net.seilent.funekit.api.Row
import net.seilent.funekit.api.Stale
import net.seilent.funekit.screens.music.MusicPage
import net.seilent.funekit.screens.music.hub.statusWord
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.PageModel
import net.seilent.funekit.screens.music.Paging
import net.seilent.funekit.screens.music.lists.ListLook
import net.seilent.funekit.screens.music.lists.ListPane
import net.seilent.funekit.screens.music.overlay.MOVE_DOWN
import net.seilent.funekit.screens.music.overlay.MOVE_UP
import net.seilent.funekit.screens.music.overlay.PLAY_NEXT
import net.seilent.funekit.screens.music.overlay.REMOVE
import net.seilent.funekit.screens.music.overlay.SheetFrom
import net.seilent.funekit.screens.music.overlay.SheetKind
import net.seilent.funekit.screens.music.overlay.SheetTarget
import kotlin.math.max

const val QUEUE_EMPTY = "nothing here"
private const val OF = " of "
private const val MINUTE = 60000L
private const val ROUND_UP = 59999L
private const val HOUR = 60L
private const val PERCENT = 100L

class QueueModel(entry: Long) : PageModel(entry, MusicPage.Queue) {
    val paging = Paging(Listing.Queue)
    val pane = ListPane().also { it.paging = paging }
    val track: RowTrack get() = pane.track
    var ppu: Float
        get() = pane.ppu
        set(v) {
            pane.ppu = v
        }
    var counted: Int
        get() = pane.counted
        set(v) {
            pane.counted = v
        }
    val focus: FocusTrack get() = pane.focus
    val press: PressSlots get() = pane.press
    val glow: GlowPair get() = pane.glow
    val fade: ThumbFade get() = pane.fade
    var index by mutableIntStateOf(-1)
        private set
    var size by mutableIntStateOf(0)
        private set
    val rowsShown: Int get() = if (statusWord(card, down).isNotEmpty()) 0 else size
    var loaded by mutableStateOf(false)
    private var stated = false
    private var untracked = false
    private var shown by mutableStateOf<String?>(null)
    private var rest: Long? = null
    private var at: Anchor = Anchor.NONE
    private var minutes by mutableLongStateOf(-1L)
    var opened = false
        private set
    val pitch: Int get() = pane.pitch
    val view: Int get() = pane.view
    override var lists: List<ListTouch>
        get() = pane.lists
        set(v) {
            pane.lists = v
        }
    override val aims: List<Aim> get() = listOf(pane.aim)
    val wake: Channel<Unit> get() = pane.wake
    private var seen: Triple<Long, Int, Int>? = null
    private val syncing = Mutex()

    fun poke() = pane.poke()

    fun row(i: Int): Row? = pane.row(i)

    val revision: Long get() = paging.window?.revision ?: -1L

    fun geometry(spec: RowSpec) = pane.geometry(spec)

    fun rowModel(i: Int): RowModel? {
        val r = row(i) ?: return null
        return RowModel(primary = r.title, secondary = r.sub, number = (i + 1).toString(), accent = i == index)
    }

    fun count(): String? {
        if (loaded && size == 0) return null
        if (size == 0) return "0" + OF + "0"
        return (index + 1).toString() + OF + size
    }

    fun countLine(): String? {
        if (statusWord(card, down).isNotEmpty()) return null
        val c = count() ?: return null
        return (shown ?: c) + bookLeft()
    }

    private fun bookLeft(): String {
        val m = minutes
        if (m < 0) return ""
        val words = if (m < HOUR || m % HOUR != 0L) "${m % HOUR} min left" else "left"
        return ", " + (if (m >= HOUR) "${m / HOUR} h " else "") + words
    }

    internal fun book(st: PlayerState, nanos: Long, served: Boolean): Long? {
        rest = st.bookRestMs.takeIf { served }
        at = st.anchor
        return left(nanos)
    }

    internal fun left(nanos: Long): Long? {
        val r = rest
        if (r == null) {
            minutes = -1L
            return null
        }
        val l = r - at.ms(nanos).coerceIn(0, r)
        val m = (l + ROUND_UP) / MINUTE
        minutes = m
        if (!at.running || l <= 0) return null
        return ((l - (m - 1) * MINUTE) * PERCENT + at.speedPct - 1) / at.speedPct
    }

    fun empty(): Boolean = loaded && size == 0

    fun line(): String? = statusWord(card, down).ifEmpty { null } ?: QUEUE_EMPTY.takeIf { empty() }

    fun look(i: Int, now: Long, focusShown: Boolean): ListLook = pane.look(i, now, focusShown, Tok.type_listPrimary_alpha, Tok.type_listPrimary_alphaDim)

    fun animating(now: Long): Boolean = pane.animating(now)

    fun wakeAt(now: Long): Long? = pane.wakeAt(now)

    fun tick(now: Long, thumb: Boolean, moving: Boolean) {
        pane.tick(now, thumb, moving)
    }

    override val ready: Boolean
        get() = stated && (size == 0 || (opened || untracked) && row(track.first) != null)

    fun state(st: PlayerState) {
        index = st.index
        size = st.queueSize
        stated = true
        untracked = st.track == null && st.service == null
    }

    suspend fun show(v: LibraryView, first: Int, last: Int) {
        if (size == 0) return
        paging.show(v, max(0, first), last)
    }

    internal suspend fun enter(v: LibraryView, st: PlayerState, first: Int, last: Int) {
        state(st)
        seen = keyOf(st)
        show(v, first, last)
    }

    internal suspend fun settle(v: LibraryView, player: Player, now: Long) {
        if (paging.window != null && changed(player.state.value)) follow(v, player, now)
        open(player.state.value, now)
    }

    fun open(st: PlayerState, now: Long): Boolean {
        if (!opened && !changed(st)) state(st)
        if (opened || (st.track == null && st.service == null) || paging.window == null || changed(st)) return false
        opened = true
        shown = count()
        place(st.index, now, false)
        return true
    }

    private fun keyOf(st: PlayerState) = Triple(st.queueRevision, st.index, st.queueSize)

    fun changed(st: PlayerState): Boolean = keyOf(st) != seen

    internal suspend fun follow(v: LibraryView, player: Player, now: Long, edited: Long? = null) = syncing.withLock {
        val st = player.state.value
        if (changed(st) || st.queueRevision == edited) sync(v, st, now)
    }

    suspend fun sync(v: LibraryView, st: PlayerState, now: Long) {
        val row = focus.row
        val key = pane.keyAt(row)
        val same = st.queueRevision == seen?.first
        val was = paging.window
        if (same) state(st)
        paging.reload(v)
        if (paging.window == null && st.queueSize > 0) paging.show(v, 0, 0)
        if (!same && was != null && revision == was.revision && revision != st.queueRevision) return
        state(st)
        shown = count()
        pane.reset()
        if (size == 0) {
            focus.set(0, 0, now, false)
            pane.go(size)
            seen = keyOf(st)
            return
        }
        val found = key?.let(pane.find)?.takeIf { it >= 0 }
        focus.set(found ?: focus.row.coerceIn(0, size - 1), size, now, false)
        pane.go(size, px = track.q + ((found ?: row) - row) * pitch)
        poke()
        seen = keyOf(st)
    }

    fun place(i: Int, now: Long, animate: Boolean) = pane.place(i, size, now, animate)

    fun aimTo(q: Int) = pane.aimTo(q)

    fun afterScroll(off: Int, now: Long) = pane.afterScroll(off, size, now)

    fun target(i: Int): SheetTarget? {
        val r = row(i) ?: return null
        val library = r.kind != Kind.Service
        return SheetTarget(
            SheetKind.Queue, r.title, Listing.Queue, paging.window?.generation ?: 0L, track = r.id.takeIf { library },
            slot = i, cur = index, size = size, revision = revision, library = library, from = SheetFrom.Queue,
        )
    }

    suspend fun tap(i: Int, src: MusicSource): Boolean {
        val rev = revision
        if (rev < 0 || row(i) == null) return false
        return try {
            src.player.playAt(i, rev)
            true
        } catch (_: Stale) {
            false
        }
    }

    suspend fun verb(word: String, i: Int, rev: Long, src: MusicSource, now: Long) {
        if (rev < 0) return
        val p = src.player
        val to = try {
            when (word) {
                REMOVE -> {
                    p.remove(i, rev)
                    i
                }
                PLAY_NEXT -> {
                    p.playNextAt(i, rev)
                    -1
                }
                MOVE_UP -> {
                    p.move(i, i - 1, rev)
                    i - 1
                }
                MOVE_DOWN -> {
                    p.move(i, i + 1, rev)
                    i + 1
                }
                else -> return
            }
        } catch (_: Stale) {
            src.viewed { v -> follow(v, p, now, p.state.value.queueRevision) }
            return
        }
        src.viewed { v -> follow(v, p, now, rev) }
        place(if (to < 0) index + 1 else to, now, true)
    }

    override fun drop() {
        lists = emptyList()
    }
}
