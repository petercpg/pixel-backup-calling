/*
 * Pixel Backup Calling
 * Read-only SIM queries: active subscriptions with current
 * CarrierConfig cross-SIM values, and stuck subscriptions whose
 * areUiccApplicationsEnabled flag is false.
 * No ICCID, IMSI, IMEI or phone number is read or logged.
 */

package local.pixelbackupcalling

import android.annotation.SuppressLint
import android.content.Context
import android.telephony.CarrierConfigManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.util.Log

data class SimInfo(
    val subId: Int,
    val simSlotIndex: Int,
    val displayName: String,
    val carrierName: String,
    val identityKey: String,
    val crossSimImsAvailable: Boolean,
    val opportunisticDataAllowed: Boolean,
)

data class StuckSubscription(
    val subId: Int,
    val simSlotIndex: Int,
    val displayName: String,
    val cardId: Int = -1,
)

object SimRepository {
    private const val TAG = "SimRepository"

    @SuppressLint("MissingPermission")
    fun activeSims(context: Context): List<SimInfo> {
        val sm = context.getSystemService(SubscriptionManager::class.java) ?: return emptyList()
        val cm = context.getSystemService(CarrierConfigManager::class.java) ?: return emptyList()
        val active: List<SubscriptionInfo> =
            try {
                sm.activeSubscriptionInfoList ?: emptyList()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to list active subscriptions", e)
                emptyList()
            }
        return active.map { info ->
            val config =
                try {
                    cm.getConfigForSubId(info.subscriptionId)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to read CarrierConfig for slot ${info.simSlotIndex}", e)
                    null
                }
            SimInfo(
                subId = info.subscriptionId,
                simSlotIndex = info.simSlotIndex,
                displayName = info.displayName?.toString().orEmpty(),
                carrierName = info.carrierName?.toString().orEmpty(),
                identityKey = BackupCallingManager.simIdentityKey(
                    mcc = info.mccString,
                    mnc = info.mncString,
                    simSlotIndex = info.simSlotIndex,
                    carrierName = info.carrierName?.toString().orEmpty(),
                ),
                crossSimImsAvailable = config?.getBoolean(
                    CarrierConfigManager.KEY_CARRIER_CROSS_SIM_IMS_AVAILABLE_BOOL,
                    false,
                ) ?: false,
                opportunisticDataAllowed = config?.getBoolean(
                    CarrierConfigManager.KEY_ENABLE_CROSS_SIM_CALLING_ON_OPPORTUNISTIC_DATA_BOOL,
                    false,
                ) ?: false,
            )
        }.sortedBy { it.simSlotIndex }
    }

    /**
     * Subscriptions whose areUiccApplicationsEnabled flag is false.
     * The getter is a system API, so it is read reflectively; when the
     * reflection fails the subscription is treated as not stuck rather
     * than guessing.
     */
    @SuppressLint("MissingPermission")
    fun stuckSubscriptions(context: Context): List<StuckSubscription> {
        val sm = context.getSystemService(SubscriptionManager::class.java) ?: return emptyList()
        val all: List<SubscriptionInfo> =
            try {
                @Suppress("DEPRECATION")
                sm.allSubscriptionInfoList
            } catch (e: Exception) {
                Log.e(TAG, "Failed to list all subscriptions", e)
                emptyList()
            }
        return all
            .filter { info ->
                // Field evidence 2026-12-27: disabling a removable
                // eUICC profile in Settings left
                // areUiccApplicationsEnabled=1 and only cleared
                // simSlotIndex to -1, so flag-only detection missed
                // it. Inactive profiles on the card look the same,
                // so list them all as repair candidates and let the
                // user pick; repair only writes the flag to true.
                areUiccApplicationsEnabled(info) == false ||
                    (isRemovableEmbedded(info) && info.simSlotIndex < 0)
            }
            .map { info ->
                StuckSubscription(
                    subId = info.subscriptionId,
                    simSlotIndex = info.simSlotIndex,
                    displayName = info.displayName?.toString()
                        ?.takeIf { it.isNotBlank() }
                        ?: info.carrierName?.toString().orEmpty(),
                )
            }
    }

    private fun isRemovableEmbedded(info: SubscriptionInfo): Boolean =
        try {
            info.javaClass
                .getDeclaredMethod("isRemovableEmbedded").apply { isAccessible = true }
                .invoke(info) as? Boolean ?: false
        } catch (t: Throwable) {
            Log.w(TAG, "isRemovableEmbedded read failed", t)
            false
        }

    private fun areUiccApplicationsEnabled(info: SubscriptionInfo): Boolean? =
        try {
            info.javaClass
                .getDeclaredMethod("areUiccApplicationsEnabled").apply { isAccessible = true }
                .invoke(info) as? Boolean
        } catch (t: Throwable) {
            Log.w(TAG, "areUiccApplicationsEnabled read failed", t)
            null
        }
}
