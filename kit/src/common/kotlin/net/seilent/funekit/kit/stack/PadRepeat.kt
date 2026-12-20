package net.seilent.funekit.kit.stack

import androidx.compose.runtime.withFrameMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.seilent.funekit.gen.Tok

private const val REPEAT_MAX = 50

class PadRepeat(
    private val scope: CoroutineScope,
    private val stack: PageStack<*>?,
    private val now: () -> Long,
    private val send: (PadPress) -> Unit,
) {
    private var slot: Int? = null
    private var ticks: Job? = null
    private val triggers = mutableSetOf<Int>()
    private val fired = mutableSetOf<Int>()
    private val kept = ArrayDeque<PadPress>()
    private var keptDrops = 0
    private var drain: Job? = null

    fun key(e: KeyPress): Boolean {
        onMain("PadRepeat.key")
        val k = padKeyOf(e.code) ?: return false
        when (e.action) {
            KeyAction.DOWN -> if (e.repeat == 0) down(e.code, k, e.downAt)
            KeyAction.UP -> up(e.code, k, e.canceled)
        }
        return true
    }

    fun stop() {
        onMain("PadRepeat.stop")
        end()
    }

    fun dispose() {
        stop()
        kept.clear()
        drain?.cancel()
        drain = null
    }

    private fun end() {
        ticks?.cancel()
        ticks = null
        slot = null
    }

    private fun down(code: Int, k: PadKey, at: Long) {
        when (k) {
            PadKey.Up, PadKey.Down, PadKey.Left, PadKey.Right ->
                start(code, k, PadKind.Press, at + Tok.input_padHoldMs.toLong(), Tok.input_padRepeatMs.toLong())
            PadKey.L2, PadKey.R2 -> {
                triggers += code
                fired -= code
                start(code, k, PadKind.Hold, at + Tok.input_keyHoldMs.toLong(), Tok.seekTickMs.toLong())
            }
            else -> Unit
        }
        emit(PadPress(k, PadKind.Press, false, at), false)
    }

    private fun up(code: Int, k: PadKey, canceled: Boolean) {
        val owned = code == slot
        if (owned) end()
        if (!triggers.remove(code)) return
        val hold = fired.remove(code)
        val other = slot?.let { it in triggers } == true
        if (owned || (hold && !other)) emit(PadPress(k, PadKind.Up, hold, now(), canceled || !owned), false)
    }

    private fun start(code: Int, k: PadKey, kind: PadKind, first: Long, every: Long) {
        end()
        slot = code
        ticks = scope.launch {
            var due = first
            var n = 0
            while (isActive && (kind == PadKind.Hold || n < REPEAT_MAX)) {
                val w = due - now()
                if (w > 0) delay(w)
                val at = if (kind == PadKind.Hold) now() else due
                if (kind == PadKind.Hold) fired += code
                emit(PadPress(k, kind, kind == PadKind.Press || n > 0, at), true)
                n++
                due = at + every
            }
        }
    }

    private fun emit(p: PadPress, tick: Boolean) {
        val s = stack
        if (s != null) {
            flush(s)
            if (kept.isNotEmpty() || (tick && s.inputHeld)) {
                keep(p, s)
                return
            }
            if (s.inputReplaying) {
                send(replayed(p))
                return
            }
        }
        send(p)
    }

    private fun replayed(p: PadPress) = PadPress(p.key, p.kind, p.rep, p.at, p.canceled, true)

    private fun keep(p: PadPress, s: PageStack<*>) {
        if (kept.isEmpty()) keptDrops = s.inputDrops
        kept.addLast(replayed(p))
        if (drain?.isActive == true) return
        drain = scope.launch {
            while (kept.isNotEmpty()) {
                withFrameMillis {}
                flush(s)
            }
        }
    }

    private fun flush(s: PageStack<*>) {
        while (kept.isNotEmpty()) {
            when {
                s.inputDrops != keptDrops -> kept.clear()
                s.inputHeld -> return
                else -> send(kept.removeFirst())
            }
        }
    }
}
