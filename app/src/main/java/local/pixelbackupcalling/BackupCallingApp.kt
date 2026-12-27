/*
 * Pixel Backup Calling
 * Application entry: reapply triggers that must work without the UI.
 * After a reboot Shizuku usually starts later than this app, so the
 * binder-received callback is the trigger that actually reapplies.
 */

package local.pixelbackupcalling

import android.app.Application
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.Shizuku

class BackupCallingApp : Application() {
    private val binderReceivedListener =
        Shizuku.OnBinderReceivedListener {
            BackupCallingManager.initialize(this)
            BackupCallingManager.reapplySaved(this)
        }

    override fun onCreate() {
        super.onCreate()
        // The broker launcher subclasses hidden framework classes
        // (IInstrumentationWatcher.Stub); without exemptions the
        // runtime blocks its constructor. Essentials does the same
        // in its Application class.
        HiddenApiBypass.addHiddenApiExemptions("")
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        BackupCallingManager.initialize(this)
        BackupCallingManager.reapplySaved(this)
    }
}
