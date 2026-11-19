package com.dpis.module.runtime.systemserver.hook

import android.content.res.Configuration
import android.graphics.Rect
import com.dpis.module.config.PackageIdentity
import com.dpis.module.config.PerAppDisplayConfig
import com.dpis.module.config.PerAppDisplayConfigSource
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.diagnostics.device.RuntimeTransport
import com.dpis.module.runtime.systemserver.HookDiagnostics
import com.dpis.module.runtime.systemserver.MutationPolicy
import com.dpis.module.runtime.systemserver.diagnostics.HookLog
import com.dpis.module.runtime.systemserver.diagnostics.HookLogGate
import com.dpis.module.runtime.systemserver.diagnostics.MutationDiagnosticPolicy
import com.dpis.module.runtime.systemserver.diagnostics.RelayoutMutationEvidencePolicy
import com.dpis.module.runtime.systemserver.mutation.DisplayManagerInfo
import com.dpis.module.runtime.systemserver.mutation.EnvironmentWrite
import com.dpis.module.runtime.systemserver.mutation.MutationField
import com.dpis.module.runtime.systemserver.mutation.RelayoutWindow
import com.dpis.module.runtime.systemserver.reflection.SnapshotProbe
import com.dpis.module.runtime.systemserver.selection.ConfigSelection
import com.dpis.module.runtime.systemserver.selection.ConfiguredPackage
import com.dpis.module.runtime.systemserver.selection.PackageNames
import com.dpis.module.runtime.systemserver.selection.PackageUidResolver
import com.dpis.module.runtime.systemserver.viewport.DisplayPixels
import com.dpis.module.runtime.systemserver.viewport.RelativeViewport
import com.dpis.module.viewport.PerAppDisplayEnvironment
import com.dpis.module.viewport.PerAppDisplayOverrideCalculator
import com.dpis.module.viewport.ViewportRuntimeMarkerProbe
import com.dpis.module.viewport.diagnostics.ViewportRuntimeAudit
import io.github.libxposed.api.XposedInterface

/**
 * What a system_server method hook does after it is installed.
 * If the original method was already invoked, a later failure is not retried.
 */
object HookCallback {
    private class Captured(
        val configuration: Configuration?,
        val frame: Rect?,
        val displayInfo: Any?,
        val actualWindowBounds: Rect?,
    )

