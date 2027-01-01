package io.github.kwensiu.dpis.diagnostics.device

import io.github.kwensiu.dpis.diagnostics.ProcessPerformance
import io.github.kwensiu.dpis.diagnostics.ProcessPerformance.RouteSnapshot
import io.github.kwensiu.dpis.root.RootAppProcessLauncher.ShellResult
import io.github.kwensiu.dpis.runtime.transport.SecureProcessLauncher
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import io.github.kwensiu.dpis.diagnostics.RuntimeBridgeEvents
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.Volatile

object RuntimeTransport {
    private const val DIRECTORY = "/data/local/tmp/dpis-feedback-diagnostic"
    private val MARKER_FILE = DIRECTORY + "/active-session"
    private const val SESSION_PROPERTY = "debug.dpis.diag.session"
    private const val EVENT_FILE_NAME = "runtime-events.jsonl"
    private val MAX_EXPORT_BYTES = 256L * 1024L
    private const val REMOTE_ADVERTISEMENT_TTL_NANOS = 1_000_000_000L
    private const val REMOTE_REFRESH_WAIT_MILLIS = 250L

    @Volatile
    private var activeSession: Session? = null

    private data class RemoteAdvertisement(
        val sessionId: String?,
        val markerVisible: Boolean,
        val propertyVisible: Boolean,
        val checkedAtNanos: Long,
    )

    private val EMPTY_REMOTE_ADVERTISEMENT =
        RemoteAdvertisement(null, false, false, Long.MIN_VALUE)

    private class RemoteRefreshState {
        val completed = CountDownLatch(1)

        @Volatile
        var result: RemoteAdvertisement = EMPTY_REMOTE_ADVERTISEMENT
    }

    @Volatile
    private var remoteAdvertisement = EMPTY_REMOTE_ADVERTISEMENT
    private var remoteRefreshInFlight: RemoteRefreshState? = null

    private var remoteMarkerReader: () -> String = ::readMarkerEventPath
    private var remotePropertyReader: () -> String = { readSystemProperty(SESSION_PROPERTY) }
    private var remoteClock: () -> Long = System::nanoTime
    @Volatile
    private var beforeRemoteRefreshLockHookForTest: (() -> Unit)? = null
    private val STATE_LOCK = Any()
    private val REMOTE_STATE_LOCK = Any()
    // Each shell checks ownership and clears the marker/property in separate commands.
    // Serialize those writes with publication without making local detach or readers wait for root.
    private val SESSION_COMMAND_LOCK = Any()

    private fun ShellRunner.runSessionCommand(command: String): ShellResult =
        synchronized(SESSION_COMMAND_LOCK) { run(command) }

    @Volatile
    private var eventFileOwnerUidForTest: Int? = null
    private val CLOSED_EVENT_PATHS = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var transportClosing = false

    @Volatile
    private var appendSuccessHookForTest: (() -> Unit)? = null
    @Volatile
    private var appendAttemptHookForTest: (() -> Unit)? = null
    private val eventWriter: RuntimeEventWriter = RuntimeEventWriter(
        isPathClosed = ::isEventPathClosed,
        appendBatch = { eventPath, bytes ->
            appendAttemptHookForTest?.invoke()
            val appendResult = synchronized(STATE_LOCK) {
                if (!eventWriter.isWritableEventPath(eventPath)) {
                    RuntimeEventWriter.AppendResult(
                        succeeded = false,
                        correlationId = "unknown",
                        failureMessage = "event path unavailable: $eventPath",
                    )
                } else {
                    try {
                        Files.write(
                            File(eventPath).toPath(),
                            bytes,
                            StandardOpenOption.APPEND,
                        )
                        RuntimeEventWriter.AppendResult(
                            succeeded = true,
                            correlationId = correlationIdForEventPath(eventPath),
                        )
                    } catch (exception: IOException) {
                        RuntimeEventWriter.AppendResult(
                            succeeded = false,
                            correlationId = correlationIdForEventPath(eventPath),
                            failureMessage = appendFailureMessage(eventPath, bytes.size, exception),
                        )
                    } catch (exception: RuntimeException) {
                        RuntimeEventWriter.AppendResult(
                            succeeded = false,
                            correlationId = correlationIdForEventPath(eventPath),
                            failureMessage = appendFailureMessage(eventPath, bytes.size, exception),
                        )
                    }
                }
            }
            if (appendResult.succeeded) {
                appendSuccessHookForTest?.invoke()
            }
            appendResult
        },
        emitState = ::emitTransportState,
        exceptionSummary = ::exceptionSummary,
    )

