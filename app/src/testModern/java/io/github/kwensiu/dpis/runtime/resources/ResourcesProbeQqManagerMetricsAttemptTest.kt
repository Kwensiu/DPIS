package io.github.kwensiu.dpis.runtime.resources

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.RegistrationAttemptIdentity
import io.github.kwensiu.dpis.diagnostics.RuntimeBridgeEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.root.RootAppProcessLauncher.ShellResult
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.InstallAttemptAwareHookBackend
import io.github.kwensiu.dpis.runtime.installation.QqManagerMetricsRetryLifecycleSource
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import com.tencent.mobileqq.app.FontSettingManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import io.github.kwensiu.dpis.runtime.resources.QqMetricsOwnerScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Executable

class ResourcesProbeQqManagerMetricsAttemptTest {
    @Before
    fun setUp() {
        RuntimeBridgeEvents.setBridgeSink(null)
        RuntimeTransport.cancel { ShellResult(0, "") }
        RuntimeBridgeEvents.flushForTest()
        ResourcesProbeHookInstaller.resetForHotReload()
        TargetViewportWidthResolver.resetResolveCacheForTest()
        QqMetricsOwner.resetForHotReload()
    }

    @After
    fun tearDown() {
        QqMetricsOwner.resetForHotReload()
        ResourcesProbeHookInstaller.resetForHotReload()
        TargetViewportWidthResolver.resetResolveCacheForTest()
        RuntimeBridgeEvents.setBridgeSink(null)
        RuntimeTransport.cancel { ShellResult(0, "") }
        RuntimeBridgeEvents.flushForTest()
    }

    @Test
    fun failedRegistrationRollsBackAndHotReloadRetryGetsANewAttempt() {
        val bridgeLines = mutableListOf<String>()
        startCapture(bridgeLines)
        val store = DpisConfigStore(FakePrefs(), OWNER_USER_ID)
        val backend = RecordingHookBackend(failAtRegistration = 3)
        installContext(backend, store)
        val classLoader = FontSettingManager::class.java.classLoader

        bind(backend, store, classLoader, QqManagerMetricsRetryLifecycleSource.PACKAGE_READY)

        assertEquals(EXPECTED_METHODS.take(3), backend.registered.map(Executable::getName))
        assertEquals(
            listOf(backend.registered[1].name, backend.registered[0].name),
            backend.unhooked.map(Executable::getName),
        )
        assertEquals(1, backend.attempts.size)
        assertAttempt(
            backend.attempts[0],
            store,
            QqManagerMetricsRetryLifecycleSource.PACKAGE_READY,
        )
        assertTrue(bridgeLines.single().contains("installSource=package-ready"))

        backend.clearRegistrations()
        backend.failAtRegistration = null
        bind(backend, store, classLoader, QqManagerMetricsRetryLifecycleSource.HOT_RELOAD_REPLAY)

        assertEquals(EXPECTED_METHODS, backend.registered.map(Executable::getName))
        assertEquals(2, backend.attempts.size)
        assertAttempt(
            backend.attempts[1],
            store,
            QqManagerMetricsRetryLifecycleSource.HOT_RELOAD_REPLAY,
        )
        assertTrue(backend.attempts[0].attemptId != backend.attempts[1].attemptId)
        assertTrue(bridgeLines[1].contains("installSource=hot-reload-replay"))

        backend.clearRegistrations()
        bind(backend, store, classLoader, QqManagerMetricsRetryLifecycleSource.PACKAGE_READY)
        assertTrue(backend.registered.isEmpty())
        assertEquals(3, backend.attempts.size)
        assertTrue(backend.attempts[1].attemptId != backend.attempts[2].attemptId)
        assertEquals(3, bridgeLines.size)
    }

    @Test
    fun attemptWaitsForPackageLoaderIsolationAndCurrentProcessOwnerGates() {
        val bridgeLines = mutableListOf<String>()
        startCapture(bridgeLines)
        val store = DpisConfigStore(FakePrefs(), OWNER_USER_ID)
        val backend = RecordingHookBackend()
        installContext(backend, store)
        val classLoader = FontSettingManager::class.java.classLoader

        bind(backend, store, classLoader, QqManagerMetricsRetryLifecycleSource.PACKAGE_READY, "com.example.other")
        bind(backend, store, null, QqManagerMetricsRetryLifecycleSource.PACKAGE_READY)
        bind(
            backend,
            store,
            classLoader,
            QqManagerMetricsRetryLifecycleSource.PACKAGE_READY,
            currentProcessId = PROCESS_ID + 1,
        )

        assertTrue(backend.attempts.isEmpty())
        assertTrue(backend.registered.isEmpty())
        assertTrue(bridgeLines.isEmpty())

        QqMetricsOwner.resetForHotReload()
        installContext(backend, store, isolationEnabled = false)
        bind(backend, store, classLoader, QqManagerMetricsRetryLifecycleSource.PACKAGE_READY)
        assertTrue(backend.attempts.isEmpty())
        assertTrue(backend.registered.isEmpty())
        assertTrue(bridgeLines.isEmpty())
    }

