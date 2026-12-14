package com.dpis.module.runtime.application


import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.runtime.chromium.ChromiumViewportProbeHookInstaller
import com.dpis.module.runtime.font.ActivityThreadFontHookInstaller
import com.dpis.module.runtime.font.FlutterSettingsFontHookInstaller
import com.dpis.module.runtime.font.HyperOsFlutterFontHookInstaller
import com.dpis.module.runtime.font.ForceTextSizeHookInstaller
import com.dpis.module.runtime.font.PaintTextSizeFallbackHookInstaller
import com.dpis.module.runtime.font.ResourcesFontScheduler
import com.dpis.module.runtime.font.TypefaceOverrideHookInstaller
import com.dpis.module.runtime.font.WebViewFontHookInstaller
import com.dpis.module.runtime.webapk.WebApkRuntimeOwnerBridge
import com.dpis.module.runtime.window.ViewRootProbeHookInstaller
import com.dpis.module.runtime.window.WindowManagerProbeHookInstaller
import com.dpis.module.runtime.window.WindowMetricsHookInstaller
import com.dpis.module.runtime.window.WindowSessionProbeHookInstaller
import com.dpis.module.runtime.resources.AppProcessDensityProjection
import com.dpis.module.viewport.TargetViewportWidthResolver
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import com.dpis.module.viewport.platform.display.DisplayHookInstaller
import com.dpis.module.runtime.resources.QqMetricsOwner
import com.dpis.module.runtime.resources.ResourcesProbeHookInstaller
import com.dpis.module.runtime.resources.impl.ResourcesImplHookInstaller
import com.dpis.module.runtime.resources.manager.ResourcesManagerHooker
import com.dpis.module.runtime.resources.read.ResourcesReadHooker
import com.dpis.module.viewport.state.ResourceProjectionRegistry
import com.dpis.module.viewport.state.VirtualDisplayState
import com.dpis.module.viewport.window.WindowBoundsState

object AppProcessHotReloadResetter {
    /**
     * Keep hot-reload reset ownership in one place so new app-process
     * installers have a single integration point for lifecycle replay.
     */
    @JvmStatic
    fun resetAll() {
        RuntimeHotPathEvents.resetForHotReload()
        ActivityThreadFontHookInstaller.resetForHotReload()
        ResourcesFontScheduler.resetForHotReload()
        ChromiumViewportProbeHookInstaller.resetForHotReload()
        DisplayHookInstaller.resetForHotReload()
        ForceTextSizeHookInstaller.resetForHotReload()
        FlutterSettingsFontHookInstaller.resetForHotReload()
        HyperOsFlutterFontHookInstaller.resetForHotReload()
        ProcessRuntimeSnapshotRegistry.clearForHotReload()
        AppProcessDensityProjection.resetForHotReload()
        ResourceProjectionRegistry.clearForHotReload()
        TargetViewportWidthResolver.resetForHotReload()
        ViewportRuntimeMarkerBridge.clearForHotReload()
        VirtualDisplayState.resetForHotReload()
        PaintTextSizeFallbackHookInstaller.resetForHotReload()
        QqMetricsOwner.resetForHotReload()
        ResourcesProbeHookInstaller.resetForHotReload()
        ResourcesManagerHooker.resetForHotReload()
        ResourcesImplHookInstaller.resetForHotReload()
        ResourcesReadHooker.resetForHotReload()
        TypefaceOverrideHookInstaller.resetForHotReload()
        ViewRootProbeHookInstaller.resetForHotReload()
        WebViewFontHookInstaller.resetForHotReload()
        WebApkRuntimeOwnerBridge.resetForHotReload()
        WindowBoundsState.resetForHotReload()
        WindowManagerProbeHookInstaller.resetForHotReload()
        WindowMetricsHookInstaller.resetForHotReload()
        WindowSessionProbeHookInstaller.resetForHotReload()
    }
}
