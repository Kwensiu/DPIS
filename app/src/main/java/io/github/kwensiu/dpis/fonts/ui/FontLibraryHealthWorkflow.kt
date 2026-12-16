package io.github.kwensiu.dpis.fonts.ui

import android.app.Activity
import io.github.kwensiu.dpis.fonts.library.store.LibraryStore

/** Runs catalog health work away from the Activity and reports only semantic results. */
class FontLibraryHealthWorkflow(
    private val activity: Activity,
    private val store: LibraryStore,
    private val onRepairRequired: (LibraryStore.HealthReport) -> Unit,
    private val onRepairFinished: (LibraryStore.RepairResult) -> Unit,
) {
    fun scan() {
        Thread({
            val report = store.inspectHealth()
            if (report.missingPublishedFallbackCount <= 0 || activity.isFinishing) return@Thread
            activity.runOnUiThread { onRepairRequired(report) }
        }, "dpis-font-library-health").start()
    }

    fun repair() {
        Thread({
            val result = store.retryPublishedFallbacks()
            activity.runOnUiThread { onRepairFinished(result) }
        }, "dpis-font-library-publish-retry").start()
    }
}
