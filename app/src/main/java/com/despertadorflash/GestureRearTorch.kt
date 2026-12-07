package com.despertadorflash

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler

/** A rear LED independent of the active front CameraX use cases, when Android permits it. */
internal class GestureRearTorch(context: Context, handler: Handler) : AutoCloseable {
    private val manager = context.getSystemService(CameraManager::class.java)
    private val id = runCatching {
        manager?.cameraIdList?.firstOrNull { cameraId ->
            val details = manager.getCameraCharacteristics(cameraId)
            details.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK &&
                details.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }.getOrNull()
    private var enabled: Boolean? = null
    private var ownsLight = false
    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, state: Boolean) {
            if (cameraId == id) {
                enabled = state
                if (!state) ownsLight = false
            }
        }

        override fun onTorchModeUnavailable(cameraId: String) {
            if (cameraId == id) enabled = null
        }
    }
    private val observing = id != null && runCatching { manager?.registerTorchCallback(callback, handler) }.isSuccess

    fun apply(action: GestureAction, done: (Boolean, String) -> Unit) {
        val flash = id
        if (flash == null || manager == null) {
            done(false, "Android no encontró una linterna trasera compatible.")
            return
        }
        val before = enabled
        if (action == GestureAction.TORCH_TOGGLE && before == null) {
            done(false, "La linterna no está disponible con la cámara frontal. Podés cambiar a la trasera.")
            return
        }
        val next = when (action) {
            GestureAction.TORCH_ON -> true
            GestureAction.TORCH_OFF -> false
            else -> before != true
        }
        try {
            manager.setTorchMode(flash, next)
            ownsLight = next && (ownsLight || before != true)
            enabled = next
            done(true, if (next) "Linterna encendida" else "Linterna apagada")
        } catch (_: Exception) {
            done(false, "Android bloqueó la linterna con la cámara frontal. Podés cambiar a la trasera.")
        }
    }

    override fun close() {
        if (observing) runCatching { manager?.unregisterTorchCallback(callback) }
        val flash = id
        if (ownsLight && flash != null && AlarmEffectsService.activeId < 0) {
            runCatching { manager?.setTorchMode(flash, false) }
        }
    }
}
