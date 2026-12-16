package com.ruisui.fangsong.core;

/**
 * Pure page-identity/baseline state machine for getObjectList snapshots.
 * Empty snapshots establish page identity with baseline 0 so the first stroke
 * on a blank page is treated as new ink; a different page's first non-empty
 * snapshot is only a baseline and is never converted.
 */
public final class PageBaseline {
    private PageBaseline() {}

    public static final class Decision {
        public final boolean pageChanged;
        public final boolean clearUndo;
        public final boolean scheduleAuto;
        public final int baseline;
        public final int lastSeen;

        Decision(boolean pageChanged, boolean clearUndo, boolean scheduleAuto,
                int baseline, int lastSeen) {
            this.pageChanged = pageChanged;
            this.clearUndo = clearUndo;
            this.scheduleAuto = scheduleAuto;
            this.baseline = baseline;
            this.lastSeen = lastSeen;
        }
    }

    public static Decision onSnapshot(
            boolean pageKnown, Object previousPage, String previousId,
            int previousBaseline, int previousLastSeen,
            Object currentPage, String currentId, int size, boolean autoEnabled) {
        if (currentPage == null) throw new IllegalArgumentException("currentPage required");
        if (size < 0) throw new IllegalArgumentException("negative list size");
        boolean samePage = pageKnown && previousPage != null
                && (previousPage == currentPage
                    || (previousId != null && currentId != null && previousId.equals(currentId)));
        if (!pageKnown || !samePage) {
            return new Decision(true, true, false, size, size);
        }
        int baseline = previousBaseline;
        int lastSeen = previousLastSeen;
        boolean schedule = false;
        if (baseline < 0) {
            baseline = size;
            lastSeen = size;
        } else if (size < baseline) {
            baseline = size;
            lastSeen = size;
        } else if (size > lastSeen) {
            boolean fromEmptyBaseline = baseline == 0 && lastSeen == 0;
            if (fromEmptyBaseline && size > 1) {
                // An empty placeholder/page that suddenly exposes several
                // existing strokes is treated as newly loaded content, not new
                // handwriting. Only a single new stroke after an empty snapshot
                // is scheduled as blank-page first-stroke input.
                baseline = size;
                lastSeen = size;
            } else {
                lastSeen = size;
                schedule = autoEnabled;
            }
        } else if (size < lastSeen) {
            lastSeen = size;
        }
        return new Decision(false, false, schedule, baseline, lastSeen);
    }
}
