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

After confirmation, DPIS first reports that it is reading the current scope. It then shows counts for apps stopped and targets processed. Before each stop, DPIS synchronizes that app's pending runtime properties; if synchronization fails, DPIS leaves that app running and counts it as failed. When a sync fails, the final notification includes a representative reason without naming the app. The final notification reports the number stopped, or how many could not be confirmed. The system framework is excluded from this batch operation.

Neither progress notification lists app names. The result notification stays in the notification shade until dismissed.

## Notification access

If DPIS notifications or the process-action notification channel are disabled, the operation continues and DPIS shows a one-time hint to enable notifications so its progress and result can be seen. On Android 16 and later, DPIS can request the system's promoted ongoing progress presentation when available. Android controls whether that presentation is eligible and shown; the regular progress notification is used otherwise.