package net.seilent.funekit.screens.music.search

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import net.seilent.funekit.Kit
import net.seilent.funekit.kit.pxSize
import net.seilent.funekit.screens.Screens
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class ImeInsets(val now: () -> Int, val target: () -> Int)

@Composable
fun rememberIme(): ImeInsets = Screens.host.ime()

class ImeBand(val ime: ImeInsets) {
    var below by mutableIntStateOf(0)
        internal set

    fun top(heightPx: Int): Int = heightPx - max(0, ime.target() - below)

    fun view(listTop: Int, listBottom: Int, heightPx: Int): Int = Snapshot.withoutReadObservation { searchView(listTop, listBottom, top(heightPx)) }
}

@Composable
fun rememberImeBand(ime: ImeInsets): ImeBand = remember(ime) { ImeBand(ime) }

@Composable
fun Modifier.imeBand(band: ImeBand): Modifier {
    val h = Screens.host.rootHeight()
    return onGloballyPositioned { band.below = h() - (it.positionInWindow().y.roundToInt() + it.size.height) }
}

fun searchView(top: Int, bottom: Int, imeTop: Int): Int = max(0, min(bottom, imeTop) - top)

class SearchCap(private val max: Int) : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        if (searchBytes(asCharSequence()) > max) revertAllChanges()
    }
}

@Composable
fun SearchField(q: SearchQuery, ime: ImeInsets, done: () -> Boolean, close: () -> Unit, typed: (String) -> Unit, max: Int = MAX_BYTES, action: ImeAction = ImeAction.Done) {
    val state = remember { TextFieldState(q.text) }
    val cap = remember(max) { SearchCap(max) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val manager = LocalFocusManager.current
    val doneNow = rememberUpdatedState(done)
    val closeNow = rememberUpdatedState(close)
    val typedNow = rememberUpdatedState(typed)
    val held = remember { BooleanArray(1) }
    val height = Screens.host.rootHeight()
    LaunchedEffect(q, q.open, q.opens) {
        state.setTextAndPlaceCursorAtEnd(q.text)
        if (q.open) {
            if (ime.target() > 0) q.armedAt = height()
            held[0] = true
            focus.requestFocus()
            keyboard?.show()
        } else if (held[0]) {
            held[0] = false
            manager.clearFocus(true)
            keyboard?.hide()
        }
    }
    LaunchedEffect(q, q.shows) {
        if (q.open && q.shows > 0) {
            focus.requestFocus()
            keyboard?.show()
        }
    }
    LaunchedEffect(q, state) {
        snapshotFlow { state.text.toString() }.collect { t -> if (q.open && t != q.text) typedNow.value(t) }
    }
    LaunchedEffect(q, ime) {
        snapshotFlow { q.open to ime.target() }.collect { (open, b) ->
            if (!open) return@collect
            if (b > 0) {
                q.armedAt = height()
            } else if (q.armedAt != 0) {
                val put = q.armedAt == height()
                q.armedAt = 0
                if (put) closeNow.value()
            }
        }
    }
    Kit.host.Back(q.open) { closeNow.value() }
    BasicTextField(
        state,
        Modifier.pxSize(1, 1).graphicsLayer { alpha = 0f }.semantics { hideFromAccessibility() }.focusProperties { canFocus = q.open }.focusRequester(focus),
        inputTransformation = cap,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = action),
        onKeyboardAction = KeyboardActionHandler { doneNow.value() },
        lineLimits = TextFieldLineLimits.SingleLine,
    )
}
