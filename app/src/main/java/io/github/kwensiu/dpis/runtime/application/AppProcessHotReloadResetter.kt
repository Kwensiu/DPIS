package io.github.kwensiu.dpis.runtime.application


import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.chromium.ChromiumViewportProbeHookInstaller
import io.github.kwensiu.dpis.runtime.font.ActivityThreadFontHookInstaller
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsFontHookInstaller
import io.github.kwensiu.dpis.runtime.font.HyperOsFlutterFontHookInstaller
import io.github.kwensiu.dpis.runtime.font.ForceTextSizeHookInstaller
import io.github.kwensiu.dpis.runtime.font.PaintTextSizeFallbackHookInstaller
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import io.github.kwensiu.dpis.runtime.font.TypefaceOverrideHookInstaller
import io.github.kwensiu.dpis.runtime.font.WebViewFontHookInstaller
import io.github.kwensiu.dpis.runtime.webapk.WebApkRuntimeOwnerBridge
import io.github.kwensiu.dpis.runtime.window.ViewRootProbeHookInstaller
import io.github.kwensiu.dpis.runtime.window.WindowManagerProbeHookInstaller
import io.github.kwensiu.dpis.runtime.window.WindowMetricsHookInstaller
import io.github.kwensiu.dpis.runtime.window.WindowSessionProbeHookInstaller
import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.platform.display.DisplayHookInstaller
import io.github.kwensiu.dpis.runtime.resources.QqMetricsOwner
import io.github.kwensiu.dpis.runtime.resources.ResourcesProbeHookInstaller
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplHookInstaller
import io.github.kwensiu.dpis.runtime.resources.manager.ResourcesManagerHooker
import io.github.kwensiu.dpis.runtime.resources.read.ResourcesReadHooker
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionRegistry
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState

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
