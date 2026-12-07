package com.despertadorflash

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper

/** Main-thread controller. The LED can outlive the capture that issued its command. */
internal object GestureTorch {
    private var manager: CameraManager? = null
    private var rearId: String? = null
    private var physicalOn: Boolean? = null
    private var requestedOn = false

    fun prepare(context: Context) {
        if (manager != null) return
        val service = context.applicationContext.getSystemService(CameraManager::class.java) ?: return
        runCatching {
            val id = service.cameraIdList.firstOrNull {
                val characteristics = service.getCameraCharacteristics(it)
                characteristics.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK &&
                    characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return
            service.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    if (cameraId == id) physicalOn = enabled
                }

                override fun onTorchModeUnavailable(cameraId: String) {
                    if (cameraId == id) physicalOn = null
                }
            }, Handler(Looper.getMainLooper()))
            rearId = id
            manager = service
        }
    }

    /** Call only after the capture camera has reported CLOSED. */
    fun apply(context: Context, action: GestureAction): GestureActions.Outcome {
        if (AlarmEffectsService.activeId >= 0) return GestureActions.Outcome(false, "La alarma tiene prioridad.")
        prepare(context)
        val service = manager ?: return GestureActions.Outcome(false, "Linterna trasera no disponible.")
        val id = rearId ?: return GestureActions.Outcome(false, "Linterna trasera no disponible.")
        val enable = when (action) {
            GestureAction.TORCH_ON -> true
            GestureAction.TORCH_OFF -> false
            GestureAction.TORCH_TOGGLE -> if (requestedOn) false else {
                physicalOn?.not() ?: return GestureActions.Outcome(false, "Android aún no confirmó el estado del LED. Volvé a intentar.")
            }
            else -> return GestureActions.Outcome(false, "Acción de linterna desconocida.")
        }
        return try {
            service.setTorchMode(id, enable)
            requestedOn = enable
            physicalOn = enable
            GestureActions.Outcome(true, if (enable) "Linterna encendida" else "Linterna apagada")
        } catch (_: Exception) {
            GestureActions.Outcome(false, "Android no pudo cambiar la linterna. Revisá si otra aplicación usa la cámara.")
        }
    }

    fun restore(context: Context) {
        if (requestedOn && physicalOn != true) apply(context, GestureAction.TORCH_ON)
    }

    @JvmStatic
    fun yieldToAlarm() {
        if (!requestedOn) return
        requestedOn = false
        rearId?.let { id -> runCatching { manager?.setTorchMode(id, false) } }
    }
}
