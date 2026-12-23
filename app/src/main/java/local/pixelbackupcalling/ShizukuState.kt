/*
 * Pixel Backup Calling
 * Shizuku availability and permission state.
 */

package local.pixelbackupcalling

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object ShizukuState {
    const val REQUEST_CODE = 1001

    fun isRunning(): Boolean =
        try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }

    fun isGranted(): Boolean =
        isRunning() &&
            try {
                !Shizuku.isPreV11() &&
                    Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            } catch (_: Throwable) {
                false
            }

    fun requestPermission() {
        if (isRunning() && !Shizuku.isPreV11()) {
            Shizuku.requestPermission(REQUEST_CODE)
        }
    }
}
