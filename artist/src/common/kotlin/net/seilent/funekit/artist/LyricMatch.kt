package net.seilent.funekit.artist

import kotlin.math.abs

object LyricMatch {
    private const val MATCH_S = 2.0

    fun seconds(ms: Long): Long = (ms + 500) / 1000

    fun title(found: String?, asked: String): Boolean = LyricNames.fold(found ?: "") == LyricNames.fold(asked)

    fun artist(found: String?, asked: String): Boolean {
        val k = LyricNames.artistKey(asked)
        return if (k.isEmpty()) Names.fold(found) == Names.fold(asked) else LyricNames.artistKey(found ?: "") == k
    }

    fun artistIn(found: String?, asked: String): Boolean = " ${LyricNames.fold(Names.fold(found))} ".contains(" ${LyricNames.fold(Names.fold(asked))} ")

    fun duration(foundS: Double, askedMs: Long): Boolean = abs(foundS - seconds(askedMs)) <= MATCH_S
}
