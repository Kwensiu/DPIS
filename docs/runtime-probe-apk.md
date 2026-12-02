# DPIS Runtime Probe APK

The standalone probe app is a real target process for device-side DPIS checks. It is not an Xposed module and does not contain DPIS hook code. Its application id is com.dpis.runtimeprobe.

## Build

From the repository root:

```powershell
.\gradlew.bat :runtime-probe:assembleDebug
```

APK output:

`runtime-probe/build/outputs/apk/debug/runtime-probe-debug.apk`

The app requests no storage permission. It keeps the latest 500 observations in app-private JSONL and shares them through Android Sharesheet.

## Device workflow

1. Install the DPIS module APK and enable it in LSPosed using the normal test-device procedure.
2. Install Runtime Probe as a separate app. Confirm its package id is com.dpis.runtimeprobe.
3. In DPIS, configure com.dpis.runtimeprobe with the route under test. Keep one run per mode combination and record the selected viewport mode, target, font mode, and percentage in the test notes.
4. Open Runtime Probe. Its sample box and text render at fixed dp/sp sizes. The JSON panel reports the target process's Configuration, Resources DisplayMetrics, current and maximum WindowMetrics, process uid/user id, and capture reason.
5. Tap Refresh for an in-place sample, Rotate to request the opposite Activity orientation, and Recreate to repeat the Activity launch route. Use system split-screen/freeform controls separately when testing window-scoped behavior.
6. Tap Share JSONL to export the retained evidence. Capture DPIS/LSPosed diagnostics alongside it when a route claim depends on hook ownership or system-server writes.

Recommended comparison runs include viewport OFF, SYSTEM, AUTO, and COMPAT; font OFF, SYSTEM_EMULATION, and FIELD_REWRITE; viewport-only, font-only, both enabled, both compat, and mixed system/compat ownership. Repeat at portrait and landscape, and in fullscreen and a resized window where supported.

## Evidence boundary

The probe observes the app process after Android and DPIS have acted. It can show whether Configuration, Resources metrics, font scale, and window bounds changed and whether Activity recreation converged. It cannot by itself prove which hook performed a write, whether a system property crossed processes, or whether another callback raced first. Pair the export with DPIS and LSPosed logs for those claims. No device installation or launch was performed while producing this APK.
