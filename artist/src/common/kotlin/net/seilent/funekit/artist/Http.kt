package net.seilent.funekit.artist

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.io.IOException
import net.seilent.funekit.core.ByteBuilder
import net.seilent.funekit.core.Host
import kotlin.concurrent.Volatile

internal fun serverOf(url: String): String = url.substringAfter("://").takeWhile { it !in "/?#" }.substringAfterLast('@')

class HttpDenied(val code: Int, url: String) : IOException("http $code: ${serverOf(url)}") {
    internal val server = serverOf(url)
}

class HttpUnread(val code: Int, url: String) : IOException("http $code: ${serverOf(url)}")

class HttpTooBig(val maxBytes: Int, url: String) : IOException("body over $maxBytes bytes: ${serverOf(url)}")

class HttpTimeout : IOException("read timed out") {
    internal var server: String? = null
}

internal class HttpBusy(message: String, val server: String, val ms: Long = 0) : IOException(message)

class Response(val code: Int, val body: ByteArray, val headers: Map<String, String> = emptyMap()) {
    val text: String get() = body.decodeToString()
}

data class Fetch(val maxBytes: Int? = null, val redirects: Boolean = true)

fun interface Http {
    fun get(url: String, headers: Map<String, String>, run: HttpRun?): Response

    fun get(url: String, headers: Map<String, String>, fetch: Fetch, run: HttpRun?): Response =
        if (fetch == Fetch()) get(url, headers, run) else throw IOException("no fetch options: ${serverOf(url)}")

    fun post(url: String, headers: Map<String, String>, body: ByteArray, run: HttpRun?): Response = throw IOException("no post: ${serverOf(url)}")

    fun download(url: String, headers: Map<String, String>, run: HttpRun?, sink: (Int, ByteArray, Int) -> Boolean): Response {
        val r = get(url, headers, run)
        if (r.code !in 200..299) return r
        sink(r.code, r.body, r.body.size)
        return Response(r.code, ByteArray(0), r.headers)
    }

    fun download(url: String, headers: Map<String, String>, fetch: Fetch, run: HttpRun?, sink: (Int, ByteArray, Int) -> Boolean): Response =
        if (fetch == Fetch()) download(url, headers, run, sink) else throw IOException("no fetch options: ${serverOf(url)}")
}

class HttpRun(private val onCall: (String) -> Unit = {}) : SynchronizedObject() {
    @Volatile var cancelled = false
        private set
    private val holds = LinkedHashSet<Hold>()
    private val hooks = ArrayList<() -> Unit>()
    private val waits = HashMap<Cond, Int>()

    fun cancel() {
        val (drop, run, wake) = synchronized(this) {
            cancelled = true
            Triple(holds.toList().also { holds.clear() }, hooks.toList().also { hooks.clear() }, waits.keys.toList())
        }
        drop.forEach { it.hook() }
        run.forEach { it() }
        wake.forEach { it.signalAll() }
    }

    fun onCancel(hook: () -> Unit) {
        val now = synchronized(this) {
            if (!cancelled) hooks += hook
            cancelled
        }
        if (now) hook()
    }

    internal fun enter(c: Cond) = synchronized(this) { waits[c] = (waits[c] ?: 0) + 1 }

    internal fun leave(c: Cond) = synchronized(this) {
        val n = (waits[c] ?: 1) - 1
        if (n <= 0) waits.remove(c) else waits[c] = n
    }

    internal fun call(url: String) {
        if (cancelled) throw IOException("cancelled")
        onCall(url)
    }

    internal fun hold(onCancel: () -> Unit): Hold? = synchronized(this) {
        if (cancelled) null else Hold(this, onCancel).also { holds += it }
    }

    internal fun release(h: Hold) = synchronized(this) { holds -= h }

    internal class Hold(private val run: HttpRun, val hook: () -> Unit) {
        fun release() = run.release(this)
    }
}

class Api(
    private val http: Http,
    private val userAgent: String,
    private val gate: Gate,
    private val tries: Int = 4,
    private val backoffMs: Long = 2000,
    private val maxRetryAfterMs: Long = 60_000,
    private val jitter: () -> Double = { 0.0 },
    private val unread: Boolean = false,
) {
    constructor(
        http: Http,
        userAgent: String,
        limiter: RateLimiter,
        sleep: (Long) -> Unit,
        tries: Int = 4,
        backoffMs: Long = 2000,
        maxRetryAfterMs: Long = 60_000,
        jitter: () -> Double = { 0.0 },
        unread: Boolean = false,
    ) : this(http, userAgent, PlainGate(limiter) { ms, _ -> sleep(ms) }, tries, backoffMs, maxRetryAfterMs, jitter, unread)

    fun get(url: String, run: HttpRun?): Response? = send(url, run) { http.get(it, mapOf("User-Agent" to userAgent), run) }

    fun post(url: String, form: Map<String, String>, headers: Map<String, String>, run: HttpRun?): Response? {
        val body = form.entries.joinToString("&") { (k, v) -> formEnc(k) + "=" + formEnc(v) }.encodeToByteArray()
        return send(url, run) { http.post(it, mapOf("User-Agent" to userAgent) + headers, body, run) }
    }

    fun download(url: String, maxBytes: Int, run: HttpRun?, stop: (ByteArray, Int) -> Boolean): Response? = send(url, run) { u ->
        val out = ByteBuilder()
        val r = http.download(u, mapOf("User-Agent" to userAgent), run) { _, buf, n ->
            if (out.size() + n > maxBytes) throw HttpTooBig(maxBytes, u)
            out.write(buf, 0, n)
            !stop(out.bytes, out.size())
        }
        if (r.code in 200..299) Response(r.code, out.toByteArray(), r.headers) else r
    }

    private fun send(url: String, run: HttpRun?, call: (String) -> Response): Response? {
        val u = if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url
        val limiter = gate.limiter(u)
        repeat(tries) { attempt ->
            val wait = limiter.reserve()
            if (wait > 0) gate.pause(wait, run)
            run?.call(u)
            val r = try {
                gate.call(u, run) { call(u) }
            } catch (e: HttpTimeout) {
                e.server = serverOf(u)
                throw e
            }
            when {
                r.code in 200..299 -> return r
                r.code == 503 || r.code == 429 -> {
                    val after = r.headers["retry-after"]?.trim()?.toLongOrNull()?.times(1000)
                    if (after != null && after > maxRetryAfterMs) {
                        throw HttpBusy("retry after ${after / 1000} s: ${serverOf(u)}", serverOf(u), after)
                    }
                    limiter.backoff(((after ?: (backoffMs shl attempt)) * (1.0 + jitter())).toLong())
                }
                r.code == 401 || r.code == 403 -> throw HttpDenied(r.code, u)
                unread && r.code in 400..499 -> throw HttpUnread(r.code, u)
                r.code in 100..499 -> return null
                else -> throw HttpBusy("http ${r.code}: ${serverOf(u)}", serverOf(u))
            }
        }
        throw HttpBusy("busy after $tries tries: ${serverOf(u)}", serverOf(u))
    }

    fun json(url: String, run: HttpRun?): J? = get(url, run)?.let {
        try {
            J.parse(it.text)
        } catch (e: IllegalArgumentException) {
            throw IOException("${e.message}: ${serverOf(url)}")
        }
    }

    companion object {
        fun enc(s: String): String = Host.sys.urlEncode(s).replace("+", "%20")

        fun formEnc(s: String): String = Host.sys.urlEncode(s).replace("*", "%2A").replace("%7E", "~")
    }
}
