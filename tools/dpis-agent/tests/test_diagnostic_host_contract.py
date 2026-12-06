from __future__ import annotations

import asyncio
import tempfile
import unittest
from pathlib import Path

from mcp.client import Client

from dpis_agent.server import (
    _destination_directory,
    _identity,
    _require_confirmation,
    _session_id,
    create_server,
)

SESSION_ID = "5892f743-642c-4893-9e95-c88e9612b39d"


class FakeTransport:
    def __init__(self, mcp_adapter_enabled: bool = True) -> None:
        self.mcp_adapter_enabled = mcp_adapter_enabled
        self.calls: list[tuple[str, dict[str, object]]] = []
        self.transfers: list[tuple[str, str, int, str]] = []
        self.status: dict[str, object] = {
            "session_id": None,
            "phase": "idle",
            "target_identity": None,
            "duration_seconds": None,
            "target_restart_requested": False,
            "target_restarted": False,
            "target_stop_after_capture": False,
            "target_stopped": False,
        }

    def call(self, method: str, payload: dict[str, object]) -> dict[str, object]:
        self.calls.append((method, payload))

        if method == "get_capabilities":
            return {
                "debug_adapter_enabled": False,
                "mcp_adapter_enabled": self.mcp_adapter_enabled,
            }
        if method == "read_runtime_state":
            return {
                "identity": payload["identity"],
                "projected": {
                    "viewport_type": None,
                    "viewport_width_dp": None,
                    "viewport_scale_milli_percent": None,
                    "viewport_apply_mode": None,
                    "font_scale_percent": None,
                    "font_apply_mode": None,
                    "typeface_id": None,
                },
                "diagnostic_capture_advertised": False,
                "diagnostic_capture_discovery": "none",
            }
        if method == "start_diagnostic":
            self.status = {
                "session_id": SESSION_ID,
                "phase": "preparing",
                "target_identity": payload["identity"],
                "duration_seconds": payload["duration_seconds"],
                "target_restart_requested": True,
                "target_restarted": False,
                "target_stop_after_capture": True,
                "target_stopped": False,
            }
            return self.status
        if method == "diagnostic_status":
            return self.status
        if method == "stop_diagnostic":
            self.status = {**self.status, "phase": "cancelled"}
            return self.status
        if method == "export_diagnostic":
            return {"session_id": SESSION_ID, "content_size_bytes": 19, "sha256": "a" * 64}
        return {}

    def transfer_diagnostic_export(
        self,
        session_id: str,
        destination_directory: str | Path,
        content_size_bytes: int,
        sha256: str,
    ) -> Path:
        self.transfers.append((session_id, str(destination_directory), content_size_bytes, sha256))
        return Path(destination_directory) / f"dpis-diagnostic-{session_id}.zip"


class DiagnosticHostContractTest(unittest.TestCase):
    def test_start_and_export_require_explicit_confirmation(self):
        for value in (False, None):
            with self.subTest(value=value), self.assertRaisesRegex(ValueError, "must be true"):
                _require_confirmation(value, "confirm_root_restart_and_post_capture_stop")
        with self.assertRaisesRegex(ValueError, "must be true"):
            _require_confirmation(False, "confirm_sensitive_export")

        with self.assertRaisesRegex(ValueError, "must be true"):
            _require_confirmation(False, "confirm_stop_active_diagnostic")

    def test_package_user_session_and_destination_are_validated(self):
        with self.assertRaisesRegex(ValueError, "package_name"):
            _identity("com.example/other", 0)
        with self.assertRaisesRegex(ValueError, "user_id"):
            _identity("com.example.app", -1)
        with self.assertRaisesRegex(ValueError, "user_id"):
            _identity("com.example.app", True)
        with self.assertRaisesRegex(ValueError, "canonical UUID"):
            _session_id("../latest")
        with tempfile.TemporaryDirectory() as directory:
            self.assertEqual(Path(directory).resolve(), _destination_directory(directory))
            with self.assertRaisesRegex(ValueError, "must exist"):
                _destination_directory(str(Path(directory) / "missing"))

    def test_mcp_lab_gate_allows_reads_but_rejects_side_effects_when_disabled(self):
        transport = FakeTransport(mcp_adapter_enabled=False)
        server = create_server(transport)

        async def invoke_tools():
            async with Client(server) as client:
                read_result = await client.call_tool(
                    "read_runtime_state",
                    {"package_name": "com.example.app", "user_id": 0},
                )
                mutation_rejected = await client.call_tool(
                    "set_package_enabled",
                    {"package_name": "com.example.app", "user_id": 0, "enabled": True},
                )
                start_rejected = await client.call_tool(
                    "start_diagnostic",
                    {
                        "package_name": "com.example.app",
                        "user_id": 0,
                        "duration_seconds": 5,
                        "confirm_root_restart_and_post_capture_stop": True,
                    },
                )
                return read_result, mutation_rejected, start_rejected

        read_result, mutation_rejected, start_rejected = asyncio.run(invoke_tools())

        self.assertFalse(read_result.is_error)
        self.assertTrue(mutation_rejected.is_error)
        self.assertTrue(start_rejected.is_error)
        self.assertEqual(
            ["read_runtime_state", "get_capabilities", "get_capabilities"],
            [method for method, _ in transport.calls],
        )

    def test_typed_mcp_lifecycle_reaches_session_owner_and_transfers_only_generated_export(self):
        transport = FakeTransport()
        server = create_server(transport)
        with tempfile.TemporaryDirectory() as directory:
            async def invoke_tools():
                async with Client(server) as client:
                    started = await client.call_tool(
                        "start_diagnostic",
                        {
                            "package_name": "com.example.app",
                            "user_id": 0,
                            "duration_seconds": 60,
                            "confirm_root_restart_and_post_capture_stop": True,
                        },
                    )
                    status = await client.call_tool("diagnostic_status", {})
                    stopped = await client.call_tool(
                        "stop_diagnostic",
                        {"session_id": SESSION_ID, "confirm_stop_active_diagnostic": True},
                    )
                    exported = await client.call_tool(
                        "export_diagnostic",
                        {
                            "session_id": SESSION_ID,
                            "confirm_sensitive_export": True,
                            "destination_directory": directory,
                        },
                    )
                    return (
                        started.structured_content,
                        status.structured_content,
                        stopped.structured_content,
                        exported.structured_content,
                    )

            started, status, stopped, exported = asyncio.run(invoke_tools())

        self.assertEqual(SESSION_ID, started["session_id"])
        self.assertEqual("preparing", status["phase"])
        self.assertEqual("cancelled", stopped["phase"])
        self.assertEqual(f"dpis-diagnostic-{SESSION_ID}.zip", exported["file_name"])
        self.assertEqual(19, exported["content_size_bytes"])
        self.assertEqual(1, len(transport.transfers))
        self.assertEqual("export_diagnostic", transport.calls[-1][0])


if __name__ == "__main__":
    unittest.main()
