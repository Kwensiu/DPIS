package io.github.kwensiu.dpis.viewport

import android.annotation.SuppressLint
import android.os.Process
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import java.lang.reflect.Method
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

object ViewportRuntimeMarkerBridge {
    // SystemProperties carries capture markers across app and system-server process boundaries.
    @Suppress("PrivateApi", "DiscouragedPrivateApi")
    private val SYSTEM_PROPERTY_GET_METHOD: Method? by lazy {
        runCatching {
            Class.forName("android.os.SystemProperties")
                .getDeclaredMethod("get", String::class.java, String::class.java)
        }.getOrNull()
    }
    // SystemProperties publishes markers across app and system-server process boundaries.
    @Suppress("PrivateApi", "DiscouragedPrivateApi")
    private val SYSTEM_PROPERTY_SET_METHOD: Method? by lazy {
        runCatching {
            Class.forName("android.os.SystemProperties")
                .getDeclaredMethod("set", String::class.java, String::class.java)
        }.getOrNull()
    }
    // Android system property values are capped at 91 bytes including the
    // terminating NUL in native storage, so keep encoded marker payloads within
    // this conservative Java string length.
    const val MAX_SYSTEM_PROPERTY_VALUE_LENGTH: Int = 91

    private const val PROPERTY_PREFIX = "debug.dpis.vprtm."
    private const val VALUE_VERSION = "v3"
    private const val PREVIOUS_VALUE_VERSION = "v2"
    private const val HASH_HEX_LENGTH = 8
    private const val MAX_AGE_MILLIS = 30000L
    private const val PROVENANCE_APP_PROCESS = "a"
    private const val PROVENANCE_SYSTEM_SERVER = "s"
    private val PROCESS_LOCAL_MARKERS: MutableMap<String?, String?> =
        ConcurrentHashMap<String?, String?>()
    private val PARSED_MARKERS = ConcurrentHashMap<MarkerCacheKey, CachedMarker>()

    @JvmStatic
    fun clearForHotReload() {
        PROCESS_LOCAL_MARKERS.clear()
        PARSED_MARKERS.clear()
    }

    @JvmStatic
    fun clearForTest() {
        PROCESS_LOCAL_MARKERS.clear()
        PARSED_MARKERS.clear()
    }

    @JvmStatic
    fun propertyNameForPackage(packageName: String?, userId: Int = currentUserId()): String {
        return PROPERTY_PREFIX + userId + "." + String.format(
            Locale.US,
            "%08x",
            safeString(packageName).hashCode()
        )
    }

    @JvmStatic
    fun createRecord(
        packageName: String?,
        targetSmallestWidthDp: Int,
        sourceWidthDp: Int,
        sourceHeightDp: Int,
        sourceSmallestWidthDp: Int,
        sourceDensityDpi: Int,
        resultWidthDp: Int,
        resultHeightDp: Int,
        resultSmallestWidthDp: Int,
        resultDensityDpi: Int,
        provenance: String?,
        elapsedRealtimeMillis: Long
    ): MarkerRecord {
        val targetFingerprint = "a" + toBase36(targetSmallestWidthDp)
        val sourceSignature: String = signature(
            sourceWidthDp,
            sourceHeightDp,
            sourceSmallestWidthDp,
            sourceDensityDpi
        )
        val resultSignature: String = signature(
            resultWidthDp,
            resultHeightDp,
            resultSmallestWidthDp,
            resultDensityDpi
        )
        return MarkerRecord(
            packageCheck(packageName),
            targetFingerprint,
            sourceSignature,
            max(1, resultSmallestWidthDp),
            resultSignature,
            resultWidthDp,
            resultHeightDp,
            resultSmallestWidthDp,
            resultDensityDpi,
            normalizeProvenance(provenance),
            max(0L, elapsedRealtimeMillis),
            ViewportSourceSnapshot.SCOPE_DISPLAY,
        )
    }

    @JvmStatic
    fun createRecord(
        packageName: String?,
        targetSpec: ViewportTargetSpec?,
        effectiveSmallestWidthDp: Int,
        source: ViewportSourceSnapshot?,
        result: ViewportOverride.Result?,
        provenance: String?,
        elapsedRealtimeMillis: Long
    ): MarkerRecord? {
        if (source == null || result == null) {
            return null
        }
        return MarkerRecord(
            packageCheck(packageName),
            targetFingerprintForSpec(targetSpec),
            source.sourceSignature(),
            max(1, effectiveSmallestWidthDp),
            configurationSignature(
                result.widthDp,
                result.heightDp,
                result.smallestWidthDp,
                result.densityDpi,
                source.scope
            ),
            result.widthDp,
            result.heightDp,
            result.smallestWidthDp,
            result.densityDpi,
            normalizeProvenance(provenance),
            max(0L, elapsedRealtimeMillis),
            source.scope,
        )
    }

