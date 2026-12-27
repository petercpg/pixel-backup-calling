/*
 * Pixel Backup Calling
 * Starts PrivilegedBroker through the Shizuku-wrapped activity
 * manager, the same launcher Essentials uses. Results are reported
 * explicitly, including partial failure (config applied, user flag
 * not set).
 */

package local.pixelbackupcalling

import android.app.IActivityManager
import android.app.IInstrumentationWatcher
import android.app.UiAutomationConnection
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

data class BrokerResult(
    val isConfigApplied: Boolean,
    val isUserFlagApplied: Boolean,
    val message: String?,
    val subscriptions: Array<String>? = null,
) {
    val isSuccess: Boolean
        get() = isConfigApplied && isUserFlagApplied

    val isPartial: Boolean
        get() = isConfigApplied && !isUserFlagApplied
}

object BrokerClient {
    private const val TAG = "BrokerClient"
    private const val TIMEOUT_SECONDS = 10L

    private val executor = Executors.newSingleThreadExecutor()

    /** Runs on a background thread; callback is invoked on that thread. */
    fun applyBackupCalling(
        context: Context,
        subId: Int,
        enabled: Boolean,
        callback: (BrokerResult) -> Unit,
    ) {
        runBroker(context, PrivilegedBroker.buildApplyBundle(subId, enabled), callback)
    }

    /** Runs on a background thread; callback is invoked on that thread. */
    fun repairDisabledCard(
        context: Context,
        subId: Int,
        cardId: Int,
        callback: (BrokerResult) -> Unit,
    ) {
        runBroker(
            context,
            PrivilegedBroker.buildRepairBundle(subId, cardId),
            callback,
        )
    }

    /** Lists all subscriptions via the broker; callback on a background thread. */
    fun listSubscriptions(
        context: Context,
        callback: (BrokerResult) -> Unit,
    ) {
        runBroker(context, PrivilegedBroker.buildListBundle(), callback)
    }

    /** Blocking variant for reapply paths that already run off the main thread. */
    fun applyBackupCallingBlocking(
        context: Context,
        subId: Int,
        enabled: Boolean,
    ): BrokerResult {
        val latch = CountDownLatch(1)
        var result = BrokerResult(false, false, "Broker did not respond")
        applyBackupCalling(context, subId, enabled) {
            result = it
            latch.countDown()
        }
        latch.await(TIMEOUT_SECONDS + 5, TimeUnit.SECONDS)
        return result
    }

    private fun runBroker(
        context: Context,
        args: Bundle,
        callback: (BrokerResult) -> Unit,
    ) {
        val appContext = context.applicationContext
        executor.execute {
            callback(startInstrumentation(appContext, args))
        }
    }

    private fun startInstrumentation(
        context: Context,
        args: Bundle,
    ): BrokerResult {
        val latch = CountDownLatch(1)
        var resultBundle: Bundle? = null
        return try {
            val watcher =
                object : IInstrumentationWatcher.Stub() {
                    override fun instrumentationStatus(
                        name: ComponentName?,
                        resultCode: Int,
                        results: Bundle?,
                    ) {
                    }

                    override fun instrumentationFinished(
                        name: ComponentName?,
                        resultCode: Int,
                        results: Bundle?,
                    ) {
                        resultBundle = results
                        latch.countDown()
                    }
                }

            val binder =
                SystemServiceHelper.getSystemService(Context.ACTIVITY_SERVICE)
                    ?: return BrokerResult(false, false, "Activity service binder not found")
            val am = IActivityManager.Stub.asInterface(ShizukuBinderWrapper(binder))
            val name = ComponentName(context, PrivilegedBroker::class.java)
            val flags = 8 // ActivityManager.INSTR_FLAG_NO_RESTART
            val connection = UiAutomationConnection()

            am.startInstrumentation(name, null, flags, args, watcher, connection, 0, null)

            if (!latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                return BrokerResult(false, false, "Shizuku instrumentation timed out")
            }
            val bundle = resultBundle
                ?: return BrokerResult(false, false, "Shizuku instrumentation returned no result")
            BrokerResult(
                isConfigApplied = bundle.getBoolean(PrivilegedBroker.BUNDLE_RESULT, false),
                isUserFlagApplied =
                    bundle.getBoolean(PrivilegedBroker.BUNDLE_CROSS_SIM_RESULT, false),
                message = bundle.getString(PrivilegedBroker.BUNDLE_RESULT_MSG),
                subscriptions =
                    bundle.getStringArray(PrivilegedBroker.BUNDLE_SUBSCRIPTIONS),
            )
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start instrumentation", t)
            BrokerResult(false, false, t.message ?: t.javaClass.simpleName)
        }
    }
}
