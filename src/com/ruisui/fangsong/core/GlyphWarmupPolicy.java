package com.ruisui.fangsong.core;

/**
 * Thread-safe state machine for background glyph repository warmup.
 *
 * <p>Ensures at most one load runs at a time, prevents permanent stickiness by
 * allowing retries after a failure cooldown, and throttles "not ready" skip
 * logs on the main thread while warmup is in flight.
 */
public final class GlyphWarmupPolicy {
    public static final long DEFAULT_RETRY_COOLDOWN_MS = 10_000L;
    public static final long DEFAULT_SKIP_LOG_COOLDOWN_MS = 5_000L;

    private final long retryCooldownMs;
    private final long skipLogCooldownMs;
    private boolean ready = false;
    private boolean loading = false;
    private boolean hasFailed = false;
    private long lastFailureMs = 0L;
    private boolean hasSkipLogged = false;
    private long lastSkipLogMs = 0L;

    public GlyphWarmupPolicy() {
        this(DEFAULT_RETRY_COOLDOWN_MS, DEFAULT_SKIP_LOG_COOLDOWN_MS);
    }

    public GlyphWarmupPolicy(long retryCooldownMs, long skipLogCooldownMs) {
        this.retryCooldownMs = retryCooldownMs < 1L ? 1L : retryCooldownMs;
        this.skipLogCooldownMs = skipLogCooldownMs < 1L ? 1L : skipLogCooldownMs;
    }

    /**
     * Attempts to claim the single background warmup slot.
     *
     * @param nowMs monotonic clock timestamp in milliseconds
     * @return {@code true} if the caller should start loading now, {@code false}
     *         if already ready, already loading, or still within failure cooldown
     */
    public synchronized boolean beginLoad(long nowMs) {
        if (ready || loading) return false;
        if (hasFailed && nowMs >= lastFailureMs && (nowMs - lastFailureMs) < retryCooldownMs) {
            return false;
        }
        loading = true;
        return true;
    }

    /** Marks the glyph repository as loaded and ready for use. */
    public synchronized void onLoaded() {
        loading = false;
        ready = true;
        hasFailed = false;
    }

    /** Records a load or dispatch failure and starts the retry cooldown window. */
    public synchronized void onFailed(long nowMs) {
        loading = false;
        if (!ready) {
            hasFailed = true;
            lastFailureMs = nowMs;
        }
    }

    public synchronized boolean isReady() {
        return ready;
    }

    public synchronized boolean isLoading() {
        return loading;
    }

    /**
     * Rate-limits "glyphs warming up; skipped" logs when conversions trigger
     * before background warmup completes.
     */
    public synchronized boolean shouldLogNotReady(long nowMs) {
        if (!hasSkipLogged || nowMs < lastSkipLogMs
                || (nowMs - lastSkipLogMs) >= skipLogCooldownMs) {
            hasSkipLogged = true;
            lastSkipLogMs = nowMs;
            return true;
        }
        return false;
    }
}