    @JvmStatic
    fun handle(
        chain: XposedInterface.Chain,
        source: PerAppDisplayConfigSource,
        entryName: String?,
    ): Any? {
        var result: Any? = null
        val originalCall = OriginalCallGuard()
        try {
            val thisObject = chain.thisObject
            val args = chain.args
            val loggingEnabled = DpisLog.isLoggingEnabled()
            val hooksEnabled = source.isSystemServerHooksEnabled()
            val entrySnapshot = if (RuntimeTransport.isCaptureAdvertised()) {
                capture(thisObject, args)
            } else {
                null
            }
            recordCallbackEvidence(
                entryName,
                "callback_entered",
                null,
                null,
                entrySnapshot,
                "hooksEnabled=$hooksEnabled",
            )
            if (loggingEnabled) {
                HookLog.logCallbackEntry(entryName, loggingEnabled, hooksEnabled)
            }
            if (!hooksEnabled) {
                recordCallbackEvidence(
                    entryName,
                    "callback_skipped",
                    null,
                    null,
                    entrySnapshot,
                    "reason=hooks_disabled",
                )
                return originalCall.invoke { chain.proceed() }
            }
            if (EntryRoute.isDisplayManagerInfo(entryName)) {
                val displayManagerEntrySnapshot = if (RuntimeTransport.isCaptureAdvertised()) {
                    capture(thisObject, args)
                } else {
                    null
                }
                recordCallbackEvidence(
                    entryName,
                    "callback_entered",
                    null,
                    null,
                    displayManagerEntrySnapshot,
                    "branch=display_manager",
                )
                if (loggingEnabled) {
                    HookLog.logDisplayManagerBranch(entryName)
                }
                val displayManagerResult = originalCall.invoke { chain.proceed() }
                DisplayManagerInfo.apply(source, entryName, displayManagerResult)
                recordCallbackEvidence(
                    entryName,
                    "callback_returned",
                    null,
                    null,
                    capture(thisObject, listOf(displayManagerResult)),
                    "branch=display_manager",
                )
                return displayManagerResult
            }

            @Suppress("UNCHECKED_CAST")
            val currentConfiguredPackages =
                source.getConfiguredPackages() as Set<String>
            val contextObject = contextObject(entryName, thisObject, args)
            val contextArgs = contextArgs(contextObject, thisObject, args)
            val shouldInspectHotEntry = RelayoutWindow.shouldInspect(
                entryName,
                contextObject,
                contextArgs,
                contextObject !== thisObject,
                currentConfiguredPackages,
            )
            if (!shouldInspectHotEntry) {
                recordCallbackEvidence(
                    entryName,
                    "callback_skipped",
                    PackageNames.find(contextObject, contextArgs.orEmpty()),
                    null,
                    entrySnapshot,
                    "reason=hot_entry_filter",
                )
                if (loggingEnabled) {
                    HookLog.logCallbackStage(
                        entryName,
                        "inspection_skip",
                        PackageNames.find(contextObject, contextArgs.orEmpty()),
                        null,
                        "reason=hot_entry_filter",
                    )
                }
                return originalCall.invoke { chain.proceed() }
            }
            if (loggingEnabled && HookLogGate.shouldLogInterceptEnter(entryName)) {
                HookLog.logInterceptEnter(entryName, contextObject, contextArgs)
            }
            var resolvedUserId: Int? = null
            val resolvedPackage = ConfiguredPackage.resolveForEntry(
                entryName,
                contextObject,
                contextArgs,
                ConfiguredPackage.Lookup { candidatePackage ->
                    val packageName = candidatePackage
                    if (packageName == null) {
                        if (loggingEnabled) {
                            HookLog.logIdentityMissing(entryName, null, "candidate_package_missing")
                        }
                        return@Lookup null
                    }
                    val evidence = PackageNames.findUidEvidence(
                        packageName,
                        contextObject,
                        contextArgs.orEmpty(),
                    )
                    if (evidence == null) {
                        if (loggingEnabled) {
                            HookLog.logIdentityMissing(entryName, packageName, "uid_missing")
                        }
                        return@Lookup null
                    }
                    val userId = PackageUidResolver.userIdFromUid(evidence.uid) ?: run {
                        if (loggingEnabled) {
                            HookLog.logIdentityMissing(entryName, packageName, "user_unresolved")
                        }
                        return@Lookup null
                    }
                    resolvedUserId = userId
                    if (loggingEnabled) {
                        HookLog.logIdentityResolved(
                            entryName,
                            packageName,
                            evidence.uid,
                            userId,
                            evidence.source,
                        )
                    }
                    val lookup = source.inspect(PackageIdentity(packageName, userId))
                    if (loggingEnabled) {
                        HookLog.logSourceLookup(entryName, lookup)
                    }
                    val selected = ConfigSelection.selectConfigForSystemServerEntry(
                        entryName,
                        lookup.config,
                    )
                    if (selected == null && lookup.config != null && loggingEnabled) {
                        HookLog.logPolicySkip(entryName, packageName, userId)
                    }
                    selected
                },
            )
            val packageName = resolvedPackage.packageName
            if (packageName == null) {
                recordCallbackEvidence(
                    entryName,
                    "callback_skipped",
                    null,
                    null,
                    entrySnapshot,
                    "reason=package_unresolved",
                )
                if (loggingEnabled) {
                    HookLog.logPackageResolveMiss(entryName, contextObject, contextArgs)
                }
                return originalCall.invoke { chain.proceed() }
            }
            val config = resolvedPackage.config
            if (config == null) {
                recordCallbackEvidence(
                    entryName,
                    "callback_skipped",
                    packageName,
                    resolvedUserId,
                    entrySnapshot,
                    "reason=config_unresolved",
                )
                if (loggingEnabled) {
                    HookLog.logConfigMiss(
                        entryName,
                        packageName,
                        resolvedPackage.candidatePackagesSummary,
                        currentConfiguredPackages.size,
                    )
                }
                return originalCall.invoke { chain.proceed() }
            }
            val targetUserId = resolvedUserId ?: run {
                recordCallbackEvidence(
                    entryName,
                    "callback_skipped",
                    packageName,
                    null,
                    entrySnapshot,
                    "reason=user_unresolved",
                )
                return originalCall.invoke { chain.proceed() }
            }
            if (loggingEnabled && resolvedPackage.fallbackFromPackage != null) {
                HookLog.logConfigFallback(
                    entryName,
                    resolvedPackage.fallbackFromPackage,
                    packageName,
                    resolvedPackage.candidatePackagesSummary,
                )
            }
            if (EntryRoute.isRelayoutDispatch(entryName) &&
                !RelayoutWindow.canApply(entryName, contextObject, packageName)
            ) {
                recordCallbackEvidence(
                    entryName,
                    "callback_skipped",
                    packageName,
                    targetUserId,
                    entrySnapshot,
                    "reason=non_app_window",
                )
                if (loggingEnabled) {
                    HookLog.logRelayoutMutationSkip(entryName, packageName, contextObject)
                }
                return originalCall.invoke { chain.proceed() }
            }
            val before = capture(contextObject, contextArgs)
            val preEnvironment = resolveTarget(packageName, before, before, config, targetUserId)
            if (MutationPolicy.shouldApplyPreProceedMutations(entryName)) {
                val applyEnvironment = RelativeViewport.resolveMarkerGatedEnvironment(
                    entryName,
                    packageName,
                    before.configuration,
                    before.displayInfo,
                    preEnvironment,
                    config,
                    targetUserId,
                    before.actualWindowBounds,
                )
                recordCallbackEvidence(
                    entryName,
                    "mutation_attempt",
                    packageName,
                    targetUserId,
                    before,
                    "phase=pre, policy=${mutationPolicySummary(entryName, config, applyEnvironment)}",
                )
                var changed = EnvironmentWrite.apply(
                    entryName,
                    before.configuration,
                    before.frame,
                    before.displayInfo,
                    applyEnvironment,
                    config,
                    targetUserId,
                )
                recordCallbackEvidence(
                    entryName,
                    "mutation_result",
                    packageName,
                    targetUserId,
                    capture(contextObject, contextArgs),
                    "phase=pre, changed=$changed, policy=${mutationPolicySummary(entryName, config, applyEnvironment)}",
                )
                if (changed) {
                    logViewportMarkerProbe(entryName, packageName, before, applyEnvironment, config)
                }
            }
            result = originalCall.invoke { chain.proceed() }
            val after = capture(contextObject, contextArgs)
            val environment = resolveTarget(packageName, before, after, config, targetUserId)
            val effectiveEnvironment = afterEnvironment(preEnvironment, environment)
            if (loggingEnabled) {
                HookLog.logTargetComputation(
                    entryName,
                    packageName,
                    preEnvironment,
                    environment,
                    effectiveEnvironment,
                )
            }
            if (effectiveEnvironment == null && loggingEnabled) {
                HookLog.logEnvironmentNull(
                    entryName,
                    packageName,
                    HookDiagnostics.describeState(before.configuration, before.frame),
                    HookDiagnostics.describeState(after.configuration, after.frame),
                )
            }
            if (MutationPolicy.shouldApplyPostProceedMutations(entryName)) {
                val beforeApplySummary = if (loggingEnabled) {
                    HookDiagnostics.describeState(after.configuration, after.frame)
                } else {
                    null
                }
                val applyEnvironment = RelativeViewport.resolveMarkerGatedEnvironment(
                    entryName,
                    packageName,
                    after.configuration,
                    after.displayInfo,
                    effectiveEnvironment,
                    config,
                    targetUserId,
                    after.actualWindowBounds ?: before.actualWindowBounds,
                )

                val viewportAllowed = applyEnvironment != null &&
                        ConfigSelection.hasSystemServerViewportOverride(config) &&
                        MutationPolicy.shouldApplyMutationField(
                            entryName, MutationField.VIEWPORT,
                        )
                val fontAllowed = ConfigSelection.hasSystemServerFontOverride(config) &&
                        MutationPolicy.shouldApplyMutationField(
                            entryName, MutationField.FONT_SCALE,
                        )
                val attemptedFields = buildList {
                    if (viewportAllowed) add("viewport")
                    if (fontAllowed) add("font_scale")
                }.ifEmpty {
                    if (applyEnvironment != null &&
                        ConfigSelection.hasSystemServerViewportOverride(config)
                    ) {
                        listOf("viewport_policy_denied")
                    } else if (ConfigSelection.hasSystemServerFontOverride(config)) {
                        listOf("font_scale_policy_denied")
                    } else {
                        listOf("none")
                    }
                }.joinToString("|")
                val mutationAllowed = viewportAllowed || fontAllowed
                recordCallbackEvidence(
                    entryName,
                    "mutation_attempt",
                    packageName,
                    targetUserId,
                    after,
                    "phase=post, policy=${mutationPolicySummary(entryName, config, applyEnvironment)}",
                )
                val mutationApplied = EnvironmentWrite.apply(
                    entryName,
                    after.configuration,
                    after.frame,
                    after.displayInfo,
                    applyEnvironment,
                    config,
                    targetUserId,
                )
                recordCallbackEvidence(
                    entryName,
                    "mutation_result",
                    packageName,
                    targetUserId,
                    capture(contextObject, contextArgs),
                    "phase=post, changed=$mutationApplied, policy=${mutationPolicySummary(entryName, config, applyEnvironment)}",
                )
                val hasMutationTarget = applyEnvironment != null ||
                        ConfigSelection.hasSystemServerFontOverride(config)
                val status = MutationDiagnosticPolicy.outcome(
                    hasMutationTarget,
                    mutationAllowed,
                    mutationApplied,
                ).name.lowercase()
                if (loggingEnabled) {
                    HookLog.logMutationOutcome(
                        entryName,
                        packageName,
                        targetUserId,
                        status,
                        attemptedFields,
                        beforeApplySummary,
                        HookDiagnostics.describeState(after.configuration, after.frame),
                        HookLog.describeEnvironment(applyEnvironment),
                    )
                }
                if (mutationApplied) {
                    logViewportMarkerProbe(entryName, packageName, after, applyEnvironment, config)
                }
            }
            if (loggingEnabled) {
                val originalSummary = HookDiagnostics.describeState(
                    before.configuration,
                    before.frame,
                )
                val actualSummary = HookDiagnostics.describeState(
                    after.configuration,
                    after.frame,
                )
                val targetSummary = HookLog.buildTargetSummary(
                    effectiveEnvironment,
                    after.frame ?: before.frame,
                    config,
                )
                HookLog.logProbe(
                    entryName,
                    packageName,
                    originalSummary,
                    targetSummary,
                    actualSummary,
                )
                HookLog.logDisplayInfoProbe(
                    entryName,
                    packageName,
                    after.displayInfo,
                    after.frame,
                    after.configuration,
                )
            }
            return result
        } catch (throwable: Throwable) {
            DpisLog.e(HookDiagnostics.buildInterceptErrorLog(entryName, throwable), throwable)
            return originalCall.recover(throwable) { chain.proceed() }
        }
    }

