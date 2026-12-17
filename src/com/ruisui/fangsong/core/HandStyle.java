package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * The three accepted "手写转字体" visual candidates, expressed as geometry and
 * pressure behaviour that the SAME Notes stroke generator applies.
 *
 * A 工整·均衡 / B 自然·微斜 / C 紧凑·连势 only differ in cell placement,
 * per-character rotation/offset, scale and smoothing; stroke topology is
 * identical so no candidate can invent or split a logical stroke. The
 * per-character entries follow HandWrittenGlyphs.styleIndex(), which is
 * derived from the character itself rather than from a mutable session
 * counter.
 */
public final class HandStyle {
    public static final String KEY_REGULAR = "regular";
    public static final String KEY_NATURAL = "natural";
    public static final String KEY_FLOWING = "flowing";

    public final String key;
    public final String label;
    public final String description;
    public final float xScale;
    public final float yScale;
    /** Horizontal shear: positive leans the top of the glyph to the right. */
    public final float skew;
    public final boolean smoothCurve;
    /** Per-character extra rotation in degrees, applied around the cell centre. */
    private final float[] rotations;
    private final float[] dx;
    private final float[] dy;

    public static final HandStyle REGULAR = new HandStyle(KEY_REGULAR, "A 工整·均衡",
            "笔画端正、重心均衡，最接近印刷仿宋的整洁手写。",
            1.00f, 1.00f, 0f, false,
            new float[]{0, 0, 0, 0, 0}, new float[]{0, 0, 0, 0, 0},
            new float[]{0, 0, 0, 0, 0});
    public static final HandStyle NATURAL = new HandStyle(KEY_NATURAL, "B 自然·微斜",
            "略带右倾与大小变化，像真实手写的自然节奏。",
            0.97f, 0.98f, 0.045f, true,
            new float[]{-1.2f, 0.8f, -0.6f, 1.0f, -0.8f},
            new float[]{-8, 5, -4, 8, -2}, new float[]{8, -5, 4, 8, -6});
    public static final HandStyle FLOWING = new HandStyle(KEY_FLOWING, "C 紧凑·连势",
            "字形更紧凑、行气连贯，转折更圆润。",
            0.90f, 0.96f, 0.085f, true,
            new float[]{-2.0f, 1.5f, -1.0f, 2.0f, -1.5f},
            new float[]{-14, 4, -6, 10, -3}, new float[]{12, -3, 8, 4, -8});

    private static final HandStyle[] ALL = {REGULAR, NATURAL, FLOWING};

    private HandStyle(String key, String label, String description,
            float xScale, float yScale, float skew, boolean smoothCurve,
            float[] rotations, float[] dx, float[] dy) {
        this.key = key;
        this.label = label;
        this.description = description;
        this.xScale = xScale;
        this.yScale = yScale;
        this.skew = skew;
        this.smoothCurve = smoothCurve;
        this.rotations = rotations;
        this.dx = dx;
        this.dy = dy;
    }

    public static HandStyle byKey(String key) {
        if (key != null) for (HandStyle s : ALL) if (s.key.equals(key)) return s;
        return REGULAR;
    }

    public static boolean isKnownKey(String key) {
        if (key == null) return false;
        for (HandStyle s : ALL) if (s.key.equals(key)) return true;
        return false;
    }

    public static List<HandStyle> all() {
        ArrayList<HandStyle> out = new ArrayList<HandStyle>(ALL.length);
        for (HandStyle s : ALL) out.add(s);
        return out;
    }

    public float rotation(int charIndex) {
        return rotations[Math.max(0, Math.min(rotations.length - 1, charIndex))];
    }

    public float dx(int charIndex) {
        return dx[Math.max(0, Math.min(dx.length - 1, charIndex))];
    }

    public float dy(int charIndex) {
        return dy[Math.max(0, Math.min(dy.length - 1, charIndex))];
    }

    /** Maps one hand-authored glyph point (0..1000, 0..900, y down) into a cell. */
    public Geom.Point place(float gx, float gy, Geom.Box cell, int charIndex) {
        // The reference maps its 1000x900 centre lines with ONE scale into a
        // 260x234 cell (260/1000 == 234/900 == 0.26). Use the same uniform
        // scale so a square Notes cell leaves the intended 10% vertical
        // margin instead of stretching the glyph 1000/900 taller.
        float scale = Math.min(cell.width() / 1000f, cell.height() / 900f);
        if (!Geom.finite(scale) || scale <= 0f) {
            scale = Math.max(12f, Math.min(cell.width(), cell.height())) / 1000f;
        }
        float cx = cell.centerX();
        float cy = cell.centerY();
        float x = (gx - 500f) * xScale + 500f;
        float y = (gy - 450f) * yScale + 450f;
        x += skew * (450f - y);
        float angle = (float) Math.toRadians(rotation(charIndex));
        float cs = (float) Math.cos(angle);
        float sn = (float) Math.sin(angle);
        float rx = 500f + (x - 500f) * cs - (y - 450f) * sn;
        float ry = 450f + (x - 500f) * sn + (y - 450f) * cs;
        rx += dx(charIndex);
        ry += dy(charIndex);
        float px = cx + (rx - 500f) * scale;
        float py = cy + (ry - 450f) * scale;
        return new Geom.Point(px, py);
    }

    /** One logical stroke placed into the cell, still a single continuous path. */
    public List<Geom.Point> placeStroke(List<Geom.Point> glyph, Geom.Box cell, int charIndex) {
        ArrayList<Geom.Point> out = new ArrayList<Geom.Point>(glyph.size());
        for (Geom.Point p : glyph) out.add(place(p.x, p.y, cell, charIndex));
        return out;
    }
}
