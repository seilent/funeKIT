package net.seilent.funekit

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import net.seilent.funekit.core.Host
import net.seilent.funekit.core.JvmSys
import net.seilent.funekit.kit.AndroidLights
import net.seilent.funekit.kit.AndroidWords
import net.seilent.funekit.kit.Lights
import net.seilent.funekit.kit.WordMetrics
import net.seilent.funekit.kit.art.AndroidRaster
import net.seilent.funekit.kit.art.Art
import net.seilent.funekit.kit.art.Raster
import net.seilent.funekit.kit.overlay.AndroidTilt
import net.seilent.funekit.kit.overlay.Tilt
import net.seilent.funekit.kit.saver.AndroidSaverPainter
import net.seilent.funekit.kit.saver.AndroidSaverRandom
import net.seilent.funekit.kit.saver.SaverGlyphs
import net.seilent.funekit.kit.saver.SaverPainter
import net.seilent.funekit.kit.saver.SaverRandom
import net.seilent.funekit.kit.saver.SaverText
import net.seilent.funekit.kit.saver.mv.AndroidMvPainter
import net.seilent.funekit.kit.saver.mv.MvPainter

private const val MB = 1048576
private const val SHARE = 16
private const val LOW_RAM_SHARE = 32

object AndroidKit {
    fun install(app: Application) {
        Host.install(JvmSys)
        val host = AndroidHost(app)
        Kit.install(host, AndroidParts())
        app.registerComponentCallbacks(host)
    }
}

private fun budget(memoryClassMb: Int, lowRam: Boolean): Int = memoryClassMb * MB / (if (lowRam) LOW_RAM_SHARE else SHARE)

private class AndroidHost(app: Application) : KitHost, ComponentCallbacks2 {
    private val trims = ArrayList<() -> Unit>()

    override val text: KitText by lazy { AndroidText() }
    override val fonts: KitFonts by lazy { AndroidFonts() }
    override val raster: Raster by lazy { AndroidRaster() }
    override val art: Art by lazy { app.getSystemService(ActivityManager::class.java).let { Art(budget(it.memoryClass, it.isLowRamDevice)) } }

    override fun onMain(): Boolean = Looper.myLooper() == Looper.getMainLooper()

    override fun saverGlyphs(fonts: FontFamily.Resolver, hanMinPx: Float): SaverGlyphs = SaverText(fonts, hanMinPx)

    override fun elapsedMs(): Long = SystemClock.elapsedRealtime()

    override fun elapsedNs(): Long = SystemClock.elapsedRealtimeNanos()

    override fun uptimeMs(): Long = SystemClock.uptimeMillis()

    override fun exclusionCapPx(density: Float): Int = Platform.exclusionCapPx(density)

    override fun excludeGestures(m: Modifier): Modifier = m.systemGestureExclusion()

    override fun excludeGestures(m: Modifier, rect: (LayoutCoordinates) -> Rect): Modifier = m.systemGestureExclusion(rect)

    override fun onTrim(block: () -> Unit) {
        trims += block
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) trim()
    }

    override fun onLowMemory() {
        trim()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {}

    private fun trim() {
        for (b in trims.toList()) b()
    }

    @Composable
    override fun Back(enabled: Boolean, onBack: () -> Unit) {
        BackHandler(enabled, onBack)
    }

    @Composable
    override fun PredictiveBack(enabled: Boolean, onBack: suspend (Flow<Unit>) -> Unit) {
        PredictiveBackHandler(enabled) { progress -> onBack(flow { progress.collect { emit(Unit) } }) }
    }

    @Composable
    override fun BackPress(): () -> Unit {
        val d = checkNotNull(LocalOnBackPressedDispatcherOwner.current) { "BackPress needs an OnBackPressedDispatcherOwner" }.onBackPressedDispatcher
        return { d.onBackPressed() }
    }
}

private class AndroidParts : KitParts {
    private val words by lazy { AndroidWords() }

    override fun words(): WordMetrics = words

    override fun mvPainter(smooth: Boolean): MvPainter = AndroidMvPainter(smooth)

    override fun saverPainter(): SaverPainter = AndroidSaverPainter()

    override fun saverRandom(seed: Int): SaverRandom = AndroidSaverRandom(seed)

    override fun tilt(values: FloatArray): Tilt = AndroidTilt(values)

    @Composable
    override fun lights(n: Int): Lights? {
        val view = LocalView.current
        return remember(view, n) { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) AndroidLights(view, n) else null }
    }
}
