package io.github.kwensiu.dpis.templates

import android.annotation.SuppressLint
import android.content.SharedPreferences

/** Persists the global editor prefill without ever creating a configured package entry. */
class GlobalPrefillStore(
    private val preferences: SharedPreferences,
) {
    fun read(): TemplateConfigValue = TemplateCustomSemantics.customValue(
        TemplateConfigPreferences.read(preferences, PREFIX),
    )

    // KTX edit { } returns Unit; preserve the synchronous commit result.
    @SuppressLint("UseKtx")
    fun write(value: TemplateConfigValue?): Boolean = preferences.edit().run {
        TemplateConfigPreferences.write(this, PREFIX, TemplateCustomSemantics.customValue(value))
        commit()
    }

    // KTX edit { } returns Unit; preserve the synchronous commit result.
    @SuppressLint("UseKtx")
    fun clear(): Boolean = preferences.edit().run {
        TemplateConfigPreferences.clear(this, PREFIX)
        commit()
    }

    private companion object {
        const val PREFIX = "default_config."
    }
}
