# Modern Runtime: Font Route Investigations

> Scope: Font ownership, font-only Resources projection, user-scoped transport, and font/viewport evidence.
>
> This is a living investigation document linked from `docs/modern-runtime-resync.md`. Source records, dates, statuses, measurements, and uncertainty are retained.

## Status Contract

- Per-record status and evidence wording below is authoritative for that record.
- Event dates are not treated as document update dates unless the source states that explicitly.
- Code/JVM evidence does not establish device or performance verification.

Font ownership, font-only Resources projection, transport, and font/viewport separation.

## Imported typeface file visibility

Staged `filesDir/fonts` files are owner-only. Target processes read imported faces through the UID-authorized provider, then the root-published `/data/local/tmp` copy. If both provider and publication fail, direct private-path access is unavailable and the original Typeface remains in use.

### 2026-11-09 Ownerless font observation is not scheduled

`FontScaleOverride.resolveForResources()` still resolves the configured font result for
`ResourcesImpl` and `ResourcesManager` callers that do not provide a concrete `Resources`
owner. Those callers cannot participate in `ResourcesFontScheduler` owner arbitration, so
the scheduler now observes only when `resourceScope` is non-null. This removes a repeated
`invalid_resourceScope` diagnostic branch without changing `Configuration.fontScale`,
`DisplayMetrics.scaledDensity`, or the owner-aware `ResourcesRead` path.


### 2026-11-03 Font-metrics route is independent of the viewport route

`HookExecutionPlanner` briefly gated `metricsTargetFontOverrideEnabled` on
`viewportEnabledBase`. A font-only configuration (`viewport=off` with
`font=system_emulation`) then produced a read policy of
`(viewportHandlingEnabled=false, metricsTargetFontOverrideEnabled=false)`, and
`ResourcesReadHookInstaller` returned from the `getDisplayMetrics` hook before
any `scaledDensity` write. `ResourcesImpl` skipped its font write for the same
reason because it receives `plan.viewportEnabled`. The result was a silent
`scaledDensity` regression for the most common DPIS configuration.

The flag is now independent of the viewport route again. Viewport work inside
the read hooks stays gated by `viewportHandlingEnabled`, so restoring the flag
cannot re-open the viewport resolver. `AppProcessHookInstallerTest` pins
"viewport handling off, font metrics on" together.


### 2026-11-03 Font-only Resources route boundary

The standard QQ capture used `viewport=off` with `font=system_emulation`, but
the app-process planner still enabled viewport handling whenever the Resources
font route was installed. The final installer also forced that flag to `true`.
As a result, a font-only process entered the full `Resources.getDisplayMetrics`
viewport resolver and produced hundreds of thousands of calls even though no
viewport target was configured. Font configuration and font-metric hooks remain
installed; only viewport ownership, projection, and display-metrics handling are
disabled when `plan.viewportEnabled` is false. The behavior is covered by a
planner test and must be validated with a same-workload QQ A/B capture.

The same boundary keeps the shared ResourcesRead hook installed for lifecycle
compatibility, but its `getDisplayMetrics()` callback returns before any
viewport ownership, cache, projection, or performance sampling when both
viewport handling and font-metrics override are disabled. `ResourcesImpl`
remains the owner of system-emulated font configuration.

System-emulated font metrics are also disabled on the ResourcesRead route when
viewport is off. The system font route remains owned by ResourcesImpl and
ActivityThread; this prevents a font-only process from re-entering the
DisplayMetrics hook solely to perform a second projection.

Diagnostic `qq-manual-diagnostic-20261102-03` contains a single callback where
the configuration projection used the max-bounds display height (`658dp`, about
`2377px`) while the returned `DisplayMetrics` remained the inset content height
(`2208px`). This is two different rectangles, not a stable display baseline.
The app-process Resources route now recognizes a full-width, shorter metrics
frame as inset content, keeps the local result based on the observed pixels,
and refuses to publish that callback as a display baseline. A real smaller
floating window remains eligible for a window-scoped projection. The existing
marker import pixel-consistency rule remains necessary for callbacks that carry
stale cached pixels.

The same evidence also exposed diagnostic-only gaps: skip callbacks now count
and measure like other route outcomes, performance bridge aggregates use the
queued bridge path, and hot-path evidence sampling is time-limited rather than
forced every 50 hits. Manual Perfetto capture now includes scheduler wake/switch,
gfx/input, frame timeline, process lifecycle events, and a 128 MiB DISCARD
buffer so main-thread attribution is possible.

