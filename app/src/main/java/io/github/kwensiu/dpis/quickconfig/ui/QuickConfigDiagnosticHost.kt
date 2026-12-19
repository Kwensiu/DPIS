package io.github.kwensiu.dpis.quickconfig.ui

import android.content.Intent
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.diagnostics.ui.LogGate
import io.github.kwensiu.dpis.quickconfig.QuickConfigActivity

/** Owns Quick Config's diagnostic lifecycle and its log-gating integration. */
internal class QuickConfigDiagnosticHost(
    activity: QuickConfigActivity,
    runtimeHost: QuickConfigRuntimeHost,
    persistCurrentConfig: (AppListItem) -> AppListItem?,
) {
    private val session = QuickConfigDiagnosticSession(
        activity,
        persistCurrentConfig = persistCurrentConfig,
        syncRuntimeForLaunch = runtimeHost::syncRuntimePropertiesForTargetLaunch,
    )

    fun onResume() = session.onResume()

    fun onStop() = session.onStop()

    fun onDestroy() = session.onDestroy()

    fun handleActivityResult(requestCode: Int, resultCode: Int, data: Intent?) =
        session.handleActivityResult(requestCode, resultCode, data)

    fun start(item: AppListItem, draft: EditorDraft) = session.start(item, draft)
}
