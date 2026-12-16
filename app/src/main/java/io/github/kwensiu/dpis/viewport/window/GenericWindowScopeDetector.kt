package io.github.kwensiu.dpis.viewport.window

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Rect
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import java.lang.reflect.Field
import java.lang.reflect.Method
import kotlin.concurrent.Volatile
import kotlin.math.min

/** Detects window scope using platform Configuration data available to app processes. */
object GenericWindowScopeDetector : WindowScopeDetector {
    private const val WINDOW_AREA_RATIO_THRESHOLD = 0.85f
    private const val WINDOW_SHORT_SIDE_RATIO_THRESHOLD = 0.90f

    @Volatile
    private var windowConfigurationField: Field? = null

    @Volatile
    private var windowConfigurationClass: Class<*>? = null

    @Volatile
    private var methods: Map<String, Method> = emptyMap()

    override fun detect(input: WindowScopeInput): WindowScopeDecision? {
        val windowConfiguration = readWindowConfiguration(input.configuration) ?: return null
        val maxBounds = readRect(windowConfiguration, "getMaxBounds")
        if (input.actualWindowBounds != null && maxBounds != null) {
            if (input.actualWindowBounds.width() == maxBounds.width() &&
                input.actualWindowBounds.height() == maxBounds.height()
            ) {
                return WindowScopeDecision(
                    kind = WindowScopeKind.DISPLAY,
                    evidence = WindowScopeEvidence.PLATFORM_MAX_BOUNDS,
                    mode = WindowMode.FULLSCREEN,
                )
            }
            if (isWindowBounds(input.actualWindowBounds, maxBounds)) {
                return WindowScopeDecision(
                    kind = WindowScopeKind.WINDOW,
                    evidence = WindowScopeEvidence.ACTUAL_WINDOW_BOUNDS,
                )
            }
        }
        if (isWindowBounds(input.actualWindowBounds, maxBounds)) {
            return WindowScopeDecision(
                kind = WindowScopeKind.WINDOW,
                evidence = WindowScopeEvidence.ACTUAL_WINDOW_BOUNDS,
            )
        }
        val windowingMode = readInt(windowConfiguration, "getWindowingMode")
        if (windowingMode != null && windowingMode > 1) {
            return WindowScopeDecision(
                kind = WindowScopeKind.WINDOW,
                evidence = WindowScopeEvidence.PLATFORM_WINDOWING_MODE,
                mode = if (windowingMode == 5) WindowMode.FREEFORM else WindowMode.SPLIT_SCREEN,
            )
        }
        val bounds = readRect(windowConfiguration, "getBounds")
        val appBounds = readRect(windowConfiguration, "getAppBounds")
        if (isWindowBounds(bounds, maxBounds) || isWindowBounds(appBounds, maxBounds)) {
            return WindowScopeDecision(
                kind = WindowScopeKind.WINDOW,
                evidence = WindowScopeEvidence.PLATFORM_BOUNDS,
            )
        }
        return WindowScopeDecision(
            kind = WindowScopeKind.DISPLAY,
            mode = WindowMode.FULLSCREEN,
        )
    }

    @JvmStatic
    fun isWindowBounds(bounds: Rect?, maxBounds: Rect?): Boolean {
        return !(bounds == null || maxBounds == null || bounds.isEmpty || maxBounds.isEmpty) && isWindowBounds(bounds.width(), bounds.height(), maxBounds.width(), maxBounds.height())
    }

    @JvmStatic
    fun isWindowBounds(
        boundsWidth: Int,
        boundsHeight: Int,
        maxWidth: Int,
        maxHeight: Int,
    ): Boolean {
        if (boundsWidth <= 0 || boundsHeight <= 0 || maxWidth <= 0 || maxHeight <= 0
            || boundsWidth > maxWidth || boundsHeight > maxHeight
        ) {
            return false
        }
        val boundsShort = min(boundsWidth, boundsHeight)
        val maxShort = min(maxWidth, maxHeight)
        val boundsArea = boundsWidth.toLong() * boundsHeight.toLong()
        val maxArea = maxWidth.toLong() * maxHeight.toLong()
        return boundsShort < (maxShort * WINDOW_SHORT_SIDE_RATIO_THRESHOLD).toInt()
                || boundsArea < (maxArea * WINDOW_AREA_RATIO_THRESHOLD).toLong()
    }

    @JvmStatic
    fun resetReflectionCacheForTest() {
        windowConfigurationField = null
        windowConfigurationClass = null
        methods = emptyMap()
    }

    // The app process has no public windowing-mode field, so the module reads
    // the hidden Configuration.windowConfiguration.
    @SuppressLint("BlockedPrivateApi")
    private fun readWindowConfiguration(config: Configuration?): Any? {
        if (config == null) {
            recordWindowConfigurationMiss("null_configuration", config)
            return null
        }
        var field = windowConfigurationField
        if (field == null) {
            field = try {
                Configuration::class.java.getDeclaredField("windowConfiguration").also {
                    it.isAccessible = true
                }
            } catch (exception: ReflectiveOperationException) {
                recordWindowConfigurationMiss(
                    "field_unavailable/" + exception.javaClass.simpleName,
                    config
                )
                return null
            } catch (exception: RuntimeException) {
                recordWindowConfigurationMiss(
                    "field_inaccessible/" + exception.javaClass.simpleName,
                    config
                )
                return null
            }
            windowConfigurationField = field
        }
        var value: Any? = null
        try {
            value = field.get(config)
        } catch (exception: ReflectiveOperationException) {
            recordWindowConfigurationMiss("read_failed/" + exception.javaClass.simpleName, config)
            return null
        } catch (exception: RuntimeException) {
            recordWindowConfigurationMiss("read_failed/" + exception.javaClass.simpleName, config)
            return null
        }
        if (value == null) {
            recordWindowConfigurationMiss("field_value_null", config)
        }
        return value
    }

    /**
     * Separates the three reasons window scope evidence disappears: the hidden field is
     * absent, the read throws, or the field exists but a synthesized Configuration leaves
     * it null. countRouteOnce keeps this off the hot path.
     */
    private fun recordWindowConfigurationMiss(reason: String, config: Configuration?) {
        RuntimeHotPathEvents.countRouteOnce(
            "viewport.window_scope",
            reason,
            "window_scope_miss",
            "config=" + (config?.let { describeConfigurationForEvidence(it) } ?: "none"),
        )
    }

    private fun describeConfigurationForEvidence(config: Configuration): String =
        config.screenWidthDp.toString() + "x" + config.screenHeightDp +
                "/sw" + config.smallestScreenWidthDp +
                "@" + config.densityDpi + ",orientation=" + config.orientation

    private fun method(target: Any, name: String): Method? {
        val clazz = target.javaClass
        methods[name]?.takeIf { windowConfigurationClass == clazz }?.let { return it }
        return try {
            clazz.getDeclaredMethod(name).also {
                it.isAccessible = true
                windowConfigurationClass = clazz
                methods = methods + (name to it)
            }
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun readInt(target: Any, name: String): Int? = invoke(target, name) as? Int

    private fun readRect(target: Any, name: String): Rect? = invoke(target, name) as? Rect

    private fun invoke(target: Any, name: String): Any? {
        return try {
            method(target, name)?.invoke(target)
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

}
