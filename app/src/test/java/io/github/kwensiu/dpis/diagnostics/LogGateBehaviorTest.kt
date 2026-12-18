package io.github.kwensiu.dpis.diagnostics

import android.content.Context
import android.content.ContextWrapper
import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DiagnosticLogEnablement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LogGateBehaviorTest {
    @Test
    fun activeStoreWinsAndFallbackIsUsedOnlyWhenThereIsNoActiveStore() {
        val active = store()
        val fallback = store()
        var fallbackCalls = 0

        val selectedActive = DpisApplication.selectActiveHookConfigStore(active, mockContext()) {
            fallbackCalls++
            fallback
        }
        val selectedFallback = DpisApplication.selectActiveHookConfigStore(null, mockContext()) {
            fallbackCalls++
            fallback
        }
        val selectedNull = DpisApplication.selectActiveHookConfigStore(null, null) {
            fallbackCalls++
            fallback
        }

        assertSame(active, selectedActive)
        assertSame(fallback, selectedFallback)
        assertEquals(1, fallbackCalls)
        assertNull(selectedNull)
    }

    @Test
    fun resolvesOneStoreForWriteAndOverlayReadBeforePublishingInOrder() {
        val selectedStore = store().apply { setFontDebugOverlayEnabled(true) }
        val otherStore = store()
        var resolutionCount = 0
        val events = mutableListOf<String>()
        var overlayPublished = false

        val enabled = DiagnosticLogEnablement.enable(
            resolveStore = {
                resolutionCount++
                if (resolutionCount == 1) selectedStore else otherStore
            },
            enableLogging = { events.add("logging") },
            publishDebugProperty = { overlay ->
                overlayPublished = overlay
                events.add("debug-property")
            },
            publishSnapshot = { events.add("snapshot") },
        )

        assertTrue(enabled)
        assertEquals(1, resolutionCount)
        assertTrue(selectedStore.isGlobalLogEnabled())
        assertFalse(otherStore.isGlobalLogEnabled())
        assertTrue(overlayPublished)
        assertEquals(listOf("logging", "debug-property", "snapshot"), events)
    }

    @Test
    fun failedStoreWriteSuppressesAllSuccessSideEffects() {
        val store = DpisConfigStore(FakePrefs().apply { setCommitResult(false) })
        val events = mutableListOf<String>()

        val enabled = DiagnosticLogEnablement.enable(
            resolveStore = { store },
            enableLogging = { events.add("logging") },
            publishDebugProperty = { events.add("debug-property") },
            publishSnapshot = { events.add("snapshot") },
        )

        assertFalse(enabled)
        assertEquals(emptyList<String>(), events)
    }

    private fun store(): DpisConfigStore = DpisConfigStore(FakePrefs())

    private fun mockContext(): Context = ContextWrapper(null)
}

