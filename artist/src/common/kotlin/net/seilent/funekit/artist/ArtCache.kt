package net.seilent.funekit.artist

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import net.seilent.funekit.core.Digest
import net.seilent.funekit.core.Host
import net.seilent.funekit.core.Paths
import net.seilent.funekit.core.hex

class ArtCache(private val dir: String) : SynchronizedObject() {
    class Entry(
        val key: String,
        val name: String,
        val mbid: String?,
        val source: String,
        val credit: Credit?,
        val url: String,
        val at: Long,
        val id: String = "",
        val sha: String = "",
        val resolvedBy: String = "",
        val w: Int = 0,
        val h: Int = 0,
        val base: String = "",
        val failed: Long = 0,
        val sized: String = "",
        val bare: Boolean = false,
        val channel: String = "",
    )
    class Miss(val at: Long, val sources: Set<String>, val keyHash: String = "", val cleaned: Boolean = false, val floor: Size? = null, val kept: Map<String, String> = emptyMap()) {
        fun answers(f: Size) = floor == null || (floor.w <= f.w && floor.h <= f.h)
    }
    class Looked(val mbid: String?, val at: Long, val rule: Int = 0)
    class Usage(val photos: Int, val bytes: Long)
    class Full(val crc: Long, val w: Int, val h: Int, val encode: String, val focus: Pair<Int, Int>?, val copy: Boolean)
    private class Listing(val entries: List<Entry>, val folds: List<String>, val byMbid: Map<String, List<Int>>)

    private val names = Paths.join(dir, "names.properties")
    private var nameMap: MutableMap<String, String>? = null
    private val bares = Paths.join(dir, "bare.properties")
    private var bareMap: MutableMap<String, String>? = null
    private var listed: Listing? = null

    fun mbid(name: String): Looked? {
        synchronized(this) {
            val k = Names.fold(name)
            if (k == KANA || k == SONGS) return null
            val v = nameMap()[k]?.split(' ') ?: return null
            val at = v[0].toLongOrNull() ?: return null
            return Looked(Names.mbid(v.getOrNull(1)), at, v.getOrNull(2)?.toIntOrNull() ?: 0)
        }
    }

    fun putMbid(name: String, mbid: String?, at: Long, rule: Int = this.mbid(name)?.rule ?: 0) {
        synchronized(this) {
            val k = Names.fold(name)
            if (k == KANA || k == SONGS) return
            val p = nameMap()
            p[k] = if (rule == 0) "$at ${mbid ?: ""}".trim() else "$at ${mbid ?: "-"} $rule"
            save(names, p)
        }
    }

    internal fun since(now: Long): Long {
        synchronized(this) {
            val p = nameMap()
            p[SONGS]?.toLongOrNull()?.takeIf { it <= now }?.let { return it }
            p[SONGS] = "$now"
            save(names, p)
            return now
        }
    }

    fun bare(name: String): Looked? {
        synchronized(this) {
            val v = bareMap()[Names.fold(name)] ?: return null
            val at = v.substringBefore(' ').toLongOrNull() ?: return null
            return Looked(Names.mbid(v.substringAfter(' ', "")), at)
        }
    }

    fun putBare(name: String, mbid: String?, at: Long) {
        synchronized(this) {
            val p = bareMap()
            p[Names.fold(name)] = "$at ${mbid ?: ""}".trim()
            save(bares, p)
        }
    }

    fun hit(key: String): Entry? = synchronized(this) { entry(key, load(meta(key)))?.takeIf { fs.isFile(src(key)) } }

    private fun entry(key: String, p: Map<String, String>): Entry? {
        if (p["state"] != "hit") return null
        val credit = p["license"]?.let { Credit(p.getOrElse("author") { "" }, it, p.getOrElse("page") { "" }, p.getOrElse("licenseUrl") { "" }) }
        return Entry(
            key, p.getOrElse("name") { "" }, p["mbid"], p.getOrElse("source") { "" }, credit, p.getOrElse("url") { "" },
            p["at"]?.toLongOrNull() ?: 0, p.getOrElse("id") { "" }, p.getOrElse("sha") { "" }, p.getOrElse("resolvedBy") { "" },
            p["w"]?.toIntOrNull() ?: 0, p["h"]?.toIntOrNull() ?: 0, p.getOrElse("base") { "" },
            p["failed"]?.toLongOrNull() ?: 0, p.getOrElse("sized") { "" }, p["bare"] == "1", p.getOrElse("channel") { "" },
        )
    }

