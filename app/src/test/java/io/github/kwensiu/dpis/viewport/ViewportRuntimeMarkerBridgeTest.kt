package io.github.kwensiu.dpis.viewport

import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse

import org.junit.Assert.assertTrue
import org.junit.Test

class ViewportRuntimeMarkerBridgeTest {
    @After
    fun tearDown() {
        ViewportRuntimeMarkerBridge.clearForTest()
    }

    @Test
    fun publishingAndReadingUseTheExplicitAndroidUser() {
        val record = marker(TEST_PACKAGE_NAME, 1_000L)

        assertTrue(ViewportRuntimeMarkerBridge.publish(TEST_PACKAGE_NAME, record, 999))
        assertTrue(
            ViewportRuntimeMarkerBridge.read(
                TEST_PACKAGE_NAME,
                record.targetFingerprint,
                1_500L,
                999,
            ).hit,
        )
        assertFalse(
            ViewportRuntimeMarkerBridge.read(
                TEST_PACKAGE_NAME,
                record.targetFingerprint,
                1_500L,
                0,
            ).hit,
        )
    }

    @Test
    fun markerPropertyNamesAreIsolatedByAndroidUser() {
        val primaryUser = ViewportRuntimeMarkerBridge.propertyNameForPackage(TEST_PACKAGE_NAME, 0)
        val multiAppUser =
            ViewportRuntimeMarkerBridge.propertyNameForPackage(TEST_PACKAGE_NAME, 999)

        assertTrue(primaryUser.startsWith("debug.dpis.vprtm.0."))
        assertTrue(multiAppUser.startsWith("debug.dpis.vprtm.999."))
        assertFalse(primaryUser == multiAppUser)
    }

    @Test
    fun markerValueFitsSystemPropertyLimit() {
        val record = marker(TEST_PACKAGE_NAME, 1_000L)

        val encoded = ViewportRuntimeMarkerBridge.encode(record)

        assertTrue(encoded.length <= ViewportRuntimeMarkerBridge.MAX_SYSTEM_PROPERTY_VALUE_LENGTH)
    }

    @Test
    fun parseAcceptsMatchingMarker() {
        val record = marker(TEST_PACKAGE_NAME, 1_000L)
        val encoded = ViewportRuntimeMarkerBridge.encode(record)

        val result = ViewportRuntimeMarkerBridge.parse(
            TEST_PACKAGE_NAME,
            record.targetFingerprint,
            encoded,
            1_500L,
        )

        assertTrue(result.hit)
        assertEquals(500L, result.ageMillis)
        val parsedRecord = requireNotNull(result.record)
        assertEquals(record.targetFingerprint, parsedRecord.targetFingerprint)
        assertEquals(record.sourceSignature, parsedRecord.sourceSignature)
        assertEquals(record.resultSignature, parsedRecord.resultSignature)
        assertEquals(900, parsedRecord.effectiveSmallestWidthDp)
        assertEquals(1_093, parsedRecord.resultWidthDp)
        assertEquals(900, parsedRecord.resultHeightDp)
        assertEquals(900, parsedRecord.resultSmallestWidthDp)
        assertEquals(326, parsedRecord.resultDensityDpi)
        assertEquals("s", parsedRecord.provenance)
    }

    @Test
    fun parseAcceptsAsciiControlPaddingAroundMarker() {
        val record = marker(TEST_PACKAGE_NAME, 1_000L)
        val encoded = ViewportRuntimeMarkerBridge.encode(record)

        val result = ViewportRuntimeMarkerBridge.parse(
            TEST_PACKAGE_NAME,
            record.targetFingerprint,
            "\u0001$encoded\u0001",
            1_500L,
        )

        assertTrue(result.hit)
    }

