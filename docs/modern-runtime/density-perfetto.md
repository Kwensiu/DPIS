# Modern Runtime: Density and Perfetto

> Scope: Density writes, Perfetto captures, slice attribution, and rejected explanations.
>
> This is a living investigation document linked from `docs/modern-runtime-resync.md`. Source records, dates, statuses, measurements, and uncertainty are retained.

## Status Contract

- Per-record status and evidence wording below is authoritative for that record.
- Event dates are not treated as document update dates unless the source states that explicitly.
- Code/JVM evidence does not establish device or performance verification.

Density writes, trace slices, capture interpretation, and rejected explanations.

### 2026-11-10 Density write trace session boundaries

`DensityWriteTrace` now resets its per-writer sampling and gate-report budgets on
an inactive-to-active capture transition. Calls outside a capture do not consume
the budget, so the first four gate records describe the current capture rather
than process startup.

The trace also covers the app-process metrics writers that were previously
invisible: the SYSTEM window-metrics projection, the ordinary app-process
metrics projection, and the `ResourcesImpl`/`ResourcesConfiguration`/
`ResourcesManager` stable-target configuration and metrics paths. The trace
remains observation-only; no viewport ownership decision or density write order
changes. This improves attribution evidence but does not by itself claim to
resolve QQ jank or the anomalous density ladder.


### 2026-11-09: what the QQ scroll captures actually ruled out

Three separate captures on QQ 9.3.25 (Android 17, 139% font) produced a set of
measured results that contradict the first three explanations this session
produced. Recorded here so the next investigation does not restart from them.

Measured, same protocol, workload window taken from the validated markers:

- font `system_emulation`, viewport off: 1105 frames, gap p50 11.8ms,
  p95 27.7ms, p99 197ms, `viewport.gate/passed_gate: 0`.
- font `system_emulation` + viewport `relative_scale` 119%: 327 frames,
  gap p50 31.1ms, p95 85.7ms, p99 1084ms, `passed_gate: 23783`.

Ruled out:

- Viewport writes are not reachable while viewport is off; `passed_gate: 0`
  and `early_return_viewport_disabled` accounting for every hook entry. Any
  claim that viewport replay caused the viewport-off jank is unsupported.
- `ResourcesImpl#updateConfiguration` is cheap on its own: 37101 slices
  totalling 507ms across a 106s capture, about 13.7us each. It is not a
  stall source by itself.
- `generation_mismatch` was zero in every capture, and `ttl_expired` was 26
  against `decision_miss: 86097`. The metrics reuse misses are not caused by
  generation churn or TTL expiry, so tightening `bump()` cannot explain the
  miss count even though the unconditional call was a real defect.

Still open:

- `decision_miss` is dominated by `FIRST_SCOPE`, and the `entries` map is a
  `WeakHashMap` keyed by the resource scope, so a collected key is the
  current suspect. `decision_miss` has no per-reason breakdown for this case,
  which is an observability gap rather than a conclusion.
- The replay counter reads the hook argument before DPIS rewrites it. A
  capture showed `font.metrics.write/486->480: 40686` against
  `resources_impl.replay_metrics/480->480: 40373`, so a 486-dpi metrics value
  keeps reappearing between DPIS hooks while the incoming configuration stays
  at 480. DPIS derives its target from `config.densityDpi` alone and cannot
  produce 486, but no reachable producer for it exists in this checkout.
- The largest single cost in the UI-thread budget of the traced window was
  not on the DPIS path at all: `Fetching RGB` 131 slices totalling 39.7s,
  plus 5.8s in concurrent mark-compact GC and about 1.5s waiting on the
  `Resources$Theme.obtainStyledAttributes` monitor across the async inflate
  threads.

Discipline note: a shortcut that removes redundant work is still worth
taking, because the redundancy is provable without a performance claim. It
must not be reported as a jank fix. Nothing above establishes that any DPIS
write causes the frame gaps; the two configurations differ by the viewport
route being live, and that route was not isolated.


### 2026-11-09: the density values in the Perfetto-off capture

One capture with the trace disabled (`available=false`, so counts are the only
evidence), QQ 9.3.25, viewport `relative_scale` 119% + font `system_emulation`
139%, 150200ms:

