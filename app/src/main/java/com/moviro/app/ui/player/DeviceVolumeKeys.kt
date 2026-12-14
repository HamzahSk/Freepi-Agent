package com.moviro.app.ui.player

import android.view.KeyEvent

/** Host contract used by the fullscreen player without taking over system volume handling. */
interface DeviceVolumeKeyHost {
    fun addDeviceVolumeKeyListener(listener: () -> Unit)
    fun removeDeviceVolumeKeyListener(listener: () -> Unit)
}

internal fun isDeviceVolumeKey(keyCode: Int): Boolean = keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
    keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
