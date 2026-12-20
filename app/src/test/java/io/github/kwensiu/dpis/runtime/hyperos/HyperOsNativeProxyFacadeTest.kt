package io.github.kwensiu.dpis.runtime.hyperos

import android.content.ContextWrapper
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HyperOsNativeProxyFacadeTest {
    @Test
    fun saveWithInactiveConfigRollsBackKnownCandidate() {
        val mounts = mutableListOf<Pair<String, Boolean>>()
        val facade = HyperOsNativeProxyFacade(
            ContextWrapper(null),
            {},
            { it.run() },
            mountExecutor = { packageName, apply, _ -> mounts += packageName to apply },
        )

        facade.syncAfterSave(item(candidateLookup = true), DpisConfigStore(FakePrefs()))

        assertEquals(listOf("com.example.app" to false), mounts)
    }

    @Test
    fun ordinaryCandidateLookupFailureRemainsNonBlocking() {
        val facade = HyperOsNativeProxyFacade(
            ContextWrapper(null),
            {},
            { it.run() },
            metadataCandidateLookup = { throw IllegalStateException("PackageManager unavailable") },
        )

        assertFalse(facade.isCandidate(item(candidateLookup = false)))
    }

    @Test
    fun metadataFailureReportsErrorAndDoesNotRunRestartAction() {
        val store = activeStore()
        var readyCalls = 0
        val shownMessages = mutableListOf<Int>()
        val facade = HyperOsNativeProxyFacade(
            ContextWrapper(null),
            shownMessages::add,
            { it.run() },
            { throw IllegalStateException("PackageManager unavailable") },
        )

        facade.runAfterOptionalRestartPrepare(item(), store, prepareRestart = true) {
            readyCalls++
        }

        assertEquals(0, readyCalls)
        assertEquals(listOf(R.string.dialog_hyperos_native_proxy_detection_failed), shownMessages)
    }

    @Test
    fun inactiveConfigSkipsMetadataLookupAndAllowsRestartAction() {
        var lookupCalls = 0
        var readyCalls = 0
        val facade = HyperOsNativeProxyFacade(
            ContextWrapper(null),
            {},
            { it.run() },
            {
                lookupCalls++
                throw IllegalStateException("unexpected lookup")
            },
        )

        facade.runAfterOptionalRestartPrepare(
            item(),
            DpisConfigStore(FakePrefs()),
            prepareRestart = true,
        ) {
            readyCalls++
        }

        assertEquals(0, lookupCalls)
        assertEquals(1, readyCalls)
    }

    @Test
    fun confirmedNonCandidateDoesNotBlockRestartAction() {
        var readyCalls = 0
        val facade = HyperOsNativeProxyFacade(
            ContextWrapper(null),
            {},
            { it.run() },
            { false },
        )

        facade.runAfterOptionalRestartPrepare(item(), activeStore(), prepareRestart = true) {
            readyCalls++
        }

        assertEquals(1, readyCalls)
    }

    private fun activeStore(): DpisConfigStore = DpisConfigStore(FakePrefs()).also {
        assertTrue(it.setTargetFontScalePercent("com.example.app", 140))
        assertTrue(it.setTargetDpisEnabled("com.example.app", true))
    }

    private fun item(candidateLookup: Boolean = false) = AppListItem(
        "Example",
        "com.example.app",
        false,
        true,
        null,
        ViewportApplyMode.OFF,
        null,
        FontApplyMode.OFF,
        null,
        true,
        false,
        candidateLookup,
        null,
    )
}
