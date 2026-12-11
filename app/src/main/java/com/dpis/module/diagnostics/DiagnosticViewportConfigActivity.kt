package com.dpis.module.diagnostics

import android.os.Bundle
import com.dpis.module.BuildConfig
import com.dpis.module.DpisApplication
import com.dpis.module.diagnostics.ui.DiagnosticViewportConfigContent
import com.dpis.module.runtime.delivery.PackageRuntimeProperties
import com.dpis.module.settings.LocalizedActivity
import com.dpis.module.ui.design.setFeatureContent

class DiagnosticViewportConfigActivity : LocalizedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.DEBUG) {
            finish()
            return
        }

        val store = DpisApplication.getConfigStore()
        val config = DiagnosticViewportConfigStoreAccess(store) { packageName, configStore ->
            PackageRuntimeProperties.shared.sync(packageName, configStore)
        }

        setFeatureContent {
            DiagnosticViewportConfigContent(
                onBack = ::finish,
                onGet = { packageName ->
                    DiagnosticViewportConfigAutomation.read(
                        debugBuild = BuildConfig.DEBUG,
                        packageName = packageName,
                        config = config,
                    ).toString()
                },
                onSet = { packageName, scalePercent ->
                    DiagnosticViewportConfigAutomation.set(
                        debugBuild = BuildConfig.DEBUG,
                        packageName = packageName,
                        scalePercent = scalePercent,
                        config = config,
                    ).toString()
                },
            )
        }
    }
}
