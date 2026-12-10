from __future__ import annotations

import asyncio
import unittest
from typing import Any

from dpis_agent.server import create_server


class FakeTransport:
    def call(self, method: str, payload: dict[str, Any]) -> dict[str, Any]:
        return {}


class McpToolSchemaTest(unittest.TestCase):
    def test_tool_names_and_input_output_schemas_are_typed_and_allowlisted(self):
        server = create_server(FakeTransport())
        tools = asyncio.run(server.list_tools())
        by_name = {tool.name: tool.model_dump() for tool in tools}

        self.assertEqual(
            {
                "get_capabilities",
                "read_package_config",
                "set_viewport_config",
                "set_font_config",
                "set_typeface",
                "set_package_enabled",
                "set_wechat_dpi",
                "read_runtime_state",
                "read_diagnostics",
                "start_diagnostic",
                "diagnostic_status",
                "stop_diagnostic",
                "export_diagnostic",
            },
            set(by_name),
        )
        viewport_schema = by_name["set_viewport_config"]["input_schema"]
        self.assertEqual(
            ["off", "absolute_dp", "relative_scale"],
            viewport_schema["properties"]["target_type"]["enum"],
        )
        self.assertIn("width_dp", viewport_schema["required"])
        self.assertEqual(
            ["off", "auto", "system", "compat"],
            viewport_schema["properties"]["apply_mode"]["enum"],
        )
        font_schema = by_name["set_font_config"]["input_schema"]
        self.assertEqual(
            ["off", "system_emulation", "field_rewrite"],
            font_schema["properties"]["apply_mode"]["enum"],
        )
        capabilities = by_name["get_capabilities"]["output_schema"]["properties"]
        self.assertIn("supported_api_version", capabilities)
        self.assertIn("api_compatible", capabilities)
        self.assertEqual("boolean", capabilities["debug_adapter_enabled"]["type"])
        self.assertEqual("boolean", capabilities["mcp_adapter_enabled"]["type"])
        self.assertEqual("integer", by_name["read_package_config"]["input_schema"]["properties"]["user_id"]["type"])
        self.assertIn("stored", by_name["read_package_config"]["output_schema"]["properties"])
        self.assertIn("effective", by_name["read_package_config"]["output_schema"]["properties"])
        self.assertEqual("boolean", by_name["set_package_enabled"]["input_schema"]["properties"]["enabled"]["type"])
        self.assertEqual("integer", by_name["read_diagnostics"]["input_schema"]["properties"]["limit"]["type"])
        self.assertIn("projected", by_name["read_runtime_state"]["output_schema"]["properties"])
        self.assertIn("recent_logs", by_name["read_diagnostics"]["output_schema"]["properties"])
        start_schema = by_name["start_diagnostic"]["input_schema"]
        self.assertEqual("boolean", start_schema["properties"]["confirm_root_restart_and_post_capture_stop"]["type"])
        self.assertIn("package_name", start_schema["required"])
        self.assertIn("user_id", start_schema["required"])
        self.assertIn("confirm_root_restart_and_post_capture_stop", start_schema["required"])
        self.assertIn("duration_seconds", start_schema["required"])
        export_schema = by_name["export_diagnostic"]["input_schema"]
        self.assertIn("confirm_sensitive_export", export_schema["required"])
        self.assertIn("destination_directory", export_schema["required"])
        self.assertNotIn("device_path", export_schema["properties"])
        self.assertIn("session_id", by_name["stop_diagnostic"]["input_schema"]["required"])
        self.assertIn(
            "confirm_stop_active_diagnostic",
            by_name["stop_diagnostic"]["input_schema"]["required"],
        )
        self.assertIn("target_stopped", by_name["diagnostic_status"]["output_schema"]["properties"])


if __name__ == "__main__":
    unittest.main()
