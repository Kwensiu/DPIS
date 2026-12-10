from __future__ import annotations

import base64
import hashlib
import json
import subprocess
import tempfile
import unittest
from pathlib import Path

from dpis_agent.adb_transport import (
    AdbTransport,
    AdbTransportError,
    PROVIDER_URI,
    SUPPORTED_API_VERSION,
)

SERIAL = "emulator-5554"


def completed(command: list[str], stdout: str = "", stderr: str = "", code: int = 0):
    return subprocess.CompletedProcess(command, code, stdout, stderr)


def response_line(value: dict[str, object]) -> str:
    token = base64.urlsafe_b64encode(json.dumps(value).encode("utf-8")).decode("ascii").rstrip("=")
    return f"Result: Bundle[{{dpis_agent_payload={token}}}]\n"



def capabilities(api_version: int = SUPPORTED_API_VERSION) -> dict[str, object]:
    return {
        "api_version": api_version,
        "supported_api_version": SUPPORTED_API_VERSION,
        "api_compatible": api_version == SUPPORTED_API_VERSION,
    }

class FakeRunner:
    def __init__(self, results):
        self.results = list(results)
        self.commands: list[list[str]] = []

    def __call__(self, command, **kwargs):
        self.commands.append(command)
        result = self.results.pop(0)
        if isinstance(result, BaseException):
            raise result
        return result


