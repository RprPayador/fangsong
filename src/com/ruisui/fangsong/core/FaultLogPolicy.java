package com.ruisui.fangsong.core;

/**
 * Pure-Java count-based rate-limiting policy and exception-name sanitizer for
 * diagnostic logging on recurring failure paths.
 *
 * <p>Emits on the first occurrence, then every {@code reportEvery} occurrences,
 * up to a hard cap of {@code maxLogs} lines so persistent failures stay visible
 * without flooding logcat. All mutable state is synchronized for multi-threaded
 * callers (such as Binder pool threads).
 */
public final class FaultLogPolicy {
    public static final int DEFAULT_REPORT_EVERY = 32;
    public static final int DEFAULT_MAX_LOGS = 16;
    public static final int DEFAULT_MAX_NAME_LEN = 36;

    private final int reportEvery;
    private final int maxLogs;
    private int occurrences;
    private int logged;

    public FaultLogPolicy() {
        this(DEFAULT_REPORT_EVERY, DEFAULT_MAX_LOGS);
    }

    public FaultLogPolicy(int reportEvery, int maxLogs) {
        this.reportEvery = reportEvery < 1 ? 1 : reportEvery;
        this.maxLogs = maxLogs < 1 ? 1 : maxLogs;
    }

    /**
     * Records one fault occurrence and decides whether a diagnostic log line
     * should be emitted for it.
     *
     * @return {@code true} on the first fault, then every {@code reportEvery}
     *         occurrences while {@code loggedCount() < maxLogs}; {@code false}
     *         once the cap is reached.
     */
    public synchronized boolean shouldLog() {
        if (occurrences < Integer.MAX_VALUE) {
            occurrences++;
        }
        if (logged >= maxLogs) {
            return false;
        }
        if (logged == 0 || occurrences % reportEvery == 0) {
            logged++;
            return true;
        }
        return false;
    }

    public synchronized int occurrences() {
        return occurrences;
    }

    public synchronized int loggedCount() {
        return logged;
    }

    public synchronized boolean isLimitReached() {
        return logged >= maxLogs;
    }

    /**
     * Returns a sanitized, printable-ASCII simple class name for {@code t},
     * bounded to {@link #DEFAULT_MAX_NAME_LEN} characters. Never includes
     * exception messages or user data.
     */
    public static String safeExceptionName(Throwable t) {
        return safeExceptionName(t, DEFAULT_MAX_NAME_LEN);
    }

    /**
     * Returns a sanitized, printable-ASCII simple class name for {@code t},
     * bounded to {@code maxLen} characters.
     */
    public static String safeExceptionName(Throwable t, int maxLen) {
        if (t == null) return "unknown";
        int cap = maxLen < 1 ? 1 : maxLen;
        String raw = t.getClass().getSimpleName();
        if (raw == null || raw.isEmpty()) {
            raw = t.getClass().getName();
            if (raw != null) {
                int dot = raw.lastIndexOf('.');
                if (dot >= 0 && dot + 1 < raw.length()) {
                    raw = raw.substring(dot + 1);
                }
            }
        }
        if (raw == null || raw.isEmpty()) return "unknown";
        StringBuilder sb = new StringBuilder(Math.min(raw.length(), cap));
        for (int i = 0; i < raw.length() && sb.length() < cap; i++) {
            char c = raw.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.' || c == '$') {
                sb.append(c);
            }
        }
        return sb.length() == 0 ? "unknown" : sb.toString();
    }

    /**
     * Walks {@link Throwable#getCause()} up to 8 hops and returns the sanitized
     * simple class name of the root cause, bounded to {@code maxLen} characters.
     */
    public static String safeRootCauseName(Throwable t, int maxLen) {
        if (t == null) return "unknown";
        Throwable cur = t;
        for (int i = 0; i < 8 && cur.getCause() != null && cur.getCause() != cur; i++) {
            cur = cur.getCause();
        }
        return safeExceptionName(cur, maxLen);
    }
}
