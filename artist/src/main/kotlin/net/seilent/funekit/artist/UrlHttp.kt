package net.seilent.funekit.artist

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.PushbackInputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URISyntaxException
import java.util.zip.GZIPInputStream

class UrlHttp(private val maxBytes: Int = 16 shl 20, private val timeoutMs: Int = 15_000) : Http {
    override fun get(url: String, headers: Map<String, String>, run: HttpRun?): Response = send(url, headers, null, Fetch(), run)

    override fun get(url: String, headers: Map<String, String>, fetch: Fetch, run: HttpRun?): Response = send(url, headers, null, fetch, run)

    override fun post(url: String, headers: Map<String, String>, body: ByteArray, run: HttpRun?): Response = send(url, headers, body, Fetch(), run)

    override fun download(url: String, headers: Map<String, String>, run: HttpRun?, sink: (Int, ByteArray, Int) -> Boolean): Response = send(url, headers, null, Fetch(), run, sink)

    override fun download(url: String, headers: Map<String, String>, fetch: Fetch, run: HttpRun?, sink: (Int, ByteArray, Int) -> Boolean): Response = send(url, headers, null, fetch, run, sink)

    private fun send(url: String, headers: Map<String, String>, body: ByteArray?, fetch: Fetch, run: HttpRun?, sink: ((Int, ByteArray, Int) -> Boolean)? = null): Response {
        val cap = fetch.maxBytes
        val accept = headers.entries.firstOrNull { it.key.equals("Accept-Encoding", ignoreCase = true) }?.value
        require(cap == null || accept == null || accept == "identity") { "Accept-Encoding $accept on a capped call: ${serverOf(url)}" }
        val limit = cap ?: maxBytes
        val c = open(uriOf(url))
        val hold = if (run == null) null else run.hold { c.disconnect() } ?: throw IOException("cancelled")
        var connected = false
        try {
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.instanceFollowRedirects = fetch.redirects
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (cap != null && accept == null) c.setRequestProperty("Accept-Encoding", "gzip")
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setFixedLengthStreamingMode(body.size)
            }
            if (run?.cancelled == true) throw IOException("cancelled")
            c.connect()
            connected = true
            if (body != null) c.outputStream.use { it.write(body) }
            val code = c.responseCode
            val encoding = if (cap == null) null else c.contentEncoding?.lowercase()
            if (encoding != null && encoding != "gzip" && encoding != "identity") throw IOException("content encoding $encoding: ${serverOf(url)}")
            var inflated = false
            val out = ByteArrayOutputStream()
            var given = 0L
            (if (code >= 400) c.errorStream else c.inputStream)?.use { raw ->
                val stream = if (encoding == "gzip" && code != 204 && code != 304) {
                    val peek = PushbackInputStream(raw, 1)
                    val first = peek.read()
                    if (first >= 0) peek.unread(first)
                    inflated = first >= 0
                    if (inflated) GZIPInputStream(peek) else peek
                } else {
                    raw
                }
                stream.use { input ->
                    val buf = ByteArray(16384)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (sink != null && code in 200..299) {
                            if (run?.cancelled == true) throw IOException("cancelled")
                            if (cap != null && given + n > cap) throw HttpTooBig(cap, url)
                            given += n
                            if (!sink(code, buf, n)) break
                            continue
                        }
                        if (out.size() + n > limit) throw HttpTooBig(limit, url)
                        out.write(buf, 0, n)
                    }
                }
            }
            val h = c.headerFields.filterKeys { it != null }.mapKeys { it.key.lowercase() }.mapValues { it.value.firstOrNull() ?: "" }
            if (run?.cancelled == true) throw IOException("cancelled")
            return Response(code, out.toByteArray(), if (inflated) h - "content-encoding" - "content-length" else h)
        } catch (e: SocketTimeoutException) {
            throw if (connected) HttpTimeout() else e
        } finally {
            hold?.release()
            c.disconnect()
        }
    }

    private fun uriOf(url: String): URI = try {
        URI(url)
    } catch (e: URISyntaxException) {
        throw IOException("bad url: ${e.reason} at ${e.index}")
    }

    companion object {
        @Volatile var open: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection }
    }
}
