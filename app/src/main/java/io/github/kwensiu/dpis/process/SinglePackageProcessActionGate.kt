package io.github.kwensiu.dpis.process

/** Process-wide exclusion for single-package START/STOP/RESTART attempts. */
internal class SinglePackageProcessActionGate {
    private val activePackages = mutableSetOf<String>()

    fun tryAcquire(packageName: String): Lease? = synchronized(activePackages) {
        if (!activePackages.add(packageName)) return@synchronized null
        Lease {
            synchronized(activePackages) {
                activePackages.remove(packageName)
            }
        }
    }

    internal class Lease internal constructor(private val releasePackage: () -> Unit) : AutoCloseable {
        private val lock = Any()
        private var released = false
        private var workStarted = false

        val isActive: Boolean
            get() = synchronized(lock) { !released }

        /** Transfer ownership from the pending UI flow to the action worker. */
        fun beginWork(): Boolean = synchronized(lock) {
            if (released || workStarted) return@synchronized false
            workStarted = true
            true
        }

        /** Cancel a pending probe/confirmation, but never release running work. */
        fun cancelPending() {
            val shouldRelease = synchronized(lock) {
                if (released || workStarted) false else {
                    released = true
                    true
                }
            }
            if (shouldRelease) releasePackage()
        }

        override fun close() {
            val shouldRelease = synchronized(lock) {
                if (released) false else {
                    released = true
                    true
                }
            }
            if (shouldRelease) releasePackage()
        }
    }

    companion object {
        val processWide = SinglePackageProcessActionGate()
    }
}
