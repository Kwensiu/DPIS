package io.github.kwensiu.dpis.runtime.systemserver

import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.Assert.assertTrue

internal object JvmMarkerHarnessPreflight {
    fun assertAvailable() {
        val packageName = "com.example.jvm.marker.preflight"
        val userId = 9876
        val target = ViewportTargetSpec.relativeScale(150_000)
        val now = RuntimeClock.crossProcessMarkerMillis()
        ViewportRuntimeMarkerBridge.clearForTest()
        val record = ViewportRuntimeMarkerBridge.createRecord(
            packageName,
            target,
            400,
            ViewportSourceSnapshot.systemDisplayInfo(400, 880, 400, 420, 1050, 2310),
            ViewportOverride.Result(600, 1320, 600, 280),
            ViewportRuntimeRecord.PROVENANCE_SYSTEM_SERVER,
            now,
        )
        val published = ViewportRuntimeMarkerBridge.publish(packageName, record, userId)
        val readBack = ViewportRuntimeMarkerBridge.read(
            packageName,
            target.fingerprint(),
            now + 1,
            userId,
        )
        ViewportRuntimeMarkerBridge.clearForTest()
        assertTrue(
            "infra-marker-unavailable: JVM marker publish/read did not round-trip for explicit user",
            published && readBack.hit,
        )
    }
}
