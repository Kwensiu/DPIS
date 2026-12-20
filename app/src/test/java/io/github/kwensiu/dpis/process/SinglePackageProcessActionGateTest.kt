package io.github.kwensiu.dpis.process

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SinglePackageProcessActionGateTest {
    @Test
    fun pendingRootProbe_excludesSamePackageButAllowsAnotherPackage() {
        val gate = SinglePackageProcessActionGate()
        val pending = requireNotNull(gate.tryAcquire("first"))
        assertNull(gate.tryAcquire("first"))
        requireNotNull(gate.tryAcquire("second")).close()
        pending.close()
    }

    @Test
    fun cancellingPendingLeaseReleasesPackage() = assertPendingCancellationReleases()

    @Test
    fun cancelledConfirmation_cannotStartWorkAfterANewAttemptAcquiresPackage() {
        val gate = SinglePackageProcessActionGate()
        val cancelled = requireNotNull(gate.tryAcquire("app"))
        cancelled.cancelPending()
        val next = requireNotNull(gate.tryAcquire("app"))
        assertFalse(cancelled.beginWork())
        cancelled.close()
        assertNull(gate.tryAcquire("app"))
        next.close()
    }

    @Test
    fun confirmedWork_isNotReleasedByDialogDisposalOrActivityDestruction() {
        val gate = SinglePackageProcessActionGate()
        val running = requireNotNull(gate.tryAcquire("app"))
        assertTrue(running.beginWork())
        assertFalse(running.beginWork())
        running.cancelPending()
        assertNull(gate.tryAcquire("app"))
        running.close()
        requireNotNull(gate.tryAcquire("app")).close()
    }

    @Test
    fun completedWork_releasesPackage() = assertWorkReleases(fail = false)

    @Test
    fun failedWork_releasesPackage() = assertWorkReleases(fail = true)

    private fun assertPendingCancellationReleases() {
        val gate = SinglePackageProcessActionGate()
        val pending = requireNotNull(gate.tryAcquire("app"))
        pending.cancelPending()
        assertFalse(pending.isActive)
        val next = gate.tryAcquire("app")
        assertNotNull(next)
        pending.cancelPending()
        pending.close()
        assertNull(gate.tryAcquire("app"))
        next?.close()
    }

    private fun assertWorkReleases(fail: Boolean) {
        val gate = SinglePackageProcessActionGate()
        val running = requireNotNull(gate.tryAcquire("app"))
        assertTrue(running.beginWork())
        val result = runCatching {
            running.use {
                assertNull(gate.tryAcquire("app"))
                if (fail) error("work failed")
            }
        }
        assertTrue(result.isFailure == fail)
        requireNotNull(gate.tryAcquire("app")).close()
    }
}
