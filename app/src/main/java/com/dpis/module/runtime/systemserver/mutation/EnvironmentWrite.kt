package com.dpis.module.runtime.systemserver.mutation

import android.content.res.Configuration
import android.graphics.Rect
import com.dpis.module.config.PerAppDisplayConfig
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.runtime.font.HyperOsFlutterFontBridge
import com.dpis.module.runtime.systemserver.MutationPolicy
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.runtime.systemserver.hook.EntryRoute
import com.dpis.module.runtime.systemserver.reflection.Reflection
import com.dpis.module.runtime.systemserver.selection.ConfigSelection
import com.dpis.module.runtime.window.WindowFrameOverride
import com.dpis.module.viewport.PerAppDisplayEnvironment
import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.diagnostics.ViewportAuditObservation
import com.dpis.module.viewport.diagnostics.ViewportRuntimeAudit

/**
 * Writes a resolved viewport, and launch-only font scale, onto system_server
 * configuration, frame, and DisplayInfo objects.
 */
object EnvironmentWrite {
    @JvmStatic
    fun apply(
        entryName: String?,
        configuration: Configuration?,
        frame: Rect?,
        displayInfo: Any?,
        environment: PerAppDisplayEnvironment?,
        config: PerAppDisplayConfig?,
        userId: Int,
    ): Boolean {
        var changed = false
        var viewportChanged = false
        // Field baseline is owned by MutationPolicy.shouldApplyMutationField.
        // VIEWPORT uses a marker-gated baseline model and can be applied
        // across multiple lifecycle entries; FONT_SCALE is launch-only here
        // because changing Configuration.fontScale during later config dispatch
        // can produce CONFIG_FONT_SCALE relaunches.
        val auditScope = when {
            EntryRoute.isDisplayContentConfig(entryName) ||
                EntryRoute.isConfigDispatch(entryName) ||
                EntryRoute.isLaunchActivityItem(entryName) -> ViewportRuntimeAudit.SCOPE_DISPLAY
            EntryRoute.isRelayoutDispatch(entryName) ||
                EntryRoute.isDisplayPolicyLayout(entryName) -> ViewportRuntimeAudit.SCOPE_WINDOW
            else -> ViewportRuntimeAudit.SCOPE_UNKNOWN
        }
        val applyViewport = environment != null &&
            auditScope != ViewportRuntimeAudit.SCOPE_UNKNOWN &&
            MutationPolicy.shouldApplyMutationField(
                entryName, MutationField.VIEWPORT,
            ) &&
            ConfigSelection.hasSystemServerViewportOverride(config)
        /**
         * Only launch-time configuration carries the projection into the
         * framework Configuration.
         *
         * `config-dispatch` is `updateReportedConfigurationAndSend`: the
         * authoritative path that delivers configuration to a running app. Writing
         * `smallestScreenWidthDp`/`densityDpi` there flips
         * `CONFIG_SMALLEST_SCREEN_SIZE_CHANGED`/`CONFIG_DENSITY_CHANGED`, and an app
         * that does not declare those in `android:configChanges` must be destroyed
         * and recreated. That recreation is what reloads a WebView on every warm
         * start. `FONT_SCALE` was already made launch-only for the same reason; the
         * viewport projection now follows that rule and is delivered by the
         * app-process Resources route instead.
         */
        val applyDisplayViewport = applyViewport &&
            auditScope == ViewportRuntimeAudit.SCOPE_DISPLAY &&
            !EntryRoute.isConfigDispatch(entryName)
        val beforeConfigurationSignature = configuration?.let {
            ViewportRuntimeAudit.signature(
                it.screenWidthDp,
                it.screenHeightDp,
                it.smallestScreenWidthDp,
                it.densityDpi,
                auditScope,
            )
        }
        val beforeFrameSignature = frameSignature(frame)
        val beforeDisplayInfoSignature = displayInfoSignature(displayInfo)
        val auditSourceSignature = configuration?.let {
            ViewportRuntimeAudit.signature(
                it.screenWidthDp,
                it.screenHeightDp,
                it.smallestScreenWidthDp,
                it.densityDpi,
                auditScope,
            )
        } ?: environment?.let {
            ViewportRuntimeAudit.signature(
                it.widthDp,
                it.heightDp,
                it.smallestWidthDp,
                it.densityDpi,
                auditScope,
            )
        }
        val effectStart = if (applyViewport) ViewportRuntimeAudit.startTiming() else null
        if (configuration != null && applyDisplayViewport) {
            val configurationChanged = applyConfiguration(configuration, environment)
            viewportChanged = viewportChanged or configurationChanged
            changed = changed or configurationChanged
        }
        if (configuration != null &&
            MutationPolicy.shouldApplyMutationField(
                entryName, MutationField.FONT_SCALE,
            )
        ) {
            val fontChanged = FontScale.apply(configuration, config)
            if (fontChanged && config != null) {
                HyperOsFlutterFontBridge.publishTarget(config.packageName, config, userId)
            }
            changed = changed or fontChanged
        }
        if (applyViewport && shouldApplyFrame(entryName) && frame != null) {
            val frameChanged = applyFrame(frame, environment.widthPx, environment.heightPx)
            viewportChanged = viewportChanged or frameChanged
            changed = changed or frameChanged
        }
        if (applyDisplayViewport && shouldApplyDisplayInfo(entryName) && displayInfo != null) {
            val displayInfoChanged = applyDisplayInfo(displayInfo, environment)
            viewportChanged = viewportChanged or displayInfoChanged
            changed = changed or displayInfoChanged
        }
        val effectTiming = ViewportRuntimeAudit.finishTiming(effectStart)
        if (applyViewport && auditSourceSignature != null) {
            val actualSignature = configuration?.let {
                ViewportRuntimeAudit.signature(
                    it.screenWidthDp,
                    it.screenHeightDp,
                    it.smallestScreenWidthDp,
                    it.densityDpi,
                    auditScope,
                )
            } ?: ViewportRuntimeAudit.signature(
                environment.widthDp,
                environment.heightDp,
                environment.smallestWidthDp,
                environment.densityDpi,
                auditScope,
            )
            ViewportRuntimeAudit.observeIfActive {
                ViewportAuditObservation(
                    packageName = config?.packageName.orEmpty(),
                    generation = 0L,
                    owner = RuntimeOwner.SYSTEM_SERVER,
                    actor = RuntimeOwner.SYSTEM_SERVER,
                    scope = auditScope,
                    sourceSignature = auditSourceSignature,
                    inputSignature = auditSourceSignature,
                    expectedSignature = ViewportRuntimeAudit.signature(
                        environment.widthDp,
                        environment.heightDp,
                        environment.smallestWidthDp,
                        environment.densityDpi,
                        auditScope,
                    ),
                    actualSignature = actualSignature,
                    writes = viewportChanged,
                    entryName = entryName,
                    plane = ViewportRuntimeAudit.PLANE_SYSTEM_SERVER,
                    scopeIdentity = identitySummary(configuration, frame, displayInfo),
                    beforeSignature = mutationSignature(
                        beforeConfigurationSignature,
                        beforeFrameSignature,
                        beforeDisplayInfoSignature,
                    ),
                    afterSignature = mutationSignature(
                        configuration?.let {
                            ViewportRuntimeAudit.signature(
                                it.screenWidthDp,
                                it.screenHeightDp,
                                it.smallestScreenWidthDp,
                                it.densityDpi,
                                auditScope,
                            )
                        },
                        frameSignature(frame),
                        displayInfoSignature(displayInfo),
                    ),
                    changedFields = buildChangedFields(
                        configurationChanged = configuration?.let {
                            ViewportRuntimeAudit.signature(
                                it.screenWidthDp,
                                it.screenHeightDp,
                                it.smallestScreenWidthDp,
                                it.densityDpi,
                                auditScope,
                            ) != beforeConfigurationSignature
                        } == true,
                        frameChanged = frameSignature(frame) != beforeFrameSignature,
                        displayInfoChanged = displayInfoSignature(displayInfo) != beforeDisplayInfoSignature,
                    ),
                    generationSource = "system_server_unbound",
                     timing = effectTiming,
                )
            }
        }
        return changed
    }

