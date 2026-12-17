---
title: Process action notifications
description: Follow Hook reload and scoped app stop progress and results through DPIS notifications.
---

# Process action notifications

DPIS shows a notification while a confirmed **Reload Hook** or **Restart scope** action is in progress, then updates it with the result. These actions have separate progress notifications, so running one does not make the other appear busy.

## Reload Hook

The progress notification shows how many running Hook targets have responded, such as “2/5 target responses received.” It does not list package names. When the request finishes, the notification reports the number of successful responses, unsuccessful responses, and targets that did not respond before the wait ended. If the framework supplies a failure message, DPIS includes a short representative detail with the failure reason.

A confirmed response means the framework confirmed the reload outcome for that target. It does not by itself guarantee that every visible effect in the target app changed; that depends on the app and the hooks in use. Reload Hook remains separate from stopping scoped apps. DPIS still recommends restarting the scope when needed to ensure scaling is correct.

## Restart scope

After confirmation, DPIS reads the active scope through the Modern build's libxposed service, then reports counts for apps stopped and targets processed. The Legacy build cannot read the active scope and will report that it is unavailable. Before each stop, DPIS synchronizes that app's pending runtime properties; if synchronization fails, DPIS leaves that app running and counts it as failed. The system framework is excluded from this batch operation.

Neither progress notification lists app names. The result notification stays in the notification shade until dismissed.

## Notification settings

Open **Settings → General → Notifications** to disable optional DPIS notifications or manage **Scope stop progress**, **Hook reload progress**, and **Diagnostic capture** separately. Turning off the global switch hides optional operation progress and result notifications and diagnostic completion notices; it does not disable diagnostic capture support. Turning off a process-action category only hides that category's notices; its operation still runs. The **Diagnostic capture** switch controls whether DPIS uses a foreground service notification to improve background reliability during diagnostic capture, even when the global optional-notifications switch is off. Turning it off skips both the foreground service and its wake lock; capture may be less stable if DPIS is backgrounded. Diagnostic completion notices follow the global notification switch. Android notification settings may still affect notification visibility. The preference is checked when a capture starts; changing it does not stop an already-running capture service.


## Notification access

If DPIS's global switch and the relevant process-action category are enabled, but Android notification permission or the process-action channel prevents posting, the operation continues and DPIS shows a one-time hint to restore system notification access. Turning off the DPIS global switch or that category suppresses its notifications without triggering this permission hint. On Android 16 and later, DPIS can request the system's promoted ongoing progress presentation when available. Android controls whether that presentation is eligible and shown; the regular progress notification is used otherwise.