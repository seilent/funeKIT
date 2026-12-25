package net.seilent.funekit.screens.host

import net.seilent.funekit.api.Heart
import net.seilent.funekit.api.Repeat
import net.seilent.funekit.screens.music.nowplaying.NowPlayingModel
import net.seilent.funekit.screens.music.nowplaying.PhoneRepeat
import net.seilent.funekit.screens.music.overlay.INFO

const val KEY_REPEAT = "repeat "
const val KEY_SHUFFLE = "shuffle "
const val KEY_SPEED = "speed "
const val FAV_ADD = "add to favorites"
const val FAV_REMOVE = "remove from favorites"
const val DISLIKE = "dislike"
const val DISLIKE_REMOVE = "remove dislike"
const val KEY_QUEUE = "queue"
const val LYRICS_OFFSET = "lyrics offset"
private const val ON = "on"
private const val OFF = "off"
private const val ALL = "all"
private const val ONE = "one"

class NpKeyVerb(val word: String, val act: () -> Unit)

fun repeatWord(r: Repeat): String = when (r) {
    Repeat.All -> ALL
    Repeat.One -> ONE
    Repeat.Off -> OFF
}

fun phoneRepeatWord(r: PhoneRepeat): String = when (r) {
    PhoneRepeat.All -> ALL
    PhoneRepeat.One -> ONE
    PhoneRepeat.Off -> OFF
}

fun npHeartWord(np: NowPlayingModel, dislikes: Boolean): String? = if (!np.heartShown() || !np.heartKnown) null else when (np.heartNow) {
    Heart.None -> FAV_ADD
    Heart.Favorite -> if (dislikes) DISLIKE else FAV_REMOVE
    Heart.Disliked -> if (dislikes) DISLIKE_REMOVE else FAV_ADD
}

fun npKeyWords(np: NowPlayingModel, local: Boolean, lyrics: Boolean, art: List<String>, dislikes: Boolean): List<String> {
    val repeat = if (np.variant) phoneRepeatWord(np.phoneRepeatOn) else repeatWord(np.repeatOn)
    val on = if (np.variant) np.phoneShuffleOn else np.shuffleOn
    val shuffle = if (on) ON else OFF
    val words = when {
        !np.bookRings() -> mutableListOf(KEY_REPEAT + repeat, KEY_SHUFFLE + shuffle)
        np.state.stretch -> mutableListOf(KEY_SPEED + np.face(1).orEmpty())
        else -> mutableListOf()
    }
    if (np.variant) return words
    npHeartWord(np, dislikes)?.let { words += it }
    words += KEY_QUEUE
    if (local) words += INFO
    words += art
    if (lyrics) words += LYRICS_OFFSET
    return words
}
