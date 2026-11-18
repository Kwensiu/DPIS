# Modern Runtime: Evidence and Validation

> Scope: device, multi-user, JVM, system_server, and inconclusive validation records.
>
> Evidence level is preserved per record. A code or JVM result does not establish device or performance verification.

## Evidence Contract

- Preserve the distinction between source/code evidence, JVM evidence, device evidence, and mixed or inconclusive evidence.
- Keep event dates separate from record/update dates.
- Retain failed and partial runs when they explain route boundaries.

Device, multi-user, JVM, system_server, and inconclusive evidence records.

### 2026-10-19 Multi-user configuration delivery probe

Status: baseline probe recorded before the P1 local-authority change; device evidence
is from the still-installed Modern build on `PJZ110` (`192.168.5.130:5555`).

Evidence:

- Android users 0 (`Kevin`) and 999 (`MultiApp`) were both running.
- The installed DPIS APK was version 2.3.3 and its SHA-256 matched the local
  `app-modern-debug.apk`; this was a Modern build.
- DPIS had separate private preference paths for both users:
  `/data/user/0/io.github.kwensiu.dpis/` and
  `/data/user/999/io.github.kwensiu.dpis/`.
- User 0's `dpi_config.xml` contained the package-only Chrome viewport config
  (`relative_scale`, `80000` milli-percent). User 999's `dpi_config.xml`
  contained only an empty `target_packages` set. No user-0 Chrome package config
  was observed in user 999's local archive.
- Pre-P1 source audit: `DpisApplication.onServiceBind` created local and remote
  stores and migrated each store's package-key format, but did not call the
  then-unused `publishRuntimeConfig(local, remote)`. The UI factory selected
  remote preferences as primary when service was present, so package edits could
  update remote without updating the local archive. A local XML import seeded
  remote only if remote had no user-visible package config.
- User 999 DPIS startup also logged `libxposedService=true`; its system hook
  logged `serviceAvailable=true, scopeSelected=false`. This proves the UI
  process can bind the service, but not that Chrome is selected/injected for
  user 999.
- A fresh user-0 Chrome cold start produced DPIS `module loaded`,
  `onPackageLoaded`, and `package ready` LSPosed evidence. `package ready` is
  reached after Modern obtains `createForXposedHost()` and reads a config
  snapshot, so the remote-preferences API path was available in that process.
  The logs do not identify a remote snapshot revision or package value.
- The same Chrome launch logged `target app matched ...
  source=module-loaded, targetViewportSpec=relative_scale:80000` from the
  module-loaded property-backed store, followed by viewport application from
  the published marker. This proves the property path supplied the 80% runtime
  value; it does not prove the remote snapshot supplied that value.
- Starting Chrome for user 999 produced a real `u999_a488` process, but the
  current LSPosed module log contained no matching DPIS entry for UID
  `99910488`. It does not prove that DPIS was injected into that Chrome process
  or that the Modern remote snapshot was read there.

Interpretation:

- Android's per-user DPIS private storage provides a natural ownership
  boundary for existing package-only local records. This is evidence for a
  migration investigation, not proof that Legacy XML mirrors or backups have
  the same ownership semantics.
- P1 is now implemented in the working tree: UI stores remain local, existing
  remote runtime keys seed only absent local keys once per user, local values
  win conflicts, and each successful reload projects the local runtime snapshot
  outward. Targeted and full debug unit tests pass, as do Modern/Legacy Debug
  builds. The new build has not been installed, so none of this behavior is yet
  device-verified; the device evidence above describes the pre-P1 APK.
- Modern service availability is observable in both DPIS UI users, but the
  probe did not observe a successful local-to-remote publication revision and
  target-process read. `serviceAvailable` must not yet be treated as complete
  configuration readiness.


### 2026-10-19 P1 local-authority device verification

Status: partial runtime verification; configuration publication is verified,
but the target-process source of the effective Chrome value remains unproven.

