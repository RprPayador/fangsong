package com.ruisui.fangsong.core;

/**
 * Pure positioning math for the anchored settings panel (v118 r20+).
 *
 * Supports both vertical toolbars (docked left/right: prefer right of anchor,
 * fall back to left) and horizontal toolbars (docked top/bottom: prefer below
 * anchor, flip above when space below is insufficient, and center horizontally
 * around the anchor). Both axes are always clamped inside the visible window
 * bounds with a margin.
 */
public final class PanelLayout {
    private PanelLayout() {}

    /**
     * Returns {x, y} for a panel of panelWidth x panelHeight anchored to
     * [anchorLeft, anchorTop, anchorRight, anchorBottom] inside the visible
     * area [areaLeft, areaTop, areaRight, areaBottom] for a vertical toolbar.
     */
    public static int[] position(int anchorLeft, int anchorTop, int anchorRight, int anchorBottom,
            int panelWidth, int panelHeight, int areaLeft, int areaTop, int areaRight,
            int areaBottom, int gap, int margin) {
        return position(anchorLeft, anchorTop, anchorRight, anchorBottom,
                panelWidth, panelHeight, areaLeft, areaTop, areaRight,
                areaBottom, gap, margin, false);
    }

    /**
     * Orientation-aware positioning:
     * - Vertical toolbar (horizontalToolbar=false): prefers right of anchor
     *   (anchorRight + gap), falls back to left (anchorLeft - gap - w), aligns
     *   top with anchorTop, and clamps both axes inside the visible area.
     * - Horizontal toolbar (horizontalToolbar=true): prefers below anchor
     *   (anchorBottom + gap), flips above (anchorTop - gap - h) when space
     *   below is insufficient, centers horizontally around the anchor, and
     *   clamps both axes inside the visible area.
     */
    public static int[] position(int anchorLeft, int anchorTop, int anchorRight, int anchorBottom,
            int panelWidth, int panelHeight, int areaLeft, int areaTop, int areaRight,
            int areaBottom, int gap, int margin, boolean horizontalToolbar) {
        int w = Math.max(0, panelWidth);
        int h = Math.max(0, panelHeight);
        int minX = areaLeft + margin;
        int maxX = areaRight - margin - w;
        int minY = areaTop + margin;
        int maxY = areaBottom - margin - h;

        int x;
        int y;
        if (horizontalToolbar) {
            int anchorCenterX = anchorLeft + (anchorRight - anchorLeft) / 2;
            x = anchorCenterX - w / 2;
            if (maxX < minX) x = minX;
            else x = Math.max(minX, Math.min(maxX, x));

            y = anchorBottom + gap;
            if (y > maxY) {
                int above = anchorTop - gap - h;
                if (above >= minY || (anchorTop - areaTop) > (areaBottom - anchorBottom)) {
                    y = above;
                }
            }
            if (maxY < minY) y = minY;
            else y = Math.max(minY, Math.min(maxY, y));
        } else {
            x = anchorRight + gap;
            if (x > maxX) {
                int left = anchorLeft - gap - w;
                if (left >= minX) x = left;
            }
            if (maxX < minX) x = minX;
            else x = Math.max(minX, Math.min(maxX, x));

            y = anchorTop;
            if (maxY < minY) y = minY;
            else y = Math.max(minY, Math.min(maxY, y));
        }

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