    @Test
    fun captureGatesOnlyAttemptReceiptsNotQQHookRegistration() {
        val store = DpisConfigStore(FakePrefs(), OWNER_USER_ID)
        val backend = RecordingHookBackend()
        installContext(backend, store)
        backend.clearRegistrations()

        bind(backend, store, FontSettingManager::class.java.classLoader, QqManagerMetricsRetryLifecycleSource.PACKAGE_READY)

        assertEquals(EXPECTED_METHODS, backend.registered.map(Executable::getName))
        assertTrue(backend.attempts.isEmpty())
    }
    @Test
    fun activeManagerScopeReturnsExactQqMetricsAndPreservesFallbacks() {
        val store = DpisConfigStore(FakePrefs(), OWNER_USER_ID)
        val backend = RecordingHookBackend()
        installContext(backend, store)
        val qqMetrics = android.util.DisplayMetrics()
        FontSettingManager.customMetrics = qqMetrics
        val fallback = android.util.DisplayMetrics()
        val select = { packageName: String?, metrics: android.util.DisplayMetrics ->
            DisplayMetricsProviderRegistry.select(packageName, metrics) { it }
        }

        assertSame(fallback, select(QQ_PACKAGE, fallback))
        bind(backend, store, FontSettingManager::class.java.classLoader, QqManagerMetricsRetryLifecycleSource.PACKAGE_READY)
        val managerHooker = backend.hookers.entries.single { it.key.name == "setCustomDensity" }.value
        val activeResult = invokeHook(managerHooker) { select(QQ_PACKAGE, fallback) }
        assertSame(qqMetrics, activeResult)
        assertSame(fallback, select("com.example.other", fallback))

        FontSettingManager.customMetrics = null
        val unavailableResult = invokeHook(managerHooker) { select(QQ_PACKAGE, fallback) }
        assertSame(fallback, unavailableResult)
        QqMetricsOwner.resetForHotReload()
        assertSame(fallback, select(QQ_PACKAGE, fallback))
    }

    @Test
    fun resourcesProbeInstallerContainsNoQqOwnershipApiOrBranch() {
        val source = java.io.File(
            "src/main/java/io/github/kwensiu/dpis/runtime/resources/ResourcesProbeHookInstaller.kt",
        ).readText()
        assertFalse(source.contains("QQ"))
        assertFalse(source.contains("qq"))
    }


    @Test
    fun probeLoggingPreservesQqCopyHooksAndManagerRegistrationOrder() {
        val store = DpisConfigStore(FakePrefs(), OWNER_USER_ID)
        val backend = RecordingHookBackend()
        installContext(backend, store, probeHooksEnabled = true, clearRegistrations = false)

        bind(backend, store, FontSettingManager::class.java.classLoader, QqManagerMetricsRetryLifecycleSource.PACKAGE_READY)

        assertEquals(
            listOf("setTo", "setToDefaults") + EXPECTED_METHODS,
            backend.registered.map(Executable::getName),
        )
    }

    @Test
    fun probeLoggingInstallsQqCopyHooksWithoutManagerMetricsIsolation() {
        val store = DpisConfigStore(FakePrefs(), OWNER_USER_ID)
        val backend = RecordingHookBackend()
        installContext(
            backend,
            store,
            isolationEnabled = false,
            probeHooksEnabled = true,
            clearRegistrations = false,
        )

        assertEquals(listOf("setTo", "setToDefaults"), backend.registered.map(Executable::getName))
        assertTrue(backend.attempts.isEmpty())
    }

    @Test
    fun disabledProbeKeepsQqIsolationFallbackOnOriginalMetrics() {
        val store = DpisConfigStore(FakePrefs(), OWNER_USER_ID)
        store.setSystemServerHooksEnabled(false)
        store.setTargetViewportWidthDp(QQ_PACKAGE, 200)
        store.setTargetViewportApplyMode(QQ_PACKAGE, ViewportApplyMode.COMPAT)
        assertEquals(200, TargetViewportWidthResolver.resolve(store, QQ_PACKAGE))

        val backend = RecordingHookBackend()
        installContext(backend, store, probeHooksEnabled = false, clearRegistrations = false)
        ResourcesProbeHookInstaller.installForProcess(
            xposed = backend,
            packageName = QQ_PACKAGE,
            store = store,
            policy = null,
            currentProcessId = PROCESS_ID,
            probeHooksEnabled = false,
        )
        val resourcesHooker = backend.hookers.entries.single { it.key.name == "getDisplayMetrics" }.value
        val original = android.util.DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 2208
            densityDpi = 480
            density = 3f
            android.util.DisplayMetrics::class.java.getField("scaledDensity").setFloat(this, 3.45f)
        }

