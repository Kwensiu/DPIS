package io.github.kwensiu.dpis.diagnostics

import io.github.kwensiu.dpis.config.ModulePackagePlan
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.hooks.HookExecutionPlan
import io.github.kwensiu.dpis.runtime.installation.ViewportInstallIntent
import java.lang.reflect.Executable
import java.lang.reflect.Member
import java.net.URLEncoder
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Emits low-volume diagnostic bridge events from injected runtime processes.
 *
 * The target app domain may be unable to append to the runtime transport
 * file, so bridge logs are the durable path for proving session discovery and
 * process-local aggregate publication. This object owns the diagnostic log
 * prefixes so runtime entrypoints only call semantic helpers.
 */
object RuntimeBridgeEvents {
    private const val BRIDGE_PREFIX = "DPIS "
    private const val SESSION_PREFIX = "DPIS_DIAG_SESSION"
    private const val HOT_PATH_PREFIX = "DPIS_DIAG_HOTPATH"
    private const val PLAN_PREFIX = "DPIS_DIAG_PLAN"
    private const val PERFORMANCE_PREFIX = "DPIS_DIAG_PERF"
    private const val MAX_PENDING_HOT_PATH_EVENTS = 4096
    private const val MAX_RETAINED_APPLIED_EVENTS = 16

    private sealed interface PendingHotPathEvent {
        data class Message(val value: String) : PendingHotPathEvent
        class Flush(val completed: CountDownLatch) : PendingHotPathEvent
    }

    private val pendingHotPathEvents =
        LinkedBlockingQueue<PendingHotPathEvent>(MAX_PENDING_HOT_PATH_EVENTS)
    private val retainedAppliedEvents = ArrayDeque<String>()
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private val dispatcherLock = java.lang.Object()
    private val droppedHotPathEvents = AtomicLong()

    @Volatile
    private var bridgeSink: BridgeSink? = null

    @Volatile
    private var dispatcherThread: Thread? = null

    private var dispatchingHotPathEvents = 0

    fun interface BridgeSink {
        fun log(message: String)
    }

    @JvmStatic
    fun setBridgeSink(sink: BridgeSink?) {
        bridgeSink = sink
        if (sink == null) {
            clearRetainedApplied()
            return
        }
        flushRetainedApplied()
    }

    @JvmStatic
    fun emitSessionDiscovery(packageName: String?, processName: String?) {
        try {
            val discovery = RuntimeTransport.activeSessionDiscoveryDetail()
            if (discovery.isBlank()) {
                return
            }
            emitBridgeMessage(
                "$SESSION_PREFIX process-entry: package=$packageName, process=$processName, " +
                        correlationFields("process-entry", "app-process") + ", $discovery",
            )
        } catch (_: Throwable) {
            // Diagnostic discovery must not affect target app startup.
        } finally {
            flushRetainedApplied()
        }
    }

