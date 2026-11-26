# QQ Legacy Resource Read Churn Fix Plan

> Completed and archived on 2026-11-26. The current implementation and remaining evidence limits are
> recorded in the active Modern/Legacy runtime documents and the YukiHook migration record.

**Goal:** Make Legacy use the same resource-creation-first viewport ownership as Modern so
system-mode QQ does not rewrite every Resources getter call.

### Scope

- Reuse ModulePackagePlan.buildExecutionPlan with HookRuntimePolicy.fromStore.
- Pass ResourcesReadHookPolicy into the Legacy read-hook installer.
- Skip the Legacy Resources read hook entirely when neither viewport-read nor font-read gates are
  enabled.
- In a font-only read hook, apply only FontScaleOverride; never re-enter viewport projection.
- Preserve COMPAT read-time viewport behavior and SYSTEM ResourcesImpl/ResourcesManager behavior.

### Verification

- Build and install Modern/Legacy Debug APKs.
- Run focused JVM tests only after the implementation is complete.
- Run Legacy QQ cold-mini, long left-bottom resize, and restore with marker-backed
  screenshots/window dumps.
- Compare DPIS density transitions, max frame time, GC totals, and ResourcesRead call counts against
  the supplied Legacy diagnostic package.
