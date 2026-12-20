package io.github.kwensiu.dpis.fonts.runtime

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.runtime.font.AndroidWebSettingsSetterHookRegistry
import io.github.kwensiu.dpis.runtime.font.AndroidWebSettingsSetterRegistration
import io.github.kwensiu.dpis.runtime.font.WebViewFontHookInstaller
import io.github.kwensiu.dpis.runtime.font.androidSetterHookId
import io.github.kwensiu.dpis.runtime.font.createWebSettingsTextZoomHooker
import io.github.kwensiu.dpis.runtime.font.installAndroidWebViewHooksInOrder
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilities
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilitiesResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class WebViewFontHookInstallerTest {
    @Test
    fun explicitDefaultZoomIsAnOverrideButOffKeepsTheIncomingZoom() {
        val modeKey = "package_config.$PACKAGE.font.mode"
        val prefs = FakePrefs()
        prefs.edit().putString(modeKey, FontApplyMode.FIELD_REWRITE).commit()
        val store =
            DpisConfigStore(prefs).apply {
                setTargetFontScalePercent(PACKAGE, DEFAULT_ZOOM_PERCENT)
            }

        assertEquals(
            DEFAULT_ZOOM_PERCENT,
            WebViewFontHookInstaller.resolveTargetTextZoom(store, PACKAGE),
        )

        prefs.edit().putString(modeKey, FontApplyMode.OFF).commit()
        assertNull(WebViewFontHookInstaller.resolveTargetTextZoom(store, PACKAGE))
    }

    @Test
    fun systemEmulationRequiresSystemHooksAndKeepsItsTargetWhenEnabled() {
        val disabledStore = storeWithZoom(DEFAULT_ZOOM_PERCENT, FontApplyMode.SYSTEM_EMULATION, false)
        assertNull(WebViewFontHookInstaller.resolveTargetTextZoom(disabledStore, PACKAGE))

        val enabledStore = storeWithZoom(DEFAULT_ZOOM_PERCENT, FontApplyMode.SYSTEM_EMULATION, true)
        assertEquals(
            DEFAULT_ZOOM_PERCENT,
            WebViewFontHookInstaller.resolveTargetTextZoom(enabledStore, PACKAGE),
        )
    }

    @Test
    fun configuredAndRuntimeZoomHonorSupportedBoundaries() {
        for (zoom in listOf(MIN_ZOOM_PERCENT, MAX_CONFIGURED_FONT_SCALE_PERCENT)) {
            assertEquals(
                zoom,
                WebViewFontHookInstaller.resolveTargetTextZoom(storeWithZoom(zoom), PACKAGE),
            )
        }

        for (targetZoom in listOf(MIN_ZOOM_PERCENT, MAX_ZOOM_PERCENT)) {
            val registry = AndroidWebSettingsSetterHookRegistry()
            val backend = FakeHookBackend()
            val method = registerSetter(registry, backend, FirstSettings::class.java, targetZoom)
            val settings = FirstSettings()

            backend.invoke(method, settings, EXTERNAL_ZOOM)

            assertEquals(targetZoom, settings.textZoom)
        }
    }

    @Test
    fun cachedSettingsRetainTheTargetAcrossRepeatedSetterWrites() {
        val registry = AndroidWebSettingsSetterHookRegistry()
        val backend = FakeHookBackend()
        val method = registerSetter(registry, backend, FirstSettings::class.java, TARGET_ZOOM)
        val cachedSettings = FirstSettings()

        backend.invoke(method, cachedSettings, EXTERNAL_ZOOM)
        assertEquals(TARGET_ZOOM, cachedSettings.textZoom)
        backend.invoke(method, cachedSettings, ALTERNATE_EXTERNAL_ZOOM)
        assertEquals(TARGET_ZOOM, cachedSettings.textZoom)
    }

    @Test
    fun repeatedGetSettingsRegistrationUpdatesTargetWithoutAddingAnotherHook() {
        val registry = AndroidWebSettingsSetterHookRegistry()
        val backend = FakeHookBackend()
        val method = registerSetter(registry, backend, FirstSettings::class.java, TARGET_ZOOM)
        registerSetter(registry, backend, FirstSettings::class.java, UPDATED_ZOOM)

        assertEquals(FIRST_REGISTRATION_COUNT, registry.registeredMethodCount)
        assertEquals(FIRST_REGISTRATION_COUNT, backend.registeredMethodCount)
        val settings = FirstSettings()
        backend.invoke(method, settings, EXTERNAL_ZOOM)
        assertEquals(UPDATED_ZOOM, settings.textZoom)
    }

    @Test
    fun concurrentGetSettingsCallbacksRegisterOneHookForTheSameMethod() {
        val registry = AndroidWebSettingsSetterHookRegistry()
        val backend = FakeHookBackend()
        val method = setterMethod(FirstSettings::class.java)
        val threadCount = CONCURRENT_REGISTRATIONS
        val ready = CountDownLatch(threadCount)
        val start = CountDownLatch(START_LATCH_COUNT)
        val executor = Executors.newFixedThreadPool(threadCount)
        try {
            val futures =
                (0 until threadCount).map {
                    executor.submit<Method> {
                        ready.countDown()
                        check(start.await(THREAD_WAIT_SECONDS, TimeUnit.SECONDS))
                        registerSetter(registry, backend, FirstSettings::class.java, TARGET_ZOOM)
                    }
                }
            assertTrue(ready.await(THREAD_WAIT_SECONDS, TimeUnit.SECONDS))
            start.countDown()
            futures.forEach { assertEquals(method, it.get(THREAD_WAIT_SECONDS, TimeUnit.SECONDS)) }
        } finally {
            executor.shutdownNow()
        }

        assertEquals(FIRST_REGISTRATION_COUNT, registry.registeredMethodCount)
        assertEquals(FIRST_REGISTRATION_COUNT, backend.registeredMethodCount)
    }

    @Test
    fun stableHookIdsDistinguishMethodNamesWithDollarAndUnderscore() {
        val nestedMethod =
            IdCollisionFixture.Nested::class.java.getMethod(
                "setTextZoom",
                Int::class.javaPrimitiveType,
            )
        val underscoredMethod =
            WebViewFontHookInstallerTest_IdCollisionFixture_Nested::class.java
                .getMethod("setTextZoom", Int::class.javaPrimitiveType)

        assertTrue(
            androidSetterHookId(nestedMethod) != androidSetterHookId(underscoredMethod),
        )
    }

    @Test
    fun differentRuntimeImplementationsRegisterTheirOwnMethods() {
        val registry = AndroidWebSettingsSetterHookRegistry()
        val backend = FakeHookBackend()
        val first = registerSetter(registry, backend, FirstSettings::class.java, TARGET_ZOOM)
        val second = registerSetter(registry, backend, SecondSettings::class.java, TARGET_ZOOM)

        assertEquals(TWO_REGISTRATION_COUNT, registry.registeredMethodCount)
        assertEquals(TWO_REGISTRATION_COUNT, backend.registeredMethodCount)
        assertTrue(androidSetterHookId(first) != androidSetterHookId(second))
    }

    @Test
    fun failedRegistrationIsNotRememberedAndCanBeRetried() {
        val registry = AndroidWebSettingsSetterHookRegistry()
        val backend = FakeHookBackend().apply { failuresRemaining = FAILED_REGISTRATION_COUNT }
        val method = setterMethod(FirstSettings::class.java)

        assertFalse(
            runCatching {
                registerSetter(registry, backend, FirstSettings::class.java, TARGET_ZOOM)
            }.isSuccess,
        )
        assertEquals(NO_REGISTRATIONS, registry.registeredMethodCount)
        assertEquals(NO_REGISTRATIONS, backend.registeredMethodCount)

        registerSetter(registry, backend, FirstSettings::class.java, TARGET_ZOOM)
        assertEquals(FIRST_REGISTRATION_COUNT, registry.registeredMethodCount)
        assertEquals(FIRST_REGISTRATION_COUNT, backend.registeredMethodCount)
        assertEquals(method, backend.registeredMethods.single())
    }

    @Test
    fun hotReloadReinstallsCachedSettersBeforeInstallingGetterHook() {
        val installEvents = mutableListOf<String>()

        installAndroidWebViewHooksInOrder(
            installSettingsHooks = { installEvents += "settings" },
            installGetterHook = { installEvents += "getter" },
        )

        assertEquals(listOf("settings", "getter"), installEvents)
    }

    @Test
    fun hotReloadReinstallsDiscoveredSetterWithoutAnotherGetterCall() {
        val registry = AndroidWebSettingsSetterHookRegistry()
        val oldBackend = FakeHookBackend()
        val newBackend = FakeHookBackend()
        val method = registerSetter(registry, oldBackend, FirstSettings::class.java, TARGET_ZOOM)
        val originalId = oldBackend.registeredIds.single()
        var failureCount = 0

        oldBackend.unhookAll()
        registry.resetForHotReload()
        reinstallSetters(registry, newBackend, UPDATED_ZOOM) { _, _ -> failureCount++ }

        assertEquals(NO_REGISTRATIONS, failureCount)
        assertEquals(originalId, newBackend.registeredIds.last())
        assertEquals(FIRST_REGISTRATION_COUNT, registry.registeredMethodCount)
        assertEquals(FIRST_REGISTRATION_COUNT, newBackend.registeredMethodCount)
        val cachedSettings = FirstSettings()
        newBackend.invoke(method, cachedSettings, EXTERNAL_ZOOM)
        assertEquals(UPDATED_ZOOM, cachedSettings.textZoom)
    }

    @Test
    fun failedSetterRehookDoesNotBlockOtherDiscoveredSetters() {
        val registry = AndroidWebSettingsSetterHookRegistry()
        val oldBackend = FakeHookBackend()
        val newBackend = FakeHookBackend()
        val firstMethod = registerSetter(registry, oldBackend, FirstSettings::class.java, TARGET_ZOOM)
        val secondMethod = registerSetter(registry, oldBackend, SecondSettings::class.java, TARGET_ZOOM)
        oldBackend.unhookAll()
        registry.resetForHotReload()
        newBackend.failuresRemaining = FIRST_REGISTRATION_COUNT
        var failureCount = NO_REGISTRATIONS

        reinstallSetters(registry, newBackend, UPDATED_ZOOM) { _, _ -> failureCount++ }

        assertEquals(FIRST_REGISTRATION_COUNT, failureCount)
        assertEquals(listOf(secondMethod), newBackend.registeredMethods)
        assertEquals(FIRST_REGISTRATION_COUNT, registry.registeredMethodCount)
        val cachedSettings = SecondSettings()
        newBackend.invoke(secondMethod, cachedSettings, EXTERNAL_ZOOM)
        assertEquals(UPDATED_ZOOM, cachedSettings.textZoom)
        assertTrue(firstMethod !in newBackend.registeredMethods)
    }

    @Test
    fun legacyBackendHooksWithoutModernStableIds() {
        val registry = AndroidWebSettingsSetterHookRegistry()
        val backend = FakeHookBackend(apiVersion = LEGACY_HOOK_API_VERSION)
        val capabilities = HookCapabilitiesResolver.fromBackend(backend)
        val method =
            registerSetter(
                registry,
                backend,
                FirstSettings::class.java,
                TARGET_ZOOM,
                capabilities,
            )

        assertFalse(capabilities.supportsStableHookIds())
        assertFalse(capabilities.supportsHotReloadCallbacks())
        assertTrue(backend.registeredStableIds.isEmpty())
        val settings = FirstSettings()
        backend.invoke(method, settings, EXTERNAL_ZOOM)
        assertEquals(TARGET_ZOOM, settings.textZoom)
    }

    private interface ZoomSettings {
        val textZoom: Int

        fun setTextZoom(zoom: Int)
    }

    private class FirstSettings : ZoomSettings {
        override var textZoom: Int = DEFAULT_ZOOM_PERCENT
            private set

        override fun setTextZoom(zoom: Int) {
            textZoom = zoom
        }
    }

    private class SecondSettings : ZoomSettings {
        override var textZoom: Int = DEFAULT_ZOOM_PERCENT
            private set

        override fun setTextZoom(zoom: Int) {
            textZoom = zoom
        }
    }

    private class IdCollisionFixture {
        class Nested {
            var zoom = DEFAULT_ZOOM_PERCENT
                private set

            fun setTextZoom(zoom: Int) {
                this.zoom = zoom
            }
        }
    }

    private class FakeHookBackend(
        override val apiVersion: Int = MODERN_HOOK_API_VERSION,
    ) : HookBackend {
        private val hooks = LinkedHashMap<Executable, FakeHandle>()
        val registeredIds = mutableListOf<String>()
        val registeredStableIds = mutableListOf<String>()
        val registeredMethods = mutableListOf<Executable>()
        var failuresRemaining: Int = NO_REGISTRATIONS
        val registeredMethodCount: Int
            get() = hooks.size

        override fun hook(executable: Executable): HookBackend.HookBuilder = FakeBuilder(executable)

        override fun log(
            priority: Int,
            tag: String,
            message: String,
        ) = Unit

        fun invoke(
            method: Method,
            receiver: ZoomSettings,
            zoom: Int,
        ) {
            val handle = requireNotNull(hooks[method])
            handle.hooker.intercept(FakeChain(receiver, zoom))
        }

        fun unhookAll() {
            hooks.values.toList().forEach { it.unhook() }
        }

        private inner class FakeBuilder(
            private val executable: Executable,
        ) : HookBackend.HookBuilder {
            private var assignedId: String? = null

            override fun setPriority(priority: Int): HookBackend.HookBuilder = this

            override fun setId(id: String): HookBackend.HookBuilder =
                apply {
                    assignedId = id
                    registeredStableIds += id
                }

            override fun setExceptionMode(mode: HookBackend.ExceptionMode): HookBackend.HookBuilder = this

            override fun intercept(hooker: HookBackend.Hooker): HookBackend.HookHandle {
                if (failuresRemaining > 0) {
                    failuresRemaining--
                    error("registration failed")
                }
                val id = assignedId ?: executable.toGenericString()
                val handle = FakeHandle(executable, id, hooker)
                hooks[executable] = handle
                registeredIds += id
                registeredMethods += executable
                return handle
            }
        }

        private inner class FakeHandle(
            override val executable: Executable,
            override val id: String,
            var hooker: HookBackend.Hooker,
        ) : HookBackend.HookHandle {
            override fun unhook() {
                if (hooks[executable] === this) hooks.remove(executable)
            }

            override fun replaceHook(hooker: HookBackend.Hooker) {
                this.hooker = hooker
            }
        }
    }

    private class FakeChain(
        override val thisObject: Any,
        private var zoom: Int,
    ) : HookBackend.Chain {
        override val args: List<Any?>
            get() = listOf(zoom)

        override fun getArg(index: Int): Any? = args[index]

        override fun proceed(): Any? {
            (thisObject as ZoomSettings).setTextZoom(zoom)
            return null
        }

        override fun proceed(args: Array<Any?>): Any? {
            zoom = args[0] as Int
            return proceed()
        }
    }

    private companion object {
        private fun reinstallSetters(
            registry: AndroidWebSettingsSetterHookRegistry,
            backend: FakeHookBackend,
            targetZoom: Int,
            onFailure: (Class<*>, Throwable) -> Unit = { _, _ -> },
        ) {
            registry.reinstallDiscoveredSetters(
                registrationFactory = { settingsClass, method ->
                    AndroidWebSettingsSetterRegistration(
                        PACKAGE,
                        settingsClass,
                        method,
                        targetZoom,
                        androidSetterHookId(method),
                        backend,
                        HookCapabilitiesResolver.fromBackend(backend),
                    )
                },
                hookerFactory = { _, target ->
                    createWebSettingsTextZoomHooker(
                        target = target,
                        updateGuard = ThreadLocal.withInitial { false },
                        acceptsReceiver = { it is ZoomSettings },
                    ) { receiver, _, zoom ->
                        (receiver as ZoomSettings).setTextZoom(zoom)
                    }
                },
                onFailure = onFailure,
            )
        }

        private fun storeWithZoom(
            zoom: Int,
            mode: String = FontApplyMode.FIELD_REWRITE,
            systemHooksEnabled: Boolean = true,
        ): DpisConfigStore {
            val prefs = FakePrefs()
            prefs.edit().putString("package_config.$PACKAGE.font.mode", mode).commit()
            return DpisConfigStore(prefs).apply {
                setTargetFontScalePercent(PACKAGE, zoom)
                setSystemServerHooksEnabled(systemHooksEnabled)
            }
        }

        private fun registerSetter(
            registry: AndroidWebSettingsSetterHookRegistry,
            backend: FakeHookBackend,
            settingsClass: Class<out ZoomSettings>,
            targetZoom: Int,
            capabilities: HookCapabilities = HookCapabilitiesResolver.fromBackend(backend),
        ): Method {
            val method = setterMethod(settingsClass)
            registry.installOrUpdate(
                AndroidWebSettingsSetterRegistration(
                    packageName = PACKAGE,
                    settingsClass = settingsClass,
                    method = method,
                    targetZoom = targetZoom,
                    hookId = androidSetterHookId(method),
                    xposed = backend,
                    apiCapabilities = capabilities,
                ),
            ) { target ->
                createWebSettingsTextZoomHooker(
                    target = target,
                    updateGuard = ThreadLocal.withInitial { false },
                    acceptsReceiver = { it is ZoomSettings },
                ) { receiver, _, zoom ->
                    (receiver as ZoomSettings).setTextZoom(zoom)
                }
            }
            return method
        }

        private fun setterMethod(settingsClass: Class<out ZoomSettings>): Method =
            settingsClass.getMethod("setTextZoom", Int::class.javaPrimitiveType)

        const val PACKAGE = "com.example.browser"
        const val DEFAULT_ZOOM_PERCENT = 100
        const val TARGET_ZOOM = 115
        const val UPDATED_ZOOM = 180
        const val MIN_ZOOM_PERCENT = 50
        const val MAX_ZOOM_PERCENT = 500
        const val MAX_CONFIGURED_FONT_SCALE_PERCENT = 300
        const val EXTERNAL_ZOOM = 130
        const val ALTERNATE_EXTERNAL_ZOOM = 80
        const val CONCURRENT_REGISTRATIONS = 8
        const val THREAD_WAIT_SECONDS = 5L
        const val START_LATCH_COUNT = 1
        const val FAILED_REGISTRATION_COUNT = 1
        const val NO_REGISTRATIONS = 0
        const val LEGACY_HOOK_API_VERSION = 82
        const val MODERN_HOOK_API_VERSION = 102
        const val FIRST_REGISTRATION_COUNT = 1
        const val TWO_REGISTRATION_COUNT = 2
    }
}

@Suppress("ClassName")
private class WebViewFontHookInstallerTest_IdCollisionFixture_Nested {
    var zoom = 0
        private set

    fun setTextZoom(zoom: Int) {
        this.zoom = zoom
    }
}
