package io.github.kwensiu.dpis.runtime.hooks

import io.github.kwensiu.dpis.diagnostics.RegistrationAttemptIdentity

/** Creates a backend instance scoped to one immutable app-process install attempt. */
interface InstallAttemptAwareHookBackend {
    fun forInstallAttempt(attempt: RegistrationAttemptIdentity): HookBackend

    /** Runs synchronous plan installation in the attempt's receipt scope. */
    fun <T> withInstallAttemptScope(block: () -> T): T = block()
}
