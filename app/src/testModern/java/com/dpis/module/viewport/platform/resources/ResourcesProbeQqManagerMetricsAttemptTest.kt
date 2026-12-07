package com.dpis.module.viewport.platform.resources

import com.dpis.module.FakePrefs
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.RegistrationAttemptIdentity
import com.dpis.module.diagnostics.RuntimeBridgeEvents
import com.dpis.module.diagnostics.device.RuntimeTransport
import com.dpis.module.root.RootAppProcessLauncher.ShellResult
import com.dpis.module.runtime.hooks.HookBackend
import com.dpis.module.runtime.hooks.InstallAttemptAwareHookBackend
import com.dpis.module.runtime.planning.QqManagerMetricsRetryLifecycleSource
import com.tencent.mobileqq.app.FontSettingManager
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
    }

    @After
    fun tearDown() {
        ResourcesProbeHookInstaller.resetForHotReload()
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

        ResourcesProbeHookInstaller.resetForHotReload()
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

    private fun installContext(
        backend: RecordingHookBackend,
        store: DpisConfigStore,
        isolationEnabled: Boolean = true,
    ) {
        ResourcesProbeHookInstaller.installForProcess(
            xposed = backend,
            packageName = QQ_PACKAGE,
            store = store,
            policy = null,
            currentProcessId = PROCESS_ID,
            classLoader = null,
            probeHooksEnabled = false,
            qqManagerMetricsIsolationEnabled = isolationEnabled,
        )
        backend.clearRegistrations()
    }

    private fun bind(
        backend: RecordingHookBackend,
        store: DpisConfigStore,
        classLoader: ClassLoader?,
        source: QqManagerMetricsRetryLifecycleSource,
        packageName: String? = QQ_PACKAGE,
        currentProcessId: Int = PROCESS_ID,
    ) {
        ResourcesProbeHookInstaller.bindQqManagerMetricsOwnerForProcess(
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

    private class RecordingHookBackend(
        var failAtRegistration: Int? = null,
    ) : HookBackend, InstallAttemptAwareHookBackend {
        override val apiVersion: Int = 102
        val registered = mutableListOf<Executable>()
        val unhooked = mutableListOf<Executable>()
        val attempts = mutableListOf<RegistrationAttemptIdentity>()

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
