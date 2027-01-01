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

    /** Immutable geometry result for anchored panel placement and change detection. */
    public static final class Placement {
        public final int x;
        public final int y;
        public final int width;
        public final int height;
        public final boolean changed;

        public Placement(int x, int y, int width, int height, boolean changed) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.changed = changed;
        }
    }

    /**
     * Clamps measured panel dimensions into the available visible area inset by
     * margin on each side, guaranteeing positive width and height (>= 1px).
     */
    public static int[] clampSize(int measuredWidth, int measuredHeight,
            int areaLeft, int areaTop, int areaRight, int areaBottom, int margin) {
        int safeMargin = Math.max(0, margin);
        int maxW = Math.max(1, (areaRight - areaLeft) - 2 * safeMargin);
        int maxH = Math.max(1, (areaBottom - areaTop) - 2 * safeMargin);
        int w = Math.max(1, Math.min(measuredWidth, maxW));
        int h = Math.max(1, Math.min(measuredHeight, maxH));
        return new int[]{w, h};
    }

    /**
     * Returns true when previous popup dimensions are uninitialized (<= 0) or
     * any coordinate/dimension changed compared to the new geometry.
     */
    public static boolean hasGeometryChanged(
            int prevX, int prevY, int prevWidth, int prevHeight,
            int nextX, int nextY, int nextWidth, int nextHeight) {
        return prevWidth <= 0
                || prevHeight <= 0
                || prevX != nextX
                || prevY != nextY
                || prevWidth != nextWidth
                || prevHeight != nextHeight;
    }

    /**
     * Resolves clamped panel dimensions, orientation-aware screen coordinates,
     * and whether the resulting geometry differs from the previous placement.
     */
    public static Placement resolvePlacement(
            int anchorLeft, int anchorTop, int anchorRight, int anchorBottom,
            int measuredWidth, int measuredHeight,
            int areaLeft, int areaTop, int areaRight, int areaBottom,
            int gap, int margin, boolean horizontalToolbar,
            int prevX, int prevY, int prevWidth, int prevHeight) {
        int[] size = clampSize(measuredWidth, measuredHeight,
                areaLeft, areaTop, areaRight, areaBottom, margin);
        int[] pos = position(anchorLeft, anchorTop, anchorRight, anchorBottom,
                size[0], size[1], areaLeft, areaTop, areaRight, areaBottom,
                gap, margin, horizontalToolbar);
        boolean changed = hasGeometryChanged(
                prevX, prevY, prevWidth, prevHeight,
                pos[0], pos[1], size[0], size[1]);
        return new Placement(pos[0], pos[1], size[0], size[1], changed);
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
