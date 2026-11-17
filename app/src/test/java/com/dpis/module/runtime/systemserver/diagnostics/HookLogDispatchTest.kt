package com.dpis.module.runtime.systemserver.diagnostics

import com.dpis.module.diagnostics.device.RuntimeTransport
import com.dpis.module.root.RootAppProcessLauncher.ShellResult
import com.dpis.module.runtime.systemserver.HookDiagnostics
import org.junit.Assert.assertEquals
import org.junit.Test

class HookLogDispatchTest {
    @Test
    fun dispatchAndSelectionMessagesAreSentToConfiguredBridge() {
        val entry = "bridge-test-${System.nanoTime()}"
        val messages = mutableListOf<String>()
        val selectedLog =
            HookDiagnostics.buildHookMethodSelectedLog(entry, "ActivityStarter.execute()")
        HookLog.setBridgeLogger(messages::add)

        try {
            HookLog.logHookDispatch(entry, "execute")
            HookLog.logHookConstructorDispatch(entry, "LaunchActivityItem(Intent)")
            HookLog.logHookSelection(selectedLog)

            assertEquals(
                listOf(
                    "system_server hook dispatch: entry=$entry, method=execute",
                    "system_server hook dispatch: entry=$entry, constructor=LaunchActivityItem(Intent)",
                    selectedLog,
                ),
                messages,
            )
        } finally {
            HookLog.setBridgeLogger(null)
        }
    }

    @Test
    fun runtimeEvidenceCarriesSystemServerPlaneAndCallbackIdentity() {
        val entry = "bridge-evidence-${System.nanoTime()}"
        val messages = mutableListOf<String>()
        RuntimeTransport.start("com.example.target") { ShellResult(0, "") }
        HookLog.setBridgeLogger(messages::add)

        try {
            HookLog.logRuntimeEvidence(
                entry,
                "mutation_attempt",
                "com.example.target",
                10,
                "objects=configuration=0x1, reason=policy_denied",
            )

            assertEquals(1, messages.size)
            val message = messages.single()
            org.junit.Assert.assertTrue(message.contains("plane=system_server"))
            org.junit.Assert.assertTrue(message.contains("routeName=system_server_callback"))
            org.junit.Assert.assertTrue(message.contains("stage=mutation_attempt"))
            org.junit.Assert.assertTrue(message.contains("package=com.example.target"))
        } finally {
            HookLog.setBridgeLogger(null)
            RuntimeTransport.cancel { ShellResult(0, "") }
        }
    }
}
