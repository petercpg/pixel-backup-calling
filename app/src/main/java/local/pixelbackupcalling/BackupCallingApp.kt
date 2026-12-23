/*
 * Pixel Backup Calling
 * Application entry: reapply triggers that must work without the UI.
 * After a reboot Shizuku usually starts later than this app, so the
 * binder-received callback is the trigger that actually reapplies.
 */

package local.pixelbackupcalling

import android.app.Application
import rikka.shizuku.Shizuku

class BackupCallingApp : Application() {
    private val binderReceivedListener =
        Shizuku.OnBinderReceivedListener {
            BackupCallingManager.initialize(this)
            BackupCallingManager.reapplySaved(this)
        }

    override fun onCreate() {
        super.onCreate()
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        BackupCallingManager.initialize(this)
        BackupCallingManager.reapplySaved(this)
    }
}