Evidence from `PJZ110` (`192.168.5.130:5555`):

- Installed DPIS reports versionCode `20303` / versionName `2.3.3`. Its
  `base.apk` SHA-256 matches local `app-modern-debug.apk`:
  `d6487b5f7b467c31f7c90232cfb4ab8c5baa5bd1ef25bdbbb94569349f65d674`.
- User 0 `dpi_config.xml` retains Chrome's `relative_scale`, `80000`
  milli-percent config and has `runtime.remote_config_seed_complete_v1=true`.
  No data was cleared. This confirms local preservation and one-time seed
  completion, not remote publication by itself.
- User 999's separate `dpi_config.xml` contains only an empty
  `target_packages` set and no seed marker. No user-0 package settings were
  observed in that user's local store.
- User 0 DPIS `app_log.jsonl` records at 22:24:24:
  `runtime config projection: source=local, destination=libxposed_remote,
  result=published`.
- At 22:43:08, a cold user-0 Chrome process (UID 10488) logged DPIS
  `module loaded`, `onPackageLoaded`, and `package ready`. The latter confirms
  the Modern `createForXposedHost()` remote-preferences config path reached its
  snapshot initialization boundary. The logs do not include the snapshot value
  or revision, so they do not prove the process read Chrome's 80% remote value.
- No matching `source=module-loaded` 80% target/apply event was found in that
  launch window. Do not attribute Chrome's effective 80% to remote preferences
  from this probe; the property-backed route remains a possible source.
- The user-999 file and prior stopped state were inspected only; no Chrome
  injection claim is made for that user.

Conclusion: P1 local authority and UI-to-remote publication are device-verified
for user 0. Modern module entry and remote-store initialization are verified in
user-0 Chrome, but value-specific remote consumption and visible 80% behavior
are not. A follow-up needs explicit source/value evidence from the Chrome hook
process (and, if effectiveness is claimed, runtime mutation/visible behavior).

No app data was cleared. The only target action was an explicit Chrome
force-stop and launcher intent for user 0; DPIS was opened through its resolved
launcher Activity to capture application logs.

No device configuration was edited and no APK was installed during this probe.


### 2026-10-20 P1 remote snapshot source and value verification

Status: Modern remote preference reads and app-process resource mutations are
verified for users 0 and 999. The system_server route and screenshot-level
pixel comparison were not part of this probe.

Evidence from `PJZ110` (`192.168.5.130:5555`):

- Installed Modern Debug APK SHA-256
  `5fbc323e48422584043c9ec21df4efc42ecd242b8a9de1fc8d04bf2182a8a9d0`
  matched the local `app-modern-debug.apk`.
- The local per-user config archives contain different Chrome settings:
  user 0 has `relative_scale:80000`, `mode=system`; user 999 has
  `relative_scale:160000`, `mode=auto`.
- For user 0, both transient and persistent Chrome `vpscale` properties were
  temporarily set to `0`. After a cold start, the module logged
  `module-loaded-fallback` and `targetViewportSpec=relative_scale:80000`.
  The property-backed snapshot was empty, so this fallback came from the
  Modern store created by `createForXposedHost()` using
  `XposedInterface.getRemotePreferences()`.
- That user-0 process logged a `ResourcesManager` mutation from
  `360x792 @ 480dpi` to `288x634 @ 600dpi` for Chrome. This is app-process
  resource-route evidence; `system hook resolve` still reported
  `effective=false` in the Chrome process.
- The same controlled check in user 999, with only that user's transient and
  persistent Chrome `vpscale` properties set to `0`, logged
  `module-loaded-fallback` and `targetViewportSpec=relative_scale:160000`.
  Its `ResourcesManager` mutation targeted `576x1267 @ 300dpi`. The distinct
  user-999 value confirms that the remote preference endpoint read by the
  user-999 Chrome process is user-scoped rather than the user-0 snapshot.