    @JvmStatic
    fun encode(record: MarkerRecord?): String {
        if (record == null) {
            return ""
        }
        return (VALUE_VERSION
                + "|" + record.packageHash
                + "|" + record.targetFingerprint
                + "|" + record.sourceSignature
                + "|" + toBase36(record.effectiveSmallestWidthDp)
                + "|" + record.resultSignature
                + "|" + encodeResult(record)
                + "|" + encodeScope(record.scope)
                + "|" + record.provenance
                + "|" + toBase36(record.elapsedRealtimeMillis))
    }

    @JvmStatic
    fun parse(
        packageName: String?,
        expectedTargetFingerprint: String?,
        raw: String?,
        nowElapsedRealtimeMillis: Long
    ): ParseResult {
        return parse(packageName, expectedTargetFingerprint, raw, nowElapsedRealtimeMillis, false)
    }

    @JvmStatic
    fun parseAllowingStale(
        packageName: String?,
        expectedTargetFingerprint: String?,
        raw: String?,
        nowElapsedRealtimeMillis: Long
    ): ParseResult {
        return parse(packageName, expectedTargetFingerprint, raw, nowElapsedRealtimeMillis, true)
    }

    // System property payloads may be padded with ASCII controls; preserve the previous parser contract.
    @SuppressLint("TrimLambda")
    private fun parse(
        packageName: String?,
        expectedTargetFingerprint: String?,
        raw: String?,
        nowElapsedRealtimeMillis: Long,
        allowStale: Boolean
    ): ParseResult {
        if (raw == null || raw.trim { it <= ' ' }.isEmpty()) {
            return ParseResult.miss("empty")
        }
        val normalized = raw.trim { it <= ' ' }
        if (normalized.length > MAX_SYSTEM_PROPERTY_VALUE_LENGTH) {
            return ParseResult.miss("too-long")
        }
        val parts = normalized.split('|')
        val legacy = "v1" == parts[0]
        val previous = PREVIOUS_VALUE_VERSION == parts[0]
        val current = VALUE_VERSION == parts[0]
        if ((!legacy && !previous && !current)
            || (legacy && parts.size != 8)
            || (previous && parts.size != 9)
            || (current && parts.size != 10)
        ) {
            return ParseResult.miss("malformed")
        }
        val expectedPackageHash = packageCheck(packageName)
        if (expectedPackageHash != parts[1]) {
            return ParseResult.miss("package-mismatch")
        }
        if (expectedTargetFingerprint != null && !expectedTargetFingerprint.isBlank() && (expectedTargetFingerprint != parts[2])) {
            return ParseResult.miss("target-mismatch")
        }
        val effectiveSmallestWidthDp = parseBase36Int(parts[4])
        if (effectiveSmallestWidthDp == null || effectiveSmallestWidthDp <= 0) {
            return ParseResult.miss("malformed")
        }
        val provenanceIndex = when {
            legacy -> 6
            previous -> 7
            else -> 8
        }
        val elapsedIndex = when {
            legacy -> 7
            previous -> 8
            else -> 9
        }
        val scope = if (current) decodeScope(parts[7]) else null
        val provenance = parseProvenance(parts[provenanceIndex])
        if (provenance == null) {
            return ParseResult.miss("malformed")
        }
        var resultWidthDp = 0
        var resultHeightDp = 0
        var resultSmallestWidthDp = 0
        var resultDensityDpi = 0
        if (current) {
            val result = parseResult(parts[6])
            if (result == null) {
                return ParseResult.miss("malformed")
            }
            resultWidthDp = result[0]
            resultHeightDp = result[1]
            resultSmallestWidthDp = result[2]
            resultDensityDpi = result[3]
        }
        val elapsedRealtimeMillis =
            parseBase36Long(parts[elapsedIndex])
        if (elapsedRealtimeMillis == null || elapsedRealtimeMillis < 0) {
            return ParseResult.miss("malformed")
        }
        val ageMillis = nowElapsedRealtimeMillis - elapsedRealtimeMillis
        if (ageMillis < 0 || (!allowStale && ageMillis > MAX_AGE_MILLIS)) {
            return ParseResult.miss("stale")
        }
        val record = MarkerRecord(
            parts[1],
            parts[2],
            parts[3],
            effectiveSmallestWidthDp,
            parts[5],
            resultWidthDp,
            resultHeightDp,
            resultSmallestWidthDp,
            resultDensityDpi,
            provenance,
            elapsedRealtimeMillis,
            scope,
        )
        return ParseResult.matched(record, ageMillis)
    }

