# Modern Runtime Evidence

These documents are the detailed records linked from
[`docs/modern-runtime-resync.md`](../modern-runtime-resync.md). The parent file
remains the route entrypoint and current baseline; these files retain complete
investigation and historical evidence.

| Document                                                                   | Scope                                                                                       |
|----------------------------------------------------------------------------|---------------------------------------------------------------------------------------------|
| [qq-window-ownership.md](qq-window-ownership.md)                           | QQ floating windows, missing `WindowMetrics`, and display/window ownership                  |
| [qq-compat-jank-findings-20261129.md](qq-compat-jank-findings-20261129.md) | QQ COMPAT ownership, manager-owned metrics isolation, and route/performance evidence limits |
| [qq-viewport-geometry-root-cause.md](qq-viewport-geometry-root-cause.md)   | Historical QQ geometry, ResourcesRead correlation, and unresolved jank hypotheses           |
| [resources-windowmetrics.md](resources-windowmetrics.md)                   | Resources snapshots, cache scope, stale markers, and configuration/metrics boundaries       |
| [density-perfetto.md](density-perfetto.md)                                 | Density writes, Perfetto captures, slices, and repeated-scaling interpretation              |
| [font-route-investigations.md](font-route-investigations.md)               | Font ownership, font-only projection, and user-scoped transport                             |
| [wechat-route.md](wechat-route.md)                                         | WeChat route records and status history                                                     |
| [diagnostic-runtime.md](diagnostic-runtime.md)                             | Diagnostic workload markers and runtime evidence contract                                   |
| [evidence-validation.md](evidence-validation.md)                           | Device, multi-user, JVM, system_server, and inconclusive validation                         |
| [history.md](history.md)                                                   | Historical experiments, failed attempts, and the Update Log                                 |

## Current source layout

- `viewport/model/`: immutable projection contracts and target/source data.
- `viewport/policy/`: route, scope, density, and target decisions.
- `viewport/state/`: identity baselines, episodes, registries, and settled state.
- `viewport/runtime/`: orchestration, publication, effects, and marker bridges.
- `viewport/platform/`: Android/Xposed hook boundaries for display and resources.
- `viewport/diagnostics/`: observation and evidence reporting only.

The ownership direction is
`source -> policy -> state -> decision -> effects -> platform -> diagnostics`; platform hooks must
not become independent policy owners.

Each source record keeps its original event-date wording, status, measurements,
and evidence limits. A code or JVM result is not device verification.

The pre-split line mapping is retained in
[`docs/superpowers/plans/2026-11-13-modern-runtime-resync-migration-index.md`](../superpowers/plans/2026-11-13-modern-runtime-resync-migration-index.md)
for audit purposes; production route documents do not depend on those old line
numbers.
