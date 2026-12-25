package io.github.kwensiu.dpis.diagnostics

/** Selects how the target process participates in a diagnostic capture. */
enum class DiagnosticStartMode {
    CURRENT_PROCESS,
    RESTART_TARGET,
}


/**
 * Decides how long Perfetto may run for one diagnostic capture.
 *
 * Perfetto is an optional evidence source. A capture without it still collects runtime events,
 * timeline entries, and the diagnostic package, so a disabled toggle must shorten the trace and
 * never reject the session: users who leave the toggle at its default would otherwise be unable
 * to start any capture from the diagnostic page.
 *
 * A result of `0` means "do not request a trace"; [io.github.kwensiu.dpis.diagnostics.ui.Coordinator]
 * reads every non-positive duration that way.
 */
object DiagnosticCapturePlan {
    fun perfettoDurationMs(
        perfettoEnabled: Boolean,
        durationEnabled: Boolean,
        durationSeconds: Int,
        defaultDurationMs: Long,
    ): Long = when {
        !perfettoEnabled -> 0L
        durationEnabled -> durationSeconds.coerceAtLeast(1) * 1_000L
        else -> defaultDurationMs
    }
}
