# DPIS Agent MCP

This local MCP server exposes the DPIS debug agent over stdio. It invokes the private debug-only Android provider through an explicitly selected ADB serial; it adds no app network listener or arbitrary shell access. Confirmed diagnostic start uses DPIS's existing root/session pipeline, restarts the exact target package/user, and stops that target after capture.

The provider is available only in Modern Debug and Legacy Debug builds. The app must already be installed as a debuggable package so `run-as io.github.kwensiu.dpis` can invoke its non-exported provider.

## Install and run

Python 3.11 or newer is required. From this directory:

```sh
python -m pip install .
```

Set the serial in the local host environment before launching:

```powershell
$env:DPIS_AGENT_ADB_SERIAL = "<adb-serial>"
dpis-agent-mcp
```

```sh
DPIS_AGENT_ADB_SERIAL=<adb-serial> dpis-agent-mcp
```

Configure the local MCP client to start `dpis-agent-mcp` as a stdio process and provide `DPIS_AGENT_ADB_SERIAL` in that process environment. No machine-wide agent settings are changed by this project.

The host rejects a missing serial, a detached/offline/ambiguous serial, failed ADB commands, and timeouts. Every provider invocation uses `adb -s <serial> shell run-as io.github.kwensiu.dpis content call ...`.

Side-effecting config and diagnostic tools require their own app-owned lab flag: `agent.debug_adapter_enabled` gates the Debug provider and `agent.mcp_adapter_enabled` gates the host MCP. Both default off and do not enable each other; capability and read-only queries remain available with both off. MCP `stop_diagnostic` requires `confirm_stop_active_diagnostic=true`.

## Available tools

- `get_capabilities`: app build, API version compatibility, and callable operation allowlist. The host rejects unsupported API versions before lifecycle calls.
- `read_package_config`: owner-scoped stored values and separately resolved effective modes.
- `set_viewport_config`, `set_font_config`, `set_typeface`, `set_package_enabled`, `set_wechat_dpi`: typed mutations through the canonical package writer. A successful save requests the existing config reload/projection path; `projection_status` reports whether that request returned, not proof that every runtime owner applied it.
- `read_runtime_state`: read-only runtime property projection for one package identity.
- `read_diagnostics`: bounded DPIS app log tail and current capture advertisement; it has no lifecycle side effects.
- `start_diagnostic`: requires exact package/user, a 5..300 second duration, and explicit confirmation of root capture, target restart, and post-capture stop. It does not modify the target's DPIS configuration.
- `diagnostic_status`: read-only status including requested/completed restart and post-capture stop state.
- `stop_diagnostic`: requires the returned session ID, explicit stop confirmation, and an active session; it stops only that session.
- `export_diagnostic`: requires sensitive-export confirmation and a completed session whose target is stopped. The only transferred file is the generated diagnostic package, written to the explicit existing host directory as `dpis-diagnostic-<session-id>.zip` after size/hash verification; no device path is accepted. The package can contain sensitive diagnostic data.

Run host tests from this directory with `PYTHONPATH=src python -m unittest discover -s tests` (PowerShell: `$env:PYTHONPATH = "src"; python -m unittest discover -s tests`).