- Every `resources_impl_override` record agreed on one target:
  `metricsDensityDpi=404` and `widthDp` out `=428`, 64 records, no exception.
- 404 is the *correct* result of the route, not a double application. The
  display is 1080px wide at an effective 480dpi, so the source width is
  `1080*160/480 = 360dp`; `360 * 1.19 = 428dp`; and `1080*160/428 = 404dpi`.
  `DisplayHookInstaller.derivePackageScopedOverride` produces exactly this, and
  its early return already guards the "re-derive from an already published
  target" case.
- `119%` means "target width in dp is 1.19x larger", i.e. more dp on screen and
  therefore smaller content. A first reading that 404 < 480 implies inverted
  scaling was wrong. So was the correction offered for it: 404 is *not* above a
  640-derived target, which would be 538dpi for this display. 480 is the
  density the process actually reads (`wm density` override), and 404 is the
  correct 119% result computed from that 480 baseline.
- `resources_impl.replay_metrics` records `config.densityDpi -> metrics.densityDpi`
  *before* `applyDensityOverride` runs. Its right-hand side is therefore the
  value left by the previous hook entry, never the value the current entry will
  write. `101->340`, `202->340` and `404->340` describe state inherited from an
  earlier write, not three applications in one call.
- The one path that really does write something other than 404 is the font-only
  read route: `font.metrics.write/404->340` (2), `404->240` (3), `404->10` (1),
  `404->8` (20). `applyFontOnly` sets `metrics.densityDpi` to
  `config.densityDpi`, so these are reads whose carried configuration had not
  yet reached 404. They are a separate route from the override record above.

So this capture does not show viewport being applied twice. What it does show
is that two different density values (404 and 340, a ratio of 1/1.19) exist in
the process at the same time, and that `applyFontOnly` propagates whichever
`config.densityDpi` it was handed.

##### The repeated-scaling ladder is real, and it is in the configuration

The density values in this capture are not a scatter around 404. They are a
geometric ladder. Every observed `config.densityDpi` is `404 / 1.19^k`:

    404  340  286  240  202  170  143  120  101  85  60  50  42  35  29  24  20  17  14  12  10  8

Each step is the previous value divided by 1.19, within rounding. A single
application can only produce two values (the source 480 and the target 404);
a set of 22 such values means the same ratio was applied again to an already
scaled value. This describes the set of values the process holds, not a
per-instance sequence — the second capture below shows an instance oscillating
between 404, 340 and 436 rather than stepping monotonically down.

`AppProcessDensityProjection.targetDensityDpi` has no fixed point. It returns
`sourceDensityDpi * sourceSmallestWidthDp / targetSmallestWidthDp`, and for a
relative spec `targetSmallestWidthDp = sourceSmallestWidthDp * 1.19`, so the
result is always `sourceDensityDpi / 1.19` regardless of what the source
already is. `applyConfiguration` then rescales the dp fields by
`sourceDensityDpi / targetDensityDpi` and rewrites `config.densityDpi`, which
leaves the physical pixel width unchanged. Feeding the output back in
reproduces the observed ladder exactly:

    call 0: dpi=480 swdp=360  px=1080
    call 1: dpi=404 swdp=428  px=1081
    call 2: dpi=340 swdp=509  px=1082
    call 3: dpi=286 swdp=605  px=1081
    ...

The idempotence guard that should stop this is the final rectangle invariant in
`ResourcesImplOverrideEngine`, which allows a display-shaped result only when
its physical pixels match the callback. It cannot fire here: every rung of the
ladder describes the same 1080px rectangle, so the pixel comparison matches at
every step while the dp and dpi drift. The guard protects the physical
rectangle, and the corruption is in the dp/dpi pair that the rectangle is
expressed in.

Why the relative-ownership guards do not cover it: `RelativeViewportOwnership.shouldDefer`
requires `ViewportApplyMode.SYSTEM`, and `auto` does resolve to `SYSTEM` when
`systemHooksEnabled` is true (this capture: `systemHooksEnabled: true`), so the
deferrals are eligible. Both observed selection sources are still `DERIVED`
(35) and `PUBLISHED_RECORD` (29); the `DERIVED` entries are the ones that
re-derive from the callback instead of retaining the published result.

