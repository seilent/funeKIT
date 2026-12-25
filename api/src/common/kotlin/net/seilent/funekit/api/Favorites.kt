package net.seilent.funekit.api

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Heart { None, Favorite, Disliked }

private val twoStates: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()

interface Favorites {
    val revision: StateFlow<Long>
    val dislikes: StateFlow<Boolean> get() = twoStates

    suspend fun has(track: Long): Boolean
    suspend fun toggle(track: Long): Boolean
    suspend fun heart(track: Long): Heart = if (has(track)) Heart.Favorite else Heart.None
    suspend fun setHeart(track: Long, to: Heart): Unit = throw UnsupportedOperationException()
    suspend fun add(tracks: TrackSet): Int
    suspend fun remove(index: Int, revision: Long)
    suspend fun move(from: Int, to: Int, revision: Long)
}
