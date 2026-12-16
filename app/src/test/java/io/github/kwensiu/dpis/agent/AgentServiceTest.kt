package io.github.kwensiu.dpis.agent

import android.content.SharedPreferences
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.PackageConfigValue
import io.github.kwensiu.dpis.config.PackageIdentity
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentAccessPolicyTest {
    @Test
    fun everyExposedMethodRequiresDebugBuildAndTheAppUid() {
        AgentOperations.allowedMethods.forEach { method ->
            assertTrue(AgentAccessPolicy.isAuthorized(true, 12000, 12000, method))
            assertFalse(AgentAccessPolicy.isAuthorized(false, 12000, 12000, method))
            assertFalse(AgentAccessPolicy.isAuthorized(true, 12001, 12000, method))
        }
        assertFalse(AgentAccessPolicy.isAuthorized(true, 12000, 12000, "start_diagnostics"))
        assertFalse(AgentAccessPolicy.isAuthorized(true, 12000, 12000, "export_diagnostics"))
    }

    @Test
    fun labOperationsUseTheSelectedAdapterFlag() {
        val readOnlyMethod = AgentOperations.READ_RUNTIME_STATE
        assertTrue(AgentAccessPolicy.isLabOperationEnabled(readOnlyMethod, false, false, false))
        assertTrue(AgentAccessPolicy.isLabOperationEnabled(readOnlyMethod, true, false, false))

        AgentOperations.debugLabGatedMethods.forEach { method ->
            assertTrue(AgentAccessPolicy.isLabOperationEnabled(method, false, true, false))
            assertFalse(AgentAccessPolicy.isLabOperationEnabled(method, false, false, true))
            assertTrue(AgentAccessPolicy.isLabOperationEnabled(method, true, false, true))
            assertFalse(AgentAccessPolicy.isLabOperationEnabled(method, true, true, false))
            assertFalse(AgentAccessPolicy.isLabOperationEnabled(method, false, false, false))
        }
    }

    @Test
    fun adapterMarkerSelectsOnlyTheMatchingLabBoundary() {
        assertFalse(AgentAccessPolicy.isMcpAdapter(null))
        assertTrue(AgentAccessPolicy.isMcpAdapter("mcp"))
        assertThrows(IllegalArgumentException::class.java) {
            AgentAccessPolicy.isMcpAdapter("other")
        }
    }

}

class AgentServiceTest {
    @Test
    fun agentAdapterCapabilitiesFollowIndependentSettings() {
        val store = DpisConfigStore(FakePrefs(), 0)
        val service = service(store)

        assertFalse(service.getCapabilities().debugAdapterEnabled)
        assertFalse(service.getCapabilities().mcpAdapterEnabled)

        assertTrue(store.setDebugAgentAdapterEnabled(true))
        assertTrue(service.getCapabilities().debugAdapterEnabled)
        assertFalse(service.getCapabilities().mcpAdapterEnabled)

        assertTrue(store.setMcpAgentAdapterEnabled(true))
        assertTrue(service.getCapabilities().debugAdapterEnabled)
        assertTrue(service.getCapabilities().mcpAdapterEnabled)

        assertTrue(store.setDebugAgentAdapterEnabled(false))
        assertFalse(service.getCapabilities().debugAdapterEnabled)
        assertTrue(service.getCapabilities().mcpAdapterEnabled)
    }

    @Test
    fun readReportsStoredModesSeparatelyFromEffectiveModes() {
        val store = DpisConfigStore(FakePrefs(), 999)
        val identity = PackageIdentity("com.example.app", 999)
        store.setSystemServerHooksEnabled(false)
        assertTrue(store.writePackageConfig(identity, config()))
        val service = service(store)

        val result = service.readPackageConfig(identity)

        assertEquals(ViewportApplyMode.SYSTEM, result.stored.viewportApplyMode)
        assertEquals(ViewportApplyMode.OFF, result.effective.viewportMode)
        assertEquals(FontApplyMode.SYSTEM_EMULATION, result.stored.fontApplyMode)
        assertEquals(FontApplyMode.OFF, result.effective.fontMode)
        assertEquals(140, result.stored.fontScalePercent)
        assertEquals(999, result.identity.userId)
    }

