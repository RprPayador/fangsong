package com.ruisui.fangsong.core;

/**
 * Density-independent size contract for the Samsung Notes toolbar entry.
 *
 * At the baseline density (2.0f), the fallback dimensions 34x32dp match the
 * original 68x64px measurement. At runtime, positive dimensions from the
 * inflated native layout or adjacent native toolbar button take precedence
 * over the dp fallback so the entry stays aligned across DPI, orientation,
 * multi-window, and DeX configurations.
 */
public final class ToolbarLayoutSpec {
    public static final float DEFAULT_DENSITY = 2.0f;
    public static final float TOOLBAR_WIDTH_DP = 34f;
    public static final float ENTRY_HEIGHT_DP = 32f;
    public static final float MAIN_HEIGHT_DP = 32f;
    public static final float DETAIL_HEIGHT_DP = 0f;
    public static final float DETAIL_MIN_HEIGHT_DP = 0f;
    public static final float TOTAL_MIN_HEIGHT_DP = 32f;
    public static final float TOTAL_MAX_HEIGHT_DP = 34f;
    public static final float MAIN_TEXT_SP = 9f;
    public static final float DETAIL_TEXT_SP = 11f;
    public static final float DETAIL_MIN_TEXT_SP = 11f;
    public static final float PANEL_ROW_MIN_DP = 48f;
    public static final float PANEL_TITLE_SP = 15f;
    public static final float PANEL_ROW_SP = 14f;

    private ToolbarLayoutSpec() {}

    /** True when every toolbar size/readability constraint holds. */
    public static boolean valid() {
        return DEFAULT_DENSITY > 0f
                && TOOLBAR_WIDTH_DP > 0f
                && MAIN_HEIGHT_DP > 0f
                && DETAIL_HEIGHT_DP >= DETAIL_MIN_HEIGHT_DP
                && DETAIL_HEIGHT_DP <= 0f
                && MAIN_HEIGHT_DP + DETAIL_HEIGHT_DP == ENTRY_HEIGHT_DP
                && ENTRY_HEIGHT_DP >= TOTAL_MIN_HEIGHT_DP
                && ENTRY_HEIGHT_DP <= TOTAL_MAX_HEIGHT_DP
                && DETAIL_TEXT_SP >= DETAIL_MIN_TEXT_SP
                && PANEL_ROW_MIN_DP >= 48f;
    }

    /** Sanitizes screen density, falling back to DEFAULT_DENSITY if invalid. */
    public static float safeDensity(float density) {
        if (Float.isNaN(density) || Float.isInfinite(density) || density <= 0f) {
            return DEFAULT_DENSITY;
        }
        return density;
    }

    /** Converts dp to physical pixels using a sanitized density. */
    public static int dpToPx(float dp, float density) {
        if (Float.isNaN(dp) || Float.isInfinite(dp) || dp <= 0f) {
            return 0;
        }
        return Math.max(1, Math.round(dp * safeDensity(density)));
    }

    /**
     * Resolves toolbar entry pixel dimensions in priority order per axis:
     * 1) positive inflated native LayoutParams size,
     * 2) positive sibling native button size,
     * 3) density-scaled dp fallback (34x32dp).
     */
    public static int[] resolveEntrySizePx(
            int nativeWidthPx, int nativeHeightPx,
            int siblingWidthPx, int siblingHeightPx,
            float density) {
        int width = nativeWidthPx > 0 ? nativeWidthPx
                : (siblingWidthPx > 0 ? siblingWidthPx
                        : dpToPx(TOOLBAR_WIDTH_DP, density));
        int height = nativeHeightPx > 0 ? nativeHeightPx
                : (siblingHeightPx > 0 ? siblingHeightPx
                        : dpToPx(ENTRY_HEIGHT_DP, density));
        return new int[]{width, height};
    }

    /**
     * Returns true when the resolved target pixel size is valid (> 0 on both
     * axes) and differs from the existing LayoutParams width or height.
     */
    public static boolean needsSizeUpdate(
            int currentWidthPx, int currentHeightPx,
            int targetWidthPx, int targetHeightPx) {
        if (targetWidthPx <= 0 || targetHeightPx <= 0) {
            return false;
        }
        return currentWidthPx != targetWidthPx || currentHeightPx != targetHeightPx;
    }

    public static int[] entrySize(float density) {
        return new int[]{
                dpToPx(TOOLBAR_WIDTH_DP, density),
                dpToPx(ENTRY_HEIGHT_DP, density)
        };
    }

    public static int[] mainSize(float density) {
        return new int[]{
                dpToPx(TOOLBAR_WIDTH_DP, density),
                dpToPx(MAIN_HEIGHT_DP, density)
        };
    }

    public static int[] detailSize(float density) {
        return new int[]{
                dpToPx(TOOLBAR_WIDTH_DP, density),
                dpToPx(DETAIL_HEIGHT_DP, density)
        };
    }
}
