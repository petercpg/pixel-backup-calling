/*
 * Pixel Backup Calling
 * Single-Activity UI: status, prerequisites, per-SIM desired-state
 * toggles with current CarrierConfig values shown separately, and
 * the repair-disabled-card section. Partial failures are shown
 * explicitly; desired state is never presented as current state.
 */

package local.pixelbackupcalling

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku

class MainActivity : Activity() {
    private lateinit var scrollView: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var resultView: TextView
    private var suppressToggleEvents = false

    private val shizukuPermissionListener =
        Shizuku.OnRequestPermissionResultListener { _, _ ->
            runOnUiThread { refresh() }
        }

    private val switchResultReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                // EuiccManager result codes: 0 = OK, 1 = resolvable
                // error, 2 = error.
                val code = intent.getIntExtra(
                    "android.telephony.euicc.extra.EMBEDDED_SUBSCRIPTION_DETAILED_CODE",
                    -1,
                )
                showResult(
                    getString(R.string.result_switch_result, resultCode, code),
                )
                refresh()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registerReceiver(
            switchResultReceiver,
            IntentFilter(PrivilegedBroker.ACTION_SWITCH_RESULT),
            RECEIVER_NOT_EXPORTED,
        )
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(16)
            setPadding(pad, pad, pad, pad)
        }
        resultView = TextView(this).apply {
            textSize = 15f
            setPadding(0, dp(12), 0, dp(12))
        }
        // Target SDK 37 enforces edge-to-edge; without insets the
        // status bar / display cutout covers the first lines.
        scrollView = ScrollView(this).apply {
                addView(content)
                setOnApplyWindowInsetsListener { view, insets ->
                    val bars =
                        insets.getInsets(
                            WindowInsets.Type.systemBars() or
                                WindowInsets.Type.displayCutout(),
                        )
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                    insets
                }
            }
        setContentView(scrollView)
    }

    override fun onResume() {
        super.onResume()
        BackupCallingManager.initialize(this)
        BackupCallingManager.reapplySaved(this)
        refresh()
    }

    override fun onDestroy() {
        unregisterReceiver(switchResultReceiver)
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    private fun refresh() {
        val savedScrollY = if (::scrollView.isInitialized) scrollView.scrollY else 0
        content.removeAllViews()
        suppressToggleEvents = true

        addSectionTitle(R.string.section_status)
        addText(
            when {
                ShizukuState.isGranted() -> getString(R.string.status_shizuku_running_granted)
                ShizukuState.isRunning() -> getString(R.string.status_shizuku_running_denied)
                else -> getString(R.string.status_shizuku_not_running)
            },
        )
        val phoneGranted =
            checkSelfPermission(Manifest.permission.READ_PHONE_STATE) ==
                PackageManager.PERMISSION_GRANTED
        addText(
            getString(
                if (phoneGranted) {
                    R.string.status_phone_permission_granted
                } else {
                    R.string.status_phone_permission_denied
                },
            ),
        )
        if (ShizukuState.isRunning() && !ShizukuState.isGranted()) {
            addButton(R.string.button_grant_shizuku) { ShizukuState.requestPermission() }
        }
        if (!phoneGranted) {
            addButton(R.string.button_grant_phone) {
                requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), 2001)
            }
        }
        addButton(R.string.button_refresh) { refresh() }

        addSectionTitle(R.string.section_prerequisites)
        addText(getString(R.string.prereq_automatic_data_switching))
        addText(getString(R.string.prereq_wifi_calling))
        addText(getString(R.string.prereq_data_cost))
        addText(getString(R.string.prereq_tailscale))
        addText(getString(R.string.prereq_session_only))

        addSectionTitle(R.string.section_sims)
        val sims = if (phoneGranted) SimRepository.activeSims(this) else emptyList()
        if (sims.isEmpty()) {
            addText(getString(R.string.sims_empty))
        } else {
            sims.forEach { sim -> addSimRow(sim) }
        }

        addSectionTitle(R.string.section_repair)
        addText(getString(R.string.repair_description))
        // A regular app only sees active subscriptions; the disabled
        // profile is visible only under shell delegation, so ask the
        // broker and render candidates when it answers.
        val repairContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(repairContainer)
        val local = if (phoneGranted) SimRepository.stuckSubscriptions(this) else emptyList()
        renderRepairCandidates(repairContainer, local)
        if (ShizukuState.isGranted()) {
            BrokerClient.listSubscriptions(this) { result ->
                val candidates =
                    result.subscriptions?.mapNotNull { parseCandidate(it) }
                        ?: emptyList()
                runOnUiThread {
                    if (candidates.isNotEmpty()) {
                        renderRepairCandidates(repairContainer, candidates)
                    } else {
                        // Diagnostic: show what the broker actually
                        // returned so an empty candidate list is
                        // debuggable from the screen.
                        val lines = result.subscriptions
                        val diag =
                            if (lines == null) {
                                "broker: no subscription list" +
                                    (result.message?.let { " ($it)" } ?: "")
                            } else {
                                "broker: ${lines.size} subscriptions\n" +
                                    lines.joinToString("\n")
                            }
                        repairContainer.addView(TextView(this).apply {
                            text = diag
                            textSize = 12f
                        })
                    }
                }
            }
        }

        if (resultView.parent != null) {
            (resultView.parent as ViewGroup).removeView(resultView)
        }
        content.addView(resultView)
        suppressToggleEvents = false
        // Rebuilding the view tree must not yank the scroll position
        // (repair button is near the bottom).
        scrollView.post { scrollView.scrollTo(0, savedScrollY) }
    }

    private fun addSimRow(sim: SimInfo) {
        val title = listOf(sim.displayName, sim.carrierName)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" · ")
            .ifBlank { getString(R.string.sim_slot, sim.simSlotIndex + 1) }
        addText("$title (${getString(R.string.sim_slot, sim.simSlotIndex + 1)})", bold = true)
        addText(
            getString(
                R.string.sim_config_values,
                onOff(sim.crossSimImsAvailable),
                onOff(sim.opportunisticDataAllowed),
            ),
        )
        val toggle = Switch(this).apply {
            text = getString(R.string.sim_desired_state)
            isChecked = BackupCallingManager.isDesiredEnabled(this@MainActivity, sim)
            setOnCheckedChangeListener { _, checked ->
                if (!suppressToggleEvents) onToggle(sim, checked)
            }
        }
        content.addView(toggle)
    }

    private fun renderRepairCandidates(
        container: LinearLayout,
        candidates: List<StuckSubscription>,
    ) {
        container.removeAllViews()
        if (candidates.isEmpty()) {
            container.addView(TextView(this).apply {
                text = getString(R.string.repair_none)
                textSize = 15f
            })
        } else {
            candidates.forEach { sub -> addRepairRow(container, sub) }
        }
    }

    /** Parses subId|slot|onlyNtn|uiccEnabled|name from the broker. */
    private fun parseCandidate(line: String): StuckSubscription? {
        val parts = line.split("|", limit = 6)
        if (parts.size < 6) return null
        val subId = parts[0].toIntOrNull() ?: return null
        val cardId = parts[1].toIntOrNull() ?: -1
        val slot = parts[2].toIntOrNull() ?: return null
        val onlyNtn = parts[3] == "1"
        val uiccEnabled = parts[4]
        if (uiccEnabled != "0" && !(slot < 0 && !onlyNtn)) return null
        return StuckSubscription(subId, slot, parts[5], cardId)
    }

    private fun addRepairRow(
        container: LinearLayout,
        sub: StuckSubscription,
    ) {
        container.addView(TextView(this).apply {
            text = getString(
                R.string.repair_stuck_sim,
                sub.displayName.ifBlank { getString(R.string.sim_slot, sub.simSlotIndex + 1) },
                sub.simSlotIndex + 1,
            )
            textSize = 15f
        })
        container.addView(Button(this).apply {
            text = getString(R.string.repair_button)
            setOnClickListener { onRepair(sub) }
        })
    }

    private fun onToggle(
        sim: SimInfo,
        enabled: Boolean,
    ) {
        if (!ShizukuState.isGranted()) {
            showResult(getString(R.string.result_shizuku_required))
            refresh()
            return
        }
        showResult(getString(R.string.result_applying))
        BackupCallingManager.setEnabled(this, sim, enabled) { result ->
            runOnUiThread {
                showResult(
                    when {
                        result.isSuccess -> getString(R.string.result_applied)
                        result.isPartial -> getString(R.string.result_partial)
                        else -> getString(
                            R.string.result_failed,
                            result.message ?: "unknown error",
                        )
                    },
                )
                refresh()
            }
        }
    }

    private fun onRepair(sub: StuckSubscription) {
        if (!ShizukuState.isGranted()) {
            showResult(getString(R.string.result_shizuku_required))
            return
        }
        showResult(getString(R.string.result_applying))
        BrokerClient.repairDisabledCard(this, sub.subId, sub.cardId) { result ->
            runOnUiThread {
                showResult(
                    if (result.isConfigApplied) {
                        getString(R.string.result_repair_ok)
                    } else {
                        getString(
                            R.string.result_repair_failed,
                            result.message ?: "unknown error",
                        )
                    },
                )
                refresh()
            }
        }
    }

    private fun showResult(text: String) {
        resultView.text = text
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    private fun onOff(value: Boolean): String =
        getString(if (value) R.string.value_on else R.string.value_off)

    private fun addSectionTitle(resId: Int) {
        content.addView(
            TextView(this).apply {
                text = getString(resId)
                textSize = 20f
                setPadding(0, dp(20), 0, dp(8))
            },
        )
    }

    private fun addText(
        text: String,
        bold: Boolean = false,
    ) {
        content.addView(
            TextView(this).apply {
                this.text = text
                textSize = 15f
                if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(0, dp(4), 0, dp(4))
            },
        )
    }

    private fun addButton(
        resId: Int,
        onClick: () -> Unit,
    ) {
        content.addView(
            Button(this).apply {
                text = getString(resId)
                setOnClickListener { onClick() }
            },
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
