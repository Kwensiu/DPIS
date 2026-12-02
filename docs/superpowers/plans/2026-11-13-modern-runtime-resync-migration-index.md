# Modern Runtime Resync Migration Index

This is a lossless migration index for `docs/modern-runtime-resync.md`. It is
an execution aid, not a replacement for the living route document. Original
line ranges refer to the audited file before structural migration. Dates in
the source are preserved as event-date candidates; they are not assumed to be
record/update dates.

## Status and Evidence Vocabulary

- `active`: current route or investigation remains in use.
- `inactive`: retained historical route or observation that is no longer used.
- `superseded`: a later evidence-backed record replaced the interpretation.
- `rejected`: the proposed route or explanation was ruled out.
- `unknown`: source does not establish current status.
- `pending-confirmation`: empty, incomplete, or awaiting user/code/device confirmation.
- `code-only`: source or static implementation evidence.
- `JVM`: unit or host-side verification.
- `device`: physical/device runtime verification.
- `mixed`: multiple evidence levels with different outcomes.
- `inconclusive`: evidence exists but does not decide the question.

## Section Mapping

| Source lines | Source heading/group | Destination | Initial classification | Notes |
|---:|---|---|---|---|
| 1-10 | App-process density projection baseline; Frozen owner, baseline, and scope contract | Current Architecture Baseline | code-only/JVM, device status to confirm | Preserve UNKNOWN behavior and generation target contract. |
| 11-16 | Reuse the resolved Resources viewport route | Baseline; Resources/WindowMetrics Investigation | active candidate | Separate rule from its validation evidence. |
| 17-79 | Generated launch lifecycle state machine | Route Map; Resources/WindowMetrics Investigation | active candidate | Keep generated-state-machine evidence distinct from route policy. |
| 80-94 | Density write trace session boundaries | Density/Perfetto Investigation | active investigation | Preserve trace session scope. |
| 95-146 | Ownerless font observation; Diagnostic workload markers | Font Route Investigation; Diagnostic Runtime Contract | active/inconclusive | Keep workload markers linked to their captures. |
| 147-235 | Resources cache; display inset; font-metrics boundary; transient configuration; actual-bounds detector | Resources/WindowMetrics Investigation; Font Route Investigation | mixed | Do not merge font and viewport responsibilities. |
| 236-260 | QQ diagnostic 2036 display-pixel ownership | QQ/Window Ownership Investigation | active investigation | Preserve display-pixel evidence. |
| 261-277 | QQ floating-window resource route remains installed | QQ/Window Ownership Investigation | active candidate | Keep route-install evidence separate from visual effect. |
| 278-309 | Marker user scope and system_server hook selection | Route Map; Multi-user Evidence | active candidate | Preserve user-0/system_server identity boundary. |
| 310-311 | QQ floating-window evidence enrichment | QQ/Window Ownership Investigation | pending-confirmation | Empty source section; do not delete. |
| 312-313 | QQ dual-rectangle callback boundary | QQ/Window Ownership Investigation | pending-confirmation | Empty source section; do not delete. |
| 314-362 | Font-only Resources route boundary | Font Route Investigation | active candidate | Preserve font-only vs viewport ownership distinction. |
| 363-388 | Floating-window projection correction; launch ownership repair | QQ/Window Ownership Investigation; Historical Experiments | mixed | Keep implementation correction and historical evidence linked. |
| 389-509 | Window evidence; unified process snapshot; Resources consumers; snapshot cleanup | Resources/WindowMetrics Investigation | active candidate | One ownership/snapshot cluster. |
| 510-533 | App-process route snapshot for hot reads | Resources/WindowMetrics Investigation | active candidate | Preserve hot-read and snapshot semantics. |
| 534-549 | Viewport runtime audit; stable source baseline | Current Baseline; Evidence and Validation | mixed | Device A/B remains pending where stated. |
| 550-604 | Font decision snapshot; stale system evidence; prior system marker | Font Route Investigation; Historical Experiments | mixed | Preserve supersession/status wording. |
| 605-679 | Font-enabled gate; QQ font metrics; redundant hooks; startup overhead | Font Route Investigation; Historical Experiments | mixed | Keep performance evidence separate from ownership rule. |
| 680-868 | System result protection at 2px display baseline | Current Baseline; Historical Experiments | mixed | Preserve 2px boundary and device evidence. |
| 869-927 | Multi-user configuration delivery probe | Multi-user Evidence; Historical Experiments | mixed | Preserve failed and partial runs. |
| 928-970 | P1 local-authority device verification | Evidence and Validation | device/mixed | Keep exact user/device scope. |
| 971-1013 | P1 remote snapshot source/value verification | Evidence and Validation | device/mixed | Do not infer successful delivery from source values alone. |
| 1014-1059 | User 999 Chrome without app-process entry | Multi-user Evidence; Historical Experiments | inconclusive/mixed | Preserve app-process entry absence. |
| 1060-1102 | Compat mode requires target app scope | Current Baseline; Historical Experiments | active candidate | Confirm against current code before promoting. |
| 1103-1143 | system_server per-user gate feasibility experiment | Multi-user Evidence; Historical Experiments | experiment | Keep feasibility separate from shipped behavior. |
| 1144-1160 | Living Document Rules | Maintenance and Agent Rules | active rule | Normative source for status and ledger alignment. |
| 1161-1229 | WeChat Relative Ownership Adjustment | WeChat Route Summary; Active Investigations | mixed | Preserve status and evidence boundary. |
| 1230-1235 | Current Question | Open Questions | active question | Move without converting it to a conclusion. |
| 1236-1252 | Window Semantics | Current Architecture Baseline | baseline candidate | Concepts: capability, policy, state, geometry. |
| 1253-1300 | 102 Coexistence Plan | Modern API 101/102 Compatibility | active policy | Preserve 101 fallback and 102 capability boundaries. |
| 1301-1340 | Preference Boundary (LSPosed 2.3) | Modern API 101/102 Compatibility; Maintenance Rules | active policy | Keep host capability details. |
| 1341-1373 | Route Map | Route Map and Ownership Model | index | Reconcile with Full/Mode/Font trees. |
| 1374-1505 | Feedback Diagnostic Runtime Timeline | Diagnostic Runtime Contract | active/in-progress | Keep structured vs raw LSPosed evidence separate. |
| 1506-1682 | Full Tree; Mode Tree; Font Mode Tree | Route Map and Ownership Model | index | Treat as maps, not independent conclusions. |
| 1683-1782 | WeChat Route Notes | WeChat Route Summary; Historical Evidence | mixed | Preserve active, superseded, rejected entries. |
| 1783-1817 | 101 / 100 Boundary | Modern API 101/102 Compatibility | baseline candidate | Keep Legacy boundary explicit. |
| 1818-1896 | Experiment Ledger | Historical Experiments; Appendix Event Ledger | historical index | Failed attempts and duplicate dates remain. |
| 1897-1912 | Safety Rules | Maintenance and Agent Rules | active rule | Preserve shared Modern/Legacy review constraints. |
| 1913-2530 | Update Log | Appendix Change Log | historical change log | Do not treat order as event chronology. |
| 2531-2598 | User-scoped font transport repair | Font Route Investigation; Multi-user Evidence; Historical Experiments | mixed/device | Preserve UTC+08 crossing-midnight note. |
| 2599-2632 | Window/display consumer boundary; generation-scoped cache | Resources/WindowMetrics Investigation | active candidate | Link to earlier snapshot records. |
| 2633-2706 | Resources metrics ownership; stale marker; return transition; launch mutation; QQ secondary window | QQ/Window Ownership; Resources/WindowMetrics | mixed | Preserve per-window ownership distinctions. |
| 2707-2800 | Window configuration without WindowMetrics evidence; 2026-11-03 subentries | QQ/Window Ownership; Resources/WindowMetrics | active investigation | Main current QQ/window evidence block. |
| 2801-2850 | What QQ scroll captures ruled out | Density/Perfetto Investigation | inconclusive/active | Preserve ruled-out hypotheses. |
| 2851-2936 | Perfetto-off density values; repeated-scaling ladder | Density/Perfetto Investigation | superseded interpretation possible | Keep original ladder reading and later correction. |
| 2937-2989 | Trace-on capture corrects ladder reading | Density/Perfetto Investigation | active evidence | Explicitly link to previous interpretation. |
| 2990-3021 | Density writes carry a slice | Density/Perfetto Investigation | active evidence | Preserve slice association. |
| 3022-3053 | Trace points invisible; gate reading wrong | Density/Perfetto Investigation | corrected/inconclusive | Keep cause and correction. |
| 3054-3090 | `sched` was not reason slices missing | Density/Perfetto Investigation | rejected hypothesis | Preserve rejected explanation. |
| 3091-3143 | Font path writes 404 back to 340 | Font Route; Density/Perfetto Investigation | active investigation | Keep exact values and route context. |
| 3144-3153 | Environment write surface matrix | Route Map; Evidence Index | active index | Preserve matrix as a cross-route reference. |
| 3154-3167 | Compat fixed-point input gate | Current Baseline; Active Investigations; Open Questions | pending confirmation | JVM marker harness does not prove cross-process SystemProperties. |

## Migration Invariants

1. Every source heading above has exactly one primary destination and may have
   secondary cross-references.
2. Source line ranges remain valid until the structural migration is complete.
3. No status is upgraded from JVM/code evidence to device verification without
   explicit device evidence.
4. Empty sections remain visible and are marked `pending-confirmation`.
5. `Experiment Ledger` and `Update Log` remain distinct artifacts.
6. Historical records are retained even when a later record supersedes their
   interpretation.

## Execution Status

The lossless structural migration was applied to
`docs/modern-runtime-resync.md` on 2026-11-13. The source H2 records and the
selected WindowMetrics/density/font H3 investigation records were regrouped
under the new sections. The original source line ranges in this index remain
the pre-migration provenance references. The migrated document passed the
provided Markdown audit with zero duplicate titles and retained both empty QQ
records as `pending-confirmation`.
