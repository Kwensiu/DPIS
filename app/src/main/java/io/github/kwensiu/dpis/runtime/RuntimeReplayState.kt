package io.github.kwensiu.dpis.runtime

/** Opaque identity-preserving bridge for an adapter-owned class loader. */
class RuntimeClassLoaderRef(val value: Any) {
    override fun equals(other: Any?): Boolean =
        other is RuntimeClassLoaderRef && value === other.value

    override fun hashCode(): Int = System.identityHashCode(value)
    override fun toString(): String = "RuntimeClassLoaderRef(" + value.javaClass.name + ")"
}

/** Opaque package metadata bridge; the shared runtime never inspects it. */
class RuntimeApplicationInfoRef(val value: Any) {
    override fun equals(other: Any?): Boolean =
        other is RuntimeApplicationInfoRef && value === other.value

    override fun hashCode(): Int = System.identityHashCode(value)
}

data class RuntimeReplayState(
    val processName: String? = null,
    val packageName: String? = null,
    val packageClassLoader: RuntimeClassLoaderRef? = null,
    val applicationInfo: RuntimeApplicationInfoRef? = null,
    val systemServerClassLoader: RuntimeClassLoaderRef? = null,
    val moduleLoadedObserved: Boolean = false,
    val systemServerInstallAttempted: Boolean = false,
    val systemServerReconciliationPending: Boolean = false,
    val appProcessInstallAttempted: Boolean = false,
)
