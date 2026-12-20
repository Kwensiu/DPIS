package io.github.kwensiu.dpis.diagnostics

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import io.github.kwensiu.dpis.BuildConfig
import java.io.File

/**
 * Debug-only marker endpoint for the external workload driver.
 *
 * The driver owns the actual gesture injection. This receiver only records the
 * elapsed/epoch boundaries in the same status stream as the automation host.
 */
class DiagnosticAutomationMarkerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (!BuildConfig.DEBUG || intent?.getStringExtra(EXTRA_TOKEN) != AUTOMATION_TOKEN) {
            return
        }
        if (intent.action == ACTION_STOP) {
            val sessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty()
            val label = intent.getStringExtra(EXTRA_LABEL).orEmpty()
            val requested = DiagnosticAutomationSessionRegistry.appendMarker(
                context,
                sessionId,
                label,
                "stop_requested",
            )
            val accepted = DiagnosticAutomationSessionRegistry.finish(sessionId)
            if (!requested) {
                android.util.Log.w(TAG, "ignored stale stop sessionId=$sessionId label=$label")
            } else {
                DiagnosticAutomationSessionRegistry.appendMarker(
                    context,
                    sessionId,
                    label,
                    if (accepted) "stop_accepted" else "stop_unavailable",
                )
            }
            return
        }
        val state = when (intent.action) {
            ACTION_WORKLOAD_START -> "workload_started"
            ACTION_WORKLOAD_END -> "workload_ended"
            else -> return
        }
        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty()
        val label = intent.getStringExtra(EXTRA_LABEL).orEmpty()
        if (!DiagnosticAutomationSessionRegistry.appendMarker(context, sessionId, label, state)) {
            android.util.Log.w(TAG, "ignored stale workload state=$state sessionId=$sessionId label=$label")
        }
    }

    private fun appendStatus(context: Context, sessionId: String, label: String, state: String) {
        val body = buildString {
            appendLine("state=$state")
            appendLine("sessionId=$sessionId")
            appendLine("emittedElapsedMs=${SystemClock.elapsedRealtime()}")
            appendLine("emittedEpochMs=${System.currentTimeMillis()}")
            appendLine("experimentLabel=$label")
        }
        runCatching { File(context.cacheDir, STATUS_FILE_NAME).appendText(body + "\n") }
    }

    companion object {
        private const val TAG = "DpisDiagnosticAutomationMarker"
        const val ACTION_WORKLOAD_START = "io.github.kwensiu.dpis.action.AUTOMATION_WORKLOAD_START"
        const val ACTION_WORKLOAD_END = "io.github.kwensiu.dpis.action.AUTOMATION_WORKLOAD_END"
        const val ACTION_STOP = DiagnosticAutomationActivity.ACTION_STOP
        const val EXTRA_TOKEN = "automationToken"
        const val EXTRA_LABEL = "experimentLabel"
        const val EXTRA_SESSION_ID = "automationSessionId"
        const val AUTOMATION_TOKEN = "dpis-debug-automation"
        private const val STATUS_FILE_NAME = "diagnostic-automation-status.txt"
    }
}