    /** Emits the flavor-resolved viewport installation intent before registration. */
    @JvmStatic
    fun emitViewportInstallIntent(
        packageName: String?,
        ownerUserId: Int,
        processName: String,
        source: String,
        packagePlan: ModulePackagePlan,
        executionPlan: HookExecutionPlan,
        viewportInstallIntent: ViewportInstallIntent,
    ): RegistrationAttemptIdentity? {
        try {
            val targetPackage = packageName ?: return null
            if (!isTargetAppProcess(targetPackage, processName)) return null
            val correlationId = captureCorrelationId() ?: return null
            val attempt = RegistrationAttemptIdentity(
                packageName = targetPackage,
                ownerUserId = ownerUserId,
                processName = processName,
                source = source,
                attemptId = UUID.randomUUID().toString(),
                correlationId = correlationId,
            )
            val message =
                "$PLAN_PREFIX " + correlationFields("selected-viewport-install-intent", "app-process", correlationId) +
                        " source=target-process-plan category=viewport_install_intent route=viewport_install_intent" +
                        " stage=selected/pre-install process=${attempt.processName} package=${attempt.packageName}" +
                        " attemptId=${attempt.attemptId} ownerUserId=${attempt.ownerUserId}" +
                        " installSource=${encodeToken(attempt.source)}" +
                        " message=requestedViewportMode=${executionPlan.requestedViewportMode}," +
                        "resolvedViewportMode=${executionPlan.resolvedViewportMode}," +
                        "viewportEnabled=${executionPlan.viewportEnabled}," +
                        "viewportRoutes=${viewportInstallIntent.encode()}," +
                        "requestedFontMode=${packagePlan.targetFontMode}," +
                        "resolvedFontMode=${executionPlan.resolvedFontMode}," +
                        "fontEnabled=${executionPlan.resolvedFontMode != "off"}" +
                        ",resourcesHooksEnabled=${executionPlan.resourcesHooksEnabled}" +
                        ",resourcesWriteHooksEnabled=${executionPlan.resourcesWriteHooksEnabled}" +
                        ",resourcesImplHookEnabled=${executionPlan.resourcesImplHookEnabled}" +
                        ",resourcesReadHooksEnabled=${executionPlan.resourcesReadHooksEnabled}" +
                        ",hookDomains=${executionPlan.hookDomains}" +
                        ",hookDomainSource=${executionPlan.hookDomainSource}" +
                        ",builtinDomains=${executionPlan.builtinDomains}" +
                        ",unknownCustomDomains=${executionPlan.unknownCustomDomains}"
            return if (emitCaptureGatedBridgeMessage(message, correlationId)) attempt else null
        } catch (_: Throwable) {
            // Diagnostic plan publication must never affect hook installation.
            return null
        }
    }


    /** Emits the start of one eligible Flutter package-ready supplement invocation. */
    fun emitFlutterSupplementAttempt(
        packageName: String?,
        ownerUserId: Int,
        processName: String,
        source: String,
    ): RegistrationAttemptIdentity? {
        try {
            val targetPackage = packageName ?: return null
            if (!isTargetAppProcess(targetPackage, processName)) return null
            val correlationId = captureCorrelationId() ?: return null
            val attempt = RegistrationAttemptIdentity(
                packageName = targetPackage,
                ownerUserId = ownerUserId,
                processName = processName,
                source = source,
                attemptId = UUID.randomUUID().toString(),
                correlationId = correlationId,
                route = "flutter_package_ready_supplement",
            )
            val message =
                "$PLAN_PREFIX " + correlationFields("flutter-supplement-attempt", "app-process", correlationId) +
                        " source=target-process-flutter-supplement category=hook_plan route=${attempt.route}" +
                        " stage=supplement/invocation-began process=${attempt.processName} package=${attempt.packageName}" +
                        " attemptId=${attempt.attemptId} ownerUserId=${attempt.ownerUserId}" +
                        " installSource=${encodeToken(attempt.source)}"
            return if (emitCaptureGatedBridgeMessage(message, correlationId)) attempt else null
        } catch (_: Throwable) {
            // Diagnostic publication must never affect supplement installation.
            return null
        }
    }

