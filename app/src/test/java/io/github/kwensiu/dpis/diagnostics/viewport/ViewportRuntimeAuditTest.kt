package io.github.kwensiu.dpis.diagnostics.viewport

import io.github.kwensiu.dpis.hooks.RuntimeOwner
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewportRuntimeAuditTest {
    // A matching first projection is classified as an applied result and counted as one write.
    @Test
    fun firstMatchingProjectionIsApplied() {
        val tracker = ViewportAuditTracker()

        val result = tracker.observe(observation(
            input = "360,792,360,480,DISPLAY",
            expected = "428,942,428,404,DISPLAY",
            actual = "428,942,428,404,DISPLAY",
            writes = true,
        ))

        assertEquals(ViewportAuditKind.APPLIED, result.kind)
        assertEquals(1L, result.decisionCount)
        assertEquals(1L, result.writeCount)
    }

    // A matching repeated decision without a write is stable reuse, not an error.
    @Test
    fun repeatedMatchingProjectionIsStableReuseWhenNoWriteOccurs() {
        val tracker = ViewportAuditTracker()
        val applied = observation(
            input = "360,792,360,480,DISPLAY",
            expected = "428,942,428,404,DISPLAY",
            actual = "428,942,428,404,DISPLAY",
            writes = true,
        )
        tracker.observe(applied)

        val result = tracker.observe(applied.copy(
            inputSignature = "428,942,428,404,DISPLAY",
            writes = false,
        ))

        assertEquals(ViewportAuditKind.STABLE_REUSE, result.kind)
        assertEquals(2L, result.decisionCount)
        assertEquals(1L, result.stableCount)
        assertEquals(1L, result.writeCount)
    }

    // A changed source geometry with the same metrics result is a stable rewrite, not a new effect.
    @Test
    fun changedSourceGeometryWithSameMetricsResultStaysStable() {
        val tracker = ViewportAuditTracker()
        tracker.observe(observation(
            input = "1080,2208,360,480,UNKNOWN",
            expected = "1080,2208,0,404,UNKNOWN",
            actual = "1080,2208,0,404,UNKNOWN",
            writes = true,
        ))

        val result = tracker.observe(observation(
            input = "1080,2208,428,480,UNKNOWN",
            expected = "1080,2208,0,404,UNKNOWN",
            actual = "1080,2208,0,404,UNKNOWN",
            writes = true,
        ))

        assertEquals(ViewportAuditKind.STABLE_REWRITE, result.kind)
        assertEquals(1L, result.stableCount)
    }

    // A matching repeated decision that writes again is counted as a stable rewrite.
    @Test
    fun repeatedMatchingProjectionWithAWriteIsStableRewrite() {
        val tracker = ViewportAuditTracker()
        val applied = observation(
            input = "360,792,360,480,DISPLAY",
            expected = "428,942,428,404,DISPLAY",
            actual = "428,942,428,404,DISPLAY",
            writes = true,
        )
        tracker.observe(applied)

        val result = tracker.observe(applied.copy(
            inputSignature = "428,942,428,404,DISPLAY",
        ))

        assertEquals(ViewportAuditKind.STABLE_REWRITE, result.kind)
        assertEquals(2L, result.decisionCount)
        assertEquals(2L, result.writeCount)
    }

    // Leaving the source unchanged when the shadow target differs is a missing projection.
    @Test
    fun sourceResultEqualityWithDifferentExpectedTargetIsMissingProjection() {
        val tracker = ViewportAuditTracker()

        val result = tracker.observe(observation(
            input = "360,792,360,480,DISPLAY",
            expected = "428,942,428,404,DISPLAY",
            actual = "360,792,360,480,DISPLAY",
            writes = false,
        ))

        assertEquals(ViewportAuditKind.MISSING_PROJECTION, result.kind)
    }

    // Feeding the prior output into a new projection that diverges from shadow is compounded projection.
    @Test
    fun previousOutputUsedAsInputForDifferentOutputIsCompoundedProjection() {
        val tracker = ViewportAuditTracker()
        tracker.observe(observation(
            input = "360,792,360,480,DISPLAY",
            expected = "428,942,428,404,DISPLAY",
            actual = "428,942,428,404,DISPLAY",
            writes = true,
        ))

        val result = tracker.observe(observation(
            input = "428,942,428,404,DISPLAY",
            expected = "509,1121,509,340,DISPLAY",
            actual = "605,1332,605,286,DISPLAY",
            writes = true,
        ))

        assertEquals(ViewportAuditKind.COMPOUNDED_PROJECTION, result.kind)
    }

    // Consuming a system-server target is distinct from re-projecting a system-owned result.
    @Test
    fun systemResultConsumptionIsNotOwnerConflict() {
        val tracker = ViewportAuditTracker()

        val result = tracker.observe(observation(
            owner = RuntimeOwner.SYSTEM_SERVER,
            actor = RuntimeOwner.APP_PROCESS,
            writes = true,
            consumesSystemResult = true,
        ))

        assertEquals(ViewportAuditKind.SYSTEM_RESULT_CONSUMED, result.kind)
    }

    // An app writer must not mutate a result owned by system_server.
    @Test
    fun systemOwnerCannotBeWrittenByAppProcess() {
        val tracker = ViewportAuditTracker()

        val result = tracker.observe(observation(
            owner = RuntimeOwner.SYSTEM_SERVER,
            actor = RuntimeOwner.APP_PROCESS,
            writes = true,
        ))

        assertEquals(ViewportAuditKind.OWNER_CONFLICT, result.kind)
    }

    // A window-scoped result must not publish a shared display baseline.
    @Test
    fun windowResultCannotPublishDisplayBaseline() {
        val tracker = ViewportAuditTracker()

        val result = tracker.observe(observation(
            scope = ViewportRuntimeAudit.SCOPE_WINDOW,
            publishesDisplayBaseline = true,
        ))

        assertEquals(ViewportAuditKind.SCOPE_MISMATCH, result.kind)
    }

    // Diagnostic state is isolated by entry and object identity so two system callbacks cannot
    // make unrelated targets look like one repeated projection.
    @Test
    fun auditKeyIncludesEntryPlaneAndScopeIdentity() {
        val base = observation(
            entryName = "config-dispatch",
            plane = ViewportRuntimeAudit.PLANE_SYSTEM_SERVER,
            scopeIdentity = "configuration=0x1",
        )

        val differentEntry = base.copy(entryName = "relayout")
        val differentObject = base.copy(scopeIdentity = "configuration=0x2")

        assertEquals("com.example.audit|1|APP_PROCESS|APP_PROCESS|DISPLAY|system_server|config-dispatch|configuration=0x1", base.key())
        assertEquals(1L, ViewportAuditTracker().observe(base).decisionCount)
        assertEquals(1L, ViewportAuditTracker().observe(differentEntry).decisionCount)
        assertEquals(1L, ViewportAuditTracker().observe(differentObject).decisionCount)
    }

    private fun observation(
        owner: RuntimeOwner = RuntimeOwner.APP_PROCESS,
        actor: RuntimeOwner = RuntimeOwner.APP_PROCESS,
        scope: String = ViewportRuntimeAudit.SCOPE_DISPLAY,
        input: String = "360,792,360,480,DISPLAY",
        expected: String = "428,942,428,404,DISPLAY",
        actual: String = expected,
        writes: Boolean = false,
        publishesDisplayBaseline: Boolean = false,
        consumesSystemResult: Boolean = false,
        entryName: String? = null,
        plane: String = ViewportRuntimeAudit.PLANE_UNKNOWN,
        scopeIdentity: String = "unknown",
    ) = ViewportAuditObservation(
        packageName = "com.example.audit",
        generation = 1L,
        owner = owner,
        actor = actor,
        scope = scope,
        sourceSignature = "360,792,360,480,DISPLAY",
        inputSignature = input,
        expectedSignature = expected,
        actualSignature = actual,
        writes = writes,
        publishesDisplayBaseline = publishesDisplayBaseline,
        consumesSystemResult = consumesSystemResult,
        entryName = entryName,
        plane = plane,
        scopeIdentity = scopeIdentity,
    )
}
