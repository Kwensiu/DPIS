package io.github.kwensiu.dpis.updates

import java.net.URI

class UpdateCoordinator @JvmOverloads constructor(
    private val startupCheckIntervalMs: Long = DEFAULT_STARTUP_CHECK_INTERVAL_MS,
    private val failureRetryIntervalMs: Long = DEFAULT_FAILURE_RETRY_INTERVAL_MS,
) {
    init {
        require(startupCheckIntervalMs > 0L) { "startupCheckIntervalMs must be > 0" }
        require(failureRetryIntervalMs > 0L) { "failureRetryIntervalMs must be > 0" }
    }

    fun evaluateStartupCheck(state: State, nowMs: Long): StartupCheckGate {
        if (state.startupCheckInProgress) return StartupCheckGate(false, StartupCheckReason.CHECK_IN_PROGRESS, 0L, 0L, nowMs)
        val interval = if (state.lastUpdateCheckFailed) failureRetryIntervalMs else startupCheckIntervalMs
        val elapsed = nowMs - state.lastUpdateCheckTimestampMs
        val next = safeAdd(state.lastUpdateCheckTimestampMs, interval)
        return if (elapsed < interval) StartupCheckGate(false, StartupCheckReason.WAITING_FOR_INTERVAL, interval, elapsed, next)
        else StartupCheckGate(true, StartupCheckReason.ALLOWED, interval, elapsed, nowMs)
    }

    fun markStartupCheckStarted(state: State): State = if (state.startupCheckInProgress) state else copyWith(state, startupCheckInProgress = true)

    fun markStartupCheckFinished(state: State, finishedAtMs: Long, requestSucceeded: Boolean): State =
        copyWith(state, lastUpdateCheckTimestampMs = finishedAtMs, lastUpdateCheckFailed = !requestSucceeded, startupCheckInProgress = false)

    fun evaluatePromptDecision(state: State, remoteVersionCode: Int, remoteVersionName: String?, localVersionCode: Int, localVersionName: String?): PromptDecision {
        if (!isRemoteVersionNewer(remoteVersionCode, remoteVersionName, localVersionCode, localVersionName)) return PromptDecision(false, PromptReason.REMOTE_NOT_NEWER)
        if (remoteVersionCode <= state.lastPromptedUpdateVersionCode) return PromptDecision(false, PromptReason.ALREADY_PROMPTED)
        return PromptDecision(true, PromptReason.SHOULD_PROMPT)
    }

    fun markPromptedVersion(state: State, promptedVersionCode: Int): State = copyWith(state, lastPromptedUpdateVersionCode = maxOf(0, promptedVersionCode))

    fun requestDownloadStart(state: State, downloadUrl: String?): DownloadDecision {
        if (state.downloadInProgress) return DownloadDecision(state, false, DownloadStartReason.ALREADY_IN_PROGRESS, null)
        if (downloadUrl.isNullOrBlank()) return DownloadDecision(state, false, DownloadStartReason.EMPTY_URL, null)
        val trimmed = downloadUrl.trim()
        val parsed = try { URI.create(trimmed) } catch (_: IllegalArgumentException) { return DownloadDecision(state, false, DownloadStartReason.INVALID_URL, null) }
        if (!parsed.scheme.equals("https", ignoreCase = true)) return DownloadDecision(state, false, DownloadStartReason.HTTPS_REQUIRED, null)
        return DownloadDecision(copyWith(state, downloadInProgress = true, downloadCancelRequested = false), true, DownloadStartReason.STARTED, trimmed)
    }

    fun requestDownloadCancel(state: State): State = if (!state.downloadInProgress) state else copyWith(state, downloadCancelRequested = true)

    fun markDownloadFinished(state: State): State = if (!state.downloadInProgress && !state.downloadCancelRequested) state else copyWith(state, downloadInProgress = false, downloadCancelRequested = false)

    enum class StartupCheckReason { ALLOWED, CHECK_IN_PROGRESS, WAITING_FOR_INTERVAL }
    class StartupCheckGate(
        @JvmField val shouldStart: Boolean,
        @JvmField val reason: StartupCheckReason,
        @JvmField val requiredIntervalMs: Long,
        @JvmField val elapsedMs: Long,
        @JvmField val nextAllowedAtMs: Long,
    )
    enum class PromptReason { SHOULD_PROMPT, REMOTE_NOT_NEWER, ALREADY_PROMPTED }
    class PromptDecision(
        @JvmField val shouldPrompt: Boolean,
        @JvmField val reason: PromptReason,
    )
    enum class DownloadStartReason { STARTED, ALREADY_IN_PROGRESS, EMPTY_URL, INVALID_URL, HTTPS_REQUIRED }
    class DownloadDecision(
        @JvmField val nextState: State,
        @JvmField val started: Boolean,
        @JvmField val reason: DownloadStartReason,
        @JvmField val normalizedUrl: String?,
    )

    private fun copyWith(
        state: State,
        lastUpdateCheckTimestampMs: Long = state.lastUpdateCheckTimestampMs,
        lastUpdateCheckFailed: Boolean = state.lastUpdateCheckFailed,
        lastPromptedUpdateVersionCode: Int = state.lastPromptedUpdateVersionCode,
        startupCheckInProgress: Boolean = state.startupCheckInProgress,
        downloadInProgress: Boolean = state.downloadInProgress,
        downloadCancelRequested: Boolean = state.downloadCancelRequested,
    ) = State(
        lastUpdateCheckTimestampMs,
        lastUpdateCheckFailed,
        lastPromptedUpdateVersionCode,
        startupCheckInProgress,
        downloadInProgress,
        downloadCancelRequested,
    )

    class State constructor(
        @JvmField val lastUpdateCheckTimestampMs: Long,
        @JvmField val lastUpdateCheckFailed: Boolean,
        lastPromptedUpdateVersionCode: Int,
        @JvmField val startupCheckInProgress: Boolean,
        @JvmField val downloadInProgress: Boolean,
        downloadCancelRequested: Boolean,
    ) {
        @JvmField val lastPromptedUpdateVersionCode = maxOf(0, lastPromptedUpdateVersionCode)
        @JvmField val downloadCancelRequested = downloadInProgress && downloadCancelRequested

        companion object {
            @JvmStatic fun initial(lastUpdateCheckTimestampMs: Long, lastUpdateCheckFailed: Boolean, lastPromptedUpdateVersionCode: Int) = State(lastUpdateCheckTimestampMs, lastUpdateCheckFailed, lastPromptedUpdateVersionCode, false, false, false)
            @JvmStatic fun empty() = initial(0L, false, 0)
        }
    }

    companion object {
        const val DEFAULT_STARTUP_CHECK_INTERVAL_MS: Long = 12L * 60L * 60L * 1000L
        const val DEFAULT_FAILURE_RETRY_INTERVAL_MS: Long = 30L * 60L * 1000L
        private val leadingNumberPattern = Regex("^(\\d+)")

        @JvmStatic fun isRemoteVersionNewer(remoteCode: Int, remoteName: String?, localCode: Int, localName: String?): Boolean {
            if (remoteCode > localCode) return true
            if (remoteCode < localCode) return false
            return compareSemVer(remoteName, localName) > 0
        }

        @JvmStatic fun compareSemVer(left: String?, right: String?): Int {
            val a = parseSemVer(left) ?: return 0
            val b = parseSemVer(right) ?: return 0
            for (i in 0..2) if (a[i] != b[i]) return if (a[i] > b[i]) 1 else -1
            return 0
        }

        @JvmStatic fun parseSemVer(value: String?): IntArray? {
            if (value == null) return null
            var normalized = value.trim()
            if (normalized.startsWith("v") || normalized.startsWith("V")) normalized = normalized.substring(1)
            val segments = normalized.split(".")
            if (segments.size < 3) return null
            val result = IntArray(3)
            for (i in 0..2) {
                val match = leadingNumberPattern.find(segments[i]) ?: return null
                result[i] = match.groupValues[1].toIntOrNull() ?: return null
            }
            return result
        }

        private fun safeAdd(left: Long, right: Long): Long = when {
            right > 0L && left > Long.MAX_VALUE - right -> Long.MAX_VALUE
            right < 0L && left < Long.MIN_VALUE - right -> Long.MIN_VALUE
            else -> left + right
        }
    }
}
