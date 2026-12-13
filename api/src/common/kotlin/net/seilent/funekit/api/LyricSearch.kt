package net.seilent.funekit.api

import kotlinx.coroutines.flow.Flow

class LyricHit(val title: String, val artist: String, val durationMs: Long?, val key: String)

enum class LyricRound { Loading, Done, Offline }

class LyricFind(val hits: List<LyricHit>, val round: LyricRound)

sealed interface LyricPicked {
    data object Done : LyricPicked
    data object Empty : LyricPicked
    data object Offline : LyricPicked
    class Toast(val line: String) : LyricPicked
}

interface LyricSearch {
    val title: String? get() = null
    val artist: String? get() = null
    fun search(title: String, artist: String): Flow<LyricFind>
    suspend fun store(hit: LyricHit): LyricPicked
}