    @JvmStatic
    fun applyConfigDispatch(
        entryName: String?,
        target: Any?,
        environment: PerAppDisplayEnvironment?,
        targetScope: String = ViewportRuntimeAudit.SCOPE_UNKNOWN,
        packageName: String? = null,
    ): Boolean {
        if (!EntryRoute.isConfigDispatch(entryName) || target == null || environment == null ||
            targetScope != ViewportRuntimeAudit.SCOPE_DISPLAY
        ) {
            return false
        }
        // A config-dispatch target is commonly an ActivityRecord or window
        // container. Its nested Configuration fields are owned by that object,
        // not by the display plane. Without an object-identity proof, copying
        // the display environment into every reflected field can overwrite a
        // resized window configuration and make the next relayout re-project it.
        // Keep this route fail-closed until a typed display target is available.
        RuntimeHotPathEvents.event(
            packageName,
            "system_server",
            "config_dispatch",
            "skipped",
            "entry=${entryName ?: "unknown"}, plane=${ViewportRuntimeAudit.PLANE_SYSTEM_SERVER}, " +
                "targetIdentity=${identity(target)}, targetScope=$targetScope, " +
                "reason=unverified_display_target, changedFields=none",
        )
        return false
    }

    @JvmStatic
    fun applyConfiguration(
        configuration: Configuration,
        environment: PerAppDisplayEnvironment,
    ): Boolean {
        /**
         * A transient empty configuration (width/height/density all zero) is a
         * window being rebuilt, not a real source baseline. Projecting it turns
         * an invalid state into a valid one, which the framework reports as a
         * configuration change and answers with a starting-window replay. Leave
         * the transition alone and let the next real dispatch carry the target.
         */
        if (configuration.screenWidthDp <= 0 ||
            configuration.screenHeightDp <= 0 ||
            configuration.densityDpi <= 0
        ) {
            return false
        }
        val changed = configuration.screenWidthDp != environment.widthDp ||
                configuration.screenHeightDp != environment.heightDp ||
                configuration.smallestScreenWidthDp != environment.smallestWidthDp ||
                configuration.densityDpi != environment.densityDpi
        if (!changed) {
            return false
        }
        ViewportOverride.apply(
            configuration,
            ViewportOverride.Result(
                environment.widthDp,
                environment.heightDp,
                environment.smallestWidthDp,
                environment.densityDpi,
            )
        )
        return true
    }

