package io.github.kwensiu.dpis.fonts.hookdomain

import io.github.kwensiu.dpis.fonts.hookdomain.Presentation
import io.github.kwensiu.dpis.fonts.hookdomain.Registry
import io.github.kwensiu.dpis.hooks.HookDomainOverrideStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresentationTest {
    @Test
    fun automaticDomainsRawDisplaysAsAutomatic() {
        val raw = HookDomainOverrideStore.formatCsv(
            Registry.automaticCustomizableDomains(),
            emptySet(),
        )

        val presentation = Presentation.forAutomaticDomainsRaw(raw)

        assertTrue(presentation.displaysAsAutomatic())
        assertNull(presentation.normalizedRawOrNull())
    }

    @Test
    fun unknownDomainsKeepCustomPresentation() {
        val raw = "removed_domain," + HookDomainOverrideStore.formatCsv(
            Registry.automaticCustomizableDomains(),
            emptySet(),
        )

        val presentation = Presentation.forAutomaticDomainsRaw(raw)

        assertFalse(presentation.displaysAsAutomatic())
        assertEquals(
            HookDomainOverrideStore.formatCsv(
                Registry.automaticCustomizableDomains(),
                linkedSetOf("removed_domain"),
            ),
            presentation.normalizedRawOrNull(),
        )
    }

    @Test
    fun emptyRawRemainsExplicitCustomOptOut() {
        val presentation = Presentation.forAutomaticDomainsRaw("")

        assertFalse(presentation.displaysAsAutomatic())
        assertEquals("", presentation.normalizedRawOrNull())
    }
}
