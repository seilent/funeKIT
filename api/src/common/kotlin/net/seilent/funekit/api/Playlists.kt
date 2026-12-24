package net.seilent.funekit.api

import kotlinx.coroutines.flow.StateFlow

enum class Renamed { Done, NameTaken, NameNotAllowed, Gone }

interface Playlists {
    val revision: StateFlow<Long>
    val renames: Boolean get() = false
    val available: StateFlow<Boolean> get() = offered

    suspend fun create(tracks: TrackSet): Long?
    suspend fun add(id: Long, tracks: TrackSet)
    suspend fun remove(id: Long, index: Int, revision: Long)
    suspend fun move(id: Long, from: Int, to: Int, revision: Long)
    suspend fun delete(id: Long)
    suspend fun rename(id: Long, name: String): Renamed = throw Refused()
}