    @Test
    fun mutationUsesOwnerScopedAtomicWriterAndRequestsProjectionOnlyAfterPersistence() {
        val store = DpisConfigStore(FakePrefs(), 999)
        val identity = PackageIdentity("com.example.app", 999)
        assertTrue(store.writePackageConfig(identity, config()))
        var projectionRequests = 0
        val service = service(store) { projectionRequests++ }

        val result = service.mutatePackageConfig(
            identity,
            DpisConfigMutation.SetFont(180, AgentFontApplyMode.FIELD_REWRITE),
        )

        assertTrue(result.persisted)
        assertEquals("requested", result.projectionStatus)
        assertEquals(1, projectionRequests)
        assertEquals(180, result.configuration?.stored?.fontScalePercent)
        val saved = store.readPackageConfig(identity)
        assertEquals(411, saved.viewportTargetSpec().absoluteWidthDp())
        assertEquals("test-face", saved.typefaceId())
        assertEquals("resources_font", saved.fontHookDomainsRaw())
        assertTrue(store.hasUserVisiblePackageConfig(identity))
        assertThrows(IllegalArgumentException::class.java) {
            service.mutatePackageConfig(
                PackageIdentity(identity.packageName, 0),
                DpisConfigMutation.SetFont(200, AgentFontApplyMode.FIELD_REWRITE),
            )
        }
        assertEquals(180, store.readPackageConfig(identity).fontScalePercent())
    }

    @Test
    fun packageEnableMutationAddsAndClearsDisableOverride() {
        val store = DpisConfigStore(FakePrefs(), 0)
        val identity = PackageIdentity("com.example.app", 0)
        assertTrue(store.writePackageConfig(identity, config(dpisEnabled = false)))
        val service = service(store)

        val enabled = service.mutatePackageConfig(
            identity,
            DpisConfigMutation.SetDpisEnabled(true),
        )
        assertTrue(enabled.persisted)
        assertNull(store.readPackageConfig(identity).dpisEnabled())

        val disabled = service.mutatePackageConfig(
            identity,
            DpisConfigMutation.SetDpisEnabled(false),
        )
        assertTrue(disabled.persisted)
        assertEquals(false, store.readPackageConfig(identity).dpisEnabled())
    }

    @Test
    fun concurrentMutationsToDifferentFieldsBothSurvive() {
        val delegate = FakePrefs()
        val initialStore = DpisConfigStore(delegate, 999)
        val identity = PackageIdentity("com.example.app", 999)
        assertTrue(initialStore.writePackageConfig(identity, config()))
        val preferences = CommitBarrierSharedPreferences(delegate)
        val store = DpisConfigStore(preferences, 999)
        val service = service(store)
        val executor = Executors.newFixedThreadPool(2)

        try {
            val viewportMutation = executor.submit<AgentMutationReceipt> {
                preferences.firstMutationThread.set(Thread.currentThread())
                service.mutatePackageConfig(
                    identity,
                    DpisConfigMutation.SetViewport(
                        AgentViewportTargetType.ABSOLUTE_DP,
                        520,
                        null,
                        AgentViewportApplyMode.COMPAT,
                    ),
                )
            }
            assertTrue(
                "first mutation did not reach commit",
                preferences.firstCommitEntered.await(10, TimeUnit.SECONDS),
            )

            val secondMutationStarted = CountDownLatch(1)
            val secondMutationThread = AtomicReference<Thread?>()
            val fontMutation = executor.submit<AgentMutationReceipt> {
                secondMutationThread.set(Thread.currentThread())
                secondMutationStarted.countDown()
                service.mutatePackageConfig(
                    identity,
                    DpisConfigMutation.SetFont(180, AgentFontApplyMode.FIELD_REWRITE),
                )
            }
            assertTrue(
                "second mutation did not start",
                secondMutationStarted.await(10, TimeUnit.SECONDS),
            )

            val contendingThread = requireNotNull(secondMutationThread.get())
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (
                preferences.secondReadEntered.count != 0L &&
                contendingThread.state != Thread.State.BLOCKED &&
                System.nanoTime() < deadline
            ) {
                Thread.yield()
            }
            assertEquals(
                "second mutation read while the first commit was blocked",
                1L,
                preferences.secondReadEntered.count,
            )
            assertEquals(
                "second mutation committed while the first commit was blocked",
                1L,
                preferences.secondCommitEntered.count,
            )
            assertEquals(Thread.State.BLOCKED, contendingThread.state)

            preferences.releaseFirstCommit.countDown()
            assertTrue(viewportMutation.get(10, TimeUnit.SECONDS).persisted)
            assertTrue(fontMutation.get(10, TimeUnit.SECONDS).persisted)
        } finally {
            preferences.releaseFirstCommit.countDown()
            executor.shutdownNow()
        }

        val saved = store.readPackageConfig(identity)
        assertEquals(520, saved.viewportTargetSpec().absoluteWidthDp())
        assertEquals(180, saved.fontScalePercent())
    }