    @JvmStatic
    fun targetFingerprintForAbsoluteDp(targetSmallestWidthDp: Int): String {
        return "a" + toBase36(targetSmallestWidthDp)
    }

    @JvmStatic
    fun targetFingerprintForSpec(spec: ViewportTargetSpec?): String {
        return if (spec != null) spec.fingerprint() else "off"
    }

    @JvmStatic
    fun configurationSignature(
        widthDp: Int,
        heightDp: Int,
        smallestWidthDp: Int,
        densityDpi: Int,
        scope: String?
    ): String {
        return signature(widthDp, heightDp, smallestWidthDp, densityDpi, scope)
    }

    @JvmStatic
    fun publish(packageName: String?, record: MarkerRecord?): Boolean =
        publish(packageName, record, currentUserId())

    @JvmStatic
    fun publish(packageName: String?, record: MarkerRecord?, userId: Int): Boolean {
        if (packageName == null || packageName.isBlank() || record == null) {
            return false
        }
        val value = encode(record)
        if (value.length > MAX_SYSTEM_PROPERTY_VALUE_LENGTH) {
            DpisLog.i(
                ("DPIS_VIEWPORT_MARKER publish skip: reason=too-long"
                        + ", package=" + packageName
                        + ", length=" + value.length)
            )
            return false
        }
        val propertyName = propertyNameForPackage(packageName, userId)
        PROCESS_LOCAL_MARKERS.put(propertyName, value)
        PARSED_MARKERS.keys.removeIf { it.packageName == packageName && it.userId == userId }
        val systemPropertyWritten = setSystemProperty(propertyName, value)
        if (!systemPropertyWritten) {
            DpisLog.i(
                ("DPIS_VIEWPORT_MARKER publish using process-local fallback"
                        + ", package=" + packageName
                        + ", property=" + propertyName)
            )
        }
        RuntimeHotPathEvents.event(
            packageName,
            "viewport",
            "viewport_marker_publish",
            "marker_published",
            "plane=${if (record.provenance == PROVENANCE_SYSTEM_SERVER) "system_server" else "app_process"}, " +
                "publishAttempted=true, publishResult=${if (systemPropertyWritten) "system_property" else "process_local"}, " +
                "publishReason=${if (systemPropertyWritten) "property_write_succeeded" else "property_write_unavailable"}, " +
                "targetFp=${record.targetFingerprint}, sourceSig=${record.sourceSignature}, " +
                "resultSig=${record.resultSignature}, scope=${record.scope}, userId=$userId",
            if (record.provenance == PROVENANCE_SYSTEM_SERVER) {
                "system_server"
            } else {
                "app_process"
            },
        )
        // A new marker changes ownership and result provenance. Invalidate the
        // app-process metrics reuse before the next Resources callback so a
        // cached inset/fullscreen projection cannot cross the marker boundary.
        ResourcesMetricsReadReuse.bump()
        return true
    }

