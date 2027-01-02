# Legacy Runtime: Diagnostic Runtime

> Scope: Diagnostic runtime timeline, QQ evidence markers, and structured/raw evidence boundaries.
>
> This is a living investigation document linked from `docs/legacy-runtime-resync.md`. Source records, dates, statuses, measurements, and uncertainty are retained.

## Status Contract

- Per-record status and evidence wording below is authoritative for that record.
- Event dates are not treated as document update dates unless the source states that explicitly.
- Code/JVM evidence does not establish device or performance verification.

## Feedback recording and transport ownership

The shared DPIS coordinator arms the configured timer at capture start. An
unconfirmed launch at the deadline fails startup. If an earlier stop wins
while the target is starting, collection stops before the worker waits for
the launch result. Only a successful launch can trigger the automatic report
notice or hand a result to the ZIP builder. On failure the worker deletes
the exported trace. A cancelled attempt delivers neither outcome.

The debug automation host records `start_unavailable` before releasing the
session and screen wake lock. To verify on a device, stop a capture while
the target is launching, let the launch fail, then start another capture
in the same DPIS process. The second run must get a new session ID.

Snapshot and cancellation both check the transport path from startup before
detaching. A stale snapshot returns unavailable without reading or deleting
the replacement file. Cancellation queues root cleanup after detaching. Within
the DPIS process, `RuntimeTransport` serializes publication with the entire
snapshot or cancellation shell command. This prevents a new publication
between an ownership check and the corresponding removal. Cleanup targets
the old event path and clears `active-session` and `debug.dpis.diag.session`
only when the path and session ID respectively still match. The next
background start may wait for that command. This is a process-local
guarantee. Verify cross-process visibility and root latency on a device.

## 2026-11-29 Shared app-process lifecycle retry contract

Status: active shared contract; no independent Legacy device route conclusion is claimed by this
record.

The shared RuntimeCoordinator now distinguishes an app-process install that completed without a
class loader from one that completed with the target class loader. This matters because framework
lifecycle adapters can issue MODULE_LOADED before an app class loader exists, while the
package-ready callback is the first reliable class-loader boundary. The package-ready phase is
allowed one补装 only for the former case; class-loader-bound installs remain idempotent. This
preserves the Legacy/Modern shared install semantics without broadening the Legacy hook family or
changing its native registration ownership.

Modern and Legacy RuntimeCoordinatorTest focused runs passed, as did the complete Debug unit suite
and both Debug APK assemblies. Device evidence in this record is Modern-only; Legacy still requires
a fresh flavor-isolated install and route capture before any Legacy runtime conclusion.

The shared seeder fix also applies to Legacy because it lives in the shared viewport runtime. It
normalizes only an already projected relative-scale source back to the physical baseline before
calculating the target; absolute-width and normal physical-source behavior remain unchanged. Legacy
has not received an independent device install/capture for this record.

## Feedback Diagnostic Runtime Timeline

Status: active first pass.

Feedback diagnostic sessions merge selected centralized `DpisLog` messages,
LSPosed lines parsed inside the diagnostic time window, and an experimental
append-only runtime transport into `diagnostic.txt`. Legacy routes are observed
through the same centralized logging boundary rather than new per-hook behavior.
Raw LSPosed evidence remains in `lsposed-log.txt`; structured parsed events are
marked `source=lsposed-log`.

The transport path is intentionally small: root prepares a marker and event file
under `/data/local/tmp/dpis-feedback-diagnostic`, then hook processes attempt to
append events when the marker is readable. Android sandbox or SELinux failures
are silent in hooks and exported as `source=runtime-transport` notes. This is a
first-pass feasibility probe, not a replacement for LSPosed diagnostics.

Runtime hotpath fallback currently covers the shared font field-rewrite paths
that also serve Legacy app-process hooks: TextAppearance, TextView `setTextSize`
SP/absolute rewrites, TextView current-px attach/setText reinforcement,
TextView span rewrite, Paint/TextPaint fallback, Android WebView textZoom, and
X5 WebView textZoom. The events are diagnostic-only and gated by the active
feedback-diagnostic marker.

As of 2026-08-13, diagnostic ZIPs include `timeline.tsv` and
`module-effects.tsv`. `module-effects.tsv` emits a `source=diagnostic-plan`
zero row for any selected route that has no observed effect in the session
window. Treat this as a route-evidence gap, not as evidence that the Legacy route
executed or mutated the target process.

