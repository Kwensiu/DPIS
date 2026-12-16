package io.github.kwensiu.dpis.viewport

import android.content.res.Configuration
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import java.util.concurrent.ConcurrentHashMap

object ViewportRuntimeMarkerProbe {
    private const val LOG_MIN_INTERVAL_MILLIS = 2_000L
    private const val MAX_LOG_KEYS = 128
    private val lastLogMillis = ConcurrentHashMap<String, Long>()

    @JvmStatic
    fun publishSystemServerProbe(
        packageName: String,
        sourceConfiguration: Configuration,
        result: PerAppDisplayEnvironment,
        targetSmallestWidthDp: Int,
        entryName: String
    ) =
        publishSystemServerProbe(
            packageName,
            sourceConfiguration,
            result,
            ViewportTargetSpec.absoluteDp(targetSmallestWidthDp),
            targetSmallestWidthDp,
            entryName
        )

    @JvmStatic
    fun publishSystemServerProbe(
        packageName: String?,
        sourceConfiguration: Configuration?,
        result: PerAppDisplayEnvironment?,
        targetSpec: ViewportTargetSpec?,
        effectiveSmallestWidthDp: Int,
        entryName: String?
    ) {
        if (!BuildConfig.DEBUG || packageName == null || sourceConfiguration == null || result == null || targetSpec == null || !targetSpec.isEnabled() || effectiveSmallestWidthDp <= 0) return
        val source = ViewportSourceSnapshot.fromConfiguration(
            ViewportSourceSnapshot.ORIGIN_SYSTEM_CONFIGURATION,
            sourceConfiguration,
            null
        )
        val viewportResult = ViewportOverride.Result(
            result.widthDp,
            result.heightDp,
            result.smallestWidthDp,
            result.densityDpi
        )
        val record = ViewportRuntimeMarkerBridge.createRecord(
            packageName,
            targetSpec,
            effectiveSmallestWidthDp,
            source,
            viewportResult,
            "s",
            RuntimeClock.crossProcessMarkerMillis()
        ) ?: return
        val encoded = ViewportRuntimeMarkerBridge.encode(record)
        val published = ViewportRuntimeMarkerBridge.isCurrentMarker(packageName, record)
        val publishResult = if (published) "visible" else "not_visible"
        logAtMostEvery(
            "system|$packageName|$entryName|$published",
            "DPIS_VIEWPORT_MARKER system publish: sessionId=${RuntimeTransport.activeCorrelationId()}, correlationId=${RuntimeTransport.activeCorrelationId()}, plane=system-server, entry=${entryName?.ifBlank { "unknown" } ?: "unknown"}, package=$packageName, publishAttempted=false, publishResult=$publishResult, publishReason=probe_only, published=$published, length=${encoded.length}, targetFp=${record.targetFingerprint}, sourceSig=${record.sourceSignature}, resultSig=${record.resultSignature}, effectiveSwDp=${record.effectiveSmallestWidthDp}, property=${
                ViewportRuntimeMarkerBridge.propertyNameForPackage(packageName)
            }"
        )
    }

    @JvmStatic
    fun observeAppProcessConfiguration(
        packageName: String?,
        targetSpec: ViewportTargetSpec?,
        sourceTag: String?,
        configuration: Configuration?,
        metricsWidthPixels: Int = -1,
        metricsHeightPixels: Int = -1,
    ) {
        if (!BuildConfig.DEBUG || packageName == null || targetSpec == null ||
            !targetSpec.isEnabled() || configuration == null
        ) return
        val now = RuntimeClock.crossProcessMarkerMillis()
        val marker = ViewportRuntimeMarkerBridge.read(
            packageName,
            targetSpec.fingerprint(),
            now,
        )
        val scope = if (ViewportConfigurationScope.isWindowScoped(configuration))
            ViewportSourceSnapshot.SCOPE_WINDOW
        else
            ViewportSourceSnapshot.SCOPE_DISPLAY
        val currentSignature = ViewportRuntimeMarkerBridge.configurationSignature(
            configuration.screenWidthDp,
            configuration.screenHeightDp,
            configuration.smallestScreenWidthDp,
            configuration.densityDpi,
            scope,
        )
        val record = marker.record
        val matches = record != null && currentSignature == record.resultSignature
        val detail = "sessionId=${RuntimeTransport.activeCorrelationId()}, correlationId=${RuntimeTransport.activeCorrelationId()}, plane=app-process, entry=${sourceTag.orEmpty().ifBlank { "configuration-consumption" }}, source=$sourceTag, stage=configuration_consumption" +
                ", marker=${if (marker.hit) "hit" else "miss"}" +
                ", consumeResult=${if (marker.hit) "hit" else "miss"}" +
                ", consumeReason=${marker.reason}" +
                ", markerAgeMs=${marker.ageMillis}" +
                ", markerElapsedMs=${record?.elapsedRealtimeMillis ?: -1}" +
                ", markerProvenance=${record?.provenance ?: "none"}" +
                ", currentSig=$currentSignature" +
                ", resultSig=${record?.resultSignature ?: "none"}" +
                ", matchesResult=$matches" +
                ", config=${configuration.screenWidthDp}x${configuration.screenHeightDp}@${configuration.densityDpi}" +
                ", metrics=${metricsWidthPixels}x${metricsHeightPixels}"
        if (logAtMostEvery(
                "consume|$packageName|$sourceTag|$currentSignature|${record?.resultSignature}",
            "DPIS_VIEWPORT_MARKER app consume: $detail",
        )) {
            RuntimeHotPathEvents.probe(
                packageName,
                "viewport",
                "viewport_marker_app_consume",
                detail,
            )
        }
    }

    @JvmStatic
    fun observeAppProcessProbe(packageName: String, targetSmallestWidthDp: Int, sourceTag: String) =
        observeAppProcessProbe(
            packageName,
            ViewportTargetSpec.absoluteDp(targetSmallestWidthDp),
            sourceTag
        )

    @JvmStatic
    fun observeAppProcessProbe(
        packageName: String?,
        targetSpec: ViewportTargetSpec?,
        sourceTag: String?
    ) {
        if (!BuildConfig.DEBUG || packageName == null || targetSpec == null || !targetSpec.isEnabled()) return
        val expected = targetSpec.fingerprint()
        val result = ViewportRuntimeMarkerBridge.read(
            packageName,
            expected,
            RuntimeClock.crossProcessMarkerMillis()
        )
        if (result.hit) {
            val record = result.record ?: return
            val detail =
                "sessionId=${RuntimeTransport.activeCorrelationId()}, correlationId=${RuntimeTransport.activeCorrelationId()}, plane=app-process, entry=${sourceTag.orEmpty().ifBlank { "marker-observe" }}, source=$sourceTag, result=hit, consumeResult=hit, consumeReason=${result.reason}, ageMs=${result.ageMillis}, targetFp=${record.targetFingerprint}, sourceSig=${record.sourceSignature}, resultSig=${record.resultSignature}, effectiveSwDp=${record.effectiveSmallestWidthDp}, provenance=${record.provenance}"
            if (logAtMostEvery(
                    "app-hit|$packageName|$sourceTag|${record.targetFingerprint}|${record.resultSignature}",
                    "DPIS_VIEWPORT_MARKER app observe: $detail"
                )
            ) RuntimeHotPathEvents.probe(
                packageName,
                "viewport",
                "viewport_marker_app_observe",
                detail
            )
        } else {
            val detail =
                "sessionId=${RuntimeTransport.activeCorrelationId()}, correlationId=${RuntimeTransport.activeCorrelationId()}, plane=app-process, entry=${sourceTag.orEmpty().ifBlank { "marker-observe" }}, source=$sourceTag, result=miss, consumeResult=miss, consumeReason=${result.reason}, reason=${result.reason}, expectedTargetFp=$expected, property=${
                    ViewportRuntimeMarkerBridge.propertyNameForPackage(packageName)
                }"
            if (logAtMostEvery(
                    "app-miss|$packageName|$sourceTag|$expected|${result.reason}",
                    "DPIS_VIEWPORT_MARKER app observe: $detail"
                )
            ) RuntimeHotPathEvents.probe(
                packageName,
                "viewport",
                "viewport_marker_app_observe",
                detail
            )
        }
    }

    private fun logAtMostEvery(key: String, message: String): Boolean {
        val now = RuntimeClock.elapsedRealtimeMillis()
        if (!lastLogMillis.containsKey(key) && lastLogMillis.size >= MAX_LOG_KEYS) lastLogMillis.clear()
        val previous = lastLogMillis.put(key, now)
        if (previous != null && now - previous < LOG_MIN_INTERVAL_MILLIS) return false
        DpisLog.i(message)
        return true
    }
}
