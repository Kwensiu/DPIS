package io.github.kwensiu.dpis.runtime.lifecycle

import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.runtime.legacy.Xposed82HookRegistration
import de.robv.android.xposed.XposedBridge
import java.util.concurrent.atomic.AtomicBoolean

internal object XposedSelfActivationInstaller {
    private const val APPLICATION_CLASS_NAME = "io.github.kwensiu.dpis.DpisApplication"
    private const val MARK_METHOD_NAME = "markXposedSelfLoaded"
    private const val LEGACY_CONSTRUCTOR_MARKER_FIELD_NAME =
        "xposedSelfLoadedByLegacyConstructorHook"
    private val CONSTRUCTOR_REGISTRATION_INSTALLED = AtomicBoolean(false)

    fun markIfSelfPackage(
        packageName: String?,
        classLoader: ClassLoader?,
        source: String?,
        registration: () -> Xposed82HookRegistration,
    ) {
        if (BuildConfig.APPLICATION_ID != packageName || classLoader == null) return
        if (XposedSelfActivation.markIfSelfPackage(packageName, classLoader, source)) {
            XposedBridge.log("DPIS legacy xposed self activation marked: source=$source")
        }
        installConstructorMarker(registration(), classLoader, source)
    }

    private fun installConstructorMarker(
        registration: Xposed82HookRegistration,
        classLoader: ClassLoader,
        source: String?
    ) {
        if (!CONSTRUCTOR_REGISTRATION_INSTALLED.compareAndSet(false, true)) return
        try {
            val applicationClass = classLoader.loadClass(APPLICATION_CLASS_NAME)
            registration.constructors(applicationClass, after = { param ->
                    val marker = applicationClass.getDeclaredField(
                        LEGACY_CONSTRUCTOR_MARKER_FIELD_NAME,
                    ).apply { isAccessible = true }
                    marker.setBoolean(param.thisObject, true)
                    val mark = applicationClass.getDeclaredMethod(MARK_METHOD_NAME).apply {
                        isAccessible = true
                    }
                    mark.invoke(null)
                    XposedBridge.log(
                        "DPIS legacy xposed self activation constructor marked: " +
                                "source=$source, appClass=${applicationClass.name}",
                    )
                    DpisLog.i(
                        "legacy xposed self activation constructor marked: source=$source",
                    )
            })
            XposedBridge.log(
                "DPIS legacy xposed self activation constructor hook installed: " +
                        "source=$source, appClass=${applicationClass.name}",
            )
            DpisLog.i("legacy xposed self activation constructor hook installed: source=$source")
        } catch (throwable: Throwable) {
            CONSTRUCTOR_REGISTRATION_INSTALLED.set(false)
            XposedBridge.log(
                "DPIS legacy xposed self activation constructor hook failed: " +
                        "source=$source, error=$throwable",
            )
            DpisLog.e(
                "legacy xposed self activation constructor hook failed: source=$source",
                throwable,
            )
        }
    }
}
