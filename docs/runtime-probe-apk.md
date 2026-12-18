# DPIS Runtime Probe

The Runtime probe panel in Companion Display Tool is the target for device-side DPIS checks. The tool is an ordinary app, separate from the DPIS module, with application ID `io.github.kwensiu.dpis.displaytool`. There is no separate probe APK in the DPIS build.

## Build

From a checkout of the `app/displaytool` branch that includes the Runtime probe panel:

```powershell
.\gradlew.bat :companion-display-tool:assembleDebug
```

APK output: `companion-display-tool/build/outputs/apk/debug/companion-display-tool-debug.apk`.

The app requests no storage permission. It keeps the latest 500 observations in app-private JSONL and shares them through the Android Sharesheet. This APK does not upgrade the old `com.dpis.runtimeprobe` app: export any evidence you still need from that app before uninstalling it, and configure the new package separately.

## Device workflow

1. Install the DPIS module APK and enable it in LSPosed using the normal test-device procedure.
2. Install Companion Display Tool. Confirm its package is `io.github.kwensiu.dpis.displaytool`, and include that package in the module's LSPosed scope when the route requires an app-process hook.
3. In DPIS, configure `io.github.kwensiu.dpis.displaytool` with the route under test. Keep one run per mode combination and record the selected viewport mode, target, font mode, and percentage in the test notes.
4. Open Companion Display Tool and use the Runtime probe panel near the top of the gallery. The JSON includes the target process's Configuration, Resources DisplayMetrics, process UID/user ID, capture reason, and current and maximum WindowMetrics on API 30+. Use the gallery's viewport and baseline text scenes for visual comparisons.
5. Tap **Refresh** for an in-place sample, **Rotate** to request the opposite Activity orientation, or **Recreate** to recreate the Activity. Use system split-screen/freeform controls separately when testing window-scoped behavior.
6. Tap **Share JSONL** to export the retained evidence. Capture DPIS/LSPosed diagnostics alongside it when a route claim depends on hook ownership or system-server writes.

Recommended comparison runs include viewport OFF, SYSTEM, AUTO, and COMPAT; font OFF, SYSTEM_EMULATION, and FIELD_REWRITE; viewport-only, font-only, both enabled, both compat, and mixed system/compat ownership. Repeat at portrait and landscape, and in fullscreen and a resized window where supported.

## Evidence boundary

The probe observes the app process after Android and DPIS have acted. It can show whether Configuration, Resources metrics, font scale, and window bounds changed and whether Activity recreation converged. It cannot by itself prove which hook performed a write, whether a system property crossed processes, or whether another callback raced first. Pair the export with DPIS and LSPosed logs for those claims.
