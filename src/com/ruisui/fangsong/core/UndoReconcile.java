package com.ruisui.fangsong.core;

/**
 * Keeps the module's in-memory undo depth consistent with Samsung's own
 * history. A native undo/remove that removed every object this module added
 * means the module's transaction is already undone, so the entry must be
 * dropped exactly once; a redo or an unrelated history event must not.
 */
public final class UndoReconcile {
    public enum Action { DROP, KEEP, CLEAR }

    private UndoReconcile() {}

    /**
     * @param historyType          SpenWNote history event type
     * @param entryGroupId         visual page group of the top undo entry
     * @param currentGroupId       visual page group currently active
     * @param anyAddedStillPresent any object this module added is still on the page
     * @param anyOriginalPresent   any original stroke snapshot is already back on the page
     */
    public static Action decide(int historyType, long entryGroupId, long currentGroupId,
            boolean anyAddedStillPresent, boolean anyOriginalPresent) {
        if (entryGroupId == 0 || entryGroupId != currentGroupId) return Action.CLEAR;
        boolean undoLike = historyType == PageTracker.HISTORY_UNDO
                || historyType == PageTracker.HISTORY_REMOVE;
        if (!undoLike) return Action.KEEP;
        if (anyAddedStillPresent) return Action.KEEP;
        // Only drop when the page really shows the restored originals; otherwise
        // keep the entry and let the conservative path preserve the ink.
        return anyOriginalPresent ? Action.DROP : Action.KEEP;
    }
}