    private val TRANSPORT_DIAGNOSTIC_LOCK = Any()
    private val LOGGED_TRANSPORT_STATES = HashSet<String>()
    private var loggedTransportSessionId = ""
    private const val MAX_TRANSPORT_STATE_DIAGNOSTICS = 16


    data class WriteStats(
        val enqueueCount: Long,
        val writeAttempt: Long,
        val writeSuccess: Long,
        val writeFailure: Long,
        val lastWriteError: String,
        val pending: Int,
        val dropped: Long,
        val writerAlive: Boolean,
    )

    @JvmStatic
    fun start(packageName: String?, shellRunner: ShellRunner?): Status {
        val targetPackage = packageName?.takeIf { it.isNotBlank() }
        if (targetPackage == null) {
            return Status.unavailable("runtime transport unavailable: target package is missing")
        }
        val sessionId = UUID.randomUUID().toString()
        val eventPath = DIRECTORY + "/" + sessionId + "-" + EVENT_FILE_NAME
        val runner = if (shellRunner != null)
            shellRunner
        else ShellRunner { command -> runSuCommand(command) }
        val ownerUid = eventFileOwnerUidForTest ?: currentProcessUid()
        // RuntimeTransport.record writes through the local active session, so the private
        // event file must belong to this process rather than the captured target package.
        val ownerCommand = if (ownerUid != null) {
            "chown " + ownerUid + " " + shellQuote(eventPath)
        } else if (shellRunner != null) {
            // JVM tests use injected runners with mockable Android APIs; the fake shell
            // does not create a real root-owned file.
            ":"
        } else {
            val reason = "runtime transport unavailable: writer UID not found"
            synchronized(STATE_LOCK) {
                transportClosing = false
                activeSession = Session("", false, reason)
            }
            return Status.unavailable(reason)
        }
        val result = runner.runSessionCommand(
            ("mkdir -p " + shellQuote(DIRECTORY)
                    + " && chmod 755 " + shellQuote(DIRECTORY)
                    + " && : > " + shellQuote(eventPath)
                    + " && " + ownerCommand
                    + " && chmod 600 " + shellQuote(eventPath)
                    + " && printf %s " + shellQuote(eventPath)
                    + " > " + shellQuote(MARKER_FILE)
                    + " && chmod 644 " + shellQuote(MARKER_FILE)
                    + " && setprop " + shellQuote(SESSION_PROPERTY) + " " + shellQuote(sessionId))
        )
        if (result.code() != 0) {
            synchronized(STATE_LOCK) {
                transportClosing = false
                activeSession = Session(
                    "", false,
                    "runtime transport unavailable: " + compact(result.output())
                )
            }
            return Status.unavailable(activeSession!!.reason)
        }
        synchronized(STATE_LOCK) {
            activeSession?.eventPath?.takeIf { it.isNotBlank() }?.let(CLOSED_EVENT_PATHS::add)
            transportClosing = false
            CLOSED_EVENT_PATHS.remove(eventPath)
            activeSession = Session(eventPath, true, "")
            clearRemoteAdvertisement()
        }
        return Status.available(eventPath)
    }

    internal fun stopSnapshot(owner: Status, shellRunner: ShellRunner?): Snapshot {
        // An older coordinator can finish after another has already published its session.
        val session = beginClosing(owner)
            ?: return Snapshot.unavailable("runtime transport unavailable: session no longer active")
        // Records that entered before the closing gate still belong to this
        // snapshot. Flush them before the path is marked closed and removed.
        eventWriter.flush()
        closeEventPath(session)
        if (!session.available) {
            return Snapshot.unavailable(session.reason)
        }
        val runner = if (shellRunner != null)
            shellRunner
        else ShellRunner { command -> runSuCommand(command) }
        val fileMetrics = readFileMetrics(runner, session.eventPath)
        val readResult = runner.runSessionCommand(
            ("cat "
                    + shellQuote(session.eventPath)
                    + " 2>/dev/null | head -c "
                    + MAX_EXPORT_BYTES
                    + "; rm -f "
                    + shellQuote(session.eventPath)
                    + "; " + guardedMarkerCleanup(session.eventPath)
                    + "; " + guardedPropertyCleanup(session.eventPath))
        )
        if (readResult.code() != 0) {
            return Snapshot.unavailable(
                "runtime transport unavailable: " + compact(readResult.output()),
                fileMetrics.bytes,
                fileMetrics.lines,
                0,
                MAX_EXPORT_BYTES,
                fileMetrics.bytes > MAX_EXPORT_BYTES,
            )
        }
        val events = RuntimeEventCodec.parse(readResult.output())
        return Snapshot.available(
            events,
            fileMetrics.bytes,
            fileMetrics.lines,
            events.size,
            MAX_EXPORT_BYTES,
            fileMetrics.bytes > MAX_EXPORT_BYTES,
        )
    }

