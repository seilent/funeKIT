package net.seilent.funekit.screens.music.overlay

import kotlinx.coroutines.CancellationException
import net.seilent.funekit.api.Busy
import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.NoCard
import net.seilent.funekit.api.Refused
import net.seilent.funekit.api.Row
import net.seilent.funekit.api.TrackInfo
import net.seilent.funekit.api.TrackSet
import net.seilent.funekit.screens.music.MusicSource
import net.seilent.funekit.screens.music.hub.FAVORITES
import net.seilent.funekit.screens.music.lists.ListViewModel

const val ADD_TOAST = "Songs added to now playing."
const val PLAY_NEXT_TOAST = "Songs will play next."
const val PIN_TOAST = "Pinned to Quickplay."
const val UNPIN_TOAST = "Unpinned from Quickplay."
const val NEW_PLAYLIST = "new playlist"
const val ADDED_TO = "added to "
const val NOT_READABLE = "playlist not readable"
const val SONG_NOT_DELETED = "song not deleted"
const val ALBUM_NOT_DELETED = "album not deleted"
const val BOOK_NOT_DELETED = "book not deleted"
const val FILE_NOT_DELETED = "file not deleted"
const val READ_ONLY = "card read only"
const val CUE_PART = "part of a cue image"
const val CARD_GONE = "card not available"
const val FAVS_UNREADABLE = "favorites not readable"
const val NOT_RENAMED = "playlist not renamed"
const val NAME_TAKEN = "name taken"
const val NAME_NOT_ALLOWED = "name not allowed"

sealed interface SheetDone {
    data object Close : SheetDone

    data class Toast(val line: String, val title: String, val typed: Boolean = false) : SheetDone

    data class Info(val track: Long, val live: Boolean, val generation: Long) : SheetDone

    data class Confirm(val playlist: Long) : SheetDone
}

class SheetDelete(val songs: Int, val artist: Long?, val files: Int = 0, val file: String? = null, val chapters: Int = 0, val delete: suspend (Long) -> DeleteDone)

sealed interface DeleteDone {
    data object Done : DeleteDone

    data class Partly(val kept: Int) : DeleteDone

    data object Refused : DeleteDone

    data object ReadOnly : DeleteDone

    data object Cue : DeleteDone

    data object NoCard : DeleteDone

    data class Words(val line: String, val title: String) : DeleteDone {
        init {
            require(line.isNotBlank()) { "a delete outcome shows a line" }
        }
    }
}

class DeleteAsk(val title: String, val items: List<String>, val lead: Int, val focus: Int)

fun deleteAsk(t: SheetTarget, songs: Int, files: Int = 0, file: String? = null, chapters: Int = 0): DeleteAsk {
    if (t.kind == SheetKind.Book) {
        val lead = listOfNotNull(t.title, files.takeIf { it > 0 }?.let { if (it == 1) "1 file" else "$it files" })
        val items = lead + listOf(YES, NO)
        return DeleteAsk(DELETE_BOOK_ASK, items, lead.size, items.lastIndex)
    }
    if (t.kind == SheetKind.Chapter) {
        val lead = listOfNotNull(file ?: t.title, chapters.takeIf { it > 1 }?.let { "$it chapters" })
        val items = lead + listOf(YES, NO)
        return DeleteAsk(DELETE_FILE_ASK, items, lead.size, items.lastIndex)
    }
    val album = t.kind == SheetKind.Album
    val lead = if (album) listOf(t.title, if (songs == 1) "1 song" else "$songs songs") else listOf(t.title)
    val items = lead + listOf(YES, NO)
    return DeleteAsk(if (album) DELETE_ALBUM_ASK else DELETE_SONG_ASK, items, lead.size, items.lastIndex)
}

fun deleteToast(t: SheetTarget, d: DeleteDone): SheetDone.Toast? {
    val book = t.kind == SheetKind.Book
    val album = t.kind == SheetKind.Album || book
    val what = when (t.kind) {
        SheetKind.Book -> BOOK_NOT_DELETED
        SheetKind.Album -> ALBUM_NOT_DELETED
        SheetKind.Chapter -> FILE_NOT_DELETED
        else -> SONG_NOT_DELETED
    }
    val unit = if (book) "file" else "song"
    return when (d) {
        DeleteDone.Done -> null
        is DeleteDone.Partly -> SheetDone.Toast(if (!album) what else if (d.kept == 1) "1 $unit not deleted" else "${d.kept} ${unit}s not deleted", t.title)
        DeleteDone.Refused -> SheetDone.Toast(what, t.title)
        DeleteDone.ReadOnly -> SheetDone.Toast(what, READ_ONLY)
        DeleteDone.Cue -> SheetDone.Toast(what, CUE_PART)
        DeleteDone.NoCard -> SheetDone.Toast(CARD_GONE, "")
        is DeleteDone.Words -> SheetDone.Toast(d.line, d.title)
    }
}

sealed interface PickTo {
    data object New : PickTo

    data object Favorites : PickTo

    data class Playlist(val id: Long) : PickTo
}

class Picker(val items: List<String>, val to: List<PickTo>)

suspend fun picker(src: MusicSource, own: Listing? = null): Picker {
    val lists = src.viewed { v -> v.page(Listing.Playlists, 0, v.page(Listing.Playlists, 0, 0).total).rows }.filter { it.writable && own != Listing.PlaylistTracks(it.id) }
    val favs = own != Listing.Favorites
    return Picker(
        listOfNotNull(NEW_PLAYLIST, FAVORITES.takeIf { favs }) + lists.map { it.title },
        listOfNotNull(PickTo.New, PickTo.Favorites.takeIf { favs }) + lists.map { PickTo.Playlist(it.id) },
    )
}

