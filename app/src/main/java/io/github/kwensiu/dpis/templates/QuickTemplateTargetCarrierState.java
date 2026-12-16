package io.github.kwensiu.dpis.templates;

import io.github.kwensiu.dpis.templates.QuickTemplateTargetCarrierState;

public final class QuickTemplateTargetCarrierState {
    private QuickTemplateTargetCarrierState() {
    }

    public enum CloseReason {
        ORIENTATION_MIGRATION,
        USER_BACK,
        SAVED,
        MISSING_TEMPLATE,
        UNKNOWN
    }

    public static boolean shouldStartPortraitActivity(
            boolean landscapeDetailMode,
            boolean pendingTargets,
            boolean activityStarted
    ) {
        return !landscapeDetailMode && pendingTargets && !activityStarted;
    }

    public static boolean shouldClearPendingAfterResult(
            boolean landscapeDetailMode,
            boolean pendingTargets,
            CloseReason closeReason
    ) {
        return !landscapeDetailMode
                && pendingTargets
                && closeReason != CloseReason.ORIENTATION_MIGRATION;
    }
}
