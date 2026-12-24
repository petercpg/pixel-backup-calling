/*
 * Pixel Backup Calling
 * Per-SIM desired state, persistence and reapply. Adapted from the
 * Essentials Backup Calling implementation (local commit b6707ab, MIT).
 *
 * CarrierConfig overrides are session-only on Android 16 QPR2 and
 * later, so desired state is reapplied on Shizuku binder received,
 * app start, and subscription changes.
 */

package local.pixelbackupcalling

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.telephony.SubscriptionManager
import android.util.Log
import java.util.concurrent.Executor
import java.util.concurrent.Executors

object BackupCallingManager {
    private const val TAG = "BackupCallingManager"
    private const val PREFS_NAME = "backup_calling_prefs"
    private const val KEY_ENABLED_SIMS = "enabled_sim_identity_keys"
    private const val REAPPLY_DEBOUNCE_MS = 2_000L
    private const val REAPPLY_MIN_INTERVAL_MS = 5_000L

    private val executor = Executors.newSingleThreadExecutor()
    // Lazy so unit tests can load this object without an Android runtime.
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var isSubscriptionListenerRegistered = false

    @Volatile
    private var lastReapplyAtMs = 0L

    private var pendingReapply: Runnable? = null

    /**
     * Stable-enough identity for a SIM across eSIM profile swaps. subId
     * changes when a profile is re-enabled, and ICCID needs
     * READ_PRIVILEGED_PHONE_STATE, so key by MCC/MNC and slot instead.
     * Two profiles from the same carrier in the same slot share a key,
     * and moving a SIM to the other slot changes its key; both are
     * acceptable for a per-SIM opt-in toggle.
     */
    fun simIdentityKey(
        mcc: String?,
        mnc: String?,
        simSlotIndex: Int,
        carrierName: String,
    ): String =
        if (!mcc.isNullOrBlank() && !mnc.isNullOrBlank()) {
            "$mcc-$mnc-$simSlotIndex"
        } else {
            "carrier:${carrierName.trim().lowercase()}@$simSlotIndex"
        }

    fun isDesiredEnabled(
        context: Context,
        sim: SimInfo,
    ): Boolean = sim.identityKey in enabledIdentityKeys(context)

    /**
     * Applies Backup Calling for one SIM and persists the desired state
     * when the CarrierConfig override went through, even if setting the
     * user flag failed, so a later reapply can retry the flag. When the
     * config itself could not be applied, nothing is persisted and the
     * toggle reverts. Callback runs on a background thread.
     */
    fun setEnabled(
        context: Context,
        sim: SimInfo,
        enabled: Boolean,
        callback: (BrokerResult) -> Unit,
    ) {
        val appContext = context.applicationContext
        BrokerClient.applyBackupCalling(appContext, sim.subId, enabled) { result ->
            if (result.isConfigApplied) {
                setDesiredEnabled(appContext, sim.identityKey, enabled)
            }
            callback(result)
        }
    }

    /** Registers the subscription-change listener once. Safe to call repeatedly. */
    fun initialize(context: Context) {
        if (isSubscriptionListenerRegistered) return
        val appContext = context.applicationContext
        val sm = appContext.getSystemService(SubscriptionManager::class.java) ?: return
        val listener =
            object : SubscriptionManager.OnSubscriptionsChangedListener() {
                override fun onSubscriptionsChanged() {
                    // eSIM profile swaps fire this in bursts; debounce so
                    // the new subscription is fully active before reapplying.
                    scheduleReapply(appContext)
                }
            }
        try {
            sm.addOnSubscriptionsChangedListener(
                Executor { runnable -> mainHandler.post(runnable) },
                listener,
            )
            isSubscriptionListenerRegistered = true
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot watch subscription changes without READ_PHONE_STATE", e)
        }
    }

    /** Reapplies desired state to every persisted SIM that is active now. */
    fun reapplySaved(context: Context) {
        val appContext = context.applicationContext
        val now = System.currentTimeMillis()
        if (now - lastReapplyAtMs < REAPPLY_MIN_INTERVAL_MS) return
        if (!ShizukuState.isGranted()) return
        lastReapplyAtMs = now
        executor.execute {
            val enabledKeys = enabledIdentityKeys(appContext)
            if (enabledKeys.isEmpty()) return@execute
            SimRepository.activeSims(appContext)
                .filter { it.identityKey in enabledKeys }
                .forEach { sim ->
                    val result =
                        BrokerClient.applyBackupCallingBlocking(appContext, sim.subId, true)
                    if (!result.isSuccess) {
                        Log.w(
                            TAG,
                            "Reapply incomplete for SIM slot ${sim.simSlotIndex + 1}: " +
                                result.message,
                        )
                    }
                }
        }
    }

    private fun scheduleReapply(context: Context) {
        pendingReapply?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable { reapplySaved(context) }
        pendingReapply = runnable
        mainHandler.postDelayed(runnable, REAPPLY_DEBOUNCE_MS)
    }

    private fun enabledIdentityKeys(context: Context): Set<String> =
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_ENABLED_SIMS, emptySet())
            ?.toSet()
            ?: emptySet()

    private fun setDesiredEnabled(
        context: Context,
        identityKey: String,
        enabled: Boolean,
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val keys = enabledIdentityKeys(context).toMutableSet()
        if (enabled) keys.add(identityKey) else keys.remove(identityKey)
        prefs.edit().putStringSet(KEY_ENABLED_SIMS, keys).apply()
    }
}
