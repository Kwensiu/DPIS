package com.dpis.module.runtime.font

import android.util.Log
import android.webkit.WebSettings
import com.dpis.module.BuildConfig
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.diagnostics.RuntimeEvents
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.runtime.ProcessScopedInstallGate
import com.dpis.module.runtime.hooks.HookBackend
import com.dpis.module.runtime.hooks.HookBackend.HookBuilder
import com.dpis.module.runtime.hooks.HookBackend.Hooker
import com.dpis.module.runtime.hooks.HookCapabilities
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Supplier
import kotlin.concurrent.Volatile

internal data class WebSettingsTextZoomTarget(
    @Volatile var packageName: String?,
    @Volatile var zoom: Int,
)

internal data class AndroidWebSettingsSetterRegistration(
    val packageName: String?,
    val settingsClass: Class<*>,
    val method: Method,
    val targetZoom: Int,
    val hookId: String,
    val xposed: HookBackend,
    val apiCapabilities: HookCapabilities,
)

internal fun androidSetterHookId(method: Method): String {
    if (method == BASE_WEBSETTINGS_SET_TEXT_ZOOM_METHOD) {
        return "websettings_set_text_zoom"
    }

    val signature =
        buildString {
            append(method.declaringClass.name)
            append('#')
            append(method.name)
            append('(')
            append(method.parameterTypes.joinToString(",") { it.name })
            append("):")
            append(method.returnType.name)
        }
    return "websettings_set_text_zoom_${encodeHookId(signature)}"
}

private const val HOOK_ID_ESCAPE_WIDTH = 4
private const val HOOK_ID_HEX_RADIX = 16
private val BASE_WEBSETTINGS_SET_TEXT_ZOOM_METHOD by lazy(LazyThreadSafetyMode.PUBLICATION) {
    WebSettings::class.java.getMethod("setTextZoom", Int::class.javaPrimitiveType)
}

private fun encodeHookId(value: String): String =
    buildString {
        value.forEach { character ->
            if (character in 'a'..'z' || character in 'A'..'Z' || character in '0'..'9') {
                append(character)
            } else {
                append('_')
                append(character.code.toString(HOOK_ID_HEX_RADIX).padStart(HOOK_ID_ESCAPE_WIDTH, '0'))
                append('_')
            }
        }
    }

internal class AndroidWebSettingsSetterHookRegistry {
    private val registrations = HashMap<Method, WebSettingsTextZoomTarget>()

