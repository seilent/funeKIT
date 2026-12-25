package net.seilent.funekit.artist

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.io.IOException
import net.seilent.funekit.core.Digest
import net.seilent.funekit.core.Host
import net.seilent.funekit.core.hex2
import kotlin.math.roundToLong
import kotlin.random.Random

class Lrclib(
    private val dir: String,
    http: Http,
    agent: Agent,
    private val enabled: () -> Boolean,
    private val clock: () -> Long = { Host.sys.nowMs() },
    sleep: (Long) -> Unit = { Host.sys.sleep(it) },
    mono: () -> Long = { Host.sys.monoMs() },
    random: Random = Random.Default,
) : SynchronizedObject() {
    data class Found(val text: String, val synced: Boolean, val source: String = LyricSources.LRCLIB)

    data class Query(val track: String, val artist: String, val album: String?, val durationMs: Long?, val artists: List<String> = emptyList(), val isrc: String? = null) {
        val key: String get() = hash("$track\n$artist\n${album ?: ""}\n${durationMs?.let { LyricMatch.seconds(it) } ?: ""}")
    }

    data class Hit(val id: Long, val title: String, val artist: String, val album: String?, val durationMs: Long?, val text: String)

    private val files = FileStore(dir)

    private val limiter = RateLimiter(INTERVAL_MS, mono)

    private val api = Api(http, agent.userAgent, limiter, sleep, tries = TRIES, jitter = { random.nextDouble() * JITTER })

    private val hand = Api(
        http,
        agent.userAgent,
        object : Gate by PlainGate(limiter, { ms, _ -> sleep(ms) }) {
            override fun <T> call(url: String, run: HttpRun?, block: () -> T): T = if (enabled()) block() else throw Off()
        },
        tries = HAND_TRIES,
        jitter = { random.nextDouble() * JITTER },
    )

    fun get(q: Query, store: LyricStore = files, run: HttpRun?): Found? {
        synchronized(this) {
            if (!enabled()) return null
            store.read("${q.key}.lrc")?.let { return Found(it, true) }
            val txt = "${q.key}.txt"
            val miss = "${q.key}.miss"
            store.read(miss)?.let { m ->
                val lines = m.lines()
                if (lines.getOrNull(1) == LOOKUP && clock() - (lines[0].trim().toLongOrNull() ?: 0) in 0 until MISS_MS) {
                    return store.read(txt)?.let { Found(it, false) }
                }
            }
            val j = api.json(url(q.track, q.artist, q.durationMs), run)
            val first = synced(j)
            val ask = q.durationMs?.takeIf { first == null && j?.get("instrumental")?.bool != true }
            val second = ask?.let { split(q, it, run) }
            val third = ask?.takeIf { second?.synced != true }?.let { cleaned(q, it, run) }
            val fourth = ask?.takeIf { plain(j) == null && second == null && third == null }?.let { search(q, it, run) }
            val found = first ?: second?.takeIf { it.synced } ?: third?.takeIf { it.synced } ?: plain(j) ?: second ?: third ?: fourth
            when {
                found == null -> {
                    store.delete(txt)
                    store.save(miss, "${clock()}\n$LOOKUP")
                }
                found.synced -> {
                    store.save("${q.key}.lrc", found.text)
                    store.delete(txt)
                    store.delete(miss)
                }
                else -> {
                    store.save(txt, found.text)
                    store.save(miss, "${clock()}\n$LOOKUP")
                }
            }
            return found
        }
    }

    fun search(title: String, artist: String, run: HttpRun?): List<Hit>? {
        if (!enabled()) return null
        if (title.isBlank()) return emptyList()
        val a = artist.trim()
        val url = buildString {
            append(SEARCH).append("?track_name=").append(Api.enc(title))
            if (a.isNotBlank()) append("&artist_name=").append(Api.enc(a))
        }
        val j = try {
            hand.json(url, run) ?: throw IOException("no answer: ${serverOf(url)}")
        } catch (_: Off) {
            return null
        }
        return j.list.mapNotNull { r ->
            val id = r["id"].long ?: return@mapNotNull null
            val name = r["trackName"].str?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            synced(r)?.let { Hit(id, name, r["artistName"].str ?: "", r["albumName"].str, r["duration"].double?.let { d -> (d * 1000).roundToLong() }, it.text) }
        }
    }

    private fun synced(j: J?): Found? = j?.get("syncedLyrics")?.str?.takeIf { it.isNotBlank() && j["instrumental"].bool != true }?.let { Found(it, true) }

    private fun plain(j: J?): Found? = j?.get("plainLyrics")?.str?.takeIf { it.isNotBlank() && j["instrumental"].bool != true }?.let { Found(it, false) }

    private fun split(q: Query, durationMs: Long, run: HttpRun?): Found? {
        val (track, artist) = LyricNames.split(q.track, q.artist) ?: return null
        val j = api.json(url(track, artist, durationMs), run) ?: return null
        if (!matches(j, track, durationMs)) return null
        return synced(j) ?: plain(j)
    }

    private fun cleaned(q: Query, durationMs: Long, run: HttpRun?): Found? {
        val c = LyricNames.clean(q.track, q.artist)
        val sent = hashSetOf(q.track to q.artist)
        LyricNames.split(q.track, q.artist)?.let { sent += it }
        val artists = listOfNotNull(c.artist) + c.tags + listOfNotNull(q.artist.takeIf { c.artist == null })
        val queries = artists.map { c.title to it }.filter { it.first.isNotEmpty() && sent.add(it) }.take(CLEAN_QUERIES)
        var plain: Found? = null
        for ((track, artist) in queries) {
            val j = api.json(url(track, artist, durationMs), run) ?: continue
            if (!matches(j, track, durationMs) || !LyricMatch.artist(j["artistName"].str, artist)) continue
            synced(j)?.let { return it }
            plain = plain ?: plain(j)
        }
        return plain
    }

    private fun search(q: Query, durationMs: Long, run: HttpRun?): Found? {
        if (LyricNames.artistKey(q.artist).isEmpty()) return null
        val track = LyricNames.tails(q.track)
        val j = api.json("$SEARCH?track_name=${Api.enc(track)}&artist_name=${Api.enc(q.artist)}", run) ?: return null
        val hits = j.list.filter { (matches(it, q.track, durationMs) || matches(it, track, durationMs)) && LyricMatch.artistIn(it["artistName"].str, q.artist) }
        return hits.firstNotNullOfOrNull { synced(it) } ?: hits.firstNotNullOfOrNull { plain(it) }
    }

    private fun matches(j: J, track: String, durationMs: Long): Boolean {
        val d = j["duration"].double ?: return false
        return LyricMatch.title(j["trackName"].str, track) && LyricMatch.duration(d, durationMs)
    }

    private fun url(track: String, artist: String, durationMs: Long?): String = buildString {
        append(BASE).append("?track_name=").append(Api.enc(track)).append("&artist_name=").append(Api.enc(artist))
        durationMs?.let { append("&duration=").append(LyricMatch.seconds(it)) }
    }

    companion object {
        const val BASE = "https://lrclib.net/api/get"
        const val MISS_MS = 7L * 24 * 3600 * 1000
        const val LOOKUP = "cleaned=4"
        private const val SEARCH = "https://lrclib.net/api/search"
        private const val INTERVAL_MS = 1000L
        private const val JITTER = 0.3
        private const val TRIES = 6
        private const val HAND_TRIES = 1
        private const val CLEAN_QUERIES = 3

        private fun hash(s: String) = Host.sys.digest(Digest.SHA256, s.encodeToByteArray()).take(12).joinToString("") { it.hex2() }
    }

    private class Off : RuntimeException()
}

class LyricsFileException(message: String, cause: Throwable? = null) : StoreException(message, cause)