    /**
     * Publishes the result of a display-scoped relative mutation so later
     * resource callbacks cannot derive another scale from the transformed
     * configuration.
     */
    @JvmStatic
    fun publishRelativeResultIfChanged(
        packageName: String?,
        targetResolution: ViewportTargetResolution?,
        source: ViewportSourceSnapshot?,
        result: ViewportOverride.Result?,
        windowScoped: Boolean,
    ): Boolean {
        if (packageName.isNullOrBlank()
            || targetResolution == null
            || !targetResolution.spec.isRelativeScale
            || source == null
            || source.scope == ViewportSourceSnapshot.SCOPE_WINDOW
            || windowScoped
            || result == null
            || result.densityDpi <= 0
        ) {
            return false
        }
        val now = RuntimeClock.crossProcessMarkerMillis()
        val existing = read(packageName, targetResolution.spec.fingerprint(), now)
        if (existing.hit &&
            existing.record != null &&
            existing.record.scope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
            source.sourceSignature() == existing.record.resultSignature
        ) {
            return false
        }
        val record = createRecord(
            packageName,
            targetResolution.spec,
            result.smallestWidthDp,
            source,
            result,
            ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
            now,
        ) ?: return false
        return !(existing.hit && existing.record != null
                // Different ResourcesImpl instances can report different source
                // configurations while converging on the same shared result. The
                // marker protects the result, so republishing for each source
                // signature only adds property and logging work.
                && existing.record.resultSignature == record.resultSignature
                && existing.record.effectiveSmallestWidthDp == record.effectiveSmallestWidthDp) && publish(packageName, record)
        // Different ResourcesImpl instances can report different source
        // configurations while converging on the same shared result. The
        // marker protects the result, so republishing for each source
        // signature only adds property and logging work.
    }

    @JvmStatic
    fun publishSystemServerRecord(
        packageName: String?,
        targetSpec: ViewportTargetSpec?,
        source: ConfigurationLike?,
        result: ConfigurationLike?,
        scope: String?,
        elapsedRealtimeMillis: Long,
    ): Boolean = publishSystemServerRecord(
        packageName,
        targetSpec,
        source,
        result,
        scope,
        elapsedRealtimeMillis,
        currentUserId(),
    )

    @JvmStatic
    fun publishSystemServerRecord(
        packageName: String?,
        targetSpec: ViewportTargetSpec?,
        source: ConfigurationLike?,
        result: ConfigurationLike?,
        scope: String?,
        elapsedRealtimeMillis: Long,
        userId: Int,
    ): Boolean {
        if (packageName == null || packageName.isBlank()
            || targetSpec == null || !targetSpec.isEnabled || source == null || result == null
        ) {
            return false
        }
        val record = MarkerRecord(
            packageCheck(packageName),
            targetFingerprintForSpec(targetSpec),
            configurationSignature(
                source.widthDp(),
                source.heightDp(),
                source.smallestWidthDp(),
                source.densityDpi(),
                scope
            ),
            max(1, result.smallestWidthDp()),
            configurationSignature(
                result.widthDp(),
                result.heightDp(),
                result.smallestWidthDp(),
                result.densityDpi(),
                scope
            ),
            result.widthDp(),
            result.heightDp(),
            result.smallestWidthDp(),
            result.densityDpi(),
            PROVENANCE_SYSTEM_SERVER,
            max(0L, elapsedRealtimeMillis),
            scope,
        )
        return publish(packageName, record, userId)
    }

    @JvmStatic
    fun isCurrentMarker(packageName: String?, record: MarkerRecord?): Boolean {
        if (packageName == null || packageName.isBlank() || record == null) {
            return false
        }
        val current = readSystemProperty(propertyNameForPackage(packageName), "")
        return encode(record) == current
    }

    @JvmStatic
    fun read(
        packageName: String?,
        expectedTargetFingerprint: String?,
        nowElapsedRealtimeMillis: Long,
    ): ParseResult = read(
        packageName,
        expectedTargetFingerprint,
        nowElapsedRealtimeMillis,
        currentUserId(),
    )

    @JvmStatic
    fun read(
        packageName: String?,
        expectedTargetFingerprint: String?,
        nowElapsedRealtimeMillis: Long,
        userId: Int,
    ): ParseResult {
        if (packageName == null || packageName.isBlank()) {
            return ParseResult.miss("empty-package")
        }
        val raw = readSystemProperty(propertyNameForPackage(packageName, userId), "")
        val key = MarkerCacheKey(packageName, userId, expectedTargetFingerprint, raw)
        val cached = PARSED_MARKERS[key]
        if (cached != null) {
            if (cached.record != null &&
                nowElapsedRealtimeMillis - cached.record.elapsedRealtimeMillis in 0..MAX_AGE_MILLIS
            ) {
                return ParseResult.matched(cached.record, nowElapsedRealtimeMillis - cached.record.elapsedRealtimeMillis)
            }
            // A miss from the system property must still fall through to the
            // process-local marker fallback. Do not let a cached empty property
            // hide a marker published by the same process.
            PARSED_MARKERS.remove(key, cached)
        }
        val result = parse(packageName, expectedTargetFingerprint, raw, nowElapsedRealtimeMillis)
        if (result.record != null) {
            PARSED_MARKERS[key] = CachedMarker(
                result.record,
                null,
                nowElapsedRealtimeMillis,
            )
        }
        if (result.hit) {
            return result
        }
        val localResult = readProcessLocal(
            packageName, expectedTargetFingerprint, nowElapsedRealtimeMillis, false, userId
        )
        return if (localResult.hit) localResult else result
    }

