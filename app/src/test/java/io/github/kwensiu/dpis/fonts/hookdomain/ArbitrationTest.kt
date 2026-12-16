package io.github.kwensiu.dpis.fonts.hookdomain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArbitrationTest {
    @Test
    fun fieldRewriteUsesRecommendedCompatFallbacksWithoutResourcesFont() {
        val plan = Arbitration.resolveDomainPlan(true, true)

        assertFalse(plan.resourcesFontEnabled)
        assertTrue(plan.webViewTextZoomEnabled)
        assertTrue(plan.textViewHooksEnabled)
        assertTrue(plan.textViewSpRewriteEnabled)
        assertTrue(plan.textViewAbsoluteRewriteEnabled)
        assertTrue(plan.textViewCurrentPxFallbackEnabled)
        assertTrue(plan.paintFallbackEnabled)
        assertFalse(plan.flutterSettingsEnabled)
        assertFalse(plan.hyperOsNativeFlutterEnabled)
        assertFalse(plan.genericNativeFlutterEnabled)
    }

    @Test
    fun activeEmulationEnablesSemanticFontDomainsOnly() {
        val plan = Arbitration.resolveDomainPlan(true, false)

        assertTrue(plan.resourcesFontEnabled)
        assertTrue(plan.webViewTextZoomEnabled)
        assertFalse(plan.textViewHooksEnabled)
        assertFalse(plan.textViewSpRewriteEnabled)
        assertFalse(plan.textViewAbsoluteRewriteEnabled)
        assertFalse(plan.textViewCurrentPxFallbackEnabled)
        assertFalse(plan.paintFallbackEnabled)
        assertFalse(plan.flutterSettingsEnabled)
        assertFalse(plan.hyperOsNativeFlutterEnabled)
        assertFalse(plan.genericNativeFlutterEnabled)
        assertEquals("semantic-font-domain-plan", plan.reason)
    }

    @Test
    fun inactiveFontScaleDisablesAllFontDomains() {
        val plan = Arbitration.resolveDomainPlan(false, false)

        assertFalse(plan.resourcesFontEnabled)
        assertFalse(plan.webViewTextZoomEnabled)
        assertFalse(plan.textViewHooksEnabled)
        assertFalse(plan.textViewSpRewriteEnabled)
        assertFalse(plan.textViewAbsoluteRewriteEnabled)
        assertFalse(plan.textViewCurrentPxFallbackEnabled)
        assertFalse(plan.paintFallbackEnabled)
        assertFalse(plan.flutterSettingsEnabled)
        assertFalse(plan.hyperOsNativeFlutterEnabled)
        assertFalse(plan.genericNativeFlutterEnabled)
        assertEquals("font-scale-disabled", plan.reason)
    }

    @Test
    fun hyperOsNativeFlutterIsArbitratedWithActiveFontDomains() {
        val plan = Arbitration.resolveDomainPlan(true, true, true)

        assertFalse(plan.resourcesFontEnabled)
        assertFalse(plan.flutterSettingsEnabled)
        assertTrue(plan.hyperOsNativeFlutterEnabled)
        assertFalse(plan.genericNativeFlutterEnabled)
    }

    @Test
    fun inactiveFontScaleSuppressesHyperOsNativeFlutterDomain() {
        val plan = Arbitration.resolveDomainPlan(false, false, true)

        assertFalse(plan.flutterSettingsEnabled)
        assertFalse(plan.hyperOsNativeFlutterEnabled)
        assertFalse(plan.genericNativeFlutterEnabled)
    }
}
