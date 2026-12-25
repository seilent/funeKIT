package net.seilent.funekit.screens.host

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import net.seilent.funekit.core.charCount
import net.seilent.funekit.core.codeBefore
import net.seilent.funekit.kit.Menu
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.motion.Overlay
import net.seilent.funekit.screens.music.search.searchBytes

const val NAME_MAX = 64
const val ENTRY_MAX = 8

class TypedAsk(
    val title: String,
    val start: String,
    val text: Boolean,
    val extras: String,
    val unit: String,
    val decimals: Int,
    val min: Int,
    val max: Int,
    val refusal: (String) -> String?,
    val done: (String) -> Unit,
    val reopen: Boolean = false,
    val adjust: Boolean = false,
) {
    val shown: String = byteCut(start, max)

    fun edited(t: String): Boolean = t.isNotEmpty() && t != start

    fun takes(t: CharSequence): Boolean {
        if (searchBytes(t) > max) return false
        if (text) return true
        var dot = -1
        for ((i, c) in t.withIndex()) {
            when {
                c == '-' -> if (i != 0 || '-' !in extras) return false
                c == '.' -> if (dot >= 0 || '.' !in extras) return false else dot = i
                c in '0'..'9' -> if (dot >= 0 && i - dot > decimals) return false
                else -> return false
            }
        }
        return true
    }
}

internal fun byteCut(s: String, max: Int): String {
    var t = s
    while (t.isNotEmpty() && searchBytes(t) > max) t = t.substring(0, t.length - charCount(t.codeBefore(t.length)))
    return t
}

internal class TypedCap(private val ask: TypedAsk) : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        if (!ask.text && '.' in ask.extras) for (i in 0 until length) if (charAt(i) == ',') replace(i, i + 1, ".")
        if (!ask.takes(asCharSequence())) revertAllChanges()
        if (selection != TextRange(length)) placeCursorAtEnd()
    }
}

class TypedRun internal constructor(val ask: TypedAsk, val over: Overlay) {
    val state = TextFieldState(ask.shown, TextRange(ask.shown.length))
    var asking by mutableStateOf(false)
        internal set
    var ended by mutableStateOf(false)
        internal set
    var shows by mutableIntStateOf(0)
        internal set
    var hides by mutableIntStateOf(0)
        internal set
    internal var armedAt = 0
    internal var fell = false
    internal var up = false
    internal var leave: (() -> Unit)? = null
    internal var kept: (() -> Unit)? = null
    internal val dlg = Overlay(OverKind.Dlg)
    internal val menu = Menu()

    val text: String get() = state.text.toString()

    val edited: Boolean get() = ask.edited(text)

    val live: Boolean get() = !asking && !ended
}