        assertSame(original, invokeHook(resourcesHooker) { original })
    }

    private fun installContext(
        backend: RecordingHookBackend,
        store: DpisConfigStore,
        isolationEnabled: Boolean = true,
        probeHooksEnabled: Boolean = false,
        clearRegistrations: Boolean = true,
    ) {
        QqMetricsOwner.installForProcess(
            xposed = backend,
            packageName = QQ_PACKAGE,
            classLoader = null,
            currentProcessId = PROCESS_ID,
            probeHooksEnabled = probeHooksEnabled,
            isolationEnabled = isolationEnabled,
        )
        if (clearRegistrations) backend.clearRegistrations()
    }
    private fun bind(
        backend: RecordingHookBackend,
        store: DpisConfigStore,
        classLoader: ClassLoader?,
        source: QqManagerMetricsRetryLifecycleSource,
        packageName: String? = QQ_PACKAGE,
        currentProcessId: Int = PROCESS_ID,
    ) {
        QqMetricsOwner.bindOwnerForProcess(
            backend = backend,
            packageName = packageName,
            classLoader = classLoader,
            ownerUserId = store.packageConfigOwnerUserId(),
            processName = PROCESS_NAME,
            source = source.sourceTag,
            currentProcessId = currentProcessId,
        )
    }

    private fun assertAttempt(
        attempt: RegistrationAttemptIdentity,
        store: DpisConfigStore,
        source: QqManagerMetricsRetryLifecycleSource,
    ) {
        assertEquals(QQ_PACKAGE, attempt.packageName)
        assertEquals(store.packageConfigOwnerUserId(), attempt.ownerUserId)
        assertEquals(PROCESS_NAME, attempt.processName)
        assertEquals(source.sourceTag, attempt.source)
        assertEquals("qq_manager_metrics_supplement", attempt.route)
        assertEquals(RuntimeTransport.activeCorrelationId(), attempt.correlationId)
    }

    private fun startCapture(lines: MutableList<String>) {
        RuntimeTransport.start(QQ_PACKAGE) { ShellResult(0, "") }
        RuntimeBridgeEvents.setBridgeSink(lines::add)
    }

    private fun invokeHook(hooker: HookBackend.Hooker, body: () -> Any?): Any? =
        hooker.intercept(
            object : HookBackend.Chain {
                override val thisObject: Any? = null
                override val args: List<Any?> = emptyList()

                override fun getArg(index: Int): Any? = args[index]

                override fun proceed(): Any? = body()

                override fun proceed(args: Array<Any?>): Any? = body()
            },
        )

    private class RecordingHookBackend(
        var failAtRegistration: Int? = null,
    ) : HookBackend, InstallAttemptAwareHookBackend {
        override val apiVersion: Int = 102
        val registered = mutableListOf<Executable>()
        val unhooked = mutableListOf<Executable>()
        val attempts = mutableListOf<RegistrationAttemptIdentity>()
        val hookers = linkedMapOf<Executable, HookBackend.Hooker>()

        override fun hook(executable: Executable): HookBackend.HookBuilder =
            object : HookBackend.HookBuilder {
                private var hookId = executable.name

                override fun setPriority(priority: Int): HookBackend.HookBuilder = this

                override fun setId(id: String): HookBackend.HookBuilder = apply { hookId = id }

                override fun setExceptionMode(mode: HookBackend.ExceptionMode): HookBackend.HookBuilder = this

                override fun intercept(hooker: HookBackend.Hooker): HookBackend.HookHandle {
                    registered += executable
                    if (failAtRegistration == registered.size) {
                        throw IllegalStateException("QQ test registration failure")
                    }
                    hookers[executable] = hooker
                    return object : HookBackend.HookHandle {
                        override val id: String = hookId
                        override val executable: Executable = executable

                        override fun unhook() {
                            unhooked += executable
                        }

                        override fun replaceHook(hooker: HookBackend.Hooker) = Unit
                    }
                }
            }

        override fun log(priority: Int, tag: String, message: String) = Unit

        override fun forInstallAttempt(attempt: RegistrationAttemptIdentity): HookBackend =
            this.also { attempts += attempt }

        override fun <T> withInstallAttemptScope(block: () -> T): T = block()

        fun clearRegistrations() {
            registered.clear()
            hookers.clear()
        }
    }

    private companion object {
        const val QQ_PACKAGE = "com.tencent.mobileqq"
        const val PROCESS_NAME = "com.tencent.mobileqq:msf"
        const val OWNER_USER_ID = 37
        const val PROCESS_ID = 812
        val EXPECTED_METHODS = listOf(
            "setCustomDensity",
            "needToSet",
            "doFontLevelSetting",
            "adjustDisplayMetrics",
            "adjustDisplayMetrics",
            "densityResourceSetToOrigin",
            "checkDensity",
        )
    }
}
