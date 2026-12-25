package net.seilent.funekit.drive

import android.content.Context
import android.os.Binder
import android.os.Bundle
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import net.seilent.funekit.kit.overlay.VolumeDrawn
import net.seilent.funekit.screens.music.nowplaying.NpDrawn
import java.util.concurrent.atomic.AtomicBoolean

private const val REPLY = "r"
private const val CALL_MS = 2000L
private const val LATE_MS = 1000L
private const val LATE = "late"
private const val FAULT = "fault"
private const val SHOWN = "shown"

object Entry {
    private val busy = AtomicBoolean(false)

    fun call(context: Context, method: String, arg: String?, extras: Bundle?): Bundle? {
        val uid = Binder.getCallingUid()
        val pid = Binder.getCallingPid()
        if (uid != SHELL_UID) return reply(json { name("err").value("drive: uid $uid refused") })
        val main = Drive.main
        if (main == null || Drive.bound == null) return reply(err(Call(uid, null), NO_HOST))
        if (!busy.compareAndSet(false, true)) return reply(err(Call(uid, null), BUSY))
        try {
            val words = arg.orEmpty().let { if (method == PASTE) it else it.trim() }
            val job = main.async { answer(uid, pid, method, words) }
            var gone = false
            val r = try {
                runBlocking {
                    withTimeoutOrNull(boundOf(method, words) + LATE_MS) {
                        val watch = launch {
                            while (alive(pid)) delay(TICK_MS)
                            gone = true
                            job.cancel()
                        }
                        try {
                            job.await()
                        } finally {
                            watch.cancel()
                        }
                    }
                }
            } catch (e: CancellationException) {
                null
            } catch (e: Throwable) {
                err(Call(uid, null), "$FAULT ${e.javaClass.simpleName}")
            }
            if (r == null) job.cancel()
            return reply(r ?: err(Call(uid, null), if (gone) GONE else LATE))
        } finally {
            busy.set(false)
        }
    }

    internal fun alive(pid: Int): Boolean = try {
        Os.kill(pid, 0)
        true
    } catch (e: ErrnoException) {
        e.errno != OsConstants.ESRCH
    }

    private fun reply(r: String): Bundle = Bundle().apply { putString(REPLY, r) }

    private fun boundOf(method: String, words: String): Long {
        val t = words.split(' ').filter { it.isNotEmpty() }
        val n = when (method) {
            "wait" -> t.lastOrNull()?.toLongOrNull()
            "resolved" -> t.getOrNull(1)?.toLongOrNull()
            "aim" -> t.firstOrNull { it.startsWith(RISE) }?.removePrefix(RISE)?.toLongOrNull()?.let { it + CALL_MS }
            else -> null
        }
        return n?.coerceIn(0L, MAX_WAIT) ?: CALL_MS
    }

    private suspend fun answer(uid: Int, pid: Int, method: String, words: String): String {
        val b = Drive.bound
        val c = Call(uid, b, pid)
        if (b == null) return err(c, NO_HOST)
        Drive.nextStep()
        return try {
            Watch.hook(b.host.arbiter)
            b.host.music?.let { if (it.volDrawn == null) it.volDrawn = VolumeDrawn() }
            b.host.music?.let { if (it.npDrawn == null) it.npDrawn = NpDrawn() }
            val r = coroutineScope {
                val track = launch { changes(b, c) }
                try {
                    run(c, b, method, words)
                } finally {
                    track.cancel()
                }
            }
            if (Drive.bound !== b) err(c, GONE) else r
        } catch (e: Refusal) {
            err(c, e.code)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            err(c, "$FAULT ${e.javaClass.simpleName}")
        }
    }

    private suspend fun run(c: Call, b: Bound, method: String, words: String): String = when (method) {
        "state" -> state(c, b)
        "describe" -> describeReply(c, b)
        "typing" -> typing(c, b)
        PASTE -> paste(c, b, words)
        "keys" -> keysReply(c, b)
        "tree" -> tree(c, b, words)
        "wait" -> waitReply(c, b, words)
        "trace" -> Trace.call(c, words)
        "plate" -> Plate.call(c, b, words)
        "aim" -> Aims.aim(c, b, words)
        "resolved" -> Watch.resolved(c, words)
        "saver" -> saverPin(c, b, words)
        else -> err(c, "$UNKNOWN $method")
    }

    private suspend fun changes(b: Bound, c: Call) {
        val i = b.host.idle ?: return
        var away = i.away
        var shown = i.shown
        snapshotFlow { i.away to i.shown }.collect { (a, s) ->
            val t = SystemClock.uptimeMillis()
            if (a != away) c.changes += Change(AWAY, a, t)
            if (s != shown) c.changes += Change(SHOWN, s, t)
            away = a
            shown = s
        }
    }
}
