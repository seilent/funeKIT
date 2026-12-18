package net.seilent.funekit.drive

import net.seilent.funekit.kit.saver.SaverScene
import net.seilent.funekit.kit.saver.SaverScenes

fun SaverScenes.pinNext(scene: SaverScene?) {
    val p = scene?.ordinal ?: -1
    if (p == pin) return
    pin = p
    gen++
}
