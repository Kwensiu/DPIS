package com.dpis.module.diagnostics.device

import com.dpis.module.diagnostics.ProcessPerformance
import com.dpis.module.diagnostics.ProcessPerformance.RouteSnapshot
import com.dpis.module.root.RootAppProcessLauncher.ShellResult
import com.dpis.module.runtime.transport.SecureProcessLauncher
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.Volatile
import com.dpis.module.diagnostics.RuntimeBridgeEvents

object RuntimeTransport {
    private const val DIRECTORY = "/data/local/tmp/dpis-feedback-diagnostic"
    private val MARKER_FILE = DIRECTORY + "/active-session"
    private const val SESSION_PROPERTY = "debug.dpis.diag.session"
    private const val EVENT_FILE_NAME = "runtime-events.jsonl"
    private val MAX_EXPORT_BYTES = 256L * 1024L

    @Volatile
    private var activeSession: Session? = null

    @Volatile
    private var lastMarkerCheckMillis: Long = 0

    @Volatile
    private var remoteSession: RemoteSession? = null
    private val STATE_LOCK = Any()
    private val CLOSED_EVENT_PATHS = ConcurrentHashMap.newKeySet<String>()

    /**
     * Short-lived cache for the hot-path writability probe.
     *
     * [isWritableEventPath] is called from app-process hook events, so an unbuffered
     * `File.isFile` + `canWrite` pair per event showed up as lock contention and syscall cost on
     * the target's main thread. The path set is tiny (one active session), so a bounded map with
     * a short TTL removes the repeated stat without changing session semantics.
     */
    private val WRITABLE_PATH_CACHE = ConcurrentHashMap<String, WritablePathCheck>()
    private const val WRITABLE_PATH_TTL_NS = 1_000_000_000L
    private const val WRITABLE_PATH_CACHE_LIMIT = 16
    @Volatile
    private var transportClosing = false
    @Volatile
    private var pendingDiscoveryDiagnostic: String? = null
    private var discoveryAttempts = 0L
    private var unavailableDiscoveryCount = 0L
    private var firstUnavailableAtMillis = 0L
    private var lastUnavailableAtMillis = 0L
    private var lastDiscoveryEventPath = ""
    private const val MAX_PENDING_LINES = 8192
    private val PENDING_LINES: LinkedBlockingQueue<PendingLine> = LinkedBlockingQueue<PendingLine>(
        MAX_PENDING_LINES
    )
    private val WRITER_LOCK = Any()
    private val ENQUEUED_LINES = AtomicLong()
    private val WRITE_ATTEMPTS = AtomicLong()
    private val WRITE_SUCCESSES = AtomicLong()
    private val WRITE_FAILURES = AtomicLong()
    private val TOTAL_DROPPED_LINES = AtomicLong()
    private val LAST_WRITE_ERROR = AtomicReference("")
    private val DROPPED_LINES = AtomicLong()
    private val TRANSPORT_DIAGNOSTIC_LOCK = Any()
    private val LOGGED_TRANSPORT_STATES = HashSet<String>()
    private var loggedTransportSessionId = ""
    private const val MAX_TRANSPORT_STATE_DIAGNOSTICS = 16

    @Volatile
    private var writerThread: Thread? = null

    /**
     * Lines enqueued but not yet written or rejected.
     *
     * Counted from the enqueue side so a flush cannot observe an empty queue while a writer is
     * between taking a batch and accounting for it. [PENDING_LINES] alone misses the window
     * where the batch has left the queue but the write has not started.
     */
    private val OUTSTANDING_LINES = java.util.concurrent.atomic.AtomicLong(0L)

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
        val sessionId = UUID.randomUUID().toString()
        val eventPath = DIRECTORY + "/" + sessionId + "-" + EVENT_FILE_NAME
        val runner = if (shellRunner != null)
            shellRunner
        else ShellRunner { command -> runSuCommand(command) }
        val result = runner.run(
            ("mkdir -p " + shellQuote(DIRECTORY)
                    + " && chmod 755 " + shellQuote(DIRECTORY)
                    + " && : > " + shellQuote(eventPath)
                    + " && chmod 666 " + shellQuote(eventPath)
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
            remoteSession?.eventPath?.takeIf { it.isNotBlank() }?.let(CLOSED_EVENT_PATHS::add)
            transportClosing = false
            CLOSED_EVENT_PATHS.remove(eventPath)
            activeSession = Session(eventPath, true, "")
            remoteSession = null
            lastMarkerCheckMillis = 0L
            pendingDiscoveryDiagnostic = null
            discoveryAttempts = 0L
            unavailableDiscoveryCount = 0L
            firstUnavailableAtMillis = 0L
            lastUnavailableAtMillis = 0L
            lastDiscoveryEventPath = ""
        }
        return Status.available(eventPath)
    }

