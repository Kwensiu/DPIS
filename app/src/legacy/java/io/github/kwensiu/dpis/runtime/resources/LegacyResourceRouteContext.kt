package io.github.kwensiu.dpis.runtime.resources

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.hooks.ResourcesReadHookPolicy
import io.github.kwensiu.dpis.runtime.legacy.ResourceHost
import io.github.kwensiu.dpis.runtime.legacy.XposedHookLog
import io.github.kwensiu.dpis.runtime.resources.read.DisplayMetricsReadIsolation
import java.util.concurrent.ConcurrentHashMap

/**
 * Process-wide route contexts for the legacy resource hooks.
 *
 * A classic Xposed hook is registered once per framework method in a process, while
 * `handleLoadPackage` can deliver more than one package to that process (shared UID,
 * multi-APK process) and can deliver a package again with a newer store. The hook
 * closures therefore must not capture the first package/store as their only route;
 * they resolve the effective route per callback from this holder.
 *
 * Each hook group keeps its own bindings, because they are separate registrations with
 * separate failure domains: a failed ResourcesManager install must not roll back the
 * route of an already installed ResourcesImpl hook, and a package that skipped read
 * hooks must not borrow another package's read policy.
 */
internal object LegacyResourceRouteContext {
    /** The two independent legacy write registrations, each with its own route binding. */
    enum class Group {
        WRITE_IMPL,
        WRITE_MANAGER,
    }

    data class WriteRoute(
        val packageName: String,
        val store: DpisConfigStore?,
        val viewportHandlingEnabled: Boolean,
    )

    data class ReadRoute(
        val packageName: String,
        val store: DpisConfigStore?,
        val policy: ResourcesReadHookPolicy,
    ) {
        // The Xposed82 registration outlives this store/policy binding.
        val isolation = if (store != null && policy.viewportHandlingEnabled &&
            policy.displayViewportHandlingEnabled
        ) DisplayMetricsReadIsolation() else null
    }

    private val writeBindings =
        ConcurrentHashMap<Group, ConcurrentHashMap<String, WriteRoute>>()
    private val readBindings = ConcurrentHashMap<String, ReadRoute>()
    private val closedOwners = ConcurrentHashMap.newKeySet<String>()

    fun bindWrite(
        group: Group,
        packageName: String,
        store: DpisConfigStore?,
        viewportHandlingEnabled: Boolean,
    ) {
        bindingsFor(group)[packageName] = WriteRoute(packageName, store, viewportHandlingEnabled)
    }

    fun bindRead(packageName: String, store: DpisConfigStore?, policy: ResourcesReadHookPolicy) {
        readBindings[packageName] = ReadRoute(packageName, store, policy)
    }

    /** Current write binding, captured before an install so a failure can roll it back. */
    fun writeBinding(group: Group, packageName: String): WriteRoute? =
        bindingsFor(group)[packageName]

    /** Current read binding, captured before an install so a failure can roll it back. */
    fun readBinding(packageName: String): ReadRoute? = readBindings[packageName]

    fun restoreWrite(group: Group, packageName: String, previous: WriteRoute?) {
        val bindings = bindingsFor(group)
        if (previous == null) {
            bindings.remove(packageName)
        } else {
            bindings[packageName] = previous
        }
    }

    fun restoreRead(packageName: String, previous: ReadRoute?) {
        if (previous == null) {
            readBindings.remove(packageName)
        } else {
            readBindings[packageName] = previous
        }
    }

    /**
     * Route for one write group installed for [installPackage].
     *
     * `ResourcesImpl.updateConfiguration` and `ResourcesManager.applyConfigurationToResources`
     * carry no package, so the owner comes from ActivityThread:
     *
     * - the installed package, or an unresolved owner (background thread, early boot),
     *   uses the installed binding;
     * - another package uses that group's binding for its own package;
     * - another package the module planned but bound no route for is closed, because
     *   projecting the installed package's density onto it is exactly the silent
     *   cross-package reuse this holder prevents;
     * - another name the module never planned (an owner alias a process reports for its
     *   carrier, a sub-process) keeps the installed binding, which is the route this
     *   process was actually installed for.
     *
     * The lookup is one cached reflective call, which the legacy read getters already
     * paid per call before this change; write callbacks are configuration-rate.
     */
    fun resolveWrite(group: Group, installPackage: String): WriteRoute? =
        resolve(installPackage, bindingsFor(group))

