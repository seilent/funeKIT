package net.seilent.funekit.artist

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import net.seilent.funekit.core.Paths
import net.seilent.funekit.core.Tsv

class ArtPicks(private val file: String? = null, private val crops: ArtCrops = ArtCrops(), private val log: (String) -> Unit = {}) : SynchronizedObject() {
    data class Pick(
        val key: String,
        val key2: String?,
        val name: String,
        val kind: String,
        val source: String,
        val url: String,
        val id: String,
        val sha: String,
        val credit: Credit?,
        val mbid: String?,
        val at: Long,
        val failedAt: Long? = null,
        val was: String = "",
    ) {
        val keys: List<String> get() = listOfNotNull(key, key2)
        val cacheKey: String get() = PREFIX + key
    }

    private val picks = ArrayList<Pick>()
    var skipped = 0
        private set
    var read = false
        private set

    init {
        load()
    }

    fun of(tag: String?, name: String): Pick? {
        synchronized(this) {
            val k = Names.mbid(tag) ?: "name:${Names.fold(name)}"
            return picks.firstOrNull { k in it.keys }
        }
    }

    fun byCache(key: String): Pick? = synchronized(this) { picks.firstOrNull { it.cacheKey == key } }

    fun add(p: Pick) {
        synchronized(this) {
            val gone = picks.filter { it.keys.any { k -> k in p.keys } }
            picks.removeAll { it.keys.any { k -> k in p.keys } }
            picks += p
            for (o in gone) if (o.id != p.id || o.at != p.at) crops.drop(o)
        }
    }

    fun remove(p: Pick) {
        synchronized(this) {
            picks.removeAll { it.key == p.key && it.at == p.at }
            crops.drop(p)
        }
    }

    fun point(p: Pick): Pair<Int, Int>? = crops.get(p)

    fun setPoint(p: Pick, point: Pair<Int, Int>?) = crops.set(p, point)

    fun <T> ifCurrent(p: Pick, block: () -> T): T? = synchronized(this) { if (picks.any { it.key == p.key && it.at == p.at }) block() else null }

    fun failed(p: Pick, at: Long) {
        synchronized(this) {
            log("art pick fetch failed ${p.source}")
            for (i in picks.indices) picks[i] = picks[i].let { if (it.key == p.key && it.at == p.at) it.copy(failedAt = at) else it }
        }
    }

    fun retry(p: Pick) {
        synchronized(this) {
            for (i in picks.indices) picks[i] = picks[i].let { if (it.key == p.key && it.at == p.at) it.copy(failedAt = null) else it }
        }
    }

    fun none(key: String): Pick? = synchronized(this) { picks.firstOrNull { it.kind == NONE && key in it.keys } }

    fun list(): List<Pick> = synchronized(this) { picks.sortedByDescending { it.at } }

    fun encode(): String = synchronized(this) {
        buildString {
            for (p in picks) {
                val c = p.credit
                val f = listOf(
                    "pick", p.key, p.key2 ?: "", p.name, p.kind, p.source, p.url, p.id, p.sha,
                    c?.author ?: "", c?.license ?: "", c?.page ?: "", c?.licenseUrl ?: "", if (c == null) "" else "1",
                    p.mbid ?: "", p.at.toString(), p.failedAt?.toString() ?: "", p.was,
                )
                append(f.joinToString("\t") { Tsv.escape(it) })
                append('\n')
            }
        }
    }

    fun save() {
        synchronized(this) {
            file?.let { f ->
                Paths.parent(f)?.let { fs.mkdirs(it) }
                syncedWrite(f, encode(), Paths.parent(f) ?: ".", {})
            }
            crops.save()
        }
    }

    private fun load() {
        synchronized(this) {
            val f = file ?: return
            if (!fs.isFile(f)) return
            read = true
            for (l in readLines(f)) {
                if (l.isBlank()) continue
                val p = l.split('\t').map { Tsv.unescape(it) }
                val ok = p[0] == "pick" && p.size == FIELDS && p[15].toLongOrNull() != null && p[4] in KINDS && picks.add(
                    Pick(
                        p[1], p[2].ifEmpty { null }, p[3], p[4], p[5], p[6], p[7], p[8],
                        if (p[13].isEmpty()) null else Credit(p[9], p[10], p[11], p[12]),
                        p[14].ifEmpty { null }, p[15].toLong(), p[16].toLongOrNull(), p[17],
                    ),
                )
                if (!ok) {
                    skipped++
                    log("artpick skipped line of ${l.length}")
                }
            }
        }
    }

    companion object {
        const val IMAGE = "image"
        const val ARTIST = "artist"
        const val NONE = "none"
        const val PREFIX = "pick:"
        private val KINDS = setOf(IMAGE, ARTIST, NONE)
        private const val FIELDS = 18

        fun keys(name: String, mbid: String?, library: Boolean): Pair<String, String?> {
            val byName = "name:${Names.fold(name)}"
            val m = Names.mbid(mbid) ?: return byName to null
            return m to if (library) byName else null
        }
    }
}