    fun sha(e: Entry): String {
        synchronized(this) {
            if (e.sha.isNotEmpty()) return e.sha
            val src = source(e.key) ?: return ""
            val sha = sha256(src)
            val f = meta(e.key)
            val p = load(f)
            if (p["state"] == "hit") {
                p["sha"] = sha
                save(f, p)
            }
            return sha
        }
    }

    fun putFailed(key: String, at: Long, failed: Long) {
        synchronized(this) {
            val f = meta(key)
            val p = load(f)
            if (p["state"] != "hit" || p["at"]?.toLongOrNull() != at) return
            p["failed"] = failed.toString()
            save(f, p)
            listed = null
        }
    }

    fun putSized(key: String, at: Long, sized: String) {
        synchronized(this) {
            val f = meta(key)
            val p = load(f)
            if (p["state"] != "hit" || p["at"]?.toLongOrNull() != at) return
            p["sized"] = sized
            save(f, p)
            listed = null
        }
    }

    fun putSize(key: String, at: Long, s: Size) {
        synchronized(this) {
            val f = meta(key)
            val p = load(f)
            if (p["state"] != "hit" || p["at"]?.toLongOrNull() != at) return
            p["w"] = s.w.toString()
            p["h"] = s.h.toString()
            save(f, p)
            listed = null
        }
    }

    fun drop(key: String) {
        synchronized(this) {
            listed = null
            dropFiles(key)
        }
    }

    fun drop(key: String, at: Long) {
        synchronized(this) {
            if (load(meta(key))["at"]?.toLongOrNull() == at) drop(key)
        }
    }

    fun forgetName(name: String) {
        synchronized(this) {
            val p = nameMap()
            if (p.remove(Names.fold(name)) != null) save(names, p)
        }
    }

    fun miss(key: String): Miss? {
        synchronized(this) {
            val p = load(missFile(key)).takeIf { it["state"] == "miss" } ?: load(meta(key))
            if (p["state"] != "miss") return null
            return Miss(
                p["at"]?.toLongOrNull() ?: 0, p.getOrElse("sources") { "" }.split(',').filter { it.isNotEmpty() }.toSet(), p.getOrElse("keyHash") { "" },
                p["cleaned"] == CLEANED, Size.parse(p["floor"]),
                p.filterKeys { it !in MISS_KEYS },
            )
        }
    }

    fun source(key: String): ByteArray? = synchronized(this) { src(key).takeIf { fs.isFile(it) }?.let { fs.read(it) } }

    fun hasSource(key: String) = synchronized(this) { fs.isFile(src(key)) }

    fun rendered(key: String, w: Int, h: Int): ByteArray? = synchronized(this) { jpg(key, w, h).takeIf { fs.isFile(it) }?.let { fs.read(it) } }

    fun putHit(e: Entry, source: ByteArray) {
        synchronized(this) {
            listed = null
            val old = load(meta(e.key))
            dropFiles(e.key)
            write(src(e.key), source)
            val p = HashMap<String, String>()
            p["state"] = "hit"
            p["key"] = e.key
            p["name"] = e.name
            e.mbid?.let { p["mbid"] = it }
            p["source"] = e.source
            p["url"] = e.url
            p["at"] = e.at.toString()
            p["id"] = e.id
            p["sha"] = e.sha.ifEmpty { sha256(source) }
            p[RENDERS] = ""
            if (e.resolvedBy.isNotEmpty()) p["resolvedBy"] = e.resolvedBy
            if (e.w > 0 && e.h > 0) {
                p["w"] = e.w.toString()
                p["h"] = e.h.toString()
            }
            if (e.base.isNotEmpty()) p["base"] = e.base
            if (e.bare) p["bare"] = "1"
            if (e.channel.isNotEmpty()) p["channel"] = e.channel
            if (old["refusedSha"] == p["sha"]) {
                p["refusedSha"] = old.getValue("refusedSha")
                old["refusals"]?.let { p["refusals"] = it }
            }
            e.credit?.let {
                p["author"] = it.author
                p["license"] = it.license
                p["page"] = it.page
                p["licenseUrl"] = it.licenseUrl
            }
            save(meta(e.key), p)
        }
    }

