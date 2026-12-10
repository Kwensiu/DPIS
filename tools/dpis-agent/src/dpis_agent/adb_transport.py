from __future__ import annotations

import base64
import hashlib
import json
import os
import re
import subprocess
import uuid
from collections.abc import Callable, Mapping
from pathlib import Path
from typing import Any

APPLICATION_ID = "io.github.kwensiu.dpis"
PROVIDER_URI = f"content://{APPLICATION_ID}.agent"
PROVIDER_RESULT_KEY = "dpis_agent_payload"
SUPPORTED_API_VERSION = 2
PROVIDER_METHODS = frozenset(
    {
        "get_capabilities",
        "read_package_config",
        "mutate_package_config",
        "read_runtime_state",
        "read_diagnostics",
        "start_diagnostic",
        "diagnostic_status",
        "stop_diagnostic",
        "export_diagnostic",
    }
)
_SERIAL = re.compile(r"[A-Za-z0-9][A-Za-z0-9._:-]*\Z")
_RESULT = re.compile(r"Result: Bundle\[\{" + PROVIDER_RESULT_KEY + r"=([A-Za-z0-9_-]+)\}\]")


class AdbTransportError(RuntimeError):
    pass


Runner = Callable[..., subprocess.CompletedProcess[Any]]


class AdbTransport:
    def __init__(
        self,
        serial: str | None,
        *,
        adb: str = "adb",
        timeout_seconds: float = 15.0,
        runner: Runner = subprocess.run,
    ) -> None:
        if serial is None or not _SERIAL.fullmatch(serial):
            raise ValueError("DPIS_AGENT_ADB_SERIAL must be explicitly set to one ADB serial")
        if not 1 <= timeout_seconds <= 120:
            raise ValueError("timeout_seconds must be in 1..120")
        self.serial = serial
        self.adb = adb
        self.timeout_seconds = timeout_seconds
        self._runner = runner

    def call(self, method: str, payload: Mapping[str, Any]) -> dict[str, Any]:
        if method not in PROVIDER_METHODS:
            raise ValueError("provider method is not allowlisted")
        self._require_online_target()
        if method != "get_capabilities":
            self._require_supported_api()
        return self._provider_call(method, payload)

    def _require_supported_api(self) -> None:
        capabilities = self._provider_call("get_capabilities", {})
        if (
            capabilities.get("api_version") != SUPPORTED_API_VERSION
            or capabilities.get("supported_api_version") != SUPPORTED_API_VERSION
            or capabilities.get("api_compatible") is not True
        ):
            raise AdbTransportError(
                f"unsupported DPIS agent API version (api={capabilities.get('api_version')}, "
                f"supported={capabilities.get('supported_api_version')})"
            )

    def _provider_call(self, method: str, payload: Mapping[str, Any]) -> dict[str, Any]:
        request_payload = dict(payload)
        request_payload["adapter"] = "mcp"
        request = json.dumps(request_payload, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
        request_argument = base64.urlsafe_b64encode(request).decode("ascii").rstrip("=")
        command = [
            self.adb,
            "-s",
            self.serial,
            "shell",
            "run-as",
            APPLICATION_ID,
            "content",
            "call",
            "--uri",
            PROVIDER_URI,
            "--method",
            method,
            "--arg",
            request_argument,
        ]
        result = self._run(command, "provider call")
        return self._decode_response(result.stdout)

    def transfer_diagnostic_export(
        self,
        session_id: str,
        destination_directory: str | Path,
        content_size_bytes: int,
        sha256: str,
    ) -> Path:
        if not isinstance(session_id, str):
            raise ValueError("session_id must be a canonical UUID")
        try:
            canonical_session_id = str(uuid.UUID(session_id))
        except (ValueError, TypeError, AttributeError) as error:
            raise ValueError("session_id must be a canonical UUID") from error
        if canonical_session_id != session_id:
            raise ValueError("session_id must be a canonical UUID")
        if type(content_size_bytes) is not int or content_size_bytes < 0 or not isinstance(sha256, str):
            raise ValueError("diagnostic export integrity metadata is invalid")
        if not str(destination_directory).strip():
            raise ValueError("destination_directory is required")
        try:
            destination = Path(destination_directory).expanduser().resolve(strict=True)
        except OSError as error:
            raise ValueError("destination_directory must exist") from error
        if not destination.is_dir():
            raise ValueError("destination_directory must be a directory")

        self._require_online_target()
        self._require_supported_api()
        command = [
            self.adb,
            "-s",
            self.serial,
            "exec-out",
            "run-as",
            APPLICATION_ID,
            "content",
            "read",
            "--uri",
            f"{PROVIDER_URI}/mcp-exports/{canonical_session_id}",
        ]
        result = self._run_bytes(command, "diagnostic export transfer")
        content = result.stdout
        if len(content) != content_size_bytes or hashlib.sha256(content).hexdigest() != sha256:
            raise AdbTransportError("diagnostic export integrity check failed")

        target = destination / f"dpis-diagnostic-{canonical_session_id}.zip"
        descriptor: int | None = None
        try:
            descriptor = os.open(target, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
            output = os.fdopen(descriptor, "wb")
            descriptor = None
            with output:
                output.write(content)
        except FileExistsError as error:
            raise AdbTransportError("diagnostic export destination already exists") from error
        except OSError as error:
            if descriptor is not None:
                try:
                    os.close(descriptor)
                except OSError:
                    pass
            try:
                target.unlink(missing_ok=True)
            except OSError:
                pass
            raise AdbTransportError("could not write diagnostic export") from error
        return target

    def _require_online_target(self) -> None:
        result = self._run([self.adb, "devices", "-l"], "device discovery")
        records = self._device_records(result.stdout)
        matches = [state for serial, state in records if serial == self.serial]
        if not matches:
            raise AdbTransportError("configured ADB serial is not attached")
        if len(matches) != 1:
            raise AdbTransportError("configured ADB serial is ambiguous")
        if matches[0] != "device":
            raise AdbTransportError(f"configured ADB serial is not online (state={matches[0]})")

    @staticmethod
    def _device_records(output: str) -> list[tuple[str, str]]:
        lines = output.splitlines()
        header = next(
            (index for index, line in enumerate(lines) if line.strip() == "List of devices attached"),
            None,
        )
        if header is None:
            raise AdbTransportError("adb devices returned an invalid device list")
        records: list[tuple[str, str]] = []
        for line in lines[header + 1 :]:
            fields = line.split()
            if len(fields) >= 2:
                records.append((fields[0], fields[1]))
        return records

    def _run(self, command: list[str], operation: str) -> subprocess.CompletedProcess[str]:
        try:
            result = self._runner(
                command,
                capture_output=True,
                text=True,
                encoding="utf-8",
                errors="replace",
                timeout=self.timeout_seconds,
                check=False,
            )
        except subprocess.TimeoutExpired as error:
            raise AdbTransportError(f"adb {operation} timed out") from error
        except OSError as error:
            raise AdbTransportError(f"adb {operation} failed to start") from error
        if result.returncode != 0:
            detail = result.stderr.strip().replace("\r", " ").replace("\n", " ")[:240]
            raise AdbTransportError(f"adb {operation} failed (exit={result.returncode}): {detail}")
        return result
    def _run_bytes(self, command: list[str], operation: str) -> subprocess.CompletedProcess[bytes]:
        try:
            result = self._runner(
                command,
                capture_output=True,
                text=False,
                timeout=self.timeout_seconds,
                check=False,
            )
        except subprocess.TimeoutExpired as error:
            raise AdbTransportError(f"adb {operation} timed out") from error
        except OSError as error:
            raise AdbTransportError(f"adb {operation} failed to start") from error
        if result.returncode != 0:
            stderr = result.stderr or b""
            detail = stderr.decode("utf-8", errors="replace").strip().replace("\r", " ").replace("\n", " ")[:240]
            raise AdbTransportError(f"adb {operation} failed (exit={result.returncode}): {detail}")
        return result

    @staticmethod
    def _decode_response(output: str) -> dict[str, Any]:
        response_lines = [line.strip() for line in output.splitlines() if line.strip().startswith("Result: ")]
        if len(response_lines) != 1:
            raise AdbTransportError("content call returned an unexpected result")
        match = _RESULT.fullmatch(response_lines[0])
        if match is None:
            raise AdbTransportError("content call result bundle did not contain the DPIS payload")
        token = match.group(1)
        try:
            data = base64.b64decode(token + "=" * (-len(token) % 4), altchars=b"-_", validate=True)
            value = json.loads(data.decode("utf-8"))
        except (ValueError, UnicodeDecodeError, json.JSONDecodeError) as error:
            raise AdbTransportError("content call returned an invalid DPIS payload") from error
        if not isinstance(value, dict):
            raise AdbTransportError("content call returned a non-object DPIS payload")
        return value
