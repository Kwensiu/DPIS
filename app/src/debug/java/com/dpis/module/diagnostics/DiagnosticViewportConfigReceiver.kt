package com.dpis.module.diagnostics

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.dpis.module.BuildConfig
import com.dpis.module.DpisApplication
import com.dpis.module.viewport.ViewportPropertySyncer
import com.dpis.module.viewport.ViewportTargetSpec
import org.json.JSONObject
import java.io.File

/** Debug-build-only, token-gated endpoint for viewport scale configuration read/write. */
class DiagnosticViewportConfigReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val store = DpisApplication.getConfigStore()
        val config = object : DiagnosticViewportConfigAutomation.ConfigAccess {
            override fun setViewportScale(
                packageName: String,
                scaleMilliPercent: Int,
            ): Boolean {
                val saved = store.setTargetViewportSpec(
                    packageName,
                    ViewportTargetSpec.relativeScale(scaleMilliPercent),
                )
                if (saved) ViewportPropertySyncer.syncTarget(packageName, store)
                return saved
            }

            override fun readViewportConfig(
                packageName: String,
            ): DiagnosticViewportConfigAutomation.ViewportConfigSnapshot {
                val identity = store.packageIdentity(packageName)
                val value = store.readPackageConfig(identity)
                return DiagnosticViewportConfigAutomation.ViewportConfigSnapshot(
                    packageIdentity = identity,
                    viewportWidthDp = store.getTargetViewportWidthDp(packageName),
                    scaleMilliPercent = store.getTargetViewportScaleMilliPercent(packageName),
                    scaleExplicit = store.hasTargetViewportScale(packageName),
                    storedMode = value.viewportApplyMode(),
                    effectiveMode = DiagnosticHookPlanResolver.resolve(store, packageName)
                        ?.resolvedViewportMode,
                    configuredPackageMember =
                        packageName in store.getConfiguredPackages(),
                    hasUserVisibleConfig = store.hasUserVisiblePackageConfig(identity),
                )
            }
        }

        val response = DiagnosticViewportConfigAutomation.execute(
            debugBuild = BuildConfig.DEBUG,
            action = intent?.action,
            token = intent?.getStringExtra(DiagnosticViewportConfigAutomation.EXTRA_TOKEN),
            operation = intent?.getStringExtra(DiagnosticViewportConfigAutomation.EXTRA_OPERATION),
            packageName = intent?.getStringExtra(DiagnosticViewportConfigAutomation.EXTRA_PACKAGE),
            scalePercent = intent?.takeIf {
                it.hasExtra(DiagnosticViewportConfigAutomation.EXTRA_SCALE_PERCENT)
            }?.getIntExtra(DiagnosticViewportConfigAutomation.EXTRA_SCALE_PERCENT, Int.MIN_VALUE),
            config = config,
        )
        val payload = JSONObject()
            .put("status", response.status)
            .put("packageName", response.packageName)
            .put("scalePercent", response.scalePercent)
            .put("scaleMilliPercent", response.scaleMilliPercent)
            .put("scaleExplicit", response.scaleExplicit)
            .put("viewportWidthDp", response.viewportWidthDp)
            .put("storedViewportMode", response.storedMode)
            .put("effectiveViewportMode", response.effectiveMode)
            .put("packageConfigOwnerUserId", response.packageIdentity?.userId)
            .put("configuredPackageMember", response.configuredPackageMember)
            .put("hasUserVisibleConfig", response.hasUserVisibleConfig)
            .toString()

        Log.i(TAG, payload)
        runCatching { File(context.cacheDir, RESULT_FILE_NAME).writeText(payload) }
            .onFailure { Log.w(TAG, "could not write response file", it) }
    }

    companion object {
        const val TAG = "DpisViewportAutomation"
        const val RESULT_FILE_NAME = "diagnostic-viewport-config.json"
    }
}