- User 0 properties were restored to `80000`; user 999 properties were
  restored to `160000`. The temporary Chromium probe selector was cleared.
  Both local XML archives remained unchanged. User 999 Chrome was relaunched
  after restoring its property.

This closes the P1 target-process source/value question for the app-process
route: Modern Chrome can consume the per-user remote snapshot independently of
the runtime-property mirror, and its `Resources` metrics were mutated from the
remote value. This does not establish system_server effectiveness or provide a
pixel-diff screenshot of the rendered page.

This is the living tracker for the Modern viewport/runtime investigation.


### 2026-10-20 User 999 Chrome without app-process entry

Status: the system_server route applied the user-999 Chrome viewport during an
explicit cold launch; no matching DPIS app-process entry was observed in the
current LSPosed log window.

Evidence from `PJZ110` (`192.168.5.130:5555`):

- DPIS is installed for user 999, and Chrome ran as UID `99910488`. Package
  installation in user 999 is separate from whether its app process loaded DPIS.
- Chrome was force-stopped and explicitly launched with `--user 999`. At
  `2026-10-20 20:35:47`, the LSPosed module log recorded the DPIS hook in
  `system_server` resolving `com.android.chrome` to UID `99910488`, user `999`.
- The same launch selected `relative_scale:160000`, `mode=system`, with
  `snapshotOwner=0`, `ownerMatches=false`, and `fallbackHit=true`. The
  `launch-activity-item` route changed the launch configuration from
  `360x792@480dpi` to `576x1267@300dpi`; the `display-manager-info` route
  changed logical density from `480` to `300`.
- The current LSPosed log window contained no DPIS module-entry for the Chrome
  app process around that launch. Treat this as no app-process entry observed,
  not as proof that every possible app-process hook was absent.

Interpretation:

- Chrome app-process injection is not required for this observed launch-time
  viewport mutation. DPIS is loaded in `system_server`; that hook resolves the
  target Activity's UID/user and changes the configuration sent to Chrome.
  Chrome then receives the changed configuration as an ordinary app process.
- The selected user-999 value came from the target-user property fallback in
  this system_server route. This is evidence of the existing per-user runtime
  delivery path, not evidence that the primary UI has already committed the
  user-999 archive through a centralized root-backed editor.
- App-process scope remains necessary for behavior implemented only by hooks
  installed inside the target app, such as app-specific Resources/WebView/font
  routes that are not covered by system_server mutation. Package-level scope
  must not be represented as per-user authorization.
- Therefore, a separate DPIS UI instance in MultiApp is not needed for the
  system_server viewport route. Whether the target app needs to be selected in
  LSPosed depends on which app-process hooks are required; the package-scoped
  selector does not itself establish user-specific config ownership.

The active target was started explicitly; LSPosed scope was not changed and no
configuration or persistent properties were edited.

This is the living tracker for the Modern viewport/runtime investigation.


### 2026-10-20 Modern system_server per-user gate feasibility experiment

Status: historical probe only. The temporary gate implementation and its
experiment-only tests were removed after confirming per-user UI ownership. The
system_server target-UID/user identity route and user-specific property fallback
remain active; there is no current user-facing or runtime `user_gate` control.

Historical probe implementation:

- `UserPackageRuntimeGate` temporarily read a root-published property keyed by
  `(packageName, targetUserId)`. Explicit `0` skipped both snapshot and
  property-fallback lookup; a missing property preserved the pre-gate behavior.
- Modern `HookInstaller` enabled that optional check. Legacy was unchanged.
- The probe tested the gate's per-user selectivity. It did not establish a
  centralized configuration owner or authorize one user's UI to edit another
  user's archive.

Device experiment on `PJZ110` (`192.168.5.130:5555`):

- Installed Modern Debug APK SHA-256:
  `1015e392bc255c01b7d472fe297410163f021d57a36237376f63afd73802c751`.
