package net.seilent.funekit.kit.stack

internal interface GateHost {
    val asked: Int
    val armed: Boolean
    val turning: Boolean get() = false
    val closing: Boolean get() = false
    val motion: Boolean get() = false
    fun cut()
    fun back()
    fun land() {}
}

abstract class InputOrder internal constructor() {
    internal abstract var host: GateHost?
    internal abstract val holding: Boolean
    internal abstract val queued: Boolean
    internal abstract var backOwed: Boolean
    internal var drops = 0
    internal var replaying = false

    val drained: Boolean get() = !holding && !queued

    internal abstract fun replayHeld(downAt: Long, tap: Boolean): Boolean
    internal abstract fun tapped(downAt: Long): Boolean
    internal abstract fun hold()
    internal abstract fun free()
    internal abstract fun drop(cancel: Boolean = true)
    internal open fun dropKeys() {}
    internal abstract fun replay(now: Long): Boolean
}

class InertGate : InputOrder() {
    override var host: GateHost? = null
    override var holding = false
        private set
    override val queued: Boolean get() = false
    override var backOwed = false

    override fun replayHeld(downAt: Long, tap: Boolean): Boolean = false
    override fun tapped(downAt: Long): Boolean = false

    override fun hold() {
        holding = true
    }

    override fun free() {
        holding = false
    }

    override fun drop(cancel: Boolean) {
        drops++
        backOwed = false
    }

    override fun replay(now: Long): Boolean = false
}
