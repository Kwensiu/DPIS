package io.github.kwensiu.dpis.runtime.legacy

import io.github.kwensiu.dpis.config.DpisConfigStore
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

internal object ResourceHost {
    private val CURRENT_PACKAGE_METHOD = AtomicReference<Method?>()
    private val LEGACY_HOST_STORE_CACHE = ConcurrentHashMap<String, DpisConfigStore>()

    // ActivityThread.currentPackageName is a guarded legacy fallback; no public API reports that hook host identity.
    @Suppress("PrivateApi", "DiscouragedPrivateApi")
    fun resolvePackageName(fallbackPackageName: String?): String? {
        try {
            var cached: Method? =
                CURRENT_PACKAGE_METHOD.get()
            if (cached == null) {
                val activityThreadClass: Class<*> = Class.forName("android.app.ActivityThread")
                var method: Method = activityThreadClass.getDeclaredMethod("currentPackageName")
                method.isAccessible = true
                if (!CURRENT_PACKAGE_METHOD.compareAndSet(
                        null,
                        method
                    )
                ) {
                    method =
                        CURRENT_PACKAGE_METHOD.get()!!
                }
                cached = method
            }
            val value: Any? = cached.invoke(null)
            if (value is String && !value.isBlank()) {
                return value
            }
        } catch (ignored: Throwable) {
        }
        return fallbackPackageName
    }

    fun resolveStore(
        packageName: String?,
        fallbackStore: DpisConfigStore?
    ): DpisConfigStore? {
        if (packageName == null || packageName.isBlank()) {
            return fallbackStore
        }
        try {
            return LEGACY_HOST_STORE_CACHE.computeIfAbsent(
                packageName, XSharedPreferencesConfigStoreFactory::create
            )
        } catch (ignored: Throwable) {
            return fallbackStore
        }
    }
}