    @JvmStatic
    fun readAllowingStale(
        packageName: String?,
        expectedTargetFingerprint: String?,
        nowElapsedRealtimeMillis: Long,
    ): ParseResult = readAllowingStale(
        packageName,
        expectedTargetFingerprint,
        nowElapsedRealtimeMillis,
        currentUserId(),
    )

    @JvmStatic
    fun readAllowingStale(
        packageName: String?,
        expectedTargetFingerprint: String?,
        nowElapsedRealtimeMillis: Long,
        userId: Int,
    ): ParseResult {
        if (packageName == null || packageName.isBlank()) {
            return ParseResult.miss("empty-package")
        }
        val raw = readSystemProperty(propertyNameForPackage(packageName, userId), "")
        val result = parseAllowingStale(
            packageName, expectedTargetFingerprint, raw, nowElapsedRealtimeMillis
        )
        if (result.hit) {
            return result
        }
        val localResult = readProcessLocal(
            packageName, expectedTargetFingerprint, nowElapsedRealtimeMillis, true, userId
        )
        return if (localResult.hit) localResult else result
    }

    private fun readProcessLocal(
        packageName: String?,
        expectedTargetFingerprint: String?,
        nowElapsedRealtimeMillis: Long,
        allowStale: Boolean,
        userId: Int,
    ): ParseResult {
        val raw = PROCESS_LOCAL_MARKERS.get(propertyNameForPackage(packageName, userId))
        return if (allowStale)
            parseAllowingStale(
                packageName,
                expectedTargetFingerprint,
                raw,
                nowElapsedRealtimeMillis
            )
        else
            parse(packageName, expectedTargetFingerprint, raw, nowElapsedRealtimeMillis)
    }

    private data class MarkerCacheKey(
        val packageName: String,
        val userId: Int,
        val targetFingerprint: String?,
        val raw: String?,
    )

    private data class CachedMarker(
        val record: MarkerRecord?,
        val reason: String?,
        val cachedAtMillis: Long,
    )

    private fun setSystemProperty(key: String?, value: String?): Boolean {
        try {
            SYSTEM_PROPERTY_SET_METHOD?.invoke(null, key, value) ?: return false
            return true
        } catch (throwable: Throwable) {
            // Marker publication has a process-local fallback. When property
            // writes fail in ordinary app processes, the follow-up fallback log
            // is enough evidence without escalating to an error-level stack.
            return false
        }
    }

    private fun readSystemProperty(key: String?, fallback: String?): String? {
        try {
            val value = SYSTEM_PROPERTY_GET_METHOD?.invoke(null, key, fallback)
            return if (value is String) value else fallback
        } catch (ignored: Throwable) {
            return fallback
        }
    }

    private fun encodeResult(record: MarkerRecord): String {
        return (toBase36(record.resultWidthDp)
                + "." + toBase36(record.resultHeightDp)
                + "." + toBase36(record.resultSmallestWidthDp)
                + "." + toBase36(record.resultDensityDpi))
    }

    private fun parseResult(value: String?): IntArray? {
        if (value == null) {
            return null
        }
        val parts = value.split('.')
        if (parts.size != 4) {
            return null
        }
        val result = IntArray(4)
        for (i in parts.indices) {
            val parsed = parseBase36Int(parts[i])
            if (parsed == null || parsed < 0) {
                return null
            }
            result[i] = parsed
        }
        return result
    }

    private fun signature(
        widthDp: Int,
        heightDp: Int,
        smallestWidthDp: Int,
        densityDpi: Int,
        scope: String? = ""
    ): String {
        return shortHash(
            (widthDp.toString() + "x" + heightDp + "s" + smallestWidthDp
                    + "d" + densityDpi + "@" + safeString(scope))
        )
    }

    private fun packageCheck(packageName: String?): String {
        return shortHash(safeString(packageName))
    }

