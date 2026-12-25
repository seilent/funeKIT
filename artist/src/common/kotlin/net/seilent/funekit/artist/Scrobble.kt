package net.seilent.funekit.artist

import kotlinx.io.IOException
import net.seilent.funekit.core.Digest
import net.seilent.funekit.core.Host
import net.seilent.funekit.core.PlayEntry
import net.seilent.funekit.core.Zone
import net.seilent.funekit.core.hex
import net.seilent.funekit.core.hex4

data class AppPair(val key: String, val secret: String) {
    val empty: Boolean get() = key.isBlank() || secret.isBlank()

    override fun toString() = if (empty) "AppPair(empty)" else "AppPair(set)"

    companion object {
        val EMPTY = AppPair("", "")
    }
}

data class Accounts(
    val lastFm: Boolean = false,
    val apiKey: String = "",
    val secret: String = "",
    val lastFmUser: String = "",
    val lastFmSession: String = "",
    val listenBrainz: Boolean = false,
    val token: String = "",
    val listenBrainzUser: String = "",
) {
    val enabled: Set<String>
        get() = buildSet {
            if (lastFm) add(LAST_FM)
            if (listenBrainz) add(LISTEN_BRAINZ)
        }

    val own: Boolean get() = apiKey.isNotBlank() && secret.isNotBlank()

    override fun toString() = "Accounts(lastFm=$lastFm, lastFmUser=$lastFmUser, session=${lastFmSession.isNotBlank()}, own=$own, listenBrainz=$listenBrainz, listenBrainzUser=$listenBrainzUser, token=${token.isNotBlank()})"

    fun pair(app: AppPair): AppPair? = if (own) AppPair(apiKey.trim(), secret.trim()) else app.takeIf { !it.empty }

    fun ready(service: String, app: AppPair) = when (service) {
        LAST_FM -> lastFm && lastFmSession.isNotBlank() && pair(app) != null
        LISTEN_BRAINZ -> listenBrainz && token.isNotBlank()
        else -> false
    }

    companion object {
        const val LAST_FM = "lastfm"
        const val LISTEN_BRAINZ = "listenbrainz"
        const val LAST_FM_SENT = 1 shl 0
        const val LISTEN_BRAINZ_SENT = 1 shl 1

        fun sentBit(service: String) = when (service) {
            LAST_FM -> LAST_FM_SENT
            LISTEN_BRAINZ -> LISTEN_BRAINZ_SENT
            else -> 0
        }
    }
}

enum class Sent { OK, RETRY, REAUTH, SKIP, HOLD, KEY, YIELD }

enum class SignIn(val row: String) {
    OFFLINE("no network"),
    TRY_AGAIN("server busy"),
    NOT_APPROVED("not approved"),
    KEY("unavailable"),
    FAILED("sign in failed"),
    BUSY("server busy"),
    CHECK_FAILED("not checked"),
    ;

    val keeps: Boolean get() = this == OFFLINE || this == TRY_AGAIN || this == BUSY || this == CHECK_FAILED || this == NOT_APPROVED

    internal companion object {
        fun of(e: IOException) = if (e !is HttpUnread) OFFLINE else if (e.code == 429 || e.code >= 500) BUSY else CHECK_FAILED
    }
}