    @JvmStatic
    fun peekSnapshot(shellRunner: ShellRunner?): Snapshot {
        val session = activeSession
        if (session == null) {
            return Snapshot.unavailable("runtime transport unavailable: not started")
        }
        if (!session.available) {
            return Snapshot.unavailable(session.reason)
        }
        val runner = if (shellRunner != null)
            shellRunner
        else ShellRunner { command -> runSuCommand(command) }
        val readResult = runner.run(
            ("cat "
                    + shellQuote(session.eventPath)
                    + " 2>/dev/null | head -c "
                    + MAX_EXPORT_BYTES)
        )
        if (readResult.code() != 0) {
            return Snapshot.unavailable(
                "runtime transport unavailable: " + compact(readResult.output())
            )
        }
        return Snapshot.available(RuntimeEventCodec.parse(readResult.output()))
    }

    @JvmStatic
    fun cancel(shellRunner: ShellRunner?) {
        cancel(null, shellRunner) { it.run() }
    }

    internal fun cancel(owner: Status?, shellRunner: ShellRunner?, cleanup: Executor) {
        // Detach now. A queued cleanup must never look up the next capture's active session.
        val session = beginClosing(owner)
        closeEventPath(session)
        if (session == null || !session.available) {
            return
        }
        cleanup.execute {
            val runner = shellRunner ?: ShellRunner(::runSuCommand)
            runner.runSessionCommand(
                "rm -f " + shellQuote(session.eventPath) +
                    "; " + guardedMarkerCleanup(session.eventPath) +
                    "; " + guardedPropertyCleanup(session.eventPath),
            )
        }
    }

    @JvmStatic
    fun record(category: String?, stage: String?, packageName: String?, message: String?) {
        record(category, "", "", stage, packageName, message, "", "")
    }

    @JvmStatic
    fun record(
        category: String?,
        route: String?,
        stage: String?,
        packageName: String?,
        message: String?
    ) {
        record(category, route, "", stage, packageName, message, "", "")
    }

    @JvmStatic
    fun record(
        category: String?,
        route: String?,
        routeName: String?,
        stage: String?,
        packageName: String?,
        message: String?
    ) {
        record(category, route, routeName, stage, packageName, message, "", "")
    }

    @JvmStatic
    fun record(
        category: String?,
        route: String?,
        routeName: String?,
        stage: String?,
        packageName: String?,
        message: String?,
        entry: String?,
        plane: String?,
    ) {
        if (transportClosing) {
            return
        }
        val local = activeSession
        if (local != null && local.available) {
            enqueueLine(
                local.eventPath,
                RuntimeEventCodec.encode(
                    System.currentTimeMillis(),
                    local.sessionId ?: sessionIdFromEventPath(local.eventPath),
                    category, route, routeName, stage, packageName, message, entry, plane,
                ),
            )
            return
        }
    }

    /** Returns the active capture UUID for correlating app, bridge, and marker evidence. */
    @JvmStatic
    fun activeCorrelationId(): String {
        val session = activeSession
        if (session != null && session.available) {
            return session.sessionId ?: "unknown"
        }
        return resolveRemoteAdvertisement().sessionId ?: "unknown"
    }

    /**
     * Returns and clears the next target-process discovery diagnostic. It is
     * consumed by the bridge path so startup visibility failures remain in
     * the diagnostic package even when transport has no writable event file.
     */

    @JvmStatic
    fun flushForTest() {
        eventWriter.flush()
    }

    internal fun installRemoteAdvertisementForTest(
        readMarkerPath: () -> String = { "" },
        readPropertySessionId: () -> String,
        nowNanos: () -> Long = System::nanoTime,
        beforeRemoteRefreshLock: () -> Unit = {},
    ) {
        synchronized(STATE_LOCK) {
            transportClosing = false
            activeSession = null
            synchronized(REMOTE_STATE_LOCK) {
                remoteMarkerReader = readMarkerPath
                remotePropertyReader = readPropertySessionId
                remoteClock = nowNanos
                beforeRemoteRefreshLockHookForTest = beforeRemoteRefreshLock
                invalidateRemoteRefreshLocked()
                remoteAdvertisement = RemoteAdvertisement(null, false, false, Long.MIN_VALUE)
            }
        }
    }

    internal fun setEventFileOwnerUidForTest(uid: Int?) {
        eventFileOwnerUidForTest = uid
    }

