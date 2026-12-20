package io.github.kwensiu.dpis.runtime.delivery

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.runtime.transport.RootCommandRunner
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory

/** Clears per-package DPIS runtime mirrors once after a fresh app installation. */
object RuntimePropertyInstallCleanup {
    private const val PREFERENCES = "runtime_property_install_state"
    private const val INITIALIZED = "per_package_properties_initialized"

    private val CLEANUP_EXECUTOR = Executors.newSingleThreadExecutor(
        ThreadFactory { runnable ->
            Thread(runnable, "DPIS-runtime-property-install-cleanup").apply {
                isDaemon = true
            }
        }
    )

    private val liveOnlyFields = listOf("font", "rustbin")
    private val mirroredFields = mapOf(
        "vp" to "0",
        "vptype" to ViewportTargetType.OFF,
        "vpscale" to "0",
        "vpcfg" to "0",
        "vpmode" to ViewportApplyMode.OFF,
        "forcefont" to "0",
        "compatfont" to "0",
        "fontmode" to FontApplyMode.OFF,
        "typeface" to "0",
        "hookdomains" to "0",
        "wechat.dpi" to "0",
    )

    @JvmStatic
    fun initializeAsync(context: Context?, ownerUserId: Int, onComplete: Runnable? = null) {
        if (context == null) {
            onComplete?.run()
            return
        }
        val applicationContext = context.applicationContext ?: context
        CLEANUP_EXECUTOR.execute {
            try {
                val preferences = applicationContext.getSharedPreferences(
                    PREFERENCES,
                    Context.MODE_PRIVATE
                )
                PackageRuntimeProperties.shared.withOwnerCleanupLock(ownerUserId) {
                    initializeOnce(preferences, ownerUserId, RootCommandRunner::run)
                }
            } finally {
                onComplete?.run()
            }
        }
    }

    internal fun initializeOnce(
        preferences: SharedPreferences,
        ownerUserId: Int,
        runCommand: (String) -> Boolean,
    ) {
        if (!preferences.getBoolean(INITIALIZED, false) && runCommand(buildCleanupCommand(ownerUserId))) {
            preferences.edit {
                putBoolean(INITIALIZED, true)
            }
        }
    }

    private fun buildCleanupCommand(ownerUserId: Int): String {
        val cases = buildString {
            for (field in liveOnlyFields) {
                append("    'debug.dpis.$field.$ownerUserId') value=0 ;;\n")
            }
            for ((field, value) in mirroredFields) {
                append("    'debug.dpis.$field.$ownerUserId'|'persist.debug.dpis.$field.$ownerUserId') value=$value ;;\n")
            }
        }
        val hashPattern = "[0123456789abcdef]".repeat(8)
        // Check getprop before consuming its output. Feed the loop without a pipeline so a
        // failed write stays visible in the shell's final status, even if later writes succeed.
        return """
            |properties=${'$'}(getprop) || exit 1
            |status=0
            |while IFS= read -r line; do
            |  case "${'$'}line" in
            |    '['*']: ['*']') property=${'$'}{line%%']: ['*}; property=${'$'}{property#'['} ;;
            |    *) continue ;;
            |  esac
            |  case "${'$'}{property##*.}" in
            |    $hashPattern) ;;
            |    *) continue ;;
            |  esac
            |  case "${'$'}{property%.*}" in
            |$cases    *) continue ;;
            |  esac
            |  setprop "${'$'}property" "${'$'}value" || status=1
            |done <<EOF
            |${'$'}properties
            |EOF
            |exit "${'$'}status"
        """.trimMargin()
    }
}
