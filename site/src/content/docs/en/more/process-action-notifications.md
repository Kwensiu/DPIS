---
title: Process action notifications
description: Follow Hook reload progress and scoped app stop results through DPIS notifications.
---

# Process action notifications

DPIS shows a progress notification while a confirmed **Reload Hook** action is in progress, then updates it with the result. A confirmed **Restart scope** action only posts its result when it finishes.

## Reload Hook

The progress notification shows how many running Hook targets have responded, such as “2/5 target responses received.” It does not list package names. On Android 16 and later, when the system promotes it as a Live Update, the collapsed display uses the shorter “2/5” form. When every target confirms a successful reload, the result says “Hook reload completed” and reports the successful target count. Otherwise, it says “Hook reload incomplete” and reports successful, unsuccessful, and unconfirmed counts with a representative reason. Unsuccessful and unconfirmed are distinct outcomes.

A confirmed response means the framework confirmed the reload outcome for that target. It does not by itself guarantee that every visible effect in the target app changed; that depends on the app and the hooks in use. Reload Hook remains separate from stopping scoped apps. DPIS still recommends restarting the scope when needed to ensure scaling is correct.

## Restart scope

After confirmation, DPIS reads the active scope through the Modern build's libxposed service, then reports counts for apps stopped and targets processed. The Legacy build cannot read the active scope and will report that it is unavailable. Stopping an app does not require synchronizing its pending runtime properties; a sync failure does not prevent the stop. The system framework is excluded from this batch operation.

Hook reload progress does not list app names. The result notification stays in the notification shade until dismissed.

## Diagnostic recording actions

After **Start diagnostic recording** is tapped, the button keeps its primary color while preparation is pending; repeated taps do not start another capture. Once capture begins, it smoothly transitions to the red **Stop recording** state. Stopping immediately transitions to the non-red **Packaging** state; after packaging, the button shows **Record again** on success or returns to **Start diagnostic recording** on failure.

Save any unsaved app configuration before opening diagnostics from the app configuration sheet. If changes are unsaved, DPIS keeps the sheet open, displays a reminder, and briefly shakes the Unsaved badge when system animations are enabled. **Start Recording** starts capture using the saved app configuration. The **Save** button in the app configuration sheet saves that configuration.

The three action switches on the diagnostic preparation page are global settings and persist across diagnostic recordings:

- **Restart the app before recording**: On by default. When **Start Recording** is tapped, DPIS force-stops and starts the target app if this switch is on; when off, DPIS launches the target without force-stopping its existing process.
- **Stop recording when returning to DPIS**: On by default. Returning to DPIS stops recording; when this switch is off, returning to DPIS does not stop recording, but an enabled recording-duration timer can still stop it automatically. Recording can also be stopped manually on the page.
- **Set recording duration**: Off by default. When enabled, recording stops automatically after the selected number of seconds; when disabled, it is not stopped by the duration timer.

Changes to these switches and the selected duration are saved immediately as global settings and are retained the next time the diagnostic preparation page is opened. Once recording starts, the diagnostic action settings are locked for that session.

Diagnostic packages are kept in DPIS's internal cache for 7 days by default. The **Automatic cleanup** menu offers **3 days**, **7 days**, **30 days**, or **Never**. Changing the retention period does not delete files immediately. DPIS clears expired packages on a cold start. If a package has a shared copy, both files are kept until both expire.

The history button at the top of the diagnostic preparation page and **Settings → Other → Cache management** open the same page. Cached packages are grouped by app and sorted by total size, largest first. An installed app shows its icon and app name; if it is no longer installed, the row shows its package name and a placeholder icon. Tap a row to open a sheet listing all diagnostic packages for that app or package, also sorted largest first. Each card shows the filename first, followed by the recording date and duration together (for example, `2026/12/27 · 3s`) and the file size on the right. Use **Save** or **Share** on the right, or the trash button on the left. Sharing updates the displayed usage after preparing the copy. If you delete the current diagnostic result, you can start a new recording when you return to the diagnostic preparation page.

Cache usage includes diagnostic packages, downloaded updates, release notes, font debug files, and other DPIS cache files. **Clear cache** refreshes the total and package list when it finishes. If the cache fails to load, reopen the page. If clearing fails, try again. If DPIS reports old font debug files in `Download/DPIS`, delete them manually.

## Notification settings

Open **Settings → General → Notifications** to disable optional DPIS notifications or manage **Scope stop results**, **Hook reload progress**, and **Diagnostic capture** separately. Turning off the global switch hides optional operation progress and result notifications and diagnostic completion notices; it does not disable diagnostic capture support. Turning off a process-action category only hides that category's notices; its operation still runs. The **Diagnostic capture** switch controls whether DPIS uses a foreground service notification to improve background reliability during diagnostic capture, even when the global optional-notifications switch is off. Turning it off skips both the foreground service and its wake lock; capture may be less stable if DPIS is backgrounded. Diagnostic completion notices follow the global notification switch. Android notification settings may still affect notification visibility. The preference is checked when a capture starts; changing it does not stop an already-running capture service.


## Notification access

DPIS shows this one-time generic hint only when its global notification switch and the relevant process-action category are enabled but Android permission or the process-action channel blocks posting: “Action notifications are unavailable; check DPIS notification access.” A notification-posting failure does not stop the action; the hint may appear when an initial progress or final result notification cannot be posted, so it does not mean the action is still running. Turning off the DPIS global switch or that category suppresses the corresponding notices and this hint. On Android 16 and later, DPIS can request the system's promoted ongoing progress presentation when available. Android controls whether that presentation is eligible and shown; the regular progress notification is used otherwise.