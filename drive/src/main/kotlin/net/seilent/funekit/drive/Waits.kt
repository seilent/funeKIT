package net.seilent.funekit.drive

import android.os.SystemClock
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.withTimeoutOrNull
import net.seilent.funekit.kit.saver.SaverScene
import net.seilent.funekit.kit.saver.SaverStage
import net.seilent.funekit.kit.stack.Phase
import net.seilent.funekit.screens.host.MusicRead
import net.seilent.funekit.screens.host.entryIs
import net.seilent.funekit.screens.music.nowplaying.NP_ID
import kotlin.io.encoding.Base64

internal const val MAX_WAIT = 120_000L
internal const val TICK_MS = 50L
internal const val STILL = 2
private const val REST = "rest"
private const val VALUE = "value "
private const val SETTING = "setting "
private const val RING = "$NP_ID/ring/"
private const val LIT = ":on"
private const val UNLIT = ":off"
private const val MET = "met"
private const val TIMEOUT = "timeout"
private const val OPEN = "open"
private const val CLOSED = "closed"
private const val SHOWN = "shown"
private const val HIDDEN = "hidden"
private const val ENTRY_TEXT = "entryText"
private const val SAME = "same"
private const val DIFFERS = "differs"

internal suspend fun tick() {
    withTimeoutOrNull(TICK_MS) { withFrameMillis { } }
    Drive.nextStep()
}

internal fun calm(b: Bound, after: Int?, rising: Boolean = false): Boolean {
    val h = b.host
    val s = h.stack
    if (s != null && (s.phase != Phase.Rest || !rising && s.moving || s.due || s.armed)) return false
    if (h.gate?.drained == false) return false
    if (h.arbiter?.finger == true || h.arbiter?.listsIdle == false) return false
    if (h.music?.pivotMoving == true) return false
    if (h.home?.panning(SystemClock.uptimeMillis()) == true) return false
    return after == null || Watch.ended(after)
}

internal class Still(private val b: Bound, private val after: Int?) {
    private var last: List<Pair<String, Rect>>? = null
    private var same = 0

    fun step(): Boolean {
        val m = marks(b)
        same = if (calm(b, after) && m == last) same + 1 else 0
        last = m
        return same >= STILL
    }
}

private class Cond(val key: String, var value: String)

private class Ask(val conds: List<Cond>, val after: Int?, val bound: Long)

private fun parse(words: String): Ask {
    val t = words.split(' ').filter { it.isNotEmpty() }.toMutableList()
    val bound = t.lastOrNull()?.takeIf { w -> w.all { it.isDigit() } }?.let {
        t.removeAt(t.lastIndex)
        it.toLongOrNull()
    } ?: throw Refusal("$UNKNOWN bound")
    var after: Int? = null
    val conds = ArrayList<Cond>()
    var i = 0
    while (i < t.size) {
        val w = t[i++]
        when {
            w.startsWith(AFTER) -> after = w.removePrefix(AFTER).toIntOrNull() ?: throw Refusal("$UNKNOWN $w")
            w == REST -> conds += Cond(REST, "")
            w == VALUE.trim() || w == SETTING.trim() -> {
                val e = t.getOrNull(i++) ?: throw Refusal("$UNKNOWN $w")
                val k = e.substringBefore('=', "")
                if (k.isEmpty()) throw Refusal("$UNKNOWN $w $e")
                conds += Cond("$w $k", e.substringAfter('='))
            }
            w.indexOfAny(charArrayOf('=', '>')) > 0 -> {
                val at = w.indexOfAny(charArrayOf('=', '>'))
                val k = if (w[at] == '>') w.substring(0, at + 1) else w.substring(0, at)
                conds += Cond(k, w.substring(at + 1))
            }
            else -> conds.lastOrNull()?.takeIf { it.key != REST }?.let { it.value += " $w" } ?: throw Refusal("$UNKNOWN $w")
        }
    }
    if (conds.isEmpty() && after == null) throw Refusal("$UNKNOWN wait")
    if (bound > MAX_WAIT) throw Refusal(BAD_BOUND)
    conds.firstOrNull { !fits(it.key, it.value) }?.let { throw Refusal("$UNKNOWN ${it.key}${if (it.key.endsWith('>')) "" else "="}${it.value}") }
    return Ask(conds, after, bound)
}

private fun fits(k: String, v: String): Boolean = when {
    k.endsWith('>') -> v.toLongOrNull() != null
    k == "keys" -> v.split(',').all { it.toIntOrNull() != null }
    k == "saverScene" -> SaverScene.entries.any { it.name == v }
    k == "saverStage" -> SaverStage.entries.any { it.name.lowercase() == v }
    k == "npTrack" -> v.toLongOrNull()?.toString() == v
    k == "volumeLevel" -> v.toIntOrNull()?.toString() == v
    k.startsWith(RING) -> v.endsWith(LIT) || v.endsWith(UNLIT)
    else -> true
}

private class WaitLook(private val b: Bound) {
    val music: MusicRead? by lazy(LazyThreadSafetyMode.NONE) { b.host.music?.let(::read) }
    val nodes: List<Node> by lazy(LazyThreadSafetyMode.NONE) { nodes(b) }
    val frame: Frame? by lazy(LazyThreadSafetyMode.NONE) { b.window.root?.let(::Frame) }
    val settings: Map<String, String> by lazy(LazyThreadSafetyMode.NONE) { b.host.settings() }
}

