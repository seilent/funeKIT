package net.seilent.funekit.screens.saver

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

fun screenOffAfter(c: Context): Long {
    val v = Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 0)
    return if (v <= 0 || v == Int.MAX_VALUE) 0L else v.toLong()
}

@Composable
fun rememberScreenOffAfter(): Long {
    val context = LocalContext.current
    var ms by remember(context) { mutableLongStateOf(screenOffAfter(context)) }
    DisposableEffect(context) {
        val o = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(self: Boolean) {
                ms = screenOffAfter(context)
            }
        }
        context.contentResolver.registerContentObserver(Settings.System.getUriFor(Settings.System.SCREEN_OFF_TIMEOUT), false, o)
        onDispose { context.contentResolver.unregisterContentObserver(o) }
    }
    return ms
}
