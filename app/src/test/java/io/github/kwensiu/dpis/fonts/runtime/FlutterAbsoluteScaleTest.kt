package io.github.kwensiu.dpis.fonts.runtime

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.hookdomain.Arbitration
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsFontHookInstaller
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.flutter.embedding.engine.systemchannels.SettingsChannel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Executable

class FlutterAbsoluteScaleTest {
    @Before
    @After
    fun resetHooks() {
        FlutterSettingsFontHookInstaller.resetForHotReload()
    }

    @Test
    fun installedSettingsHookResetsIncomingScaleToExplicitDefault() {
        val backend = SettingsBackend()
        FlutterSettingsFontHookInstaller.install(backend, PACKAGE, store(FontApplyMode.FIELD_REWRITE), domainPlan)

        assertEquals(1.0f, backend.setTextScaleFactor(INCOMING_SCALE), 0f)
    }

    @Test
    fun installedSettingsHookLeavesIncomingScaleAloneInOffMode() {
        val backend = SettingsBackend()
        FlutterSettingsFontHookInstaller.install(backend, PACKAGE, store(FontApplyMode.OFF), domainPlan)

        assertEquals(INCOMING_SCALE, backend.setTextScaleFactor(INCOMING_SCALE), 0f)
    }

    @Test
    fun lateDiscoveredSettingsHookResetsIncomingScaleToExplicitDefault() {
        val backend = SettingsBackend()
        FlutterSettingsFontHookInstaller.retryWithAppClassLoader(
            backend,
            PACKAGE,
            store(FontApplyMode.FIELD_REWRITE),
            domainPlan,
            javaClass.classLoader,
        )

        assertEquals(1.0f, backend.setTextScaleFactor(INCOMING_SCALE), 0f)
    }

    @Test
    fun lateDiscoveredSettingsHookLeavesIncomingScaleAloneInOffMode() {
        val backend = SettingsBackend()
        FlutterSettingsFontHookInstaller.retryWithAppClassLoader(
            backend,
            PACKAGE,
            store(FontApplyMode.OFF),
            domainPlan,
            javaClass.classLoader,
        )

        assertEquals(INCOMING_SCALE, backend.setTextScaleFactor(INCOMING_SCALE), 0f)
    }

    private val domainPlan =
        Arbitration.resolveDomainPlan(
            fontScaleEnabled = true,
            fieldRewriteEnabled = true,
            flutterSettingsEnabled = true,
            hyperOsNativeFlutterEnabled = false,
        )

    private fun store(mode: String): DpisConfigStore {
        val prefs = FakePrefs()
        prefs.edit().putString("package_config.$PACKAGE.font.mode", mode).commit()
        return DpisConfigStore(prefs).apply { setTargetFontScalePercent(PACKAGE, DEFAULT_FONT_SCALE_PERCENT) }
    }

    private class SettingsBackend : HookBackend {
        override val apiVersion = HOOK_API_VERSION

        private val builder = SettingsChannel.MessageBuilder()
        private var scaleHook: HookBackend.Hooker? = null

        fun setTextScaleFactor(incoming: Float): Float {
            val hook = scaleHook ?: return builder.setTextScaleFactor(incoming)
            return hook.intercept(
                object : HookBackend.Chain {
                    override val thisObject = builder
                    override val args = listOf(incoming)

                    override fun getArg(index: Int) = args[index]

                    override fun proceed() = builder.setTextScaleFactor(incoming)

                    override fun proceed(args: Array<Any?>) = builder.setTextScaleFactor(args[0] as Float)
                },
            ) as Float
        }

        override fun hook(executable: Executable): HookBackend.HookBuilder =
            object : HookBackend.HookBuilder {
                override fun setPriority(priority: Int) = this

                override fun setId(id: String) = this

                override fun setExceptionMode(mode: HookBackend.ExceptionMode) = this

                override fun intercept(hooker: HookBackend.Hooker): HookBackend.HookHandle {
                    if (executable.declaringClass == builder.javaClass && executable.name == "setTextScaleFactor") {
                        scaleHook = hooker
                    }
                    return object : HookBackend.HookHandle {
                        override val id = executable.name
                        override val executable = executable

                        override fun unhook() = error("Unexpected unhook")

                        override fun replaceHook(hooker: HookBackend.Hooker) = error("Unexpected replacement")
                    }
                }
            }

        override fun log(
            priority: Int,
            tag: String,
            message: String,
        ) = Unit
    }

    private companion object {
        const val PACKAGE = "com.example.flutter"
        const val DEFAULT_FONT_SCALE_PERCENT = 100
        const val HOOK_API_VERSION = 102
        const val INCOMING_SCALE = 1.3f
    }
}
