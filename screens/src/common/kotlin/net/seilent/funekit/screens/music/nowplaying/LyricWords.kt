package net.seilent.funekit.screens.music.nowplaying

import net.seilent.funekit.core.Lrc
import net.seilent.funekit.fxInt
import net.seilent.funekit.fxMul
import net.seilent.funekit.fxProgress
import net.seilent.funekit.kit.motion.Curves
import kotlin.math.max

const val LYRIC_WHOLE = Long.MIN_VALUE
private const val REFRESHES = 60L
private const val RISE_LEAD_MS = 80L
private const val RISE_LEAST_MS = 300L
private const val RISE_MOST_MS = 600L
private const val AFTER_NEXT = 2
private const val BACK_OUT_MS = 300L
private val ONE = fxInt(1)

private fun stepAt(ms: Long): Long = ms * REFRESHES / SECOND

private fun stepMs(n: Long): Long = (n * SECOND + REFRESHES - 1) / REFRESHES

internal fun wordNear(tick: Long, frame: Long): Boolean = tick >= 0 && tick - frame <= stepMs(1)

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

private fun backEnd(l: Lrc.Line): Long? {
    val words = l.roles.firstOrNull { it.kind == Lrc.RoleKind.Background }?.words.orEmpty()
    return if (words.isEmpty()) null else l.ms + words.maxOf { max(it.ms, it.end) }
}

internal fun backOut(lines: List<Lrc.Line>, line: Int): Long? =
    if (line >= 0 && line + 1 < lines.size) backEnd(lines[line])?.takeIf { it > lines[line + 1].ms } else null

internal fun backLight(end: Long, at: Long): Long = ONE - Curves.sine.fx(fxProgress(at - end, BACK_OUT_MS))

internal fun outTo(end: Long): Long = end + BACK_OUT_MS

internal fun LyricLight.rowAt(at: Long): Long = if (out == null) alpha else fxMul(alpha, backLight(out, at))

internal fun LyricLight.levelAt(row: Long, word: Int, at: Long): Int = lyricAlpha(fxMul(row, low + fxMul(ONE - low, wordRise(words, word, at - ms))))

internal fun LyricLight.riseFrom(word: Int): Long = ms + riseAt(words[word])

internal fun LyricLight.riseTo(word: Int): Long = riseFrom(word) + riseMs(words, word)

internal class WordSpan(val from: Long, val to: Long)

internal fun wordSpans(ms: Long, words: List<Lrc.Word>, drawn: IntArray): List<WordSpan> = drawn.map { i ->
    val from = ms + riseAt(words[i])
    WordSpan(from, from + riseMs(words, i))
}

internal fun backSpan(end: Long): WordSpan = WordSpan(end, outTo(end))

internal fun wordStand(spans: List<WordSpan>, ms: Long, at: Long): Long {
    var stand = ms - RISE_LEAD_MS
    for (s in spans) {
        if (at < s.from) continue
        if (at < s.to) return at
        stand = max(stand, s.to)
    }
    return stand
}

internal fun wordWait(spans: List<WordSpan>, at: Long): Long {
    var wait = -1L
    for (s in spans) {
        if (at >= s.to) continue
        if (at >= s.from) return 0
        if (wait < 0 || s.from - at < wait) wait = s.from - at
    }
    return wait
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
