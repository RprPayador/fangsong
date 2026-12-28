package com.ruisui.fangsong.core;

/**
 * Pure positioning math for the anchored settings panel (v118 r20).
 *
 * The vertical Samsung Notes toolbar sits at the left edge and its entry can
 * be near the bottom of the window, so a blind showAsDropDown would place the
 * panel partly or fully off-screen. The panel prefers the right side of the
 * anchor, falls back to the left when needed, and clamps both axes inside the
 * visible window bounds with a margin.
 */
public final class PanelLayout {
    private PanelLayout() {}

    /**
     * Returns {x, y} for a panel of panelWidth x panelHeight anchored to
     * [anchorLeft, anchorTop, anchorRight, anchorBottom] inside the visible
     * area [areaLeft, areaTop, areaRight, areaBottom].
     */
    public static int[] position(int anchorLeft, int anchorTop, int anchorRight, int anchorBottom,
            int panelWidth, int panelHeight, int areaLeft, int areaTop, int areaRight,
            int areaBottom, int gap, int margin) {
        int w = Math.max(0, panelWidth);
        int h = Math.max(0, panelHeight);
        int minX = areaLeft + margin;
        int maxX = areaRight - margin - w;
        int minY = areaTop + margin;
        int maxY = areaBottom - margin - h;

        int x = anchorRight + gap;
        if (x > maxX) {
            int left = anchorLeft - gap - w;
            if (left >= minX) x = left;
        }
        if (maxX < minX) x = minX;
        else x = Math.max(minX, Math.min(maxX, x));

        int y = anchorTop;
        if (maxY < minY) y = minY;
        else y = Math.max(minY, Math.min(maxY, y));

        return new int[]{x, y};
    }

    /** True when the whole panel rectangle lies inside the visible area with margin. */
    public static boolean fullyVisible(int x, int y, int w, int h, int areaLeft, int areaTop,
            int areaRight, int areaBottom, int margin) {
        return x >= areaLeft + margin
                && y >= areaTop + margin
                && x + w <= areaRight - margin
                && y + h <= areaBottom - margin;
    }
}
