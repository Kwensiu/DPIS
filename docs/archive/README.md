# 归档说明

此目录存放已不在当前主线执行路径上的历史规格、计划与报告。

## 2026-12-11 归档

clean-room 架构重写已通过 cycle 分支并入 `main`。handoff 仅保留重写阶段的目标、决策和验证记录；当前实现以主线源码与活文档为准。

- `docs/architecture-refactor-handoff.md` -> `docs/archive/plans/architecture-refactor-handoff.md`

## 2026-09-16 归档

Compose 主工作区切页和系统字体大小工具页设计已落地，从 `docs/` 根目录迁出，避免把完成基线误读成待办或当前外观契约。

- `docs/compose-workspace-migration.md` -> `docs/archive/specs/compose-workspace-migration.md`
- `docs/system-font-scale-tool-ui.md` -> `docs/archive/specs/system-font-scale-tool-ui.md`

仍有效的约束已收到 `CONTEXT.md`（外观、inset、Wear、系统 `font_scale` 工具）和 `docs/font-routing.md`（该工具不在字体 mode tree 内）。

## 2026-09-13 归档

页面顶栏/滚动合同已落地，从活文档 `docs/superpowers/` 迁入归档。实现以 `PageScaffold`、`PageChromeTokens` 和 `PageTopBar` 为准。

- `docs/superpowers/specs/2026-09-12-page-chrome-contract.md` -> `docs/archive/specs/2026-09-12-page-chrome-contract.md`
- `docs/superpowers/plans/2026-09-12-page-chrome-contract.md` -> `docs/archive/plans/2026-09-12-page-chrome-contract.md`

## 2026-04-16 归档

- `superpowers/specs/2026-04-14-*`
- `superpowers/plans/2026-04-14-*`
- `superpowers/plans/2026-04-15-legacy-*`

## 归档原因

- 这些文档记录的是早期实验与迁移阶段信息。
- 将其移出活文档区可减少噪声，同时保留可追溯性。

## 重要说明

- 历史模块目录曾包含 `legacysmoke`、`yukismoke`。
- 当前 compat100 入口已由主模块 flavor 覆盖，不再保留 standalone legacy smoke 夹具。

## 2026-04-17 归档

将报告/状态文档从 `docs/` 迁移到 `docs/archive/reports/`，让顶层活文档聚焦当前实现，同时保留历史追踪。

- `docs/dpis-yuki-migration-status.md` -> `docs/archive/reports/dpis-yuki-migration-status.md`
- `docs/legacy-module-compare.md` -> `docs/archive/reports/legacy-module-compare.md`
- `docs/system-smoke-status.md` -> `docs/archive/reports/system-smoke-status.md`
- `docs/useful-files-full-analysis-2026-04-16.md` -> `docs/archive/reports/useful-files-full-analysis-2026-04-16.md`
- `docs/docs-curation-2026-04-17.md` -> `docs/archive/reports/docs-curation-2026-04-17.md`

## 2026-04-20 归档

按“完成即归档”整理文档，收敛活文档面，保留 `project-visual-map`、`final-validation-checklist` 与 1 份未收口的字体整理计划。

- 报告类迁移到 `archive/reports/`：
  - `docs/list-state-analysis-2026-04-18.md` -> `docs/archive/reports/list-state-analysis-2026-04-18.md`
  - `docs/structure-batch-tracker-2026-04-17.md` -> `docs/archive/reports/structure-batch-tracker-2026-04-17.md`
- superpowers 计划迁移到 `archive/superpowers/plans/`：
  - `docs/superpowers/plans/2026-04-17-font-independent-engine-refactor.md`
  - `docs/superpowers/plans/2026-04-17-font-stability-borrowing-checklist.md`
  - `docs/superpowers/plans/2026-04-17-per-app-font-size-sheet.md`
  - `docs/superpowers/plans/2026-04-18-app-list-topbar-and-paging.md`
  - `docs/superpowers/plans/2026-04-19-settings-other-about-hide-icon.md`
- superpowers 设计迁移到 `archive/superpowers/specs/`：
  - `docs/superpowers/specs/2026-04-18-app-list-topbar-and-paging-design.md`
  - `docs/superpowers/specs/2026-04-19-app-detail-actions-design.md`
  - `docs/superpowers/specs/2026-04-19-settings-other-about-hide-icon-design.md`

## 2026-05-12 归档

合并 compat100 重构后继续收敛活文档面。已完成或阶段性失效的 superpowers 计划、设计和验证报告迁入归档，避免把历史执行计划误读为当前主线。

- 报告类迁移到 `archive/reports/`：
  - `docs/reports/2026-04-23-next-phase-validation.md`
- superpowers 计划迁移到 `archive/superpowers/plans/`：
  - `docs/superpowers/plans/2026-04-18-font-hook-code-cleanup.md`
  - `docs/superpowers/plans/2026-04-22-app-detail-sheet-structure-and-layout-hardening.md`
  - `docs/superpowers/plans/2026-04-23-dpis-next-phase-full-execution-plan.md`
  - `docs/superpowers/plans/2026-04-23-help-tutorial-dialog-card-layout.md`
  - `docs/superpowers/plans/2026-04-24-mainactivity-phase1-architecture-upgrade.md`
  - `docs/superpowers/plans/2026-04-25-i18n-english-default-language-switch.md`
- superpowers 设计迁移到 `archive/superpowers/specs/`：
  - `docs/superpowers/specs/2026-04-23-help-tutorial-dialog-card-design.md`
  - `docs/superpowers/specs/2026-04-25-i18n-english-default-language-switch-design.md`

## 2026-09-08 归档

Prefill 会话与 Compose 展示清理已合入 `main`。把执行计划和对应设计移出活文档区，避免把已完成工作当成待办。

- 计划迁移到 `archive/plans/`：
  - `docs/superpowers/plans/2026-09-05-compose-presentation-cleanup.md`
  - `docs/superpowers/plans/2026-09-08-app-config-prefill-session.md`
- 设计迁移到 `archive/specs/`：
  - `docs/superpowers/specs/2026-09-08-app-config-prefill-session-design.md`