    /** Emits the start of one eligible Modern typeface supplement invocation. */
    fun emitTypefaceSupplementAttempt(
        packageName: String?,
        ownerUserId: Int,
        processName: String,
        source: String,
    ): RegistrationAttemptIdentity? {
        try {
            val targetPackage = packageName ?: return null
            if (!isTargetAppProcess(targetPackage, processName)) return null
            val correlationId = captureCorrelationId() ?: return null
            val attempt = RegistrationAttemptIdentity(
                packageName = targetPackage,
                ownerUserId = ownerUserId,
                processName = processName,
                source = source,
                attemptId = UUID.randomUUID().toString(),
                correlationId = correlationId,
                route = "typeface_package_ready_supplement",
            )
            val message =
                "$PLAN_PREFIX " + correlationFields("typeface-supplement-attempt", "app-process", correlationId) +
                        " source=target-process-typeface-supplement category=hook_plan route=${attempt.route}" +
                        " stage=supplement/invocation-began process=${attempt.processName} package=${attempt.packageName}" +
                        " attemptId=${attempt.attemptId} ownerUserId=${attempt.ownerUserId}" +
                        " installSource=${encodeToken(attempt.source)}"
            return if (emitCaptureGatedBridgeMessage(message, correlationId)) attempt else null
        } catch (_: Throwable) {
            // Diagnostic publication must never affect supplement installation.
            return null
        }
    }
    /** Emits one eligible Modern QQ manager-metrics viewport supplement invocation. */
    fun emitQqManagerMetricsSupplementAttempt(
        packageName: String?,
        ownerUserId: Int,
        processName: String,
        source: String,
    ): RegistrationAttemptIdentity? {
        try {
            val targetPackage = packageName ?: return null
            if (!isTargetAppProcess(targetPackage, processName)) return null
            val correlationId = captureCorrelationId() ?: return null
            val attempt = RegistrationAttemptIdentity(
                packageName = targetPackage,
                ownerUserId = ownerUserId,
                processName = processName,
                source = source,
                attemptId = UUID.randomUUID().toString(),
                correlationId = correlationId,
                route = "qq_manager_metrics_supplement",
            )
            val message =
                "$PLAN_PREFIX " + correlationFields("qq-manager-metrics-supplement-attempt", "app-process", correlationId) +
                        " source=target-process-qq-manager-metrics-supplement category=hook_plan " +
                        "route=${attempt.route} stage=supplement/invocation-began " +
                        "process=${attempt.processName} package=${attempt.packageName} " +
                        "attemptId=${attempt.attemptId} ownerUserId=${attempt.ownerUserId} " +
                        "installSource=${encodeToken(attempt.source)}"
            return if (emitCaptureGatedBridgeMessage(message, correlationId)) attempt else null
        } catch (_: Throwable) {
            // Diagnostic publication must never affect QQ hook installation.
            return null
        }
    }


    /** Emits a synchronous framework registration receipt for one attempt-scoped route. */
    fun emitRegistrationReceipt(
        attempt: RegistrationAttemptIdentity?,
        flavor: String,
        outcome: String,
        hookId: String,
        executable: Member,
    ) {
        try {
            val identity = attempt ?: return
            if (!isTargetAppProcess(identity.packageName, identity.processName) ||
                captureCorrelationId() != identity.correlationId
            ) {
                return
            }
            val executableName = when (executable) {
                is Executable -> executable.toGenericString()
                else -> executable.toString()
            }
            val source = when (identity.route) {
                "viewport_install_intent" -> "target-process-plan"
                "typeface_package_ready_supplement" -> "target-process-typeface-supplement"
                "qq_manager_metrics_supplement" -> "target-process-qq-manager-metrics-supplement"
                else -> "target-process-flutter-supplement"
            }

            val category = if (identity.route == "viewport_install_intent") "hook_registration" else "hook_plan"
            val message =
                "$PLAN_PREFIX " + correlationFields(
                    "hook-registration-receipt",
                    "app-process",
                    identity.correlationId,
                ) +
                        " source=$source" +
                        " category=$category route=${identity.route}" +
                        " stage=registration/receipt process=${identity.processName} package=${identity.packageName}" +
                        " attemptId=${identity.attemptId} ownerUserId=${identity.ownerUserId}" +
                        " installSource=${encodeToken(identity.source)}" +
                        " registrationFlavor=${encodeToken(flavor)} registrationOutcome=${encodeToken(outcome)}" +
                        " hookId=${encodeToken(hookId.ifBlank { executableName })}" +
                        " executable=${encodeToken(executableName)}"
            emitCaptureGatedBridgeMessage(message, identity.correlationId)
        } catch (_: Throwable) {
            // Diagnostic receipt publication must never affect hook installation.
        }
    }

