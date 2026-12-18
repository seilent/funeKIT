package net.seilent.funekit.drive

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.seilent.funekit.kit.saver.SaverScene

private const val PIN = "pin"
private const val LAPSE_MS = 1000L

private var lapse: Job? = null

internal fun saverPin(c: Call, b: Bound, words: String): String {
    val w = words.split(' ').filter { it.isNotEmpty() }
    if (w.size != 2 || w[0] != PIN) throw Refusal("$UNKNOWN saver $words")
    val scene = if (w[1] == NONE) null else SaverScene.entries.firstOrNull { it.name == w[1] } ?: throw Refusal("$UNKNOWN saver $words")
    val m = b.host.music ?: throw Refusal(NO_SAVER)
    (m.saverPinner() ?: throw Refusal(NO_SAVER))(scene)
    lapse?.cancel()
    lapse = if (scene == null || c.pid <= 0) null else Drive.main?.launch {
        while (Entry.alive(c.pid)) delay(LAPSE_MS)
        m.saverPinner()?.invoke(null)
    }
    return json {
        epoch(c)
        name(PIN).value(read(m).saverPin)
    }
}