class LastFm(
    private val http: Http,
    private val userAgent: String,
    private val limiter: RateLimiter,
    private val sleep: (Long) -> Unit,
    private val base: String = BASE,
) {
    class Failed(val code: Int?, message: String) : IOException(message)

    fun token(app: AppPair, run: HttpRun?): String {
        val r = ask(mapOf("method" to "auth.getToken", "api_key" to app.key), app.secret, run)
        return r["token"].str?.takeIf { it.isNotBlank() } ?: throw Failed(null, "no token")
    }

    fun session(app: AppPair, token: String, run: HttpRun?): Pair<String, String> {
        val r = ask(mapOf("method" to "auth.getSession", "token" to token, "api_key" to app.key), app.secret, run)
        val s = r["session"]
        val key = s["key"].str?.takeIf { it.isNotBlank() } ?: throw Failed(null, "no session key")
        val name = s["name"].str?.takeIf { it.isNotBlank() } ?: throw Failed(null, "no session name")
        return name to key
    }

    fun nowPlaying(a: Accounts, p: AppPair, l: Listen, run: HttpRun?): Sent = outcome {
        post(auth(a, p) + track(l, null) + ("method" to "track.updateNowPlaying"), p.secret, run)
    }

    fun scrobble(a: Accounts, p: AppPair, batch: List<Listen>, run: HttpRun?): Sent = outcome {
        val m = HashMap(auth(a, p))
        m["method"] = "track.scrobble"
        batch.forEachIndexed { i, l -> m += track(l, i) }
        post(m, p.secret, run)
    }

    fun recent(user: String, key: String, from: Long, to: Long, run: HttpRun?): Read {
        val r = try {
            val wait = limiter.reserve()
            if (wait > 0) sleep(wait)
            run?.call(base)
            http.get("$base?method=user.getrecenttracks&user=${Api.enc(user)}&from=$from&to=$to&limit=$RECENT_LIMIT&api_key=${Api.enc(key.trim())}&format=json", mapOf("User-Agent" to userAgent), run)
        } catch (e: HttpTimeout) {
            return Read.Retry(true)
        } catch (e: IOException) {
            return Read.Retry(false)
        }
        val busy = r.code == 429 || r.code >= 500
        val j = try {
            J.parse(r.text)
        } catch (e: IllegalArgumentException) {
            return if (busy || r.code in 200..299) Read.Retry(busy) else Read.Off("http ${r.code}")
        }
        j["error"].long?.toInt()?.let { return if (it in RETRY_CODES) Read.Retry(true) else Read.Off("error $it") }
        if (busy) return Read.Retry(true)
        if (r.code !in 200..299) return Read.Off("http ${r.code}")
        val t = j["recenttracks"]
        if (!t.exists) return Read.Off("shape")
        val all = t["track"].let { if (it.v is Map<*, *>) listOf(it) else it.list }
        val plays = ArrayList<Played>()
        for (x in all) {
            val uts = x["date"]["uts"]
            if (x["@attr"]["nowplaying"].str == "true" || !uts.exists) continue
            val d = uts.long ?: uts.str?.toLongOrNull()
            val artist = x["artist"]["#text"].str
            val title = x["name"].str
            if (d == null || artist == null || title == null) return Read.Off("shape")
            plays += Played(d, artist, title)
        }
        if (plays.zipWithNext().any { (a, b) -> b.s > a.s }) return Read.Off("order")
        val total = t["@attr"]["total"].let { it.long ?: it.str?.toLongOrNull() }
        return Read.Page(plays, plays.size >= RECENT_LIMIT && (total == null || total > plays.size), maxAge(r.headers))
    }

    private fun auth(a: Accounts, p: AppPair) = mapOf("api_key" to p.key, "sk" to a.lastFmSession)

    private fun track(l: Listen, i: Int?): Map<String, String> {
        fun k(name: String) = if (i == null) name else "$name[$i]"
        return buildMap {
            put(k("artist"), l.artist)
            put(k("track"), l.title)
            if (i != null) put(k("timestamp"), l.startS.toString())
            l.album?.takeIf { it.isNotBlank() }?.let { put(k("album"), it) }
            l.durationS?.let { put(k("duration"), it.toString()) }
            l.albumArtist?.takeIf { it.isNotBlank() && it != l.artist }?.let { put(k("albumArtist"), it) }
            l.trackNo?.let { put(k("trackNumber"), it.toString()) }
        }
    }

    private fun outcome(block: () -> Response): Sent {
        val (code, j) = try {
            block().let { it.code to parse(it) }
        } catch (e: IOException) {
            return Sent.RETRY
        }
        return when (j["error"].long?.toInt()) {
            null -> if (code in 200..299) Sent.OK else if (code == 429 || code >= 500) Sent.RETRY else Sent.HOLD
            11, 16, 29, 8 -> Sent.RETRY
            9 -> Sent.REAUTH
            6, 7 -> Sent.SKIP
            10, 13, 26 -> Sent.KEY
            else -> Sent.HOLD
        }
    }

    private fun ask(params: Map<String, String>, secret: String, run: HttpRun?): J {
        val r = post(params, secret, run)
        val j = parse(r)
        j["error"].long?.toInt()?.let { throw Failed(it, "error $it") }
        if (r.code !in 200..299) throw HttpUnread(r.code, base)
        return j
    }

    private fun post(params: Map<String, String>, secret: String, run: HttpRun?): Response {
        val wait = limiter.reserve()
        if (wait > 0) sleep(wait)
        run?.call(base)
        val all = params.entries.sortedBy { it.key }.associate { it.key to it.value } + ("api_sig" to sign(params, secret.trim())) + ("format" to "json")
        val body = all.entries.joinToString("&") { (k, v) -> Api.enc(k) + "=" + Api.enc(v) }.encodeToByteArray()
        return http.post(base, mapOf("User-Agent" to userAgent, "Content-Type" to "application/x-www-form-urlencoded"), body, run)
    }

    private fun parse(r: Response): J = try {
        J.parse(r.text)
    } catch (e: IllegalArgumentException) {
        throw HttpUnread(r.code, base)
    }

    companion object {
        const val BASE = "https://ws.audioscrobbler.com/2.0/"
        const val RECENT_LIMIT = 200
        val RETRY_CODES = setOf(8, 11, 16, 29)

        fun sign(params: Map<String, String>, secret: String): String {
            val s = params.filterKeys { it != "format" && it != "callback" }.entries.sortedBy { it.key }.joinToString("") { it.key + it.value } + secret
            return md5(s.encodeToByteArray())
        }

        fun md5(b: ByteArray): String = Host.sys.digest(Digest.MD5, b).hex()

        fun signIn(e: IOException, session: Boolean): SignIn {
            if (e !is Failed) return SignIn.of(e)
            return when (e.code) {
                null -> SignIn.CHECK_FAILED
                8, 11, 16, 29 -> SignIn.TRY_AGAIN
                14 -> if (session) SignIn.NOT_APPROVED else SignIn.FAILED
                4 -> if (session) SignIn.FAILED else SignIn.KEY
                10, 13, 26 -> SignIn.KEY
                else -> SignIn.FAILED
            }
        }
    }
}

