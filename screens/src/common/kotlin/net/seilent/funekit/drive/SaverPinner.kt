package net.seilent.funekit.drive

import net.seilent.funekit.kit.saver.SaverScene
import net.seilent.funekit.screens.host.MusicHost

fun MusicHost<*>.saverPinner(): ((SaverScene?) -> Unit)? = saver.scenes?.let { it::pinNext }
