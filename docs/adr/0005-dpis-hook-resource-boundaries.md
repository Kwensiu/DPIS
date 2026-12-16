# ADR 0005: DPIS Hook And Resource Ownership Boundaries

## Status

Accepted for staged migration. The migration is not complete until each stage's stop condition and
verification gate passes.

## Context

DPIS currently has separate Modern and Legacy entry implementations, shared planning types, and
resource projection code split between AppProcessDensityProjection, ResourceProjectionRegistry,
ResourcesImplOverrideEngine, ResourcesManagerHookInstaller, ResourcesImplHookInstaller, and
ResourcesReadHookInstaller. The first resource projection consolidation is committed in 496b1f58,
but the handoff identifies remaining ownership overlap.

LuckyTool demonstrates a single YukiHook entry with leaf Hooker objects. ColorOSNotifyIcon
demonstrates a shared HookEntry with thin ModernHookEntry and LegacyHookEntry delegates,
flavor-specific YukiHook runtimes, and lifecycle release. DPIS adopts the entry shape, but retains
its own dynamic package configuration, route ownership, generation, scope episodes, resource
identity, projection decisions, and diagnostics.

## Decision

YukiHook is the target Hook infrastructure owner. It owns generated framework entry, lifecycle
dispatch and supported Modern/Legacy integration. Registration and handle lifecycle move to it only
when public APIs preserve the contracts below; minimal flavor-owned native exceptions remain where
they do not. DPIS owns configuration, HookExecutionPlan, route ownership, generation, scope,
resource projection, font semantics, mutation policy and diagnostics.

The shared lifecycle implementation is RuntimeCoordinator and lives under runtime.
Framework-independent registration uses HookBackend under runtime/hooks. Modern and Legacy source
sets provide thin ModernHookEntry and LegacyHookEntry classes. No shared HookEntry wraps framework
callbacks: each flavor converts its own callbacks before invoking the shared coordinator.
DpisYukiModule and YukiHook-prefixed DPIS semantic types are not created because package paths and
responsibilities already provide that context.

YukiHook1.5.1 public APIs do not expose stable hook IDs, arbitrary numeric priority,
previous-generation handle adoption or a PackageParam at every early Modern event. Public DSL
registration also catches target installation failures and its deprecated hooked/failure observers
are no-ops: a returned handle cannot satisfy synchronous installation/retry contracts. Keep one
minimal native API102 backend and one Legacy classic registration boundary for callers that require
that receipt. Legacy still consumes real loadZygote/loadSystem/loadApp dispatch and retains prefork
timing. Never synthesize PackageParam, depend on internal bridges, or defer installation to make it
appear fully migrated. These are upstream capability exceptions, not second business runtimes;
remove them when public APIs preserve equivalent behavior, failure recovery, identity and timing.

The plan uses these responsibilities:

- model: values and stable data contracts;
- policy: pure route, ownership, and target rules;
- state: identity, generation, scope episode, cache, and settled state;
- projection: projection coordination, decisions, and platform appliers;
- hooks: target lookup, callback extraction, and framework registration;
- fallback: bounded compatibility behavior while the old ResourcesRead resolver is being removed;
- diagnostics: observation only, never a second production state owner.

Normal DPIS logic paths use at most two responsibility directory segments below io/github/kwensiu/dpis, for
example resources/projection, viewport/policy, and runtime/hooks. Source sets do not count as logic
segments. Further nesting requires a documented owner, a real boundary, and a removal or merge
condition.

Runtime files must remain focused enough to review without reconstructing several unrelated state
machines. The migration cleanup targets roughly 200–600 lines per substantial owner; thousand-line
files require an explicit cohesive-responsibility justification and cannot be accepted merely
because their implementation existed before the migration. Do not meet this rule by minifying,
moving half a class into extension functions, adding forwarding aliases or sharing mutable state
through broad internal visibility.

ResourceSourceBaseline in ResourceProjectionRegistry is the paired physical source snapshot bound to
strict resource identity, package and generation. Scope belongs to ScopeEpisodeCoordinator and
ResourceProjectionDecision. AppProcessDensityProjection separately owns partial
Configuration/DisplayMetrics source and output records through ResourceProjectionState: its keys can
have nullable scope identity, and its target/output matching contract differs from the registry's
first-bound paired snapshot. Each has one business owner; these are not equivalent duplicate maps
and must not be merged merely to reduce their count. A later merge requires a model that preserves
partial input, strict identity, target invalidation and source rejection, plus the device gate.

ResourcesRead becomes an identity-linked decision consumer first. Its existing resolver remains only
as an explicitly named fallback until creation/update decision hits, miss fallback, Modern/Legacy
route scenarios, and cold-mini/resize/restore device evidence satisfy the deletion gate.

The old ModuleMain and LegacyModuleHook may remain as source rollback points during migration, but
an APK must never expose two effective production entries. After the generated YukiHook entries and
runtime evidence pass, old metadata and old registration paths are deleted.

## Structural Compliance

The target names, ownership boundaries, directory depth, and dependency direction are mandatory for
every touched route. A touched class that violates them must be renamed, moved, split, or rewritten
in the same migration. Compatibility aliases and duplicate implementations are not accepted as the
target.

When a related violation is too large for the current phase, the migration records it in an
independent deferred structural debt register with the file/symbol, violated rule, intended
correction, owner phase, reason for deferral, and deletion/merge condition. Such an item is not
considered complete and cannot be silently carried forward.

## Consequences

### Positive

- one Hook infrastructure owner and one effective entry per flavor;
- resource identity, scope episode, decision, applier, and fallback have distinct owners;
- shared DPIS semantics remain independent of YukiHook and Xposed callback types;
- each migration phase has a finite file scope, a stop condition, and a rollback commit.

### Negative

- the migration temporarily requires source rollback points while keeping metadata single-entry;
- YukiHook dependency/compiler/runtime compatibility must be verified before production metadata
  changes;
- ResourceSourceBaseline scope independence cannot be claimed until runtime evidence completes;
- ResourcesRead cannot be deleted from JVM evidence alone.

## Non-Goals

- no whole-repository naming cleanup;
- no Compose or unrelated Java/UI migration;
- no QQ performance claim or attempt to fix QQ-owned Fetching RGB/GC work;
- no WeChat, HyperOS, Rust, or Flutter route migration before the shared Hook and resource
  boundaries stabilize;
- no permanent compatibility aliases, dual production entries, or temporary directories as target
  architecture.

## Migration Gates

1. Baseline inventory and ownership map are documented.
2. Pure projection model is separated from Android writes.
3. Resource identity and scope state have one owner each.
4. ResourcesImpl has one projection decision path and one stored Metrics writer.
5. ResourcesRead has one decision-hit path and one bounded fallback.
6. HookExecutionPlan owns install selection and order.
7. Modern and Legacy each have one effective YukiHook entry with preserved capability and timing
   semantics.
8. Transitional paths are deleted only after their individual evidence gates pass.