Resources lifecycle snapshots now include configuration-derived physical pixels,
the remembered active window bounds, the published display pixels, and explicit
configuration matches for the active window and display. The ResourcesManager
configuration route also records when a system-server-owned configuration causes
an early defer, including whether the configuration is window-scoped. This is
diagnostic evidence only; it does not claim to fix QQ floating-window scaling or
the separate intermittent blank share symptom.


### 2026-10-29 Font decision snapshot for Resources reads

Status: JVM verified; device A/B remains pending.

The app-process installer now publishes the resolved font target and mode into
a process-lifetime snapshot. `FontScaleOverride` uses that snapshot in
ResourcesManager, ResourcesImpl, and Resources read paths instead of reading
font percent/mode/system-hook state from the config store on every callback.
`ResourcesFontScheduler` also memoizes stable per-Resources observations and
suppression results; its generation invalidates those memos when Compose font
state changes or hot reload resets the process route.

This keeps `system_emulation` out of the TextView/Paint field-rewrite route while
making its Resources path a stable-read path. It does not claim that QQ's own
110% text layout cost is zero; the required follow-up is a same-channel-page
font-on/font-off A/B with viewport configuration unchanged.


### 2026-10-28 Font-enabled system ownership domain gate

Status: implemented and JVM/device A/B verified for the gate boundary. This
is not yet an old-commit comparison.

The app process now separates viewport handling from font handling when a fresh,
target-matching `provenance=system_server` marker confirms system ownership.
`ResourcesManager`, `ResourcesImpl`, and `Resources.getConfiguration()` /
`getDisplayMetrics()` retain the font-only path but skip viewport resolution,
window derivation, app-process marker publication, and display supplement hooks.
The existing full resource-hook skip remains unchanged for system-owned routes
with font disabled. Compat and unconfirmed system fallback routes still retain
viewport handling.

The new contract is covered by `ResourcesImplHookInstallerTest` and
`ResourcesManagerHookInstallerTest`: font-only application changes
`fontScale`/`scaledDensity` without changing viewport dp, density, or physical
pixels. Full debug unit tests and both debug flavor builds pass. On the fixed
QQ workload, the gate changed main-thread Running from `7.77s` to `5.26s` and
`5.24s` across two runs; `App Deadline Missed` changed from `74` to `0` and
`10`, while `Buffer Stuffing` changed from `526` to `0` and `48`. This is a
gate-before/after result, not an old-commit comparison.


### 2026-11-03: font-enabled metrics reuse

The app-process display-metrics hook keeps source/output reuse enabled when
system-emulation font metrics are active. The cache includes source density,
scaled density, pixels, and configuration identity, so a changed font or
inset/fullscreen source still invalidates reuse while stable reads no longer
re-enter viewport resolution on every callback.


### 2026-11-10: the font path writes 404 back to 340

The r420 capture does answer the original question, without the slices. The
`replay_metrics` counter that `ResourcesImplOverrideEngine` carries already
records every before/after pair, and it contains:

```
font.metrics.write/404->340:2
font.metrics.write/340->8:19
```

`applyFontOnly` is the only writer behind the `font.metrics.write` prefix, so the
340 is written by the font path, not by the display hook or the config
projection. The arithmetic agrees: `404 / 1.19 = 339.5`, so 340 is 404 put through
the 119% relative scale a second time. 404 is the correct value.

Two properties of that path make the wrong value stick:

- `ResourcesMetricsRead.applyFontOnly` takes its target from the config:
  `val targetDensityDpi = if (config.densityDpi > 0) config.densityDpi else metrics.densityDpi`
  (`:400`). When the config already carries the relative result that is 404 and the
  write is harmless; when the config has been rewritten to another rung, the font
  path faithfully propagates that rung into `metrics`.
- `ResourcesMetricsReadReuse.remember` stores whatever `metrics` holds at the time
  of the call, and `applyCachedConfiguration` replays it for `REUSE_TTL_NANOS`
  (1 s) as long as source and configuration still match. `matchesSource` asks
  "does the cache agree with the current values", never "is this the value we
  want", so a 340 that is written once is re-applied for a second at a time.

The capture shows the consequence directly. Instance `0x11ff1b4` has 833
`resources_lifecycle_snapshot` records: 404 on 410 of them, 340 on 379, 436 on 43,
flipping many times per second:

```
:46.675 @340  :46.681 @404  :46.691 @340  :46.734 @436  :46.792 @404  :46.800 @340
```

All 2000 snapshot records have `density` consistent with `densityDpi` (2.525 at
404), so this is not a torn read: the process genuinely spends about half its time
at 340 and the UI is laid out against whichever value is current. That is the
scaling the user sees, and it is the same mechanism as the flicker: the value does
not converge because the font path and the viewport path disagree about which
density the config already represents.