    private fun shortHash(value: String?): String {
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = digest.digest(safeString(value).toByteArray(StandardCharsets.UTF_8))
            val builder = StringBuilder(HASH_HEX_LENGTH)
            for (b in bytes) {
                if (builder.length >= HASH_HEX_LENGTH) {
                    break
                }
                builder.append(String.format(Locale.US, "%02x", b))
            }
            return builder.substring(0, HASH_HEX_LENGTH)
        } catch (ignored: NoSuchAlgorithmException) {
            return String.format(Locale.US, "%08x", safeString(value).hashCode())
        }
    }

    private fun encodeScope(scope: String?): String = when (scope) {
        ViewportSourceSnapshot.SCOPE_DISPLAY -> "d"
        ViewportSourceSnapshot.SCOPE_WINDOW -> "w"
        else -> "u"
    }

    private fun decodeScope(value: String?): String? = when (value) {
        "d" -> ViewportSourceSnapshot.SCOPE_DISPLAY
        "w" -> ViewportSourceSnapshot.SCOPE_WINDOW
        else -> null
    }

    private fun normalizeProvenance(provenance: String?): String {
        return if (PROVENANCE_APP_PROCESS == provenance)
            PROVENANCE_APP_PROCESS
        else
            PROVENANCE_SYSTEM_SERVER
    }

    private fun parseProvenance(provenance: String?): String? {
        if (PROVENANCE_APP_PROCESS == provenance) {
            return PROVENANCE_APP_PROCESS
        }
        if (PROVENANCE_SYSTEM_SERVER == provenance) {
            return PROVENANCE_SYSTEM_SERVER
        }
        return null
    }

    private fun toBase36(value: Int): String {
        return max(0, value).toString(36)
    }

    private fun toBase36(value: Long): String {
        return max(0L, value).toString(36)
    }

    private fun parseBase36Int(value: String): Int? {
        try {
            return value.toInt(36)
        } catch (ignored: RuntimeException) {
            return null
        }
    }

    private fun parseBase36Long(value: String): Long? {
        try {
            return value.toLong(36)
        } catch (ignored: RuntimeException) {
            return null
        }
    }

    private fun currentUserId(): Int = runCatching {
        Process.myUid() / PER_USER_RANGE
    }.getOrDefault(0)

    private const val PER_USER_RANGE = 100000

    private fun safeString(value: String?): String {
        return if (value == null) "" else value
    }

    class MarkerRecord(
        @JvmField val packageHash: String?,
        @JvmField val targetFingerprint: String?,
        @JvmField val sourceSignature: String?,
        @JvmField val effectiveSmallestWidthDp: Int,
        @JvmField val resultSignature: String?,
        @JvmField val resultWidthDp: Int,
        @JvmField val resultHeightDp: Int,
        @JvmField val resultSmallestWidthDp: Int,
        @JvmField val resultDensityDpi: Int,
        @JvmField val provenance: String?,
        @JvmField val elapsedRealtimeMillis: Long,
        @JvmField val scope: String? = ViewportSourceSnapshot.SCOPE_DISPLAY,
    ) {
        constructor(
            packageHash: String?,
            targetFingerprint: String?,
            sourceSignature: String?,
            effectiveSmallestWidthDp: Int,
            resultSignature: String?,
            provenance: String?,
            elapsedRealtimeMillis: Long
        ) : this(
            packageHash,
            targetFingerprint,
            sourceSignature,
            effectiveSmallestWidthDp,
            resultSignature,
            0,
            0,
            0,
            0,
            provenance,
            elapsedRealtimeMillis,
            ViewportSourceSnapshot.SCOPE_DISPLAY,
        )
    }

    interface ConfigurationLike {
        fun widthDp(): Int

        fun heightDp(): Int

        fun smallestWidthDp(): Int

        fun densityDpi(): Int
    }

    class ParseResult private constructor(
        @JvmField val hit: Boolean,
        @JvmField val record: MarkerRecord?,
        @JvmField val reason: String?,
        @JvmField val ageMillis: Long
    ) {
        companion object {
            @JvmStatic
            fun matched(record: MarkerRecord?, ageMillis: Long): ParseResult {
                return ParseResult(true, record, "hit", ageMillis)
            }

            @JvmStatic
            fun hit(record: MarkerRecord?, ageMillis: Long): ParseResult {
                return matched(record, ageMillis)
            }

            @JvmStatic
            fun miss(reason: String?): ParseResult {
                return ParseResult(false, null, reason, -1L)
            }
        }
    }
}
