package net.seilent.funekit.screens.host

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.stack.KeyAction
import net.seilent.funekit.kit.stack.TouchAction

private const val MS_PER_S = 1000f

internal val RETURN_MS = (Tok.settings_npReturn * MS_PER_S).toLong()

class IdleClock(now0: Long) {
    var last = now0
        private set
    internal var leadStamps by mutableIntStateOf(0)
        private set
    internal var leading = false
    var returned by mutableLongStateOf(Long.MIN_VALUE)
        private set
    var held by mutableStateOf(false)
        private set
    var away by mutableStateOf(true)
        private set
    var shown by mutableStateOf(false)
        private set
    var spent by mutableStateOf(false)
        private set
    internal var onDown: () -> Unit = {}
    internal var onScreen: (Boolean) -> Unit = {}
    private var finger = false
    private val keys = HashSet<Int>()
    val keysDown: Set<Int> get() = keys
    private val holds = HashSet<HostHold>()
    private var live = false
    private var focused = true
    internal var lit = true
        private set

    fun touch(action: Int, now: Long) {
        when (action) {
            TouchAction.DOWN -> {
                finger = true
                onDown()
            }
            TouchAction.UP, TouchAction.CANCEL -> finger = false
        }
        fold()
        stamp(now)
    }

    fun key(action: Int, code: Int, now: Long) {
        when (action) {
            KeyAction.DOWN -> keys += code
            KeyAction.UP -> keys -= code
        }
        stamp(now)
    }

    fun moved(now: Long) = stamp(now)

    fun focus(on: Boolean, now: Long) {
        focused = on
        turn(on, now)
    }

    fun resumed(on: Boolean, now: Long) {
        live = on
        turn(on, now)
    }

    fun screen(on: Boolean, now: Long) {
        lit = on
        turn(on, now)
        onScreen(on)
    }

    fun stamp(now: Long) {
        last = now
        spent = false
        if (leading) leadStamps++
    }

    internal fun returnedAt(now: Long) {
        returned = now
        spent = true
    }

    internal fun hold(): HostHold {
        val h = HostHold()
        holds += h
        fold()
        return h
    }

    private fun turn(on: Boolean, now: Long) {
        away = !live || !focused || !lit
        shown = live && lit
        if (away) {
            finger = false
            keys.clear()
            fold()
        }
        if (on) stamp(now)
    }

    private fun fold() {
        held = finger || holds.isNotEmpty()
    }

    internal inner class HostHold {
        internal fun release(now: Long) {
            if (!holds.remove(this)) return
            stamp(now)
            fold()
        }
    }
}

@Composable
fun IdleHold(clock: IdleClock?, on: Boolean, now: () -> Long) {
    val at = rememberUpdatedState(now)
    DisposableEffect(clock, on) {
        val h = if (on) clock?.hold() else null
        onDispose { h?.release(at.value()) }
    }
}
