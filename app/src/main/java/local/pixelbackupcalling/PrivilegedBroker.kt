/*
 * Pixel Backup Calling
 * Privileged instrumentation broker, started through Shizuku shell
 * permission delegation. Adapted from the Essentials Backup Calling
 * implementation (local commit b6707ab, MIT), which itself reuses the
 * CarrierConfigModifier broker Essentials ships for SIM names.
 *
 * Two actions:
 *  - ACTION_APPLY_BACKUP_CALLING: CarrierConfig override for the two
 *    cross-SIM booleans plus the cross-SIM calling user flag.
 *  - ACTION_REPAIR_DISABLED_CARD: write areUiccApplicationsEnabled
 *    back to true for one subscription (removable eUICC stuck-disabled
 *    bug). Never clears telephony data.
 */

package local.pixelbackupcalling

import android.app.Activity
import android.app.IActivityManager
import android.app.Instrumentation
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.PersistableBundle
import android.os.Process
import android.telephony.CarrierConfigManager
import android.telephony.SubscriptionManager
import android.util.Log
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

class PrivilegedBroker : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        try {
            HiddenApiBypass.setHiddenApiExemptions("")
        } catch (_: Throwable) {
        }
        super.onCreate(arguments)
        val result = Bundle()
        if (arguments == null) {
            result.putBoolean(BUNDLE_RESULT, false)
            result.putString(BUNDLE_RESULT_MSG, "Arguments bundle is null")
            finish(Activity.RESULT_CANCELED, result)
            return
        }

        var index = 0
        val maxRetries = 50
        while (!Shizuku.pingBinder()) {
            index++
            try {
                Thread.sleep(100)
            } catch (_: InterruptedException) {
                break
            }
            if (index >= maxRetries) {
                break
            }
        }

        if (index >= maxRetries) {
            result.putBoolean(BUNDLE_RESULT, false)
            result.putString(BUNDLE_RESULT_MSG, "Shizuku binder not ready")
            finish(Activity.RESULT_OK, result)
            return
        }

        try {
            when (arguments.getString(BUNDLE_ACTION)) {
                ACTION_LIST_SUBSCRIPTIONS -> {
                    result.putStringArray(
                        BUNDLE_SUBSCRIPTIONS,
                        listSubscriptions(),
                    )
                    result.putBoolean(BUNDLE_RESULT, true)
                    result.putBoolean(BUNDLE_CROSS_SIM_RESULT, true)
                }
                ACTION_REPAIR_DISABLED_CARD -> {
                    val detail = repairDisabledCard(arguments)
                    result.putString(BUNDLE_RESULT_MSG, detail)
                    result.putBoolean(BUNDLE_RESULT, true)
                    result.putBoolean(BUNDLE_CROSS_SIM_RESULT, true)
                }
                else -> {
                    val warning = applyBackupCalling(arguments)
                    result.putBoolean(BUNDLE_RESULT, true)
                    result.putBoolean(BUNDLE_CROSS_SIM_RESULT, warning == null)
                    if (warning != null) {
                        result.putString(BUNDLE_RESULT_MSG, warning)
                    }
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Broker action failed", t)
            result.putBoolean(BUNDLE_RESULT, false)
            result.putBoolean(BUNDLE_CROSS_SIM_RESULT, false)
            result.putString(
                BUNDLE_RESULT_MSG,
                unwrap(t).message ?: unwrap(t).javaClass.simpleName,
            )
        }
        finish(Activity.RESULT_OK, result)
    }

    /**
     * Applies the CarrierConfig override and the cross-SIM calling user
     * flag for one SIM. Returns a warning when the config was applied
     * but the user flag could not be set, or null on full success.
     * Disabling writes explicit false values, never a null bundle, so
     * unrelated overrides (for example a SIM name) survive the merge.
     */
    @Throws(Exception::class)
    private fun applyBackupCalling(arguments: Bundle): String? =
        withShellDelegation {
            val cm = context.getSystemService(CarrierConfigManager::class.java)
            val subId = arguments.intArg(BUNDLE_SELECT_SIM_ID)
            require(subId != -1) { "Missing subId" }
            val enabled = arguments.getBoolean(BUNDLE_SET_CROSS_SIM_CALLING, false)

            val values = PersistableBundle().apply {
                putBoolean(
                    CarrierConfigManager.KEY_CARRIER_CROSS_SIM_IMS_AVAILABLE_BOOL,
                    enabled,
                )
                putBoolean(
                    CarrierConfigManager.KEY_ENABLE_CROSS_SIM_CALLING_ON_OPPORTUNISTIC_DATA_BOOL,
                    enabled,
                )
                putString(
                    CarrierConfigManager.KEY_CARRIER_CONFIG_VERSION_STRING,
                    System.currentTimeMillis().toString(),
                )
            }

            try {
                cm.javaClass
                    .getMethod(
                        "overrideConfig",
                        Int::class.javaPrimitiveType,
                        PersistableBundle::class.java,
                        Boolean::class.javaPrimitiveType,
                    ).invoke(cm, subId, values, false)
            } catch (_: NoSuchMethodException) {
                cm.javaClass
                    .getMethod(
                        "overrideConfig",
                        Int::class.javaPrimitiveType,
                        PersistableBundle::class.java,
                    ).invoke(cm, subId, values)
            }

            // Set the user flag only after the CarrierConfig override, so
            // the platform availability check sees cross-SIM IMS as
            // available (or, when disabling, the flag is cleared last).
            if (!setCrossSimCallingEnabled(subId, enabled)) {
                return@withShellDelegation "CarrierConfig applied, but setting " +
                    "the cross-SIM calling user flag failed"
            }
            null
        }

    /**
     * Writes areUiccApplicationsEnabled=true for one subscription under
     * the shell delegation. SubscriptionManager.setUiccApplicationsEnabled
     * is a system API requiring MODIFY_PHONE_STATE, which the shell
     * identity holds (CTS adopts shell permission identity for exactly
     * this). The cmd phone enable-physical-subscription shell command
     * cannot do this: it is restricted to root on non-user builds.
     */
    @Throws(Exception::class)
    /**
     * Lists every subscription under shell delegation. A regular app
     * only sees active subscriptions, so a disabled removable-eUICC
     * profile is invisible to the UI process (field test 2026-12-27:
     * repair candidates always empty). Lines are
     * subId|cardId|simSlotIndex|onlyNonTerrestrial|uiccEnabled|displayName.
     * No ICCID/IMSI/number is included.
     */
    private fun listSubscriptions(): Array<String> =
        withShellDelegation {
            val sm = context.getSystemService(SubscriptionManager::class.java)
            @Suppress("DEPRECATION")
            val all = sm.allSubscriptionInfoList ?: emptyList()
            all.map { info ->
                // SubscriptionInfo has no isRemovableEmbedded (that
                // is SubscriptionInfoInternal only); a removable
                // eUICC profile reports isEmbedded=false. Candidate
                // detection therefore uses slot<0 plus not-satellite.
                val onlyNtn =
                    runCatching { info.isOnlyNonTerrestrialNetwork }
                        .getOrDefault(false)
                val uiccEnabled =
                    runCatching {
                        info.javaClass.getDeclaredMethod("areUiccApplicationsEnabled").apply { isAccessible = true }
                            .invoke(info) as? Boolean
                    }.getOrNull()
                val name =
                    (info.displayName?.toString()?.takeIf { it.isNotBlank() }
                        ?: info.carrierName?.toString().orEmpty())
                        .replace("|", " ")
                val cardId =
                    runCatching {
                        info.javaClass.getDeclaredMethod("getCardId")
                            .apply { isAccessible = true }
                            .invoke(info) as? Int
                    }.getOrNull() ?: -1
                listOf(
                    info.subscriptionId.toString(),
                    cardId.toString(),
                    info.simSlotIndex.toString(),
                    if (onlyNtn) "1" else "0",
                    when (uiccEnabled) {
                        true -> "1"
                        false -> "0"
                        null -> "?"
                    },
                    name,
                ).joinToString("|")
            }.toTypedArray()
        }

    private fun repairDisabledCard(arguments: Bundle): String =
        withShellDelegation {
            val sm = context.getSystemService(SubscriptionManager::class.java)
            val subId = arguments.intArg(BUNDLE_SELECT_SIM_ID)
            require(subId != -1) { "Missing subId" }
            sm.javaClass
                .getDeclaredMethod(
                    "setUiccApplicationsEnabled",
                    Int::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                ).apply { isAccessible = true }.invoke(sm, subId, true)
            // Writing the flag alone does not bring the profile back:
            // field test 2026-12-27, repair reported success but the
            // SIM stayed invisible in Settings. Also ask the eUICC
            // to switch to (enable) the subscription. Result arrives
            // asynchronously via broadcast to the app.
            val cardId = arguments.intArg(BUNDLE_CARD_ID)
            var euicc = context.getSystemService(Context.EUICC_SERVICE)
            if (euicc != null && cardId >= 0) {
                // Default EuiccManager targets the built-in eUICC;
                // a removable card is a different cardId (field
                // test: switch result 2 on the wrong card).
                euicc = runCatching {
                    euicc.javaClass
                        .getMethod("createForCardId", Int::class.javaPrimitiveType)
                        .invoke(euicc, cardId)
                }.getOrNull() ?: euicc
            }
            // Settings enables subscriptions through this system
            // API; EuiccManager switch alone returned error 2.
            val setEnabled =
                runCatching {
                    sm.javaClass
                        .getDeclaredMethod(
                            "setSubscriptionEnabled",
                            Int::class.javaPrimitiveType,
                            Boolean::class.javaPrimitiveType,
                        ).apply { isAccessible = true }
                        .invoke(sm, subId, true) as? Boolean
                }.getOrElse { "error: ${unwrap(it).message}" }
            if (euicc != null) {
                val callback = PendingIntent.getBroadcast(
                    context,
                    subId,
                    Intent(ACTION_SWITCH_RESULT).setPackage(context.packageName),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                euicc.javaClass
                    .getMethod(
                        "switchToSubscription",
                        Int::class.javaPrimitiveType,
                        PendingIntent::class.java,
                    ).invoke(euicc, subId, callback)
            }
            // DSDS toggle (4636 menu) forces modem re-enumeration;
            // proven recovery 2026-12-27 for a disabled removable
            // eUICC profile. switchMultiSimConfig needs
            // MODIFY_PHONE_STATE, held via shell delegation.
            val dsds = runCatching {
                val tm = context.getSystemService(
                    android.telephony.TelephonyManager::class.java,
                )
                val m = tm.javaClass.getDeclaredMethod(
                    "switchMultiSimConfig",
                    Int::class.javaPrimitiveType,
                ).apply { isAccessible = true }
                m.invoke(tm, 1)
                Thread.sleep(3000)
                m.invoke(tm, 2)
                "toggled"
            }.getOrElse { "error: ${unwrap(it).message}" }
            "setSubscriptionEnabled=$setEnabled dsds=$dsds"
        }

    /**
     * Sets the per-subscription cross-SIM calling user flag under the
     * shell permission delegation. ImsMmTelManager.setCrossSimCallingEnabled
     * is a system API and not part of the public SDK, so it is called
     * reflectively (HiddenApiBypass exemptions are set in onCreate),
     * with the hidden ITelephony service as a fallback.
     */
    private fun setCrossSimCallingEnabled(
        subId: Int,
        enabled: Boolean,
    ): Boolean {
        try {
            val imsManager = context.getSystemService(Context.TELEPHONY_IMS_SERVICE)
            if (imsManager != null) {
                val mmTelManager =
                    imsManager.javaClass
                        .getMethod("getImsMmTelManager", Int::class.javaPrimitiveType)
                        .invoke(imsManager, subId)
                if (mmTelManager != null) {
                    mmTelManager.javaClass
                        .getMethod("setCrossSimCallingEnabled", Boolean::class.javaPrimitiveType)
                        .invoke(mmTelManager, enabled)
                    return true
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "ImsMmTelManager cross-SIM set failed, trying ITelephony", unwrap(t))
        }

        return try {
            val binder =
                SystemServiceHelper.getSystemService("phone")
                    ?: return false
            val stubClass = Class.forName("com.android.internal.telephony.ITelephony\$Stub")
            val telephony =
                stubClass
                    .getMethod("asInterface", IBinder::class.java)
                    .invoke(null, binder)
                    ?: return false
            telephony.javaClass
                .getMethod(
                    "setCrossSimCallingEnabled",
                    Int::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                ).invoke(telephony, subId, enabled)
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to set cross-SIM calling user flag", unwrap(t))
            false
        }
    }

    private fun <T> withShellDelegation(block: () -> T): T {
        val binder =
            SystemServiceHelper.getSystemService(Context.ACTIVITY_SERVICE)
                ?: throw IllegalStateException("Activity service binder not found")
        val am = IActivityManager.Stub.asInterface(ShizukuBinderWrapper(binder))
        am.startDelegateShellPermissionIdentity(Process.myUid(), null)
        try {
            return block()
        } finally {
            try {
                am.stopDelegateShellPermissionIdentity()
            } catch (_: Throwable) {
            }
        }
    }

    /** adb am instrument passes -e values as strings; accept both. */
    private fun Bundle.intArg(key: String): Int =
        getInt(key, -1).takeIf { it != -1 }
            ?: getString(key)?.toIntOrNull()
            ?: -1

    private fun unwrap(t: Throwable): Throwable =
        (t as? java.lang.reflect.InvocationTargetException)?.targetException ?: t

    companion object {
        private const val TAG = "PrivilegedBroker"

        const val BUNDLE_ACTION = "action"
        const val ACTION_APPLY_BACKUP_CALLING = "apply_backup_calling"
        const val ACTION_REPAIR_DISABLED_CARD = "repair_disabled_card"
        const val ACTION_LIST_SUBSCRIPTIONS = "list_subscriptions"
        const val BUNDLE_SUBSCRIPTIONS = "subscriptions"
        const val ACTION_SWITCH_RESULT =
            "local.pixelbackupcalling.SWITCH_RESULT"

        const val BUNDLE_SELECT_SIM_ID = "select_sim_id"
        const val BUNDLE_CARD_ID = "card_id"
        const val BUNDLE_SET_CROSS_SIM_CALLING = "set_cross_sim_calling"
        const val BUNDLE_RESULT = "result"
        const val BUNDLE_CROSS_SIM_RESULT = "cross_sim_result"
        const val BUNDLE_RESULT_MSG = "result_msg"

        fun buildApplyBundle(
            subId: Int,
            enabled: Boolean,
        ): Bundle =
            Bundle().apply {
                putString(BUNDLE_ACTION, ACTION_APPLY_BACKUP_CALLING)
                putInt(BUNDLE_SELECT_SIM_ID, subId)
                putBoolean(BUNDLE_SET_CROSS_SIM_CALLING, enabled)
            }

        fun buildListBundle(): Bundle =
            Bundle().apply {
                putString(BUNDLE_ACTION, ACTION_LIST_SUBSCRIPTIONS)
            }

        fun buildRepairBundle(
            subId: Int,
            cardId: Int,
        ): Bundle =
            Bundle().apply {
                putString(BUNDLE_ACTION, ACTION_REPAIR_DISABLED_CARD)
                putInt(BUNDLE_SELECT_SIM_ID, subId)
                putInt(BUNDLE_CARD_ID, cardId)
            }
    }
}
