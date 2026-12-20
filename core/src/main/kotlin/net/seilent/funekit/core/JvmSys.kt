package net.seilent.funekit.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.StringReader
import java.io.StringWriter
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.Normalizer
import java.time.ZoneId
import java.util.Properties
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import kotlin.io.encoding.Base64

private const val DAY_S = 86_400L
private const val MS_PER_S = 1_000

object JvmSys : Sys {
    override val files: Files = JvmFiles

    override fun nowMs() = System.currentTimeMillis()

    override fun monoMs() = System.nanoTime() / 1_000_000

    override fun sleep(ms: Long) = Thread.sleep(ms)

    override fun waiter(): Waiter = LockWaiter()

    override fun thread(name: String, run: () -> Unit) = Thread(run, name).start()

    override fun interrupted(t: Throwable) = t is InterruptedException

    override fun outOfMemory(t: Throwable) = t is OutOfMemoryError

    override fun crc32(b: ByteArray, off: Int, len: Int) = CRC32().apply { update(b, off, len) }.value

    override fun digest(d: Digest, b: ByteArray): ByteArray = MessageDigest.getInstance(
        when (d) {
            Digest.MD5 -> "MD5"
            Digest.SHA1 -> "SHA-1"
            Digest.SHA256 -> "SHA-256"
        },
    ).digest(b)

    override fun normalize(s: String, form: Norm): String = Normalizer.normalize(
        s,
        when (form) {
            Norm.NFC -> Normalizer.Form.NFC
            Norm.NFD -> Normalizer.Form.NFD
            Norm.NFKC -> Normalizer.Form.NFKC
            Norm.NFKD -> Normalizer.Form.NFKD
        },
    )

    override fun charType(cp: Int) = Character.getType(cp)

    override fun script(cp: Int) = Character.UnicodeScript.of(cp).ordinal

    override fun scriptId(s: Script) = Character.UnicodeScript.valueOf(s.name).ordinal

    override fun isDigit(cp: Int) = Character.isDigit(cp)

    override fun urlEncode(s: String): String = URLEncoder.encode(s, "UTF-8")

    override fun urlDecode(s: String): String = URLDecoder.decode(s, "UTF-8")

    override fun uri(text: String): Uri? = try {
        URI(text).let { Uri(text, it.host, it.rawPath) }
    } catch (e: URISyntaxException) {
        null
    } catch (e: NumberFormatException) {
        null
    }

    override fun base64UrlDecode(s: String): ByteArray = Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(s)

    override fun zone(): Zone = TzZone(TimeZone.getDefault())

    override fun loadProps(text: String): Map<String, String> {
        val p = Properties().apply { load(StringReader(text)) }
        return p.stringPropertyNames().associateWith { p.getProperty(it) }
    }

    override fun storeProps(p: Map<String, String>): String {
        val props = Properties()
        for ((k, v) in p) props.setProperty(k, v)
        return StringWriter().also { props.store(it, null) }.toString()
    }

    override fun deflate(b: ByteArray): ByteArray = ByteArrayOutputStream().also { DeflaterOutputStream(it).use { z -> z.write(b) } }.toByteArray()

    override fun radians(deg: Double) = Math.toRadians(deg)

    override fun degrees(rad: Double) = Math.toDegrees(rad)
}

class JvmZone(val id: ZoneId) : Zone by TzZone(TimeZone.getTimeZone(id))

internal class TzZone(private val tz: TimeZone) : Zone {
    private fun offsetAt(s: Long) = tz.getOffset(s * MS_PER_S) / MS_PER_S

    private fun valid(localS: Long, o: Int) = offsetAt(localS - o) == o

    override fun localToEpochS(localS: Long): Long {
        val b = offsetAt(localS - DAY_S)
        val a = offsetAt(localS + DAY_S)
        return if (valid(localS, b) || !valid(localS, a)) localS - b else localS - a
    }

    override fun validOffsetsS(localS: Long): List<Int> {
        val b = offsetAt(localS - DAY_S)
        val a = offsetAt(localS + DAY_S)
        return (if (a == b) listOf(b) else listOf(b, a)).filter { valid(localS, it) }
    }
}

private object JvmFiles : Files {
    override fun isFile(path: String) = File(path).isFile

    override fun isDir(path: String) = File(path).isDirectory

    override fun read(path: String) = File(path).readBytes()

    override fun writeSynced(path: String, b: ByteArray) {
        open(path, false).use { o ->
            o.write(b)
            try {
                o.fd.sync()
            } catch (e: IOException) {
                throw SyncFailed("sync ${File(path).name}", e)
            }
        }
    }

    override fun appendSynced(path: String, b: ByteArray) {
        val out = open(path, true)
        try {
            out.write(b)
        } catch (e: IOException) {
            runCatching { out.close() }
            throw e
        }
        try {
            out.use { it.fd.sync() }
        } catch (e: IOException) {
            throw SyncFailed("sync ${File(path).name}", e)
        }
    }

    private fun open(path: String, append: Boolean): FileOutputStream = try {
        FileOutputStream(path, append)
    } catch (e: IOException) {
        throw OpenFailed("open ${File(path).name}", e)
    }

    override fun delete(path: String) = File(path).delete()

    override fun list(path: String) = File(path).list()?.toList() ?: emptyList()

    override fun mkdirs(path: String) = File(path).mkdirs()

    override fun length(path: String) = File(path).length()

    override fun lastModified(path: String) = File(path).lastModified()

    override fun rename(from: String, to: String) = File(from).renameTo(File(to))
}

private class LockWaiter : Waiter {
    private val lock = ReentrantLock()
    private val signal = lock.newCondition()

    override fun await(untilMono: Long?, done: () -> Boolean): Boolean {
        lock.lockInterruptibly()
        try {
            while (true) {
                if (done()) return true
                if (untilMono == null) {
                    signal.await()
                } else {
                    val left = untilMono - JvmSys.monoMs()
                    if (left <= 0) return false
                    signal.await(left, TimeUnit.MILLISECONDS)
                }
            }
        } finally {
            lock.unlock()
        }
    }

    override fun signalAll() {
        lock.lock()
        try {
            signal.signalAll()
        } finally {
            lock.unlock()
        }
    }
}