    /** Route for the read group installed for [installPackage], with the same rule. */
    fun resolveRead(installPackage: String): ReadRoute? =
        resolve(installPackage, readBindings)

    private fun bindingsFor(group: Group): ConcurrentHashMap<String, WriteRoute> =
        writeBindings.computeIfAbsent(group) { ConcurrentHashMap() }

    private fun <T> resolve(
        installPackage: String,
        bindings: ConcurrentHashMap<String, T>,
    ): T? {
        val installed = bindings[installPackage] ?: return null
        val resolved = ResourceHost.resolvePackageName(installPackage)?.takeIf { it.isNotBlank() }
        if (resolved == null || resolved == installPackage) {
            return installed
        }
        bindings[resolved]?.let { return it }
        if (ProcessRuntimeSnapshotRegistry.forPackage(resolved) == null) {
            return installed
        }
        if (closedOwners.add(installPackage + "->" + resolved)) {
            XposedHookLog.debug(
                "legacy resource route skipped: package=$resolved is planned but has no"
                        + " resource route (installed for $installPackage)"
            )
        }
        return null
    }
}

/**
 * Package/context-aware installation gate for one legacy hook group.
 *
 * Framework registration stays once-per-process: classic hooks cannot be removed, and
 * registration timing inside `handleLoadPackage` is preserved. What the gate refuses is
 * silently reusing the first package closure. [Decision.INSTALL] registers the hook,
 * [Decision.REBIND] says the group is already registered and the caller must rebind
 * [LegacyResourceRouteContext] instead of registering a second copy, and
 * [Decision.IDEMPOTENT] says the same package and context was already installed.
 *
 * Context identity: the same store instance plus the same flavor detail (viewport flag
 * or read policy). A newer store for a re-loaded package is a rebind, not a duplicate
 * install, because re-registering would stack a second hook on a hot framework method.
 *
 * A missing package is rejected: a resource route with no package cannot resolve a
 * snapshot, so the hook would either mutate metrics with no owner or inherit another
 * package's route.
 */
internal class LegacyResourceHookGate(private val label: String) {
    enum class Decision {
        INSTALL,
        IDEMPOTENT,
        REBIND,
    }

    private class Context(val store: Any?, val detail: String) {
        fun sameAs(other: Context): Boolean = store === other.store && detail == other.detail
    }

    private val lock = Any()
    private val contexts = HashMap<String, Context>()

    /** The install package, or null (logged) when the callback has none to bind. */
    fun owner(packageName: String?): String? {
        if (packageName.isNullOrBlank()) {
            XposedHookLog.error("$label rejected: no package context for route binding")
            return null
        }
        return packageName
    }

    fun enter(packageName: String, store: Any?, detail: Any?): Decision {
        val requested = Context(store, detail.toString())
        synchronized(lock) {
            if (contexts.isEmpty()) {
                contexts[packageName] = requested
                return Decision.INSTALL
            }
            val previous = contexts[packageName]
            if (previous?.sameAs(requested) == true) {
                return Decision.IDEMPOTENT
            }
            contexts[packageName] = requested
            XposedHookLog.debug(
                ("$label route rebound: package=$packageName, "
                        + if (previous == null) "additional package" else "context replaced")
            )
            return Decision.REBIND
        }
    }

    /**
     * Drops the failed package so a retry can install again.
     *
     * Registration failure only means *this* package's attempt failed. If another package
     * already registered the group, the framework method stays hooked for this process, so
     * the retry must rebind the route instead of stacking a second hook on that method.
     */
    fun installFailed(packageName: String) {
        synchronized(lock) {
            contexts.remove(packageName)
        }
    }
}
