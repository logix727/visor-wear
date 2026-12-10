package com.logix727.visorwear.phone

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The phone's camera flashlight. No camera permission needed for torch mode. */
internal object PhoneTorch {
    private val _on = MutableStateFlow(false)
    val on: StateFlow<Boolean> = _on.asStateFlow()
    private var watching = false
    private var torchId: String? = null

    private fun camera(context: Context): CameraManager = context.getSystemService(CameraManager::class.java)

    private fun ensure(context: Context): String? {
        val cm = camera(context)
        if (torchId == null) {
            torchId = runCatching {
                cm.cameraIdList.firstOrNull { id ->
                    val c = cm.getCameraCharacteristics(id)
                    c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                        c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                }
            }.getOrNull()
        }
        if (!watching) {
            watching = true
            cm.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    if (cameraId == torchId) _on.value = enabled
                }
            }, Handler(Looper.getMainLooper()))
        }
        return torchId
    }

    /** Sets the torch; returns the new state, or null when this phone has no flashlight / it's busy. */
    fun set(context: Context, enable: Boolean): Boolean? {
        val id = ensure(context.applicationContext) ?: return null
        return runCatching {
            camera(context).setTorchMode(id, enable)
            _on.value = enable
            enable
        }.getOrNull()
    }

    fun toggle(context: Context): Boolean? = set(context, !_on.value)
}