    @Synchronized
    fun installOrUpdate(
        registration: AndroidWebSettingsSetterRegistration,
        hookerFactory: (WebSettingsTextZoomTarget) -> Hooker,
    ): Boolean {
        registrations[registration.method]?.let { existing ->
            existing.packageName = registration.packageName
            existing.zoom = registration.targetZoom
            return false
        }

        val target = WebSettingsTextZoomTarget(registration.packageName, registration.targetZoom)
        val builder =
            registration.apiCapabilities.applyStableHookId(
                registration.xposed
                    .hook(registration.method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
                registration.hookId,
            )
        builder.intercept(hookerFactory(target))
        registrations[registration.method] = target
        return true
    }

    @Synchronized
    fun resetForHotReload() {
        registrations.clear()
    }

    @get:Synchronized
    val registeredMethodCount: Int
        get() = registrations.size
}

internal fun createWebSettingsTextZoomHooker(
    target: WebSettingsTextZoomTarget,
    updateGuard: ThreadLocal<Boolean?>,
    acceptsReceiver: (Any) -> Boolean,
    applyTarget: (receiver: Any, incomingZoom: Int, targetZoom: Int) -> Unit,
): Hooker =
    Hooker { chain ->
        val result = chain.proceed()
        if (true == updateGuard.get()) return@Hooker result
        val receiver = chain.thisObject ?: return@Hooker result
        if (!acceptsReceiver(receiver)) return@Hooker result
        val incomingZoom = chain.getArg(0) as? Int ?: return@Hooker result
        val targetZoom = target.zoom
        if (incomingZoom == targetZoom) return@Hooker result
        updateGuard.set(true)
        try {
            applyTarget(receiver, incomingZoom, targetZoom)
        } finally {
            updateGuard.remove()
        }
        result
    }

private val LAST_WEBVIEW_MESSAGES = ConcurrentHashMap<String, String>()

private fun logWebViewMessage(
    key: String?,
    message: String,
) {
    val safeKey = key ?: "unknown:font:unknown"
    if (LAST_WEBVIEW_MESSAGES.put(safeKey, message) != message) DpisLog.i(message)
}

private fun bridgeWebViewLog(
    xposed: HookBackend?,
    message: String?,
) {
    if (xposed == null || (!BuildConfig.DEBUG && !DpisLog.isLoggingEnabled())) return
    try {
        xposed.log(Log.INFO, DpisLog.TAG, "DPIS $message")
    } catch (_: RuntimeException) {
        // Bridge evidence must not affect target app behavior.
    }
}

private fun webViewFontLogKey(
    packageName: String?,
    suffix: String?,
): String = "${packageName ?: "unknown"}:font:$suffix"

private data class AndroidWebViewHookContext(
    val xposed: HookBackend,
    val packageName: String,
    val targetZoom: Int,
    val apiCapabilities: HookCapabilities,
    val internalUpdate: ThreadLocal<Boolean?>,
)

private fun installAndroidWebViewGetterHook(
    context: AndroidWebViewHookContext,
    bootClassLoader: ClassLoader?,
    installInstanceHook: (HookBackend, String?, WebSettings, Int, HookCapabilities) -> Unit,
) {
    val webViewClass = Class.forName("android.webkit.WebView", false, bootClassLoader)
    val getSettings = webViewClass.getDeclaredMethod("getSettings")
    context.apiCapabilities
        .applyStableHookId<HookBuilder>(
            context.xposed
                .hook(getSettings)
                .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
            "webview_get_settings",
        ).intercept(
            Hooker { chain ->
                val result = chain.proceed()
                val settings = result as? WebSettings ?: return@Hooker result
                installInstanceHook(
                    context.xposed,
                    context.packageName,
                    settings,
                    context.targetZoom,
                    context.apiCapabilities,
                )
                if (context.internalUpdate.get() == true || settings.textZoom == context.targetZoom) {
                    return@Hooker result
                }
                val detail = "textZoom=${context.targetZoom}, settings=${settings.javaClass.name}"
                RuntimeHotPathEvents.begin(context.packageName, "webview_text_zoom", detail)
                context.internalUpdate.set(true)
                try {
                    settings.textZoom = context.targetZoom
                    RuntimeHotPathEvents.applied(context.packageName, "webview_text_zoom", detail)
                } finally {
                    context.internalUpdate.remove()
                    RuntimeHotPathEvents.end(context.packageName, "webview_text_zoom", detail)
                }
                logWebViewMessage(
                    webViewFontLogKey(context.packageName, "webview-getsettings"),
                    "DPIS_FONT WebView getSettings override: textZoom=${context.targetZoom}",
                )
                bridgeWebViewLog(
                    context.xposed,
                    "DPIS_FONT WebView getSettings override applied: " +
                        "package=${context.packageName}, hookId=webview_get_settings, " +
                        "textZoom=${context.targetZoom}",
                )
                result
            },
        )
}

object WebViewFontHookInstaller {
    private const val MIN_TEXT_ZOOM_PERCENT = 50
    private const val MAX_TEXT_ZOOM_PERCENT = 500
    private const val HOOK_ID_WEBVIEW_GET_SETTINGS = "webview_get_settings"
    private const val HOOK_ID_WEBSETTINGS_SET_TEXT_ZOOM = "websettings_set_text_zoom"

    @Volatile
    private var installedPid = -1
    private val androidSetterHooks = AndroidWebSettingsSetterHookRegistry()
    private val INTERNAL_UPDATE: ThreadLocal<Boolean?> =
        ThreadLocal.withInitial<Boolean?>(Supplier { false })

    @JvmStatic
    fun resetForHotReload() {
        installedPid = -1
        androidSetterHooks.resetForHotReload()
    }

    @Throws(ReflectiveOperationException::class)
    @JvmStatic
    fun install(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore?,
        apiCapabilities: HookCapabilities,
    ) {
        synchronized(WebViewFontHookInstaller::class.java) {
            if (!ProcessScopedInstallGate.isInstalledForCurrentProcess(installedPid)) {
                packageName?.let { targetPackage ->
                    resolveTargetTextZoom(store, targetPackage)?.let { targetZoom ->
                        installResolvedHooks(
                            xposed,
                            targetPackage,
                            targetZoom,
                            apiCapabilities,
                        )
                    }
                }
            }
        }
    }

