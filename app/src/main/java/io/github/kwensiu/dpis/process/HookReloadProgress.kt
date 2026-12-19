package io.github.kwensiu.dpis.process

internal data class HookReloadProgressSnapshot(
    val total: Int,
    val completed: Int,
    val unsuccessful: Int,
    val unconfirmed: Int,
    val firstFailure: HookReloadFailure? = null,
) {
    val representativeFailureReason: HookReloadFailure.Reason?
        get() = firstFailure?.reason ?:
            HookReloadFailure.Reason.UNCONFIRMED.takeIf { unconfirmed > 0 }
}

internal data class HookReloadFailure(
    val reason: Reason,
    val detail: String? = null,
) {
    enum class Reason {
        REFUSED,
        FRAMEWORK_FAILED,
        UNSUPPORTED,
        IN_PROGRESS,
        PROCESS_DIED,
        SUBMISSION_FAILED,
        UNCONFIRMED,
    }
}

internal class HookReloadProgress(
    private val total: Int,
    private val onUpdate: (HookReloadProgressSnapshot) -> Unit,
) {
    private val completedTargets = BooleanArray(total)
    private var completed = 0
    private var unsuccessful = 0
    private var firstFailure: HookReloadFailure? = null
    private var acceptingResults = true

    @Synchronized
    fun complete(targetIndex: Int, failure: HookReloadFailure? = null): Boolean {
        if (!acceptingResults || completedTargets[targetIndex]) return false
        completedTargets[targetIndex] = true
        completed++
        if (failure != null) {
            unsuccessful++
            if (firstFailure == null) firstFailure = failure
        }
        onUpdate(snapshot())
        return true
    }

    @Synchronized
    fun finish(): HookReloadProgressSnapshot {
        acceptingResults = false
        return snapshot()
    }

    private fun snapshot() = HookReloadProgressSnapshot(
        total = total,
        completed = completed,
        unsuccessful = unsuccessful,
        unconfirmed = total - completed,
        firstFailure = firstFailure,
    )
}

internal sealed interface HookReloadOutcome {
    data object FrameworkInactive : HookReloadOutcome

    data class NotStarted(val reason: Reason) : HookReloadOutcome {
        enum class Reason {
            LEGACY_BUILD,
            API_UNSUPPORTED,
            QUERY_UNSUPPORTED,
            QUERY_FAILED,
            NO_TARGETS,
        }
    }

    data class Finished(val progress: HookReloadProgressSnapshot) : HookReloadOutcome
}
