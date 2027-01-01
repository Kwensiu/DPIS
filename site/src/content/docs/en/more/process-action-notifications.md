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

The **DPIS quick config** panel has no diagnostic button. If you changed settings through the tile, tap **Save** first, then open the main DPIS app.

Select the target app in the app list. If you’re editing a hook chain or choosing a font, return to the app’s main configuration page.

Diagnostics use the saved configuration. If you see **Unsaved** or **Prefill**, tap **Save** first. If you tap **Diagnostic** before saving, DPIS keeps the page open and prompts you to save. The **Unsaved** badge shakes briefly when system animations are on.

Where to find **Diagnostic** depends on the layout.

- In a single pane, tap the bug icon at the top right of the sheet.
- In landscape with two panes, tap the bug icon next to the app details on the right.
- On Wear, tap **Diagnostic** below **Save**.

Tap **Start Recording** on the diagnostic preparation page. Repeated taps during setup start only one recording. Once recording starts, the button turns red and shows **Stop Recording** with the elapsed time.

After you stop, the button shows **Packaging…**. If the target app is still starting, DPIS stops collecting data immediately and waits for the app to launch before creating the package. If launch fails or the recording timer expires before DPIS confirms the launch, you’ll see “Unable to start diagnostic session” and DPIS won’t create a ZIP. Tap **Start Recording** to try again.

Once the package is ready, **Record Again** appears at the bottom, with **Save diagnostic** on the left and **Share diagnostic** on the right. On narrow screens such as watches, DPIS scrolls back to the top of the list to show **Save diagnostic** and **Share diagnostic**. Only **Record Again** stays at the bottom. If packaging fails, tap **Start Recording** to retry.

Once packaging finishes, tap the ZIP filename to copy the path to a shared copy. You can do this before sharing. Creating the first copy can take a moment and uses cache space. Stay on the page until you see “Diagnostic path copied” before pasting. Starting a new recording or leaving the page cancels the pending copy. The path points to the private DPIS cache and stops working when the file is cleared. Use **Share** to give another app access to the ZIP.

After tapping **Share** on the diagnostic preparation page, wait for the system share menu to open. Repeated taps open it only once. Starting a new recording, leaving the page, or switching away from DPIS before the menu opens cancels the request.

If you see “Could not prepare the diagnostic package for sharing” on the diagnostic preparation page or in **Cache management**, check that the ZIP is still listed in **Cache management** before trying again.

DPIS saves these settings immediately for all apps. Adjust them before tapping **Start Recording** or **Record Again**. They lock as soon as you tap the button and stay locked through setup, recording, stopping, and packaging. You can change them again once the package is ready or the attempt fails.

- **Restart App** is on by default. DPIS force-stops the target app before launching it. Turn this off to open the app without stopping it first.
- **Back to Stop** is on by default. Recording stops when you leave DPIS and return. Turn this off to keep recording until you stop manually or the timer expires.
- **Duration** is off by default. Turn it on to stop recording after the selected number of seconds, even when **Back to Stop** is off.

DPIS stores diagnostic packages in its internal cache. The default automatic cleanup period is **7 days**. Under **Cache management → Automatic cleanup**, choose **3 days**, **7 days**, **30 days**, or **Never**. Changing this setting does not delete files immediately. On the next cold start, DPIS checks for expired packages in the background using the new setting. DPIS waits until the original ZIP and all its shared copies have expired before removing them automatically.

Even if you select **Never**, Android may clear cached files early when storage is low. To keep a diagnostic package, tap **Save** in **Cache management** and choose where to save the ZIP file.

Open the same page from the history button on the diagnostic preparation page or from **Settings → Other → Cache management**. Apps are listed by total cache size, largest first. An installed app shows its icon and name. If the app is no longer installed, its package name and a placeholder icon appear instead.

Tap an app to see the number and total size of its diagnostic packages. Recordings are grouped by date, newest first. Tap the sort button in the upper right to switch from **By time** to **By size**, largest first. Tap again to show the newest recordings first. When space is limited, the button shows only the sort icon.

Each row shows the start time next to a ZIP icon, with the recording duration and file size underneath. When you sort by size, the date appears above the start time. Tap the row to see the full ZIP filename.

The button group on the right contains **Delete**, **Save**, and **Share**, from left to right. Touch and hold a button to see its label. If space is limited, tap **More** to find the remaining actions. Sharing updates the displayed usage after preparing the copy. If you delete the current diagnostic result, you can start a new recording when you return to the diagnostic preparation page.

If the card under **Diagnostic packages** says “No cached diagnostic packages”, other cached files may still take up space.

Cache usage includes diagnostic packages, downloaded updates, release notes, font debug files, and other DPIS cache files. **Clear cache** refreshes the total and package list when it finishes. If the cache fails to load, reopen the page. If clearing fails, try again. If DPIS reports old font debug files in `Download/DPIS`, delete them manually.

## Notification settings

Open **Settings → General → Notifications** to disable optional DPIS notifications or manage **Scope stop results**, **Hook reload progress**, and **Diagnostic capture** separately. Turning off the global switch hides optional operation progress and result notifications and diagnostic completion notices; it does not disable diagnostic capture support. Turning off a process-action category only hides that category's notices; its operation still runs. The **Diagnostic capture** switch controls whether DPIS uses a foreground service notification to improve background reliability during diagnostic capture, even when the global optional-notifications switch is off. Turning it off skips both the foreground service and its wake lock; capture may be less stable if DPIS is backgrounded. Diagnostic completion notices follow the global notification switch. Android notification settings may still affect notification visibility. The preference is checked when a capture starts; changing it does not stop an already-running capture service.


## Notification access

DPIS shows this one-time generic hint only when its global notification switch and the relevant process-action category are enabled but Android permission or the process-action channel blocks posting: “Action notifications are unavailable; check DPIS notification access.” A notification-posting failure does not stop the action; the hint may appear when an initial progress or final result notification cannot be posted, so it does not mean the action is still running. Turning off the DPIS global switch or that category suppresses the corresponding notices and this hint. On Android 16 and later, DPIS can request the system's promoted ongoing progress presentation when available. Android controls whether that presentation is eligible and shown; the regular progress notification is used otherwise.
