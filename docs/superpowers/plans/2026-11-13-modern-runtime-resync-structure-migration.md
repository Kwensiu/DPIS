# Modern Runtime Resync Structure Migration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Reorganize the Modern runtime route document into a lossless structure that separates current architecture, active investigations, historical evidence, diagnostics, and maintenance rules without changing technical conclusions.

**Architecture:** Keep `docs/modern-runtime-resync.md` as the authoritative living route document, but give it explicit sections for baseline, investigations, evidence, history, diagnostics, and rules. Preserve every original event date, record/update date when known, status, uncertainty, and evidence boundary. Use a separate migration index during the transition so each old section has a traceable destination before any source block is moved.

**Tech Stack:** Markdown, UTF-8 without BOM, PowerShell/Python read-only audit scripts, Git diff and link checks.

---

### Task 1: Freeze the migration inventory

**Files:**
- Read: `docs/modern-runtime-resync.md`
- Read: `E:/System/Downloads/sections.csv`
- Read: `E:/System/Downloads/audit-report.md`
- Create: `docs/superpowers/plans/2026-11-13-modern-runtime-resync-migration-index.md`

- [x] **Step 1: Copy the current section inventory into a migration index**

  Record each H2/H3/H4 section with its original line range, detected event date, topic cluster, status, and proposed destination. Keep the original line range as an immutable reference until migration is complete.

- [x] **Step 2: Add explicit uncertainty fields**

  Use these values when evidence is incomplete: `event_date: unknown`, `recorded_or_updated: unknown`, `status: pending-confirmation`, and `evidence_level: code-only|JVM|device|mixed|inconclusive`.

- [x] **Step 3: Verify inventory completeness**

  Run a script that compares every heading in `sections.csv` with an entry in the migration index and prints missing or duplicate titles. Expected result: no missing headings and no duplicate mapping keys.

### Task 2: Define the stable document contract

**Files:**
- Modify: `docs/modern-runtime-resync.md`
- Read: `CONTEXT.md:167-232`
- Read: `docs/agents/domain.md`

- [x] **Step 1: Add the document scope and status contract**

  Define the meaning of `event_date`, `recorded_or_updated`, `status`, and `evidence_level` before any migrated material. State that a code/JVM result cannot be presented as device confirmation.

- [x] **Step 2: Add the current architecture baseline section**

  Move only rules supported by `CONTEXT.md` and current route evidence: viewport target model, apply strategies, system/compat ownership, font/viewport separation, and Modern API 101/102 compatibility. Keep unresolved `UNKNOWN` behavior and pending device verification explicitly marked.

- [x] **Step 3: Add the route-map section**

  Place the full tree, mode tree, font mode tree, route map, hook boundaries, and ownership model together. Preserve the existing terminology and do not infer new route behavior from diagrams alone.

### Task 3: Migrate active investigations by technical topic

**Files:**
- Modify: `docs/modern-runtime-resync.md`
- Modify: `docs/superpowers/plans/2026-11-13-modern-runtime-resync-migration-index.md`

- [x] **Step 1: Create the QQ/window ownership investigation cluster**

  Group the records currently at lines 236-362, 628-644, 2692-2800, and 2801-3143. Keep separate subsections for observed evidence, implementation adjustment, and unresolved interpretation.

- [x] **Step 2: Create the Resources/WindowMetrics investigation cluster**

  Group the ownership snapshot, Resources consumer, stale marker, generation, TTL, configuration, and WindowMetrics records. Preserve the distinction between display ownership and window-local Resources projection.

- [x] **Step 3: Create the density/Perfetto investigation cluster**

  Keep both Perfetto-off and trace-on captures, the corrected ladder interpretation, slice visibility findings, `sched` investigation, and the `404 -> 340` font-path observation in chronological evidence order.

- [x] **Step 4: Create the font route investigation cluster**

  Keep user-scoped transport, font-only Resources projection, font ownership gates, and font/viewport independence together while preserving their separate route responsibilities.