    @Test
    fun parseAcceptsLegacyMarkerWithoutCompleteResult() {
        val record = marker(TEST_PACKAGE_NAME, 1_000L)
        val encoded = ViewportRuntimeMarkerBridge.encode(record)
        val parts = encoded.split("|")
        val legacyEncoded = listOf(
            "v1",
            parts[1],
            parts[2],
            parts[3],
            parts[4],
            parts[5],
            parts[8],
            parts[9],
        ).joinToString("|")

        val result = ViewportRuntimeMarkerBridge.parse(
            TEST_PACKAGE_NAME,
            record.targetFingerprint,
            legacyEncoded,
            1_500L,
        )

        assertTrue(result.hit)
        val parsedRecord = requireNotNull(result.record)
        assertEquals(900, parsedRecord.effectiveSmallestWidthDp)
        assertEquals(0, parsedRecord.resultWidthDp)
        assertEquals(0, parsedRecord.resultHeightDp)
        assertEquals(0, parsedRecord.resultSmallestWidthDp)
        assertEquals(0, parsedRecord.resultDensityDpi)
    }

    @Test
    fun parseRejectsPackageMismatch() {
        val record = marker(TEST_PACKAGE_NAME, 1_000L)

        val result = ViewportRuntimeMarkerBridge.parse(
            "com.example.other",
            record.targetFingerprint,
            ViewportRuntimeMarkerBridge.encode(record),
            1_500L,
        )

        assertFalse(result.hit)
        assertEquals("package-mismatch", result.reason)
    }

    @Test
    fun parseRejectsTargetMismatch() {
        val record = marker(TEST_PACKAGE_NAME, 1_000L)

        val result = ViewportRuntimeMarkerBridge.parse(
            TEST_PACKAGE_NAME,
            ViewportRuntimeMarkerBridge.targetFingerprintForAbsoluteDp(720),
            ViewportRuntimeMarkerBridge.encode(record),
            1_500L,
        )

        assertFalse(result.hit)
        assertEquals("target-mismatch", result.reason)
    }

    @Test
    fun parseRejectsMalformedMarker() {
        val result = ViewportRuntimeMarkerBridge.parse(
            TEST_PACKAGE_NAME,
            "ap0",
            "v1|missing",
            1_500L,
        )

        assertFalse(result.hit)
        assertEquals("malformed", result.reason)
    }

    @Test
    fun parseRejectsUnknownProvenance() {
        val record = marker(TEST_PACKAGE_NAME, 1_000L)
        val encoded = ViewportRuntimeMarkerBridge.encode(record).replace("|s|", "|x|")

        val result = ViewportRuntimeMarkerBridge.parse(
            TEST_PACKAGE_NAME,
            record.targetFingerprint,
            encoded,
            1_500L,
        )

        assertFalse(result.hit)
        assertEquals("malformed", result.reason)
    }

    @Test
    fun parseRejectsStaleMarker() {
        val record = marker(TEST_PACKAGE_NAME, 1_000L)

        val result = ViewportRuntimeMarkerBridge.parse(
            TEST_PACKAGE_NAME,
            record.targetFingerprint,
            ViewportRuntimeMarkerBridge.encode(record),
            32_000L,
        )

        assertFalse(result.hit)
        assertEquals("stale", result.reason)
    }

    @Test
    fun parseAllowingStaleAcceptsMatchingCompleteMarker() {
        val record = marker(TEST_PACKAGE_NAME, 1_000L)

        val result = ViewportRuntimeMarkerBridge.parseAllowingStale(
            TEST_PACKAGE_NAME,
            record.targetFingerprint,
            ViewportRuntimeMarkerBridge.encode(record),
            60_000L,
        )

        assertTrue(result.hit)
        val parsedRecord = requireNotNull(result.record)
        assertEquals(1_093, parsedRecord.resultWidthDp)
        assertEquals(900, parsedRecord.resultSmallestWidthDp)
        assertEquals(326, parsedRecord.resultDensityDpi)
    }

    @Test
    fun parseRejectsTooLongMarkerBeforeTryingValueHeuristics() {
        val raw = buildString {
            repeat(ViewportRuntimeMarkerBridge.MAX_SYSTEM_PROPERTY_VALUE_LENGTH + 1) {
                append('x')
            }
        }

        val result = ViewportRuntimeMarkerBridge.parse(
            TEST_PACKAGE_NAME,
            "ap0",
            raw,
            1_500L,
        )

        assertFalse(result.hit)
        assertEquals("too-long", result.reason)
    }

