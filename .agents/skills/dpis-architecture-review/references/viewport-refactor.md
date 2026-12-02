# DPIS Viewport Refactor Runbook

Load this reference only when the task changes the shared Viewport source/result model, baseline ownership, ResourcesImpl/ResourcesManager/ResourcesRead projection paths, or their publication and diagnostics. For other architecture reviews, skip it. Read `CONTEXT.md`, the applicable runtime route document, and current callers before applying any invariant here; this runbook does not replace current source evidence.

## Model gate

Before connecting a resolver, Resources entry point, or publication path, verify:

- Resolution explicitly distinguishes `FRESH_SOURCE`, `ALREADY_APPLIED_RESULT`, `BORROWED_DISPLAY_RESULT`, `PASS_THROUGH`, and `NO_DECISION`. `PASS_THROUGH` is not missing information; do not infer state from nullable source or reason strings.
- Unknown display episode remains explicitly unknown. Never use `0L` or another default as a real episode, or establish/reuse a cross-episode baseline without a confirmed episode.
- Result identity includes source signature, result signature, generation, scope, episode, and provenance.
- One owner controls baseline reads/writes and invalidation across resource identity, scope, generation, and episode. Marker, registry, resolver-local map, or publication must not become a second state owner.
- Evidence includes type definitions, construction constraints, identity comparison, episode checks, and callers. If the model gate fails, stop before resolver or Resources-entry wiring.

## Ownership and rollout

Keep the chain one-way:

`source -> scope/owner -> target -> resolution -> effects -> publication -> observation`

Source describes Android-provided facts; target is policy output; resolution records a source-to-result decision; effects are planned mutations; publication records delivery; observation records facts and markers. Do not let these roles impersonate one another.

Review ResourcesImpl, ResourcesManager, and ResourcesRead as distinct entry points, documenting each path's reads, decisions, writes, publication, and early exits. They must not independently recompute the same policy, own parallel baselines, or publish the same result twice. Long-lived generation, resource identity, scope/display episode, settled-target, and marker state each need one owner and explicit invalidation.

Roll out in gated phases:

1. Establish the model and state owner.
2. Migrate coordinator/resolver against that model.
3. Migrate the three Resources entry points and publication.

Do not start a later phase until the prior phase's contracts and focused verification pass. Keep structural migration separate from test cleanup when old tests encode the structure being replaced; retain independent product-rule assertions and replace stale tests only after new behavior evidence exists. Use authorized-device evidence for runtime behavior that JVM tests cannot establish.

## Duplicate-write diagnosis

Distinguish three cases using callers, implementation, history, and tests:

- Duplicate installation: the same flavor/entry registers the same hook twice.
- Duplicate rewrite: one Resources identity has already received the settled/stored result, then a later decision miss rewrites it in the same callback path.
- Normal multi-identity work: separate identity, scope, generation, or episode receives its own valid projection.

Keep baseline/projection/rejected memo ownership in the established projection owner. Registries must not reflect internal `mResourcesImpl`; publication must not become a second route/state owner; stored metrics writes need one writer. Prefer consuming an already-applied `ResourcesImpl.mMetrics`, stored metrics, or settled result when identity matches. A miss must not disable the whole ResourcesRead path or recompute an already settled target from a getter argument. Preserve creation-time writes, read fallback, window/display scope, generation, and markers.

## Completion evidence

For a Viewport model or route change, report separately:

- model gate and resolver/entry wiring state;
- focused tests and source-wiring checks, when applicable;
- full unit suite and Modern/Legacy builds when required by the change scope;
- authorized device behavior for runtime claims, including the exact exercised lifecycle/interaction;
- old owner, package, reflection entry, type, caller, and source-smoke residue where a migration renamed them.

A focused pass is not a full-suite result. A build is not device evidence. If the device is unavailable, report runtime behavior as unverified rather than blocking unrelated static review.
