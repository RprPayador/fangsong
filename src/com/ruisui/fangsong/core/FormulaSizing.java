package com.ruisui.fangsong.core;

/**
 * Font-size policy for the optional HME formula renderer.
 *
 * The renderer lays out LaTeX at a fixed font size, so the resulting bitmap
 * grows with the expression length. Deriving the font size from the ink box
 * WIDTH makes long formulas explode quadratically (a 12430px-wide ink box gave
 * font 1188 and an 8078x2023 layout). Line height is stable for one written
 * line, so the font is derived from height only and clamped.
 */
public final class FormulaSizing {
    public static final float MIN_FONT = 36f;
    public static final float MAX_FONT = 160f;
    public static final float HEIGHT_RATIO = 0.65f;

    private FormulaSizing() {}

    /** Height-driven, clamped font size; width is deliberately ignored. */
    public static float fontSize(float boxWidth, float boxHeight) {
        float h = Geom.finite(boxHeight) ? boxHeight : MIN_FONT;
        float size = h * HEIGHT_RATIO;
        if (!Geom.finite(size) || size < MIN_FONT) size = MIN_FONT;
        return Math.min(MAX_FONT, size);
    }

    /**
     * Guard for tests and runtime sanity: a formula rendered at this font size
     * must not exceed the bitmap edge limit, and the font must stay bounded
     * regardless of how wide the ink box is.
     */
    public static boolean isSaneFor(float boxWidth, float boxHeight, int layoutWidth, int layoutHeight) {
        float font = fontSize(boxWidth, boxHeight);
        if (font < MIN_FONT || font > MAX_FONT) return false;
        if (layoutWidth <= 0 || layoutHeight <= 0) return false;
        if (layoutWidth > FormulaGate.MAX_BITMAP_EDGE) return false;
        if (layoutHeight > FormulaGate.MAX_BITMAP_EDGE) return false;
        return true;
    }
}