    fun replaceHit(at: Long, e: Entry, source: ByteArray): Boolean {
        synchronized(this) {
            val p = load(meta(e.key))
            if (p["state"] != "hit" || p["at"]?.toLongOrNull() != at) return false
            putHit(e, source)
            return true
        }
    }

    fun putRendered(key: String, w: Int, h: Int, jpeg: ByteArray) {
        synchronized(this) {
            val m = meta(key)
            val p = load(m)
            if (p["state"] != "hit") return
            val r = renders(key, p)
            r["${w}x$h"] = crc(jpeg)
            p[RENDERS] = field(r)
            save(m, p)
            write(jpg(key, w, h), jpeg)
        }
    }

    fun full(key: String): Full? {
        synchronized(this) {
            val p = load(meta(key))
            if (p["state"] != "hit") return null
            val crc = p["pushCrc"]?.toLongOrNull() ?: return null
            val w = p["pushW"]?.toIntOrNull() ?: return null
            val h = p["pushH"]?.toIntOrNull() ?: return null
            val copy = p["pushCopy"] == "1"
            if (!copy && !fs.isFile(encoded(key))) return null
            val focus = p["focus"]?.takeIf { it != NO_FOCUS }?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }?.let { it[0] to it[1] }
            return Full(crc, w, h, p.getOrElse("pushEnc") { "" }, focus, copy)
        }
    }

    fun fullBytes(key: String): ByteArray? {
        synchronized(this) {
            val f = full(key) ?: return null
            return if (f.copy) source(key) else fs.read(encoded(key))
        }
    }

    fun putFull(key: String, f: Full, bytes: ByteArray?) {
        synchronized(this) {
            val m = meta(key)
            val p = load(m)
            if (p["state"] != "hit") return
            if (bytes != null) write(encoded(key), bytes) else fs.delete(encoded(key))
            p["pushCrc"] = f.crc.toString()
            p["pushW"] = f.w.toString()
            p["pushH"] = f.h.toString()
            p["pushEnc"] = f.encode
            p["pushCopy"] = if (f.copy) "1" else "0"
            p["focus"] = f.focus?.let { "${it.first},${it.second}" } ?: NO_FOCUS
            save(m, p)
        }
    }

    fun putCropCrc(key: String, crc: Long) {
        synchronized(this) {
            val m = meta(key)
            val p = load(m)
            if (p["state"] != "hit") return
            val was = p.getOrElse("cropCrcs") { "" }.split(',').mapNotNull { it.toLongOrNull() }
            if (crc in was) return
            p["cropCrcs"] = (was + crc).takeLast(CROP_CRCS).joinToString(",")
            save(m, p)
        }
    }

    fun refusals(key: String, sha: String): Int {
        synchronized(this) {
            val p = load(meta(key))
            return if (p["refusedSha"] == sha) p["refusals"]?.toIntOrNull() ?: 0 else 0
        }
    }

    fun refused(key: String, sha: String): Int {
        synchronized(this) {
            val m = meta(key)
            val p = load(m)
            if (p["state"] != "hit") return 0
            val n = (if (p["refusedSha"] == sha) p["refusals"]?.toIntOrNull() ?: 0 else 0) + 1
            p["refusedSha"] = sha
            p["refusals"] = n.toString()
            save(m, p)
            return n
        }
    }

    fun putMiss(key: String, at: Long, sources: Set<String>, floor: Size, keyHash: String = "", kept: Map<String, String>? = null) {
        synchronized(this) {
            listed = null
            val keep = kept ?: miss(key)?.kept.orEmpty()
            val m = meta(key)
            if (load(m)["state"] == "miss") fs.delete(m)
            val p = HashMap<String, String>()
            p["state"] = "miss"
            p["key"] = key
            p["at"] = at.toString()
            p["sources"] = sources.sorted().joinToString(",")
            if (keyHash.isNotEmpty()) p["keyHash"] = keyHash
            p["cleaned"] = CLEANED
            keep.forEach { (k, v) -> if (k !in MISS_KEYS) p[k] = v }
            p["floor"] = floor.toString()
            save(missFile(key), p)
        }
    }

    fun entries(): List<Entry> = synchronized(this) { listing().entries }

    internal fun named(fold: String, mbid: String?): List<Entry> {
        synchronized(this) {
            val l = listing()
            var lo = 0
            var hi = l.folds.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (l.folds[mid] < fold) lo = mid + 1 else hi = mid
            }
            var end = lo
            while (end < l.folds.size && l.folds[end] == fold) end++
            val at = (lo until end) + mbid?.let { l.byMbid[it] }.orEmpty()
            return at.distinct().sorted().map { l.entries[it] }
        }
    }

    private fun listing(): Listing = listed ?: list { it.endsWith(".meta") }
        .mapNotNull { f -> load(f)["key"]?.let { hit(it) } }
        .map { it to Names.fold(it.name) }
        .sortedBy { it.second }
        .let { s ->
            val byMbid = HashMap<String, MutableList<Int>>()
            s.forEachIndexed { i, (e, _) -> e.mbid?.let { byMbid.getOrPut(it) { ArrayList() } += i } }
            Listing(s.map { it.first }, s.map { it.second }, byMbid)
        }
        .also { listed = it }

    fun clearSource(source: String, seen: (Entry, Set<Long>) -> Unit = { _, _ -> }): List<Entry> {
        synchronized(this) {
            listed = null
            for (f in files(".miss") + files(".meta")) {
                val p = load(f)
                if (p["state"] != "miss") continue
                val was = p.getOrElse("sources") { "" }.split(',').filter { it.isNotEmpty() }
                if (source !in was) continue
                p["sources"] = (was - source).sorted().joinToString(",")
                save(f, p)
            }
            val gone = ArrayList<Entry>()
            val away = ArrayList<String>()
            for (key in hits { it["source"] == source }) {
                entry(key, load(meta(key)))?.let {
                    seen(it, held(key, load(meta(key))))
                    gone += it
                }
                away += keyed(key)
            }
            remove(away)
            return gone
        }
    }

    fun clearAll(seen: (Entry, Set<Long>) -> Unit = { _, _ -> }): List<Entry> {
        synchronized(this) {
            val gone = hits { true }.mapNotNull { entry(it, load(meta(it))) }
            for (e in gone) seen(e, held(e.key, load(meta(e.key))))
            val keep = picked()
            nameMap = null
            bareMap = null
            listed = null
            remove(list { it.substringBefore('.') !in keep })
            return gone
        }
    }

    fun usage(): Map<String?, Usage> {
        synchronized(this) {
            val sources = HashMap<String, String>()
            val keep = picked()
            for (f in files(".meta")) {
                val p = load(f)
                val key = p["key"] ?: continue
                if (p["state"] == "hit" && !key.startsWith(ArtPicks.PREFIX) && fs.isFile(src(key))) sources[Paths.name(f).substringBefore('.')] = p.getOrElse("source") { "" }
            }
            val photos = HashMap<String?, Int>()
            for (s in sources.values) {
                photos[s] = (photos[s] ?: 0) + 1
                photos[null] = (photos[null] ?: 0) + 1
            }
            val bytes = HashMap<String?, Long>()
            for (f in list()) {
                val h = Paths.name(f).substringBefore('.')
                if (h in keep) continue
                bytes[null] = (bytes[null] ?: 0) + fs.length(f)
                sources[h]?.let { bytes[it] = (bytes[it] ?: 0) + fs.length(f) }
            }
            return (photos.keys + bytes.keys).associateWith { Usage(photos[it] ?: 0, bytes[it] ?: 0) }
        }
    }

    fun clear() {
        synchronized(this) {
            nameMap = null
            bareMap = null
            listed = null
            remove(list())
        }
    }

    private fun nameMap() = nameMap ?: load(names).also { p ->
        nameMap = p
        if (p[KANA] == null) {
            p.keys.filter { Names.mbid(p.getValue(it).substringAfter(' ', "")) == null }.forEach { p.remove(it) }
            p[KANA] = "1"
            save(names, p)
        }
    }

    private fun bareMap() = bareMap ?: load(bares).also { bareMap = it }

    private fun files(ext: String) = list { it.endsWith(ext) }

    private fun list(take: (String) -> Boolean = { true }) = fs.list(dir).filter(take).map { Paths.join(dir, it) }

    private fun hits(take: (Map<String, String>) -> Boolean): List<String> = files(".meta").mapNotNull { f ->
        val p = load(f)
        p["key"]?.takeIf { p["state"] == "hit" && !it.startsWith(ArtPicks.PREFIX) && take(p) }
    }

    private fun picked(): Set<String> = files(".meta").filter { load(it)["key"]?.startsWith(ArtPicks.PREFIX) == true }.mapTo(HashSet()) { Paths.name(it).substringBefore('.') }

    fun crcs(key: String): Set<Long> {
        synchronized(this) {
            val m = meta(key)
            val p = load(m)
            if (p["state"] != "hit") return emptySet()
            if (p[RENDERS] == null) {
                p[RENDERS] = field(renders(key, p))
                save(m, p)
            }
            return held(key, p)
        }
    }

    private fun held(key: String, p: Map<String, String>): Set<Long> {
        val out = renders(key, p).values.toHashSet()
        p["pushCrc"]?.toLongOrNull()?.let { out += it }
        p.getOrElse("cropCrcs") { "" }.split(',').mapNotNullTo(out) { it.toLongOrNull() }
        return out
    }

    private fun renders(key: String, p: Map<String, String>): MutableMap<String, Long> {
        val out = HashMap<String, Long>()
        val f = p[RENDERS]
        if (f != null) {
            for (item in f.split(',')) {
                val crc = item.substringAfter(':', "").toLongOrNull() ?: continue
                out[item.substringBefore(':')] = crc
            }
            return out
        }
        val h = hash(key)
        list { x -> x.startsWith("$h.") && x.endsWith(".jpg") && x != "$h.full.jpg" }.forEach {
            out[Paths.name(it).removePrefix("$h.").removeSuffix(".jpg")] = crc(fs.read(it))
        }
        return out
    }

    private fun field(r: Map<String, Long>) = r.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value}" }

    private fun dropFiles(key: String) {
        remove(keyed(key))
    }

    private fun keyed(key: String): List<String> {
        val h = hash(key)
        return list { it.startsWith("$h.") }
    }

    private fun remove(files: List<String>) {
        val order = files.sortedBy {
            when {
                it.endsWith(".src") -> 1
                it.endsWith(".meta") -> 2
                else -> 0
            }
        }
        for (f in order) if (!fs.delete(f) && exists(f)) throw StoreException("delete ${Paths.name(f)}")
    }

    private fun meta(key: String) = Paths.join(dir, "${hash(key)}.meta")
    private fun missFile(key: String) = Paths.join(dir, "${hash(key)}.miss")
    private fun src(key: String) = Paths.join(dir, "${hash(key)}.src")
    private fun jpg(key: String, w: Int, h: Int) = Paths.join(dir, "${hash(key)}.${w}x$h.jpg")
    private fun encoded(key: String) = Paths.join(dir, "${hash(key)}.full.jpg")

    fun keyHash(key: String) = if (key.isEmpty()) "" else hash("key:$key")

    private fun hash(key: String) = Host.sys.digest(Digest.SHA1, key.encodeToByteArray()).hex().take(20)

    private fun crc(b: ByteArray) = Host.sys.crc32(b, 0, b.size)

    private fun load(f: String): MutableMap<String, String> {
        if (!fs.isFile(f)) return HashMap()
        return try {
            Host.sys.loadProps(readText(f)).toMutableMap()
        } catch (e: IllegalArgumentException) {
            HashMap()
        }
    }

    private fun save(f: String, p: Map<String, String>) {
        fs.mkdirs(dir)
        syncedWrite(f, Host.sys.storeProps(p).encodeToByteArray(), dir, {})
    }

    private fun write(f: String, b: ByteArray) {
        fs.mkdirs(dir)
        syncedWrite(f, b, dir, {})
    }

    companion object {
        private const val KANA = ".kana"
        private const val SONGS = ".songs"
        private const val CLEANED = "3"
        private val MISS_KEYS = setOf("state", "key", "at", "sources", "keyHash", "cleaned", "floor")
        private const val NO_FOCUS = "none"
        private const val CROP_CRCS = 8
        private const val RENDERS = "renders"

        fun sha256(b: ByteArray): String = Host.sys.digest(Digest.SHA256, b).hex()
    }
}
