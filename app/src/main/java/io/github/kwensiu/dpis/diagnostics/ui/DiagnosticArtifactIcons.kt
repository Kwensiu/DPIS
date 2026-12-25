package io.github.kwensiu.dpis.diagnostics.ui

import androidx.annotation.DrawableRes
import io.github.kwensiu.dpis.R

/** Shared semantic icons for the five files emitted in a diagnostic package. */
@DrawableRes
internal fun diagnosticArtifactIcon(fileName: String): Int = when (fileName) {
    "diagnostic.txt" -> R.drawable.ic_draft_24
    "timeline.tsv", "module-effects.tsv", "workload-window.txt" -> R.drawable.ic_code_24
    "dpis-log.txt", "lsposed-log.txt" -> R.drawable.ic_bug_report_24
    "perfetto-trace.pftrace" -> R.drawable.ic_tune_24
    else -> R.drawable.ic_draft_24
}
