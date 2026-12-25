package net.seilent.funekit.screens.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import net.seilent.funekit.api.Busy
import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.LibraryCaps
import net.seilent.funekit.api.LibraryView
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Row
import kotlin.math.max
import kotlin.math.min

private const val WINDOW = 64

class Window(val generation: Long, val revision: Long, val offset: Int, val total: Int, val rows: List<Row>) {
    val end: Int get() = offset + rows.size

    fun row(i: Int): Row? = rows.getOrNull(i - offset)

    fun has(first: Int, last: Int): Boolean = first >= offset && (last < end || end >= total)
}

data class Migration(val at: Int, val busy: Boolean = false, val found: Boolean = false)

internal class PageTurn(val to: Migration, val total: Int, val land: () -> Unit)

class Paging(val listing: Listing, private val ahead: Int = WINDOW) {
    var window: Window? by mutableStateOf(null)
        private set

    private class Ask(val lo: Int, val hi: Int)

    private var asked: Ask? = null
    private var turning: Ask? = null

    private suspend fun whole(view: LibraryView, lo: Int, hi: Int): Window {
        val p = view.page(listing, lo, hi - lo)
        return Window(p.generation, p.revision, p.offset, p.total, p.rows)
    }

    private fun ask(view: LibraryView, lo: Int, hi: Int): Ask {
        val a = Ask(lo, hi)
        asked = a
        if (window?.generation != view.generation) turning = a
        return a
    }

    private fun take(mine: Ask, w: Window) {
        if (mine !== asked && mine !== turning) return
        asked = mine
        if (mine === turning) turning = null
        window = w
    }

    suspend fun show(view: LibraryView, first: Int, last: Int) {
        val lo = max(0, first - ahead)
        val hi = last + 1 + ahead
        val w = window
        if (w != null && w.generation == view.generation && w.has(first, last)) return
        val mine = ask(view, lo, hi)
        if (w == null || w.generation != view.generation || hi < w.offset || lo > w.end) {
            take(mine, whole(view, lo, hi))
            return
        }
        val before = if (lo < w.offset) view.page(listing, lo, w.offset - lo) else null
        val after = if (hi > w.end && w.end < w.total) view.page(listing, w.end, hi - w.end) else null
        if (mine !== asked) return
        val pages = listOfNotNull(before, after)
        if (pages.any { it.generation != w.generation || it.revision != w.revision }) {
            take(mine, whole(view, lo, hi))
            return
        }
        val rows = (before?.rows ?: emptyList()) + w.rows + (after?.rows ?: emptyList())
        take(mine, Window(w.generation, w.revision, before?.offset ?: w.offset, pages.lastOrNull()?.total ?: w.total, rows))
    }

    internal suspend fun open(view: LibraryView): Int {
        show(view, 0, 0)
        return window?.takeIf { it.generation == view.generation }?.total ?: view.page(listing, 0, 0).total
    }

    suspend fun reload(view: LibraryView, union: Boolean = true) {
        val last = asked ?: return
        var lo = last.lo
        var hi = last.hi
        val w = window
        if (union && w != null && hi >= w.offset && lo <= w.end) {
            lo = min(lo, w.offset)
            hi = max(hi, w.end)
        }
        val mine = ask(view, lo, hi)
        take(mine, whole(view, lo, hi))
    }

    suspend fun follow(revisions: Flow<Long>, view: suspend () -> LibraryView) {
        revisions.drop(1).collect { reload(view()) }
    }

    suspend fun migrate(view: LibraryView, kind: Kind, id: Long, index: Int, caps: LibraryCaps = LibraryCaps()): Migration =
        turn(view, kind, id, index, caps).also { it.land() }.to

    internal suspend fun turn(view: LibraryView, kind: Kind, id: Long?, index: Int, caps: LibraryCaps = LibraryCaps()): PageTurn {
        val mine = asked
        var busy = false
        val found = try {
            if (id != null && caps.indexOf(listing)) view.indexOf(listing, kind, id) else null
        } catch (e: Busy) {
            busy = true
            null
        }
        val at = found ?: index.coerceIn(0, max(0, view.page(listing, 0, 0).total - 1))
        val to = Migration(at, busy, found != null)
        val now = window
        if (mine !== asked && now != null && now.generation == view.generation) return PageTurn(to, now.total) {}
        val lo = max(0, at - ahead)
        val hi = at + 1 + ahead
        val turn = ask(view, lo, hi)
        val w = whole(view, lo, hi)
        return PageTurn(to, w.total) { take(turn, w) }
    }
}
