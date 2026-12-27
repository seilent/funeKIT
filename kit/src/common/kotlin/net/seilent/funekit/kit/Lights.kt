package net.seilent.funekit.kit

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntRect
import net.seilent.funekit.Kit

interface Lights {
    fun DrawScope.ready(): Boolean

    fun DrawScope.put(i: Int, box: IntRect, overlap: Boolean, level: Int, draw: DrawScope.() -> Unit)

    fun light(levels: IntArray)
}

@Composable
fun rememberLights(n: Int): Lights? = Kit.parts.lights(n)
