package io.github.kwensiu.dpis.fonts.hookdomain

import io.github.kwensiu.dpis.hyperos.HyperOsNativeRoutePolicy

object PackageDefaults {
    private val exactDefaults: Map<String, Set<String>> = buildMap {
        // Compatibility supplements are limited to known runtimes; scheduler policy owns global fallbacks.
        val domains = setOf(Registry.ID_HYPEROS_NATIVE_FLUTTER)
        HyperOsNativeRoutePolicy.knownPackages().forEach { put(it, domains) }
    }

    @JvmStatic
    fun resolveExactDefaults(packageName: String?): Set<String> =
        if (packageName.isNullOrBlank()) emptySet() else exactDefaults[packageName].orEmpty()
}