    private fun contextObject(entryName: String?, self: Any?, args: List<*>?): Any? {
        if (EntryRoute.isRelayoutDispatch(entryName)) {
            return RelayoutWindow.target(self, args)
        }
        return self
    }

    private fun recordCallbackEvidence(
        entryName: String?,
        stage: String,
        packageName: String?,
        userId: Int?,
        captured: Captured?,
        detail: String,
    ) {
        val captureAdvertised = RuntimeTransport.isCaptureAdvertised()
        val emit = RelayoutMutationEvidencePolicy.shouldEmit(
            captureAdvertised,
            entryName,
            stage,
        )
        if (!emit) {
            return
        }
        RuntimeHotPathEvents.event(
            packageName,
            "system_server",
            "system_server_callback",
            stage,
            "entry=${entryName ?: "unknown"}, userId=${userId ?: "unknown"}, " +
                    "objects=${capturedSummary(captured)}, $detail",
            "system_server",
        )
        HookLog.logRuntimeEvidence(
            entryName,
            stage,
            packageName,
            userId,
            "objects=${capturedSummary(captured)}, $detail",
            RelayoutMutationEvidencePolicy.requiresMarkerIndependentEmission(captureAdvertised),
        )
    }

    private fun mutationPolicySummary(
        entryName: String?,
        config: PerAppDisplayConfig?,
        environment: PerAppDisplayEnvironment?,
    ): String {
        val viewportConfigured = ConfigSelection.hasSystemServerViewportOverride(config)
        val viewportPolicy = MutationPolicy.shouldApplyMutationField(
            entryName,
            MutationField.VIEWPORT,
        )
        val fontConfigured = ConfigSelection.hasSystemServerFontOverride(config)
        val fontPolicy = MutationPolicy.shouldApplyMutationField(
            entryName,
            MutationField.FONT_SCALE,
        )
        return "environment=${HookLog.describeEnvironment(environment)}, " +
                "viewportConfigured=$viewportConfigured, viewportPolicy=$viewportPolicy, " +
                "viewportAllowed=${environment != null && viewportConfigured && viewportPolicy}, " +
                "fontConfigured=$fontConfigured, fontPolicy=$fontPolicy, " +
                "fontAllowed=${fontConfigured && fontPolicy}"
    }

