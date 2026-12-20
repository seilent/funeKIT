package net.seilent.funekit.kit.stack

import net.seilent.funekit.Kit

object TouchAction {
    const val DOWN = 0
    const val UP = 1
    const val CANCEL = 3
}

object KeyAction {
    const val DOWN = 0
    const val UP = 1
}

object KeyCode {
    const val DPAD_UP = 19
    const val DPAD_DOWN = 20
    const val DPAD_LEFT = 21
    const val DPAD_RIGHT = 22
    const val DPAD_CENTER = 23
    const val VOLUME_UP = 24
    const val VOLUME_DOWN = 25
    const val ENTER = 66
    const val HEADSETHOOK = 79
    const val MEDIA_PLAY_PAUSE = 85
    const val MEDIA_NEXT = 87
    const val MEDIA_PREVIOUS = 88
    const val MEDIA_REWIND = 89
    const val MEDIA_FAST_FORWARD = 90
    const val BUTTON_A = 96
    const val BUTTON_B = 97
    const val BUTTON_C = 98
    const val BUTTON_X = 99
    const val BUTTON_Y = 100
    const val BUTTON_Z = 101
    const val BUTTON_L1 = 102
    const val BUTTON_R1 = 103
    const val BUTTON_L2 = 104
    const val BUTTON_R2 = 105
    const val BUTTON_THUMBL = 106
    const val BUTTON_THUMBR = 107
    const val BUTTON_START = 108
    const val BUTTON_SELECT = 109
    const val BUTTON_MODE = 110
    const val MEDIA_PLAY = 126
    const val MEDIA_PAUSE = 127
    const val VOLUME_MUTE = 164
}

class KeyPress(val code: Int, val action: Int, val repeat: Int, val canceled: Boolean, val downAt: Long = Kit.host.uptimeMs())

enum class PadKey { Up, Down, Left, Right, Accept, Back, Context, Start, Y, L1, R1, L2, R2, Select }

enum class PadKind { Press, Hold, Up }

class PadPress(val key: PadKey, val kind: PadKind, val rep: Boolean, val at: Long, val canceled: Boolean = false, val replayed: Boolean = false)

fun padKeyOf(code: Int): PadKey? = when (code) {
    KeyCode.DPAD_UP -> PadKey.Up
    KeyCode.DPAD_DOWN -> PadKey.Down
    KeyCode.DPAD_LEFT -> PadKey.Left
    KeyCode.DPAD_RIGHT -> PadKey.Right
    KeyCode.BUTTON_B -> PadKey.Accept
    KeyCode.BUTTON_A -> PadKey.Back
    KeyCode.DPAD_CENTER, KeyCode.ENTER -> PadKey.Accept
    KeyCode.BUTTON_Y -> PadKey.Context
    KeyCode.BUTTON_X -> PadKey.Y
    KeyCode.BUTTON_L1 -> PadKey.L1
    KeyCode.BUTTON_R1 -> PadKey.R1
    KeyCode.BUTTON_L2 -> PadKey.L2
    KeyCode.BUTTON_R2 -> PadKey.R2
    KeyCode.BUTTON_START -> PadKey.Start
    KeyCode.BUTTON_SELECT -> PadKey.Select
    else -> null
}

fun padDead(code: Int): Boolean = code == KeyCode.BUTTON_C || code == KeyCode.BUTTON_Z ||
    code == KeyCode.BUTTON_THUMBL || code == KeyCode.BUTTON_THUMBR
