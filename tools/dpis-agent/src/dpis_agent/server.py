from __future__ import annotations

import os
import re
from pathlib import Path
from typing import Literal, Protocol, cast
from uuid import UUID

from mcp.server import MCPServer

from dpis_agent.adb_transport import AdbTransport
from dpis_agent.schema import (
    Capabilities,
    DiagnosticExportReceipt,
    DiagnosticSessionStatus,
    Diagnostics,
    Identity,
    MutationReceipt,
    PackageConfig,
    RuntimeState,
)

_PACKAGE_NAME = re.compile(r"[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)*\Z")


class AgentTransport(Protocol):
    def call(self, method: str, payload: dict[str, object]) -> dict[str, object]: ...
    def transfer_diagnostic_export(
        self,
        session_id: str,
        destination_directory: str | Path,
        content_size_bytes: int,
        sha256: str,
    ) -> Path: ...


class AgentCallError(RuntimeError):
    pass


def _identity(package_name: str, user_id: int) -> Identity:
    if not isinstance(package_name, str) or len(package_name) > 255 or not _PACKAGE_NAME.fullmatch(package_name):
        raise ValueError("package_name is invalid")
    if type(user_id) is not int or user_id < 0:
        raise ValueError("user_id must not be negative")
    return {"package_name": package_name, "user_id": user_id}

def _require_confirmation(value: bool | None, field: str) -> None:
    if value is not True:
        raise ValueError(f"{field} must be true")


def _session_id(value: str) -> str:
    if not isinstance(value, str):
        raise ValueError("session_id must be a canonical UUID")
    try:
        canonical = str(UUID(value))
    except (ValueError, TypeError, AttributeError) as error:
        raise ValueError("session_id must be a canonical UUID") from error
    if canonical != value:
        raise ValueError("session_id must be a canonical UUID")
    return canonical


def _destination_directory(value: str) -> Path:
    if not value.strip():
        raise ValueError("destination_directory is required")
    try:
        destination = Path(value).expanduser().resolve(strict=True)
    except OSError as error:
        raise ValueError("destination_directory must exist") from error
    if not destination.is_dir():
        raise ValueError("destination_directory must be a directory")
    return destination


MIN_DIAGNOSTIC_DURATION_SECONDS = 5
MAX_DIAGNOSTIC_DURATION_SECONDS = 300


def _call(
    transport: AgentTransport,
    method: str,
    payload: dict[str, object],
) -> dict[str, object]:
    response = transport.call(method, payload)
    error = response.get("error")
    if error is not None:
        raise AgentCallError(str(error))
    return response


def _call_mcp_lab(
    transport: AgentTransport,
    method: str,
    payload: dict[str, object],
) -> dict[str, object]:
    capabilities = _call(transport, "get_capabilities", {})
    if capabilities.get("mcp_adapter_enabled") is not True:
        raise AgentCallError("mcp_adapter_lab_gate_closed")
    return _call(transport, method, payload)


