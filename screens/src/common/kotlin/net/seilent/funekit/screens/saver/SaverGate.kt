package net.seilent.funekit.screens.saver

import net.seilent.funekit.gen.Tok

private const val MS_PER_S = 1000f
private const val PLUGGED_AC = 1
private const val PLUGGED_WIRELESS = 4
private const val PLUGGED_DOCK = 8

internal val START_MS = (Tok.settings_saverStart * MS_PER_S).toLong()

enum class SaverMode { Off, On, Charge }

enum class KeepCharge { Off, Any, Ac, Wireless, Dock }

data class KeepOn(val charging: KeepCharge = KeepCharge.Off, val playing: Boolean = false)

data class SaverGate(
    val mode: SaverMode = SaverMode.On,
    val plugged: Int = 0,
    val offAfterMs: Long = 0L,
    val keepOn: KeepOn = KeepOn(),
    val blur: Boolean = false,
    val lyricsScene: Boolean = false,
)

fun charges(c: KeepCharge, plugged: Int): Boolean = when (c) {
    KeepCharge.Off -> false
    KeepCharge.Any -> plugged != 0
    KeepCharge.Ac -> plugged and PLUGGED_AC != 0
    KeepCharge.Wireless -> plugged and PLUGGED_WIRELESS != 0
    KeepCharge.Dock -> plugged and PLUGGED_DOCK != 0
}

fun keeps(g: SaverGate, playing: Boolean, npTop: Boolean): Boolean =
    charges(g.keepOn.charging, g.plugged) || (g.keepOn.playing && playing && npTop)

fun gateArms(g: SaverGate): Boolean = when (g.mode) {
    SaverMode.Off -> false
    SaverMode.On -> true
    SaverMode.Charge -> g.plugged != 0
}

fun offRefuses(g: SaverGate, last: Long, due: Long, kept: Boolean): Boolean =
    !kept && g.offAfterMs != 0L && last + g.offAfterMs <= due

fun saverDue(last: Long, returned: Long): Long = maxOf(last, returned) + START_MS