    @JvmStatic
    fun emitHotPath(
        categoryRoute: String?,
        stage: String?,
        routeName: String?,
        packageName: String?,
        detail: String?,
    ) = emitHotPath(
        categoryRoute,
        stage,
        routeName,
        packageName,
        detail,
        "app-process",
    )

    @JvmStatic
    fun emitHotPath(
        categoryRoute: String?,
        stage: String?,
        routeName: String?,
        packageName: String?,
        detail: String?,
        plane: String?,
    ) {
        val baseMessage = HOT_PATH_PREFIX +
                " " + correlationFields(
                    valueOrDefault(routeName, "hot-path"),
                    valueOrDefault(plane, "app-process"),
                ) +
                " route=" + valueOrDefault(categoryRoute, "font") +
                " stage=" + valueOrDefault(stage, "event") +
                " routeName=" + valueOrDefault(routeName, "unknown") +
                " package=" + valueOrDefault(packageName, "unknown")
        if (!canDeliverHotPath()) {
            // Display metrics can mutate before the bridge sink or capture
            // session exists. Keep that one applied record so the density
            // before/after still reaches the diagnostic pack.
            if (stage == "applied") {
                retainApplied(
                    "$baseMessage delivery=retained-until-bridge detail=" +
                            valueOrDefault(detail, "")
                )
            }
            return
        }
        flushRetainedApplied()
        val queued = pendingHotPathEvents.offer(
            PendingHotPathEvent.Message(
                baseMessage +
                        " delivery=queued detail=" + valueOrDefault(detail, "")
            )
        )
        if (queued) {
            ensureDispatcher()
        } else {
            droppedHotPathEvents.incrementAndGet()
        }
    }



    /** Emits sampled diagnostic evidence even when Java transport writability is unavailable. */
    @JvmStatic
    fun emitDiagnosticHotPath(
        categoryRoute: String?,
        stage: String?,
        routeName: String?,
        packageName: String?,
        detail: String?,
    ) {
        if (bridgeSink == null || !RuntimeTransport.isCaptureAdvertised()) {
            return
        }
        val message = HOT_PATH_PREFIX +
                " " + correlationFields(valueOrDefault(routeName, "diagnostic-probe"), "app-process") +
                " route=" + valueOrDefault(categoryRoute, "font") +
                " stage=" + valueOrDefault(stage, "probe") +
                " routeName=" + valueOrDefault(routeName, "unknown") +
                " package=" + valueOrDefault(packageName, "unknown") +
                " delivery=queued detail=" + valueOrDefault(detail, "")
        if (enqueueHotPathMessage(message)) {
            ensureDispatcher()
        }
    }

    /** Records the first remote-session resolution outcome in the LSPosed log. */
    @JvmStatic
    fun emitTransportDiagnostic(
        packageName: String?,
        processName: String?,
        detail: String?,
        correlationId: String? = null,
    ) {
        emitBridgeMessage(
            "$SESSION_PREFIX transport-record: package=$packageName, process=$processName, " +
                    correlationFields(
                        "transport",
                        "app-process",
                        correlationId ?: RuntimeTransport.activeCorrelationId(),
                    ) + ", " +
                    "detail=" + valueOrDefault(detail, "unknown"),
        )
    }

    @JvmStatic
    fun emitPerformance(message: String?) {
        if (!RuntimeTransport.isCaptureActive) {
            return
        }
        val dropped = droppedHotPathEvents.getAndSet(0L)
        val suffix = if (dropped > 0L) ",bridgeDroppedHotPath=$dropped" else ""
        if (!canDeliverHotPath()) {
            return
        }
        enqueueHotPathMessage(
            PERFORMANCE_PREFIX + " " + correlationFields("performance", "app-process") + " " +
                    valueOrDefault(message, "") + suffix
        )
    }

    private fun emitBridgeMessage(message: String) {
        val sink = bridgeSink ?: return
        try {
            sink.log(BRIDGE_PREFIX + message)
        } catch (_: Throwable) {
            // Diagnostics must never affect hooked app behavior.
        }
    }

