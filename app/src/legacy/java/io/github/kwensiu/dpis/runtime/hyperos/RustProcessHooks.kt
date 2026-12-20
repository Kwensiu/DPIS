package io.github.kwensiu.dpis.runtime.hyperos

import io.github.kwensiu.dpis.config.PerAppDisplayConfigSource
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.runtime.legacy.Xposed82HookRegistration
import java.lang.reflect.Modifier

internal object RustProcessHooks {
    private const val RUST_PROCESS_IMPL = "android.os.RustProcessImpl"
    private const val START_RUST_PROCESS = "startRustProcess"

    fun install(
        registration: Xposed82HookRegistration,
        source: PerAppDisplayConfigSource?
    ): Boolean {
        val clazz = resolveClass(RUST_PROCESS_IMPL)
        if (clazz == null) {
            DpisLog.i(
                "DPIS_FONT HyperOS Rust process legacy hook missing: class=$RUST_PROCESS_IMPL",
            )
            return false
        }
        var installed = false
        for (method in clazz.declaredMethods) {
            if (START_RUST_PROCESS != method.name || Modifier.isAbstract(method.modifiers)) {
                continue
            }
            registration.hook(
                method,
                before = before@{ param ->
                    try {
                        val args = param.args.toList()
                        HyperOsRustProcessHookInstaller.logTargetArgumentProbeForLegacy(args)
                        val updatedArgs =
                            HyperOsRustProcessHookInstaller.applyEnvironmentArgsForLegacy(
                                source,
                                args
                            )
                        if (updatedArgs != null) {
                            updatedArgs.copyInto(param.args)
                        }
                    } catch (throwable: Throwable) {
                        DpisLog.e(
                            "DPIS_FONT HyperOS Rust process legacy env hook failed",
                            throwable,
                        )
                    }
                },
            )
            installed = true
        }
        if (installed) {
            DpisLog.i(
                "DPIS_FONT HyperOS Rust process legacy hook installed: " +
                        "class=$RUST_PROCESS_IMPL, method=$START_RUST_PROCESS",
            )
        } else {
            DpisLog.i(
                "DPIS_FONT HyperOS Rust process legacy hook missing: method=$START_RUST_PROCESS",
            )
        }
        return installed
    }

    private fun resolveClass(className: String): Class<*>? = try {
        Class.forName(className)
    } catch (_: Throwable) {
        null
    }
}
