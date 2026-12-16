package io.github.kwensiu.dpis.fonts.hookdomain

import android.content.Context
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.hooks.HookDomainOverride
import io.github.kwensiu.dpis.hooks.HookDomainOverrideStore

/** Formats a persisted hook-domain override relative to the automatic baseline. */
class Presentation private constructor(
    private val domainOverride: HookDomainOverride,
) {
    companion object {
        @JvmStatic fun forAutomaticDomainsRaw(raw: String?) = forOverride(
            HookDomainOverrideStore.fromRaw(raw),
            Registry.automaticCustomizableDomains(),
        )

        @JvmStatic fun forOverride(
            domainOverride: HookDomainOverride?,
            automaticKnownDomains: Set<String>?,
        ) = Presentation(
            HookDomainOverrideStore.automaticIfSelectionMatchesAutomatic(
                domainOverride,
                automaticKnownDomains,
            ),
        )
    }

    fun displaysAsAutomatic() = !domainOverride.customPathEnabled

    fun normalizedRawOrNull(): String? = if (displaysAsAutomatic()) {
        null
    } else {
        HookDomainOverrideStore.formatCsv(domainOverride.enabledKnownDomains, domainOverride.unknownDomains)
    }

    fun buttonText(context: Context): String = if (displaysAsAutomatic()) {
        context.getString(R.string.dialog_font_hook_domains_title)
    } else {
        context.getString(
            R.string.dialog_font_hook_domains_title_with_count,
            selectedDisplayCount(),
            totalDisplayCount(),
        )
    }

    fun selectedDisplayCount() =
        Registry.orderedCustomizableDisplaySubset(domainOverride.enabledKnownDomains).size

    fun totalDisplayCount() = Registry.orderedCustomizableDisplayIdsList().size
}
