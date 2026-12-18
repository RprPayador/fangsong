package com.ruisui.fangsong.core;

/**
 * Pure geometry for placing a rendered HME formula bitmap back on the page.
 *
 * The old bridge stretched the bitmap into the original handwriting box, but
 * SpenHmeRenderer output is on average ~46% wider than the ink box (1.05-1.88x
 * observed), so stretching squashed formulas horizontally by 5-47%. Instead we
 * keep the bitmap's own aspect ratio, derive the target height from the
 * original ink height, and shrink uniformly only when a width/height bound is
 * exceeded. The target is vertically centered on the original box and keeps
 * the original left start.
 */
public final class FormulaPlacement {
    public static final float MAX_WIDTH = FormulaGate.MAX_BITMAP_EDGE;
    public static final float MAX_HEIGHT = FormulaGate.MAX_BITMAP_EDGE;
    /** Width budget relative to line height; wide enough for real formulas. */
    public static final float MAX_WIDTH_HEIGHT_FACTOR = 6f;

    private FormulaPlacement() {}

    /**
     * Returns the target box for a rendered bitmap, or null when the inputs are
     * invalid. The result always preserves the bitmap aspect ratio and never
     * exceeds maxWidth/maxHeight (capped by the layout edge limit).
     */
    public static Geom.Box fit(int bitmapWidth, int bitmapHeight, Geom.Box inkBox,
            float maxWidth, float maxHeight) {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || inkBox == null || !Geom.validBox(inkBox)) {
            return null;
        }
        float inkH = inkBox.height();
        float inkW = inkBox.width();
        if (!(inkH > 0f)) {
            if (!(inkW > 0f)) return null;
            inkH = inkW * (float) bitmapHeight / (float) bitmapWidth;
        }
        if (!Geom.finite(inkH) || inkH <= 0f) return null;
        float limitW = Geom.finite(maxWidth) && maxWidth > 0f
                ? Math.min(maxWidth, MAX_WIDTH) : MAX_WIDTH;
        float limitH = Geom.finite(maxHeight) && maxHeight > 0f
                ? Math.min(maxHeight, MAX_HEIGHT) : MAX_HEIGHT;
        float aspect = (float) bitmapWidth / (float) bitmapHeight;
        if (!Geom.finite(aspect) || aspect <= 0f) return null;
        float targetH = inkH;
        float targetW = targetH * aspect;
        if (!Geom.finite(targetW) || !Geom.finite(targetH)) return null;
        float scale = 1f;
        if (targetW > limitW) scale = Math.min(scale, limitW / targetW);
        if (targetH > limitH) scale = Math.min(scale, limitH / targetH);
        if (!Geom.finite(scale) || scale <= 0f) return null;
        targetW *= scale;
        targetH *= scale;
        if (!Geom.finite(targetW) || !Geom.finite(targetH)
                || targetW <= 0f || targetH <= 0f) return null;
        float centerY = inkBox.centerY();
        float top = centerY - targetH * 0.5f;
        Geom.Box out = new Geom.Box(inkBox.left, top, inkBox.left + targetW, top + targetH);
        return Geom.validBox(out) ? out : null;
    }

    /**
     * Width bound used by the Notes bridge: at least the original ink width and
     * six line heights, capped at the bitmap edge limit, so a wide rendered
     * formula is not squeezed to the old ink width yet cannot spill unboundedly.
     */
    public static float maxWidthFor(Geom.Box inkBox) {
        if (inkBox == null || !Geom.validBox(inkBox)) return MAX_WIDTH;
        float byHeight = Math.max(1f, inkBox.height()) * MAX_WIDTH_HEIGHT_FACTOR;
        float limit = Math.max(inkBox.width(), byHeight);
        if (!Geom.finite(limit) || limit <= 0f) return MAX_WIDTH;
        return Math.min(MAX_WIDTH, limit);
    }
}
