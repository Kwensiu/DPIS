package com.dpis.module.runtime.systemserver.mutation

import android.content.res.Configuration
import android.graphics.Rect
import com.dpis.module.config.PerAppDisplayConfig
import com.dpis.module.runtime.font.HyperOsFlutterFontBridge
import com.dpis.module.runtime.systemserver.HookInstaller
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
    private val WINDOW_CONTAINER_CONFIGURATION_FIELD_NAMES = arrayOf(
        "mFullConfiguration",
        "mResolvedOverrideConfiguration",
        "mMergedOverrideConfiguration",
        "mTmpConfig",
        "mConfiguration",
        "configuration",
    )
    private val MERGED_CONFIGURATION_FIELD_NAMES = arrayOf(
        "mGlobalConfig",
        "mOverrideConfig",
        "mMergedConfig",
    )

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
        val applyDisplayViewport = applyViewport &&
            auditScope == ViewportRuntimeAudit.SCOPE_DISPLAY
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
    ): Boolean {
        if (!EntryRoute.isConfigDispatch(entryName) || target == null || environment == null ||
            targetScope != ViewportRuntimeAudit.SCOPE_DISPLAY
        ) {
            return false
        }
        var changed = false
        for (fieldName in WINDOW_CONTAINER_CONFIGURATION_FIELD_NAMES) {
            changed = changed or applyConfigurationField(target, fieldName, environment)
        }
        for (fieldName in HookInstaller.CONFIGURATION_FIELD_NAMES) {
            val value = Reflection.readField(target, fieldName)
            changed = changed or applyMergedConfigurationFields(value, environment)
        }
        return changed
    }

    @JvmStatic
    fun applyConfiguration(
        configuration: Configuration,
        environment: PerAppDisplayEnvironment,
    ): Boolean {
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

    private fun applyMergedConfigurationFields(
        target: Any?,
        environment: PerAppDisplayEnvironment,
    ): Boolean {
        if (target == null) {
            return false
        }
        var changed = false
        for (fieldName in MERGED_CONFIGURATION_FIELD_NAMES) {
            changed = changed or applyConfigurationField(target, fieldName, environment)
        }
        return changed
    }

    private fun applyConfigurationField(
        target: Any?,
        fieldName: String,
        environment: PerAppDisplayEnvironment,
    ): Boolean {
        val value = Reflection.readField(target, fieldName)
        if (value !is Configuration) {
            return false
        }
        return applyConfiguration(value, environment)
    }
}