    @Test
    fun parseRejectsEmptyAndFutureMarkersButAllowsAnUnspecifiedTarget() {
        val record = marker(TEST_PACKAGE_NAME, 1_000L)

        assertEquals(
            "empty",
            ViewportRuntimeMarkerBridge.parse(
                TEST_PACKAGE_NAME,
                record.targetFingerprint,
                "  ",
                1_500L,
            ).reason,
        )
        assertEquals(
            "stale",
            ViewportRuntimeMarkerBridge.parse(
                TEST_PACKAGE_NAME,
                record.targetFingerprint,
                ViewportRuntimeMarkerBridge.encode(record),
                999L,
            ).reason,
        )
        assertTrue(
            ViewportRuntimeMarkerBridge.parse(
                TEST_PACKAGE_NAME,
                null,
                ViewportRuntimeMarkerBridge.encode(record),
                1_500L,
            ).hit,
        )
    }

    @Test
    fun parseRejectsInvalidCompleteMarkerResultAndEffectiveWidth() {
        val record = marker(TEST_PACKAGE_NAME, 1_000L)
        val invalidResult = ViewportRuntimeMarkerBridge.encode(record)
            .split("|")
            .toMutableList()
        invalidResult[6] = "not-a-result"
        val invalidWidth = ViewportRuntimeMarkerBridge.encode(record)
            .split("|")
            .toMutableList()
        invalidWidth[4] = "0"

        assertEquals(
            "malformed",
            ViewportRuntimeMarkerBridge.parse(
                TEST_PACKAGE_NAME,
                record.targetFingerprint,
                invalidResult.joinToString("|"),
                1_500L,
            ).reason,
        )
        assertEquals(
            "malformed",
            ViewportRuntimeMarkerBridge.parse(
                TEST_PACKAGE_NAME,
                record.targetFingerprint,
                invalidWidth.joinToString("|"),
                1_500L,
            ).reason,
        )
    }

    @Test
    fun runtimeRecordCreationRejectsMissingInputsAndNormalizesElapsedTime() {
        val spec = ViewportTargetSpec.relativeScale(150000)
        val source = ViewportSourceSnapshot.systemDisplayInfo(
            360,
            792,
            360,
            480,
            1080,
            2376,
        )
        val result = ViewportOverride.Result(540, 1188, 540, 320)

        assertEquals(
            null,
            ViewportRuntimeMarkerBridge.createRecord(
                "com.example",
                spec,
                540,
                null,
                result,
                "a",
                1L,
            ),
        )
        assertEquals(
            null,
            ViewportRuntimeMarkerBridge.createRecord(
                "com.example",
                spec,
                540,
                source,
                null,
                "a",
                1L,
            ),
        )
        val record = ViewportRuntimeMarkerBridge.createRecord(
            "com.example",
            spec,
            540,
            source,
            result,
            "unexpected",
            -1L,
        )!!
        assertEquals("s", record.provenance)
        assertEquals(0L, record.elapsedRealtimeMillis)
    }

    @Test
    fun systemServerPublishingRejectsInvalidRuntimeInputs() {
        val enabled = ViewportTargetSpec.relativeScale(150000)
        val configuration = configuration(360, 792, 360, 480)

        assertFalse(
            ViewportRuntimeMarkerBridge.publishSystemServerRecord(
                "",
                enabled,
                configuration,
                configuration,
                "display",
                1_000L,
            ),
        )
        assertFalse(
            ViewportRuntimeMarkerBridge.publishSystemServerRecord(
                "com.example",
                ViewportTargetSpec.off(),
                configuration,
                configuration,
                "display",
                1_000L,
            ),
        )
        assertFalse(
            ViewportRuntimeMarkerBridge.publishSystemServerRecord(
                "com.example",
                enabled,
                null,
                configuration,
                "display",
                1_000L,
            ),
        )
        assertFalse(
            ViewportRuntimeMarkerBridge.publishSystemServerRecord(
                "com.example",
                enabled,
                configuration,
                null,
                "display",
                1_000L,
            ),
        )
    }

