package net.seilent.funekit.screens.music.nowplaying

import net.seilent.funekit.core.Lrc
import net.seilent.funekit.fxProgress
import net.seilent.funekit.kit.motion.Curves
import kotlin.math.max

const val LYRIC_WHOLE = Long.MIN_VALUE
private const val WORD_STEP = 3L
private const val REFRESHES = 60L
private const val RISE_LEAD_MS = 80L
private const val RISE_LEAST_MS = 300L
private const val RISE_MOST_MS = 600L
private const val AFTER_NEXT = 2

private fun stepAt(ms: Long): Long = ms * REFRESHES / (WORD_STEP * SECOND)

private fun stepMs(n: Long): Long = (n * WORD_STEP * SECOND + REFRESHES - 1) / REFRESHES

internal fun wordTick(now: Long): Long = stepMs(stepAt(now))

private fun tickAfter(ms: Long): Long = stepMs(stepAt(ms) + 1)

internal fun wordStarts(text: String, words: List<Lrc.Word>): IntArray {
    val b = text.encodeToByteArray()
    return IntArray(words.size) { b.decodeToString(0, words[it].byte).length }
}

private fun riseAt(w: Lrc.Word): Long = w.ms - RISE_LEAD_MS

private fun riseMs(words: List<Lrc.Word>, i: Int): Long {
    val d = (words[i].end - words[i].ms).toLong().coerceIn(RISE_LEAST_MS, RISE_MOST_MS)
    return if (i + AFTER_NEXT < words.size) (words[i + AFTER_NEXT].ms - words[i].ms).toLong().coerceIn(1L, d) else d
}

internal fun wordRise(words: List<Lrc.Word>, i: Int, at: Long): Long = Curves.sine.fx(fxProgress(at - riseAt(words[i]), riseMs(words, i)))

internal fun wordStand(words: List<Lrc.Word>, drawn: IntArray, at: Long): Long {
    var stand = -RISE_LEAD_MS
    for (i in drawn) {
        val from = riseAt(words[i])
        if (at < from) break
        val to = from + riseMs(words, i)
        if (at < to) return at
        stand = max(stand, to)
    }
    return stand
}

internal fun wordWait(words: List<Lrc.Word>, drawn: IntArray, at: Long): Long {
    for (i in drawn) {
        val from = riseAt(words[i])
        if (at < from) return from - at
        if (at < from + riseMs(words, i)) return 0
    }
    return -1
}

private fun lightAt(np: NowPlayingModel, now: Long): Long {
    val t = wordTick(now)
    return np.position(t, npNanosAt(t))
}

internal fun LyricView.Column.lit(np: NowPlayingModel, k: LyricsInk, now: Long, shown: Boolean = true): LyricView.Column {
    val m = np.lyrics
    return when {
        m.whole || !m.sung(from) && !m.sung(to) -> this
        from != to || !shown || k.gen != m.gen -> copy(at = lightAt(np, now))
        else -> copy(at = k.standAt(to, lightAt(np, now)))
    }
}

internal fun wordDue(np: NowPlayingModel, k: LyricsInk, v: LyricView, at: LyricAt, frame: Long): Long {
    if (v !is LyricView.Column || v.at == LYRIC_WHOLE || !at.running || k.gen != np.lyrics.gen) return -1
    val wait = k.waitAt(v.to, lightAt(np, frame))
    if (wait < 0) return -1
    return tickAfter(max(frame, wordTick(frame) + (wait * SPEED_PCT + at.speedPct - 1) / at.speedPct - 1))
}
