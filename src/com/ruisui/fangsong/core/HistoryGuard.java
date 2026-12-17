package com.ruisui.fangsong.core;

/**
 * Suppresses automatic conversion after Samsung's own history operations.
 *
 * A native undo/redo/remove restores or re-applies existing ink; that is not
 * new handwriting, so the restored objects must become a new safe baseline and
 * must never be re-converted just because a snapshot grew. Suppression lasts
 * until a genuine user addition (HISTORY_COMMIT/SUBMIT) is observed.
 */
public final class HistoryGuard {
    private boolean suppressed;
    private long suppressedGroup = -1L;
    private int historyEvents;

    public static boolean isHistoryEvent(int historyEventType) {
        return historyEventType == PageTracker.HISTORY_UNDO
                || historyEventType == PageTracker.HISTORY_REDO
                || historyEventType == PageTracker.HISTORY_REMOVE;
    }

    /** Records a native history operation for the given visual page group. */
    public void onHistoryEvent(int historyEventType, long groupId) {
        if (!isHistoryEvent(historyEventType)) return;
        suppressed = true;
        suppressedGroup = groupId;
        historyEvents++;
    }

    /** A genuine user addition ends suppression for that group. */
    public void onUserAdd(long groupId) {
        if (!suppressed) return;
        if (suppressedGroup < 0 || suppressedGroup == groupId) {
            suppressed = false;
            suppressedGroup = -1L;
        }
    }

    public boolean isSuppressed() {
        return suppressed;
    }

    public boolean isSuppressedFor(long groupId) {
        return suppressed && (suppressedGroup < 0 || suppressedGroup == groupId);
    }

    public int historyEventCount() {
        return historyEvents;
    }

    public void reset() {
        suppressed = false;
        suppressedGroup = -1L;
    }
}