    @Test
    fun readingAndPublicationConfirmationRejectEmptyPackages() {
        val record = marker(TEST_PACKAGE_NAME, 1_000L)

        assertEquals(
            "empty-package",
            ViewportRuntimeMarkerBridge.read(
                " ",
                record.targetFingerprint,
                1_500L,
            ).reason,
        )
        assertFalse(ViewportRuntimeMarkerBridge.isCurrentMarker(" ", record))
        assertFalse(ViewportRuntimeMarkerBridge.isCurrentMarker(TEST_PACKAGE_NAME, null))
    }

    @Test
    fun relativePublicationDeduplicatesEquivalentResultsAcrossSources() {
        val packageName = "com.example.viewport.dedup"
        val spec = ViewportTargetSpec.relativeScale(80000)
        val resolution = ViewportTargetResolution.resolved(
            spec,
            288,
            null,
            ViewportTargetResolution.REASON_APP_PROCESS_RELATIVE_SCALE,
        )
        val result = ViewportOverride.Result(288, 634, 288, 600)
        val firstSource = ViewportSourceSnapshot.systemDisplayInfo(
            360, 792, 360, 480, 1080, 2376,
        )
        val secondSource = ViewportSourceSnapshot.systemDisplayInfo(
            230, 507, 230, 751, 1080, 2376,
        )

        assertTrue(
            ViewportRuntimeMarkerBridge.publishRelativeResultIfChanged(
                packageName,
                resolution,
                firstSource,
                result,
                false,
            ),
        )
        assertFalse(
            ViewportRuntimeMarkerBridge.publishRelativeResultIfChanged(
                packageName,
                resolution,
                secondSource,
                result,
                false,
            ),
        )
    }

    @Test
    fun publishCanBeReadFromProcessLocalFallbackWhenSystemPropertyUnavailable() {
        val spec = ViewportTargetSpec.relativeScale(150000)
        val source = ViewportSourceSnapshot.systemDisplayInfo(
            360,
            792,
            360,
            480,
            1080,
            2376,
        )
        val result = ViewportOverride.Result(540, 1188, 540, 320)
        val published = ViewportRuntimeMarkerBridge.publish(
            "com.tencent.mm",
            ViewportRuntimeMarkerBridge.createRecord(
                "com.tencent.mm",
                spec,
                540,
                source,
                result,
                "s",
                1_000L,
            ),
        )

        val parsed = ViewportRuntimeMarkerBridge.read(
            "com.tencent.mm",
            spec.fingerprint(),
            1_500L,
        )

        assertTrue(published)
        assertTrue(parsed.hit)
        val parsedRecord = requireNotNull(parsed.record)
        assertEquals(540, parsedRecord.effectiveSmallestWidthDp)
        assertEquals(540, parsedRecord.resultSmallestWidthDp)
        assertEquals(320, parsedRecord.resultDensityDpi)
    }

    private fun marker(
        packageName: String,
        elapsedRealtimeMillis: Long,
    ): ViewportRuntimeMarkerBridge.MarkerRecord =
        ViewportRuntimeMarkerBridge.createRecord(
            packageName,
            900,
            850,
            700,
            700,
            420,
            1_093,
            900,
            900,
            326,
            "s",
            elapsedRealtimeMillis,
        )

    private fun configuration(
        widthDp: Int,
        heightDp: Int,
        smallestWidthDp: Int,
        densityDpi: Int,
    ): ViewportRuntimeMarkerBridge.ConfigurationLike =
        object : ViewportRuntimeMarkerBridge.ConfigurationLike {
            override fun widthDp(): Int = widthDp

            override fun heightDp(): Int = heightDp

            override fun smallestWidthDp(): Int = smallestWidthDp

            override fun densityDpi(): Int = densityDpi
        }

    private companion object {
        const val TEST_PACKAGE_NAME = "com.example.dpis.test"
    }
}
