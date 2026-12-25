package io.github.kwensiu.dpis.diagnostics

/** Controls whether returning to DPIS can finish a diagnostic session automatically. */
enum class DiagnosticFinishMode {
    ON_RETURN,
    MANUAL,
}

object DiagnosticFinishPolicy {
    fun canFinishAfterDpisResume(
        running: Boolean,
        captureStarted: Boolean,
        finishing: Boolean,
        finishMode: DiagnosticFinishMode = DiagnosticFinishMode.ON_RETURN,
    ): Boolean = running && captureStarted && !finishing && finishMode == DiagnosticFinishMode.ON_RETURN
}
