package io.github.kwensiu.dpis.diagnostics

import android.os.Bundle
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.diagnostics.ui.DiagnosticViewportConfigContent
import io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties
import io.github.kwensiu.dpis.settings.LocalizedActivity
import io.github.kwensiu.dpis.ui.design.setFeatureContent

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