    /** Test seam for exercising the app-process close gate with a real file. */
    internal fun installLocalSessionForTest(eventPath: String) {
        synchronized(STATE_LOCK) {
            transportClosing = false
            activeSession = Session(eventPath, true, "")
            clearRemoteAdvertisement()
            CLOSED_EVENT_PATHS.remove(eventPath)
        }
    }
    internal fun setAppendSuccessHookForTest(hook: (() -> Unit)?) {
        appendSuccessHookForTest = hook
    }
    internal fun setAppendAttemptHookForTest(hook: (() -> Unit)?) {
        appendAttemptHookForTest = hook
    }
    /**
     * Publishes a compact process-local performance aggregate. Unlike
     * [.record], this is emitted at a
     * bounded cadence by the target process and must not be called per hook
     * callback.
     */
    @JvmStatic
    fun recordPerformanceSnapshot(
        packageName: String?,
        processName: String?,
        pid: Int,
        routes: Map<String, ProcessPerformance.RouteSnapshot>?,
        counters: Map<String, Long> = emptyMap(),
    ) {
        if ((routes == null || routes.isEmpty()) && counters.isEmpty()) {
            return
        }
        val message = StringBuilder()
        message.append("process=").append(RuntimeEventCodec.valueOrDefault(processName, "unknown"))
            .append(",pid=").append(pid)
        val droppedLines = eventWriter.consumeDroppedLines()
        if (droppedLines > 0L) {
            message.append(",transportDroppedLines=").append(droppedLines)
        }
        for (entry
        in (routes ?: emptyMap()).entries) {
            val snapshot = entry.value
            message.append(";route=").append(entry.key)
                .append(",calls=").append(snapshot.calls)
                .append(",applied=").append(snapshot.applied)
                .append(",skipped=").append(snapshot.skipped)
                .append(",kept=").append(snapshot.kept)
                .append(",measuredCalls=").append(snapshot.measuredCalls)
            if (snapshot.sampleStride > 1) {
                message.append(",sampleStride=").append(snapshot.sampleStride)
            }
            if (snapshot.measuredCalls > 0) {
                message.append(",p50Us=").append(snapshot.p50Us)
                    .append(",p95Us=").append(snapshot.p95Us)
                    .append(",p99Us=").append(snapshot.p99Us)
            } else {
                message.append(",p50Us=unknown,p95Us=unknown,p99Us=unknown")
            }
            message.append(",maxUs=")
            if (snapshot.measuredCalls > 0 || snapshot.sampleStride > 0) {
                message.append(snapshot.maxUs)
            } else {
                message.append("unknown")
            }
            if (!snapshot.skipReasons.isEmpty()) {
                message.append(",skipReasons=")
                var first = true
                for (reason in snapshot.skipReasons.entries) {
                    if (!first) {
                        message.append('|')
                    }
                    message.append(reason.key).append(':').append(reason.value)
                    first = false
                }
            }
            if (!snapshot.pathCounts.isEmpty()) {
                message.append(",pathCounts=")
                var firstPath = true
                for (path in snapshot.pathCounts.entries) {
                    if (!firstPath) {
                        message.append('|')
                    }
                    message.append(path.key).append(':').append(path.value)
                    firstPath = false
                }
            }
        }
        if (counters.isNotEmpty()) {
            message.append(",counters=")
            var firstCounter = true
            for (counter in counters.entries) {
                if (!firstCounter) {
                    message.append('|')
                }
                message.append(counter.key).append(':').append(counter.value)
                firstCounter = false
            }
        }
        record("performance", "runtime", "aggregate", packageName, message.toString())
        RuntimeBridgeEvents.emitPerformance(message.toString())
    }

    @JvmStatic
    fun statusForTest(): Status {
        val session = activeSession
        if (session == null) {
            return Status.unavailable("runtime transport unavailable: not started")
        }
        return if (session.available) Status.available(session.eventPath) else Status.unavailable(
            session.reason
        )
    }


    @JvmStatic
    val isCaptureActive: Boolean
        get() {
            val session = activeSession
            if (session != null && session.available) {
                return true
            }
            return resolveRemoteAdvertisement().sessionId != null
        }


    /**
     * Returns a compact process-entry diagnostic marker without writing any
     * event. App-process module entry calls this once, before hook hot paths,
     * so an active session can prove whether its marker/property was visible
     * to the injected process.
     */
    @JvmStatic
    fun activeSessionDiscoveryDetail(): String {
        val local = activeSession
        if (local != null && local.available) {
            return "source=local-session"
        }
        val advertisement = resolveRemoteAdvertisement()
        val sessionId = advertisement.sessionId
        if (!advertisement.markerVisible && !advertisement.propertyVisible) {
            return ""
        }
        return "source=remote-session" +
                ", available=" + (sessionId != null) +
                ", markerVisible=" + advertisement.markerVisible +
                ", propertyVisible=" + advertisement.propertyVisible +
                ", sessionId=" + (sessionId ?: "unknown")
    }