private fun valueOf(b: Bound, l: WaitLook, c: Cond, rest: Boolean): Pair<Boolean, String?> {
    val h = b.host
    val k = c.key
    val v = c.value
    fun eq(x: String?) = (x == v) to x
    return when {
        k == REST -> rest to rest.toString()
        k == "screen" -> eq(h.screen(h.stack?.top))
        k == "page" -> eq(l.music?.page ?: h.screen(h.stack?.top))
        k == "pivot" -> eq(l.music?.pivot)
        k == "sheet" -> {
            val s = sheetOf(b)
            val now = s?.title ?: NONE
            (if (v == NONE) s == null else s != null && s.title.equals(v, ignoreCase = true)) to now
        }
        k == "line" -> {
            val now = sheetOf(b)?.lines?.firstOrNull()?.text
            (if (v == NONE) now == null else now != null && now.equals(v, ignoreCase = true)) to (now ?: NONE)
        }
        k == "search" -> eq(if (l.music?.searchOpen == true) OPEN else CLOSED)
        k == "ime" -> eq(if (l.frame?.imeShown == true) SHOWN else HIDDEN)
        k == "np" -> eq(if (l.music?.page == NP_ID) OPEN else CLOSED)
        k == "npArt" -> eq(l.music?.npArt)
        k == "npTrack" -> eq(l.music?.npTrack?.toString())
        k == "saverGround" -> eq(l.music?.saverGround)
        k == "saverScene" -> eq(l.music?.saverScene)
        k == "saverStage" -> eq(l.music?.saverStage)
        k == "saverSlotWant" -> eq((l.music?.saverSlotWant == true).toString())
        k == "npIdle" -> eq(l.music?.npIdle)
        k == "npLyrics" -> eq(l.music?.npLyrics)
        k == "player" -> eq(l.music?.player)
        k == "overlay" -> eq(l.music?.overlay)
        k == "volumeRest" -> eq((l.music?.volumeRest == true).toString())
        k == "volumeLinesRest" -> eq((l.music?.volumeLines?.rest == true).toString())
        k == "volumeSeek" -> eq((l.music?.volumeSeek == true).toString())
        k == "volumeLevel" -> eq(l.music?.volumeLevel?.toString())
        k == "finger" -> eq(h.arbiter?.finger?.toString())
        k == "keys" -> h.idle?.keysDown.let { d -> (d != null && v.split(',').none { it.toInt() in d }) to d?.sorted()?.joinToString(",")?.ifEmpty { NONE } }
        k == "library" -> eq(l.music?.library)
        k == ENTRY_TEXT -> {
            val want = runCatching { Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(v).decodeToString(throwOnInvalidSequence = true) }.getOrNull() ?: throw Refusal("$UNKNOWN $k=$v")
            val now = h.music?.entryIs(want)
            (now == true) to when (now) {
                null -> NONE
                true -> SAME
                false -> DIFFERS
            }
        }
        k == SHOWN -> l.frame.let { f -> (f != null && shown(f, l.nodes, v)) to null }
        k == "returned>" -> h.idle?.returned?.takeIf { it != Long.MIN_VALUE }.let { r -> (r != null && v.toLongOrNull()?.let { r > it } == true) to r?.toString() }
        k == "last>" -> h.idle?.last.let { r -> (r != null && v.toLongOrNull()?.let { r > it } == true) to r?.toString() }
        k == "saverSceneMs>" -> l.music?.saverSceneMs.let { r -> (r != null && v.toLongOrNull()?.let { r > it } == true) to r?.toString() }
        k == "saverTook>" -> l.music?.saverTook.let { r -> (r != null && v.toLongOrNull()?.let { r > it } == true) to r?.toString() }
        k.startsWith(VALUE) -> {
            val id = k.removePrefix(VALUE)
            eq(l.music?.rows?.firstOrNull { it.id == id }?.value ?: b.own().firstOrNull { it.id == id }?.value)
        }
        k.startsWith(SETTING) -> eq(l.settings[k.removePrefix(SETTING)])
        k.startsWith(RING) -> eq(l.music?.npRings?.firstOrNull { it.id == k }?.let { it.glyph + if (it.lit) LIT else UNLIT })
        else -> throw Refusal("$UNKNOWN $k")
    }
}

internal suspend fun waitReply(c: Call, b: Bound, words: String): String {
    val q = parse(words)
    val still = Still(b, q.after)
    var values: List<Pair<String, String?>> = emptyList()
    var at = SystemClock.uptimeMillis()
    fun step(): String? {
        if (Drive.bound !== b) throw Refusal(GONE)
        val now = SystemClock.uptimeMillis()
        at = now
        if (away(b)) return AWAY
        val rest = still.step()
        val l = WaitLook(b)
        val read = q.conds.map { valueOf(b, l, it, rest) }
        values = q.conds.zip(read) { cd, r -> cd.key to r.second }
        val ended = q.after == null || Watch.ended(q.after)
        return if (ended && read.all { it.first }) MET else null
    }
    val end = step() ?: withTimeoutOrNull(q.bound) {
        var e: String? = null
        while (e == null) {
            tick()
            e = step()
        }
        e
    } ?: TIMEOUT.also { at = SystemClock.uptimeMillis() }
    return json {
        epoch(c)
        name("end").value(end)
        name("at").value(at)
        name("value")
        beginObject()
        for ((k, v) in values) name(k).value(v)
        endObject()
    }
}
