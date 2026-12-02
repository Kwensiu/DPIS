# Legacy Runtime: QQ and Window Ownership

> Scope: QQ floating-window evidence, display/window ownership, missing WindowMetrics, and dual-rectangle boundaries.
>
> This is a living investigation document linked from `docs/legacy-runtime-resync.md`. Source records, dates, statuses, measurements, and uncertainty are retained.

## Status Contract

- Per-record status and evidence wording below is authoritative for that record.
- Event dates are not treated as document update dates unless the source states that explicitly.
- Code/JVM evidence does not establish device or performance verification.

## 2026-11-02 QQ diagnostic 2036 display-pixel ownership

Diagnostic 2036 recorded a complete system-server result of `299x658@578dpi`,
whose display-sized pixels are approximately `1080x2377`. In the same startup,
Resources callbacks also carried `1080x2208` and a later lifecycle snapshot
reported that size as `publishedDisplay`; other Resources evidence carried
`1080x2376`/`1080x2377`. This establishes a display-pixel ownership mismatch,
but the capture does not identify the exact `VirtualDisplayState` write that
first supplied `1080x2208`.

Review found that importing a complete marker could combine its system-server
dp/density result with cached process pixels based only on matching smallest
width. A system-bar-inset Resources height could therefore be retained as the
display height. Shared marker import now derives pixel bounds from the complete
marker and reuses cached pixels only when both dimensions agree within the
marker's integer-rounding tolerance. A behavior test covers the `1080x2208` versus `299x658@578dpi` mismatch;
Modern uses the same rule.

The trace has no QQ FrameTimeline rows. Its `dispatchInputEvent MOVE` slice is
167.24ms, but this is not proof of DPIS causality. The diagnostic aggregate
reports 35,356 Resources display-metrics calls (sampled p50/p95/p99 22/49/97us,
maximum 87,082us); this shows a hot path worth measuring, not the source of
visible jank. The package does not record a verifiable DPIS build identifier,
so it cannot establish whether this capture ran the latest local build.


## 2026-11-02 QQ floating-window resource route remains installed

Shared diagnostic 23 showed that QQ's flexible share Activity exposes
`1080x1920` physical pixels with a `360x640@480` Configuration even after a
system-server display result has been published. The confirmed display marker
must not disable the app-process Resources and WindowMetrics observation chain:
the secondary Activity still needs local window-scoped Configuration
projection, while display ownership and marker publication stay with
system_server.

The Legacy/Modern shared installer now keeps those hooks installed under
confirmed system ownership. The route still defers display-shaped callbacks,
records window bounds, and avoids publishing a window result as a display
baseline. The intermittent blank share symptom remains separate and
unreproduced.


## 2026-11-02 QQ floating-window evidence enrichment

Shared resource lifecycle evidence now records configuration-derived physical
pixels, remembered active-window bounds, published display pixels, and explicit
window/display matches. The ResourcesManager route records the system-server
ownership early-defer decision with its window-scope evidence. This change only
improves diagnosis and does not claim to fix QQ floating-window scaling or the
separate intermittent blank share symptom.


## 2026-11-01 Floating-window configuration projection correction

The follow-up QQ capture showed the floating Activity could retain
`360x640@480` while its `DisplayMetrics` reached `@578`; metrics-only density
does not scale dp-based layout. Shared Resources configuration consumers now
allow app-process projection for a separately classified window even when
system_server owns the display result; compat keeps its existing metrics-only
window-borrow behavior. Display-scoped Configuration and display marker
ownership remain with system_server. A fresh device run is still required. The
intermittent blank share window is separate and remains unreproduced; this
change does not claim to fix it.


## 2026-10-28 QQ font route window metrics re-projection

The 19:25 QQ capture selected `auto` viewport and `system_emulation` font. The
package reports `110%` effective font scale because the device baseline font
scale is 110%. The main process entered the Resources metrics route 8,296 times
and took the slow resolver path 7,904 times. Perfetto recorded 12.86 seconds
of main-thread Running in a 17.09-second trace, with 173 janky frames, 44
`App Deadline Missed`, and 80 `Buffer Stuffing` events.

The repeated records showed `582dpi -> 600dpi`, `scaledDensity 3.645 -> 4.125`,
and window pixels alternating between `2376` and `2208`. A confirmed
system-server marker plus current window bounds now uses direct density
normalization, preserving window pixels and applying the font factor without
re-entering the full viewport resolver. Compat mode and unconfirmed markers
retain the existing route.


## 2026-11-02 Window configuration without WindowMetrics evidence

Status: pending-confirmation; the source entry contained no body.

## 2026-11-01 Launch configuration ownership repair

The first repair kept a smaller actual-window result in the Activity override
configuration while protecting the current/display configuration. QQ diagnostic
1144 showed that this still coincided with another QQ process entry shortly
after the window launch. The shared system_server window launch write is now
disabled: smaller-window viewport and launch-only `fontScale` values are not
written to either LaunchActivityItem Configuration. Full-display launch
mutation remains unchanged; app-process window metrics own any window-local
density projection. Device validation remains pending.


## 2026-11-02 QQ dual-rectangle callback boundary

Status: pending-confirmation; the source entry contained no body.