Not established by this capture: whether the ladder is walked within one process
lifetime or re-entered across restarts, and which of the two sources is the
first rung. Answering that needs the `Resources` identity in the counter key,
which `recordMetricsProbe` already includes but this capture's counters only
expose as aggregate `A->B` totals.


### 2026-11-09: the second capture, with the trace on, corrects the ladder reading

A second QQ capture (`2.3.3-debug.r401-806559f2`, same 119% + 139% config, 31670ms)
ran with `perfetto` enabled and produced `timeline.tsv` rows carrying
`resourcesIdentity`. That field settles the question the first capture could not,
and it contradicts part of what the ladder section above infers.

What `resourcesIdentity` shows:

- Four distinct `Resources` instances in the process: `0x49bb9c1` (192 snapshots),
  `0x517008d` (44), `0x7610b99` (21), `0x65c73b0` (5).
- The density does **not** descend a ladder on any one instance. `0x49bb9c1`
  reports `metrics` at 404 (90 snapshots), 340 (94) and 436 (8), flipping between
  them many times a second: 404 at `.937`, 340 at `.939`, 404 at `.949`, 340 at
  `.958`, and so on for the whole capture.
- So the earlier "each step is the previous value divided by 1.19" reading is a
  description of the *set* of values, not of a per-instance sequence. The set is
  generated by re-deriving, but the process oscillates rather than marching
  monotonically down the ladder. The `AppProcessDensityProjection` fixed-point
  defect is still real and still produces those values; it is not, on its own,
  the thing that decides which value a given instance ends up with.

This second capture also catches the write that the first one never showed:
`metricsDensityDpi=340` appears in 7 `resources_impl_override` records (first
capture: 0 of 64). Those 7 share a signature: `mode=config`,
`scope=window`, `resolutionReason=stale-system-marker`, `selectionSource=DERIVED`,
`gateDecision=ALLOW`, config dp written to `428`, `densityDpi` target `404`, but
`metricsDensityDpi=340`. Config and metrics disagree inside a single record.

The gate that lets this through is the marker branch. `TargetViewportWidthResolver`
validates a normal marker hit against the source:

    source.sourceSignature() == markerRecord?.sourceSignature ||
        source.sourceSignature() == markerRecord?.resultSignature   // :201

