package io.github.kwensiu.dpis.fonts.hookdomain

import io.github.kwensiu.dpis.fonts.hookdomain.PropertyBridge
import io.github.kwensiu.dpis.fonts.hookdomain.Registry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PropertyBridgeTest {
    @Test
    fun maskRoundTripsCustomizableDomainsInStableOrder() {
        val domains = setOf(
            Registry.ID_TEXTVIEW_ABSOLUTE_REWRITE,
            Registry.ID_PAINT_TEXT_SIZE_FALLBACK,
            Registry.ID_HYPEROS_NATIVE_FLUTTER,
        )

        val mask = PropertyBridge.encodeMask(domains)

        assertEquals(148, mask)
        assertEquals(domains, PropertyBridge.decodeMask(mask))
    }

    @Test
    fun legacyV2MaskValuesDoNotShiftIntoNewActivityThreadDomain() {
        val parsed = PropertyBridge.parseOverrideValueForTest(
            TEST_PACKAGE_NAME,
            "v2:a44631ddc484:149",
        )

        assertTrue(parsed.customPathEnabled)
        assertEquals(
            setOf(
                Registry.ID_TEXTVIEW_ABSOLUTE_REWRITE,
                Registry.ID_PAINT_TEXT_SIZE_FALLBACK,
                Registry.ID_HYPEROS_NATIVE_FLUTTER,
            ),
            parsed.enabledKnownDomains,
        )
        assertFalse(parsed.enabledKnownDomains.contains(Registry.ID_ACTIVITY_THREAD_FONT))
    }

    @Test
    fun systemModeDomainsAreNotEncodedAsCompatCustomMaskBits() {
        val mask = PropertyBridge.encodeMask(
            setOf(
                Registry.ID_ACTIVITY_THREAD_FONT,
                Registry.ID_SYSTEM_SERVER_FONT,
            ),
        )

        assertEquals(0, mask)
        assertTrue(PropertyBridge.decodeMask(mask).isEmpty())
    }

    @Test
    fun propertyNamesUseStablePackageHash() {
        assertEquals(
            "debug.dpis.hookdomains.0.0b666619",
            PropertyBridge.propertyNameForPackage(TEST_PACKAGE_NAME, 0),
        )
        assertEquals(
            "persist.debug.dpis.hookdomains.0.0b666619",
            PropertyBridge.persistentPropertyNameForPackage(TEST_PACKAGE_NAME, 0),
        )
    }

    @Test
    fun parseDistinguishesAutomaticFromEmptyCustomPath() {
        val automatic = PropertyBridge.parseOverrideValueForTest("0")
        val emptyCustom = PropertyBridge.parseOverrideValueForTest("1")

        assertFalse(automatic.customPathEnabled)
        assertTrue(emptyCustom.customPathEnabled)
        assertTrue(emptyCustom.enabledKnownDomains.isEmpty())
    }

    @Test
    fun v2ValueRequiresMatchingPackageCheck() {
        val value = PropertyBridge.encodeOverrideValue(
            TEST_PACKAGE_NAME,
            setOf(Registry.ID_PAINT_TEXT_SIZE_FALLBACK),
        )

        val matching = PropertyBridge.parseOverrideValueForTest(
            TEST_PACKAGE_NAME,
            value,
        )
        val mismatched = PropertyBridge.parseOverrideValueForTest(
            TEST_PACKAGE_NAME,
            "v2:24473df468cb:17",
        )

        assertTrue(value.startsWith("v2:a44631ddc484:"))
        assertTrue(matching.customPathEnabled)
        assertEquals(
            setOf(Registry.ID_PAINT_TEXT_SIZE_FALLBACK),
            matching.enabledKnownDomains,
        )
        assertFalse(mismatched.customPathEnabled)
    }

    private companion object {
        const val TEST_PACKAGE_NAME = "com.example.dpis.test"
    }
}
