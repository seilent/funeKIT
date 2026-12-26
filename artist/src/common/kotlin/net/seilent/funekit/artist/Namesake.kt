package net.seilent.funekit.artist

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

class Song(val title: String, val artist: String, val fileNamed: () -> Boolean)

fun interface Songs {
    fun of(artist: String): List<Song>?
}

internal object Namesake {
    private const val TITLE_MAX = 100
    private const val WEIGHT_MIN = 4
    private const val WEIGHT_MAX = 12
    private const val READS = 6
    const val TITLES = 2
    private const val MARK = 8
    private val plain = Regex("(?:track|トラック|intro|outro|interlude|prelude|untitled|無題)?\\d*")
    private val version = Regex("[(（\\[［【~〜～]|\\s-\\s")
    private val guest = Regex("(?i)(?<![${Names.LATIN}])(?:feat(?:uring)?|ft)(?![${Names.LATIN}])")

    fun key(title: String?): String = LyricNames.artistKey(LyricNames.tails(title.orEmpty()))

    fun name(artist: String?): String = LyricNames.artistKey(artist.orEmpty()).ifEmpty { Names.fold(artist) }

    fun mark(artist: String, title: String): String = ArtCache.sha256("$artist\n${key(title)}".encodeToByteArray()).take(MARK)

    private fun weight(title: String): Int = key(title).let { k -> k.length + k.count { it >= '\u3040' } }

    private fun fit(title: String, name: String): Boolean = title.length <= TITLE_MAX && weight(title) >= WEIGHT_MIN &&
        !guest.containsMatchIn(Names.fold(title)) && !plain.matches(key(title)) && key(title) != LyricNames.artistKey(name)

    private fun order(name: String) = compareBy<Pair<Song, String>>(
        { (s, _) -> Names.fold(s.artist) != Names.fold(name) },
        { (_, t) -> version.containsMatchIn(t) },
        { (_, t) -> -minOf(weight(t), WEIGHT_MAX) },
    )

    fun pick(name: String, songs: List<Song>, went: List<String>, mark: (String) -> String): List<List<String>> {
        val all = songs.filter { LyricMatch.artistIn(it.artist, name) }
            .map { it to LyricNames.tails(it.title) }
            .filter { (_, t) -> fit(t, name) }
            .sortedWith(order(name))
            .distinctBy { (_, t) -> key(t) }
        val again = went.mapNotNull { m -> all.firstOrNull { (_, t) -> mark(t) == m }?.second }
        val more = all.filter { (_, t) -> mark(t) !in went }.take(READS - went.size).asSequence().filterNot { (s, _) -> s.fileNamed() }
        return listOf(again, more.take((TITLES - went.size).coerceAtLeast(0)).map { it.second }.toList())
    }

    fun sole(answers: List<Set<String>>, both: Boolean): String? = answers.filter { it.size == 1 }
        .takeIf { !both || it.size == answers.size }?.flatten()?.distinct()?.singleOrNull()
}

internal class Proofs<T : Any>(private val source: String, private val log: (String) -> Unit) : SynchronizedObject() {
    private val kept = HashMap<Any, List<T>>()

    fun of(key: Any, titles: Int, ask: () -> T?): T? {
        synchronized(this) { kept[key] }?.let { return it.firstOrNull() }
        val proof = ask()
        synchronized(this) { kept[key] = listOfNotNull(proof) }
        log("art namesake $source $titles ${if (proof == null) "none" else "proven"}")
        return proof
    }
}
