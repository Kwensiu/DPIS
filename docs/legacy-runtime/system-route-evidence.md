# Legacy Runtime: System Route Evidence

> Scope: Legacy system_server transaction observations, target-user selection, and route effectiveness boundaries.
>
> This is a living investigation document linked from `docs/legacy-runtime-resync.md`. Source records, dates, statuses, measurements, and uncertainty are retained.

## Status Contract

- Per-record status and evidence wording below is authoritative for that record.
- Event dates are not treated as document update dates unless the source states that explicitly.
- Code/JVM evidence does not establish device or performance verification.

## 2026-10-27 System route transaction observation on PJZ110

Status: shared diagnostic instrumentation added; no Legacy system-route behavior
was changed.

The app-process `viewport_marker_app_consume` event now records marker
provenance, elapsed id, source/result signatures, and the incoming
Configuration signature. This gives Legacy and Modern resource consumers the
same evidence boundary. The PJZ110 Bilibili capture observed only
`provenance=a` and `app-process-borrow-target`; it did not exercise the Legacy
system_server route. Do not use this capture as Legacy system-route evidence.


## 2026-10-20 Legacy system_server target-user selection

Status: source and JVM behavior tests now require the target Activity's user
identity before applying a launch-item viewport. Device effectiveness remains
unverified.

Legacy `LaunchActivityItem` argument and post-construction routes resolve the
package through `ActivityInfo` and derive the Android user from its associated
`ApplicationInfo.uid`. The config source is queried with `(packageName, userId)`;
package-name-only parsing is not sufficient to select runtime config. If the
activity UID is missing or invalid, the route leaves the launch configuration
unchanged instead of defaulting to user 0. Shared `system_server` source lookups
now require explicit user identity; a matching snapshot owner may provide its
viewport config for any user, and that user's runtime properties take
precedence. Invalid UID evidence fails closed. HyperOS Rust-process native font
setup also requires UID evidence associated with the parsed package. Legacy
unit tests cover user 0, user 999, missing UID, System mode, and Compat mode.
Device effectiveness remains unverified.

## 2026-11-02 Marker user scope in the legacy system_server route

Legacy system_server marker publication and reuse now carry the target Activity
user ID end to end, including the window-scoped "is there a display baseline"
check inside `RelativeViewport.publish()`. That check previously read the marker
through the default user overload, which resolves to the calling process user;
`system_server` is always user 0, so a secondary-user launch consulted the wrong
marker namespace.

Marker values are `v3` with a scope field. `v1`/`v2` values still parse, but
their scope is unset, so any consumer that requires a display baseline treats
them as absent. Legacy builds share this marker format and the same hot-reload
reset of process-local marker, virtual-display, and projection state.


## 2026-10-27 Bilibili near-100% auto ratio boundary deferred

Status: shared runtime finding; observed and deferred.

Bilibili captures show that the current route's performance depends more on
metrics stability than on visible scale alone. Auto 101% produced about
`77,617` main-process display-metrics calls, with `9,859` slow-path resolutions
and output heights varying between approximately `2375` and `2378` pixels.
Its longest main-thread input slice was about `213 ms`, mostly Running. Auto
128% had about `192` slow-path resolutions and a longest input slice around
`220 ms`. By contrast, the user's compat 128% capture had only `49` slow-path
resolutions and a longest input slice around `98 ms`, and was reported as
comparatively fluent.

This is evidence for a near-100% rounding/state-boundary issue in the auto
route, not proof that DPIS directly occupies the full input slice. The issue is
deliberately deferred. Keep the captures and route counters as the baseline for
a future stable-pixel-rounding change; do not mark the 101% route fixed or
change shared ownership semantics based on this note alone.


Status: active.

The diagnostic package showed a configuration such as `379dp x 834dp at
456dpi` whose density-scaled pixels still matched the physical `1080 x 2376`
display, while `WindowBoundsState` retained a shorter active-window record.
The app-process resource bridge incorrectly treated that configuration as a
window and repeatedly rewrote it toward the `540dp` system result. When a
system-server relative result is published, a configuration that reconstructs
the current display pixels is now treated as display-owned before active-window
classification. Genuine smaller-window configurations remain app-process
owned.

