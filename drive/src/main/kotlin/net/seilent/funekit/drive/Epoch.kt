package net.seilent.funekit.drive

import android.os.Process
import android.util.JsonWriter
import java.io.StringWriter

internal const val PROTO = 1
internal const val SHELL_UID = 2000
internal const val NO_HOST = "no-host"
internal const val NO_SAVER = "no-saver"
internal const val GONE = "gone"
internal const val BUSY = "busy"
internal const val AWAY = "away"
internal const val UNKNOWN = "unknown"
internal const val BAD_BOUND = "bad-bound"
internal const val NOT_FOCUSED = "not-focused"
internal const val PASTE = "paste"
private const val NEVER = Long.MIN_VALUE

internal class Refusal(val code: String) : Exception(code)

internal class Change(val what: String, val to: Boolean, val at: Long)

internal class Call(val uid: Int, val bound: Bound?, val pid: Int = 0) {
    val changes = ArrayList<Change>()
}

internal fun json(body: JsonWriter.() -> Unit): String {
    val s = StringWriter()
    JsonWriter(s).use { w ->
        w.beginObject()
        w.body()
        w.endObject()
    }
    return s.toString()
}

internal fun JsonWriter.epoch(c: Call) {
    name("v").value(PROTO)
    name("uid").value(c.uid)
    name("pid").value(Process.myPid())
    name("start").value(Process.getStartUptimeMillis())
    val b = c.bound ?: return
    name("generation").value(b.generation)
    name("away").value(away(b))
    name("changes")
    beginArray()
    for (x in c.changes) {
        beginObject()
        name("what").value(x.what)
        name("to").value(x.to)
        name("at").value(x.at)
        endObject()
    }
    endArray()
    name("aways").value(Drive.aways)
    name("held").value(b.host.idle?.held == true)
    name("downs").value(Watch.downs)
}

internal fun JsonWriter.uptime(key: String, t: Long) {
    name(key)
    if (t == NEVER) nullValue() else value(t)
}

internal fun away(b: Bound): Boolean = b.host.idle?.away ?: !b.window.resumed

internal fun err(c: Call, e: String): String = json {
    name("err").value(e)
    epoch(c)
}

internal fun state(c: Call, b: Bound): String = json {
    epoch(c)
    val idle = b.host.idle
    if (idle == null) {
        name("last").nullValue()
        name("returned").nullValue()
        name("keys").nullValue()
    } else {
        name("last").value(idle.last)
        uptime("returned", idle.returned)
        name("keys")
        beginArray()
        for (k in idle.keysDown.sorted()) value(k)
        endArray()
    }
    val a = b.host.arbiter
    name("finger")
    a?.finger?.let { value(it) } ?: nullValue()
    name("live")
    val r = Watch.lastLive
    val on = a?.rootOnScreen
    if (r == null || on == null) {
        nullValue()
    } else {
        beginObject()
        name("seq").value(r.seq)
        name("at")
        beginArray()
        value((r.at.x + on.x).toDouble())
        value((r.at.y + on.y).toDouble())
        endArray()
        endObject()
    }
}