The stale branch immediately below imports its record with no such check:

    } else if (systemMarkerAllowed && isStaleSystemMarker(marker)) {
        ...
        return ViewportTargetResolution.fromRecord(imported, "stale-system-marker")  // :215

`stale-system-marker` accounts for 98 of the 256 override records in this
capture, `system-marker` for 158. The stale path skipping the signature
comparison is the concrete reason a 428dp/404dpi target can be applied against a
callback whose dp still encodes a different rung.

Still not established: which producer writes 340 into `metrics` in the first
place. `applyScaledDensityIfChanged` only touches `scaledDensity`, and the
`result.densityDpi = 404` assignment at `ResourcesImplOverrideEngine:697` is the
only `metrics.densityDpi` write on that path, so the 340 has to come from another
route (`DisplayHookInstaller`, `ResourcesMetricsRead.applyFontOnly`, or the reuse
cache). The trace has no DPIS-authored slices, so it cannot attribute it.


### 2026-11-09: density writes now carry a slice

`DensityWriteTrace` emits a Perfetto slice on every `densityDpi` write, named
`DPIS.density/<writer>/<value>/from=<previous>`. Writers wired so far:

| writer label | site |
| --- | --- |
| `config_projection` | `AppProcessDensityProjection.applyConfiguration` |
| `resources_impl` | `ResourcesImplOverrideEngine` (the record that showed 340) |
| `display` | `DisplayHookInstaller` |
| `metrics_read_viewport` | `ResourcesMetricsRead` viewport read path |
| `metrics_read_window` | `ResourcesMetricsRead` window read path |
| `font_only` | `ResourcesMetricsRead.applyFontOnly` |
| `reuse_source` | `ResourcesMetricsReadReuse.applyCachedSource` |
| `reuse_configuration` | `ResourcesMetricsReadReuse.applyCachedConfiguration` |

The two reuse writers matter most for the open question: a cache replay restores
a `densityDpi` captured earlier, which is the one path that can plausibly put a
value back after something else changed it.

Guards follow `ResourcesReadHookInstaller.beginPerfettoRouteSection`: nothing is
emitted unless `RuntimeTransport.isCaptureActive`, the calling thread must be the
process main thread, and emission is sampled at stride 16 per writer with a
separate counter each. The label is built only after those checks, so an
unsampled call allocates nothing. `begin` returns `false` on every early exit
before the section opens, so a caller that pairs it with `end()` cannot leave an
unbalanced section.

What this does not do: it does not change any write, decision, or ordering. It is
observation only. The attribution still needs one capture taken with these points
present; nothing in this entry claims the 340 source has been found.


### 2026-11-10: the trace points were invisible, and the gate reading was wrong

The first capture taken with `DensityWriteTrace` installed still had zero
`DPIS.*` slices. So did the `DPIS.ResourcesRead.slow` sections that had been in
the tree for longer. The cause is the perfetto config, not the trace points:
`Trace.beginSection` is filed under the `sched` atrace category, and
`PerfettoTrace.config` requested `gfx`, `input`, `app`, `view`, `wm`, `res`,
`dalvik` and `art` but never `sched`.

The capture looked healthy, which is what made this easy to miss: 585571 slices
in total and 3019 named `Choreographer`. Those come from `gfx` and `app`, so
atrace itself was working and every DPIS-authored section was silently dropped.
`sched` is present on the device (`atrace --list_categories` lists it), so the
fix is one extra category. `PerfettoTraceTest` now pins it, because the failure
mode is invisible rather than loud.

This also corrects the previous entry's claim that the `stale-system-marker`
branch is *the* gate that lets a foreign density through. That reading came from
the r2 capture, where all 7 anomalous records carried `reason=stale-system-marker`.
The next capture, on the same config, had `reason=system-marker` on all 398
records and still produced 340 and 436. The stale branch is unchecked, which is
still true, but it is not what produces the anomalous values.

A second correction: `gateDecision=REJECT` does not mean the write was skipped.
In this capture all 398 records are REJECT yet `enteredViewportApply=false` only
for the config write. `preservesWindowOrInsetProjection` is true whenever the
selection is `DERIVED` and the callback is window-scoped, which is the case for
every record here, so the reject branch at `:426` is never entered and execution
continues to the `metrics.densityDpi` assignment at `:703`. The `detail` string is
built afterwards at `:733`, so the `metricsDensityDpi` field reports the value
that was actually written — 340 and 436 are real writes, not stale reads.


### 2026-11-10: `sched` was not the reason the slices were missing

The r420 capture, taken with the `sched` category added, still has zero `DPIS.*`
slices. The category itself is the right thing to ask for and the capture now
records it (`trace_config_pbtxt` in the trace metadata lists `atrace_categories:
"sched"`), but it did not fix the absence, so the earlier explanation was wrong.

What the same capture establishes, so the next attempt does not repeat it:

| check | result |
| --- | --- |
| `choreographer` slices | 2119 — atrace is working |
| `animation` / `inflate` / `animator` slices | present — app-level tags are captured |
| `ResourcesImpl#updateConfiguration` on the QQ main thread | 8676 |
| `DPIS.*` slices | 0 |
| QQ main thread tid vs pid | both 12224, so the main-thread guard passes |
| transport state in the target process | `connected` ×21, event path writable |
| `DPIS.density/` string in the installed dex | present in `classes17.dex` |

So the label exists in the shipped code, the guards that can be checked offline
all pass, atrace delivers app-level slices in this very process, and the sections
still do not appear. The one guard that has not been measured is
`RuntimeTransport.isCaptureActive`: it resolves a remote session and requires the
event path to be visible and writable from the target process, and the transport
logs `connected` through a different code path than the one the trace guard reads.

`DensityWriteTrace` now logs `DPIS_DENSITY_TRACE_GATE` with `captureActive`,
`mainThread`, `tid`, `pid` and `sampled` for the first four calls per writer.
That converts the remaining unknown into a single observable line instead of
another full capture spent guessing. Until that line is read, the reason the
slices are absent is not established, and this entry deliberately does not claim
one.

The earlier `sched` entry's reasoning about *why* the slices were missing should
be read as superseded: the category was worth adding, but the diagnosis was a
guess that the next capture disproved.
