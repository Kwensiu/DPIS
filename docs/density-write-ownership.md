# Dedicated density write ownership

Status: analysis only. Nothing in this document has been implemented, and no fix
has been chosen. It answers one question: **under a SYSTEM-mode relative
viewport, which `densityDpi` writes in the target app process still execute, and
is that intended?**

The short answer is that the app process keeps writing, and the one mechanism
designed to stop it never fires.

## 1. The two realms

`CONTEXT.md` describes the routes as separable:

- **System route** — runs in `system_server`, mutates package-scoped
  launch/config/display data, first choice for `auto` when system hooks exist.
- **Compat route** — runs inside the target app process, uses
  Resources/DisplayMetrics hooks, "can fix apps not reached by system route, but
  has higher risk of layout or process instability".

`ViewportApplyMode` has three live values: `AUTO`, `SYSTEM`, `COMPAT`.
`EffectiveModeResolver` resolves `AUTO` to `SYSTEM` when `systemServerHooksEnabled`
is true. The QQ capture under analysis has `systemHooksEnabled: true`, so it
runs SYSTEM.

SYSTEM mode is documented as having exactly one owner: `system_server` writes the
configuration, and the app reads it. That is the "伪装数值让 app 自己算" model.

## 2. Every `densityDpi` assignment, by realm

`git grep 'densityDpi = '` yields 28 assignments. Split by which process they run
in:

### system_server (the owner)

| site | target |
| --- | --- |
| `HookLog.kt:592` | `configuration.densityDpi = environment.densityDpi` |
| `DisplayManagerInfo.kt:157` | `configuration.densityDpi = logicalDensityDpi` |
| `LaunchActivityItemViewport.kt:176` | `physical.densityDpi = source.densityDpi` |

These are the legitimate writes. They produce the `428dp@404` configuration that
the app then reads.

### app process, viewport paths

| site                                                                     | guard before the write                           |
|--------------------------------------------------------------------------|--------------------------------------------------|
| `AppProcessDensityProjection.kt:41`                                      | `shouldApplyConfiguration`                       |
| `AppProcessDensityProjection.kt:71`                                      | **SYSTEM branch, no idempotence guard**          |
| `AppProcessDensityProjection.kt:100`                                     | `shouldApplyMetrics`                             |
| `viewport/platform/resources/impl/ResourcesImplHookInstaller.kt:616`     | `usesWindowLikeBorrow && stableResult != null`   |
| `viewport/platform/resources/impl/ResourcesImplHookInstaller.kt:649/651` | `result.densityDpi <= 0 && stableResult != null` |
| `viewport/platform/resources/impl/ResourcesImplHookInstaller.kt:703`     | **unconditional inside the apply path**          |
| `viewport/platform/resources/read/ViewportMetricsRead.kt:253`            | `metricsChanged`                                 |
| `viewport/platform/resources/read/ViewportMetricsRead.kt:320`            | `metricsChanged`                                 |
| `viewport/platform/resources/read/ViewportMetricsRead.kt:478`            | font-only path                                   |
| `viewport/platform/resources/read/ResourcesConfigurationRead.kt:293`     | stable result                                    |
| `viewport/platform/resources/manager/ResourcesManagerHooker.kt:475/742`  | stable result                                    |
| `ViewportOverride.kt:228`                                                | `result.densityDpi > 0`                          |
| `RelativeViewportOwnership.kt:128`                                       | published record                                 |

### app process, cache replay

| site | note |
| --- | --- |
| `ResourcesMetricsReadReuse.kt:209` | replays a remembered `densityDpi` |
| `ResourcesMetricsReadReuse.kt:257` | same, configuration-keyed |

The cache replay is the only writer whose input is a *previous* state rather
than a freshly resolved target, so it can restore a value that something else
has already corrected. `matchesSource` asks whether the cache agrees with the
current metrics, never whether the current metrics are correct.

### app process, unrelated to viewport

`WechatDpiRuntime.kt:27`, `ResourcesProbeHookInstaller.kt:113`,
`InterfaceScaleContext.kt:33` — app UI scale and diagnostics. Out of scope here.

## 3. The idempotence mechanism exists and never fires

`RelativeViewportOwnership` holds the contract that should stop the app process
from re-deriving a result `system_server` already published:

- `shouldDefer(context, packageName, config)` — "this configuration already
  carries the published relative result, do not touch it".
- `metricsCarryRelativeResult(...)` — the metrics-side equivalent.

`shouldDefer` opens with an early exit that dominates the whole decision:

```kotlin
// RelativeViewportOwnership.kt:34
if (!context.systemServerOwned || belongsToActiveWindow(packageName, config)) return false
```

and `belongsToActiveWindow` starts with:

```kotlin
// RelativeViewportOwnership.kt:365
if (ViewportConfigurationScope.isWindowScoped(config)) return true
```

So for any **window-scoped** configuration, `shouldDefer` returns `false`
regardless of how clearly the configuration already carries the published
result. The remaining checks at `:39-40` — `configurationCarriesPublishedResultDimensions`
and `alreadyCarriesRelativeResult` — are never consulted.

The same gate appears at `:104` in the `shouldDefer(store, ..., config)`
overload, so both entry points behave identically.

