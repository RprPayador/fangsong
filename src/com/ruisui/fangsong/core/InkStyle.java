package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Selectable InkPen2 pressure/weight styles for generated glyph strokes.
 * Styles only change the pressure envelope and pen-size factors of strokes
 * this module creates; the user's original Notes pen is never modified.
 * STANDARD reproduces the exact v105 pressure envelope so the default output
 * is unchanged; BOLD and PRESSURE reuse the historical v49 variants.
 */
public final class InkStyle {
    public static final String KEY_STANDARD = "standard";
    public static final String KEY_BOLD = "bold";
    public static final String KEY_PRESSURE = "pressure";

    private static final int MODE_ABSOLUTE = 0;
    private static final int MODE_DIRECTIONAL = 1;

    /** Current v105 output (unchanged default). */
    public static final InkStyle STANDARD = new InkStyle(KEY_STANDARD, "标准",
            "与当前版本相同的均匀圆润笔迹，起收笔轻微收锋。",
            MODE_ABSOLUTE, 0.80f, 0.18f, 0.96f, 0.98f, 0.28f,
            0f, 0f, 0.70f, 1f, 1f, 1f, 1f);
    /** Historical v49 "bold": thicker body, 横细竖粗. */
    public static final InkStyle BOLD = new InkStyle(KEY_BOLD, "加粗清晰",
            "旧版加粗风格：主体更厚、横细竖粗，起收笔保留。",
            MODE_DIRECTIONAL, 0.80f, 0.20f, 1f, 1f, 0.22f,
            0.92f, 0.20f, 0.78f, 1.80f, 2.05f, 1.90f, 1.95f);
    /** Historical v49 "pressure": lighter entry/exit, stronger contrast. */
    public static final InkStyle PRESSURE = new InkStyle(KEY_PRESSURE, "自然压力",
            "旧版压力风格：起收笔更轻、粗细对比更明显。",
            MODE_DIRECTIONAL, 0.72f, 0.28f, 1f, 1f, 0.26f,
            0.84f, 0.30f, 0.70f, 1.75f, 2.35f, 2.00f, 2.20f);

    private static final InkStyle[] ALL = {STANDARD, BOLD, PRESSURE};

    public final String key;
    public final String label;
    public final String description;
    private final int mode;
    private final float entryStart;
    private final float entrySpan;
    private final float body;
    private final float exitBase;
    private final float exitTaper;
    private final float directionBase;
    private final float directionVertical;
    private final float minPressure;
    public final float horizontalFactor;
    public final float verticalFactor;
    public final float diagonalFactor;
    public final float dotFactor;

    private InkStyle(String key, String label, String description, int mode,
            float entryStart, float entrySpan, float body, float exitBase, float exitTaper,
            float directionBase, float directionVertical, float minPressure,
            float horizontalFactor, float verticalFactor, float diagonalFactor, float dotFactor) {
        this.key = key;
        this.label = label;
        this.description = description;
        this.mode = mode;
        this.entryStart = entryStart;
        this.entrySpan = entrySpan;
        this.body = body;
        this.exitBase = exitBase;
        this.exitTaper = exitTaper;
        this.directionBase = directionBase;
        this.directionVertical = directionVertical;
        this.minPressure = minPressure;
        this.horizontalFactor = horizontalFactor;
        this.verticalFactor = verticalFactor;
        this.diagonalFactor = diagonalFactor;
        this.dotFactor = dotFactor;
    }

    public static InkStyle byKey(String key) {
        if (key != null) {
            for (InkStyle s : ALL) if (s.key.equals(key)) return s;
        }
        return STANDARD;
    }

    public static boolean isKnownKey(String key) {
        if (key == null) return false;
        for (InkStyle s : ALL) if (s.key.equals(key)) return true;
        return false;
    }

    public static List<InkStyle> all() {
        ArrayList<InkStyle> out = new ArrayList<InkStyle>(ALL.length);
        for (InkStyle s : ALL) out.add(s);
        return out;
    }

    /** Pressure at normalized position t (0..1); vertical is 0..1 for direction-aware styles. */
    public float pressureAt(float t, float vertical) {
        float clamped = Geom.finite(t) ? Math.max(0f, Math.min(1f, t)) : 0.5f;
        if (mode == MODE_ABSOLUTE) {
            if (clamped < 0.06f) return entryStart + entrySpan * (clamped / 0.06f);
            if (clamped > 0.90f) {
                return exitBase * (1f - exitTaper * ((clamped - 0.90f) / 0.10f));
            }
            return body;
        }
        float v = Geom.finite(vertical) ? Math.max(0f, Math.min(1f, vertical)) : 0.5f;
        float directional = directionBase + directionVertical * v;
        float entry = clamped < 0.06f ? entryStart + (1f - entryStart) * (clamped / 0.06f) : 1f;
        float exit = clamped > 0.90f
                ? Math.max(0.70f, 1f - exitTaper * ((clamped - 0.90f) / 0.10f)) : 1f;
        float p = directional * entry * exit;
        return Math.max(minPressure, Math.min(1.25f, p));
    }

    /** Direction-aware width factor: vertical thicker, horizontal thinner. */
    public float widthFactor(float dx, float dy) {
        float adx = Math.abs(dx);
        float ady = Math.abs(dy);
        if (!Geom.finite(adx) || !Geom.finite(ady)) return diagonalFactor;
        if (adx + ady < 35f) return dotFactor;
        if (ady > adx * 1.6f) return verticalFactor;
        if (adx > ady * 1.8f) return horizontalFactor;
        return diagonalFactor;
    }

    public float penSize(float basePen, float dx, float dy) {
        float size = basePen * widthFactor(dx, dy);
        if (!Geom.finite(size) || size <= 0f) return Math.max(0.5f, basePen);
        return Math.max(0.5f, Math.min(40f, size));
    }
}