    @JvmStatic
    fun writeSelfTestEvent(
        packageName: String?,
        message: String?,
        shellRunner: ShellRunner?
    ): Boolean {
        val local = activeSession?.takeIf { it.available } ?: return false
        val eventPath = local.eventPath
        val runner = if (shellRunner != null)
            shellRunner
        else ShellRunner { command -> runSuCommand(command) }
        val line = RuntimeEventCodec.encode(
            System.currentTimeMillis(),
            local.sessionId ?: sessionIdFromEventPath(eventPath),
            "runtime", "self_test", "self_test", "self_test",
            packageName, message, "self-test", "app-process",
        )
        val result = runner.run(
            "printf %s\\\\n " + shellQuote(line) + " >> " + shellQuote(eventPath)
        )
        return result.code() == 0
    }

    /**
     * Return one internally consistent advertisement. Fresh volatile snapshots avoid taking the
     * monitor on capture checks in resource/font hooks; a stale/missing snapshot is rechecked
     * under the monitor before one caller performs the remote reads.
     */
    private fun resolveRemoteAdvertisement(): RemoteAdvertisement {
        if (transportClosing) return EMPTY_REMOTE_ADVERTISEMENT

        val cached = remoteAdvertisement
        if (isRemoteAdvertisementFresh(cached, remoteClock())) return cached

        beforeRemoteRefreshLockHookForTest?.invoke()
        val refreshState: RemoteRefreshState
        val ownsRefresh: Boolean
        synchronized(REMOTE_STATE_LOCK) {
            if (transportClosing) return EMPTY_REMOTE_ADVERTISEMENT

            val latest = remoteAdvertisement
            if (isRemoteAdvertisementFresh(latest, remoteClock())) {
                return latest
            }

            val inFlight = remoteRefreshInFlight
            if (inFlight != null) {
                refreshState = inFlight
                ownsRefresh = false
            } else {
                refreshState = RemoteRefreshState()
                remoteRefreshInFlight = refreshState
                ownsRefresh = true
            }
        }

        if (!ownsRefresh) {
            return try {
                if (refreshState.completed.await(REMOTE_REFRESH_WAIT_MILLIS, TimeUnit.MILLISECONDS)) {
                    refreshState.result
                } else {
                    remoteAdvertisement.takeIf { isRemoteAdvertisementFresh(it, remoteClock()) }
                        ?: EMPTY_REMOTE_ADVERTISEMENT
                }
            } catch (exception: InterruptedException) {
                Thread.currentThread().interrupt()
                EMPTY_REMOTE_ADVERTISEMENT
            }
        }

        var refreshed: RemoteAdvertisement? = null
        var failure: Throwable? = null
        try {
            // Keep filesystem/property I/O outside REMOTE_STATE_LOCK. The in-flight
            // state makes concurrent misses share this refresh instead of duplicating it.
            val markerPath = remoteMarkerReader()
            val propertySessionId = remotePropertyReader()
            val markerSessionId = sessionIdFromEventPath(markerPath)
            val advertisedPropertyId = propertySessionId.takeIf(::isSessionId)
            refreshed = RemoteAdvertisement(
                sessionId = advertisedPropertyId ?: markerSessionId,
                markerVisible = markerPath.isNotBlank(),
                propertyVisible = propertySessionId.isNotBlank(),
                checkedAtNanos = remoteClock(),
            )
        } catch (exception: Throwable) {
            failure = exception
        }

        val snapshot = refreshed
        val resolved = synchronized(REMOTE_STATE_LOCK) {
            val isCurrentRefresh = remoteRefreshInFlight === refreshState
            val selected = if (!isCurrentRefresh) {
                EMPTY_REMOTE_ADVERTISEMENT
            } else try {
                when {
                    transportClosing -> EMPTY_REMOTE_ADVERTISEMENT
                    isRemoteAdvertisementFresh(remoteAdvertisement, remoteClock()) ->
                        remoteAdvertisement
                    snapshot != null -> {
                        remoteAdvertisement = snapshot
                        snapshot
                    }
                    else -> EMPTY_REMOTE_ADVERTISEMENT
                }
            } catch (_: Throwable) {
                EMPTY_REMOTE_ADVERTISEMENT
            }
            if (isCurrentRefresh) {
                remoteRefreshInFlight = null
                refreshState.result = selected
                refreshState.completed.countDown()
            }
            selected
        }
        failure?.let { throw it }
        return resolved
    }