    private fun installResolvedHooks(
        xposed: HookBackend,
        packageName: String,
        targetZoom: Int,
        apiCapabilities: HookCapabilities,
    ) {
        val bootClassLoader = ClassLoader.getSystemClassLoader()
        val context =
            AndroidWebViewHookContext(
                xposed,
                packageName,
                targetZoom,
                apiCapabilities,
                INTERNAL_UPDATE,
            )
        installAndroidWebViewGetterHook(
            context,
            bootClassLoader,
            ::installAndroidWebSettingsInstanceHook,
        )
        installAndroidWebSettingsHook(
            xposed,
            packageName,
            targetZoom,
            bootClassLoader,
            apiCapabilities,
        )
        X5WebViewFontHookInstaller.install(
            X5WebViewFontHookContext(
                xposed,
                packageName,
                targetZoom,
                apiCapabilities,
                INTERNAL_UPDATE,
                ::logWebViewMessage,
                ::bridgeWebViewLog,
                ::webViewFontLogKey,
            ),
        )
        installedPid = ProcessScopedInstallGate.currentPid()
        logWebViewMessage(
            webViewFontLogKey(packageName, "ready"),
            "WebView font hook ready: hookIds=$HOOK_ID_WEBVIEW_GET_SETTINGS," +
                HOOK_ID_WEBSETTINGS_SET_TEXT_ZOOM,
        )
        bridgeWebViewLog(
            xposed,
            "DPIS_FONT WebView font hook ready: package=$packageName, " +
                "hookIds=$HOOK_ID_WEBVIEW_GET_SETTINGS,$HOOK_ID_WEBSETTINGS_SET_TEXT_ZOOM",
        )
        RuntimeEvents.recordHotReload(
            packageName,
            "font",
            "installed",
            "webview font hook ready: textZoom=$targetZoom",
        )
    }

    private fun installAndroidWebSettingsHook(
        xposed: HookBackend,
        packageName: String?,
        targetZoom: Int,
        bootClassLoader: ClassLoader?,
        apiCapabilities: HookCapabilities,
    ) {
        try {
            val webSettingsClass =
                Class.forName("android.webkit.WebSettings", false, bootClassLoader)
            val method =
                webSettingsClass.getDeclaredMethod(
                    "setTextZoom",
                    Int::class.javaPrimitiveType,
                )
            if (Modifier.isAbstract(method.modifiers)) {
                logWebViewMessage(
                    webViewFontLogKey(packageName, "websettings-abstract"),
                    "DPIS_FONT skip abstract WebSettings#setTextZoom hook",
                )
                return
            }
            installAndroidSetterMethod(
                AndroidWebSettingsSetterRegistration(
                    packageName = packageName,
                    settingsClass = webSettingsClass,
                    method = method,
                    targetZoom = targetZoom,
                    hookId = androidSetterHookId(method),
                    xposed = xposed,
                    apiCapabilities = apiCapabilities,
                ),
            )
        } catch (exception: ReflectiveOperationException) {
            logWebSettingsHookFailure(packageName, exception)
        } catch (exception: IllegalArgumentException) {
            logWebSettingsHookFailure(packageName, exception)
        } catch (exception: IllegalStateException) {
            logWebSettingsHookFailure(packageName, exception)
        } catch (exception: SecurityException) {
            logWebSettingsHookFailure(packageName, exception)
        } catch (exception: LinkageError) {
            logWebSettingsHookFailure(packageName, exception)
        }
    }

    private fun installAndroidWebSettingsInstanceHook(
        xposed: HookBackend,
        packageName: String?,
        settings: WebSettings,
        targetZoom: Int,
        apiCapabilities: HookCapabilities,
    ) {
        val settingsClass = settings.javaClass
        try {
            val method =
                settingsClass.getMethod(
                    "setTextZoom",
                    Int::class.javaPrimitiveType,
                )
            if (Modifier.isAbstract(method.modifiers)) {
                logWebViewMessage(
                    webViewFontLogKey(packageName, "websettings-resolution-${settingsClass.name}"),
                    "DPIS_FONT WebView setTextZoom method abstract: " +
                        "settingsClass=${settingsClass.name}, " +
                        "declaringClass=${method.declaringClass.name}, method=${method.name}",
                )
                return
            }
            logWebViewMessage(
                webViewFontLogKey(packageName, "websettings-resolution-${settingsClass.name}"),
                "DPIS_FONT WebView setTextZoom method resolved: " +
                    "settingsClass=${settingsClass.name}, " +
                    "declaringClass=${method.declaringClass.name}, method=${method.name}",
            )
            installAndroidSetterMethod(
                AndroidWebSettingsSetterRegistration(
                    packageName = packageName,
                    settingsClass = settingsClass,
                    method = method,
                    targetZoom = targetZoom,
                    hookId = androidSetterHookId(method),
                    xposed = xposed,
                    apiCapabilities = apiCapabilities,
                ),
            )
        } catch (exception: ReflectiveOperationException) {
            logWebSettingsResolutionFailure(settingsClass, exception)
        } catch (exception: IllegalArgumentException) {
            logWebSettingsResolutionFailure(settingsClass, exception)
        } catch (exception: IllegalStateException) {
            logWebSettingsResolutionFailure(settingsClass, exception)
        } catch (exception: SecurityException) {
            logWebSettingsResolutionFailure(settingsClass, exception)
        } catch (exception: LinkageError) {
            logWebSettingsResolutionFailure(settingsClass, exception)
        }
    }

