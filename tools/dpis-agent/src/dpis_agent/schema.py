from __future__ import annotations

from typing import Literal, TypedDict


class Identity(TypedDict):
    package_name: str
    user_id: int


class Capabilities(TypedDict):
    api_version: int
    supported_api_version: int
    api_compatible: bool
    app_version: str
    build_id: str
    build_variant: str
    debug_only: bool
    debug_adapter_enabled: bool
    mcp_adapter_enabled: bool
    operations: list[str]
    mutations: list[str]


class StoredConfig(TypedDict):
    viewport_type: str
    viewport_width_dp: int | None
    viewport_scale_milli_percent: int | None
    viewport_apply_mode: str
    font_scale_percent: int | None
    font_apply_mode: str
    typeface_id: str | None
    font_hook_domains_raw: str | None
    dpis_enabled: bool | None
    wechat_dpi: int | None


class EffectiveConfig(TypedDict):
    system_hooks_enabled: bool
    viewport_mode: str
    font_mode: str


class PackageConfig(TypedDict):
    identity: Identity
    stored: StoredConfig
    effective: EffectiveConfig


class MutationReceipt(TypedDict):
    persisted: bool
    projection_status: str
    configuration: PackageConfig | None


class ProjectedConfig(TypedDict):
    viewport_type: str | None
    viewport_width_dp: int | None
    viewport_scale_milli_percent: int | None
    viewport_apply_mode: str | None
    font_scale_percent: int | None
    font_apply_mode: str | None
    typeface_id: str | None


class RuntimeState(TypedDict):
    identity: Identity
    projected: ProjectedConfig
    diagnostic_capture_advertised: bool
    diagnostic_capture_discovery: str


class DiagnosticLog(TypedDict):
    timestamp_millis: int
    timestamp: str
    level: str
    source: str
    process: str
    package_name: str
    tag: str
    message: str


class Diagnostics(TypedDict):
    capture_advertised: bool
    capture_discovery: str
    recent_logs: list[DiagnosticLog]


class DiagnosticSessionStatus(TypedDict):
    session_id: str | None
    phase: Literal["idle", "preparing", "capturing", "packaging", "ready", "failed", "cancelled"]
    target_identity: Identity | None
    duration_seconds: int | None
    target_restart_requested: bool
    target_restarted: bool
    target_stop_after_capture: bool
    target_stopped: bool


class DiagnosticExportReceipt(TypedDict):
    session_id: str
    file_name: str
    content_size_bytes: int
    sha256: str
    destination: str