    private fun isRemoteAdvertisementFresh(
        advertisement: RemoteAdvertisement,
        nowNanos: Long,
    ): Boolean {
        if (advertisement.checkedAtNanos == Long.MIN_VALUE) return false
        val ageNanos = nowNanos - advertisement.checkedAtNanos
        return ageNanos >= 0L && ageNanos < REMOTE_ADVERTISEMENT_TTL_NANOS
    }

    private fun invalidateRemoteRefreshLocked() {
        val inFlight = remoteRefreshInFlight ?: return
        remoteRefreshInFlight = null
        inFlight.result = EMPTY_REMOTE_ADVERTISEMENT
        inFlight.completed.countDown()
    }

    private fun clearRemoteAdvertisement() {
        synchronized(REMOTE_STATE_LOCK) {
            invalidateRemoteRefreshLocked()
            remoteAdvertisement = EMPTY_REMOTE_ADVERTISEMENT
            beforeRemoteRefreshLockHookForTest = null
        }
    }

    private fun isSessionId(value: String): Boolean =
        value.matches("[0-9a-fA-F-]{36}".toRegex())

    private fun readMarkerEventPath(): String {
        val marker = File(MARKER_FILE)
        if (!marker.isFile) {
            return ""
        }
        try {
            val eventPath = String(
                Files.readAllBytes(marker.toPath()),
                StandardCharsets.UTF_8
            ).trim()
            return if (eventPath.startsWith(DIRECTORY + "/")) eventPath else ""
        } catch (ignored: IOException) {
            // The property fallback remains available when the marker is hidden.
            return ""
        } catch (ignored: RuntimeException) {
            return ""
        }
    }

    // The target process uses this property fallback when SELinux hides its capture-marker file.
    @Suppress("PrivateApi", "DiscouragedPrivateApi")
    private fun readSystemProperty(name: String?): String {
        try {
            val systemProperties = Class.forName("android.os.SystemProperties")
            val get = systemProperties.getDeclaredMethod(
                "get", String::class.java, String::class.java
            )
            try {
                get.isAccessible = true
            } catch (ignored: RuntimeException) {
                // LSPosed hosts may already expose the method. Keep the
                // invocation attempt even when hidden-API access cannot be
                // relaxed by this process.
            }
            val value = get.invoke(null, name, "")
            return if (value != null) value.toString().trim() else ""
        } catch (ignored: Throwable) {
            // A target process may be blocked from reading shell_data_file
            // markers by SELinux. The debug property is therefore the durable
            // remote-session discovery path and must fail closed silently.
            return ""
        }
    }

    private fun enqueueLine(eventPath: String?, line: String?) {
        if (transportClosing) return
        eventWriter.enqueueLine(eventPath, line + "\n")
    }

    @JvmStatic
    fun writeStats(): WriteStats {
        val stats = eventWriter.writeStats()
        return WriteStats(
            enqueueCount = stats.enqueueCount,
            writeAttempt = stats.writeAttempt,
            writeSuccess = stats.writeSuccess,
            writeFailure = stats.writeFailure,
            lastWriteError = stats.lastWriteError,
            pending = stats.pending,
            dropped = stats.dropped,
            writerAlive = stats.writerAlive,
        )
    }

    internal fun resetWriteStatsForTest() {
        eventWriter.resetWriteStatsForTest()
        synchronized(TRANSPORT_DIAGNOSTIC_LOCK) {
            LOGGED_TRANSPORT_STATES.clear()
            loggedTransportSessionId = ""
        }
    }

    /**
     * Emits one bounded transport diagnostic per state and path within a capture.
     *
     * WHAT IT IS FOR. Writer attempts, successes and failures include their event path so a
     * diagnostic can distinguish append failure from queue loss.
     *
     * WHY THE CAP IS SESSION-SCOPED. A process can host many captures, so a process-wide key set
     * would let old paths silence new sessions. The 16-key limit still bounds any one capture;
     * a new local or remote correlation id begins a fresh budget.
     *
     * WHEN TO OVERTURN. Replace this set when transport emits one bounded state summary per
     * session instead of individual path transitions.
     */
    private fun emitTransportState(
        eventPath: String,
        state: String,
        detail: String,
        correlationId: String? = null,
    ) {
        val key = "$state|$eventPath"
        val shouldEmit = synchronized(TRANSPORT_DIAGNOSTIC_LOCK) {
            val sessionId = correlationId ?: activeCorrelationId()
            if (loggedTransportSessionId != sessionId) {
                LOGGED_TRANSPORT_STATES.clear()
                loggedTransportSessionId = sessionId
            }
            key !in LOGGED_TRANSPORT_STATES &&
                LOGGED_TRANSPORT_STATES.size < MAX_TRANSPORT_STATE_DIAGNOSTICS &&
                LOGGED_TRANSPORT_STATES.add(key)
        }
        if (!shouldEmit) return
        RuntimeBridgeEvents.emitTransportDiagnostic(
            null,
            null,
            "state=$state,eventPath=${diagnosticValue(eventPath)},$detail",
            correlationId,
        )
    }

