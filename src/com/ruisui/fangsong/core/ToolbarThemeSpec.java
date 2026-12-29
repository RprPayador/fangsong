package com.ruisui.fangsong.core;

/**
 * Pure-Java theme palette, configuration-change filter, and icon-load retry
 * contract shared by the Samsung Notes toolbar entry and detail settings panel.
 *
 * Kept free of Android framework dependencies so host-JVM unit tests can
 * directly verify light/dark palettes, non-theme config preservation, and
 * cooldown-gated bitmap recovery.
 */
public final class ToolbarThemeSpec {
    /** Matches Android's {@code Configuration.UI_MODE_NIGHT_MASK} (API 8+). */
    public static final int UI_MODE_NIGHT_MASK = 0x30;
    /** Default cooldown between failed cross-process icon bitmap loads. */
    public static final long DEFAULT_RETRY_COOLDOWN_MS = 5000L;
    /** Minimum alpha required for a native toolbar icon tint to be considered valid. */
    public static final int MIN_TINT_ALPHA = 192;
    /** Maximum RGB channel spread (max - min) allowed for monochrome/neutral gray tints. */
    public static final int MAX_TINT_CHROMA = 24;
    /** Luma threshold separating light-on-dark toolbar tints from dark-on-light tints. */
    public static final int DARK_TOOLBAR_LUMA_THRESHOLD = 140;

    /** Immutable ARGB color palette for the detail settings popup. */
    public static final class Palette {
        public final int panelBg;
        public final int windowBg;
        public final int rowBg;
        public final int titleText;
        public final int bodyText;
        public final int selectedText;
        public final int unselectedText;

        public Palette(int panelBg, int windowBg, int rowBg, int titleText,
                int bodyText, int selectedText, int unselectedText) {
            this.panelBg = panelBg;
            this.windowBg = windowBg;
            this.rowBg = rowBg;
            this.titleText = titleText;
            this.bodyText = bodyText;
            this.selectedText = selectedText;
            this.unselectedText = unselectedText;
        }
    }

    public static final Palette LIGHT = new Palette(
            0xFFFFFFFF, // panelBg
            0xFFFFFFFF, // windowBg
            0xFFFAFAFA, // rowBg
            0xFF212121, // titleText
            0xFF212121, // bodyText
            0xFF1B5E20, // selectedText
            0xFF616161  // unselectedText
    );

    public static final Palette DARK = new Palette(
            0xFF23262B, // panelBg
            0xFF23262B, // windowBg
            0xFF2D3138, // rowBg
            0xFFF2F4F8, // titleText
            0xFFE4E7EC, // bodyText
            0xFF41C3B0, // selectedText
            0xFF9AA1AD  // unselectedText
    );

    private ToolbarThemeSpec() {}

    /** Returns the immutable light or dark palette for the detail panel. */
    public static Palette palette(boolean dark) {
        return dark ? DARK : LIGHT;
    }

    /**
     * Resolves the effective dark-theme flag: a probed host native toolbar
     * tone takes precedence over the Android context night-mode configuration.
     */
    public static boolean resolveDark(Boolean nativeDark, boolean contextNight) {
        return nativeDark != null ? nativeDark.booleanValue() : contextNight;
    }

    /**
     * Returns true only when {@code uiMode & UI_MODE_NIGHT_MASK} actually
     * changed, so rotation, split-screen, or font-scale changes do not discard
     * a previously probed native toolbar tone.
     */
    public static boolean shouldResetNativeProbe(int previousNightMask, int currentNightMask) {
        return previousNightMask != currentNightMask;
    }

    /**
     * Classifies a native toolbar icon ARGB tint into dark toolbar ({@code Boolean.TRUE},
     * light icon tint) or light toolbar ({@code Boolean.FALSE}, dark icon tint).
     * Returns {@code null} for transparent/low-alpha tints or saturated chromatic tints
     * (such as colored pens or highlighters) so they never invert theme detection.
     */
    public static Boolean classifyMonochromeTintDark(int argb) {
        int alpha = (argb >>> 24) & 0xFF;
        if (alpha < MIN_TINT_ALPHA) {
            return null;
        }
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        int maxChannel = Math.max(r, Math.max(g, b));
        int minChannel = Math.min(r, Math.min(g, b));
        if (maxChannel - minChannel > MAX_TINT_CHROMA) {
            return null;
        }
        int luma = (299 * r + 587 * g + 114 * b) / 1000;
        return luma >= DARK_TOOLBAR_LUMA_THRESHOLD ? Boolean.TRUE : Boolean.FALSE;
    }

    /**
     * Cooldown gate for cross-process Plan D toolbar icon bitmap loading.
     * Short-circuits immediately when both light and dark bitmaps are valid;
     * after a failure or partial load, suppresses retries until the cooldown
     * window elapses.
     */
    public static final class IconLoadGate {
        private final long retryCooldownMs;
        private boolean hasFailed = false;
        private long lastFailureMs = 0L;

        public IconLoadGate() {
            this(DEFAULT_RETRY_COOLDOWN_MS);
        }

        public IconLoadGate(long retryCooldownMs) {
            this.retryCooldownMs = Math.max(0L, retryCooldownMs);
        }

        public long retryCooldownMs() {
            return retryCooldownMs;
        }

        /**
         * Returns true when a cross-process bitmap load should be attempted.
         * Never returns true when both bitmaps are already ready.
         */
        public synchronized boolean shouldAttempt(boolean lightReady, boolean darkReady,
                long nowMs) {
            if (lightReady && darkReady) return false;
            if (!hasFailed) return true;
            long elapsed = nowMs - lastFailureMs;
            return elapsed < 0L || elapsed >= retryCooldownMs;
        }

        /** Records the outcome of a load attempt at {@code nowMs}. */
        public synchronized void recordResult(boolean lightReady, boolean darkReady,
                long nowMs) {
            if (lightReady && darkReady) {
                hasFailed = false;
                lastFailureMs = 0L;
            } else {
                hasFailed = true;
                lastFailureMs = nowMs;
            }
        }

        public synchronized void reset() {
            hasFailed = false;
            lastFailureMs = 0L;
        }
    }
}
