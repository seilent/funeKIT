package net.seilent.funekit.screens

import android.app.Application
import android.text.InputType
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import net.seilent.funekit.AndroidKit
import net.seilent.funekit.screens.host.TypedAsk
import net.seilent.funekit.screens.music.search.ImeInsets
import java.util.concurrent.atomic.AtomicInteger

private val sessions = AtomicInteger()

object AndroidScreens {
    val typing: Boolean get() = sessions.get() > 0

    fun install(app: Application) {
        AndroidKit.install(app)
        Screens.install(AndroidScreensHost())
    }
}

private class AndroidScreensHost : ScreensHost {
    @Composable
    override fun started(): Boolean {
        val life by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        return life.isAtLeast(Lifecycle.State.STARTED)
    }

    @Composable
    override fun resumed(): Boolean {
        val life = LocalLifecycleOwner.current.lifecycle
        val state by life.currentStateFlow.collectAsState()
        return state.isAtLeast(Lifecycle.State.RESUMED)
    }

    @Composable
    override fun WhenStarted(run: () -> Unit) {
        val life = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(life) {
            life.currentStateFlow.collect { if (it.isAtLeast(Lifecycle.State.STARTED)) run() }
        }
    }

    @Composable
    override fun OnStop(key: Any, run: () -> Unit) {
        val life = LocalLifecycleOwner.current
        DisposableEffect(key, life) {
            val stop = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) run() }
            life.lifecycle.addObserver(stop)
            onDispose {
                life.lifecycle.removeObserver(stop)
                run()
            }
        }
    }

    @Composable
    override fun OnPause(key: Any, run: () -> Unit) {
        val life = LocalLifecycleOwner.current
        DisposableEffect(key, life) {
            val pause = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) run() }
            life.lifecycle.addObserver(pause)
            onDispose { life.lifecycle.removeObserver(pause) }
        }
    }

    @Composable
    override fun frameRate(hz: Float): Modifier {
        WindowRate(LocalActivity.current?.window, hz)
        return Modifier
    }

    @Composable
    override fun KeepAwake(on: Boolean) {
        val view = LocalView.current
        DisposableEffect(view, on) {
            view.keepScreenOn = on
            onDispose { view.keepScreenOn = false }
        }
    }

    @Composable
    override fun displayHz(): () -> Float? {
        val view = LocalView.current
        return { view.display?.refreshRate }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun ime(): ImeInsets {
        val d = LocalDensity.current
        val ime = WindowInsets.ime
        val target = WindowInsets.imeAnimationTarget
        return remember(d, ime, target) { ImeInsets({ ime.getBottom(d) }, { target.getBottom(d) }) }
    }

    @Composable
    override fun rootHeight(): () -> Int {
        val root = LocalView.current.rootView
        return { root.height }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    override fun entryForm(ask: TypedAsk): PlatformTextInputInterceptor =
        object : PlatformTextInputInterceptor {
            override suspend fun interceptStartInputMethod(request: PlatformTextInputMethodRequest, nextHandler: PlatformTextInputSession): Nothing {
                sessions.incrementAndGet()
                try {
                    nextHandler.startInputMethod(
                        object : PlatformTextInputMethodRequest {
                            override fun createInputConnection(outAttributes: EditorInfo): InputConnection =
                                request.createInputConnection(outAttributes).also { editorForm(outAttributes, ask) }
                        },
                    )
                } finally {
                    sessions.decrementAndGet()
                }
            }
        }
}

@Composable
internal fun WindowRate(window: Window?, hz: Float) {
    DisposableEffect(window) {
        val was = window?.attributes?.preferredRefreshRate
        if (window != null) window.attributes = window.attributes.also { it.preferredRefreshRate = hz }
        onDispose { if (window != null && was != null) window.attributes = window.attributes.also { it.preferredRefreshRate = was } }
    }
}

private fun editorForm(info: EditorInfo, ask: TypedAsk) {
    info.inputType = if (ask.text) {
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    } else {
        InputType.TYPE_CLASS_NUMBER or
            (if ('-' in ask.extras) InputType.TYPE_NUMBER_FLAG_SIGNED else 0) or
            (if ('.' in ask.extras) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0)
    }
    info.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
}
