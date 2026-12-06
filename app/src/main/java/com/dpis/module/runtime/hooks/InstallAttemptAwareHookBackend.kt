package com.dpis.module.runtime.hooks

import com.dpis.module.diagnostics.RegistrationAttemptIdentity

/** Creates a backend instance scoped to one immutable app-process install attempt. */
interface InstallAttemptAwareHookBackend {
    fun forInstallAttempt(attempt: RegistrationAttemptIdentity): HookBackend
}