    private fun captureCorrelationId(): String? {
        if (bridgeSink == null || !RuntimeTransport.isCaptureAdvertised()) return null
        return RuntimeTransport.activeCorrelationId().takeUnless { it.isBlank() || it == "unknown" }
    }

    private fun emitCaptureGatedBridgeMessage(message: String, correlationId: String): Boolean {
        val sink = bridgeSink ?: return false
        if (bridgeSink !== sink || captureCorrelationId() != correlationId) return false
        return try {
            sink.log(BRIDGE_PREFIX + message)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun encodeToken(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun enqueueHotPathMessage(message: String): Boolean {
        if (!pendingHotPathEvents.offer(PendingHotPathEvent.Message(message))) {
            droppedHotPathEvents.incrementAndGet()
            return false
        }
        ensureDispatcher()
        return true
    }

    private fun canDeliverHotPath(): Boolean {
        return bridgeSink != null && RuntimeTransport.isCaptureActive
    }

    private fun retainApplied(message: String) {
        synchronized(retainedAppliedEvents) {
            retainedAppliedEvents.remove(message)
            retainedAppliedEvents.addLast(message)
            while (retainedAppliedEvents.size > MAX_RETAINED_APPLIED_EVENTS) {
                retainedAppliedEvents.removeFirst()
            }
        }
    }

    private fun clearRetainedApplied() {
        synchronized(retainedAppliedEvents) {
            retainedAppliedEvents.clear()
        }
    }

    private fun flushRetainedApplied() {
        if (!canDeliverHotPath()) {
            return
        }
        val pending = synchronized(retainedAppliedEvents) {
            if (retainedAppliedEvents.isEmpty()) {
                return
            }
            val copy = ArrayList(retainedAppliedEvents)
            retainedAppliedEvents.clear()
            copy
        }
        for (message in pending) {
            if (!pendingHotPathEvents.offer(PendingHotPathEvent.Message(message))) {
                retainApplied(message)
                droppedHotPathEvents.incrementAndGet()
                return
            }
        }
        ensureDispatcher()
    }

    private fun ensureDispatcher() {
        if (dispatcherThread != null) {
            return
        }
        synchronized(dispatcherLock) {
            if (dispatcherThread != null) {
                return
            }
            val thread = Thread({
                while (true) {
                    try {
                        val message = when (val event = pendingHotPathEvents.take()) {
                            is PendingHotPathEvent.Flush -> {
                                event.completed.countDown()
                                continue
                            }

                            is PendingHotPathEvent.Message -> event.value
                        }
                        synchronized(dispatcherLock) {
                            dispatchingHotPathEvents++
                        }
                        try {
                            emitBridgeMessage(message)
                        } finally {
                            synchronized(dispatcherLock) {
                                dispatchingHotPathEvents--
                                @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
                                dispatcherLock.notifyAll()
                            }
                        }
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return@Thread
                    } catch (_: Throwable) {
                        // A bridge failure must never affect the target process.
                    }
                }
            }, "DPIS-diagnostic-bridge")
            thread.isDaemon = true
            dispatcherThread = thread
            thread.start()
        }
    }

    @JvmStatic
    internal fun flushForTest() {
        val completed = CountDownLatch(1)
        if (!pendingHotPathEvents.offer(PendingHotPathEvent.Flush(completed))) {
            return
        }
        ensureDispatcher()
        try {
            completed.await(2L, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun valueOrDefault(value: String?, fallback: String): String {
        val normalized = value?.trim().orEmpty()
        return if (normalized.isEmpty()) fallback else normalized
    }

    private fun correlationFields(
        entry: String,
        plane: String,
        correlationId: String = RuntimeTransport.activeCorrelationId(),
    ): String =
        "sessionId=$correlationId correlationId=$correlationId entry=$entry plane=$plane"
}
