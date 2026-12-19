package net.seilent.funekit.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import net.seilent.funekit.screens.host.TypedAsk
import net.seilent.funekit.screens.music.search.ImeInsets
import kotlin.concurrent.Volatile

internal interface ScreensHost {
    @Composable
    fun started(): Boolean

    @Composable
    fun resumed(): Boolean

    @Composable
    fun WhenStarted(run: () -> Unit)

    @Composable
    fun OnStop(key: Any, run: () -> Unit)

    @Composable
    fun OnPause(key: Any, run: () -> Unit)

    @Composable
    fun frameRate(hz: Float): Modifier

    @Composable
    fun KeepAwake(on: Boolean)

    @Composable
    fun displayHz(): () -> Float?

    @Composable
    fun ime(): ImeInsets

    @Composable
    fun rootHeight(): () -> Int

    @OptIn(ExperimentalComposeUiApi::class)
    fun entryForm(ask: TypedAsk): PlatformTextInputInterceptor
}

internal object Screens {
    @Volatile
    private var installed: ScreensHost? = null

    val host: ScreensHost
        get() = installed ?: throw IllegalStateException("Screens.host read before Screens.install")

    fun install(h: ScreensHost) {
        check(installed == null) { "Screens.install ran twice" }
        installed = h
    }
}
