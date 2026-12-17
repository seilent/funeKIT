package net.seilent.funekit.screens.host

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import net.seilent.funekit.Dpi
import net.seilent.funekit.FuneTheme
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Platform
import net.seilent.funekit.Scale
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.dropped
import net.seilent.funekit.kit.hostGround
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.nowplaying.NpSplit
import net.seilent.funekit.screens.posture.Fold
import net.seilent.funekit.screens.posture.rememberPosture

private const val NO_SDK = 0
private val NONE = Insets(0, 0, 0, 0)

fun canvas(widthPx: Int, heightPx: Int, dpi: Dpi?) = Window(widthPx, heightPx, NO_SDK, NONE, NONE, NONE, NONE, NONE, dpi)

@Immutable
class Fit(val scale: Scale, private val canvasW: Int, val box: Scale = scale) {
    fun bleed(b: Bleed) = Bleed(b.left + scale.left, b.top + scale.headerDrop, b.right + canvasW - scale.left - scale.widthPx, b.bottom)
}

@Immutable
class Fits(widthPx: Int, heightPx: Int, dpi: Dpi?, headerDrop: Int) {
    val window = canvas(widthPx, heightPx, dpi)
    val home = Fit(scale(window, Nav.None, Surface.Home, wide = true), widthPx)
    val boxPage = Fit(scale(window, Nav.None, Surface.Page, wide = true), widthPx)
    val page = Fit(boxPage.scale.dropped(headerDrop), widthPx, boxPage.scale)
    val np = Fit(scale(window, Nav.None, Surface.NowPlaying, wide = true), widthPx)
}

@Composable
fun rememberFits(widthPx: Int, heightPx: Int, headerDrop: Int): Fits {
    val activity = LocalActivity.current
    val config = LocalConfiguration.current
    val dpi = remember(activity, config) { activity?.let { Platform.dpi(it) } }
    return remember(widthPx, heightPx, dpi?.x, dpi?.y, dpi?.stable, dpi?.modeW, dpi?.modeH, dpi?.modeSizes, dpi?.logicalW, dpi?.logicalH, headerDrop) {
        Fits(widthPx, heightPx, dpi, headerDrop)
    }
}

private fun growOf(bleed: Bleed, kept: Bleed, np: Scale, w: Int) = Bleed(
    if (np.left == 0) maxOf(0, bleed.left - kept.left) else 0,
    maxOf(0, bleed.top - kept.top),
    if (np.left + np.widthPx == w) maxOf(0, bleed.right - kept.right) else 0,
    maxOf(0, bleed.bottom - kept.bottom),
)

private fun spanOf(bleed: Bleed, kept: Bleed, scene: Bleed, np: Scale, w: Int): Bleed {
    require(np.left != 0 || maxOf(0, bleed.left - kept.left) >= maxOf(0, bleed.left - scene.left)) { "saver rect keeps out more than scene on the left" }
    require(np.left + np.widthPx != w || maxOf(0, bleed.right - kept.right) >= maxOf(0, bleed.right - scene.right)) { "saver rect keeps out more than scene on the right" }
    require(maxOf(0, bleed.top - kept.top) >= maxOf(0, bleed.top - scene.top)) { "saver rect keeps out more than scene at the top" }
    require(maxOf(0, bleed.bottom - kept.bottom) >= maxOf(0, bleed.bottom - scene.bottom)) { "saver rect keeps out more than scene at the bottom" }
    return Bleed(
        np.left + maxOf(0, bleed.left - kept.left),
        maxOf(0, bleed.top - kept.top),
        w - np.left - np.widthPx + maxOf(0, bleed.right - kept.right),
        maxOf(0, bleed.bottom - kept.bottom),
    )
}

@Composable
fun HostBox(
    modifier: Modifier = Modifier,
    edges: () -> Bleed,
    scene: () -> Bleed = edges,
    headerDrop: Int = 0,
    saver: (() -> Bleed)? = null,
    content: @Composable (fits: Fits, bleed: Bleed, split: NpSplit?) -> Unit,
) {
    val fold = (LocalActivity.current as? ComponentActivity)?.let { rememberPosture(it).value }
    val inset = Modifier.layout { m, c ->
        val e = edges()
        val x = e.left + e.right
        val y = e.top + e.bottom
        val p = m.measure(c.offset(-x, -y))
        layout(c.constrainWidth(p.width + x), c.constrainHeight(p.height + y)) { p.place(e.left, e.top) }
    }
    BoxWithConstraints(Modifier.fillMaxSize().then(modifier).hostGround().then(inset)) {
        val bleed = edges()
        val kept = scene()
        val saverKept = saver?.invoke()
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val fits = rememberFits(w, h, headerDrop)
        val at = fold?.let { Fold(it.top - bleed.top, it.bottom - bleed.top) }
        val split = remember(w, h, at) { at?.let { NpSplit.of(fits.window, Nav.None, it, fits.page.scale.left) } }
        val np = fits.np.scale
        val grow = growOf(bleed, kept, np, w)
        val saverGrow = saverKept?.let { spanOf(bleed, it, kept, np, w) } ?: grow
        FuneTheme(fits.boxPage.scale) {
            CompositionLocalProvider(LocalFit provides fits.boxPage, LocalBleed provides fits.boxPage.bleed(bleed), LocalScene provides grow, LocalSaverScene provides saverGrow) {
                content(fits, bleed, split)
            }
        }
    }
}

@Composable
fun InFit(f: Fit, bleed: Bleed, content: @Composable () -> Unit) {
    val outer = LocalFit.current?.scale
    val x = f.scale.left - (outer?.left ?: 0)
    val y = f.scale.headerDrop - (outer?.headerDrop ?: 0)
    Box(
        Modifier.fillMaxSize().layout { m, c ->
            val p = m.measure(Constraints.fixed(f.scale.widthPx, f.scale.heightPx))
            layout(c.maxWidth, c.maxHeight) { p.place(x, y) }
        },
    ) {
        CompositionLocalProvider(LocalFit provides f, LocalBleed provides f.bleed(bleed), content = content)
    }
}

val LocalFit = staticCompositionLocalOf<Fit?> { null }
