package net.seilent.funekit.screens.music.nowplaying

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import net.seilent.funekit.api.LyricHit
import net.seilent.funekit.api.LyricSearch
import net.seilent.funekit.screens.settings.LOADING

const val SEARCH_LYRICS = "search lyrics"
const val PICK_TITLE = "title"
const val PICK_ARTIST = "artist"
const val PICK_SEARCH = "search"
const val PICK_RESULTS = "results"
const val NOTHING_FOUND = "nothing found"
const val NO_NETWORK = "no network"
const val NOT_CONNECTED = "not connected"

internal const val RESULTS_MAX = 20

internal val SEARCH_ITEMS = listOf(PICK_TITLE, PICK_ARTIST, PICK_SEARCH)

internal val SEARCH_TYPED = listOf(true, true, false)

internal enum class PickStep { None, Search, Results }

internal class PickStage {
    var at by mutableStateOf(PickStep.None)
    var search: LyricSearch? = null
    var title = ""
    var artist = ""
    var hits: List<LyricHit> = emptyList()
    var line = LOADING
    val left = HashSet<String>()
    var focus: String? = null
    var storing = false
    var gen = 0
    var round: Job? = null
    var store: Job? = null

    fun cut() {
        gen++
        round?.cancel()
        round = null
    }

    fun drop() {
        cut()
        store?.cancel()
        store = null
        storing = false
        left.clear()
    }
}

internal fun hitLine(h: LyricHit): String = "${h.title} / ${h.artist}"

internal fun hitTime(h: LyricHit): String = h.durationMs?.let(::npTime) ?: ""
