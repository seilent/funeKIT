package net.seilent.funekit.drive

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.AndroidUiDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.seilent.funekit.kit.Menu
import net.seilent.funekit.kit.stack.InputOrder
import net.seilent.funekit.kit.stack.PageStack
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.TouchPhase
import net.seilent.funekit.screens.host.HomeState
import net.seilent.funekit.screens.host.IdleClock
import net.seilent.funekit.screens.host.MusicHost

enum class HostKey(val code: Int) {
    MEDIA_NEXT(KeyEvent.KEYCODE_MEDIA_NEXT),
    MEDIA_FAST_FORWARD(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD),
}

interface DriveHost {
    val generation: Long
    val arbiter: Arbiter?
    val stack: PageStack<*>?
    val gate: InputOrder?
    val music: MusicHost<*>?
    val home: HomeState?
    val menu: Menu?
    val idle: IdleClock?
    fun screen(top: Any?): String?
    fun own(): List<DriveNode>
    fun sheet(): DriveSheet?
    fun toast(): List<String>
    fun settings(): Map<String, String>
    fun ownTop(): Boolean = false
    fun hostOverlay(): Boolean = false
    fun passes(): Set<String> = emptySet()
    fun keys(): Set<HostKey> = emptySet()
}

internal class Bound(val host: DriveHost, val window: DriveWindow) {
    val generation = host.generation
    private var stamp = -1L
    private var owns: List<DriveNode> = emptyList()

    fun own(): List<DriveNode> {
        if (stamp != Drive.step) {
            owns = host.own()
            stamp = Drive.step
        }
        return owns
    }
}

object Drive {
    internal var bound: Bound? by mutableStateOf(null)
        private set
    internal var aways = 0
        private set
    @Volatile
    internal var step = 0L
        private set

    @Volatile
    internal var main: CoroutineScope? = null
        private set

    fun attach(host: DriveHost, window: DriveWindow): () -> Unit {
        val b = Bound(host, window)
        bound = b
        Watch.hook(host.arbiter)
        val scope = main ?: CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main).also { main = it }
        val leaves = scope.launch {
            var was: Boolean? = null
            snapshotFlow { host.idle?.away }.collect { a ->
                if (a == true && was == false) aways++
                was = a
            }
        }
        return {
            leaves.cancel()
            if (bound === b) {
                bound = null
                Watch.clear()
            }
            val a = host.arbiter
            if (bound?.host?.arbiter !== a) Watch.unhook(a)
        }
    }

    internal fun nextStep() {
        step++
    }

    fun ownTouch(phase: TouchPhase, at: Offset, downAt: Long, pointer: Long, uptime: Long) = Watch.own(phase, at, downAt, pointer, uptime)

    fun ownHit(tag: String, downAt: Long? = null, pointer: Long? = null) = Watch.took(tag, downAt, pointer)
}
