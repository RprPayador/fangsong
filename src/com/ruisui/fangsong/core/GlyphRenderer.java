package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/** Converts font-derived centre lines into fixed InkPen2 stroke specs. */
public final class GlyphRenderer {
    public static final String FIXED_PEN_NAME =
            "com.samsung.android.sdk.pen.pen.preload.InkPen2";
    private static final int MAX_OUTPUT_POINTS = 65536;

    private GlyphRenderer() {}

    public static float glyphPenSize(Geom.Box cell) {
        if (cell == null) return 1.1f;
        float size = Math.max(cell.width(), cell.height());
        return Math.max(1.1f, Math.min(7.5f, size * 0.058f));
    }

    public static List<StrokeSpec> render(List<List<Geom.Point>> glyphStrokes, Geom.Box cell, int color) {
        return render(glyphStrokes, cell, color, InkStyle.STANDARD);
    }

    public static List<StrokeSpec> render(List<List<Geom.Point>> glyphStrokes, Geom.Box cell,
            int color, InkStyle style) {
        if (style == null) style = InkStyle.STANDARD;
        ArrayList<StrokeSpec> out = new ArrayList<StrokeSpec>();
        if (glyphStrokes == null || glyphStrokes.isEmpty() || cell == null
                || !Geom.validBox(cell) || (cell.width() <= 0f && cell.height() <= 0f)) {
            return out;
        }
        float pen = glyphPenSize(cell);
        for (List<Geom.Point> stroke : glyphStrokes) {
            if (stroke == null || stroke.size() < 2) continue;
            StrokeSpec spec;
            try {
                spec = buildStroke(stroke, cell, color, pen, style);
            } catch (Throwable t) {
                return new ArrayList<StrokeSpec>();
            }
            if (spec == null) return new ArrayList<StrokeSpec>();
            out.add(spec);
        }
        return out;
    }

    /** Returns null for malformed glyph points or coordinates outside safety bounds. */
    public static StrokeSpec buildStroke(List<Geom.Point> glyph, Geom.Box cell, int color, float penSize) {
        return buildStroke(glyph, cell, color, penSize, InkStyle.STANDARD);
    }

    public static StrokeSpec buildStroke(List<Geom.Point> glyph, Geom.Box cell, int color,
            float penSize, InkStyle style) {
        if (style == null) style = InkStyle.STANDARD;
        if (glyph == null || glyph.size() < 2 || cell == null || !Geom.validBox(cell)) return null;
        float size = Math.max(cell.width(), cell.height());
        if (size <= 0f) return null;
        float scale = Math.max(size, 12f) / 1000f;
        float drawSize = Math.max(size, 12f);
        float ox = cell.left + (cell.width() - drawSize) / 2f;
        float oy = cell.top + (cell.height() - drawSize) / 2f;

        ArrayList<float[]> raw = new ArrayList<float[]>(glyph.size());
        for (Geom.Point p : glyph) {
            if (!Geom.validPoint(p)) return null;
            float x = ox + p.x * scale;
            float y = oy + (1000f - p.y) * scale;
            if (!Geom.finite(x) || !Geom.finite(y)
                    || Math.abs(x) > Geom.MAX_COORD || Math.abs(y) > Geom.MAX_COORD) {
                return null;
            }
            raw.add(new float[]{x, y});
        }
        if (raw.size() < 2) return null;

        if (raw.size() >= 5) {
            ArrayList<float[]> smoothed = new ArrayList<float[]>(raw.size());
            for (int k = 0; k < raw.size(); k++) {
                int lo = Math.max(1, k - 2);
                int hi = Math.min(raw.size() - 2, k + 2);
                if (k == 0 || k == raw.size() - 1 || hi < lo) {
                    smoothed.add(raw.get(k));
                    continue;
                }
                float sx = 0f, sy = 0f;
                int cnt = 0;
                for (int j = lo; j <= hi; j++) {
                    sx += raw.get(j)[0];
                    sy += raw.get(j)[1];
                    cnt++;
                }
                smoothed.add(new float[]{sx / cnt, sy / cnt});
            }
            raw = smoothed;
        }

        ArrayList<float[]> pts = new ArrayList<float[]>();
        float step = Math.max(0.9f, drawSize / 260f);
        for (int k = 0; k + 1 < raw.size(); k++) {
            float[] a = raw.get(k);
            float[] c = raw.get(k + 1);
            float dx = c[0] - a[0];
            float dy = c[1] - a[1];
            int sub = Math.max(1, (int) Math.ceil((float) Math.hypot(dx, dy) / step));
            if (sub > MAX_OUTPUT_POINTS || pts.size() + sub > MAX_OUTPUT_POINTS) return null;
            for (int t = 0; t < sub; t++) {
                float u = t / (float) sub;
                pts.add(new float[]{a[0] + dx * u, a[1] + dy * u});
            }
        }
        float[] last = raw.get(raw.size() - 1);
        pts.add(new float[]{last[0], last[1]});
        int n = pts.size();
        if (n < 2 || n > MAX_OUTPUT_POINTS) return null;

        float[] xs = new float[n];
        float[] ys = new float[n];
        float[] pres = new float[n];
        int[] ts = new int[n];
        for (int k = 0; k < n; k++) {
            float t = k / (float) (n - 1);
            int before = Math.max(0, k - 1);
            int after = Math.min(n - 1, k + 1);
            float ldx = Math.abs(pts.get(after)[0] - pts.get(before)[0]);
            float ldy = Math.abs(pts.get(after)[1] - pts.get(before)[1]);
            float vertical = ldy / Math.max(0.001f, ldx + ldy);
            xs[k] = pts.get(k)[0];
            ys[k] = pts.get(k)[1];
            pres[k] = style.pressureAt(t, vertical);
            ts[k] = k * 8;
        }
        float dx = raw.get(raw.size() - 1)[0] - raw.get(0)[0];
        float dy = raw.get(raw.size() - 1)[1] - raw.get(0)[1];
        try {
            return new StrokeSpec(FIXED_PEN_NAME, color, style.penSize(penSize, dx, dy),
                    xs, ys, pres, ts);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