    @JvmStatic
    fun applyDisplayInfo(displayInfo: Any?, environment: PerAppDisplayEnvironment?): Boolean {
        val target = environment!!
        var changed = false
        if (target.widthPx > 0) {
            changed = changed or Reflection.writeIntField(
                displayInfo, "logicalWidth", target.widthPx,
            )
        }
        if (target.heightPx > 0) {
            changed = changed or Reflection.writeIntField(
                displayInfo, "logicalHeight", target.heightPx,
            )
        }
        changed = changed or Reflection.writeIntField(
            displayInfo, "logicalDensityDpi", target.densityDpi,
        )
        return changed
    }

    private fun shouldApplyFrame(entryName: String?): Boolean =
        EntryRoute.isRelayoutDispatch(entryName) ||
                EntryRoute.isDisplayPolicyLayout(entryName)

    private fun shouldApplyDisplayInfo(entryName: String?): Boolean =
        EntryRoute.isDisplayContentConfig(entryName)

    private fun identitySummary(configuration: Configuration?, frame: Rect?, displayInfo: Any?): String =
        "configuration=${identity(configuration)},frame=${identity(frame)},displayInfo=${identity(displayInfo)}"

    private fun identity(value: Any?): String =
        value?.let { "0x${System.identityHashCode(it).toString(16)}" } ?: "unknown"

    private fun frameSignature(frame: Rect?): String = frame?.let {
        "${it.left},${it.top},${it.right},${it.bottom}"
    } ?: "unknown"

    private fun displayInfoSignature(displayInfo: Any?): String {
        if (displayInfo == null) return "unknown"
        val width = Reflection.readIntField(displayInfo, "logicalWidth")
        val height = Reflection.readIntField(displayInfo, "logicalHeight")
        val density = Reflection.readIntField(displayInfo, "logicalDensityDpi")
        return "${width ?: "?"},${height ?: "?"},${density ?: "?"}"
    }

    private fun mutationSignature(
        configuration: String?,
        frame: String,
        displayInfo: String,
    ): String = "configuration=${configuration ?: "unknown"};frame=$frame;displayInfo=$displayInfo"

    private fun buildChangedFields(
        configurationChanged: Boolean,
        frameChanged: Boolean,
        displayInfoChanged: Boolean,
    ): String = buildList {
        if (configurationChanged) add("configuration")
        if (frameChanged) add("frame")
        if (displayInfoChanged) add("display_info")
    }.ifEmpty { listOf("none") }.joinToString("|")

    private fun applyFrame(frame: Rect, targetWidthPx: Int, targetHeightPx: Int): Boolean {
        if (targetWidthPx <= 0 || targetHeightPx <= 0) {
            return false
        }
        if (frame.right - frame.left == targetWidthPx && frame.bottom - frame.top == targetHeightPx) {
            return false
        }
        WindowFrameOverride.apply(frame, targetWidthPx, targetHeightPx)
        return true
    }

}
