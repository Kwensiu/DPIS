package io.github.kwensiu.dpis.runtime.font

import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.HookBuilder
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.Hooker
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilities
import java.lang.reflect.Method

internal data class X5ZoomApplication(
    val settings: Any,
    val setter: Method,
    val hookId: String,
    val detail: String,
    val logKey: String,
    val logMessage: String,
)

internal data class X5WebViewFontHookContext(
    val xposed: HookBackend,
    val packageName: String?,
    val targetZoom: Int,
    val apiCapabilities: HookCapabilities,
    val internalUpdate: ThreadLocal<Boolean?>,
    val logIfChanged: (String?, String) -> Unit,
    val bridgeLog: (HookBackend?, String?) -> Unit,
    val buildFontLogKey: (String?, String?) -> String,
)

internal object X5WebViewFontHookInstaller {
    private const val WEBVIEW_CLASS = "com.tencent.smtt.sdk.WebView"
    private const val WEBSETTINGS_CLASS = "com.tencent.smtt.sdk.WebSettings"
    private const val GET_SETTINGS_HOOK_ID = "x5_webview_get_settings"
    private const val SET_TEXT_ZOOM_HOOK_ID = "x5_websettings_set_text_zoom"
    private const val TEXT_ZOOM_EVENT = "x5_webview_text_zoom"

    fun install(context: X5WebViewFontHookContext) {
        val loader = Thread.currentThread().contextClassLoader
        val webViewClass = findClassOptional(WEBVIEW_CLASS, loader) ?: return
        val webSettingsClass = findClassOptional(WEBSETTINGS_CLASS, loader) ?: return
        val getterInstalled = installGetterHook(context, webViewClass, webSettingsClass)
        val setterInstalled = installSetterHook(context, webSettingsClass)
        if (getterInstalled && setterInstalled) {
            context.logIfChanged(
                context.buildFontLogKey(context.packageName, "x5-ready"),
                "DPIS_FONT X5 font hook ready",
            )
        }
    }

    private fun installGetterHook(
        context: X5WebViewFontHookContext,
        webViewClass: Class<*>,
        webSettingsClass: Class<*>,
    ): Boolean =
        try {
            val getSettings = webViewClass.getDeclaredMethod("getSettings")
            val getTextZoom = webSettingsClass.findMethodOrNull("getTextZoom")
            context.apiCapabilities
                .applyStableHookId<HookBuilder>(
                    context.xposed
                        .hook(getSettings)
                        .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
                    GET_SETTINGS_HOOK_ID,
                ).intercept(
                    Hooker { chain ->
                        val result = chain.proceed()
                        val settings = result ?: return@Hooker result
                        if (context.internalUpdate.get() == true ||
                            !webSettingsClass.isInstance(settings) ||
                            readTextZoom(getTextZoom, settings) == context.targetZoom
                        ) {
                            return@Hooker result
                        }
                        applyZoom(
                            context,
                            X5ZoomApplication(
                                settings = settings,
                                setter =
                                    webSettingsClass.getMethod(
                                        "setTextZoom",
                                        Int::class.javaPrimitiveType,
                                    ),
                                hookId = GET_SETTINGS_HOOK_ID,
                                detail = "textZoom=${context.targetZoom}, settings=${settings.javaClass.name}",
                                logKey = "x5-webview-getsettings",
                                logMessage =
                                    "DPIS_FONT X5 WebView getSettings override: " +
                                        "textZoom=${context.targetZoom}",
                            ),
                        )
                        result
                    },
                )
            true
        } catch (_: ReflectiveOperationException) {
            false
        } catch (_: RuntimeException) {
            false
        } catch (_: LinkageError) {
            false
        }

    private fun installSetterHook(
        context: X5WebViewFontHookContext,
        webSettingsClass: Class<*>,
    ): Boolean =
        try {
            val setTextZoom =
                webSettingsClass.getDeclaredMethod(
                    "setTextZoom",
                    Int::class.javaPrimitiveType,
                )
            context.apiCapabilities
                .applyStableHookId<HookBuilder>(
                    context.xposed
                        .hook(setTextZoom)
                        .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
                    SET_TEXT_ZOOM_HOOK_ID,
                ).intercept(
                    Hooker { chain ->
                        val result = chain.proceed()
                        val settings = chain.thisObject ?: return@Hooker result
                        val incomingZoom = chain.getArg(0) as? Int ?: return@Hooker result
                        if (context.internalUpdate.get() == true ||
                            !webSettingsClass.isInstance(settings) || incomingZoom == context.targetZoom
                        ) {
                            return@Hooker result
                        }
                        applyZoom(
                            context,
                            X5ZoomApplication(
                                settings = settings,
                                setter = setTextZoom,
                                hookId = SET_TEXT_ZOOM_HOOK_ID,
                                detail =
                                    "in=$incomingZoom, out=${context.targetZoom}, " +
                                        "settings=${settings.javaClass.name}",
                                logKey = "x5-websettings-settextzoom",
                                logMessage =
                                    "DPIS_FONT X5 WebSettings setTextZoom override: " +
                                        "in=$incomingZoom, out=${context.targetZoom}",
                            ),
                        )
                        result
                    },
                )
            true
        } catch (_: ReflectiveOperationException) {
            false
        } catch (_: RuntimeException) {
            false
        } catch (_: LinkageError) {
            false
        }

    private fun applyZoom(
        context: X5WebViewFontHookContext,
        application: X5ZoomApplication,
    ) {
        val packageName = context.packageName
        RuntimeHotPathEvents.begin(packageName, TEXT_ZOOM_EVENT, application.detail)
        context.internalUpdate.set(true)
        try {
            application.setter.invoke(application.settings, context.targetZoom)
            RuntimeHotPathEvents.applied(packageName, TEXT_ZOOM_EVENT, application.detail)
        } finally {
            context.internalUpdate.remove()
            RuntimeHotPathEvents.end(packageName, TEXT_ZOOM_EVENT, application.detail)
        }
        context.logIfChanged(
            context.buildFontLogKey(packageName, application.logKey),
            application.logMessage,
        )
        context.bridgeLog(
            context.xposed,
            "DPIS_FONT X5 WebSettings setTextZoom override applied: package=$packageName, " +
                "hookId=${application.hookId}, ${application.detail}",
        )
    }

    private fun Class<*>.findMethodOrNull(name: String): Method? =
        try {
            getMethod(name)
        } catch (_: NoSuchMethodException) {
            null
        }

    private fun readTextZoom(
        method: Method?,
        settings: Any,
    ): Any? =
        try {
            method?.invoke(settings)
        } catch (_: ReflectiveOperationException) {
            null
        }

    internal fun findClassOptional(
        className: String,
        classLoader: ClassLoader?,
        defaultLookup: (String) -> Class<*> = { Class.forName(it) },
    ): Class<*>? {
        if (classLoader != null) {
            try {
                return Class.forName(className, false, classLoader)
            } catch (_: ClassNotFoundException) {
                // Try the default loader below.
            } catch (_: LinkageError) {
                return null
            }
        }
        return try {
            defaultLookup(className)
        } catch (_: ClassNotFoundException) {
            null
        } catch (_: LinkageError) {
            null
        }
    }
}
