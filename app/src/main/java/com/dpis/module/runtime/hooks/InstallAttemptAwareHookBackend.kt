package com.dpis.module.runtime.hooks

import com.dpis.module.diagnostics.RegistrationAttemptIdentity

/** Creates a backend instance scoped to one immutable app-process install attempt. */
interface InstallAttemptAwareHookBackend {
    fun forInstallAttempt(attempt: RegistrationAttemptIdentity): HookBackend

    /** Runs synchronous plan installation in the attempt's receipt scope. */
    fun <T> withInstallAttemptScope(block: () -> T): T = block()
}