    private fun capturedSummary(captured: Captured?): String {
        if (captured == null) return "unknown"
        return "configuration=${identity(captured.configuration)}," +
                "frame=${identity(captured.frame)}," +
                "displayInfo=${identity(captured.displayInfo)}," +
                "windowBounds=${identity(captured.actualWindowBounds)}," +
                "state=${HookDiagnostics.describeState(captured.configuration, captured.frame)}"
    }

    private fun identity(value: Any?): String =
        value?.let { "0x${System.identityHashCode(it).toString(16)}" } ?: "unknown"

    private fun contextArgs(contextObject: Any?, self: Any?, args: List<*>?): List<*>? {
        if (contextObject == null || contextObject === self) {
            return args
        }
        val contextArgs = ArrayList<Any?>()
        contextArgs.add(contextObject)
        if (args != null) {
            contextArgs.addAll(args)
        }
        return contextArgs
    }

    private fun capture(self: Any?, args: List<*>?): Captured = Captured(
        SnapshotProbe.configuration(self, args),
        SnapshotProbe.frame(self, args),
        SnapshotProbe.displayInfo(self, args),
        SnapshotProbe.windowBounds(self, args),
    )

    private fun resolveTarget(
        packageName: String,
        before: Captured,
        after: Captured,
        config: PerAppDisplayConfig,
        targetUserId: Int,
    ): PerAppDisplayEnvironment? {
        if (!ConfigSelection.hasSystemServerViewportOverride(config)) {
            return null
        }
        val configuration = after.configuration ?: before.configuration ?: return null
        val frame = after.frame ?: before.frame
        val widthPx = DisplayPixels.widthPx(configuration, frame)
        val heightPx = DisplayPixels.heightPx(configuration, frame)
        val actualWindowBounds = after.actualWindowBounds ?: before.actualWindowBounds
        if (config.targetViewportSpec.isRelativeScale()) {
            return RelativeViewport.resolve(
                packageName,
                configuration,
                widthPx,
                heightPx,
                config,
                targetUserId,
                actualWindowBounds,
            )
        }
        return PerAppDisplayOverrideCalculator.calculate(
            configuration, widthPx, heightPx, config.targetViewportSpec,
        )
    }

