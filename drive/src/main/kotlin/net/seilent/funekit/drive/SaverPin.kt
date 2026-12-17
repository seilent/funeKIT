package net.seilent.funekit.drive

import net.seilent.funekit.kit.saver.SaverScene
import net.seilent.funekit.screens.host.saverPinner

private const val PIN = "pin"

internal fun saverPin(c: Call, b: Bound, words: String): String {
    val w = words.split(' ').filter { it.isNotEmpty() }
    if (w.size != 2 || w[0] != PIN) throw Refusal("$UNKNOWN saver $words")
    val scene = if (w[1] == NONE) null else SaverScene.entries.firstOrNull { it.name == w[1] } ?: throw Refusal("$UNKNOWN saver $words")
    val m = b.host.music ?: throw Refusal(NO_SAVER)
    (m.saverPinner() ?: throw Refusal(NO_SAVER))(scene)
    return json {
        epoch(c)
        name(PIN).value(read(m).saverPin)
    }
}
