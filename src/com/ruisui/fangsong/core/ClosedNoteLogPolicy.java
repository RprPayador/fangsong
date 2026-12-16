package com.ruisui.fangsong.core;

/**
 * Log-frequency policy for notes that are already closed and therefore cannot
 * deliver listener events. The closed-note cache itself is kept by the caller;
 * this policy only decides when a degrade line is worth printing so a long
 * session does not log one line per closed note (and never per stroke).
 */
public final class ClosedNoteLogPolicy {
    public static final int DEFAULT_REPORT_EVERY = 64;

    private final int reportEvery;
    private final int limit;
    private int logged;
    private boolean limitReported;

    public ClosedNoteLogPolicy() {
        this(DEFAULT_REPORT_EVERY, 64);
    }

    public ClosedNoteLogPolicy(int reportEvery, int limit) {
        if (reportEvery < 1) reportEvery = 1;
        if (limit < 1) limit = 1;
        this.reportEvery = reportEvery;
        this.limit = limit;
    }

    /**
     * @param closedCount number of closed notes known after recording this one
     * @return true only for the first degrade, then every reportEvery entries,
     *         then a single line when the cache limit is reached.
     */
    public boolean shouldLog(int closedCount) {
        if (closedCount <= 0) return false;
        if (logged == 0) {
            logged = 1;
            return true;
        }
        if (closedCount >= limit) {
            if (limitReported) return false;
            limitReported = true;
            logged++;
            return true;
        }
        if (closedCount % reportEvery == 0 && closedCount > logged) {
            logged = closedCount;
            return true;
        }
        return false;
    }

    public int loggedCount() {
        return logged;
    }
}