- [x] **Step 5: Create the WeChat investigation summary**

  Keep active, superseded, and rejected WeChat entries distinct. Link detailed app-specific evidence to `docs/private/wechat-dpi-runtime-notes.md` without duplicating its entire contents.

### Task 4: Separate historical records, diagnostics, and maintenance rules

**Files:**
- Modify: `docs/modern-runtime-resync.md`
- Read: `docs/lsposed-diagnostics.md`

- [x] **Step 1: Move historical experiments into a chronological appendix**

  Retain the 2026-10-19/20 multi-user experiments, 2026-10-22 font transport repair, 2026-10-28 ownership experiments, 2026-10-30 snapshot work, 2026-11-01 launch/window work, and 2026-11-02/03 QQ/Resources work with original dates and statuses.

- [x] **Step 2: Preserve `Experiment Ledger` as evidence, not current truth**

  Keep failed attempts, duplicate dates, and cross-topic entries. Add an index back to the topic sections instead of deleting or silently merging them.

- [x] **Step 3: Separate `Update Log` from event chronology**

  Keep it as a change log appendix. Do not use its entry order as proof of event order or current validity.

- [x] **Step 4: Move diagnostic runtime content into its own section**

  Keep `diagnostic.txt`, `lsposed-log.txt`, DpisLog mirror, marker/event transport, and runtime timeline together. Preserve the distinction between structured diagnostic output and raw LSPosed evidence.

- [x] **Step 5: Move `Living Document Rules` and `Safety Rules` into maintenance rules**

  Preserve the requirements to record failed/unused routes, use `active|inactive|superseded|rejected|unknown`, keep tree and ledger aligned, and review shared Modern/Legacy code.

### Task 5: Resolve empty and ambiguous records without deleting evidence

**Files:**
- Modify: `docs/modern-runtime-resync.md`
- Modify: `docs/superpowers/plans/2026-11-13-modern-runtime-resync-migration-index.md`

- [x] **Step 1: Mark the two empty QQ sections**

  Retain `2026-11-02 QQ floating-window evidence enrichment` and `2026-11-02 QQ dual-rectangle callback boundary` with `status: pending-confirmation` until their intended evidence is confirmed.

- [x] **Step 2: Annotate unresolved date semantics**

  Do not convert heading dates into record dates. Where the document does not distinguish them, retain the original date and mark `recorded_or_updated: unknown`.

- [x] **Step 3: Preserve evidence-level boundaries**

  Keep explicit statements such as JVM marker harness not proving cross-process `SystemProperties`, source fix not yet device-verified, and mixed device results.

### Task 6: Validate the migration as lossless

**Files:**
- Read: `docs/modern-runtime-resync.md`
- Read: `docs/superpowers/plans/2026-11-13-modern-runtime-resync-migration-index.md`

- [x] **Step 1: Compare technical token coverage**

  Compare dates, package names, class names, hook names, status labels, measured values, and evidence markers before and after migration. Any removed token requires an explicit reason in the migration index.

- [x] **Step 2: Check headings and internal links**

  Verify every migrated heading has one destination, every cross-reference resolves, and no empty section remains unmarked.

- [x] **Step 3: Review the complete diff**

  Confirm that only the target documentation and migration artifacts changed. Do not touch the existing unrelated worktree modifications.

- [x] **Step 4: Stop for user review**

  Present the migrated outline, unresolved date/status questions, and lossless comparison results before deleting, collapsing, or renaming any historical block.

---

## Migration invariants

- Original technical details, dates, measurements, and uncertainty remain available.
- A historical record is never promoted to a current baseline solely because it appears earlier or later in the file.
- A code or JVM result is not labeled device verified.
- `active`, `inactive`, `superseded`, `rejected`, and `unknown` remain distinct states.
- The two empty QQ headings remain visible until their intent is confirmed.
- `docs/modern-runtime-resync.md` remains the living route document after migration.
- The existing user modifications in the worktree are preserved.
