package net.seilent.funekit.artist

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.io.IOException
import net.seilent.funekit.core.Host
import kotlin.concurrent.Volatile
import kotlin.math.abs

class Art(val jpeg: ByteArray, val w: Int, val h: Int, val name: String, val mbid: String?, val source: String, val credit: Credit?, val wrongArtist: Boolean = false, val key: String? = null)

class Resting internal constructor(internal val server: String? = null, internal val stop: Boolean = false) :
    IOException("resting")

class ArtistArt(
    private val http: Http,
    val codec: Codec,
    val cache: ArtCache,
    private val sources: () -> Sources,
    agent: Agent,
    private val clock: () -> Long = { Host.sys.nowMs() },
    private val time: Clock = Clock.SYSTEM,
    private val online: () -> Boolean = { true },
    val blocks: ArtBlocks = ArtBlocks(),
    val picks: ArtPicks = ArtPicks(),
    private val placeholders: Set<String> = Deezer.PLACEHOLDERS,
    val gallery: GalleryStore? = null,
    private val log: (String) -> Unit = {},
    private val browseLog: (String) -> Unit = {},
    private val targets: () -> Targets = { Targets.NONE },
    private val extensions: List<ArtExtension> = emptyList(),
    private val songs: Songs? = null,
) : SynchronizedObject() {
    private val hosts = Hosts(time, extensions.flatMap { it.limits })
    private val api = Api(http, agent.artUserAgent, hosts).also {
        it.before = ::before
        it.after = ::after
    }

    private val mb = MusicBrainz(api, log = log)
    private val wikimedia = Wikimedia(api)
    private val audioDb = TheAudioDb(api)
    private val fanartTv = FanartTv(api, { sources().fanartTvKey.trim() })
    private val discogs = Discogs(api)
    private val deezer = Deezer(api, placeholders, log = log)
    private var scanned = false

    class Mark(val sources: String, val until: Long, val pending: Boolean = false)

    class Again(val gone: ArtCache.Entry? = null, val crcs: Set<Long> = emptySet())

    private class Aged(val e: ArtCache.Entry, val by: String, val at: Long, val old: Boolean)

    private class Rest(val server: String, val all: Boolean, val step: Int?, val until: Long, val spell: Spell? = null)

    private class At(val mono: Long, val wall: Long)

    private data class Spell(val count: Int, val first: At, val last: At, val ms: Long)

    @Volatile private var missDue = Long.MAX_VALUE
    @Volatile private var pending = false
    private val pruneSafe = picks.skipped == 0 && (picks.read || gallery?.any() != true)
    private val missingLogged = HashSet<String>()
    private val missingLock = SynchronizedObject()
    private val rests = HashMap<String, Rest>()
    private val spells = HashMap<String, Spell>()
    private val restLock = SynchronizedObject()
    private var woken = 0
    val browseWorkers = BROWSE_WORKERS + extensions.sumOf { it.sections.size }

    private inner class OpHost(override val run: HttpRun?) : ArtExtension.Host {
        override val api get() = this@ArtistArt.api
        override val mb get() = this@ArtistArt.mb
        override val codec get() = this@ArtistArt.codec

        override fun image(source: String, url: String, id: String, credit: Credit?, title: String, label: String) = this@ArtistArt.image(source, url, id, credit, title, run, label)
    }

    private class Found(val c: Candidate, val url: String, val src: ByteArray, val size: Size, val jpeg: ByteArray, val mbid: String?, val by: String, val base: String, val bare: Boolean = false, val tag: String = "")

    private inner class Asks(private val artist: String, songs: Songs) {
        private val read by lazy { songs.of(artist) ?: throw IOException("songs not read") }

        var unread = false
            private set

        fun load(): Boolean = try {
            read.let { true }
        } catch (e: IOException) {
            false
        }

        fun titles(name: String): List<String> {
            val key = "name:${Names.fold(name)}"
            val old = Namesake.name(name)
            while (true) {
                val went = blocks.went(key, old)
                val (again, more) = try {
                    Namesake.pick(artist, read, went) { Namesake.mark(old, it) }
                } catch (e: IOException) {
                    unread = true
                    throw e
                }
                if (!blocks.goes(key, old, went, more.map { Namesake.mark(old, it) })) continue
                if (more.isNotEmpty()) log("art namesake titles ${again.size} again ${more.size} new")
                return again + more
            }
        }
    }

    private class Pass(val steps: List<ArtExtension>, val kept: MutableMap<String, String>, val host: ArtExtension.Host, val asks: Asks?) {
        @Volatile var skipped = false
    }

    private class Hit(val c: Candidate, val url: String, val src: ByteArray, val size: Size, val jpeg: ByteArray, val base: String = "")

    @Throws(IOException::class)
    fun get(name: String, mbid: String?, w: Int, h: Int, search: Boolean = true, run: HttpRun?): Art? {
        val p = picks.of(mbid, name)
        when (p?.kind) {
            ArtPicks.IMAGE -> return picked(p, name, mbid, w, h, run)
            ArtPicks.NONE -> return null
        }
        val on = active()
        if (on.isEmpty()) return null
        val now = clock()
        val tag = tag(p, mbid)
        val asks = asks(name, tag)
        val keyHash = keyHash(on)
        val k = "${tag ?: Names.fold(name)} ${on.sorted()} $keyHash"
        val woke = synchronized(restLock) { woken }
        fun <T> noted(asked: Boolean, ask: () -> T): T = try {
            ask()
        } catch (e: IOException) {
            if (run?.cancelled != true && asks?.unread != true && (asked || e !is Resting)) rest(k, e, woke)
            throw e
        }
        var fail: IOException? = null
        val id = tag ?: try {
            noted(false) { identify(name, now, asks, run, k) }
        } catch (e: IOException) {
            if (!stands(name, on) || e is StoreException || run?.cancelled == true) throw e
            fail = e
            null
        }
        val key = id ?: "name:${Names.fold(name)}"
        val hit = cache.hit(key)
        if (hit != null && hit.source !in on && !blocked(hit)) return null
        val kept = if (hit != null && blocked(hit)) {
            cache.drop(key)
            false
        } else if (hit != null) {
            val wrong = tag == null && wrongArtistOffered(hit, name)
            render(hit, w, h)?.let { return Art(it, w, h, hit.name, hit.mbid, hit.source, hit.credit, wrong, key) }
            if (fail == null && now - hit.failed < TTL_MS) {
                due(hit.failed)
                return null
            }
            true
        } else {
            false
        }
        if (fail != null) throw fail
        val m = cache.miss(key)
        val steps = if (tag == null && id == null && !kept) extensions.filter { it.source in on && it.due(m?.kept.orEmpty(), now) } else emptyList()
        if (steps.isNotEmpty() && !search) pending = true
        val floor = Backdrop.floor(w, h)
        if (m != null && now - m.at < TTL_MS && m.sources.containsAll(on) && m.keyHash == keyHash && m.cleaned && m.answers(floor) && !(steps.isNotEmpty() && search)) {
            due(m.at)
            return null
        }
        if (!online()) throw IOException("offline")
        rested(k)
        val pass = Pass(if (search) steps else emptyList(), HashMap(m?.kept.orEmpty()), OpHost(run), asks)
        val found = noted(true) { find(name, tag, id, key, w, h, on, now, pass) }
        synchronized(restLock) { rests.remove(k) }
        if (found == null) {
            due(now)
            if (!kept) {
                cache.putMiss(key, now, on, floor, keyHash, pass.kept)
                if (pass.skipped && blocks.drop(key, id, name.trim(), now)) blocks.save()
            } else if (hit != null) {
                cache.putFailed(key, hit.at, now)
            }
            return null
        }
        return keep(name, tag, key, found, w, h, now)
    }

    @Throws(IOException::class)
    fun refresh(name: String, mbid: String?, w: Int, h: Int, search: Boolean = true, run: HttpRun?): Art? {
        val p = picks.of(mbid, name)
        if (p != null && p.kind != ArtPicks.ARTIST) return get(name, mbid, w, h, search, run)
        val on = active()
        if (on.isEmpty()) return null
        val now = clock()
        val tag = tag(p, mbid)
        val asks = asks(name, tag)
        val id = tag ?: identify(name, now, asks, run)
        val key = id ?: "name:${Names.fold(name)}"
        if (cache.hit(key)?.let { it.source !in on && !blocked(it) } == true) return null
        var trouble: IOException? = null
        val found = try {
            if (online()) find(name, tag, id, key, w, h, on, now, Pass(emptyList(), HashMap(), OpHost(run), asks)) else null
        } catch (e: StoreException) {
            throw e
        } catch (e: IOException) {
            trouble = e
            null
        }
        if (found != null) return keep(name, tag, key, found, w, h, now)
        return try {
            get(name, mbid, w, h, search, run)
        } catch (e: Resting) {
            throw trouble ?: e
        }
    }

    private fun asks(name: String, tag: String?): Asks? = if (tag == null) songs?.let { Asks(name, it) } else null

    private fun identify(name: String, now: Long, asks: Asks?, run: HttpRun?, k: String? = null): String? =
        if (extensions.any { !it.identify(name) }) null else resolve(name, now, asks, run, k)

    private fun server(e: IOException): String? = when (e) {
        is HttpBusy -> e.key ?: e.server
        is Resting -> e.server
        is HttpDenied -> e.server
        is HttpTimeout -> e.server
        else -> null
    }

    private fun busy(e: IOException): Boolean = e is Resting || (e is HttpBusy && e.key != null)

    private fun rest(k: String, e: IOException, woke: Int) {
        val s = server(e) ?: return
        val all = busy(e)
        val now = time.now()
        val until = synchronized(restLock) {
            if (woke != woken) return
            rests.values.removeAll { it.until + STEPS.last() < now }
            val old = rests[k]?.takeIf { it.server == s && it.all == all }
            val was = old?.step
            val end = maxOf(now, old?.until ?: now)
            if (e is Resting) {
                rests[k] = Rest(s, all, was, end, spells[s])
                return
            }
            val last = if (all) 1 else STEPS.lastIndex
            val step = if (was == null) 0 else if (end > now) was else minOf(was + 1, last)
            val ms = maxOf(STEPS[step], minOf((e as? HttpBusy)?.ms ?: 0L, if (all) HOUR_MS else DAY_MS))
            maxOf(now + ms, end).also { rests[k] = Rest(s, all, step, it) }
        }
        log("art rest $s ${(until - now) / 60_000} min")
    }

    private fun rested(k: String) {
        val held = synchronized(restLock) {
            rests[k]?.let { r -> r.until > time.now() || r.spell?.let { runs(it) } == true } == true
        }
        if (held) throw Resting()
    }

    private fun passed(at: At, ms: Long): Boolean = time.now() - at.mono >= ms || clock() - at.wall >= ms

    private fun runs(s: Spell): Boolean = s.count > 1 && !passed(s.last, s.ms)

    private fun before(key: String, hand: Boolean): Int {
        synchronized(restLock) {
            val s = spells[key]
            if (!hand && s != null && runs(s)) throw Resting(key, !passed(s.first, STOP_MS))
            return woken
        }
    }

    private fun after(key: String, woke: Int, ms: Long?) {
        val end = synchronized(restLock) {
            if (woke != woken) return
            val s = spells[key]
            if (ms == null) {
                spells.remove(key)
                rests.values.removeAll { it.all && it.server == key }
                if (s == null || s.count < 2) return
                "over"
            } else {
                if (s != null && runs(s)) return
                val at = At(time.now(), clock())
                val old = s?.takeIf { !passed(it.last, it.ms + HOUR_MS) }
                val count = (old?.count ?: 0) + 1
                val rest = if (count < 2) 0L else maxOf(ALL[minOf(count - 2, ALL.lastIndex)], minOf(ms, HOUR_MS))
                spells[key] = Spell(count, old?.first ?: at, at, rest)
                if (count < 2) return
                "${rest / 60_000} min"
            }
        }
        log("art rest all $key $end")
    }

    private fun wake() {
        synchronized(restLock) {
            rests.clear()
            for (e in spells.entries) if (runs(e.value)) e.setValue(e.value.copy(count = e.value.count - 1, ms = 0))
            woken++
        }
    }

    private fun extension(source: String): ArtExtension? = extensions.firstOrNull { it.source == source }

    private fun active(s: Sources = sources()): Set<String> = s.enabled.filterTo(LinkedHashSet()) { it in Sources.ORDER || extension(it) != null }

    fun render(e: ArtCache.Entry, w: Int, h: Int): ByteArray? {
        cache.rendered(e.key, w, h)?.let { return it }
        val point = if (picked(e)) picks.byCache(e.key)?.let { picks.point(it) } else null
        val jpeg = cache.source(e.key)?.let { Backdrop.render(codec, it, w, h, upscale = true, point = point) } ?: return null
        cache.putRendered(e.key, w, h, jpeg)
        return jpeg
    }

    fun size(e: ArtCache.Entry): Size? {
        if (e.w > 0 && e.h > 0) return Size(e.w, e.h)
        val s = cache.source(e.key)?.let { codec.bounds(it) } ?: return null
        cache.putSize(e.key, e.at, s)
        return s
    }

    private fun tag(p: ArtPicks.Pick?, mbid: String?): String? = p?.takeIf { it.kind == ArtPicks.ARTIST }?.mbid ?: Names.mbid(mbid)

    private fun picked(p: ArtPicks.Pick, name: String, mbid: String?, w: Int, h: Int, run: HttpRun?): Art? {
        val key = p.cacheKey
        val tag = Names.mbid(mbid)
        val e = cache.hit(key)
        if (e != null) render(e, w, h)?.let { return Art(it, w, h, name.trim(), tag, e.source, e.credit, key = key) }
        if (p.source == Sources.GALLERY) return gallery(p, name, tag, w, h)
        val now = clock()
        p.failedAt?.let { at ->
            if (now - at < TTL_MS) {
                due(at)
                return null
            }
        }
        if (!online()) throw IOException("offline")
        val src = api.get(p.url, run)?.body
        val jpeg = src?.takeIf { check(it) == null }?.let { Backdrop.render(codec, it, w, h, upscale = true, point = picks.point(p)) }
        if (src == null || jpeg == null) {
            picks.failed(p, now)
            due(now)
            picks.save()
            return null
        }
        picks.ifCurrent(p) {
            store(p, src)
            cache.putRendered(key, w, h, jpeg)
        } ?: return null
        if (p.failedAt != null) {
            picks.retry(p)
            picks.save()
        }
        return Art(jpeg, w, h, name.trim(), tag, p.source, p.credit, key = key)
    }

    private fun gallery(p: ArtPicks.Pick, name: String, tag: String?, w: Int, h: Int): Art? {
        val src = gallery?.get(p.sha)
        val jpeg = src?.let { Backdrop.render(codec, it, w, h, upscale = true, point = picks.point(p)) }
        if (src == null || jpeg == null) {
            if (synchronized(missingLock) { missingLogged.add(p.sha) }) log("art pick gallery missing")
            return null
        }
        picks.ifCurrent(p) {
            store(p, src)
            cache.putRendered(p.cacheKey, w, h, jpeg)
        } ?: return null
        return Art(jpeg, w, h, name.trim(), tag, p.source, p.credit, key = p.cacheKey)
    }

    @Throws(IOException::class)
    fun previewArtist(name: String, mbid: String, w: Int, h: Int, run: HttpRun?): ByteArray? {
        val on = active()
        if (on.isEmpty()) return null
        val hit = cache.hit(mbid)?.takeIf { it.source in on && !blocked(it) }
        if (hit != null) cache.source(mbid)?.let { return it }
        cache.miss(mbid)?.let { m ->
            if (clock() - m.at < TTL_MS && m.sources.containsAll(on) && m.keyHash == keyHash(on) && m.cleaned && m.answers(Backdrop.floor(w, h))) return null
        }
        if (!online()) throw IOException("offline")
        run?.hand = true
        return lookup(name, name, mbid, w, h, on, mbid, Pass(emptyList(), HashMap(), OpHost(run), null))?.src
    }

    fun galleryOffer(src: ByteArray, title: String): Offered {
        check(src)?.let { return Offered.Refused(it) }
        return Offered.Ok(Offer(ArtPicks.IMAGE, Sources.GALLERY, "", GalleryStore.ID_PREFIX + ArtCache.sha256(src), null, null, title, src))
    }

    fun pruneGallery(): Int? {
        val g = gallery ?: return 0
        if (!pruneSafe) {
            log("art pick prune skipped")
            return null
        }
        return g.prune(GalleryStore.shas(picks.list()))
    }

    fun galleryMissing(): Set<String> = picks.list()
        .filter { it.source == Sources.GALLERY && it.kind == ArtPicks.IMAGE && gallery?.has(it.sha) != true && !cache.hasSource(it.cacheKey) }
        .map { it.sha }.toSet()

    fun store(p: ArtPicks.Pick, src: ByteArray) = picks.ifCurrent(p) {
        cache.putHit(ArtCache.Entry(p.cacheKey, p.name, p.mbid, p.source, p.credit, p.url, clock(), p.id, ArtCache.sha256(src)), src)
    }

    fun check(src: ByteArray): String? {
        val p = codec.decode(src, maxOf(PICK_W, PICK_H) * 4) ?: return PickLink.NOT_IMAGE
        try {
            val r = Crop.rect(p.w, p.h, PICK_W, PICK_H)
            return if (r.w < PICK_W || r.h < PICK_H) PickLink.TOO_SMALL else null
        } finally {
            p.release()
        }
    }

    fun offer(text: String, run: HttpRun?): Offered = try {
        run?.hand = true
        when (val l = PickLink.parse(text, extensions)) {
            PickLink.Unsupported -> Offered.Refused(PickLink.UNSUPPORTED)
            is PickLink.MusicBrainz -> if (active().isEmpty()) Offered.Ok(Offer(ArtPicks.ARTIST, Sources.MUSICBRAINZ, "https://musicbrainz.org/artist/${l.mbid}", l.mbid, null, l.mbid, l.mbid, null)) else mb.artist(l.mbid, run)?.let { a -> Offered.Ok(Offer(ArtPicks.ARTIST, Sources.MUSICBRAINZ, "https://musicbrainz.org/artist/${a.id}", a.id, null, a.id, a.name, null)) }
                ?: Offered.Refused(PickLink.NOT_FOUND)
            is PickLink.Commons -> commons(l.file, run)
            is PickLink.Direct -> image(Sources.LINK, l.url, l.url, null, l.url.substringBefore('#').substringBefore('?').substringAfterLast('/'), run)
            else -> OpHost(run).let { host -> extensions.firstNotNullOfOrNull { it.offer(l, host) } } ?: Offered.Refused(PickLink.UNSUPPORTED)
        }
    } catch (e: IOException) {
        Offered.Refused(PickLink.UNREACHABLE)
    }

    fun take(t: Tile, run: HttpRun?): Offered = try {
        run?.hand = true
        if (t.source == Wikimedia.SOURCE) commons(t.id.removePrefix("File:"), run) else image(t.source, t.full, t.id, t.credit, t.caption, run)
    } catch (e: IOException) {
        Offered.Refused(PickLink.UNREACHABLE)
    }

    private fun commons(file: String, run: HttpRun?): Offered {
        val c = wikimedia.file(file, run = run) ?: return Offered.Refused(PickLink.UNREACHABLE)
        return image(Wikimedia.SOURCE, c.url, c.id, c.credit, c.id.removePrefix("File:"), run)
    }

    private fun image(source: String, url: String, id: String, credit: Credit?, title: String, run: HttpRun?, label: String = Sources.label(source)): Offered {
        val src = api.get(url, run)?.body ?: return Offered.Refused(PickLink.UNREACHABLE)
        if (source == Sources.DEEZER && deezer.placeholder(src)) return Offered.Refused(PickLink.NOT_IMAGE)
        check(src)?.let { return Offered.Refused(it) }
        return Offered.Ok(Offer(ArtPicks.IMAGE, source, url, id, credit, null, title, src, label))
    }

    fun browse(name: String, mbid: String?, px: Int, out: BrowseSink, exec: Exec, run: HttpRun?) {
        val s = sources()
        val on = active(s)
        val order = s.order.filter { it in on }.flatMap { extension(it)?.sections ?: listOf(it) }
        out.sections(order)
        if (on.isEmpty()) return
        run?.hand = true
        val host = OpHost(run)
        val feed = Feed(time.condition())
        val lock = SynchronizedObject()
        var left = order.size + 1
        val ended = time.condition()
        fun <T> attempt(block: () -> T): T? = tried(run, block)
        fun <T> keyed(block: () -> T): T? = try {
            block()
        } catch (e: HttpDenied) {
            throw e
        } catch (e: IOException) {
            if (run?.cancelled == true) throw e
            null
        } catch (e: RuntimeException) {
            null
        }
        fun finished(section: String?) {
            if (section != null) out.sectionDone(section) else feed.close()
            synchronized(lock) { left-- }
            ended.signalAll()
        }
        fun submit(section: String?, body: () -> Unit) {
            val queued = exec.execute {
                try {
                    body()
                } catch (e: HttpDenied) {
                    browseLog("art browse denied $section")
                } catch (e: IOException) {
                } catch (e: Throwable) {
                    if (!Host.sys.interrupted(e)) browseLog("art browse bug ${section ?: "musicbrainz"} $e")
                } finally {
                    finished(section)
                }
            }
            if (!queued) finished(section)
        }
        submit(null) {
            val ids = ((attempt { mb.searchAll(name, run) } ?: emptyList()).take(BROWSE_MBIDS) + listOfNotNull(Names.mbid(mbid))).distinct()
            for (id in ids) attempt { mb.artist(id, run) }?.let { feed.add(it) }
        }
        for (section in order) {
            submit(section) {
                val seen = HashSet<String>()
                fun tile(source: String, caption: String, preview: String, full: String, id: String = ImageIds.of(source, full), credit: Credit? = null) {
                    if (id in seen) return
                    out.permit()
                    val b = try {
                        attempt { api.get(preview, run) }?.body
                    } catch (e: Throwable) {
                        out.drop()
                        throw e
                    }
                    if (b == null) {
                        out.drop()
                        return
                    }
                    seen += id
                    out.tile(section, Tile(source, caption, b, full, id, credit))
                }
                fun each(f: (MbArtist) -> Unit) {
                    var i = 0
                    while (true) f(feed.at(i++, run) ?: return)
                }
                when (section) {
                    Wikimedia.SOURCE -> each { a -> attempt { wikimedia.candidates(a, PICK_W, PICK_H, px, run = run) }?.take(MAX_TRIES)?.forEach { tile(section, caption(a), it.url, it.id, it.id, it.credit) } }
                    Sources.THE_AUDIO_DB -> each { a -> attempt { audioDb.candidates(a.id, run) }?.take(MAX_TRIES)?.forEach { tile(section, caption(a), TheAudioDb.small(it.url), it.url) } }
                    Sources.FANART_TV -> each { a -> keyed { fanartTv.candidates(a.id, run) }?.take(MAX_TRIES)?.forEach { tile(section, caption(a), it.url, it.url) } }
                    Sources.DISCOGS -> each { a -> attempt { discogs.previews(a, run) }?.take(MAX_TRIES)?.forEach { (small, full) -> tile(section, caption(a), small, full) } }
                    Sources.DEEZER -> attempt { deezer.search(name, run) }?.take(BROWSE_RESULTS)?.forEach { d ->
                        val small = Deezer.picture(d, "picture_medium") ?: return@forEach
                        val full = Deezer.picture(d, "picture_xl") ?: return@forEach
                        tile(section, d["name"].str ?: "", small, full)
                    }
                    else -> extensions.firstOrNull { section in it.sections }?.browse(section, SectionBrowse(name, mbid, host, { feed.at(it, run) }, { so, c, p, f, id -> tile(so, c, p, f, id) }, out))
                }
            }
        }
        ended.await(run, null) { synchronized(lock) { left == 0 } }
        if (run?.cancelled == true) throw IOException("cancelled")
    }

    private class Feed(private val cond: Cond) : SynchronizedObject() {
        private val list = ArrayList<MbArtist>()
        private var closed = false

        fun add(a: MbArtist) {
            synchronized(this) { list += a }
            cond.signalAll()
        }

        fun close() {
            synchronized(this) { closed = true }
            cond.signalAll()
        }

        fun at(i: Int, run: HttpRun?): MbArtist? {
            cond.await(run, null) { synchronized(this) { list.size > i || closed } }
            return synchronized(this) { list.getOrNull(i) }
        }
    }

    private fun find(name: String, tag: String?, id: String?, key: String, w: Int, h: Int, on: Set<String>, now: Long, pass: Pass): Found? {
        if (tag != null || extensions.all { it.identify(name) }) {
            lookup(name, name, id, w, h, on, key, pass)?.let { return Found(it.c, it.url, it.src, it.size, it.jpeg, id, if (tag == null && id != null) name.trim() else "", it.base) }
            if (tag != null) return null
            val bare = Names.bareOf(name)
            for (v in Names.variants(name)) {
                val isBare = v == bare
                val vid = if (isBare) resolveBare(v, name, now, pass.host.run) ?: continue else resolve(v, now, pass.asks, pass.host.run)
                val f = lookup(v, name, vid, w, h, on, key, pass) ?: continue
                return Found(f.c, f.url, f.src, f.size, f.jpeg, vid, if (isBare) name.trim() else if (vid != null) v else "", f.base, bare = isBare)
            }
        }
        return resolved(name, key, w, h, on, pass)
    }

    private fun resolved(name: String, key: String, w: Int, h: Int, on: Set<String>, pass: Pass): Found? {
        if (pass.steps.isEmpty()) return null
        val skip = blocks.rejectedChannels(name)
        for (e in pass.steps) {
            val r = e.resolve(name, skip, pass.kept, pass.host) ?: continue
            val f = (if (r.mbid != null) lookup(name, name, r.mbid, w, h, on, key, pass) else r.avatar?.let { avatar(it, name, key, w, h, pass.host) }) ?: continue
            return Found(f.c, f.url, f.src, f.size, f.jpeg, r.mbid, name.trim(), f.base, tag = r.tag)
        }
        return null
    }

    private fun avatar(c: Candidate, display: String, key: String, w: Int, h: Int, host: ArtExtension.Host): Hit? {
        if (c.url.isEmpty() || stopped(key, c.source, c.id, name = display, moved = true)) return null
        val (url, src) = fetch(c, targets().side, host) ?: return null
        if (stopped(key, c.source, "", ArtCache.sha256(src), display, moved = true)) return null
        val floor = Backdrop.floor(w, h)
        val size = codec.bounds(src)?.takeIf { Backdrop.fits(it, floor.w, floor.h) } ?: return null
        val jpeg = Backdrop.render(codec, src, w, h, upscale = true) ?: return null
        return Hit(c, url, src, size, jpeg)
    }

    private fun keep(name: String, tag: String?, key: String, f: Found, w: Int, h: Int, now: Long): Art {
        val e = ArtCache.Entry(key, name.trim(), f.mbid, f.c.source, f.c.credit, f.url, now, f.c.id, ArtCache.sha256(f.src), f.by, f.size.w, f.size.h, f.base, bare = f.bare, channel = f.tag)
        cache.putHit(e, f.src)
        cache.putRendered(key, w, h, f.jpeg)
        val by = f.by.ifEmpty { name }
        if (f.c.source == Sources.DEEZER && tag == null && asked(by)) {
            cache.mbid(by)?.takeIf { it.rule == 0 }?.let { cache.putMbid(by, it.mbid, it.at, 1) }
        }
        return Art(f.jpeg, w, h, name.trim(), f.mbid, f.c.source, f.c.credit, tag == null && wrongArtistOffered(e, name), key)
    }

    private fun stopped(key: String, source: String, id: String, sha: String = "", name: String, moved: Boolean): Boolean = blocks.blocked(key, source, id, sha, name, moved && songs != null)

    private fun byName(e: ArtCache.Entry): Boolean = e.mbid == null || e.resolvedBy.isNotEmpty()

    fun blocked(e: ArtCache.Entry): Boolean = !picked(e) && (stopped(e.key, e.source, imageId(e), cache.sha(e), e.name, byName(e)) || placeholder(e))

    fun imageId(e: ArtCache.Entry): String = extension(e.source)?.takeIf { e.id.isEmpty() }?.imageId(e.url) ?: ImageIds.of(e)

    private fun placeholder(e: ArtCache.Entry) = e.source == Sources.DEEZER && (cache.sha(e) in placeholders || e.base in placeholders || Deezer.standIn(e.url))

    fun scanPlaceholders(): Int {
        synchronized(this) {
            if (scanned) return 0
            var n = 0
            for (e in cache.entries()) {
                try {
                    if (!placeholder(e)) continue
                    cache.drop(e.key)
                    blocks.drop(e.key, e.mbid, e.name, clock())
                    n++
                } catch (e: StoreException) {
                    throw e
                } catch (_: IOException) {
                }
            }
            if (n > 0) blocks.save()
            scanned = true
            return n
        }
    }

    fun hasHit(key: String): Boolean = cache.hit(key) != null

    fun hitAt(key: String): Long? = cache.hit(key)?.at

    fun known(name: String, mbid: String?): Boolean = keyOf(name, mbid).let { cache.hit(it) != null || cache.miss(it) != null }

    fun forget(key: String) {
        wake()
        cache.drop(key)
    }

    fun forget(e: ArtCache.Entry) {
        wake()
        cache.drop(e.key, e.at)
    }

    fun clearSource(source: String, seen: (ArtCache.Entry, Set<Long>) -> Unit = { _, _ -> }): List<ArtCache.Entry> {
        wake()
        return cache.clearSource(source, seen)
    }

    fun clearAll(seen: (ArtCache.Entry, Set<Long>) -> Unit = { _, _ -> }): List<ArtCache.Entry> {
        wake()
        return cache.clearAll(seen)
    }

    fun usage(): Map<String?, ArtCache.Usage> = cache.usage()

    fun resolvedBy(e: ArtCache.Entry): String =
        e.resolvedBy.ifEmpty { e.name.takeIf { e.mbid != null && cache.mbid(it)?.mbid == e.mbid } ?: "" }

    fun picked(e: ArtCache.Entry): Boolean = e.key.startsWith(ArtPicks.PREFIX)

    fun wrongArtistOffered(e: ArtCache.Entry): Boolean {
        if (picked(e)) return false
        if (e.channel.isNotEmpty()) return true
        val by = resolvedBy(e)
        if (by.isEmpty() || e.mbid == null) return false
        if (e.bare) return cache.bare(by)?.mbid == e.mbid
        return cache.mbid(by)?.mbid == e.mbid
    }

    fun wrongArtistOffered(e: ArtCache.Entry, name: String): Boolean = wrongArtistOffered(e) && resolves(resolvedBy(e), name)

    fun resolves(by: String, name: String): Boolean {
        val f = Names.fold(by)
        return f == Names.fold(name) || Names.variants(name).any { Names.fold(it) == f }
    }

    fun candidates(name: String, mbid: String?): List<ArtCache.Entry> {
        val all = cache.named(Names.fold(name), Names.mbid(mbid)) +
            listOfNotNull(cache.hit(keyOf(name, mbid)), picks.of(mbid, name)?.let { cache.hit(it.cacheKey) })
        return all.distinctBy { it.key }
    }

    fun renderedCrc(e: ArtCache.Entry, w: Int, h: Int): Long? = cache.rendered(e.key, w, h)?.let { Host.sys.crc32(it, 0, it.size) }

    fun pushCrc(e: ArtCache.Entry): Long? = cache.full(e.key)?.crc

    fun forgetName(name: String) {
        wake()
        cache.forgetName(name)
    }

    fun withSha(e: ArtCache.Entry): ArtCache.Entry =
        if (e.sha.isNotEmpty()) e else ArtCache.Entry(e.key, e.name, e.mbid, e.source, e.credit, e.url, e.at, e.id, cache.sha(e), e.resolvedBy, bare = e.bare, channel = e.channel)

    fun keyOf(name: String, mbid: String?): String = (tag(picks.of(mbid, name), mbid) ?: cache.mbid(name)?.mbid) ?: "name:${Names.fold(name)}"

    fun beginMark() {
        missDue = Long.MAX_VALUE
        pending = false
    }

    fun mark() = Mark(signature(), missDue, pending)

    fun holds(m: Mark, searchAllowed: Boolean = false) = m.sources == signature() && clock() < m.until && !(m.pending && searchAllowed)

    private fun signature(): String {
        val on = active()
        return on.sorted().joinToString(",") + " " + keyHash(on) + " " + targets().key
    }

    private fun keyHash(on: Set<String>) = if (Sources.FANART_TV in on) cache.keyHash(sources().fanartTvKey.trim()) else ""

    private fun due(at: Long) {
        if (at + TTL_MS < missDue) missDue = at + TTL_MS
    }

    fun cached(name: String, mbid: String?): ByteArray? = cachedEntry(name, mbid)?.let { source(it) }

    fun cachedEntry(name: String, mbid: String?): ArtCache.Entry? {
        val p = picks.of(mbid, name)
        when (p?.kind) {
            ArtPicks.IMAGE -> return cache.hit(p.cacheKey)
            ArtPicks.NONE -> return null
        }
        val key = (tag(p, mbid) ?: cache.mbid(name)?.mbid?.takeIf { it !in blocks.rejected(name) }) ?: "name:${Names.fold(name)}"
        return cache.hit(key)?.takeIf { cache.hasSource(key) && !blocked(it) }
    }

    private fun stands(name: String, on: Set<String>): Boolean =
        cachedEntry(name, null)?.let { it.key.startsWith("name:") && it.source in on } == true

    fun source(e: ArtCache.Entry): ByteArray? = cache.source(e.key)

    fun credits(): List<ArtCache.Entry> = cache.entries().filter { it.credit != null }

    private fun resolve(name: String, now: Long, asks: Asks?, run: HttpRun?, k: String? = null): String? {
        val skip = blocks.rejected(name)
        val since = if (asks == null) 0L else cache.since(now)
        fun held(id: String) = cache.hit(id) != null || cache.miss(id)?.let { now - it.at < TTL_MS } == true
        cache.mbid(name)?.let { l ->
            if (l.mbid != null && l.mbid !in skip && (asks == null || l.at >= since || held(l.mbid))) return l.mbid
            if (l.mbid == null && now - abs(l.at) < TTL_MS) {
                due(abs(l.at))
                return null
            }
            if (l.mbid == null && aged(name, now) != null) return null
        }
        if (!online()) throw IOException("offline")
        if (k != null) rested(k)
        val n = mb.named(name, skip, run)
        val same = n?.same.orEmpty()
        val titles = if (asks == null || same.size < 2) null else if (active().any { it != Sources.DEEZER }) asks.titles(name) else emptyList()
        val one = if (titles.isNullOrEmpty()) null else mb.sole(name, same, titles, skip, run)
        val id = one ?: n?.id
        val rule = if (one != null && one != n?.id) 2 else cache.mbid(name)?.takeIf { it.mbid == id }?.rule ?: 0
        cache.putMbid(name, id, if (titles != null && titles.size < 2 && one == null) 0 else now, rule)
        return id
    }

    private fun asked(name: String): Boolean =
        blocks.went("name:${Names.fold(name)}", Namesake.name(name)).isNotEmpty()

    private fun aged(name: String, now: Long): Aged? {
        if (songs == null) return null
        val since = cache.since(now)
        val own = cache.mbid(name)
        if (own != null && own.at >= since && (own.rule > 0 || (Names.variants(name) + name).none(::asked))) return null
        if (picks.of(null, name) != null || extensions.any { !it.identify(name) }) return null
        val e = cachedEntry(name, null) ?: return null
        if (!byName(e) || picked(e) || e.bare || e.channel.isNotEmpty() || e.source !in active()) return null
        if (e.mbid != null && picks.of(e.mbid, name) != null) return null
        val by = if (own?.mbid == e.mbid || e.mbid == null) name else e.resolvedBy
        if (listOf(name, by).any { (blocks.rejected(it) + blocks.rejectedChannels(it)).isNotEmpty() }) return null
        val l = cache.mbid(by)
        if (l?.mbid != e.mbid) return null
        val at = l?.at ?: 1L
        val old = at in 1L until since || e.at < since
        val once = e.source == Sources.DEEZER && l?.rule == 0 &&
            (asked(by) || (old && l.at == 0L && l.mbid != null))
        return Aged(e, by, at, old).takeIf { if (at < 0) now + at >= TTL_MS else once || at in 1L until since }
    }

    fun old(name: String): Boolean = try {
        aged(name, clock()) != null
    } catch (e: IOException) {
        false
    }

    private fun goes(deezer: Boolean, proven: Boolean): Boolean = deezer && proven

    @Throws(IOException::class)
    fun again(name: String, w: Int, h: Int, run: HttpRun?): Again? {
        val now = clock()
        val o = aged(name, now)?.takeIf { online() } ?: return null
        if (synchronized(restLock) { spells.values.any { runs(it) } }) return null
        val asks = Asks(name, songs ?: return null)
        if (!asks.load()) {
            log("art again unread")
            return null
        }
        val id = o.e.mbid
        val on = active()
        val dz = o.e.source == Sources.DEEZER
        var heard = false
        fun chosen(): List<String> {
            heard = true
            return asks.titles(o.by)
        }
        fun back() {
            if (cache.mbid(o.by)?.at == -now) cache.putMbid(o.by, id, o.at)
        }
        fun backAfter(e: Throwable) = try {
            back()
        } catch (x: IOException) {
            e.addSuppressed(x)
        }
        try {
            if (run?.cancelled == true) throw IOException("cancelled")
            cache.putMbid(o.by, id, -now)
            val pass = Pass(emptyList(), HashMap(), OpHost(run), asks)
            val byMb = !dz || (id != null && o.old)
            val same = if (!byMb) emptyList() else
                (mb.named(o.by, emptySet(), run) ?: throw IOException("no answer")).same
            heard = byMb
            val titles = if (same.size < 2) emptyList() else chosen()
            val unasked = titles.size < 2 || on.all { it == Sources.DEEZER }
            val one = if (unasked) id else
                mb.sole(o.by, same, titles, emptySet(), run, both = true)
            val moved = one.takeIf { it != id }
            val key = if (moved != null && o.by == name) moved else o.e.key
            val there = key != o.e.key && cache.hit(key)?.let { it.source in on && !blocked(it) } == true
            val seek = moved != null && !there
            val byId = if (seek) lookup(o.by, name, moved, w, h, on - Sources.DEEZER, key, pass) else null
            val ask = !there && byId == null && (dz || seek) && Sources.DEEZER in on
            val image = imageId(o.e).takeIf { dz }
            val page = if (ask) deezer.other(o.by, image, ::chosen, asked(o.by), run) else null
            val hit = byId ?: if (page?.picture != true) null else
                lookup(o.by, name, null, w, h, setOf(Sources.DEEZER), key, pass)
            if (run?.cancelled == true) throw IOException("cancelled")
            val new = moved ?: id
            val by = if (new == null) "" else o.by
            val made = hit?.let { Found(it.c, it.url, it.src, it.size, it.jpeg, new, by, it.base) }
            if (made != null) keep(name, null, key, made, w, h, now)
            val changed = there || made != null
            val gone = !changed && !byMb && goes(dz, page?.none == true)
            val crcs = if (gone) cache.crcs(o.e.key) else emptySet()
            if (gone) cache.drop(o.e.key, o.e.at)
            val unproven = if (byMb) same.size > 1 && unasked else id != null
            val rule = if (dz && moved != null) (if (changed) 2 else 3)
                else if (dz && (same.size > 1 || asked(o.by))) 1 else cache.mbid(o.by)?.rule ?: 0
            cache.putMbid(o.by, if (changed) new else id, if (unproven) 0 else now, rule)
            log("art again ${if (changed) "changed" else if (gone) "gone" else "kept"}")
            return if (changed) Again() else if (gone) Again(o.e, crcs) else null
        } catch (e: StoreException) {
            if (run?.cancelled == true) backAfter(e)
            throw e
        } catch (e: IOException) {
            val stopped = run?.cancelled == true || asks.unread || (e is Resting && !heard)
            if (stopped) back()
            log("art again ${if (stopped) "stopped" else "unanswered"}")
            return null
        } catch (e: Throwable) {
            if (run?.cancelled == true) backAfter(e)
            throw e
        }
    }

    private fun resolveBare(name: String, tag: String, now: Long, run: HttpRun?): String? {
        val skip = blocks.rejected(tag)
        cache.bare(tag)?.let { l ->
            if (l.mbid != null && l.mbid !in skip) return l.mbid
            if (l.mbid == null && now - l.at < TTL_MS) {
                due(l.at)
                return null
            }
        }
        if (!online()) throw IOException("offline")
        val id = mb.unique(name, skip, run)
        cache.putBare(tag, id, now)
        return id
    }

    @Throws(IOException::class)
    fun scanBare(run: HttpRun?): Int? {
        if (active().isEmpty()) return null
        var n = 0
        for (e in cache.entries()) {
            if (picked(e) || e.bare || e.mbid == null) continue
            val b = Names.bareOf(e.name) ?: continue
            if (Names.fold(e.resolvedBy) != Names.fold(b) || picks.of(null, e.name) != null || picks.of(e.mbid, e.name) != null) continue
            val now = clock()
            val skip = blocks.rejected(e.name)
            val known = cache.bare(e.name)
            val id = if (known != null) {
                known.mbid?.takeIf { it !in skip }
            } else {
                if (!online()) throw IOException("offline")
                mb.unique(b, skip, run).also { cache.putBare(e.name, it, now) }
            }
            if (id == e.mbid) continue
            cache.drop(e.key)
            blocks.drop(e.key, e.mbid, e.name, now)
            n++
        }
        if (n > 0) blocks.save()
        return n
    }

    private fun lookup(name: String, display: String, id: String?, w: Int, h: Int, on: Set<String>, key: String, pass: Pass): Hit? {
        val host = pass.host
        var error: IOException? = null
        fun <T> attempt(block: () -> T): T? = try {
            block()
        } catch (e: IOException) {
            if (e is Resting && e.stop) throw e
            val was = error
            val busier = was != null && was !is StoreException &&
                if (busy(e)) !busy(was) else server(e) != null && server(was) == null
            if (was == null || (busier && pass.asks?.unread != true)) error = e
            null
        }
        val t = targets()
        val a by lazy { id?.let { attempt { mb.artist(it, host.run) } } }
        val steps = steps(name, id, { a }, w, h, on, t, host, pass.asks)
        for ((source, step) in sources().order.mapNotNull { o -> steps[o]?.let { o to it } }) {
            val candidates = attempt { ranked(source, step().filterNot { stopped(key, it.source, it.id, name = display, moved = pass.asks != null) }.take(MAX_TRIES), t).iterator() } ?: continue
            while (attempt { candidates.hasNext() } == true) {
                val c = candidates.next()
                var (url, src) = attempt { fetch(c, t.side, host) } ?: continue
                var base = ""
                if (c.source == Sources.DEEZER) {
                    if (deezer.placeholder(src)) {
                        pass.skipped = true
                        continue
                    }
                    val big = larger(c, src, t.side, host.run)
                    if (big != null && deezer.placeholder(big.second)) {
                        pass.skipped = true
                        continue
                    }
                    if (big != null) {
                        base = ArtCache.sha256(src)
                        url = big.first
                        src = big.second
                    }
                }
                if (stopped(key, c.source, "", ArtCache.sha256(src), display, pass.asks != null)) continue
                val floor = Backdrop.floor(w, h)
                val size = codec.bounds(src)?.takeIf { Backdrop.fits(it, floor.w, floor.h) } ?: continue
                val jpeg = Backdrop.render(codec, src, w, h, upscale = true) ?: continue
                return Hit(c, url, src, size, jpeg, base)
            }
        }
        error?.let { throw it }
        return null
    }

    private fun steps(
        name: String, id: String?, a: () -> MbArtist?, w: Int, h: Int, on: Set<String>, t: Targets,
        host: ArtExtension.Host, asks: Asks?,
    ) = mapOf<String, (() -> Sequence<Candidate>)?>(
        Wikimedia.SOURCE to id?.takeIf { Wikimedia.SOURCE in on }?.let {
            {
                val f = Backdrop.floor(w, h)
                a()?.let { wikimedia.candidates(it, f.w, f.h, targets = t, run = host.run) }.orEmpty().asSequence()
            }
        },
        Sources.THE_AUDIO_DB to id?.takeIf { Sources.THE_AUDIO_DB in on }?.let { { audioDb.candidates(it, host.run).asSequence() } },
        Sources.FANART_TV to id?.takeIf { Sources.FANART_TV in on }?.let { { fanartTv.candidates(it, host.run).asSequence() } },
        Sources.DISCOGS to id?.takeIf { Sources.DISCOGS in on }?.let {
            { a()?.let { discogs.candidates(it, host.run) }.orEmpty().asSequence() }
        },
        Sources.DEEZER to if (Sources.DEEZER in on) ({
            deezer.candidates(
                name, asks?.let { q -> { q.titles(name) } }, host.run,
                shared = asks != null && asked(name), moved = asks != null && cache.mbid(name)?.rule == 2,
            ).asSequence()
        }) else null,
    ) + extensions.associate { x -> x.source to if (x.source in on) ({ x.candidates(id, a(), host) }) else null }

    fun upgradable(e: ArtCache.Entry): Boolean {
        val t = targets()
        if (t.sizes.isEmpty() || picked(e) || e.source !in active() || done(e.sized, t)) return false
        val s = size(e) ?: return false
        return t.score(s.w, s.h) < 1.0 && !blocked(e)
    }

    fun upgrades(): List<ArtCache.Entry> = cache.entries().filter { upgradable(it) }

    @Throws(IOException::class)
    fun upgrade(e: ArtCache.Entry, w: Int, h: Int, run: HttpRun?): Upgrade {
        if (!upgradable(e)) return Upgrade.SKIPPED
        val host = OpHost(run)
        if (!online()) throw IOException("offline")
        val t = targets()
        val have = size(e) ?: return Upgrade.SKIPPED
        var best: Hit? = null
        var top = t.score(have.w, have.h)
        var bytes = 0L
        fun offer(c: Candidate, url: String, src: ByteArray) {
            bytes += src.size
            if (stopped(e.key, c.source, "", ArtCache.sha256(src), e.name, byName(e))) return
            if (c.source == Sources.DEEZER && deezer.placeholder(src)) return
            val floor = Backdrop.floor(w, h)
            val s = codec.bounds(src)?.takeIf { Backdrop.fits(it, floor.w, floor.h) } ?: return
            val score = t.score(s.w, s.h)
            if (score <= top || (c.id != e.id && score < 1.0)) return
            val jpeg = Backdrop.render(codec, src, w, h, upscale = true) ?: return
            best = Hit(c, url, src, s, jpeg)
            top = score
        }
        same(e, t, host)?.let { (c, url, src) -> offer(c, url, src) }
        if (top < 1.0 && e.source in SIZED) {
            val a = e.mbid?.let { mb.artist(it, run) }
            val step = steps(e.name, e.mbid, { a }, w, h, setOf(e.source), t, host, null)[e.source]
            val others = step?.invoke()?.filter { it.id != e.id && !stopped(e.key, it.source, it.id, name = e.name, moved = byName(e)) }?.take(MAX_TRIES)
            var tries = 0
            for (c in ranked(e.source, others ?: emptySequence(), t)) {
                if (top >= 1.0 || tries >= MAX_TRIES - 1) break
                if (c.w > 0 && c.h > 0 && t.score(c.w, c.h) < 1.0) continue
                tries++
                val (url, src) = optional(run) { fetch(c, t.side, host) } ?: continue
                offer(c, url, src)
            }
        }
        val b = best
        if (b == null) {
            cache.putSized(e.key, e.at, sizedKey(t))
            return Upgrade(false, bytes)
        }
        val xl = if (b.c.source == Sources.DEEZER && b.c.id == e.id) e.base.ifEmpty { cache.sha(e) } else ""
        val n = ArtCache.Entry(e.key, e.name, e.mbid, b.c.source, b.c.credit ?: e.credit.takeIf { b.c.id == e.id }, b.url, clock(), b.c.id, ArtCache.sha256(b.src), e.resolvedBy, b.size.w, b.size.h, xl, bare = e.bare, channel = e.channel)
        if (!cache.replaceHit(e.at, n, b.src)) return Upgrade(false, bytes)
        cache.putRendered(e.key, w, h, b.jpeg)
        return Upgrade(true, bytes, n.at)
    }

    class Upgrade(val replaced: Boolean, val bytes: Long, val at: Long = 0) {
        companion object {
            val SKIPPED = Upgrade(false, 0)
        }
    }

    private fun same(e: ArtCache.Entry, t: Targets, host: ArtExtension.Host): Triple<Candidate, String, ByteArray>? {
        val c = Candidate(e.url, e.source, e.credit, e.id)
        val x = extension(e.source)
        return when {
            x != null -> optional(host.run) { x.resize(c, t.side, host) }?.takeIf { it.first != e.url }?.let { Triple(c, it.first, it.second) }
            e.source == Sources.DEEZER -> {
                val src = cache.source(e.key) ?: return null
                larger(c, src, t.side, host.run)?.let { Triple(c, it.first, it.second) }
            }
            e.source == Wikimedia.SOURCE && e.id.startsWith("File:") -> {
                val f = optional(host.run) { wikimedia.file(e.id.removePrefix("File:"), t, host.run) } ?: return null
                if (f.url == e.url) return null
                optional(host.run) { fetch(f, t.side, host) }?.let { Triple(f, it.first, it.second) }
            }
            else -> null
        }
    }

    private fun sizedKey(t: Targets) = "$SIZED_RULES ${t.phone ?: Size(0, 0)} ${t.device}"

    private fun done(sized: String, t: Targets): Boolean {
        val p = sized.split(' ')
        if (p.size != 3 || p[0] != SIZED_RULES.toString()) return false
        val phone = Size.parse(p[1]) ?: Size(0, 0)
        val dev = Size.parse(p[2]) ?: Size(0, 0)
        val want = t.phone ?: Size(0, 0)
        return phone.w >= want.w && phone.h >= want.h && dev.w >= t.device.w && dev.h >= t.device.h
    }

    private fun ranked(source: String, c: Sequence<Candidate>, t: Targets): Sequence<Candidate> {
        if (t.sizes.isEmpty() || source !in SIZED) return c
        val list = c.toList()
        if (list.any { it.w <= 0 || it.h <= 0 }) return list.asSequence()
        return list.sortedWith(compareBy<Candidate> { it.group }.thenByDescending { t.score(it.w, it.h) }).asSequence()
    }

    private fun fetch(c: Candidate, side: Int, host: ArtExtension.Host): Pair<String, ByteArray>? {
        optional(host.run) { extension(c.source)?.resize(c, side, host) }?.let { return it }
        api.get(c.url, host.run)?.body?.let { return c.url to it }
        val alt = c.alt ?: return null
        return api.get(alt, host.run)?.body?.let { alt to it }
    }

    private fun larger(c: Candidate, src: ByteArray, side: Int, run: HttpRun?): Pair<String, ByteArray>? {
        if (side <= Deezer.XL || !Deezer.resizable(c.url)) return null
        val at = Deezer.sized(c.url, maxOf(side, Deezer.REAL))
        val b = optional(run) { api.get(at, run) }?.body ?: return null
        val big = codec.bounds(b) ?: return null
        val base = codec.bounds(src) ?: return null
        return if (minOf(big.w, big.h) >= Deezer.REAL && big.w > base.w && big.h > base.h) at to b else null
    }

    private fun caption(a: MbArtist) = a.disambiguation.ifEmpty { a.name }

    private fun <T> tried(run: HttpRun?, block: () -> T): T? = try {
        block()
    } catch (e: IOException) {
        if (run?.cancelled == true) throw e
        null
    } catch (e: RuntimeException) {
        null
    }

    private inner class SectionBrowse(
        override val name: String,
        override val mbid: String?,
        override val host: ArtExtension.Host,
        private val artist: (Int) -> MbArtist?,
        private val put: (String, String, String, String, String) -> Unit,
        private val out: BrowseSink,
    ) : ArtExtension.Browse {
        override fun each(f: (MbArtist) -> Unit) {
            var i = 0
            while (true) f(artist(i++) ?: return)
        }

        override fun first(): MbArtist? = artist(0)

        override fun caption(a: MbArtist) = this@ArtistArt.caption(a)

        override fun tile(source: String, caption: String, preview: String, full: String, id: String) = put(source, caption, preview, full, id)

        override fun <T> attempt(block: () -> T): T? = tried(host.run, block)

        override fun search(outcome: BrowseFeed.Search) = out.search(outcome)

        override fun log(line: String) = browseLog(line)
    }

    private inline fun <T> optional(run: HttpRun?, get: () -> T): T? = try {
        get()
    } catch (e: IOException) {
        if (run?.cancelled == true || e is Resting) throw e
        null
    }

    companion object {
        const val TTL_MS = 7L * 24 * 3600 * 1000
        private const val DAY_MS = 24L * 3600 * 1000
        private const val HOUR_MS = 3600L * 1000
        private const val STOP_MS = 45L * 60 * 1000
        private val ALL = listOf(60L * 1000, 5L * 60 * 1000, 15L * 60 * 1000)
        private val STEPS = listOf(5L * 60 * 1000, 15L * 60 * 1000, 60L * 60 * 1000)
        const val MAX_TRIES = 4
        const val PICK_W = 360
        const val PICK_H = 480
        const val BROWSE_MBIDS = 5
        const val BROWSE_RESULTS = 10
        val BROWSE_WORKERS = Sources.ORDER.size + 1
        private val SIZED = setOf(Sources.DISCOGS, Wikimedia.SOURCE)
        const val SIZED_RULES = 1
    }
}