    @Test
    fun fontMutationRejectsIncoherentScaleAndMode() {
        assertThrows(IllegalArgumentException::class.java) {
            DpisConfigMutation.SetFont(140, AgentFontApplyMode.OFF)
        }
        assertThrows(IllegalArgumentException::class.java) {
            DpisConfigMutation.SetFont(null, AgentFontApplyMode.SYSTEM_EMULATION)
        }
    }


    @Test
    fun projectedRuntimeStateIsReadSeparatelyWithoutChangingStoredConfiguration() {
        val store = DpisConfigStore(FakePrefs(), 10)
        val identity = PackageIdentity("com.example.app", 10)
        assertTrue(store.writePackageConfig(identity, config()))
        val runtime = AgentRuntimeState(
            identity = identity,
            projected = AgentProjectedPackageConfig(
                viewportType = ViewportTargetType.RELATIVE_SCALE,
                viewportWidthDp = null,
                viewportScaleMilliPercent = 125000,
                viewportApplyMode = ViewportApplyMode.COMPAT,
                fontScalePercent = 130,
                fontApplyMode = FontApplyMode.FIELD_REWRITE,
                typefaceId = "runtime-face",
            ),
            diagnosticCaptureAdvertised = false,
            diagnosticCaptureDiscovery = "",
        )
        val service = service(store, runtime)

        val result = service.readRuntimeState(identity)

        assertEquals(125000, result.projected.viewportScaleMilliPercent)
        assertEquals("runtime-face", result.projected.typefaceId)
        assertEquals(411, store.readPackageConfig(identity).viewportTargetSpec().absoluteWidthDp())
        assertEquals(140, store.readPackageConfig(identity).fontScalePercent())
    }

