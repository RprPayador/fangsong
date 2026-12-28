package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Deterministic geometry and pressure profile for each Samsung Notes pen family. */
public final class BrushProfile {
    public static final String KEY_FOUNTAIN = "fountain";
    public static final String KEY_CHINESE_BRUSH = "chinese-brush";
    public static final String KEY_CALLIGRAPHY = "calligraphy";
    public static final String KEY_BRUSH_PEN = "brush-pen";
    public static final String KEY_PENCIL = "pencil";

    public final String key;
    public final float xScale;
    public final float yScale;
    public final float shear;
    public final float rotation;
    public final float pressureScale;

    private BrushProfile(String key, float xScale, float yScale, float shear,
            float rotation, float pressureScale) {
        this.key = key;
        this.xScale = xScale;
        this.yScale = yScale;
        this.shear = shear;
        this.rotation = rotation;
        this.pressureScale = pressureScale;
    }

    public static String dominantPenName(List<String> names) {
        if (names == null || names.isEmpty()) return null;
        HashMap<String, Integer> counts = new HashMap<String, Integer>();
        String dominant = null;
        int dominantCount = 0;
        for (String name : names) {
            if (name == null || name.length() == 0) continue;
            Integer prev = counts.get(name);
            int count = prev == null ? 1 : prev + 1;
            counts.put(name, count);
            if (count >= dominantCount) {
                dominant = name;
                dominantCount = count;
            }
        }
        return dominant;
    }

    public static BrushProfile forPenName(String penName) {
        String shortName = penName == null ? "" : penName;
        int dot = shortName.lastIndexOf('.');
        if (dot >= 0 && dot + 1 < shortName.length()) shortName = shortName.substring(dot + 1);
        if ("FountainPen".equals(shortName) || "MontblancFountainPen".equals(shortName)) {
            return new BrushProfile(KEY_FOUNTAIN, 0.98f, 1.00f, 0.020f, -0.25f, 0.92f);
        }
        if ("ChineseBrush".equals(shortName)) {
            return new BrushProfile(KEY_CHINESE_BRUSH, 1.02f, 1.03f, 0.010f, 0.00f, 1.08f);
        }
        if ("Calligraphy".equals(shortName) || "MontblancCalligraphyPen".equals(shortName)
                || "ObliquePen".equals(shortName)) {
            return new BrushProfile(KEY_CALLIGRAPHY, 0.98f, 1.00f, 0.055f, -0.55f, 1.00f);
        }
        if ("BrushPen".equals(shortName)) {
            return new BrushProfile(KEY_BRUSH_PEN, 1.02f, 1.02f, 0.030f, -0.20f, 1.04f);
        }
        if ("Pencil".equals(shortName) || "Pencil2".equals(shortName)
                || "Pencil3".equals(shortName) || "ColoredPencil".equals(shortName)) {
            return new BrushProfile(KEY_PENCIL, 1.00f, 0.99f, 0.012f, 0.00f, 0.86f);
        }
        return new BrushProfile(KEY_FOUNTAIN, 1.00f, 1.00f, 0.00f, 0.00f, 1.00f);
    }

    public List<Geom.Point> transform(List<Geom.Point> source, Geom.Box cell) {
        ArrayList<Geom.Point> out = new ArrayList<Geom.Point>();
        if (source == null || source.isEmpty() || cell == null) return out;
        float cx = cell.centerX();
        float cy = cell.centerY();
        double radians = Math.toRadians(rotation);
        float cos = (float) Math.cos(radians);
        float sin = (float) Math.sin(radians);
        for (Geom.Point point : source) {
            if (!Geom.validPoint(point)) continue;
            float dx = point.x - cx;
            float dy = point.y - cy;
            float x = dx * xScale + shear * dy;
            float y = dy * yScale;
            float rx = x * cos - y * sin;
            float ry = x * sin + y * cos;
            out.add(new Geom.Point(cx + rx, cy + ry));
        }
        return out;
    }
}
