package net.seilent.funekit.artist

import kotlinx.io.IOException

class LyricChain(
    private val sources: LyricSources,
    private val lrclib: (Lrclib.Query) -> Lrclib.Found?,
    private val netease: ((Lrclib.Query) -> Lrclib.Found?)? = null,
    private val plugins: Map<String, (Lrclib.Query) -> Lrclib.Found?> = emptyMap(),
    private val syllable: Set<String> = emptySet(),
    private val level: ((Lrclib.Found) -> Int)? = null,
    private val skip: (String) -> Boolean = { false },
) {
    sealed interface Outcome {
        data object Answered : Outcome
        data class Failed(val e: IOException) : Outcome
        data object Skipped : Outcome
        data object NotAsked : Outcome
    }

    data class Chain(val found: Lrclib.Found?, val outcome: Map<String, Outcome>)

    private val upgrade: Set<String> = sources.ordered.filter { it in syllable && it in plugins && it != LyricSources.LRCLIB && it != LyricSources.NETEASE }.toSet()

    private val rank: ((Lrclib.Found) -> Int)? = level.takeIf { upgrade.isNotEmpty() }

    init {
        require(upgrade.isEmpty() || level != null)
    }

    fun get(q: Lrclib.Query): Chain {
        val outcome = LinkedHashMap<String, Outcome>()
        var best: Lrclib.Found? = null
        var held = -1
        for (id in sources.ordered) {
            if (best?.synced == true && (held >= TOP || id !in upgrade)) {
                outcome[id] = Outcome.NotAsked
                continue
            }
            if (skip(id)) {
                outcome[id] = Outcome.Skipped
                continue
            }
            val fetch = when (id) {
                LyricSources.LRCLIB -> lrclib
                LyricSources.NETEASE -> netease
                else -> plugins[id]
            }
            if (fetch == null) {
                outcome[id] = Outcome.Skipped
                continue
            }
            val got = try {
                fetch(q)
            } catch (e: LyricsFileException) {
                throw e
            } catch (e: IOException) {
                outcome[id] = Outcome.Failed(e)
                continue
            }
            outcome[id] = Outcome.Answered
            val own = id == LyricSources.LRCLIB || id == LyricSources.NETEASE
            val found = (if (own) got else got?.copy(source = id)) ?: continue
            if (!found.synced) {
                if (best == null) best = found
                continue
            }
            val r = rank?.invoke(found) ?: 0
            if (best?.synced != true || r > held) {
                best = found
                held = r
            }
        }
        return Chain(best, outcome)
    }

    private companion object {
        const val TOP = 2
    }
}
