package net.seilent.funekit.artist

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import net.seilent.funekit.core.Host
import net.seilent.funekit.core.Paths
import net.seilent.funekit.core.Tsv

class ArtBlocks(
    private val file: String? = null,
    private val clock: () -> Long = { Host.sys.nowMs() },
    val ledger: PushLedger? = null,
    private val log: (String) -> Unit = {},
) : SynchronizedObject() {
    sealed interface Record {
        val key: String
        val mbid: String?
        val name: String
        val at: Long
    }

    data class Block(
        override val key: String,
        override val mbid: String?,
        val source: String,
        val id: String,
        val sha: String,
        override val name: String,
        override val at: Long,
        val applied: Set<String> = emptySet(),
        val crc: Long? = null,
        val crcs: Set<Long> = setOfNotNull(crc),
    ) : Record

    data class Reject(
        override val key: String,
        override val mbid: String?,
        val resolvedBy: String,
        override val name: String,
        override val at: Long,
        val applied: Set<String> = emptySet(),
        val crc: Long? = null,
        val channel: String = "",
        val crcs: Set<Long> = setOfNotNull(crc),
    ) : Record

    data class Drop(
        override val key: String,
        override val mbid: String?,
        override val name: String,
        override val at: Long,
        val applied: Set<String> = emptySet(),
        val cleared: Boolean = false,
        val crcs: Set<Long> = emptySet(),
    ) : Record

    private val blocks = ArrayList<Block>()
    private val rejects = ArrayList<Reject>()
    private val drops = ArrayList<Drop>()
    private val kept = ArrayList<String>()
    private val sent = LinkedHashMap<String, List<String>>()

    init {
        load()
    }

    fun add(r: Record) {
        synchronized(this) {
            when (r) {
                is Block -> blocks += r
                is Reject -> rejects += r
                is Drop -> {
                    drop(r.key, r.mbid, r.name, r.at)
                    return
                }
            }
            ledger?.blocked(r)
        }
    }

    fun drop(key: String, mbid: String?, name: String, at: Long): Boolean {
        synchronized(this) {
            ledger?.dropped(key)
            if (drops.any { it.key == key }) return false
            drops += Drop(key, Names.mbid(mbid), name, at)
            return true
        }
    }

    fun cleared(key: String, mbid: String?, name: String, at: Long, crcs: Set<Long> = emptySet()) {
        synchronized(this) {
            if (drops.any { it.key == key && !it.cleared }) return
            ledger?.dropped(key)
            drops.removeAll { it.key == key }
            drops += Drop(key, Names.mbid(mbid), name, at, cleared = true, crcs = crcs)
        }
    }

    fun drops(): List<Drop> = synchronized(this) { drops.toList() }

    fun remove(r: Record) {
        synchronized(this) {
            when (r) {
                is Block -> blocks.removeAll { it.key == r.key && it.source == r.source && it.id == r.id && it.at == r.at }
                is Reject -> rejects.removeAll { it.resolvedBy == r.resolvedBy && it.mbid == r.mbid && it.at == r.at }
                is Drop -> {
                    drops.removeAll { it.key == r.key }
                    return
                }
            }
            ledger?.unblocked(r)
        }
    }

    fun blocked(key: String, source: String, id: String, sha: String = "", name: String = "", moved: Boolean = false): Boolean {
        synchronized(this) {
            val byName = Names.fold(name).takeIf { it.isNotEmpty() }?.let { "name:$it" }
            return blocks.any { (it.key == key || it.key == byName || (moved && "name:${Names.fold(it.name)}" == byName)) && ((it.source == source && it.id == id && id.isNotEmpty()) || (sha.isNotEmpty() && it.sha == sha)) }
        }
    }

    internal fun went(key: String, old: String): List<String> =
        synchronized(this) { (sent[key] ?: sent[old]).orEmpty() }

    internal fun goes(key: String, old: String, was: List<String>, more: List<String>): Boolean {
        synchronized(this) {
            if (went(key, old) != was) return false
            if (more.isEmpty()) return true
            if (file == null) throw StoreException("no file for song titles")
            sent[key] = was + more
            try {
                save()
            } catch (e: StoreException) {
                sent[key] = was
                throw e
            }
            return true
        }
    }

    fun rejected(name: String): Set<String> {
        synchronized(this) {
            val f = Names.fold(name)
            return rejects.filter { Names.fold(it.resolvedBy) == f && it.channel.isEmpty() }.mapNotNullTo(HashSet()) { it.mbid }
        }
    }

    fun rejectedChannels(name: String): Set<String> {
        synchronized(this) {
            val f = Names.fold(name)
            return rejects.filter { Names.fold(it.resolvedBy) == f && it.channel.isNotEmpty() }.mapTo(HashSet()) { it.channel }
        }
    }

    fun records(): List<Record> = synchronized(this) { (blocks + rejects).sortedByDescending { it.at } }

    fun pending(device: String): List<Record> = synchronized(this) {
        (records() + drops).filter {
            device !in when (it) {
                is Block -> it.applied
                is Reject -> it.applied
                is Drop -> it.applied
            }
        }
    }

    fun covering(wrongArtist: Boolean, name: String, keys: Set<String>, mbid: String?, crc: Long, device: String?): Record? {
        synchronized(this) {
            val f = Names.fold(name)
            val m = Names.mbid(mbid)
            return records().firstOrNull { r ->
                val (cs, applied) = when (r) {
                    is Block -> r.crcs + setOfNotNull(r.crc) to r.applied
                    is Reject -> r.crcs + setOfNotNull(r.crc) to r.applied
                    is Drop -> emptySet<Long>() to r.applied
                }
                (r is Reject) == wrongArtist && (r.key in keys || Names.fold(r.name) == f || (m != null && r.mbid == m)) &&
                    (crc in cs || (cs.isEmpty() && device != null && device !in applied))
            }
        }
    }

    fun applied(r: Record, device: String) {
        synchronized(this) {
            when (r) {
                is Block -> {
                    for (i in blocks.indices) blocks[i] = blocks[i].let { if (it == r || (it.key == r.key && it.at == r.at && it.id == r.id)) it.copy(applied = it.applied + device) else it }
                }
                is Reject -> {
                    for (i in rejects.indices) rejects[i] = rejects[i].let { if (it == r || (it.resolvedBy == r.resolvedBy && it.at == r.at)) it.copy(applied = it.applied + device) else it }
                }
                is Drop -> {
                    for (i in drops.indices) drops[i] = drops[i].let { if (it.key == r.key) it.copy(applied = it.applied + device) else it }
                }
            }
        }
    }

    fun encode(): String = synchronized(this) {
        buildString {
            for (b in blocks) {
                line("block", b.key, b.mbid ?: "", b.source, b.id, b.sha, b.name, b.at.toString(), b.applied.joinToString(","), *listOfNotNull(b.crc?.toString()).toTypedArray())
                if (b.crcs != setOfNotNull(b.crc)) line(CRCS, b.crcs.sorted().joinToString(","))
            }
            for (d in drops) line("drop", d.key, d.mbid ?: "", d.name, d.at.toString(), d.applied.joinToString(","), *(if (!d.cleared) emptyList() else if (d.crcs.isEmpty()) listOf(CLEARED) else listOf(CLEARED, d.crcs.sorted().joinToString(","))).toTypedArray())
            for (r in rejects) {
                line("reject", r.key, r.mbid ?: "", r.resolvedBy, r.name, r.at.toString(), r.applied.joinToString(","), *(if (r.channel.isEmpty()) listOfNotNull(r.crc?.toString()) else listOf(r.crc?.toString() ?: "", r.channel)).toTypedArray())
                if (r.crcs != setOfNotNull(r.crc)) line(CRCS, r.crcs.sorted().joinToString(","))
            }
            for ((k, m) in sent) if (m.isNotEmpty()) line(TITLE, k, m.joinToString(","))
            val l = ledger
            if (l == null) {
                kept.forEach { append(it).append('\n') }
            } else {
                l.lines().forEach { line(*it.toTypedArray()) }
            }
        }
    }

    fun save() {
        synchronized(this) {
            val f = file ?: return
            val text = encode()
            Paths.parent(f)?.let { fs.mkdirs(it) }
            syncedWrite(f, text, Paths.parent(f) ?: ".", {})
        }
    }

    private fun load() {
        synchronized(this) {
            ledger?.clear()
            val f = file ?: return
            if (!fs.isFile(f)) return
            var prev: Record? = null
            for (l in readLines(f)) {
                if (l.isBlank()) continue
                val p = l.split('\t').map { Tsv.unescape(it) }
                val ok = when (p[0]) {
                    "block" -> (p.size == 9 || p.size == 10) && p[7].toLongOrNull() != null && blocks.add(Block(p[1], p[2].ifEmpty { null }, p[3], p[4], p[5], p[6], p[7].toLong(), set(p[8]), p.getOrNull(9)?.toLongOrNull()))
                    "reject" -> p.size in 7..9 && p[5].toLongOrNull() != null && rejects.add(Reject(p[1], p[2].ifEmpty { null }, p[3], p[4], p[5].toLong(), set(p[6]), p.getOrNull(7)?.toLongOrNull(), p.getOrNull(8) ?: ""))
                    CRCS -> p.size == 2 && prev != null && crcs(prev, p[1])
                    "drop" -> (p.size == 6 || (p.size in 7..8 && p[6] == CLEARED)) && p[4].toLongOrNull() != null &&
                        ((p.size >= 7 && clock() - p[4].toLong() >= CLEAR_KEEP_MS) ||
                            (drops.none { it.key == p[1] } && drops.add(Drop(p[1], p[2].ifEmpty { null }, p[3], p[4].toLong(), set(p[5]), p.size >= 7, set(p.getOrNull(7) ?: "").mapNotNullTo(HashSet()) { it.toLongOrNull() }))))
                    TITLE -> p.size == 3 && p[1] !in sent && sent.put(p[1], set(p[2]).take(Namesake.TITLES)) == null
                    in PushLedger.KINDS -> ledger?.load(p) ?: kept.add(l)
                    else -> false
                }
                if (!ok) log("artblock skipped line of ${l.length}")
                prev = if (ok && p[0] == "block") blocks.last() else if (ok && p[0] == "reject") rejects.last() else null
            }
        }
    }

    private fun crcs(r: Record, s: String): Boolean {
        val c: Set<Long> = if (s.isEmpty()) emptySet() else s.split(',').mapTo(HashSet()) { it.toLongOrNull() ?: return false }
        if (r is Block) blocks[blocks.lastIndex] = r.copy(crcs = c) else if (r is Reject) rejects[rejects.lastIndex] = r.copy(crcs = c)
        return true
    }

    private fun StringBuilder.line(vararg f: String) {
        append(f.joinToString("\t") { Tsv.escape(it) })
        append('\n')
    }

    private fun set(s: String) = s.split(',').filter { it.isNotEmpty() }.toSet()

    internal companion object {
        const val CLEAR_KEEP_MS = 90L * 24 * 60 * 60 * 1000
        private const val CLEARED = "clear"
        private const val CRCS = "crcs"
        private const val TITLE = "title"
    }
}
