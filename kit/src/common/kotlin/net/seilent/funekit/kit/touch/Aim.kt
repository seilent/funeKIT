package net.seilent.funekit.kit.touch

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.seilent.funekit.core.roundHalfUp
import net.seilent.funekit.kit.JumpScroll

class Aim(private val track: RowTrack) {
    var to = 0
        private set
    var armed = false
        private set
    internal var runs by mutableIntStateOf(0)
        private set
    internal var left by mutableStateOf(false)
        private set
    internal var jump: JumpScroll? = null
        private set
    internal var u = 1f
        private set
    internal var list: ListTouch? = null

    fun at(q: Int) = begin(q, null, 1f)

    fun jump(j: JumpScroll, u: Float) = begin(roundHalfUp(j.to * u), j, u)

    private fun begin(q: Int, j: JumpScroll?, u: Float) {
        to = q
        jump = j
        this.u = u
        left = false
        armed = true
        runs++
    }

    fun end() {
        armed = false
        left = false
        list?.aim = null
    }

    fun land() {
        if (!armed) return
        end()
        list?.landAt(to) ?: track.at(to)
    }

    fun leave() {
        if (!armed) return
        left = true
        jump = null
    }

    fun back() {
        left = false
    }
}
