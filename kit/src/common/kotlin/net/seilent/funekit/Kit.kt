package net.seilent.funekit

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.flow.Flow
import net.seilent.funekit.kit.Lights
import net.seilent.funekit.kit.WordMetrics
import net.seilent.funekit.kit.art.Art
import net.seilent.funekit.kit.art.Raster
import net.seilent.funekit.kit.overlay.Tilt
import net.seilent.funekit.kit.saver.SaverGlyphs
import net.seilent.funekit.kit.saver.SaverPainter
import net.seilent.funekit.kit.saver.SaverRandom
import net.seilent.funekit.kit.saver.mv.MvPainter
import kotlin.concurrent.Volatile

interface KitHost {
    val text: KitText
    val fonts: KitFonts
    val raster: Raster
    val art: Art
    fun onMain(): Boolean
    fun saverGlyphs(fonts: FontFamily.Resolver, hanMinPx: Float): SaverGlyphs
    fun elapsedMs(): Long
    fun elapsedNs(): Long
    fun uptimeMs(): Long
    fun exclusionCapPx(density: Float): Int
    fun excludeGestures(m: Modifier): Modifier
    fun excludeGestures(m: Modifier, rect: (LayoutCoordinates) -> Rect): Modifier
    fun onTrim(block: () -> Unit) {}

    @Composable
    fun Back(enabled: Boolean, onBack: () -> Unit)

    @Composable
    fun PredictiveBack(enabled: Boolean, onBack: suspend (Flow<Unit>) -> Unit)

    @Composable
    fun BackPress(): () -> Unit = {}
}

interface KitFonts {
    val selawik: FontFamily
    val cjk: FontFamily
    val hangul: FontFamily
    val serif: FontFamily
}

internal interface KitParts {
    fun words(): WordMetrics
    fun mvPainter(smooth: Boolean): MvPainter
    fun saverPainter(): SaverPainter
    fun saverRandom(seed: Int): SaverRandom
    fun tilt(values: FloatArray): Tilt

    @Composable
    fun lights(n: Int): Lights? = null
}

object Kit {
    @Volatile
    private var installedHost: KitHost? = null

    @Volatile
    private var installedParts: KitParts? = null

    val host: KitHost
        get() = installedHost ?: throw IllegalStateException("Kit.host read before Kit.install")

    internal val parts: KitParts
        get() = installedParts ?: throw IllegalStateException("Kit.parts read before Kit.install")

    internal fun install(host: KitHost, parts: KitParts) {
        check(installedHost == null) { "Kit.install ran twice" }
        installedParts = parts
        installedHost = host
    }
}
