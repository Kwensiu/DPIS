package io.github.kwensiu.dpis.runtime.legacy

import io.github.kwensiu.dpis.diagnostics.RegistrationAttemptIdentity
import io.github.kwensiu.dpis.diagnostics.RuntimeBridgeEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.root.RootAppProcessLauncher.ShellResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Member

class Xposed82HookRegistrationReceiptTest {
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
    fun recordsSuccessfulNativeReturnWithTheSelectedAttemptIdentity() {
        val lines = mutableListOf<String>()
        startCapture(lines)
        val member = targetMember()
        val attempt = attempt(PACKAGE, "$PACKAGE:worker", "legacy-package-ready")
        val callback = Any()
        val unhook = Any()
        var callbackCalls = 0
        var registrationCalls = 0

        val returned = Xposed82RegistrationReceipt(attempt).register(
            member = member,
            callbackFactory = {
                callbackCalls++
                callback
            },
            nativeRegistration = { target, registeredCallback ->
                registrationCalls++
                assertSame(member, target)
                assertSame(callback, registeredCallback)
                unhook
            },
        )

        assertEquals(1, callbackCalls)
        assertEquals(1, registrationCalls)
        assertSame(unhook, returned)
        assertTrue(lines.single().contains("registrationFlavor=legacy"))
        assertTrue(lines.single().contains("route=viewport_install_intent"))
        assertTrue(lines.single().contains("registrationOutcome=unhook_returned"))
        assertTrue(lines.single().contains("attemptId=${attempt.attemptId}"))
        assertTrue(lines.single().contains("package=${attempt.packageName}"))
        assertTrue(lines.single().contains("process=${attempt.processName}"))
        assertTrue(lines.single().contains("ownerUserId=${attempt.ownerUserId}"))
        assertTrue(lines.single().contains("installSource=${attempt.source}"))
        assertTrue(lines.single().contains("hookId="))
        assertTrue(lines.single().contains("java.lang.String.length"))
    }

    @Test
    fun recordsNativeFailureAndRethrowsTheSameThrowable() {
        val lines = mutableListOf<String>()
        startCapture(lines)
        val member = targetMember()
        val attempt = attempt(PACKAGE, "$PACKAGE:worker", "legacy-retry")
        val failure = IllegalStateException("framework rejected registration")

        val thrown = assertThrows(IllegalStateException::class.java) {
            Xposed82RegistrationReceipt(attempt).register(
                member = member,
                callbackFactory = { Any() },
                nativeRegistration = { _, _ -> throw failure },
            )
        }

        assertSame(failure, thrown)
        assertTrue(lines.single().contains("registrationOutcome=hook_method_threw"))
        assertTrue(lines.single().contains("attemptId=${attempt.attemptId}"))
    }

    @Test
    fun callbackSetupFailureIsNotReportedAsAHookMethodFailure() {
        val lines = mutableListOf<String>()
        startCapture(lines)
        val failure = IllegalStateException("callback setup failed")
        var registrationCalls = 0

        val thrown = assertThrows(IllegalStateException::class.java) {
            Xposed82RegistrationReceipt(attempt(PACKAGE, "$PACKAGE:worker", "legacy-setup"))
                .register(
                    member = targetMember(),
                    callbackFactory = { throw failure },
                    nativeRegistration = { _, _ ->
                        registrationCalls++
                        Any()
                    },
                )
        }

        assertSame(failure, thrown)
        assertEquals(0, registrationCalls)
        assertTrue(lines.isEmpty())
    }

    @Test
    fun invalidMemberDoesNotClaimTheFrameworkHookMethodThrew() {
        val lines = mutableListOf<String>()
        startCapture(lines)
        var callbackCalls = 0
        var registrationCalls = 0

        assertThrows(IllegalArgumentException::class.java) {
            Xposed82RegistrationReceipt(attempt(PACKAGE, "$PACKAGE:worker", "legacy-invalid-member"))
                .register(
                    member = null,
                    callbackFactory = {
                        callbackCalls++
                        Any()
                    },
                    nativeRegistration = { _, _ ->
                        registrationCalls++
                        Any()
                    },
                )
        }

        assertEquals(0, callbackCalls)
        assertEquals(0, registrationCalls)
        assertTrue(lines.isEmpty())
    }

    @Test
    fun receiptsStayCaptureGatedAndRejectSystemProcessIdentity() {
        val lines = mutableListOf<String>()
        RuntimeBridgeEvents.setBridgeSink(lines::add)
        val member = targetMember()
        val unscoped = Xposed82RegistrationReceipt(
            attempt(PACKAGE, "$PACKAGE:worker", "legacy-no-capture"),
        )

        unscoped.register(member, { Any() }) { _, _ -> Any() }
        assertTrue(lines.isEmpty())

        startCapture(lines)
        val systemAttempt = attempt(PACKAGE, "system_server", "legacy-system")
        Xposed82RegistrationReceipt(systemAttempt)
            .register(member, { Any() }) { _, _ -> Any() }

        assertTrue(lines.isEmpty())
    }

    private fun startCapture(lines: MutableList<String>) {
        RuntimeTransport.start(PACKAGE) { ShellResult(0, "") }
        RuntimeBridgeEvents.setBridgeSink(lines::add)
    }

    private fun targetMember(): Member = String::class.java.getDeclaredMethod("length")

    private fun attempt(packageName: String, processName: String, source: String) =
        RegistrationAttemptIdentity(
            packageName = packageName,
            ownerUserId = 10,
            processName = processName,
            source = source,
            attemptId = "attempt-$source",
            correlationId = RuntimeTransport.activeCorrelationId(),
        )

    private companion object {
        const val PACKAGE = "com.example.legacy.receipt"
    }
}
