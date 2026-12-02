# Viewport Auto Fallback Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development
> (recommended) or superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Make Viewport AUTO keep working when the system-server route is unavailable while
preserving explicit SYSTEM fail-closed behavior.

**Architecture:** AUTO remains system-first, but the immutable app-process route retains an explicit
compat fallback candidate. A matching system marker owns display results; an unresolved AUTO route
may project through app-process Resources and density-only Display hooks. Explicit SYSTEM remains
fail-closed. Modern and Legacy flavor entrypoints reuse the shared policy; YukiHook/libxposed
capabilities remain installation/diagnostic aids, not proof of route effectiveness.

**Tech Stack:** Kotlin, Android Xposed/libxposed shared runtime, JUnit4, Modern/Legacy Gradle
flavors.

---

### Task 1: Preserve AUTO in the frozen route

- [ ] Add requested mode and auto fallback state to the shared execution/snapshot route.
- [ ] Keep explicit SYSTEM unresolved routes closed.
- [ ] Add focused tests for AUTO unresolved versus explicit SYSTEM unresolved.

### Task 2: Install the guarded compat candidate

- [ ] Enable the Resources read path for AUTO fallback.
- [ ] Allow the existing Display/Window installers to consume the AUTO fallback route without
  changing display geometry ownership.
- [ ] Keep system marker ownership and explicit COMPAT behavior unchanged.

### Task 3: Verify and document

- [ ] Cover frozen AUTO absolute/relative targets, marker hit/miss, and planner hook decisions.
- [ ] Update Modern and Legacy runtime route documents with the guarded dual-candidate semantics and
  API capability boundary.
- [ ] Run focused tests, Modern/Legacy debug builds, and the required device installation/validation
  where available.
