package io.github.kwensiu.dpis

import io.github.kwensiu.dpis.DebugConfigApplier.Failure
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.RuntimeConfigSnapshotPublisher
import io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class DebugConfigDeliveryTest {
    private val packageName = "com.example.target"
    private val local = DpisConfigStore(FakePrefs())
    private val remotePrefs = FakePrefs()
    private val remote = DpisConfigStore(remotePrefs)
    private val modern = BuildConfig.FLAVOR == "modern"

    private fun deliver(
        saved: Boolean = true,
        viewport: Boolean = true,
        font: Boolean = false,
        writeProperties: (String) -> Boolean = { true },
        remoteStore: () -> DpisConfigStore? = { remote },
    ): Failure? {
        val result = CompletableFuture<Failure?>()
        DebugConfigApplier.deliverAfterSave(
            packageName, local, saved, viewport, font,
            PackageRuntimeProperties(writeProperties), remoteStore,
        ) { result.complete(it) }
        return result.get(5, TimeUnit.SECONDS)
    }

    @Test
    fun onlyModernRequiresRemotePublicationAndBothSyncTheSavedViewport() {
        assertTrue(local.setTargetViewportWidthDp(packageName, 411))
        assertTrue(local.setTargetViewportApplyMode(packageName, ViewportApplyMode.COMPAT))
        var opened = false
        var command = ""
        val failure = deliver(
            writeProperties = {
                command = it
                true
            },
            remoteStore = {
                opened = true
                remote
            },
        )
        assertNull(failure)
        assertEquals(modern, opened)
        assertTrue(command.contains("411"))
        if (modern) assertEquals(411, remote.getTargetViewportWidthDp(packageName))
    }

    @Test
    fun failedRemoteClearBlocksModernRestartAndKeepsLocalClear() {
        assertTrue(local.setTargetViewportWidthDp(packageName, 411))
        assertTrue(RuntimeConfigSnapshotPublisher.publish(local, remote))
        assertTrue(local.clearTargetViewportWidthDp(packageName))
        remotePrefs.setCommitResult(false)
        assertEquals(if (modern) Failure.REMOTE_SNAPSHOT else null, deliver())
        assertNull(local.getTargetViewportWidthDp(packageName))
        assertEquals(411, remote.getTargetViewportWidthDp(packageName))
    }

    @Test
    fun unavailableOrThrowingRemoteStoreOnlyBlocksModernRestart() {
        val expected = if (modern) Failure.REMOTE_SNAPSHOT else null
        assertEquals(expected, deliver(remoteStore = { null }))
        assertEquals(expected, deliver(remoteStore = { error("unavailable") }))
    }

    @Test
    fun failedPackageOrFontPropertySyncBlocksRestartEvenAfterPublication() {
        assertEquals(Failure.PACKAGE_PROPERTIES, deliver(writeProperties = { false }))
        assertEquals(
            Failure.PACKAGE_PROPERTIES,
            deliver(viewport = false, font = true, writeProperties = { false }),
        )
    }

    @Test
    fun failedSaveStopsDeliveryWhileRestartOnlyNeedsNoWrites() {
        var touched = false
        val write: (String) -> Boolean = {
            touched = true
            true
        }
        val open = {
            touched = true
            remote
        }
        assertEquals(Failure.LOCAL_SAVE, deliver(saved = false, writeProperties = write, remoteStore = open))
        assertNull(deliver(viewport = false, writeProperties = write, remoteStore = open))
        assertFalse(touched)
    }
}