    internal fun emitTransportStateForTest(eventPath: String, state: String, detail: String) {
        emitTransportState(eventPath, state, detail)
    }

    private fun diagnosticValue(value: String): String =
        value.replace(',', ';').replace('\n', ' ').replace('\r', ' ')

    private fun exceptionSummary(exception: Throwable): String {
        val detail = exception.message?.trim().orEmpty()
        return if (detail.isBlank()) exception.javaClass.simpleName
        else exception.javaClass.simpleName + ": " + detail
    }

    private fun appendFailureMessage(eventPath: String, byteCount: Int, exception: Throwable): String {
        return "append denied: " + exceptionSummary(exception) +
                ",writer=" + writerIdentity() +
                ",bytes=" + byteCount +
                ",eventPath=" + eventPath
    }

    private fun writerIdentity(): String {
        val pid = try { android.os.Process.myPid() } catch (_: RuntimeException) { 0 }
        val uid = try { android.os.Process.myUid() } catch (_: RuntimeException) { 0 }
        return "pid=$pid,uid=$uid"
    }

    private fun currentProcessUid(): Int? = try {
        android.os.Process.myUid()
    } catch (_: RuntimeException) {
        null
    }



    private fun readFileMetrics(runner: ShellRunner, eventPath: String): FileMetrics {
        val result = runner.run(
            "wc -c " + shellQuote(eventPath) + " 2>/dev/null; " +
                    "wc -l " + shellQuote(eventPath) + " 2>/dev/null"
        )
        if (result.code() != 0) {
            return FileMetrics()
        }
        val values = result.output().lineSequence()
            .mapNotNull { line -> line.trim().split(Regex("\\s+"), limit = 2).firstOrNull()?.toLongOrNull() }
            .toList()
        return FileMetrics(
            bytes = values.getOrElse(0) { 0L }.coerceAtLeast(0L),
            lines = values.getOrElse(1) { 0L }.coerceAtLeast(0L),
        )
    }

    private fun beginClosing(owner: Status? = null): Session? {
        synchronized(STATE_LOCK) {
            if (owner != null && activeSession?.eventPath != owner.path) return null
            transportClosing = true
            val session = activeSession
            activeSession = null
            clearRemoteAdvertisement()
            return session
        }
    }

    private fun closeEventPath(session: Session?) {
        if (session == null || !session.available || session.eventPath.isBlank()) {
            return
        }
        synchronized(STATE_LOCK) {
            CLOSED_EVENT_PATHS.add(session.eventPath)
        }
        eventWriter.invalidatePath(session.eventPath)
    }

    private fun isEventPathClosed(eventPath: String): Boolean {
        if (CLOSED_EVENT_PATHS.isEmpty()) {
            return false
        }
        return synchronized(STATE_LOCK) { CLOSED_EVENT_PATHS.contains(eventPath) }
    }


    private fun guardedMarkerCleanup(eventPath: String): String {
        return "if [ \"$(cat " + shellQuote(MARKER_FILE) +
                " 2>/dev/null)\" = " + shellQuote(eventPath) +
                " ]; then rm -f " + shellQuote(MARKER_FILE) + "; fi"
    }

    private fun guardedPropertyCleanup(eventPath: String): String {
        val sessionId = sessionIdFromEventPath(eventPath) ?: return ":"
        return "if [ \"$(getprop " + shellQuote(SESSION_PROPERTY) +
                " 2>/dev/null)\" = " + shellQuote(sessionId) +
                " ]; then setprop " + shellQuote(SESSION_PROPERTY) + " ''; fi"
    }

    private fun correlationIdForEventPath(eventPath: String): String {
        val local = activeSession
        if (local != null && local.available && local.eventPath == eventPath) {
            return local.sessionId ?: sessionIdFromEventPath(eventPath) ?: "unknown"
        }
        return sessionIdFromEventPath(eventPath) ?: "unknown"
    }
    private fun sessionIdFromEventPath(eventPath: String): String? {
        val prefix = DIRECTORY + "/"
        val suffix = "-" + EVENT_FILE_NAME
        if (!eventPath.startsWith(prefix) || !eventPath.endsWith(suffix)) {
            return null
        }
        return eventPath.substring(prefix.length, eventPath.length - suffix.length)
            .takeIf(::isSessionId)
    }