class ListenBrainz(
    private val http: Http,
    private val userAgent: String,
    private val limiter: RateLimiter,
    private val sleep: (Long) -> Unit,
    private val base: String = BASE,
    private val agent: Agent,
) {
    fun validate(token: String, run: HttpRun?): String? {
        val t = token.trim()
        if (t.isEmpty() || t.length > TOKEN_MAX || t.any { it !in '!'..'~' }) return null
        val wait = limiter.reserve()
        if (wait > 0) sleep(wait)
        val r = http.get("$base/1/validate-token", headers(token), run)
        if (r.code != 200) throw HttpUnread(r.code, "validate-token")
        val j = try {
            J.parse(r.text)
        } catch (e: IllegalArgumentException) {
            throw HttpUnread(r.code, "validate-token")
        }
        return if (j["valid"].bool == true) j["user_name"].str ?: "" else null
    }

    fun nowPlaying(token: String, l: Listen, run: HttpRun?): Sent = submit(token, "playing_now", listOf(l), run)

    fun listens(user: String, token: String, maxTs: Long, count: Int, run: HttpRun?): Read {
        val r = try {
            val wait = limiter.reserve()
            if (wait > 0) sleep(wait)
            run?.call("$base/1/user")
            http.get("$base/1/user/${Api.enc(user)}/listens?max_ts=$maxTs&count=$count", headers(token), run)
        } catch (e: HttpTimeout) {
            return Read.Retry(true)
        } catch (e: IOException) {
            return Read.Retry(false)
        }
        backoff(r)
        if (r.code == 429 || r.code >= 500) return Read.Retry(true)
        if (r.code != 200) return Read.Off("http ${r.code}")
        val j = try {
            J.parse(r.text)
        } catch (e: IllegalArgumentException) {
            return Read.Retry(false)
        }
        val all = j["payload"]["listens"]
        if (all.v !is List<*>) return Read.Off("shape")
        val plays = ArrayList<Played>()
        for (x in all.list) {
            val at = x["listened_at"].long
            val m = x["track_metadata"]
            val artist = m["artist_name"].str
            val title = m["track_name"].str
            if (at == null || artist == null || title == null) return Read.Off("shape")
            plays += Played(at, artist, title)
        }
        if (plays.zipWithNext().any { (a, b) -> b.s > a.s }) return Read.Off("order")
        return Read.Page(plays, plays.size >= count, maxAge(r.headers))
    }

    private fun backoff(r: Response) {
        val reset = r.headers["x-ratelimit-reset-in"]?.trim()?.toLongOrNull()?.times(1000)
        if (reset != null && (r.code == 429 || r.headers["x-ratelimit-remaining"]?.trim() == "0")) limiter.backoff(reset)
    }

    fun submit(token: String, batch: List<Listen>, run: HttpRun?): Sent = submit(token, if (batch.size == 1) "single" else "import", batch, run)

    private fun submit(token: String, type: String, batch: List<Listen>, run: HttpRun?): Sent {
        val wait = limiter.reserve()
        if (wait > 0) sleep(wait)
        run?.call("$base/1/submit-listens")
        val body = buildString {
            append("{\"listen_type\":\"").append(type).append("\",\"payload\":[")
            batch.forEachIndexed { i, l ->
                if (i > 0) append(',')
                append('{')
                if (type != "playing_now") append("\"listened_at\":").append(l.startS).append(',')
                append("\"track_metadata\":{\"artist_name\":").append(quote(l.artist)).append(",\"track_name\":").append(quote(l.title))
                l.album?.takeIf { it.isNotBlank() }?.let { append(",\"release_name\":").append(quote(it)) }
                append(",\"additional_info\":{")
                l.durationS?.let { append("\"duration_ms\":").append(it * 1000).append(',') }
                if (l.mbids.isNotEmpty()) append("\"artist_mbids\":[").append(l.mbids.joinToString(",") { quote(it) }).append("],")
                l.trackNo?.let { append("\"tracknumber\":").append(quote(it.toString())).append(',') }
                append("\"media_player\":").append(quote(agent.player)).append(",\"submission_client\":").append(quote(agent.client))
                append(",\"submission_client_version\":").append(quote(agent.version))
                append("}}}")
            }
            append("]}")
        }
        val r = try {
            http.post("$base/1/submit-listens", headers(token) + ("Content-Type" to "application/json"), body.encodeToByteArray(), run)
        } catch (e: IOException) {
            return Sent.RETRY
        }
        backoff(r)
        return when {
            r.code == 200 -> Sent.OK
            r.code == 401 -> Sent.REAUTH
            r.code == 400 -> Sent.SKIP
            r.code == 429 || r.code >= 500 -> Sent.RETRY
            else -> Sent.HOLD
        }
    }

    private fun headers(token: String) = mapOf("User-Agent" to userAgent, "Authorization" to "Token ${token.trim()}")

    companion object {
        const val BASE = "https://api.listenbrainz.org"
        const val TOKEN_MAX = 64
        val COUNTS = listOf(100, 400, 1000)

        fun signIn(e: IOException) = SignIn.of(e)

        fun quote(s: String) = buildString {
            append('"')
            for (c in s) when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c < ' ' -> append("\\u").append(hex4(c.code))
                else -> append(c)
            }
            append('"')
        }
    }
}