fun pickTracks(t: SheetTarget): TrackSet? {
    val track = t.track
    if ((t.kind == SheetKind.Song || t.kind == SheetKind.Entry) && track != null) return TrackSet.Ids(listOf(track))
    return t.listing?.let { TrackSet.Listed(it, t.generation) }
}

suspend fun runPick(i: Int, p: Picker, t: SheetTarget, src: MusicSource): SheetDone {
    val to = p.to.getOrNull(i) ?: return SheetDone.Close
    var name = p.items[i]
    val tracks = pickTracks(t) ?: return SheetDone.Close
    when (to) {
        PickTo.New -> {
            var made: Long? = null
            listWrite { made = src.playlists.create(tracks) }?.let { return it }
            val id = made ?: return SheetDone.Close
            name = src.viewed { v -> v.page(Listing.Playlists, 0, v.page(Listing.Playlists, 0, 0).total).rows.firstOrNull { it.id == id }?.title } ?: name
        }
        PickTo.Favorites -> listEdit(true, name) { src.favorites.add(tracks) }?.let { return it }
        is PickTo.Playlist -> listEdit(false, name) { src.playlists.add(to.id, tracks) }?.let { return it }
    }
    return SheetDone.Toast(ADDED_TO + name, t.title)
}

suspend fun runEntry(word: String, t: SheetTarget, view: ListViewModel?, src: MusicSource, now: Long): SheetDone {
    if (word == INFO) return t.track?.let { SheetDone.Info(it, false, t.generation) } ?: SheetDone.Close
    if (view != null) listEdit(view.listing == Listing.Favorites, view.title) { view.verb(word, t, src, now) }?.let { return it }
    return SheetDone.Close
}

suspend fun listEdit(favorites: Boolean, name: String, edit: suspend () -> Unit): SheetDone? = try {
    listWrite(edit)
} catch (e: CancellationException) {
    throw e
} catch (_: IllegalStateException) {
    if (favorites) SheetDone.Toast(FAVS_UNREADABLE, "") else SheetDone.Toast(NOT_READABLE, name)
}

private suspend fun listWrite(edit: suspend () -> Unit): SheetDone? = try {
    edit()
    null
} catch (_: NoCard) {
    SheetDone.Toast(CARD_GONE, "")
} catch (_: Busy) {
    SheetDone.Toast(CARD_GONE, "")
} catch (e: Refused) {
    refusal(e) ?: SheetDone.Close
}

private fun refusal(e: Refused, title: String = e.title): SheetDone.Toast? = if (e.text.isBlank()) null else SheetDone.Toast(e.text, title)

suspend fun runSheet(word: String, t: SheetTarget, src: MusicSource): SheetDone {
    val p = src.player
    val listing = t.listing
    when (word) {
        PLAY -> {
            val track = t.track
            val start = if (t.kind == SheetKind.Song || t.kind == SheetKind.Entry || t.kind == SheetKind.Chapter) t.start else -1
            if (listing != null) p.play(listing, t.generation, start, 0L) else if (track != null) p.play(listOf(track), 0, 0L)
        }
        START_OVER -> if (listing != null) p.play(listing, t.generation, 0, 0L)
        SHUFFLE -> if (listing != null) p.play(listing, t.generation, -1, 0L, shuffle = true)
        PLAY_NEXT, ADD -> {
            val one = t.kind == SheetKind.Song || t.kind == SheetKind.Entry || t.kind == SheetKind.Chapter || t.kind == SheetKind.Tile && t.pin == Kind.Song
            val next = word == PLAY_NEXT
            val n = try {
                when {
                    one && t.track != null -> if (next) p.playNext(listOf(t.track)) else p.enqueue(listOf(t.track))
                    listing != null -> if (next) p.playNext(listing, t.generation) else p.enqueue(listing, t.generation)
                    else -> return SheetDone.Close
                }
            } catch (e: Refused) {
                return refusal(e, "") ?: throw e
            }
            if (n <= 0) return SheetDone.Close
            return SheetDone.Toast(if (next) PLAY_NEXT_TOAST else ADD_TOAST, "", typed = true)
        }
        PIN, UNPIN_QP, UNPIN -> {
            val k = t.pin
            if (!src.quickplay.available.value || k == null) return SheetDone.Close
            val on = word == PIN
            if (on) src.quickplay.pin(k, t.id) else src.quickplay.unpin(k, t.id)
            return SheetDone.Toast(if (on) PIN_TOAST else UNPIN_TOAST, "", typed = true)
        }
        INFO -> t.track?.let { return SheetDone.Info(it, listing == Listing.Queue, t.generation) }
        DELETE_PLAYLIST -> if (t.kind == SheetKind.Playlist) return SheetDone.Confirm(t.id)
    }
    return SheetDone.Close
}

suspend fun artistRows(t: SheetTarget, src: MusicSource, leave: Long? = null): List<Row> {
    val track = t.track ?: return emptyList()
    val v = src.library.view(t.generation)
    val ids = v.trackIds(track)?.artists?.filter { it != leave } ?: return emptyList()
    return ids.mapNotNull { v.artist(it) }
}

suspend fun confirmDelete(word: String, playlist: Long, src: MusicSource): SheetDone? =
    if (word == DELETE_PLAYLIST) listWrite { src.playlists.delete(playlist) } else null

suspend fun infoOf(d: SheetDone.Info, src: MusicSource): TrackInfo? =
    if (d.live) src.viewed { it.trackInfo(d.track) } else src.library.view(d.generation).trackInfo(d.track)
