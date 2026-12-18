package net.seilent.funekit.screens.host

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints

@Immutable
data class Bleed(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0)

val LocalBleed = staticCompositionLocalOf { Bleed() }

val LocalScene = staticCompositionLocalOf { Bleed() }

internal val LocalSaverScene = staticCompositionLocalOf<Bleed?> { null }

fun Modifier.bleed(b: Bleed) = layout { m, c ->
    require(c.hasBoundedWidth && c.hasBoundedHeight)
    val p = m.measure(Constraints.fixed(c.maxWidth + b.left + b.right, c.maxHeight + b.top + b.bottom))
    layout(c.maxWidth, c.maxHeight) { p.place(-b.left, -b.top) }
}