class Scrobbler(
    private val dir: String,
    http: Http,
    private val accounts: () -> Accounts,
    private val app: AppPair,
    agent: Agent,
    private val clock: () -> Long = { Host.sys.nowMs() },
    sleep: (Long) -> Unit = { Host.sys.sleep(it) },
    mono: () -> Long = { Host.sys.monoMs() },
    private val reauth: (String) -> Unit = {},
    private val dirSync: (String) -> Unit = {},
    lastFmBase: String = LastFm.BASE,
    listenBrainzBase: String = ListenBrainz.BASE,
    private val zone: () -> Zone = { Host.sys.zone() },
    private val stop: () -> Boolean = { false },
    private val log: (String) -> Unit = {},
) {
    val queue = ScrobbleQueue(dir, dirSync)
    private val checks = HashMap<String, AccountCheck>()
    private val records = HashMap<String, OwnRecord>()
    private val bounds = HashMap<String, ReadBound>()
    private val lastFm = LastFm(http, agent.userAgent, RateLimiter(LAST_FM_INTERVAL_MS, mono), sleep, lastFmBase)
    private val listenBrainz = ListenBrainz(http, agent.userAgent, RateLimiter(LISTEN_BRAINZ_INTERVAL_MS, mono), sleep, listenBrainzBase, agent)

    fun pending() = queue.pending(accounts().enabled)

    fun nowPlaying(l: Listen, run: HttpRun?) {
        val a = accounts()
        val p = a.pair(app)
        if (p != null && a.ready(Accounts.LAST_FM, app)) log("scrobble now playing lastfm ${lastFm.nowPlaying(a, p, l, run)}")
        if (a.ready(Accounts.LISTEN_BRAINZ, app)) log("scrobble now playing listenbrainz ${listenBrainz.nowPlaying(a.token, l, run)}")
    }

    fun add(l: Listen, run: HttpRun?): Map<String, Sent> {
        val e = queue.add(l, accounts().enabled) ?: return emptyMap()
        log("scrobble queued id=${e.id}")
        return flush(run)
    }

    fun enable(service: String) = queue.enable(service)

    fun addLog(log: Long, entries: List<PlayEntry>, zone: Zone): Long? {
        val upTo = queue.addLog(log, entries, accounts().enabled, zone, clock() / 1000, this.log) ?: return null
        this.log("playlog stored ${log.toULong().toString(16)} up to $upTo")
        return upTo
    }

    fun session() = checks.values.forEach { it.session() }

    fun addDone(log: Long, items: List<Done>) {
        if (items.isEmpty()) return
        val nowS = clock() / 1000
        for (service in listOf(Accounts.LAST_FM, Accounts.LISTEN_BRAINZ)) own(service).addDone(log, items, nowS)
        this.log("playlog done ${items.size} stored ${log.toULong().toString(16)}")
    }

    fun doneLost() {
        val nowS = clock() / 1000
        for (service in listOf(Accounts.LAST_FM, Accounts.LISTEN_BRAINZ)) own(service).lost(nowS)
        log("playlog done lost, shift from now")
    }

    fun flush(run: HttpRun?): Map<String, Sent> {
        val a = accounts()
        val out = HashMap<String, Sent>()
        try {
            for (service in a.enabled) {
                if (!a.ready(service, app)) continue
                val r = send(service, a, run) ?: continue
                out[service] = r
                if (r == Sent.YIELD) return out
            }
            queue.compact(accounts().enabled)
        } finally {
            if (Sent.YIELD !in out.values) checks.values.forEach { it.done(clock()) }
        }
        return out
    }

    private fun record(service: String, a: Accounts): OwnRecord {
        if (service !in a.enabled) return OwnRecord(dir, service, dirSync, log).also { it.load(null, clock() / 1000) }
        return records.getOrPut(service) { OwnRecord(dir, service, dirSync, log).also { it.load(queue.cursor(service), clock() / 1000) } }
    }

    private fun own(service: String) = records[service] ?: OwnRecord(dir, service, dirSync, log).also { it.load(null, clock() / 1000) }

    private fun bound(service: String) = bounds.getOrPut(service) { ReadBound(dir, service, dirSync, log) }

    private fun passed(service: String, a: Accounts, id: Long) {
        val unit = queue.after(service).filter { it.id <= id && unitSent(service, it) }
        if (unit.isNotEmpty()) record(service, a).sent(unit, clock() / 1000)
        queue.sent(service, id)
        record(service, a).moved(id, clock() / 1000)
        bound(service).passed(id)
    }

    private fun send(service: String, a: Accounts, run: HttpRun?): Sent? {
        val p = a.pair(app)
        if (service == Accounts.LAST_FM && p == null) return null
        val check = checks.getOrPut(service) { AccountCheck(service, log) }
        val user = if (service == Accounts.LAST_FM) a.lastFmUser else a.listenBrainzUser
        val read: (Long, Long, Int) -> Read = if (service == Accounts.LAST_FM) {
            { from, to, _ -> lastFm.recent(user, p!!.key, from, to, run) }
        } else {
            { _, to, n -> listenBrainz.listens(user, a.token, to, ListenBrainz.COUNTS[minOf(n, ListenBrainz.COUNTS.size - 1)], run) }
        }
        var called = false
        while (true) {
            if (stop()) return Sent.YIELD
            val rest = queue.after(service)
            if (rest.isEmpty()) return if (called) Sent.OK else null
            val window = ArrayList<Listen>()
            var n = 0
            for (l in rest) {
                if (n == batchSize(service)) break
                window += l
                if (!old(service, l) && !unitSent(service, l)) n++
            }
            if (n == 0) {
                passed(service, a, window.last().id)
                continue
            }
            val others = (a.enabled + Accounts.LAST_FM + Accounts.LISTEN_BRAINZ).distinct().map { record(it, a) }
            val v = check.check(window, { !old(service, it) && !unitSent(service, it) }, user, read, record(service, a), others, queue.cursor(service), zone(), clock(), bound(service), stop)
            if (v.result == Sent.YIELD) return Sent.YIELD
            if (v.cut > 0) {
                val part = window.subList(0, v.cut)
                if (sendable(service, part, v.skip).isNotEmpty()) called = true
                val r = window(service, a, p, part, v.skip, run)
                if (r != Sent.OK && r != Sent.SKIP) return r
            }
            if (v.result != null) return v.result
        }
    }

    private fun old(service: String, l: Listen) = service == Accounts.LAST_FM && clock() / 1000 - l.startS > LAST_FM_MAX_AGE_S

    private fun unitSent(service: String, l: Listen) = (l.sentTo and Accounts.sentBit(service)) != 0

    private fun call(service: String, a: Accounts, p: AppPair?, batch: List<Listen>, run: HttpRun?): Sent {
        val r = if (service == Accounts.LAST_FM) lastFm.scrobble(a, p!!, batch, run) else listenBrainz.submit(a.token, batch, run)
        log("scrobble $service ${batch.size} up to ${batch.last().id} $r")
        if (r == Sent.REAUTH) reauth(service)
        return r
    }

    private fun sendable(service: String, seg: List<Listen>, skip: Set<Long>) = seg.filter { !old(service, it) && !unitSent(service, it) && it.id !in skip }

    private fun halves(seg: List<Listen>, batch: List<Listen>): List<List<Listen>> {
        val at = seg.indexOf(batch[batch.size / 2])
        return listOf(seg.subList(0, at), seg.subList(at, seg.size))
    }

    private fun window(service: String, a: Accounts, p: AppPair?, window: List<Listen>, skip: Set<Long>, run: HttpRun?): Sent {
        val open = ArrayDeque<List<Listen>>()
        open.addLast(window)
        var out = Sent.SKIP
        while (open.isNotEmpty()) {
            if (stop()) return Sent.YIELD
            val seg = open.removeLast()
            val batch = sendable(service, seg, skip)
            if (batch.isEmpty()) {
                passed(service, a, seg.last().id)
                continue
            }
            record(service, a).sent(batch, clock() / 1000)
            val r = call(service, a, p, batch, run)
            when {
                r == Sent.SKIP && batch.size > 1 -> halves(seg, batch).asReversed().forEach { open.addLast(it) }
                r == Sent.OK || r == Sent.SKIP -> {
                    if (r == Sent.OK) out = Sent.OK
                    passed(service, a, seg.last().id)
                }
                else -> return r
            }
        }
        return out
    }

    private fun batchSize(service: String) = if (service == Accounts.LAST_FM) LAST_FM_BATCH else LISTEN_BRAINZ_BATCH

    fun lastFmToken(run: HttpRun?) = lastFm.token(app, run)

    fun lastFmSession(token: String, run: HttpRun?) = lastFm.session(app, token, run)

    fun listenBrainzUser(token: String, run: HttpRun?) = listenBrainz.validate(token, run)

    companion object {
        const val LAST_FM_BATCH = 50
        const val LISTEN_BRAINZ_BATCH = 100
        const val LAST_FM_MAX_AGE_S = 14L * 24 * 3600
        const val LAST_FM_INTERVAL_MS = 250L
        const val LISTEN_BRAINZ_INTERVAL_MS = 1000L
    }
}