def create_server(transport: AgentTransport) -> MCPServer:
    server = MCPServer("DPIS local agent")

    @server.tool(description="Return the installed DPIS build and the allowlisted agent operations.")
    def get_capabilities() -> Capabilities:
        return cast(Capabilities, _call(transport, "get_capabilities", {}))

    @server.tool(description="Read stored package settings and separately resolved effective modes.")
    def read_package_config(package_name: str, user_id: int) -> PackageConfig:
        return cast(
            PackageConfig,
            _call(transport, "read_package_config", {"identity": _identity(package_name, user_id)}),
        )

    @server.tool(description="Atomically update the package viewport target through DPIS's package config owner.")
    def set_viewport_config(
        package_name: str,
        user_id: int,
        target_type: Literal["off", "absolute_dp", "relative_scale"],
        width_dp: int | None,
        scale_milli_percent: int | None,
        apply_mode: Literal["off", "auto", "system", "compat"],
    ) -> MutationReceipt:
        if target_type == "off" and (width_dp is not None or scale_milli_percent is not None):
            raise ValueError("off viewport target requires null width and scale")
        if target_type == "absolute_dp" and (width_dp is None or width_dp <= 0 or scale_milli_percent is not None):
            raise ValueError("absolute_dp requires a positive width and null scale")
        if target_type == "relative_scale" and (
            width_dp is not None or scale_milli_percent is None or not 30_000 <= scale_milli_percent <= 300_000
        ):
            raise ValueError("relative_scale requires a scale in 30000..300000 and null width")
        return cast(
            MutationReceipt,
            _call_mcp_lab(
                transport,
                "mutate_package_config",
                {
                    "identity": _identity(package_name, user_id),
                    "mutation": {
                        "kind": "viewport",
                        "target_type": target_type,
                        "width_dp": width_dp,
                        "scale_milli_percent": scale_milli_percent,
                        "apply_mode": apply_mode,
                    },
                },
            ),
        )

    @server.tool(description="Atomically update the package font scale through DPIS's package config owner.")
    def set_font_config(
        package_name: str,
        user_id: int,
        scale_percent: int | None,
        apply_mode: Literal["off", "system_emulation", "field_rewrite"],
    ) -> MutationReceipt:
        if scale_percent is not None and not 50 <= scale_percent <= 300:
            raise ValueError("scale_percent must be null or in 50..300")
        return cast(
            MutationReceipt,
            _call_mcp_lab(
                transport,
                "mutate_package_config",
                {
                    "identity": _identity(package_name, user_id),
                    "mutation": {
                        "kind": "font",
                        "scale_percent": scale_percent,
                        "apply_mode": apply_mode,
                    },
                },
            ),
        )

    @server.tool(description="Set or clear the package's selected typeface using the canonical package writer.")
    def set_typeface(package_name: str, user_id: int, typeface_id: str | None) -> MutationReceipt:
        if typeface_id is not None and not typeface_id.strip():
            raise ValueError("typeface_id must be null or non-empty")
        return cast(
            MutationReceipt,
            _call_mcp_lab(
                transport,
                "mutate_package_config",
                {
                    "identity": _identity(package_name, user_id),
                    "mutation": {"kind": "typeface", "typeface_id": typeface_id},
                },
            ),
        )

    @server.tool(description="Enable or disable DPIS for one owner-scoped package identity.")
    def set_package_enabled(package_name: str, user_id: int, enabled: bool) -> MutationReceipt:
        return cast(
            MutationReceipt,
            _call_mcp_lab(
                transport,
                "mutate_package_config",
                {
                    "identity": _identity(package_name, user_id),
                    "mutation": {"kind": "dpis_enabled", "enabled": enabled},
                },
            ),
        )

    @server.tool(description="Set or clear the supported WeChat DPI override for an owner-scoped package.")
    def set_wechat_dpi(package_name: str, user_id: int, dpi: int | None) -> MutationReceipt:
        return cast(
            MutationReceipt,
            _call_mcp_lab(
                transport,
                "mutate_package_config",
                {
                    "identity": _identity(package_name, user_id),
                    "mutation": {"kind": "wechat_dpi", "dpi": dpi},
                },
            ),
        )

    @server.tool(description="Read the current runtime property projection without publishing or recovering it.")
    def read_runtime_state(package_name: str, user_id: int) -> RuntimeState:
        return cast(
            RuntimeState,
            _call(transport, "read_runtime_state", {"identity": _identity(package_name, user_id)}),
        )

    @server.tool(description="Read bounded DPIS app logs and current capture advertisement; does not start or export diagnostics.")
    def read_diagnostics(limit: int = 100) -> Diagnostics:
        if not 1 <= limit <= 100:
            raise ValueError("limit must be in 1..100")
        return cast(Diagnostics, _call(transport, "read_diagnostics", {"limit": limit}))

    @server.tool(description="Start a confirmed DPIS root diagnostic for one exact package/user; the target is restarted and stopped after capture.")
    def start_diagnostic(
        package_name: str,
        user_id: int,
        duration_seconds: int,
        confirm_root_restart_and_post_capture_stop: bool,
    ) -> DiagnosticSessionStatus:
        _require_confirmation(confirm_root_restart_and_post_capture_stop, "confirm_root_restart_and_post_capture_stop")
        if not MIN_DIAGNOSTIC_DURATION_SECONDS <= duration_seconds <= MAX_DIAGNOSTIC_DURATION_SECONDS:
            raise ValueError(
                f"duration_seconds must be in {MIN_DIAGNOSTIC_DURATION_SECONDS}..{MAX_DIAGNOSTIC_DURATION_SECONDS}"
            )
        return cast(
            DiagnosticSessionStatus,
            _call_mcp_lab(
                transport,
                "start_diagnostic",
                {
                    "identity": _identity(package_name, user_id),
                    "duration_seconds": duration_seconds,
                    "confirm_root_restart_and_post_capture_stop": confirm_root_restart_and_post_capture_stop,
                },
            ),
        )

    @server.tool(description="Read the current diagnostic session without changing or stopping it.")
    def diagnostic_status() -> DiagnosticSessionStatus:
        return cast(DiagnosticSessionStatus, _call(transport, "diagnostic_status", {}))

    @server.tool(description="Stop only the active diagnostic session identified by its returned session ID.")
    def stop_diagnostic(session_id: str, confirm_stop_active_diagnostic: bool) -> DiagnosticSessionStatus:
        _require_confirmation(confirm_stop_active_diagnostic, "confirm_stop_active_diagnostic")
        canonical_session_id = _session_id(session_id)
        return cast(
            DiagnosticSessionStatus,
            _call_mcp_lab(
                transport,
                "stop_diagnostic",
                {
                    "session_id": canonical_session_id,
                    "confirm_stop_active_diagnostic": confirm_stop_active_diagnostic,
                },
            ),
        )

    @server.tool(description="Confirm sensitive export of a completed stopped session to an explicit host directory.")
    def export_diagnostic(
        session_id: str,
        confirm_sensitive_export: bool,
        destination_directory: str,
    ) -> DiagnosticExportReceipt:
        _require_confirmation(confirm_sensitive_export, "confirm_sensitive_export")
        canonical_session_id = _session_id(session_id)
        destination = _destination_directory(destination_directory)
        receipt = _call_mcp_lab(
            transport,
            "export_diagnostic",
            {
                "session_id": canonical_session_id,
                "confirm_sensitive_export": confirm_sensitive_export,
            },
        )
        if receipt.get("session_id") != canonical_session_id:
            raise AgentCallError("diagnostic_export_session_mismatch")
        content_size_bytes = receipt.get("content_size_bytes")
        sha256 = receipt.get("sha256")
        if type(content_size_bytes) is not int or content_size_bytes < 0 or not isinstance(sha256, str):
            raise AgentCallError("diagnostic_export_metadata_invalid")
        path = transport.transfer_diagnostic_export(
            canonical_session_id,
            destination,
            content_size_bytes,
            sha256,
        )
        return {
            "session_id": canonical_session_id,
            "file_name": path.name,
            "content_size_bytes": content_size_bytes,
            "sha256": sha256,
            "destination": str(path),
        }

    return server


def main() -> None:
    serial = os.environ.get("DPIS_AGENT_ADB_SERIAL")
    try:
        transport = AdbTransport(serial)
    except ValueError as error:
        raise SystemExit(str(error)) from error
    create_server(transport).run()


if __name__ == "__main__":
    main()