The follow-up package showed why the first adjustment was insufficient: the
app-process `VirtualDisplayState` could still contain `1080 x 2208` while
`WindowMetrics` had already reported the physical `1080 x 2376` display. The
ownership check now prefers the package's recorded display baseline before
falling back to that shared state. The display callback also skips a density
already published by system_server, preventing a second `320 -> 213` rewrite.
The package was configured at `150%` in this capture, so no device result is
claimed from it.

A newer diagnostic capture showed that `Resources` can observe the same
system-server configuration in two stages: first `540dp x 1188dp` with the old
`456dpi`, then the matching `320dpi`. It can also run before a
`WindowMetrics` callback records `1080 x 2376`. The shared ownership policy
now reconstructs display pixels directly from the fresh system-server marker
and treats the published result dimensions as system-owned during that
short-lived density transition. This prevents `ResourcesRead` and
`ResourcesImpl` from alternately rewriting `379dp` and `540dp`; genuinely
shorter physical windows still do not match the marker baseline and remain
app-process owned. Unit tests cover both timing cases. Device behavior remains
unverified until this build is installed and a new diagnostic package is
captured.

Pack `dpis-diagnostic-com.tencent.mm-20261015-095005-202` skipped the main
WeChat configuration while side processes still rewrote `360dp` to `540dp`.
Shared with Modern: a source-width configuration stays on the generic app
path. Pixel equality is not treated as the published result. A full-display
window that already has the target width keeps that width instead of falling
back to the physical `379dp`. A shorter window keeps its existing density. A full-screen launch
configuration classified as a window still receives the relative result, so
the process starts at the target width. A smaller window does not.

## 2026-11-13 System-server owner identity evidence

The shared system-server package resolver now follows `info`, `mInfo`,
`mActivityRecord`, and `activityRecord` links when collecting UID evidence.
The change remains fail-closed: the discovered `ApplicationInfo` or
`ActivityInfo` must match the requested package and carry a positive UID.
Device capture `533c25ed-7449-4303-b536-6e91010afe07` confirmed that QQ
`config-dispatch` and `relayout-dispatch` callbacks then resolved `userId=0`
and reached `mutation_attempt`/`mutation_result`; no user-0 guessing or
relayout text fallback was added. One activity-start callback remained
unresolved, so the capture proves the observed identity chain rather than a
general runtime or performance fix.

## 2026-11-23 QQ PJZ110 r1428 validation boundary

The shared Modern/Legacy route remains covered by current JVM/build evidence. Modern r1428 and the
installed Legacy Debug APK were both exercised on OPPO PJZ110 (Android 17, ColorOS V17.0.0) with the
no-touch runner. The runner records screenshots, Oplus FlexibleTaskCaptionView bounds, marker-backed
diagnostic ZIPs, and distinguishes resized, moved, and unchanged without comparing mini/full aspect
or visible row counts. Modern and Legacy cold-mini both entered QQ mini at [759,144 - 1020,608] with
workloadAvailable=true. Modern and Legacy mini-to-full restore both reported qqTopResumed=true,
mWindowingMode=fullscreen, miniCaptionAbsent=true, and workloadAvailable=true. The Modern
user-specified left-bottom resize path is now visually verified: [759,144 - 1020,608] became
stable [580,144 - 1020,926] after the longer drag, with three delayed samples agreeing. Legacy
resize was not separately rerun after the successful Modern gesture. Do not infer rendered scale
from route/density logs alone.

The Legacy resource-read churn fix is now device-verified. Legacy uses
HookExecutionPlan.resourcesReadPolicy: SYSTEM viewport stays on creation-time
ResourcesImpl/ResourcesManager projection and no longer installs viewport getter replay; COMPAT and
font-only paths retain their required read hooks. On the same PJZ110, fixed Legacy cold-mini reduced
the trace-wide QQ frame/jank profile from the supplied pre-fix 167/166 jank frames and 4889ms max
frame to 67/10 jank frames and 19.6ms max frame; GC fell from 56 events/9910ms to 23 events/3048ms.
Fixed Legacy mini resize and restore both passed. Legacy resize is evidenced by
.tmp/qq-fix-legacy-resize/manifest.json; restore by .tmp/qq-fix-legacy-restore/manifest.json.
