package io.github.kwensiu.dpis.diagnostics

/** Controls whether returning to DPIS can finish a diagnostic session automatically. */
enum class DiagnosticFinishMode {
    ON_RETURN,
    MANUAL,
}

/** Switching between DPIS pages starts the next Activity before stopping the previous one. */
internal class DiagnosticActivityVisibility<T : Any> {
    private val started = mutableSetOf<T>()

    fun onStarted(activity: T) {
        started.add(activity)
    }

    fun onStopped(activity: T, changingConfigurations: Boolean): Boolean =
        started.remove(activity) && started.isEmpty() && !changingConfigurations
}

object DiagnosticFinishPolicy {
    fun canFinishAfterDpisResume(
        running: Boolean,
        captureStarted: Boolean,
        finishing: Boolean,
        finishMode: DiagnosticFinishMode = DiagnosticFinishMode.ON_RETURN,
    ): Boolean = running && captureStarted && !finishing && finishMode == DiagnosticFinishMode.ON_RETURN
}
