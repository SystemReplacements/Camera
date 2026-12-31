package org.sysreplace.camera

import android.app.Application
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig

/**
 * Some phones say they have a front (or back) camera that isn't there; the camera library then waits for it
 * forever and the viewfinder stays black. Only let it look for the lenses that really exist.
 */
class CameraApplication : Application(), CameraXConfig.Provider {
    override fun getCameraXConfig(): CameraXConfig {
        val b = CameraXConfig.Builder.fromConfig(Camera2Config.defaultConfig())
        val lenses = runCatching {
            val cm = getSystemService(CameraManager::class.java)
            cm.cameraIdList.mapNotNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) }.toSet()
        }.getOrDefault(emptySet())
        val back = CameraCharacteristics.LENS_FACING_BACK in lenses
        val front = CameraCharacteristics.LENS_FACING_FRONT in lenses
        if (back && !front) b.setAvailableCamerasLimiter(CameraSelector.DEFAULT_BACK_CAMERA)
        else if (front && !back) b.setAvailableCamerasLimiter(CameraSelector.DEFAULT_FRONT_CAMERA)
        return b.build()
    }
}