    private fun runSuCommand(command: String?): ShellResult {
        var process: Process? = null
        try {
            process = SecureProcessLauncher.start("su", "-c", command)
            val output = StringBuilder()
            BufferedReader(
                InputStreamReader(process.inputStream, StandardCharsets.UTF_8)
            ).use { reader ->
                BufferedReader(
                    InputStreamReader(process.errorStream, StandardCharsets.UTF_8)
                ).use { errReader ->
                    readAll(reader, output)
                    readAll(errReader, output)
                }
            }
            return ShellResult(process.waitFor(), output.toString())
        } catch (exception: IOException) {
            return ShellResult(-1, exceptionMessage(exception))
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            return ShellResult(-1, exceptionMessage(exception))
        } finally {
            if (process != null) {
                process.destroy()
            }
        }
    }

    @Throws(IOException::class)
    private fun readAll(reader: BufferedReader, output: StringBuilder) {
        var line: String?
        while ((reader.readLine().also { line = it }) != null) {
            if (output.length > 0) {
                output.append('\n')
            }
            output.append(line)
        }
    }


    private fun shellQuote(value: String): String {
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun compact(value: String?): String {
        val normalized = RuntimeEventCodec.sanitize(value)
        return if (normalized.isEmpty()) "unknown" else normalized
    }

    private fun exceptionMessage(exception: Exception): String? {
        return if (exception.message != null)
            exception.message
        else
            exception.javaClass.simpleName
    }

    fun interface ShellRunner {
        fun run(command: String): ShellResult
    }


    private data class FileMetrics(
        val bytes: Long = 0L,
        val lines: Long = 0L,
    )

    class Status private constructor(
        @JvmField val available: Boolean,
        path: String?,
        message: String?
    ) {
        @JvmField
        val path: String
        @JvmField
        val message: String

        init {
            this.path = if (path != null) path else ""
            this.message = if (message != null) message else ""
        }

        companion object {
            @JvmStatic
            fun available(path: String?): Status {
                return Status(true, path, "runtime transport available")
            }

            @JvmStatic
            fun unavailable(message: String?): Status {
                return Status(false, "", message)
            }
        }
    }

    class Snapshot private constructor(
        @JvmField val available: Boolean,
        events: MutableList<String?>?,
        note: String?,
        @JvmField val fileBytes: Long,
        @JvmField val fileLines: Long,
        @JvmField val parsedEventCount: Int,
        @JvmField val exportLimitBytes: Long,
        @JvmField val exportTruncated: Boolean,
        @JvmField val writeStats: WriteStats,
    ) {
        @JvmField
        val events: MutableList<String?>
        @JvmField
        val note: String

        init {
            this.events =
                if (events != null) ArrayList<String?>(events) else mutableListOf<String?>()
            this.note = if (note != null) note else ""
        }

        companion object {
            @JvmStatic
            fun available(
                events: MutableList<String?>?,
                fileBytes: Long = 0L,
                fileLines: Long = 0L,
                parsedEventCount: Int = events?.size ?: 0,
                exportLimitBytes: Long = 0L,
                exportTruncated: Boolean = false,
                writeStats: WriteStats = RuntimeTransport.writeStats(),
            ): Snapshot {
                return Snapshot(
                    true,
                    events,
                    "",
                    fileBytes,
                    fileLines,
                    parsedEventCount,
                    exportLimitBytes,
                    exportTruncated,
                    writeStats,
                )
            }

            @JvmStatic
            fun unavailable(
                note: String?,
                fileBytes: Long = 0L,
                fileLines: Long = 0L,
                parsedEventCount: Int = 0,
                exportLimitBytes: Long = 0L,
                exportTruncated: Boolean = false,
                writeStats: WriteStats = RuntimeTransport.writeStats(),
            ): Snapshot {
                return Snapshot(
                    false,
                    mutableListOf<String?>(),
                    note,
                    fileBytes,
                    fileLines,
                    parsedEventCount,
                    exportLimitBytes,
                    exportTruncated,
                    writeStats,
                )
            }
        }
    }

    private class Session(eventPath: String?, val available: Boolean, reason: String?) {
        val eventPath: String
        val reason: String
        val sessionId: String?

        init {
            this.eventPath = if (eventPath != null) eventPath else ""
            this.reason = if (reason != null) reason else ""
            this.sessionId = sessionIdFromEventPath(this.eventPath)
        }
    }
}
