package com.ruisui.fangsong.core;

/**
 * Pure validation of a native Samsung ObjectsSelected callback before any area
 * conversion runs. Anything ambiguous, empty, cross-page, non-stroke or not on
 * the live page keeps all original ink untouched.
 */
public final class SelectionPolicy {
    private SelectionPolicy() {}

    public static final class Observation {
        public final String modeKey;
        public final String selectionType;
        public final int pageCount;
        public final int selectedCount;
        public final int strokeCount;
        public final boolean sameActivePage;
        public final boolean allOnLivePage;
        public final int distinctCount;
        public final boolean liveListReadFailed;

        public Observation(String modeKey, String selectionType, int pageCount,
                int selectedCount, int strokeCount, boolean sameActivePage,
                boolean allOnLivePage, int distinctCount) {
            this(modeKey, selectionType, pageCount, selectedCount, strokeCount,
                    sameActivePage, allOnLivePage, distinctCount, false);
        }

        public Observation(String modeKey, String selectionType, int pageCount,
                int selectedCount, int strokeCount, boolean sameActivePage,
                boolean allOnLivePage, int distinctCount, boolean liveListReadFailed) {
            this.modeKey = modeKey;
            this.selectionType = selectionType;
            this.pageCount = pageCount;
            this.selectedCount = selectedCount;
            this.strokeCount = strokeCount;
            this.sameActivePage = sameActivePage;
            this.allOnLivePage = allOnLivePage;
            this.distinctCount = distinctCount;
            this.liveListReadFailed = liveListReadFailed;
        }
    }

    /** Returns null when the selection may be converted, else a stable reason. */
    public static String check(Observation o) {
        if (o == null) return "no-observation";
        if (!SelectionMode.isAreaMode(o.modeKey)) return "mode-not-area";
        if (!SelectionMode.matchesSelectionType(o.modeKey, o.selectionType)) {
            return "selection-type-mismatch";
        }
        if (o.pageCount != 1) return "cross-page-or-no-page";
        if (o.selectedCount <= 0) return "empty-selection";
        if (o.strokeCount != o.selectedCount) return "contains-non-stroke";
        if (o.liveListReadFailed) return "page-object-list-failed";
        if (!o.sameActivePage) return "page-not-active";
        if (!o.allOnLivePage) return "object-not-on-live-page";
        if (o.distinctCount != o.selectedCount) return "duplicate-objects";
        return null;
    }
}