class AdbTransportTest(unittest.TestCase):
    def test_missing_or_invalid_serial_fails_before_any_adb_command(self):
        runner = FakeRunner([])
        for serial in (None, "", "two devices", "-e"):
            with self.subTest(serial=serial), self.assertRaises(ValueError):
                AdbTransport(serial, runner=runner)
        self.assertEqual([], runner.commands)

    def test_offline_target_fails_closed_before_provider_call(self):
        runner = FakeRunner([completed([], "List of devices attached\n" + SERIAL + " offline\n")])
        with self.assertRaisesRegex(AdbTransportError, "not online"):
            AdbTransport(SERIAL, runner=runner).call("get_capabilities", {})
        self.assertEqual(1, len(runner.commands))

    def test_missing_target_fails_closed_without_default_device_fallback(self):
        runner = FakeRunner([completed([], "List of devices attached\nother-serial device\n")])
        with self.assertRaisesRegex(AdbTransportError, "not attached"):
            AdbTransport(SERIAL, runner=runner).call("get_capabilities", {})
        self.assertEqual(1, len(runner.commands))

    def test_duplicate_serial_is_rejected_as_ambiguous(self):
        devices = "List of devices attached\n" + SERIAL + " device\n" + SERIAL + " offline\n"
        runner = FakeRunner([completed([], devices)])
        with self.assertRaisesRegex(AdbTransportError, "ambiguous"):
            AdbTransport(SERIAL, runner=runner).call("get_capabilities", {})
        self.assertEqual(1, len(runner.commands))

    def test_success_uses_explicit_serial_run_as_and_content_call(self):
        runner = FakeRunner(
            [
                completed([], "List of devices attached\n" + SERIAL + " device product:sdk\n"),
                completed([], response_line(capabilities())),
            ]
        )
        result = AdbTransport(SERIAL, runner=runner).call("get_capabilities", {"value": "safe"})

        self.assertEqual(capabilities(), result)
        self.assertEqual(["adb", "devices", "-l"], runner.commands[0])
        command = runner.commands[1]
        self.assertEqual(SERIAL, command[command.index("-s") + 1])
        self.assertEqual(["run-as", "io.github.kwensiu.dpis", "content", "call"], command[4:8])
        self.assertIn("content://io.github.kwensiu.dpis.agent", command)
        token = command[command.index("--arg") + 1]
        decoded = base64.urlsafe_b64decode(token + "=" * (-len(token) % 4))
        self.assertEqual({"value": "safe", "adapter": "mcp"}, json.loads(decoded))

    def test_incompatible_agent_api_is_rejected_before_requested_operation(self):
        runner = FakeRunner(
            [
                completed([], "List of devices attached\n" + SERIAL + " device\n"),
                completed([], response_line(capabilities(1))),
            ]
        )
        with self.assertRaisesRegex(AdbTransportError, "unsupported.*API version"):
            AdbTransport(SERIAL, runner=runner).call("diagnostic_status", {})
        self.assertEqual(2, len(runner.commands))
        self.assertIn("get_capabilities", runner.commands[1])

    def test_diagnostic_export_transfer_writes_only_verified_session_bytes(self):
        content = b"diagnostic zip bytes"
        session_id = "5892f743-642c-4893-9e95-c88e9612b39d"
        with tempfile.TemporaryDirectory() as directory:
            runner = FakeRunner(
                [
                    completed([], "List of devices attached\n" + SERIAL + " device\n"),
                    completed([], response_line(capabilities())),
                    subprocess.CompletedProcess([], 0, content, b""),
                ]
            )
            path = AdbTransport(SERIAL, runner=runner).transfer_diagnostic_export(
                session_id,
                directory,
                len(content),
                hashlib.sha256(content).hexdigest(),
            )
            self.assertEqual(f"dpis-diagnostic-{session_id}.zip", path.name)
            self.assertEqual(content, path.read_bytes())
            self.assertEqual(
                ["adb", "-s", SERIAL, "exec-out", "run-as", "io.github.kwensiu.dpis", "content", "read", "--uri", f"{PROVIDER_URI}/mcp-exports/{session_id}"],
                runner.commands[2],
            )

    def test_diagnostic_export_transfer_error_does_not_create_destination(self):
        content = b"not the expected package"
        session_id = "5892f743-642c-4893-9e95-c88e9612b39d"
        with tempfile.TemporaryDirectory() as directory:
            runner = FakeRunner(
                [
                    completed([], "List of devices attached\n" + SERIAL + " device\n"),
                    completed([], response_line(capabilities())),
                    subprocess.CompletedProcess([], 0, content, b""),
                ]
            )
            with self.assertRaisesRegex(AdbTransportError, "integrity check"):
                AdbTransport(SERIAL, runner=runner).transfer_diagnostic_export(
                    session_id,
                    directory,
                    len(content),
                    "0" * 64,
                )
            self.assertEqual([], list(Path(directory).iterdir()))

    def test_diagnostic_export_transfer_adb_failure_does_not_create_destination(self):
        session_id = "5892f743-642c-4893-9e95-c88e9612b39d"
        with tempfile.TemporaryDirectory() as directory:
            runner = FakeRunner(
                [
                    completed([], "List of devices attached\n" + SERIAL + " device\n"),
                    completed([], response_line(capabilities())),
                    subprocess.CompletedProcess([], 1, b"", b"content read failed"),
                ]
            )
            with self.assertRaisesRegex(AdbTransportError, "exit=1.*content read failed"):
                AdbTransport(SERIAL, runner=runner).transfer_diagnostic_export(
                    session_id,
                    directory,
                    0,
                    hashlib.sha256(b"").hexdigest(),
                )
            self.assertEqual([], list(Path(directory).iterdir()))

    def test_unknown_provider_operation_is_rejected_before_adb(self):
        runner = FakeRunner([])
        with self.assertRaisesRegex(ValueError, "not allowlisted"):
            AdbTransport(SERIAL, runner=runner).call("start_diagnostics", {})
        self.assertEqual([], runner.commands)

    def test_adb_failure_and_timeout_are_reported(self):
        failed = FakeRunner([completed([], stderr="offline", code=1)])
        with self.assertRaisesRegex(AdbTransportError, "exit=1"):
            AdbTransport(SERIAL, runner=failed).call("get_capabilities", {})

        timed_out = FakeRunner([subprocess.TimeoutExpired(["adb", "devices"], 15)])
        with self.assertRaisesRegex(AdbTransportError, "timed out"):
            AdbTransport(SERIAL, runner=timed_out).call("get_capabilities", {})

    def test_invalid_bundle_result_is_rejected(self):
        runner = FakeRunner(
            [
                completed([], "List of devices attached\n" + SERIAL + " device\n"),
                completed([], "Result: Bundle[{other=value}]\n"),
            ]
        )
        with self.assertRaisesRegex(AdbTransportError, "did not contain"):
            AdbTransport(SERIAL, runner=runner).call("get_capabilities", {})


if __name__ == "__main__":
    unittest.main()
