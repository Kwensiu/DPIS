package io.github.kwensiu.dpis.runtime.modern

import io.github.kwensiu.dpis.diagnostics.RegistrationAttemptIdentity
import io.github.kwensiu.dpis.diagnostics.RuntimeBridgeEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.root.RootAppProcessLauncher.ShellResult
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.InstallAttemptAwareHookBackend
import io.github.libxposed.api.XposedInterface
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ModernHookBackendRegistrationTest {
    @Before
    fun setUp() {
        RuntimeBridgeEvents.setBridgeSink(null)
        RuntimeTransport.cancel { ShellResult(0, "") }
    }

    @After
    fun tearDown() {
        RuntimeBridgeEvents.setBridgeSink(null)
        RuntimeTransport.cancel { ShellResult(0, "") }
    }

    @Test
    fun registrationFailurePropagatesAndPublishesTheNativeInterceptOutcome() {
        val bridgeLines = mutableListOf<String>()
        startCapture(bridgeLines)
        val failure = IllegalStateException("framework rejected registration")
        val framework = FrameworkRegistration(failure)
        val attempt = registrationAttempt(PACKAGE, "modern-failure")
        val backend = ModernHookBackend(framework.api).forInstallAttempt(attempt)

        val thrown = assertThrows(IllegalStateException::class.java) {
            withPlanScope(backend) {
                backend.hook(framework.target)
                    .setId("dpis.test.failure")
                    .intercept { chain -> chain.proceed() }
            }
        }

        assertSame(failure, thrown)
        assertEquals(1, framework.registrationCalls)
        assertTrue(bridgeLines.single().contains("registrationOutcome=intercept_threw"))
        assertTrue(bridgeLines.single().contains("attemptId=${attempt.attemptId}"))
        assertTrue(bridgeLines.single().contains("hookId=dpis.test.failure"))
        assertTrue(bridgeLines.single().contains("correlationId=${attempt.correlationId}"))
    }

    @Test
    fun registeredHookPreservesOptionsAndUsesTheFrameworkHandleForReplacementAndRemoval() {
        val bridgeLines = mutableListOf<String>()
        startCapture(bridgeLines)
        val framework = FrameworkRegistration()
        val attempt = registrationAttempt(PACKAGE, "modern-success")
        val backend = ModernHookBackend(framework.api).forInstallAttempt(attempt)

        val handle = withPlanScope(backend) {
            backend.hook(framework.target)
                .setPriority(731)
                .setId("dpis.test.registration")
                .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                .intercept { chain -> chain.proceed() }
        }
        assertEquals(731, framework.priority)
        assertEquals("dpis.test.registration", framework.id)
        assertSame(XposedInterface.ExceptionMode.PASSTHROUGH, framework.exceptionMode)
        assertSame(framework.target, handle.executable)
        assertEquals("dpis.test.registration", handle.id)
        assertEquals(1, framework.registrationCalls)
        assertNotNull(framework.registeredHooker)
        assertTrue(bridgeLines.single().contains("route=viewport_install_intent"))
        assertTrue(bridgeLines.single().contains("attemptId=${attempt.attemptId}"))
        assertTrue(bridgeLines.single().contains("hookId=dpis.test.registration"))
        assertTrue(bridgeLines.single().contains("executable="))
        assertTrue(bridgeLines.single().contains("correlationId=${attempt.correlationId}"))

        handle.replaceHook { chain -> chain.proceed() }
        handle.unhook()

        assertEquals(1, framework.replacementCalls)
        assertEquals(1, framework.unhookCalls)
        assertEquals(1, framework.registrationCalls)
        assertNotNull(framework.replacementHooker)
    }
    @Test
    fun registrationWithoutAnActiveCaptureStillReturnsTheNativeHandle() {
        val bridgeLines = mutableListOf<String>()
        RuntimeBridgeEvents.setBridgeSink(bridgeLines::add)
        val framework = FrameworkRegistration()
        val backend = ModernHookBackend(framework.api).forInstallAttempt(
            registrationAttempt(PACKAGE, "modern-no-capture"),
        )

        val handle = withPlanScope(backend) {
            backend.hook(framework.target).intercept { chain -> chain.proceed() }
        }

        assertNotNull(handle)
        assertEquals(1, framework.registrationCalls)
        assertTrue(bridgeLines.isEmpty())
    }

    @Test
    fun builderSetupFailureIsNotReportedAsANativeInterceptFailure() {
        val bridgeLines = mutableListOf<String>()
        startCapture(bridgeLines)
        val failure = IllegalStateException("framework builder setup failed")
        val framework = FrameworkRegistration(setupFailure = failure)
        val backend = ModernHookBackend(framework.api).forInstallAttempt(
            registrationAttempt(PACKAGE, "modern-setup-failure"),
        )

        val thrown = assertThrows(IllegalStateException::class.java) {
            withPlanScope(backend) {
                backend.hook(framework.target).intercept { chain -> chain.proceed() }
            }
        }

        assertSame(failure, thrown)
        assertEquals(0, framework.registrationCalls)
        assertTrue(bridgeLines.isEmpty())
    }

    @Test
    fun concurrentAttemptsKeepTheirPackageAndAttemptIdentitySeparate() {
        val bridgeLines = Collections.synchronizedList(mutableListOf<String>())
        startCapture(bridgeLines)
        val firstAttempt = registrationAttempt("com.example.first", "modern-retry-first")
        val secondAttempt = registrationAttempt("com.example.second", "modern-retry-second", 999)
        val firstFramework = FrameworkRegistration()
        val secondFramework = FrameworkRegistration()
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val first = executor.submit {
                start.await()
                val backend = ModernHookBackend(firstFramework.api).forInstallAttempt(firstAttempt)
                withPlanScope(backend) {
                    backend.hook(firstFramework.target)
                        .setId("dpis.concurrent.first")
                        .intercept { chain -> chain.proceed() }
                }
            }
            val second = executor.submit {
                start.await()
                val backend = ModernHookBackend(secondFramework.api).forInstallAttempt(secondAttempt)
                withPlanScope(backend) {
                    backend.hook(secondFramework.target)
                        .setId("dpis.concurrent.second")
                        .intercept { chain -> chain.proceed() }
                }
            }
            start.countDown()
            first.get(5, TimeUnit.SECONDS)
            second.get(5, TimeUnit.SECONDS)
        } finally {
            executor.shutdownNow()
        }

        assertEquals(2, bridgeLines.size)
        val firstEvent = bridgeLines.single { it.contains("attemptId=${firstAttempt.attemptId}") }
        val secondEvent = bridgeLines.single { it.contains("attemptId=${secondAttempt.attemptId}") }
        assertTrue(firstEvent.contains("package=${firstAttempt.packageName}"))
        assertTrue(firstEvent.contains("process=${firstAttempt.processName}"))
        assertTrue(firstEvent.contains("ownerUserId=${firstAttempt.ownerUserId}"))
        assertTrue(firstEvent.contains("installSource=${firstAttempt.source}"))
        assertTrue(firstEvent.contains("hookId=dpis.concurrent.first"))
        assertTrue(secondEvent.contains("package=${secondAttempt.packageName}"))
        assertTrue(secondEvent.contains("process=${secondAttempt.processName}"))
        assertTrue(secondEvent.contains("ownerUserId=${secondAttempt.ownerUserId}"))
        assertTrue(secondEvent.contains("installSource=${secondAttempt.source}"))
        assertTrue(secondEvent.contains("hookId=dpis.concurrent.second"))
    }

    @Test
    fun nestedRegistrationFromHookCallbackDoesNotInheritThePlanAttemptReceipt() {
        val bridgeLines = mutableListOf<String>()
        startCapture(bridgeLines)
        val framework = FrameworkRegistration()
        val attempt = registrationAttempt(PACKAGE, "modern-nested-callback")
        val backend = ModernHookBackend(framework.api).forInstallAttempt(attempt)
        framework.invokeHookerDuringNextIntercept = true

        withPlanScope(backend) {
            backend.hook(framework.target)
                .setId("dpis.test.outer")
                .intercept {
                    backend.hook(framework.target)
                        .setId("dpis.test.nested")
                        .intercept { chain -> chain.proceed() }
                    it.proceed()
                }
        }

        assertEquals(2, framework.registrationCalls)
        assertEquals(1, bridgeLines.size)
        assertTrue(bridgeLines.single().contains("attemptId=${attempt.attemptId}"))
        assertTrue(bridgeLines.single().contains("hookId=dpis.test.outer"))
    }

    @Test
    fun retainedBackendDoesNotPublishReceiptsAfterThePlanScopeEnds() {
        val bridgeLines = mutableListOf<String>()
        startCapture(bridgeLines)
        val framework = FrameworkRegistration()
        val attempt = registrationAttempt(PACKAGE, "modern-after-scope")
        val backend = ModernHookBackend(framework.api).forInstallAttempt(attempt)

        withPlanScope(backend) {
            backend.hook(framework.target).setId("dpis.test.plan")
                .intercept { chain -> chain.proceed() }
        }
        backend.hook(framework.target).setId("dpis.test.retained")
            .intercept { chain -> chain.proceed() }

        assertEquals(2, framework.registrationCalls)
        assertEquals(1, bridgeLines.size)
        assertTrue(bridgeLines.single().contains("attemptId=${attempt.attemptId}"))
        assertTrue(bridgeLines.single().contains("hookId=dpis.test.plan"))
    }

    @Test
    fun flutterSupplementScopeCapturesDirectOutcomesAndSuppressesCallbackAndPostScopeReceipts() {
        val bridgeLines = mutableListOf<String>()
        startCapture(bridgeLines)
        val framework = FrameworkRegistration()
        val attempt = RegistrationAttemptIdentity(
            packageName = PACKAGE,
            ownerUserId = 10,
            processName = "$PACKAGE:worker",
            source = "hot-reload-replay",
            attemptId = "flutter-supplement-attempt",
            correlationId = RuntimeTransport.activeCorrelationId(),
            route = "flutter_package_ready_supplement",
        )
        val backend = ModernHookBackend(framework.api).forInstallAttempt(attempt)
        framework.invokeHookerDuringNextIntercept = true

        withPlanScope(backend) {
            backend.hook(framework.target)
                .setId("dpis.flutter.supplement.direct")
                .intercept { chain ->
                    backend.hook(framework.target)
                        .setId("dpis.flutter.supplement.callback")
                        .intercept { nested -> nested.proceed() }
                    chain.proceed()
                }
        }
        backend.hook(framework.target)
            .setId("dpis.flutter.supplement.retained")
            .intercept { chain -> chain.proceed() }

        assertEquals(3, framework.registrationCalls)
        assertEquals(1, bridgeLines.size)
        assertTrue(bridgeLines.single().contains("route=flutter_package_ready_supplement"))
        assertTrue(bridgeLines.single().contains("installSource=hot-reload-replay"))
        assertTrue(bridgeLines.single().contains("registrationOutcome=handle_returned"))
        assertTrue(bridgeLines.single().contains("hookId=dpis.flutter.supplement.direct"))

        val failureLines = mutableListOf<String>()
        startCapture(failureLines)
        val failure = RuntimeException("expected native failure")
        val failingFramework = FrameworkRegistration(failure = failure)
        val failingAttempt = RegistrationAttemptIdentity(
            packageName = PACKAGE,
            ownerUserId = 10,
            processName = "$PACKAGE:worker",
            source = "package-ready",
            attemptId = "flutter-supplement-throw",
            correlationId = RuntimeTransport.activeCorrelationId(),
            route = "flutter_package_ready_supplement",
        )
        val failingBackend = ModernHookBackend(failingFramework.api).forInstallAttempt(failingAttempt)
        try {
            withPlanScope(failingBackend) {
                failingBackend.hook(failingFramework.target)
                    .setId("dpis.flutter.supplement.throw")
                    .intercept { chain -> chain.proceed() }
            }
            throw AssertionError("native intercept failure should propagate")
        } catch (actual: RuntimeException) {
            assertSame(failure, actual)
        }
        assertEquals(1, failureLines.size)
        assertTrue(failureLines.single().contains("registrationOutcome=intercept_threw"))
        assertTrue(failureLines.single().contains("attemptId=${failingAttempt.attemptId}"))
    }

    @Test
    fun typefaceSupplementScopeKeepsDirectOutcomesAndSuppressesNestedAndRetainedReceipts() {
        val bridgeLines = mutableListOf<String>()
        startCapture(bridgeLines)
        val framework = FrameworkRegistration()
        val attempt = RegistrationAttemptIdentity(
            packageName = PACKAGE,
            ownerUserId = 10,
            processName = "$PACKAGE:worker",
            source = "package-ready",
            attemptId = "typeface-supplement-attempt",
            correlationId = RuntimeTransport.activeCorrelationId(),
            route = "typeface_package_ready_supplement",
        )
        val backend = ModernHookBackend(framework.api).forInstallAttempt(attempt)
        framework.invokeHookerDuringNextIntercept = true
        val failure = IllegalStateException("typeface registration failed")

        withPlanScope(backend) {
            backend.hook(framework.target)
                .setId("dpis.typeface.direct")
                .intercept { chain ->
                    backend.hook(framework.target)
                        .setId("dpis.typeface.callback")
                        .intercept { nested -> nested.proceed() }
                    chain.proceed()
                }
            framework.failureOnNextIntercept = failure
            try {
                backend.hook(framework.target)
                    .setId("dpis.typeface.partial_failure")
                    .intercept { chain -> chain.proceed() }
                throw AssertionError("native intercept failure should propagate")
            } catch (actual: IllegalStateException) {
                assertSame(failure, actual)
            }
            backend.hook(framework.target)
                .setId("dpis.typeface.continued")
                .intercept { chain -> chain.proceed() }
        }
        backend.hook(framework.target)
            .setId("dpis.typeface.retained")
            .intercept { chain -> chain.proceed() }

        assertEquals(5, framework.registrationCalls)
        assertEquals(3, bridgeLines.size)
        assertTrue(bridgeLines.all { it.contains("route=typeface_package_ready_supplement") })
        assertTrue(bridgeLines.all { it.contains("source=target-process-typeface-supplement") })
        assertTrue(bridgeLines[0].contains("registrationOutcome=handle_returned"))
        assertTrue(bridgeLines[0].contains("hookId=dpis.typeface.direct"))
        assertTrue(bridgeLines[1].contains("registrationOutcome=intercept_threw"))
        assertTrue(bridgeLines[1].contains("hookId=dpis.typeface.partial_failure"))
        assertTrue(bridgeLines[2].contains("registrationOutcome=handle_returned"))
        assertTrue(bridgeLines[2].contains("hookId=dpis.typeface.continued"))
        assertTrue(bridgeLines.all { it.contains("attemptId=${attempt.attemptId}") })
        assertTrue(bridgeLines.none { it.contains("dpis.typeface.callback") })
        assertTrue(bridgeLines.none { it.contains("dpis.typeface.retained") })
    }
    @Test
    fun qqManagerMetricsSupplementReceiptsReportOnlyDirectInterceptOutcomes() {
        val bridgeLines = mutableListOf<String>()
        startCapture(bridgeLines)

        val returnedAttempt = registrationAttempt(
            PACKAGE,
            "qq-package-ready",
            route = "qq_manager_metrics_supplement",
        )
        val returnedFramework = FrameworkRegistration()
        val returnedBackend = ModernHookBackend(returnedFramework.api).forInstallAttempt(returnedAttempt)
        withPlanScope(returnedBackend) {
            returnedBackend.hook(returnedFramework.target)
                .setId("dpis.qq.direct_return")
                .intercept { chain -> chain.proceed() }
        }

        val failure = IllegalStateException("QQ hook registration failed")
        val failedAttempt = registrationAttempt(
            PACKAGE,
            "qq-hot-reload",
            route = "qq_manager_metrics_supplement",
        )
        val failedFramework = FrameworkRegistration(failure)
        val failedBackend = ModernHookBackend(failedFramework.api).forInstallAttempt(failedAttempt)
        val thrown = assertThrows(IllegalStateException::class.java) {
            withPlanScope(failedBackend) {
                failedBackend.hook(failedFramework.target)
                    .setId("dpis.qq.direct_throw")
                    .intercept { chain -> chain.proceed() }
            }
        }

        assertSame(failure, thrown)
        assertEquals(1, returnedFramework.registrationCalls)
        assertEquals(1, failedFramework.registrationCalls)
        assertEquals(2, bridgeLines.size)
        assertTrue(bridgeLines[0].contains("route=qq_manager_metrics_supplement"))
        assertTrue(bridgeLines[0].contains("source=target-process-qq-manager-metrics-supplement"))
        assertTrue(bridgeLines[0].contains("registrationOutcome=handle_returned"))
        assertTrue(bridgeLines[0].contains("attemptId=${returnedAttempt.attemptId}"))
        assertTrue(bridgeLines[0].contains("installSource=qq-package-ready"))
        assertTrue(bridgeLines[0].contains("hookId=dpis.qq.direct_return"))
        assertTrue(bridgeLines[1].contains("route=qq_manager_metrics_supplement"))
        assertTrue(bridgeLines[1].contains("registrationOutcome=intercept_threw"))
        assertTrue(bridgeLines[1].contains("attemptId=${failedAttempt.attemptId}"))
        assertTrue(bridgeLines[1].contains("installSource=qq-hot-reload"))
        assertTrue(bridgeLines[1].contains("hookId=dpis.qq.direct_throw"))
    }


    private fun <T> withPlanScope(backend: HookBackend, block: () -> T): T =
        (backend as InstallAttemptAwareHookBackend).withInstallAttemptScope(block)


    private fun startCapture(lines: MutableList<String>) {
        RuntimeTransport.start(PACKAGE) { ShellResult(0, "") }
        RuntimeBridgeEvents.setBridgeSink(lines::add)
    }

    private fun registrationAttempt(
        packageName: String,
        source: String,
        ownerUserId: Int = 10,
        route: String = "viewport_install_intent",
    ) =
        RegistrationAttemptIdentity(
            packageName = packageName,
            ownerUserId = ownerUserId,
            processName = "$packageName:worker",
            source = source,
            attemptId = "attempt-$source",
            correlationId = RuntimeTransport.activeCorrelationId(),
            route = route,
        )


    private class FrameworkRegistration(
        private val failure: RuntimeException? = null,
        private val setupFailure: RuntimeException? = null,
    ) {
        val target: java.lang.reflect.Method = String::class.java.getDeclaredMethod("length")
        var priority: Int? = null
        var id: String? = null
        var exceptionMode: XposedInterface.ExceptionMode? = null
        var registrationCalls = 0
        var replacementCalls = 0
        var unhookCalls = 0
        var registeredHooker: XposedInterface.Hooker? = null
        var replacementHooker: XposedInterface.Hooker? = null
        var invokeHookerDuringNextIntercept = false
        var failureOnNextIntercept: RuntimeException? = null

        private var frameworkHandle: XposedInterface.HookHandle? = null
        private var builder: XposedInterface.HookBuilder? = null
        val api: XposedInterface

        init {
            frameworkHandle = apiProxy { name, args ->
                when (name) {
                    "getExecutable" -> target
                    "getId" -> id
                    "replaceHook" -> {
                        replacementCalls++
                        replacementHooker = args.single() as XposedInterface.Hooker
                        frameworkHandle!!
                    }

                    "unhook" -> {
                        unhookCalls++
                        null
                    }

                    else -> error("Unexpected framework handle call: $name")
                }
            }
            builder = apiProxy { name, args ->
                when (name) {
                    "setPriority" -> {
                        priority = args.single() as Int; builder!!
                    }

                    "setId" -> {
                        id = args.single() as String; builder!!
                    }

                    "setExceptionMode" -> {
                        setupFailure?.let { throw it }
                        exceptionMode = args.single() as XposedInterface.ExceptionMode
                        builder!!
                    }

                    "intercept" -> {
                        registrationCalls++
                        registeredHooker = args.single() as XposedInterface.Hooker
                        failureOnNextIntercept?.let {
                            failureOnNextIntercept = null
                            throw it
                        }
                        failure?.let { throw it }
                        if (invokeHookerDuringNextIntercept) {
                            invokeHookerDuringNextIntercept = false
                            registeredHooker!!.intercept(chainProxy())
                        }
                        frameworkHandle!!
                    }

                    else -> error("Unexpected framework builder call: $name")
                }
            }
            api = apiProxy { name, args ->
                when (name) {
                    "getApiVersion" -> 102
                    "hook" -> {
                        assertSame(target, args.single())
                        builder!!
                    }

                    else -> error("Unexpected framework API call: $name")
                }
            }
        }
        private fun chainProxy(): XposedInterface.Chain = apiProxy { _, _ -> null }

    }

    private companion object {
        const val PACKAGE = "com.example.modern.registration"
        inline fun <reified T> apiProxy(crossinline call: (String, Array<out Any?>) -> Any?): T =
            Proxy.newProxyInstance(
                T::class.java.classLoader,
                arrayOf(T::class.java)
            ) { _, method, args ->
                call(method.name, args.orEmpty())
            } as T
    }
}
