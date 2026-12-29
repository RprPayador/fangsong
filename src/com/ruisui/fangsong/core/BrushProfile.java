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

    private static final BrushProfile PROFILE_FOUNTAIN =
            new BrushProfile(KEY_FOUNTAIN, 0.98f, 1.00f, 0.020f, -0.25f, 0.92f);
    private static final BrushProfile PROFILE_CHINESE_BRUSH =
            new BrushProfile(KEY_CHINESE_BRUSH, 1.02f, 1.03f, 0.010f, 0.00f, 1.08f);
    private static final BrushProfile PROFILE_CALLIGRAPHY =
            new BrushProfile(KEY_CALLIGRAPHY, 0.98f, 1.00f, 0.055f, -0.55f, 1.00f);
    private static final BrushProfile PROFILE_BRUSH_PEN =
            new BrushProfile(KEY_BRUSH_PEN, 1.02f, 1.02f, 0.030f, -0.20f, 1.04f);
    private static final BrushProfile PROFILE_PENCIL =
            new BrushProfile(KEY_PENCIL, 1.00f, 0.99f, 0.012f, 0.00f, 0.86f);
    private static final BrushProfile PROFILE_DEFAULT =
            new BrushProfile(KEY_FOUNTAIN, 1.00f, 1.00f, 0.00f, 0.00f, 1.00f);

    public static BrushProfile forPenName(String penName) {
        String shortName = penName == null ? "" : penName;
        int dot = shortName.lastIndexOf('.');
        if (dot >= 0 && dot + 1 < shortName.length()) shortName = shortName.substring(dot + 1);
        if ("FountainPen".equals(shortName) || "MontblancFountainPen".equals(shortName)) {
            return PROFILE_FOUNTAIN;
        }
        if ("ChineseBrush".equals(shortName)) {
            return PROFILE_CHINESE_BRUSH;
        }
        if ("Calligraphy".equals(shortName) || "MontblancCalligraphyPen".equals(shortName)
                || "ObliquePen".equals(shortName)) {
            return PROFILE_CALLIGRAPHY;
        }
        if ("BrushPen".equals(shortName)) {
            return PROFILE_BRUSH_PEN;
        }
        if ("Pencil".equals(shortName) || "Pencil2".equals(shortName)
                || "Pencil3".equals(shortName) || "ColoredPencil".equals(shortName)) {
            return PROFILE_PENCIL;
        }
        return PROFILE_DEFAULT;
    }

    public List<Geom.Point> transform(List<Geom.Point> source, Geom.Box cell) {
        if (source == null || source.isEmpty() || cell == null) {
            return new ArrayList<Geom.Point>();
        }
        // 单位变换短路：所有点合法时直接复用输入点列，避免三角函数与逐点对象分配。
        if (xScale == 1f && yScale == 1f && shear == 0f && rotation == 0f) {
            boolean allValid = true;
            for (int i = 0; i < source.size(); i++) {
                if (!Geom.validPoint(source.get(i))) {
                    allValid = false;
                    break;
                }
            }
            if (allValid) return source;
            ArrayList<Geom.Point> filtered = new ArrayList<Geom.Point>(source.size());
            for (int i = 0; i < source.size(); i++) {
                Geom.Point point = source.get(i);
                if (Geom.validPoint(point)) filtered.add(point);
            }
            return filtered;
        }
        ArrayList<Geom.Point> out = new ArrayList<Geom.Point>(source.size());
        float cx = cell.centerX();
        float cy = cell.centerY();
        double radians = Math.toRadians(rotation);
        float cos = (float) Math.cos(radians);
        float sin = (float) Math.sin(radians);
        for (int i = 0; i < source.size(); i++) {
            Geom.Point point = source.get(i);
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