    @Test
    fun failedCommitLeavesOwnerConfigUntouchedAndDoesNotRequestProjection() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs, 0)
        val identity = PackageIdentity("com.example.app", 0)
        assertTrue(store.writePackageConfig(identity, config()))
        val original = store.readPackageConfig(identity)
        prefs.setCommitResult(false)
        var projectionRequests = 0

        val result = service(store) { projectionRequests++ }.mutatePackageConfig(
            identity,
            DpisConfigMutation.SetFont(190, AgentFontApplyMode.FIELD_REWRITE),
        )

        assertFalse(result.persisted)
        assertNull(result.configuration)
        assertEquals("not_requested", result.projectionStatus)
        assertEquals(0, projectionRequests)
        assertEquals(original, store.readPackageConfig(identity))
    }

    @Test
    fun projectionRequestFailureIsReportedSeparatelyFromSuccessfulPersistence() {
        val store = DpisConfigStore(FakePrefs(), 0)
        val identity = PackageIdentity("com.example.app", 0)
        assertTrue(store.writePackageConfig(identity, config()))

        val result = service(store) { throw IllegalStateException("projection unavailable") }
            .mutatePackageConfig(
                identity,
                DpisConfigMutation.SetFont(190, AgentFontApplyMode.FIELD_REWRITE),
            )

        assertTrue(result.persisted)
        assertEquals("request_failed", result.projectionStatus)
        assertEquals(190, store.readPackageConfig(identity).fontScalePercent())
    }

    @Test
    fun capabilitiesAdvertiseTheSupportedLifecycleApiVersionAndIndependentLabFlags() {
        val store = DpisConfigStore(FakePrefs(), 0)
        assertTrue(store.setDebugAgentAdapterEnabled(true))
        val service = service(store)

        val capabilities = service.getCapabilities()

        assertEquals(2, capabilities.apiVersion)
        assertEquals(2, capabilities.supportedApiVersion)
        assertTrue(capabilities.apiCompatible)
        assertTrue(capabilities.debugAdapterEnabled)
        assertFalse(capabilities.mcpAdapterEnabled)
    }

    @Test
    fun diagnosticStartRequiresConfirmationAndValidatesPackageAndUser() {
        val store = DpisConfigStore(FakePrefs(), 0)
        val identity = PackageIdentity("com.example.app", 0)
        val owner = FakeDiagnosticSessionOwner()
        val service = service(store, diagnosticSessionOwner = owner)

        for (confirmation in listOf(null, false)) {
            val error = assertThrows(IllegalArgumentException::class.java) {
                service.startDiagnostic(identity, 60, confirmation)
            }
            assertEquals("root_restart_confirmation_required", error.message)
        }
        assertEquals(0, owner.startCount)

        val invalidPackage = assertThrows(IllegalArgumentException::class.java) {
            PackageIdentity("com.example.app/other", 0)
        }
        assertEquals("packageName is invalid", invalidPackage.message)

        val invalidUser = assertThrows(IllegalArgumentException::class.java) {
            service.startDiagnostic(PackageIdentity("com.example.app", 1), 60, true)
        }
        assertEquals("identity_owner_mismatch", invalidUser.message)
        assertEquals(0, owner.startCount)
    }

    @Test
    fun diagnosticStartRequiresAnInstalledTargetAndEnforcesDurationBounds() {
        val store = DpisConfigStore(FakePrefs(), 0)
        val identity = PackageIdentity("com.example.app", 0)
        val owner = FakeDiagnosticSessionOwner()
        val uninstalled = service(
            store,
            diagnosticSessionOwner = owner,
            installedTargetVersionReader = { null },
        )

        val notInstalled = assertThrows(IllegalArgumentException::class.java) {
            uninstalled.startDiagnostic(identity, 60, true)
        }
        assertEquals("target_not_installed_for_user", notInstalled.message)

        for (duration in listOf(4, 301)) {
            val error = assertThrows(IllegalArgumentException::class.java) {
                service(store).startDiagnostic(identity, duration, true)
            }
            assertEquals("duration_seconds_out_of_range", error.message)
        }
        for (duration in listOf(5, 300)) {
            assertEquals(
                duration,
                service(store).startDiagnostic(identity, duration, true).durationSeconds,
            )
        }
        assertEquals(0, owner.startCount)
    }

    @Test
    fun diagnosticStartRejectsDuplicateActiveSessionAndPreservesTargetConfig() {
        val store = DpisConfigStore(FakePrefs(), 0)
        val identity = PackageIdentity("com.example.app", 0)
        assertTrue(store.writePackageConfig(identity, config()))
        val original = store.readPackageConfig(identity)
        val owner = FakeDiagnosticSessionOwner()
        val service = service(store, diagnosticSessionOwner = owner)

        val started = service.startDiagnostic(identity, 60, true)
        assertEquals(identity, started.targetIdentity)
        assertTrue(started.targetRestartRequested)
        assertTrue(started.targetStopAfterCapture)
        assertEquals(original, store.readPackageConfig(identity))
        val duplicate = assertThrows(IllegalArgumentException::class.java) {
            service.startDiagnostic(identity, 60, true)
        }

        assertEquals("diagnostic_session_already_active", duplicate.message)
        assertEquals(1, owner.startCount)
    }

    @Test
    fun diagnosticStatusIsReadOnlyAndStopRequiresTheCurrentSessionId() {
        val store = DpisConfigStore(FakePrefs(), 0)
        val identity = PackageIdentity("com.example.app", 0)
        val owner = FakeDiagnosticSessionOwner()
        val service = service(store, diagnosticSessionOwner = owner)

        assertEquals("idle", service.diagnosticStatus().phase)
        val started = service.startDiagnostic(identity, 60, true)
        val sessionId = requireNotNull(started.sessionId)
        for (confirmation in listOf(null, false)) {
            val unconfirmed = assertThrows(IllegalArgumentException::class.java) {
                service.stopDiagnostic(sessionId, confirmation)
            }
            assertEquals("diagnostic_stop_confirmation_required", unconfirmed.message)
        }
        assertEquals(0, owner.stopCount)

        val wrongSession = assertThrows(IllegalArgumentException::class.java) {
            service.stopDiagnostic("00000000-0000-0000-0000-000000000000", true)
        }
        assertEquals("diagnostic_session_id_mismatch", wrongSession.message)
        assertEquals(0, owner.stopCount)

        assertEquals("cancelled", service.stopDiagnostic(sessionId, true).phase)
        assertEquals(1, owner.stopCount)
    }

    @Test
    fun diagnosticExportRequiresConsentAndACompletedStoppedCurrentSession() {
        val store = DpisConfigStore(FakePrefs(), 0)
        val identity = PackageIdentity("com.example.app", 0)
        val owner = FakeDiagnosticSessionOwner()
        val service = service(store, diagnosticSessionOwner = owner)
        val sessionId = requireNotNull(service.startDiagnostic(identity, 60, true).sessionId)

        for (confirmation in listOf(null, false)) {
            val error = assertThrows(IllegalArgumentException::class.java) {
                service.exportDiagnostic(sessionId, confirmation)
            }
            assertEquals("sensitive_export_confirmation_required", error.message)
        }
        val notReady = assertThrows(IllegalArgumentException::class.java) {
            service.exportDiagnostic(sessionId, true)
        }
        assertEquals("diagnostic_export_not_ready", notReady.message)
        assertEquals(0, owner.exportCount)

        owner.currentStatus = owner.currentStatus.copy(phase = "ready", targetStopped = true)
        val receipt = service.exportDiagnostic(sessionId, true)
        assertEquals(sessionId, receipt.sessionId)
        assertEquals(1, owner.exportCount)
        val file = service.openDiagnosticExport(sessionId)
        try {
            assertEquals("diagnostic package", file.readText())
            val wrongSession = assertThrows(IllegalArgumentException::class.java) {
                service.openDiagnosticExport("00000000-0000-0000-0000-000000000000")
            }
            assertEquals("sensitive_export_confirmation_required", wrongSession.message)
        } finally {
            file.delete()
        }
    }

    private fun service(
        store: DpisConfigStore,
        runtime: AgentRuntimeState = AgentRuntimeState(
            PackageIdentity("com.example.app", store.packageConfigOwnerUserId()),
            AgentProjectedPackageConfig(null, null, null, null, null, null, null),
            false,
            "",
        ),
        diagnosticSessionOwner: DiagnosticSessionOwner = FakeDiagnosticSessionOwner(),
        installedTargetVersionReader: (PackageIdentity) -> String? = { "1.0" },
        projectAfterMutation: () -> Unit = {},
    ) = AgentService(
        storeProvider = { store },
        runtimeStateReader = { runtime },
        diagnosticsReader = { limit ->
            AgentDiagnostics(false, "", emptyList()).also { assertTrue(limit in 1..100) }
        },
        projectAfterMutation = projectAfterMutation,
        diagnosticSessionOwner = diagnosticSessionOwner,
        installedTargetVersionReader = installedTargetVersionReader,
        appVersion = "test",
        buildId = "test-build",
        buildVariant = "modern",
    )


    private fun config(dpisEnabled: Boolean? = null) = PackageConfigValue(
        ViewportTargetSpec.absoluteDp(411),
        ViewportTargetType.ABSOLUTE_DP,
        ViewportApplyMode.SYSTEM,
        140,
        FontApplyMode.SYSTEM_EMULATION,
        "test-face",
        "resources_font",
        dpisEnabled,
        null,
    )
}
private class FakeDiagnosticSessionOwner : DiagnosticSessionOwner {
    var currentStatus = AgentDiagnosticSessionStatus(
        sessionId = null,
        phase = "idle",
        targetIdentity = null,
        durationSeconds = null,
        targetRestartRequested = false,
        targetRestarted = false,
        targetStopAfterCapture = false,
        targetStopped = false,
    )
    var startCount = 0
    var stopCount = 0
    var exportCount = 0