As of 2026-09-21, the shared exporter treats structured hot-path events as
observed modules, not only ProcessPerformance aggregates. Shared WeChat DPI
`mutation_applied` evidence must suppress the WeChat “no route effect”
filler even when the pack’s aggregates are font-only. Shared
`textview_current_px_fallback` details now include `in=`/`out=`. Pack
analysis lives in `tools/analyze_diagnostic_pack.py`.

As of 2026-08-14, the shared Modern `system_server` installer publishes
target-package-scoped, rate-limited `runtime-transport` events for its
viewport mutation and selected skip paths. Legacy does not install that shared
viewport installer, so its own launch-only font route is not represented by
these events. Transport absence remains an evidence gap, not proof that a
system-side route did not execute.

As of 2026-08-14, Legacy and shared app-process hotpath diagnostics enqueue
transport and LSPosed bridge records away from the hook callback thread. The
transport batches short writes and the DPIS stop path flushes its local queue;
the bridge queue is bounded so diagnostic capture cannot grow without limit.
Queue overflow is an evidence-completeness limitation, not evidence that the
Legacy route did not execute.

As of 2026-08-15, shared compat field-rewrite setters use a synchronous
`MutationScheduler` decision boundary. Paint/TextPaint fallback keeps an
already-target-sized object when the same recorded base size repeats, avoiding
redundant native setters. Legacy keeps required synchronous mutations and still
re-arbitrates after external drift, factor changes, or a new base size.
The diagnostic aggregate exports this outcome as `kept`, separately from
ordinary skipped callbacks.

As of 2026-09-21, the shared scheduler adds nested `PASS_THROUGH` and per-object
Paint slots. Legacy uses the same `runtime.font` installers: identity-bound
already-applied marks, in-flight `withMutation`, and layout-stack stronger
ownership. A later independent `28.2` still rewrites. Nested Paint is `kept`,
not a second `applied`. Do not treat `28.2 -> 26.508` as a WeChat-only branch.

The shared app-process font route implementation now lives under
`runtime.font`. Legacy flavor entry points still call the same install/reset
protocols; the move only classifies ActivityThread, Resources font scheduling,
TextView/Paint field rewrite, WebView, typeface replacement, Flutter, and
diagnostic font routes under their runtime owner package.
The shared app-process viewport/window route implementation now lives under
`runtime.application, runtime.resources, runtime.display, runtime.window, runtime.webapk, runtime.chromium`.
Flavor entry points still call the same
install/reset/apply protocols; the move is package classification only and does
not change route selection, mutation policy, or evidence semantics.

### 2026-11-13 Shared ViewRoot and diagnostic transport compatibility

Shared app-process diagnostics encountered an Android 17/API 37 framework where
`ViewRootImpl.performTraversals` has a `long` parameter. The ViewRoot resolver
now supports that signature as well as the legacy no-argument form, restoring
layout evidence without changing Legacy route ownership or mutation behavior.

The controlled collector also now publishes the `active-session` marker for its
session-specific runtime event file. Missing marker visibility had previously
made structured cross-process events unavailable even when the diagnostic
property was present; marker and property cleanup are guarded by session
identity.

- 2026-07-12: Legacy imported typeface diagnostics now match Modern: Provider
  or fallback source, hook installation, first replacement hit per source, and
  load failure are emitted as stable `typeface` timeline stages. This is
  observational only and preserves Legacy hook behavior.

As of 2026-06-22, the Legacy WeChat DPI route participates in feedback
diagnostics as `route=wechat_dpi` for WeChat targets. A saved WeChat DPI config
makes callback and mutation evidence expected; without that config, callback or
mutation hits are unexpected route activity. The legacy load-package route and
DisplayMetrics hook emit structured evidence for route entry, install attempt,
hook ready, callback, applied mutation, and skipped or failed locator paths.
## 2026-12-07 App-process viewport intent and registration receipt evidence

The selected app-process viewport intent is resolved by the Legacy adapter and records its
effective resource/read/display routes before registration. Legacy SYSTEM does not select the
app-process Display/WindowMetrics supplement; Legacy COMPAT owns its app-process resource,
display-density, and window routes. Font-only Resources hooks are reported separately from
viewport handling. Synchronous Legacy `XposedBridge.hookMethod` results share the same
capture-attempt identity as the intent. Timeline stage `selected/pre-install` is intent, not
registration success; `registration/receipt` records either `unhook_returned` or
`hook_method_threw`, with the hooked member identity. A returned `Unhook` proves only that the
native registration call returned. Later callback and mutation events remain independent
runtime-effect evidence grouped by their own session, package, and process fields; they are not
attributed to a specific receipt. Zygote and system-server registrations are not labeled as
target app attempts.
