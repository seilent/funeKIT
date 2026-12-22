package net.seilent.funekit.kit.stack

import android.view.InputDevice
import android.view.MotionEvent

fun hasDpadKeys(): Boolean = InputDevice.getDeviceIds().any { id ->
    val d = InputDevice.getDevice(id)
    d != null && !d.isVirtual && (d.supportsSource(InputDevice.SOURCE_DPAD) || hatPad(d))
}

private fun hatPad(d: InputDevice): Boolean =
    (d.supportsSource(InputDevice.SOURCE_GAMEPAD) || d.supportsSource(InputDevice.SOURCE_JOYSTICK)) &&
        d.getMotionRange(MotionEvent.AXIS_HAT_X) != null && d.getMotionRange(MotionEvent.AXIS_HAT_Y) != null