    @JvmStatic
    fun chooseEffectiveEnvironment(
        preEnvironment: PerAppDisplayEnvironment?,
        postEnvironment: PerAppDisplayEnvironment?,
    ): PerAppDisplayEnvironment? = postEnvironment ?: preEnvironment

    private fun afterEnvironment(
        preEnvironment: PerAppDisplayEnvironment?,
        postEnvironment: PerAppDisplayEnvironment?,
    ): PerAppDisplayEnvironment? = chooseEffectiveEnvironment(preEnvironment, postEnvironment)

    private fun logViewportMarkerProbe(
        entryName: String?,
        packageName: String?,
        source: Captured?,
        environment: PerAppDisplayEnvironment?,
        config: PerAppDisplayConfig?,
    ) {
        if (source == null || config == null || environment == null) {
            return
        }
        val markerSourceConfiguration = source.configuration?.let { Configuration(it) }
        ViewportRuntimeMarkerProbe.publishSystemServerProbe(
            packageName,
            markerSourceConfiguration,
            environment,
            config.targetViewportSpec,
            environment.smallestWidthDp,
            entryName,
        )
    }
}

/**
 * Tracks the one original framework invocation and its recovery boundary.
 *
 * WHAT IT IS FOR. HookCallback performs diagnostics and post-proceed mutations after the
 * framework call; failures in that work must return the original result rather than invoke
 * a mutating framework method again.
 *
 * WHY IT RECORDS ATTEMPT BEFORE CALLING. `proceed()` itself can throw after crossing into
 * framework code, so a failed attempt is not proof that retrying is safe.
 *
 * WHEN TO OVERTURN. Remove this guard if the hook API supplies an exactly-once invocation
 * primitive and the callback no longer owns exception recovery.
 */
internal class OriginalCallGuard {
    private var attempted = false
    private var completed = false
    private var originalResult: Any? = null

    fun invoke(original: () -> Any?): Any? {
        check(!attempted) { "Original method already attempted" }
        attempted = true
        val value = original()
        originalResult = value
        completed = true
        return value
    }

    fun recover(failure: Throwable, fallback: () -> Any?): Any? {
        if (completed) return originalResult
        if (attempted) throw failure
        return invoke(fallback)
    }
}