    private fun logWebSettingsHookFailure(
        packageName: String?,
        exception: Throwable,
    ) {
        logWebViewMessage(
            webViewFontLogKey(packageName, "websettings-hook-failed"),
            "DPIS_FONT WebSettings#setTextZoom hook skipped: ${exception.javaClass.simpleName}",
        )
    }

    private fun logWebSettingsResolutionFailure(
        settingsClass: Class<*>,
        exception: Throwable,
    ) {
        DpisLog.e(
            "WebView setTextZoom resolution failed: settingsClass=${settingsClass.name}, " +
                "error=${exception.javaClass.name}",
            exception,
        )
    }

    private fun installAndroidSetterMethod(registration: AndroidWebSettingsSetterRegistration) {
        val method = registration.method
        val hookId = registration.hookId
        val installed =
            androidSetterHooks.installOrUpdate(registration) { target ->
                createAndroidSetterHooker(target, method, hookId, registration.xposed)
            }
        if (installed) {
            logWebViewMessage(
                webViewFontLogKey(
                    registration.packageName,
                    "websettings-hooked-${registration.settingsClass.name}",
                ),
                "DPIS_FONT WebView setter hooked: " +
                    "settingsClass=${registration.settingsClass.name}, " +
                    "declaringClass=${method.declaringClass.name}, hookId=$hookId",
            )
        }
    }

    private fun createAndroidSetterHooker(
        target: WebSettingsTextZoomTarget,
        method: Method,
        hookId: String,
        xposed: HookBackend,
    ): Hooker =
        createWebSettingsTextZoomHooker(
            target = target,
            updateGuard = INTERNAL_UPDATE,
            acceptsReceiver = { it is WebSettings },
        ) { receiver, incomingZoom, targetZoom ->
            val settings = receiver as WebSettings
            val packageName = target.packageName
            val detail =
                "in=$incomingZoom, out=$targetZoom, settings=${settings.javaClass.name}, " +
                    "declaringClass=${method.declaringClass.name}"
            RuntimeHotPathEvents.begin(packageName, "webview_text_zoom", detail)
            try {
                settings.textZoom = targetZoom
                RuntimeHotPathEvents.applied(packageName, "webview_text_zoom", detail)
                logWebViewMessage(
                    webViewFontLogKey(
                        packageName,
                        "websettings-settextzoom-${method.declaringClass.name}",
                    ),
                    "DPIS_FONT WebSettings setTextZoom override: in=$incomingZoom, " +
                        "out=$targetZoom, settings=${settings.javaClass.name}, " +
                        "declaringClass=${method.declaringClass.name}",
                )
                bridgeWebViewLog(
                    xposed,
                    "DPIS_FONT WebSettings setTextZoom override applied: package=$packageName, " +
                        "hookId=$hookId, in=$incomingZoom, out=$targetZoom, " +
                        "settingsClass=${settings.javaClass.name}, " +
                        "declaringClass=${method.declaringClass.name}",
                )
            } finally {
                RuntimeHotPathEvents.end(packageName, "webview_text_zoom", detail)
            }
        }

    internal fun resolveTargetTextZoom(
        store: DpisConfigStore?,
        packageName: String,
    ): Int? =
        FontScaleOverride
            .resolveActiveAppTargetPercent(store, packageName)
            ?.coerceIn(MIN_TEXT_ZOOM_PERCENT, MAX_TEXT_ZOOM_PERCENT)
}
