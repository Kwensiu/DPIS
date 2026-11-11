# DPIS Runtime Probe APK Implementation Plan

> **For agentic workers:** Execute tasks inline in order. Each task stays isolated from the production DPIS module behavior except for adding a Gradle subproject.

**Goal:** Build a standalone installable Android app that reports actual per-process viewport, font, display, and window metrics while DPIS is enabled for its package.

**Architecture:** Add a small application module named runtime-probe with a distinct package id and no Xposed dependencies or module metadata. A Compose Activity captures configuration, resources metrics, current/maximum window bounds, lifecycle context, and timestamps into a bounded JSONL file; users can refresh, rotate/recreate, and share the collected evidence.

**Tech Stack:** Android Gradle Plugin 9.4.1, Kotlin 2.4.20, Jetpack Compose Material 3, Android framework Configuration/DisplayMetrics/WindowMetrics APIs.

---

### Task 1: Register an isolated Android application module

**Files:**
- Modify: settings.gradle.kts
- Create: runtime-probe/build.gradle.kts
- Create: runtime-probe/src/main/AndroidManifest.xml

- [ ] Register :runtime-probe beside the production modules.
- [ ] Configure application id com.dpis.runtimeprobe, namespace com.dpis.runtimeprobe, min SDK 26, compile SDK 37, target SDK 36, Compose, and debug signing defaults.
- [ ] Declare one exported launcher Activity only; request no permissions and include no Xposed metadata.

### Task 2: Capture callable runtime evidence

**Files:**
- Create: runtime-probe/src/main/java/com/dpis/runtimeprobe/RuntimeSnapshot.kt
- Create: runtime-probe/src/main/java/com/dpis/runtimeprobe/ProbeActivity.kt

- [ ] Capture wall and elapsed timestamps, package/process, user, orientation, density/font configuration, resource DisplayMetrics, and current/maximum WindowMetrics bounds.
- [ ] Append snapshots as JSONL to app-private storage, cap retained history at 500 rows, and capture on launch/resume/configuration recreation/manual refresh.
- [ ] Render actual dp and sp samples beside the numeric evidence; provide refresh, rotate, recreate, and share actions.
- [ ] Export the retained JSONL through Android Sharesheet as text without storage permissions or device-side external files.

### Task 3: Build and verify the independent APK

**Files:**
- Create: docs/runtime-probe-apk.md

- [ ] Build :runtime-probe:assembleDebug and verify the APK exists at runtime-probe/build/outputs/apk/debug/runtime-probe-debug.apk.
- [ ] Verify the generated manifest has the unique package id and launcher Activity, with no Xposed metadata.
- [ ] Document how to configure the probe package in DPIS, install/launch manually, collect JSONL, and distinguish observed runtime effects from module-side evidence.
- [ ] Do not run adb install, launch an app on a connected device, or modify any device state.