436 is a separate value and not explained by this: `404 * 1.19 = 480`, so 436 is
not a relative-scale rung of 404. It appears 43 times on this instance and 4 times
in the override records. Its producer is still unidentified.

This gives the earlier options a concrete target. The fix is not "add a guard in
`AppProcessDensityProjection`" alone; the font path must stop reading its target
density from a config that the viewport path may already have rewritten, and the
reuse cache must stop treating "matches the current metrics" as "correct".


### 2026-10-22 User-scoped font transport repair

Status: implementation and unit/native transport tests pass; Modern Chrome
system-server launch mutation is verified for both Android users. Device times
below use UTC+08:00 (the check crossed midnight from October 21).

All font scale/mode/typeface, hook-domain, native font, forcefont, and Rust
binary property names now include the target user ID before the package hash,
including user 0. Mutation APIs require explicit user identity. Store-backed
UI/recovery paths use the private archive owner; system_server uses the
already-resolved target UID/user rather than its own process identity.

Legacy unscoped font properties are left untouched and ignored by new readers.
They cannot be attributed to a saved-config owner and are not migration data.
Opening each DPIS installation republishes that user's canonical archive into
its scoped transient/persistent mirrors. Clearing a user affects only its own
keys; clearing font scale preserves that user's independent typeface setting.

Native proxy consumers use the process UID's Android user, preserve the package
provided by JNI or the process-local Rust environment when available, and
otherwise use the package part of the process name. Scoped forcefont overrides
can replace JNI targets, including explicit zero; a missing scoped property
does not replace JNI state. Without JNI, process-local environment/cmdline
values precede the scoped native font property. Original Rust binary resolution
keeps environment, sibling library, then scoped property precedence. No global
or package-only forcefont fallback remains. Already deployed old proxy copies
must be refreshed before testing this native contract; an APK upgrade alone
is not proof that a target process loaded the new proxy.

Device evidence on PJZ110 after Gradle Modern Debug installation and starting
DPIS separately for users 0 and 999:

- Scoped compatfont values are 200 for user 0 and 60 for user 999, both transient
  and persistent. The old unscoped compatfont value deliberately remains 200.
- At 00:09:38, Chrome UID 10488/user 0 selected 80000/AUTO and its launch
  Configuration changed to 288x634@600dpi with fontScale=2.0.
- At 00:09:43, Chrome UID 99910488/user 999 selected 160000/System with
  snapshotOwner=0, ownerMatches=false, fallbackHit=true. Its launch Configuration
  changed to 576x1267@300dpi with fontScale=0.6, not the legacy shared 2.0.
- DisplayInfo density changed to 600 and 300 respectively. User 999 app-process
  module entry and bind override were observed; no user-0 Chrome DPIS entry was
  observed. Scope and saved configuration were not changed by this verification.

Verification: full Modern/Legacy debug unit suites, both Debug APK builds, and
The historical Modern JaCoCo report passed. JaCoCo has since been retired from
current project checks. The native font property test executable passed on
PJZ110, covering user separation, persistent fallback, explicit zero, unscoped
key rejection, JNI/env/cmdline priority, and original-binary path priority.
Legacy device behavior, deployed Gallery/Weather proxy effectiveness, and new
visual/font screenshot comparison are not established by the Chrome run.

The final reviewed Modern Debug APK has SHA-256
`02389e88eb3dad4b2357b8b5acc3b3eca061369a56eba1c477f3a14c5ad3e6c3`;
the installed APK and local build hashes matched. A second run reversed startup
order: at 00:26:11 user 999 again received 576x1267@300dpi/fontScale=0.6; at
00:26:20 user 0 again received 288x634@600dpi/fontScale=2.0. The unscoped
persistent compatfont property remained 200 throughout. The debug-only restart
control was also exercised without config extras: it restarted only user 999
Chrome (PID 18214 to 19338), leaving user 0 Chrome PID 18904 unchanged. Debug
restart now delegates to RootAppProcessLauncher rather than using monkey.

The final tree passed all 1978 Modern and 1987 Legacy debug unit tests with no
failures or skips. Release shrink validation was attempted but blocked by
missing release-signing inputs. Android Studio supplemental analysis was not
available because no compatible Studio bridge instance was running. Native
transport was also rebuilt/tested with C++20, -Wall, -Wextra and -Werror; its
temporary device executable was removed. HyperOS Gallery/Weather are not
installed on this device, so their native app effects could not be tested.
