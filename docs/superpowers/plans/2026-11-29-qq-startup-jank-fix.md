# QQ startup jank fix plan (2026-11-29)

## Scope

Reduce QQ Modern COMPAT startup jank without claiming that QQ's own layout, Theme lock contention,
or GC is caused by DPIS. Preserve viewport ownership and keep a rollback property until a
marker-bounded A/B proves the change.

## Evidence baseline

The supplied package has 319 QQ frames, 138 over 16.67ms, p99 101.96ms, and two SplashActivity
layout/inflate frames of 1.318s and 2.003s. It also has Resources.Theme contention among
RFW_AsyncInflate workers and concurrent GC. Its automation marker is outside the session, so it is
startup evidence only.

## Execution

1. Run the existing cold-start workload with the current route and save a diagnostic package as the
   baseline.
2. Run the same workload with debug property
   debug.dpis.viewport.disable_resources_read_package=com.tencent.mobileqq. Compare frame
   p95/p99/max, layout/inflate, GC, Theme contention, viewport density/configuration and DPIS
   measured route time.
3. If read-side disable improves startup without density/configuration regression, introduce a named
   QQ startup policy at the existing HookPlanRunner boundary. Keep ResourcesManager and
   ResourcesImpl ownership routes active; do not disable resource creation or stored metrics
   projection.
4. Add or update the narrowest behavior test for the policy decision. Keep the implementation opt-in
   until a second cold-start and scroll/interaction workload confirms no regression.
5. Build Modern and Legacy as required, install Modern on authorized 192.168.5.* devices, and rerun
   marker-bounded cold-start plus scroll/interaction validation.

## Acceptance

- Startup workload marker is available for both A/B packages.
- Startup p95/p99/max and main-thread layout/inflate time improve or remain unchanged with the
  selected route.
- No new 392/441-to-436 correction loop, Configuration@441, crash, or ANR.
- Scroll and interaction evidence is collected separately; startup improvement alone does not close
  the jank investigation.

## Rollback

Remove the QQ-specific startup route or set the debug property to none. Do not change the default
behavior until the evidence satisfies the acceptance criteria.