    override fun start(
        identity: PackageIdentity,
        durationSeconds: Int,
        versionName: String,
    ): AgentDiagnosticSessionStatus {
        startCount++
        currentStatus = AgentDiagnosticSessionStatus(
            sessionId = SESSION_ID,
            phase = "preparing",
            targetIdentity = identity,
            durationSeconds = durationSeconds,
            targetRestartRequested = true,
            targetRestarted = false,
            targetStopAfterCapture = true,
            targetStopped = false,
        )
        return currentStatus
    }

    override fun status(): AgentDiagnosticSessionStatus = currentStatus

    override fun stop(sessionId: String): AgentDiagnosticSessionStatus {
        stopCount++
        currentStatus = currentStatus.copy(phase = "cancelled")
        return currentStatus
    }

    override fun export(sessionId: String): AgentDiagnosticExport {
        exportCount++
        return AgentDiagnosticExport(sessionId, 19, "a".repeat(64))
    }

    override fun openExportFile(sessionId: String): File =
        File.createTempFile("dpis-agent-export", ".zip").apply { writeText("diagnostic package") }

    private companion object {
        const val SESSION_ID = "5892f743-642c-4893-9e95-c88e9612b39d"
    }
}
private class CommitBarrierSharedPreferences(
    private val delegate: SharedPreferences,
) : SharedPreferences by delegate {
    val firstCommitEntered = CountDownLatch(1)
    val releaseFirstCommit = CountDownLatch(1)
    val secondReadEntered = CountDownLatch(1)
    val secondCommitEntered = CountDownLatch(1)
    val firstMutationThread = AtomicReference<Thread?>()

    override fun getAll(): MutableMap<String, *> {
        recordRead()
        return delegate.all
    }

    override fun getString(key: String?, defValue: String?): String? {
        recordRead()
        return delegate.getString(key, defValue)
    }

    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
        recordRead()
        return delegate.getStringSet(key, defValues)
    }

    override fun getInt(key: String?, defValue: Int): Int {
        recordRead()
        return delegate.getInt(key, defValue)
    }

    override fun getLong(key: String?, defValue: Long): Long {
        recordRead()
        return delegate.getLong(key, defValue)
    }

    override fun getFloat(key: String?, defValue: Float): Float {
        recordRead()
        return delegate.getFloat(key, defValue)
    }

    override fun getBoolean(key: String?, defValue: Boolean): Boolean {
        recordRead()
        return delegate.getBoolean(key, defValue)
    }

    override fun contains(key: String?): Boolean {
        recordRead()
        return delegate.contains(key)
    }

    override fun edit(): SharedPreferences.Editor {
        val editor = delegate.edit()
        return object : SharedPreferences.Editor by editor {
            override fun commit(): Boolean {
                if (Thread.currentThread() === firstMutationThread.get()) {
                    firstCommitEntered.countDown()
                    check(releaseFirstCommit.await(10, TimeUnit.SECONDS))
                } else if (firstCommitEntered.count == 0L) {
                    secondCommitEntered.countDown()
                }
                return editor.commit()
            }
        }
    }

    private fun recordRead() {
        if (
            firstCommitEntered.count == 0L &&
            Thread.currentThread() !== firstMutationThread.get()
        ) {
            secondReadEntered.countDown()
        }
    }
}