    @JvmStatic
    fun stopSnapshot(shellRunner: ShellRunner?): Snapshot {
        val session = beginClosing()
        // Records that entered before the closing gate still belong to this
        // snapshot. Flush them before the path is marked closed and removed.
        flushPendingWrites()
        closeEventPath(session)
        if (session == null) {
            return Snapshot.unavailable("runtime transport unavailable: not started")
        }
        if (!session.available) {
            return Snapshot.unavailable(session.reason)
        }
        val runner = if (shellRunner != null)
            shellRunner
        else ShellRunner { command -> runSuCommand(command) }
        val fileMetrics = readFileMetrics(runner, session.eventPath)
        val readResult = runner.run(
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
        val events = parseEvents(readResult.output())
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
        return Snapshot.available(parseEvents(readResult.output()))
    }

    @JvmStatic
    fun cancel(shellRunner: ShellRunner?) {
        val session = beginClosing()
        closeEventPath(session)
        if (session == null || !session.available) {
            return
        }
        val runner = if (shellRunner != null)
            shellRunner
        else ShellRunner { command -> runSuCommand(command) }
        runner.run(
            ("rm -f " + shellQuote(session.eventPath)
                    + "; " + guardedMarkerCleanup(session.eventPath)
                    + "; " + guardedPropertyCleanup(session.eventPath))
        )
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
                toLine(local.eventPath, local.sessionId, category, route, routeName, stage, packageName, message, entry, plane)
            )
            return
        }
        val remote = resolveRemoteSession()
        if (remote != null) {
            enqueueLine(
                remote.eventPath,
                toLine(remote.eventPath, remote.sessionId, category, route, routeName, stage, packageName, message, entry, plane)
            )
        }
    }

    /** Returns the active capture UUID for correlating app, bridge, and marker evidence. */
    @JvmStatic
    fun activeCorrelationId(): String {
        val session = activeSession
        if (session != null && session.available) {
            return session.sessionId ?: "unknown"
        }
        val remote = remoteSession
        if (remote != null && remote.available) {
            return remote.sessionId ?: "unknown"
        }
        val propertySessionId = readSystemProperty(SESSION_PROPERTY)
        return propertySessionId.takeIf { it.matches("[0-9a-fA-F-]{36}".toRegex()) } ?: "unknown"
    }

    /**
     * Returns and clears the next target-process discovery diagnostic. It is
     * consumed by the bridge path so startup visibility failures remain in
     * the diagnostic package even when transport has no writable event file.
     */
    @JvmStatic
    fun consumeDiscoveryDiagnostic(): String? {
        val diagnostic = pendingDiscoveryDiagnostic
        pendingDiscoveryDiagnostic = null
        return diagnostic
    }

    @JvmStatic
    fun flushForTest() {
        flushPendingWrites()
    }

    /** Test seam for exercising target-process discovery without shell globals. */
    internal fun installRemoteSessionForTest(eventPath: String, checkedAtMillis: Long = 0L) {
        synchronized(STATE_LOCK) {
            transportClosing = false
            activeSession = null
            remoteSession = RemoteSession.connected(eventPath)
            lastMarkerCheckMillis = checkedAtMillis
            CLOSED_EVENT_PATHS.remove(eventPath)
        }
    }

    /** Test seam for exercising the app-process close gate with a real file. */
    internal fun installLocalSessionForTest(eventPath: String) {
        synchronized(STATE_LOCK) {
            transportClosing = false
            activeSession = Session(eventPath, true, "")
            remoteSession = null
            lastMarkerCheckMillis = 0L
            CLOSED_EVENT_PATHS.remove(eventPath)
        }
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
        message.append("process=").append(valueOrDefault(processName, "unknown"))
            .append(",pid=").append(pid)
        val droppedLines = DROPPED_LINES.getAndSet(0L)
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
            message
                .append(",p50Us=").append(snapshot.p50Us)
                .append(",p95Us=").append(snapshot.p95Us)
                .append(",p99Us=").append(snapshot.p99Us)
                .append(",maxUs=").append(snapshot.maxUs)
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
    fun activeEventPath(): String {
        val session = activeSession
        if (session != null && session.available) {
            return session.eventPath
        }
        val remote = resolveRemoteSession()
        return if (remote != null) remote.eventPath else ""
    }

    @JvmStatic
    val isCaptureActive: Boolean
        get() {
            val session = activeSession
            if (session != null && session.available) {
                return true
            }
            return resolveRemoteSession() != null
        }

    /**
     * Diagnostic-only gate. A target process may see the active marker/property
     * while Java Files.canWrite() is denied by SELinux; bridge evidence must
     * still be allowed to describe that failed transport state.
     */
    @JvmStatic
    fun isCaptureAdvertised(): Boolean {
        if (transportClosing) return false
        val local = activeSession
        if (local != null && local.available) return true
        return readMarkerEventPath().isNotBlank() ||
                readSystemProperty(SESSION_PROPERTY).isNotBlank()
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
        val markerPath = readMarkerEventPath()
        val propertySessionId = readSystemProperty(SESSION_PROPERTY)
        val remote = resolveRemoteSession()
        if (remote == null) {
            return ""
        }
        return "source=remote-session" +
                ", markerVisible=" + !markerPath.isBlank() +
                ", propertyVisible=" + !propertySessionId.isBlank() +
                ", eventPath=" + remote.eventPath +
                ", attempts=" + discoveryAttempts +
                ", unavailableCount=" + unavailableDiscoveryCount +
                ", unavailableDurationMs=" +
                (if (firstUnavailableAtMillis > 0L) {
                    (System.currentTimeMillis() - firstUnavailableAtMillis).coerceAtLeast(0L)
                } else 0L)
    }

    @JvmStatic
    fun writeSelfTestEvent(
        packageName: String?,
        message: String?,
        shellRunner: ShellRunner?
    ): Boolean {
        val eventPath = activeEventPath()
        if (eventPath.isBlank()) {
            return false
        }
        val runner = if (shellRunner != null)
            shellRunner
        else ShellRunner { command -> runSuCommand(command) }
        val line = toLine(
            eventPath,
            sessionIdFromEventPath(eventPath),
            "runtime", "self_test", "self_test", "self_test",
            packageName, message, "self-test", "app-process"
        )
        val result = runner.run(
            "printf %s\\\\n " + shellQuote(line) + " >> " + shellQuote(eventPath)
        )
        return result.code() == 0
    }

    private fun resolveRemoteSession(): RemoteSession? {
        if (transportClosing) {
            return null
        }
        val now = System.currentTimeMillis()
        val cached = remoteSession
        if (cached != null && now - lastMarkerCheckMillis < 1000L) {
            if (!cached.available) {
                return null
            }
            return if (isWritableEventPath(cached.eventPath)) {
                cached
            } else {
                markRemoteSessionUnavailable(now, false, false)
            }
        }
        lastMarkerCheckMillis = now
        discoveryAttempts++
        val markerEventPath = readMarkerEventPath()
        val sessionId = readSystemProperty(SESSION_PROPERTY)
        val propertyEventPath = if (
            !sessionId.isBlank() && sessionId.matches("[0-9a-fA-F-]{36}".toRegex())
        ) {
            DIRECTORY + "/" + sessionId + "-" + EVENT_FILE_NAME
        } else {
            ""
        }
        val cachedPath = cached?.takeIf { it.available }?.eventPath.orEmpty()
        val discoveredPath = when {
            markerEventPath.isNotBlank() && isWritableEventPath(markerEventPath) -> markerEventPath
            propertyEventPath.isNotBlank() && isWritableEventPath(propertyEventPath) -> propertyEventPath
            markerEventPath.isNotBlank() -> markerEventPath
            propertyEventPath.isNotBlank() -> propertyEventPath
            else -> ""
        }
        if (discoveredPath.isNotBlank()) {
            // A newly advertised path is a new generation. Never fall back to
            // the old path when that generation is not yet writable.
            if (isWritableEventPath(discoveredPath)) {
                remoteSession = RemoteSession.connected(discoveredPath)
                CLOSED_EVENT_PATHS.remove(discoveredPath)
                noteDiscoveryConnected(
                    now,
                    discoveredPath,
                    markerEventPath.isNotBlank() && markerEventPath == discoveredPath,
                    propertyEventPath.isNotBlank() && propertyEventPath == discoveredPath,
                )
                return remoteSession
            }
            if (cachedPath == discoveredPath && isWritableEventPath(cachedPath)) {
                remoteSession = RemoteSession.connected(cachedPath)
                return remoteSession
            }
            return markRemoteSessionUnavailable(
                now,
                markerEventPath.isNotBlank(),
                propertyEventPath.isNotBlank(),
            )
        }
        if (cachedPath.isNotBlank() && isWritableEventPath(cachedPath)) {
            // Marker/property visibility can lag the actual event file. Keep
            // the known generation while its file remains writable.
            remoteSession = RemoteSession.connected(cachedPath)
            pendingDiscoveryDiagnostic = discoveryDiagnostic(
                state = "connected",
                markerVisible = false,
                propertyVisible = false,
                eventPath = cachedPath,
                now = now,
            )
            return remoteSession
        }
        return markRemoteSessionUnavailable(
            now,
            markerEventPath.isNotBlank(),
            propertyEventPath.isNotBlank(),
        )
    }

    private fun markRemoteSessionUnavailable(
        now: Long,
        markerVisible: Boolean,
        propertyVisible: Boolean,
    ): RemoteSession? {
        val stalePath = remoteSession?.takeIf { it.available }?.eventPath
        if (!stalePath.isNullOrBlank()) {
            CLOSED_EVENT_PATHS.add(stalePath)
        }
        unavailableDiscoveryCount++
        if (firstUnavailableAtMillis == 0L) {
            firstUnavailableAtMillis = now
        }
        lastUnavailableAtMillis = now
        remoteSession = RemoteSession.unavailable()
        pendingDiscoveryDiagnostic = discoveryDiagnostic(
            state = "unavailable",
            markerVisible = markerVisible,
            propertyVisible = propertyVisible,
            eventPath = "",
            now = now,
        )
        return null
    }

    private fun noteDiscoveryConnected(
        now: Long,
        eventPath: String,
        markerVisible: Boolean,
        propertyVisible: Boolean,
    ) {
        if (lastDiscoveryEventPath.isNotEmpty() && lastDiscoveryEventPath != eventPath) {
            discoveryAttempts = 1L
            unavailableDiscoveryCount = 0L
            firstUnavailableAtMillis = 0L
            lastUnavailableAtMillis = 0L
        }
        if (eventPath == lastDiscoveryEventPath && pendingDiscoveryDiagnostic != null) {
            return
        }
        lastDiscoveryEventPath = eventPath
        pendingDiscoveryDiagnostic = discoveryDiagnostic(
            state = "connected",
            markerVisible = markerVisible,
            propertyVisible = propertyVisible,
            eventPath = eventPath,
            now = now,
        )
    }

    private fun discoveryDiagnostic(
        state: String,
        markerVisible: Boolean,
        propertyVisible: Boolean,
        eventPath: String,
        now: Long,
    ): String {
        val unavailableDuration = if (firstUnavailableAtMillis > 0L) {
            (now - firstUnavailableAtMillis).coerceAtLeast(0L)
        } else {
            0L
        }
        return "state=$state" +
                ",attempts=$discoveryAttempts" +
                ",unavailableCount=$unavailableDiscoveryCount" +
                ",unavailableDurationMs=$unavailableDuration" +
                ",lastUnavailableAtMillis=$lastUnavailableAtMillis" +
                ",markerVisible=$markerVisible" +
                ",propertyVisible=$propertyVisible" +
                ",eventPath=$eventPath"
    }

    private fun readMarkerEventPath(): String {
        val marker = File(MARKER_FILE)
        if (!marker.isFile) {
            return ""
        }
        try {
            val eventPath = String(
                Files.readAllBytes(marker.toPath()),
                StandardCharsets.UTF_8
            ).trim { it <= ' ' }
            return if (eventPath.startsWith(DIRECTORY + "/")) eventPath else ""
        } catch (ignored: IOException) {
            // The property fallback remains available when the marker is hidden.
            return ""
        } catch (ignored: RuntimeException) {
            return ""
        }
    }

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
            return if (value != null) value.toString().trim { it <= ' ' } else ""
        } catch (ignored: Throwable) {
            // A target process may be blocked from reading shell_data_file
            // markers by SELinux. The debug property is therefore the durable
            // remote-session discovery path and must fail closed silently.
            return ""
        }
    }

    private fun enqueueLine(eventPath: String?, line: String?) {
        if (eventPath.isNullOrBlank() || transportClosing) {
            return
        }
        if (!PENDING_LINES.offer(PendingLine(eventPath, line + "\n"))) {
            DROPPED_LINES.incrementAndGet()
            TOTAL_DROPPED_LINES.incrementAndGet()
            return
        }
        OUTSTANDING_LINES.incrementAndGet()
        ENQUEUED_LINES.incrementAndGet()
        ensureWriter()
    }

    private fun ensureWriter() {
        if (writerThread?.isAlive == true) {
            return
        }
        synchronized(WRITER_LOCK) {
            if (writerThread?.isAlive == true) {
                return
            }
            val thread = Thread(Runnable {
                while (true) {
                    try {
                        val first = PENDING_LINES.take()
                        val batches = LinkedHashMap<String?, StringBuilder>()
                        appendToBatch(batches, first)
                        for (i in 1..63) {
                            val next = PENDING_LINES.poll()
                            if (next == null) {
                                break
                            }
                            appendToBatch(batches, next)
                        }
                        val batchLineCount = countLines(batches)
                        try {
                            for (entry in batches.entries) {
                                val eventPath = entry.key ?: continue
                                WRITE_ATTEMPTS.incrementAndGet()
                                emitTransportState(
                                    eventPath,
                                    "write-attempt",
                                    "batchLines=${countLines(entry.value)}",
                                )
                                if (!isWritableEventPath(eventPath)) {
                                    recordWriteFailure("event path unavailable: $eventPath")
                                    continue
                                }
                                try {
                                    synchronized(STATE_LOCK) {
                                        if (!isWritableEventPath(eventPath)) {
                                            continue
                                        }
                                        Files.write(
                                            File(eventPath).toPath(),
                                            entry.value.toString().toByteArray(StandardCharsets.UTF_8),
                                            StandardOpenOption.APPEND
                                        )
                                        WRITE_SUCCESSES.incrementAndGet()
                                        emitTransportState(eventPath, "write-success", "")
                                    }
                                } catch (ignored: IOException) {
                                    recordWriteFailure(exceptionSummary(ignored))
                                } catch (ignored: RuntimeException) {
                                    recordWriteFailure(exceptionSummary(ignored))
                                }
                            }
                        } finally {
                            synchronized(WRITER_LOCK) {
                                OUTSTANDING_LINES.addAndGet(-batchLineCount.toLong())
                                (WRITER_LOCK as Object).notifyAll()
                            }
                        }
                    } catch (ignored: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return@Runnable
                    } catch (ignored: Throwable) {
                        recordWriteFailure("writer thread: " + exceptionSummary(ignored))
                    } finally {
                        synchronized(WRITER_LOCK) {
                            if (writerThread === Thread.currentThread()) {
                                writerThread = null
                            }
                            (WRITER_LOCK as Object).notifyAll()
                        }
                    }
                }
            }, "DPIS-diagnostic-transport")
            thread.isDaemon = true
            writerThread = thread
            thread.start()
        }
    }

    private fun appendToBatch(
        batches: MutableMap<String?, StringBuilder>,
        line: PendingLine
    ) {
        val builder =
            batches.computeIfAbsent(line.eventPath) { ignored: String? -> StringBuilder() }
        builder.append(line.content)
    }

    private fun countLines(batches: MutableMap<String?, StringBuilder>): Int {
        var count = 0
        for (batch in batches.values) {
            count += countLines(batch)
        }
        return count
    }

    private fun countLines(batch: StringBuilder): Int {
        var count = 0
        for (i in 0..<batch.length) {
            if (batch[i] == '\n') {
                count++
            }
        }
        return count
    }

    private fun flushPendingWrites() {
        ensureWriter()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2L)
        synchronized(WRITER_LOCK) {
            // A line leaves PENDING_LINES on take() before the write starts, so the
            // queue alone can read as drained while a batch is still in flight.
            // OUTSTANDING_LINES is decremented only after a line is written or rejected.
            while (OUTSTANDING_LINES.get() > 0L && System.nanoTime() < deadline) {
                try {
                    (WRITER_LOCK as Object).wait(25L)
                } catch (ignored: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
            }
        }
    }

    @JvmStatic
    fun writeStats(): WriteStats {
        return WriteStats(
            enqueueCount = ENQUEUED_LINES.get(),
            writeAttempt = WRITE_ATTEMPTS.get(),
            writeSuccess = WRITE_SUCCESSES.get(),
            writeFailure = WRITE_FAILURES.get(),
            lastWriteError = LAST_WRITE_ERROR.get(),
            pending = PENDING_LINES.size,
            dropped = TOTAL_DROPPED_LINES.get(),
            writerAlive = writerThread?.isAlive == true,
        )
    }

    internal fun resetWriteStatsForTest() {
        // The writer is asynchronous. Drain any line left by the preceding
        // test before resetting counters, otherwise a late completion can
        // contaminate the next test's success/failure totals.
        flushPendingWrites()
        ENQUEUED_LINES.set(0L)
        WRITE_ATTEMPTS.set(0L)
        WRITE_SUCCESSES.set(0L)
        WRITE_FAILURES.set(0L)
        TOTAL_DROPPED_LINES.set(0L)
        LAST_WRITE_ERROR.set("")
        OUTSTANDING_LINES.set(0L)
        // A temp path can be recreated between tests while its previous
        // writability verdict is still inside the TTL, which would make a
        // fresh writable file look closed. The production cache is keyed by
        // path and only invalidated on close, so tests must drop it too.
        WRITABLE_PATH_CACHE.clear()
        synchronized(TRANSPORT_DIAGNOSTIC_LOCK) {
            LOGGED_TRANSPORT_STATES.clear()
            loggedTransportSessionId = ""
        }
    }

    private fun recordWriteFailure(message: String) {
        WRITE_FAILURES.incrementAndGet()
        val normalized = message.take(240)
        LAST_WRITE_ERROR.set(normalized)
        // The target app cannot read the UI-side write counters. Publish the first
        // failure for each path/error pair through the existing LSPosed bridge so
        // a capture can distinguish a rejected append from a dropped queue entry.
        emitTransportState(
            eventPath = normalized.substringAfterLast("event path unavailable: ", ""),
            state = "write-failure",
            detail = "error=${diagnosticValue(normalized)}," +
                "attempts=${WRITE_ATTEMPTS.get()},failures=${WRITE_FAILURES.get()}",
        )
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
    private fun emitTransportState(eventPath: String, state: String, detail: String) {
        val key = "$state|$eventPath"
        val shouldEmit = synchronized(TRANSPORT_DIAGNOSTIC_LOCK) {
            val sessionId = activeCorrelationId()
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
        )
    }

    internal fun emitTransportStateForTest(eventPath: String, state: String, detail: String) {
        emitTransportState(eventPath, state, detail)
    }

    private fun diagnosticValue(value: String): String =
        value.replace(',', ';').replace('\n', ' ').replace('\r', ' ')

    private fun exceptionSummary(exception: Throwable): String {
        val detail = exception.message?.trim().orEmpty()
        return if (detail.isBlank()) {
            exception.javaClass.simpleName
        } else {
            exception.javaClass.simpleName + ": " + detail
        }
    }

    private fun toLine(
        eventPath: String,
        sessionIdHint: String?,
        category: String?,
        route: String?,
        routeName: String?,
        stage: String?,
        packageName: String?,
        message: String?,
        entry: String?,
        plane: String?,
    ): String {
        val now = System.currentTimeMillis()
        val sessionId = sessionIdHint ?: sessionIdFromEventPath(eventPath) ?: "unknown"
        return ("{\"timestampMillis\":" + now
                + ",\"displayTime\":\"" + jsonEscape(formatTime(now)) + "\""
                + ",\"source\":\"runtime-transport\""
                + ",\"sessionId\":\"" + jsonEscape(sessionId) + "\""
                + ",\"correlationId\":\"" + jsonEscape(sessionId) + "\""
                + ",\"entry\":\"" + jsonEscape(valueOrDefault(entry, "unknown")) + "\""
                + ",\"plane\":\"" + jsonEscape(valueOrDefault(plane, "unknown")) + "\""
                + ",\"category\":\"" + jsonEscape(valueOrDefault(category, "runtime")) + "\""
                + ",\"route\":\"" + jsonEscape(valueOrDefault(route, "")) + "\""
                + ",\"routeName\":\"" + jsonEscape(valueOrDefault(routeName, "")) + "\""
                + ",\"stage\":\"" + jsonEscape(valueOrDefault(stage, "event")) + "\""
                + ",\"package\":\"" + jsonEscape(valueOrDefault(packageName, "unknown")) + "\""
                + ",\"message\":\"" + jsonEscape(sanitize(message)) + "\""
                + "}")
    }

    private fun parseEvents(raw: String?): MutableList<String?> {
        if (raw == null || raw.isBlank()) {
            return mutableListOf<String?>()
        }
        val events: MutableList<String?> = ArrayList<String?>()
        for (line in raw.split("\\R".toRegex()).dropLastWhile { it.isEmpty() }.toTypedArray()) {
            val timestampMillis = readLongField(line, "timestampMillis", 0L)
            val displayTime = readStringField(line, "displayTime")
            val sessionId = readStringField(line, "sessionId")
            val correlationId = readStringField(line, "correlationId")
            val entry = readStringField(line, "entry")
            val plane = readStringField(line, "plane")
            val category = readStringField(line, "category")
            val route = readStringField(line, "route")
            val routeName = readStringField(line, "routeName")
            val stage = readStringField(line, "stage")
            val packageName = readStringField(line, "package")
            val message = readStringField(line, "message")
            if (timestampMillis <= 0L || message.isBlank()) {
                continue
            }
            events.add(
                (valueOrDefault(displayTime, formatTime(timestampMillis))
                        + " source=runtime-transport"
                        + optionalPart("sessionId", sessionId)
                        + optionalPart("correlationId", correlationId)
                        + optionalPart("entry", entry)
                        + optionalPart("plane", plane)
                        + " category=" + valueOrDefault(category, "runtime")
                        + routePart(route)
                        + routeNamePart(routeName)
                        + " stage=" + valueOrDefault(stage, "event")
                        + " package=" + valueOrDefault(packageName, "unknown")
                        + " message=" + message)
            )
        }
        events.sortWith(compareBy { it.orEmpty() })
        return events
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

    private fun beginClosing(): Session? {
        synchronized(STATE_LOCK) {
            transportClosing = true
            val session = activeSession
            activeSession = null
            remoteSession = null
            lastMarkerCheckMillis = 0L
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
        WRITABLE_PATH_CACHE.remove(session.eventPath)
    }

    private fun isWritableEventPath(eventPath: String?): Boolean {
        if (eventPath.isNullOrBlank()) {
            return false
        }
        if (isEventPathClosed(eventPath)) {
            return false
        }
        // This runs on the target app's hot path, so the stat pair is cached for a short
        // interval instead of hitting the filesystem on every hook event. A closed path is
        // still rejected immediately above, and the cache is invalidated on close.
        val now = System.nanoTime()
        WRITABLE_PATH_CACHE[eventPath]?.let { cached ->
            if (now - cached.checkedAtNs < WRITABLE_PATH_TTL_NS) {
                return cached.writable
            }
        }
        val file = File(eventPath)
        val writable = file.isFile && file.canWrite()
        WRITABLE_PATH_CACHE[eventPath] = WritablePathCheck(writable, now)
        if (WRITABLE_PATH_CACHE.size > WRITABLE_PATH_CACHE_LIMIT) {
            WRITABLE_PATH_CACHE.clear()
            WRITABLE_PATH_CACHE[eventPath] = WritablePathCheck(writable, now)
        }
        return writable
    }

    private fun isEventPathClosed(eventPath: String): Boolean {
        if (CLOSED_EVENT_PATHS.isEmpty()) {
            return false
        }
        return synchronized(STATE_LOCK) { CLOSED_EVENT_PATHS.contains(eventPath) }
    }

    private class WritablePathCheck(
        @JvmField val writable: Boolean,
        @JvmField val checkedAtNs: Long,
    )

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

    private fun sessionIdFromEventPath(eventPath: String): String? {
        val prefix = DIRECTORY + "/"
        val suffix = "-" + EVENT_FILE_NAME
        if (!eventPath.startsWith(prefix) || !eventPath.endsWith(suffix)) {
            return null
        }
        return eventPath.substring(prefix.length, eventPath.length - suffix.length)
            .takeIf { it.matches("[0-9a-fA-F-]{36}".toRegex()) }
    }

    private fun routePart(route: String?): String {
        val normalized = valueOrDefault(route, "")
        return if (normalized.isEmpty()) "" else " route=" + normalized
    }

    private fun routeNamePart(routeName: String?): String {
        val normalized = valueOrDefault(routeName, "")
        return if (normalized.isEmpty()) "" else " routeName=" + normalized
    }

    private fun optionalPart(name: String, value: String?): String {
        val normalized = valueOrDefault(value, "")
        return if (normalized.isEmpty()) "" else " $name=" + normalized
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

    private fun readStringField(line: String, fieldName: String): String {
        val prefix = "\"" + fieldName + "\":\""
        var start = line.indexOf(prefix)
        if (start < 0) {
            return ""
        }
        start += prefix.length
        val value = StringBuilder()
        var escaped = false
        for (i in start..<line.length) {
            val ch = line.get(i)
            if (escaped) {
                value.append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == '"') {
                break
            } else {
                value.append(ch)
            }
        }
        return value.toString()
    }

    private fun readLongField(line: String, fieldName: String, fallback: Long): Long {
        val prefix = "\"" + fieldName + "\":"
        var start = line.indexOf(prefix)
        if (start < 0) {
            return fallback
        }
        start += prefix.length
        var end = start
        while (end < line.length && Character.isDigit(line.get(end))) {
            end++
        }
        try {
            return line.substring(start, end).toLong()
        } catch (exception: NumberFormatException) {
            return fallback
        }
    }

    private fun formatTime(millis: Long): String {
        return SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date(millis))
    }

    private fun shellQuote(value: String): String {
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun jsonEscape(value: String): String {
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
    }

    private fun sanitize(value: String?): String {
        return if (value == null) "" else value.replace('\n', ' ').replace('\r', ' ')
            .trim { it <= ' ' }
    }

    private fun valueOrDefault(value: String?, fallback: String): String {
        val normalized = if (value != null) value.trim { it <= ' ' } else ""
        return if (normalized.isEmpty()) fallback else normalized
    }

    private fun compact(value: String?): String {
        val normalized = sanitize(value)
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

    private class PendingLine(val eventPath: String?, val content: String?)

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

    private class RemoteSession(val available: Boolean, eventPath: String?) {
        val eventPath: String
        val sessionId: String?

        init {
            this.eventPath = if (eventPath != null) eventPath else ""
            this.sessionId = sessionIdFromEventPath(this.eventPath)
        }

        companion object {
            fun connected(eventPath: String?): RemoteSession {
                return RemoteSession(true, eventPath)
            }

            fun unavailable(): RemoteSession {
                return RemoteSession(false, "")
            }
        }
    }
}