- Set only user 999 Chrome gate to `0`, user 0 gate to `1`, rebooted so
  system_server loaded the new hook, and explicitly cold-started Chrome in both
  users. User 999 launched at `360x792@480dpi`; user 0 remained at
  `288x634@600dpi` (`sw288dp`).
- Reversed gates: user 0 `0`, user 999 `1`. User 0 launched at
  `360x792@480dpi`; user 999 returned to `sw576dp` (`576x1267@300dpi`).
- Existing archives remained unchanged: user 0 Chrome stays at
  `relative_scale:80000`, user 999 at `relative_scale:160000`. Existing
  viewport properties also remained unchanged.
- Both gate properties were restored to explicit `1` (allowed) after the
  experiment. Android `setprop` does not remove a persistent property by setting
  an empty value. No archive edits were made. The probe proved only that the
  temporary runtime gate could suppress one target user without changing saved
  config; DPIS no longer reads these gate properties.

The 2026-10-20 user/package gate experiment remains runtime-selection evidence,
not a cross-user UI implementation plan. A primary-space editor for another
user's archive is out of the current product scope; reconsider it only through
a separate product decision and a verified LSPosed scope/persistence design.


### 2026-11-12 compat fixed-point input gate

The shared app-process viewport read path now treats non-positive metrics geometry as invalid viewport input. A `DisplayMetrics` value with `widthPixels <= 0` or `heightPixels <= 0`, or non-positive/non-finite density values, is passed through without viewport projection, cache insertion, or baseline replacement. Font-only handling remains separate. This prevents an uninitialized `0x0` metrics object from becoming a compat source and causing later source-change resolution.

The diagnostic report now prints both requested and effective viewport mode. `auto` is system-first when system hooks are enabled; only an explicit `compat` capture proves the app-process fixed-point route. The new guard is covered by callable Resources/cache tests. It is not a performance claim; device A/B or Perfetto evidence is still required.

#### Compat ownership and invalid-source boundary

Compat app-process projection rejects zero or negative geometry and non-finite or
non-positive source density values without mutating the baseline or projected
cache. Invalid callbacks pass through and emit only low-volume audit evidence.
When a process snapshot freezes `APP_PROCESS + COMPAT`, `ResourcesImpl` callbacks
retain that owner without re-reading store or marker ownership; `SYSTEM_SERVER`
and `UNKNOWN` behavior is unchanged.

### 2026-11-18 QQ 9.3.80 compat Configuration projection bisection

Status: device captures plus the user's qualitative visual comparison. The user kept the
same QQ page and reported the result for each route mask. No screenshot ruler or pixel
measurement was collected, so “normal”/“about 140%” remains a visual report, not a measured
scale. These runs do not establish performance.

| Run | Disabled compat viewport routes | User observation |
|---|---|---|
| 1 | ResourcesManager Configuration + ResourcesImpl projection groups | Appeared normal |
| 2 | ResourcesManager Configuration projection group only | Normal |
| 3 | ResourcesImpl writer group only | About 140%, abnormal |
| 4 | ResourcesKey source only | About 140%, abnormal |
| 5 | Broad ResourcesManager config callback group | Normal, about 119% |
| 6 | ResourcesManager global source only | About 140%, abnormal |
| 7 | ResourcesManagerCreate source only | About 140%, abnormal |
| 8 | ResourcesManagerActivity source only | About 140%, abnormal |
| Final default | r1218 compat owner policy; no probe masks | User said it seemed normal, with limited side-by-side comparison |

The route-mask counters confirmed each requested experiment. The package measurements
also showed the same calculated target (428dp@404dpi) and no repeated @340/@285 ladder in
the normal and abnormal runs. This rules against the target formula as the discriminating
factor; the visual change tracked whether the compat ResourcesManager Configuration
projection was allowed. The production policy now disables that projection for compat
while keeping Manager hooks installed for font, lifecycle, resource creation and framework
integration. Creation may still copy its current Configuration density into mMetrics. See
`history.md` for the decision history and `resources-windowmetrics.md` for scope details.
