package net.seilent.funekit.screens.music.overlay

import net.seilent.funekit.api.Kind
import net.seilent.funekit.api.Listing

const val PLAY = "play"
const val PLAY_NEXT = "play next"
const val ADD = "add to now playing"
const val SHUFFLE = "shuffle"
const val PIN = "pin to quickplay"
const val UNPIN_QP = "unpin from quickplay"
const val UNPIN = "unpin"
const val INFO = "info"
const val DELETE_PLAYLIST = "delete playlist"
const val YES = "yes"
const val NO = "no"
const val DELETE_ASK = "delete playlist?"
const val DELETE = "delete"
const val DELETE_SONG_ASK = "delete song?"
const val DELETE_ALBUM_ASK = "delete album?"
const val REMOVE = "remove"
const val MOVE_UP = "move up"
const val MOVE_DOWN = "move down"
const val ADD_TO_PLAYLIST = "add to playlist"
const val OPEN_PLAYLIST = "open playlist"
const val RENAME_PLAYLIST = "rename playlist"
const val GO_TO_ALBUM = "go to album"
const val GO_TO_ARTIST = "go to artist"
const val OPEN_ALBUM = "open album"
const val START_OVER = "start over"
const val OPEN_BOOK = "open book"
const val DELETE_BOOK_ASK = "delete book?"
const val DELETE_FILE_ASK = "delete file?"

private val kitWords = setOf(
    PLAY, PLAY_NEXT, ADD, SHUFFLE, PIN, UNPIN_QP, UNPIN, INFO, DELETE_PLAYLIST, REMOVE, MOVE_UP, MOVE_DOWN, ADD_TO_PLAYLIST,
    OPEN_PLAYLIST, GO_TO_ALBUM, GO_TO_ARTIST, DELETE, RENAME_PLAYLIST, OPEN_ALBUM, START_OVER, OPEN_BOOK,
)

enum class SheetKind { Song, Album, Artist, Genre, Folder, Playlist, Favorites, Tile, Queue, Entry, Book, Chapter }

val SheetKind.word: String get() = name.lowercase()

enum class SheetFrom { Other, Hub, Playlists, View, History, Queue, Tile, NowPlaying, Album, Artist, AlbumCol, Search }

data class SheetTarget(
    val kind: SheetKind,
    val title: String,
    val listing: Listing? = null,
    val generation: Long = 0L,
    val start: Int = 0,
    val track: Long? = null,
    val pin: Kind? = null,
    val id: Long = 0L,
    val songs: Int = 0,
    val writable: Boolean = false,
    val slot: Int = -1,
    val cur: Int = -1,
    val size: Int = 0,
    val revision: Long = 0L,
    val library: Boolean = true,
    val pinned: Boolean? = null,
    val from: SheetFrom = SheetFrom.Other,
)

class SheetExtra(val word: String, val act: (Long) -> ExtraSheet?)

class ExtraSheet(val title: String, val items: List<String>, val pick: (Int) -> Boolean)

fun sheetWords(
    t: SheetTarget,
    pinned: Boolean,
    delete: Boolean,
    extras: List<SheetExtra>,
    pins: Boolean = true,
    renames: Boolean = false,
    goArtist: Boolean = false,
    goAlbum: Boolean = true,
    lists: Boolean = true,
): List<String> {
    for (e in extras) require(e.word !in kitWords) { "an extra takes a word no kit sheet shows: ${e.word}" }
    val del = delete && (t.kind == SheetKind.Song || t.kind == SheetKind.Album || t.kind == SheetKind.Book || t.kind == SheetKind.Chapter)
    return sheetItems(t, pinned, pins, renames, goArtist, goAlbum, lists) + listOfNotNull(DELETE.takeIf { del }) + extras.map { it.word }
}

fun sheetItems(
    t: SheetTarget,
    pinned: Boolean,
    pins: Boolean = true,
    renames: Boolean = false,
    goArtist: Boolean = false,
    goAlbum: Boolean = true,
    lists: Boolean = true,
): List<String> {
    val pin = if (!pins) null else if (pinned) UNPIN_QP else PIN
    val playlist = ADD_TO_PLAYLIST.takeIf { lists }
    return when (t.kind) {
        SheetKind.Song -> buildList {
            addAll(listOfNotNull(PLAY, PLAY_NEXT, ADD, playlist, pin, INFO))
            if (t.from != SheetFrom.Album) add(GO_TO_ALBUM)
            if (goArtist) add(GO_TO_ARTIST)
        }
        SheetKind.Album, SheetKind.Artist -> listOfNotNull(
            PLAY, PLAY_NEXT, ADD, SHUFFLE,
            OPEN_ALBUM.takeIf { t.kind == SheetKind.Album && t.from == SheetFrom.History },
            playlist, pin,
        )
        SheetKind.Genre, SheetKind.Folder -> listOfNotNull(PLAY, PLAY_NEXT, ADD, SHUFFLE, playlist)
        SheetKind.Playlist, SheetKind.Favorites -> buildList {
            if (t.songs > 0) addAll(listOfNotNull(PLAY, PLAY_NEXT, ADD, playlist, SHUFFLE))
            add(OPEN_PLAYLIST)
            if (t.kind == SheetKind.Playlist && t.writable && renames) add(RENAME_PLAYLIST)
            if (t.kind == SheetKind.Playlist && t.writable) add(DELETE_PLAYLIST)
        }
        SheetKind.Tile -> listOfNotNull(if (!pins) null else if (pinned) UNPIN else PIN, PLAY_NEXT, ADD)
        SheetKind.Queue -> buildList {
            add(REMOVE)
            if (t.slot != t.cur && t.slot != t.cur + 1) add(PLAY_NEXT)
            if (t.slot > 0) add(MOVE_UP)
            if (t.slot < t.size - 1) add(MOVE_DOWN)
            if (t.library) add(INFO)
        }
        SheetKind.Entry -> buildList {
            addAll(listOfNotNull(PLAY, PLAY_NEXT, ADD, playlist, pin))
            if (t.writable) {
                add(REMOVE)
                if (t.slot > 0) add(MOVE_UP)
                if (t.slot < t.size - 1) add(MOVE_DOWN)
            }
            add(INFO)
            if (goAlbum) add(GO_TO_ALBUM)
            add(GO_TO_ARTIST)
        }
        SheetKind.Book -> listOfNotNull(PLAY, START_OVER, PLAY_NEXT, ADD, OPEN_BOOK.takeIf { t.from == SheetFrom.History }, pin)
        SheetKind.Chapter -> listOfNotNull(PLAY, PLAY_NEXT, ADD, pin)
    }
}