### Measured in the r420 capture

Counts over the 1897 `resources_impl_override` records:

| mode | scope | selection | count |
| --- | --- | --- | --- |
| config | window | DERIVED | 1883 |
| metrics | display | PUBLISHED_RECORD | 13 |
| metrics | display | INSET_CONTENT | 1 |

And the skip reason that would prove deferral fired:

```
system_server_owns_relative_viewport   0
```

Zero. Across 1897 writes, `shouldDefer` never once deferred. 1883 of them are
`config|window|DERIVED`, which is exactly the combination `belongsToActiveWindow`
short-circuits.

`ResourcesImplOverrideEngine` does call `shouldDefer` (`:134`) and does branch on
it, in two places, each with its own counter:

```kotlin
val systemServerOwnsThisConfiguration = runtimeOwnsViewport && shouldDefer   // :137
if (viewportDisabled || systemServerOwnsThisConfiguration) {                 // :139
    RuntimeHotPathEvents.countRoute("viewport.gate", "early_return")          // :140
    ... "early_return_owner_system_server" / "early_return_owner_unknown"
}
if (dynamicSystemOwnershipCheck && shouldDefer) {                            // :161
    RuntimeHotPathEvents.countRoute("viewport.gate", "defer_path")            // :162
```

The final aggregate for this capture contains exactly one `viewport.gate` counter:

```
viewport.gate/passed_gate   13845
```

`early_return`, `early_return_owner_system_server`, `defer_path` and
`defer_path_owner_system_server` are all absent — not zero-valued, **never
created**, because `countRoute` only records a key when it is called. So the two
branches that implement system ownership were never entered, which is what makes
`shouldDefer` returning `false` the operative fact rather than a hypothesis.

This is not a bug in `shouldDefer`'s internal logic — `configurationCarriesPublishedResultDimensions`
and `alreadyCarriesRelativeResult` are both correct. The defect is that the
window-scope check runs first and makes them unreachable in the case that
actually occurs.

## 4. Where the SYSTEM-mode app process writes anyway

Two paths reach a write without passing any ownership check.

**`AppProcessDensityProjection.applyMetrics`** (`:45-77`). When `route.mode ==
SYSTEM`, it takes a dedicated branch that computes
`systemServerWindowMetricsTargetDpi(...)` and, if that returns non-null, assigns
`metrics.densityDpi` at `:71` and returns. The idempotence guard
`shouldApplyMetrics` — which does call `metricsCarryRelativeResult` — sits at
`:78`, *after* that return. So in SYSTEM mode the guarded path is skipped
entirely and the unguarded one runs first.

**`ResourcesImplOverrideEngine`** (`:703`). Inside the apply path, `metrics.densityDpi
= result.densityDpi` runs unconditionally whenever `metrics != null`. Everything
that decides whether this write should happen already ran earlier in the method
(the gate, the reject branch, `applyToConfiguration`), but none of those
outcomes prevents this assignment: `gateDecision=REJECT` still reaches it because
the reject branch at `:426` is skipped for window-scoped `DERIVED` selections
(via `preservesWindowOrInsetProjection`). The capture confirms this — all 1897
records are REJECT and all 1897 reach the write.

## 5. Is this an intended consequence of adding features?

Partly, and the code says so directly.

`AppProcessDensityProjection`'s header comment reads "App-process DPI projection
shared by compat and system fallback paths" (`:12`). A compat mechanism was
generalized to also serve SYSTEM, because SYSTEM needs a fallback: `CONTEXT.md`
notes compat "can fix apps not reached by system route". Some apps cannot be
reached from `system_server`, so the app process has to be able to finish the job.

What was not carried over is the distinction between the two situations:

- **compat** — the app process is the owner, and writing is correct.
- **SYSTEM with a published result** — the app process is a guest, and writing
  is a bug.

`RelativeViewportOwnership` is the component meant to draw that line, and it does
draw it — for display-scoped configurations. Window-scoped ones bypass it. Since
the capture is 99.3% window-scoped, the mechanism is effectively absent in
practice.

So the answer to "did SYSTEM mode have to become this way for later features" is:
**the fallback needed to exist, but it was not given a guest mode.** The
ownership check exists and is correct; it is simply unreachable for the
configuration shape that dominates real usage.

## 6. What this does not claim

- It does not identify which of the writes produces 340. `:71` and `:703` both
  assign in SYSTEM mode and both could carry a wrong value; distinguishing them
  needs the Perfetto slices that are still not appearing.
- It does not claim `shouldDefer` returning `false` for window scope is itself
  wrong. A floating window genuinely is not the display result, and treating it
  as deferred would be incorrect. The question is what should happen *instead*
  for that case, which nothing currently answers.
- It does not propose a fix. The candidate directions are in
  `docs/modern-runtime-resync.md`; this document only establishes where the
  ownership boundary is missing and proves it with a measured zero.

## 7. What would settle it

A capture where `system_server_owns_relative_viewport` is non-zero would show the
mechanism can fire at all. A capture where it stays zero while `config|window|DERIVED`
dominates would confirm it is structurally unreachable rather than
data-dependent. The r420 capture is the second kind, once.
