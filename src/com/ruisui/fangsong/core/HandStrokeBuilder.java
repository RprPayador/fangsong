package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns ONE logical hand-written stroke into ONE Notes stroke.
 *
 * Pipeline (mirrors the accepted Ruihui reference renderer):
 *   placed centre line -> Catmull-Rom (or Chaikin) smoothing -> densify to
 *   ~1.75px spacing -> direction-aware pressure envelope -> single StrokeSpec.
 *
 * Guarantees the fix for "一个完整笔画不连贯":
 *   - never splits a logical stroke into multiple objects,
 *   - output point count is at least the input control-point count,
 *   - consecutive points are monotonic in time and no gap exceeds maxStep,
 *   - pressure is smooth (no jumps) and ends are tapered, not chopped.
 */
public final class HandStrokeBuilder {
    public static final float DENSIFY_SPACING = 1.75f;
    public static final float MAX_STEP = 6f;
    public static final int MAX_POINTS = 4096;
    /**
     * The accepted reference samples use pressure 1.0 with penSize 15; a raw
     * InkStyle envelope (entry/exit down to ~0.70) would taper the ends much
     * more than the target. Keep a small, smooth taper but compress the
     * contrast around 1.0 so the body width stays close to the reference.
     */
    public static final float PRESSURE_CONTRAST = 0.25f;

    private HandStrokeBuilder() {}

    public static List<Geom.Point> smooth(List<Geom.Point> src, boolean catmull) {
        if (src == null || src.size() < 3) {
            return src == null ? new ArrayList<Geom.Point>() : new ArrayList<Geom.Point>(src);
        }
        return catmull ? catmull(src) : chaikin(src);
    }

    public static List<Geom.Point> chaikin(List<Geom.Point> src) {
        ArrayList<Geom.Point> out = new ArrayList<Geom.Point>();
        out.add(src.get(0));
        for (int i = 0; i + 1 < src.size(); i++) {
            Geom.Point a = src.get(i);
            Geom.Point b = src.get(i + 1);
            out.add(new Geom.Point(a.x * 0.75f + b.x * 0.25f, a.y * 0.75f + b.y * 0.25f));
            out.add(new Geom.Point(a.x * 0.25f + b.x * 0.75f, a.y * 0.25f + b.y * 0.75f));
        }
        out.add(src.get(src.size() - 1));
        return out;
    }

    public static List<Geom.Point> catmull(List<Geom.Point> src) {
        ArrayList<Geom.Point> out = new ArrayList<Geom.Point>();
        for (int i = 0; i + 1 < src.size(); i++) {
            Geom.Point p0 = src.get(Math.max(0, i - 1));
            Geom.Point p1 = src.get(i);
            Geom.Point p2 = src.get(i + 1);
            Geom.Point p3 = src.get(Math.min(src.size() - 1, i + 2));
            for (int j = 0; j < 10; j++) {
                float t = j / 10.0f;
                float t2 = t * t;
                float t3 = t2 * t;
                float x = 0.5f * ((2 * p1.x) + (-p0.x + p2.x) * t
                        + (2 * p0.x - 5 * p1.x + 4 * p2.x - p3.x) * t2
                        + (-p0.x + 3 * p1.x - 3 * p2.x + p3.x) * t3);
                float y = 0.5f * ((2 * p1.y) + (-p0.y + p2.y) * t
                        + (2 * p0.y - 5 * p1.y + 4 * p2.y - p3.y) * t2
                        + (-p0.y + 3 * p1.y - 3 * p2.y + p3.y) * t3);
                out.add(new Geom.Point(x, y));
            }
        }
        out.add(src.get(src.size() - 1));
        return out;
    }

    public static List<Geom.Point> densify(List<Geom.Point> src) {
        ArrayList<Geom.Point> out = new ArrayList<Geom.Point>();
        if (src == null || src.size() < 2) return src == null
                ? new ArrayList<Geom.Point>() : new ArrayList<Geom.Point>(src);
        for (int i = 0; i + 1 < src.size(); i++) {
            Geom.Point a = src.get(i);
            Geom.Point b = src.get(i + 1);
            float distance = (float) Math.hypot(b.x - a.x, b.y - a.y);
            int pieces = Math.max(1, (int) Math.ceil(distance / DENSIFY_SPACING));
            // Never truncate a logical stroke: a partial path followed by a
            // jump to the last point is exactly the artificial break this
            // builder exists to prevent. The caller keeps the original ink.
            if (out.size() + pieces > MAX_POINTS) return new ArrayList<Geom.Point>();
            for (int j = 0; j < pieces; j++) {
                float t = j / (float) pieces;
                out.add(new Geom.Point(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t));
            }
        }
        Geom.Point last = src.get(src.size() - 1);
        out.add(new Geom.Point(last.x, last.y));
        return out;
    }

    /**
     * Builds one continuous stroke for one logical pen stroke.
     * Returns null only for malformed input so the caller can keep the ink.
     */
    public static StrokeSpec build(List<Geom.Point> placed, Geom.Box cell, int color,
            InkStyle inkStyle, HandStyle handStyle) {
        return build(placed, cell, color, inkStyle, handStyle, -1f);
    }

    /**
     * Builds one continuous stroke, honoring userPenSize (> 0) so generated
     * strokes match the user's actual Samsung Notes pen thickness.
     */
    public static StrokeSpec build(List<Geom.Point> placed, Geom.Box cell, int color,
            InkStyle inkStyle, HandStyle handStyle, float userPenSize) {
        if (placed == null || placed.size() < 2 || cell == null || !Geom.validBox(cell)) return null;
        InkStyle ink = inkStyle == null ? InkStyle.STANDARD : inkStyle;
        HandStyle hand = handStyle == null ? HandStyle.REGULAR : handStyle;
        List<Geom.Point> curve = smooth(placed, hand.smoothCurve);
        List<Geom.Point> dense = densify(curve);
        if (dense.size() < 2) return null;
        int n = dense.size();
        if (n > MAX_POINTS) return null;

        float[] xs = new float[n];
        float[] ys = new float[n];
        float[] pres = new float[n];
        int[] ts = new int[n];
        for (int k = 0; k < n; k++) {
            Geom.Point p = dense.get(k);
            if (!Geom.validPoint(p)) return null;
            xs[k] = p.x;
            ys[k] = p.y;
        }
        // Direction is measured over a wider window so a sharp corner cannot flip
        // the vertical ratio between two adjacent samples and step the width.
        int window = Math.max(2, Math.min(8, n / 12));
        for (int k = 0; k < n; k++) {
            int before = Math.max(0, k - window);
            int after = Math.min(n - 1, k + window);
            float dx = Math.abs(xs[after] - xs[before]);
            float dy = Math.abs(ys[after] - ys[before]);
            float vertical = dy / Math.max(0.001f, dx + dy);
            float t = k / (float) (n - 1);
            pres[k] = handPressure(ink.pressureAt(t, vertical));
            // 1.75px / 3ms = 0.583 px/ms sits inside InkPen2's neutral speed
            // band [0.5, 0.8] (inkpen2.rs:230-242), keeping radius at size/2.2
            // without slow-speed inflation along long strokes.
            ts[k] = k * 3;
        }
        // InkPen2 reads pressure as width; a piecewise envelope on a short stroke
        // can step too fast and show as a width break. Smooth, then slew-limit
        // the curve while keeping the tapered ends so the stroke stays continuous.
        smoothPressure(pres);
        limitSlew(pres, 0.05f);
        float basePen = (Geom.finite(userPenSize) && userPenSize > 0f)
                ? Math.max(MIN_MATCHED_PEN_SIZE, Math.min(MAX_MATCHED_PEN_SIZE, userPenSize))
                : basePenSize(cell);
        float penSize = ink.penSize(basePen, xs[n - 1] - xs[0], ys[n - 1] - ys[0]);
        try {
            return new StrokeSpec(GlyphRenderer.FIXED_PEN_NAME, color, penSize,
                    xs, ys, pres, ts);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Builds a glyph stroke with the source Samsung pen's calibrated weight. */
    public static StrokeSpec build(List<Geom.Point> placed, Geom.Box cell, int color,
            InkStyle inkStyle, HandStyle handStyle, float userPenSize,
            BrushProfile brushProfile) {
        StrokeSpec base = build(placed, cell, color, inkStyle, handStyle, userPenSize);
        if (base == null || brushProfile == null
                || !Geom.finite(brushProfile.pressureScale)
                || brushProfile.pressureScale == 1f) return base;
        float[] pressures = base.pressures.clone();
        for (int i = 0; i < pressures.length; i++) {
            pressures[i] = Math.max(0.35f, Math.min(1.35f,
                    pressures[i] * brushProfile.pressureScale));
        }
        try {
            return new StrokeSpec(base.penName, base.color, base.penSize, base.xs.clone(),
                    base.ys.clone(), pressures, base.timestamps.clone());
        } catch (IllegalArgumentException e) {
            return base;
        }
    }

    // ---------- formula-specific natural pen pressure ----------
    /** Formula entry taper (roughly 0.76 at the first sample). */
    public static final float FORMULA_ENTRY_TAPER = 0.76f;
    /** Formula exit taper (roughly 0.72 at the last sample). */
    public static final float FORMULA_EXIT_TAPER = 0.72f;
    /** Fraction of the stroke spent entering / leaving the taper. */
    public static final float FORMULA_ENTRY_SPAN = 0.12f;
    public static final float FORMULA_EXIT_SPAN = 0.16f;
    /** Mild direction-aware width: downstrokes heavier, horizontals/up lighter. */
    public static final float FORMULA_DIRECTION_HORIZONTAL = 0.94f;
    public static final float FORMULA_DIRECTION_DOWN = 1.06f;
    public static final float FORMULA_DIRECTION_UP = 0.96f;
    /** Maximum pressure change between neighbouring dense samples. */
    public static final float FORMULA_MAX_SLEW = 0.04f;

    /** Smooth formula pressure envelope: 0.76 -> 1.0 -> 0.72. */
    public static float formulaTaper(float t) {
        float x = Geom.finite(t) ? Math.max(0f, Math.min(1f, t)) : 0.5f;
        if (x < FORMULA_ENTRY_SPAN) {
            float u = x / FORMULA_ENTRY_SPAN;
            float s = u * u * (3f - 2f * u);
            return FORMULA_ENTRY_TAPER + (1f - FORMULA_ENTRY_TAPER) * s;
        }
        if (x > 1f - FORMULA_EXIT_SPAN) {
            float u = (x - (1f - FORMULA_EXIT_SPAN)) / FORMULA_EXIT_SPAN;
            float s = u * u * (3f - 2f * u);
            return 1f + (FORMULA_EXIT_TAPER - 1f) * s;
        }
        return 1f;
    }

    /** Direction-aware formula weight factor (screen y grows downward). */
    public static float formulaDirection(float dx, float dy) {
        if (!Geom.finite(dx) || !Geom.finite(dy)) return FORMULA_DIRECTION_HORIZONTAL;
        float adx = Math.abs(dx);
        float ady = Math.abs(dy);
        float total = adx + ady;
        if (total < 1e-6f) return FORMULA_DIRECTION_HORIZONTAL;
        float v = ady / total;
        if (dy >= 0f) {
            return FORMULA_DIRECTION_HORIZONTAL
                    + (FORMULA_DIRECTION_DOWN - FORMULA_DIRECTION_HORIZONTAL) * v;
        }
        return FORMULA_DIRECTION_HORIZONTAL
                + (FORMULA_DIRECTION_UP - FORMULA_DIRECTION_HORIZONTAL) * v;
    }

    /**
     * Formula-only stroke builder: same continuous centre-line pipeline as
     * {@link #build}, but with natural gel-pen entry/exit taper, mild
     * direction-aware width (downstrokes heavier, horizontals/upstrokes
     * lighter) and a gentle pressure wave. The default Chinese glyph builder
     * above is intentionally untouched.
     */
    public static StrokeSpec build(List<Geom.Point> placed, Geom.Box cell,
            int color, HandStyle handStyle, float userPenSize) {
        if (placed == null || placed.size() < 2 || cell == null || !Geom.validBox(cell)) return null;
        HandStyle hand = handStyle == null ? HandStyle.REGULAR : handStyle;
        List<Geom.Point> curve = smooth(placed, hand.smoothCurve);
        List<Geom.Point> dense = densify(curve);
        if (dense.size() < 2) return null;
        int n = dense.size();
        if (n > MAX_POINTS) return null;

        float[] xs = new float[n];
        float[] ys = new float[n];
        float[] pres = new float[n];
        int[] ts = new int[n];
        for (int k = 0; k < n; k++) {
            Geom.Point p = dense.get(k);
            if (!Geom.validPoint(p)) return null;
            xs[k] = p.x;
            ys[k] = p.y;
            ts[k] = k * 3;
        }
        int window = Math.max(2, Math.min(10, n / 10));
        for (int k = 0; k < n; k++) {
            int before = Math.max(0, k - window);
            int after = Math.min(n - 1, k + window);
            float dx = xs[after] - xs[before];
            float dy = ys[after] - ys[before];
            float t = n <= 1 ? 0.5f : k / (float) (n - 1);
            float taper = formulaTaper(t);
            float direction = formulaDirection(dx, dy);
            float wave = 1f + 0.025f * (float) Math.sin(2.0 * Math.PI * t);
            pres[k] = taper * direction * wave;
        }
        // Smooth the envelope without moving the entry/exit endpoints, then
        // slew-limit so the rendered width can never step abruptly.
        smoothPressure(pres);
        smoothPressure(pres);
        limitSlew(pres, FORMULA_MAX_SLEW);
        float basePen = (Geom.finite(userPenSize) && userPenSize > 0f)
                ? Math.max(MIN_MATCHED_PEN_SIZE, Math.min(MAX_MATCHED_PEN_SIZE, userPenSize))
                : basePenSize(cell);
        try {
            return new StrokeSpec(GlyphRenderer.FIXED_PEN_NAME, color, basePen,
                    xs, ys, pres, ts);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Compresses an InkStyle envelope toward the reference's constant 1.0. */
    static float handPressure(float raw) {
        if (!Geom.finite(raw)) return 1f;
        return 1f + (raw - 1f) * PRESSURE_CONTRAST;
    }

    /** 3-tap smoothing that keeps the first/last samples (entry/exit taper). */
    static void smoothPressure(float[] pres) {
        if (pres == null || pres.length < 3) return;
        float[] copy = pres.clone();
        for (int k = 1; k < pres.length - 1; k++) {
            pres[k] = (copy[k - 1] + 2f * copy[k] + copy[k + 1]) / 4f;
        }
    }

    /** Clamps the per-sample pressure delta so the width never steps abruptly. */
    static void limitSlew(float[] pres, float maxDelta) {
        if (pres == null || pres.length < 2 || !Geom.finite(maxDelta) || maxDelta <= 0f) return;
        for (int k = 1; k < pres.length; k++) {
            float delta = pres[k] - pres[k - 1];
            if (delta > maxDelta) pres[k] = pres[k - 1] + maxDelta;
            else if (delta < -maxDelta) pres[k] = pres[k - 1] - maxDelta;
        }
    }

    /**
     * Pen weight relative to the glyph cell. The accepted reference samples use
     * penSize 15 on a ~260px cell (ratio 0.058) with constant pressure, so the
     * ratio is kept but the absolute cap is raised: the old 7.5 cap made every
     * converted character visibly thinner than the hand-written original.
     */
    public static final float MAX_PEN_SIZE = 20f;
    public static final float MIN_PEN_SIZE = 1.1f;
    public static final float PEN_RATIO = 0.0352f;
    public static final float MIN_MATCHED_PEN_SIZE = 0.5f;
    public static final float MAX_MATCHED_PEN_SIZE = 40f;

    public static float basePenSize(Geom.Box cell) {
        if (cell == null) return MIN_PEN_SIZE;
        float size = Math.max(cell.width(), cell.height());
        return Math.max(MIN_PEN_SIZE, Math.min(MAX_PEN_SIZE, size * PEN_RATIO));
    }

    /**
     * Maps the user's actual Samsung Notes pen size + pen type to an equivalent
     * InkPen2 penSize so converted strokes match the visual thickness of the
     * user's handwriting. Falls back to basePenSize(cell) when unavailable.
     */
    public static float matchUserPenSize(float userPenSize, String userPenName, Geom.Box cell) {
        if (!Geom.finite(userPenSize) || userPenSize <= 0f) {
            return basePenSize(cell);
        }
        float factor = penWidthCalibration(userPenName);
        float matched = userPenSize * factor;
        if (!Geom.finite(matched) || matched <= 0f) {
            return basePenSize(cell);
        }
        if (cell != null && Geom.validBox(cell)) {
            float cellSide = Math.max(cell.width(), cell.height());
            if (cellSide >= Geom.MIN_CELL) {
                float maxForCell = Math.max(MIN_MATCHED_PEN_SIZE, cellSide * 0.28f);
                if (matched > maxForCell) matched = maxForCell;
            }
        }
        return Math.max(MIN_MATCHED_PEN_SIZE, Math.min(MAX_MATCHED_PEN_SIZE, matched));
    }

    /**
     * Visual width ratio from each Samsung pen to InkPen2's rendered diameter
     * (radius = size / 2.2 at neutral speed), from the decompiled pen physics.
     */
    public static float penWidthCalibration(String penName) {
        if (penName == null || penName.isEmpty()) return 1.00f;
        String shortName = penName;
        int dot = penName.lastIndexOf('.');
        if (dot >= 0 && dot + 1 < penName.length()) {
            shortName = penName.substring(dot + 1);
        }
        if ("FountainPen".equals(shortName) || "MontblancFountainPen".equals(shortName)) {
            return 0.58f;
        }
        if ("ChineseBrush".equals(shortName)) {
            return 0.62f;
        }
        if ("Calligraphy".equals(shortName) || "MontblancCalligraphyPen".equals(shortName)
                || "ObliquePen".equals(shortName)) {
            return 0.75f;
        }
        if ("BrushPen".equals(shortName)) {
            return 0.85f;
        }
        if ("Pencil".equals(shortName) || "Pencil2".equals(shortName)
                || "Pencil3".equals(shortName) || "ColoredPencil".equals(shortName)) {
            return 0.90f;
        }
        return 1.00f;
    }

    /** Longest gap between consecutive output points, for validation/tests. */
    public static float maxGap(StrokeSpec spec) {
        float max = 0f;
        for (int i = 1; i < spec.xs.length; i++) {
            max = Math.max(max, (float) Math.hypot(
                    spec.xs[i] - spec.xs[i - 1], spec.ys[i] - spec.ys[i - 1]));
        }
        return max;
    }

    /** Largest pressure jump between consecutive points, for validation/tests. */
    public static float maxPressureJump(StrokeSpec spec) {
        float max = 0f;
        for (int i = 1; i < spec.pressures.length; i++) {
            max = Math.max(max, Math.abs(spec.pressures[i] - spec.pressures[i - 1]));
        }
        return max;
    }

    /** Largest rendered-width jump (penSize * pressure), in page pixels. */
    public static float maxWidthJump(StrokeSpec spec) {
        float max = 0f;
        for (int i = 1; i < spec.pressures.length; i++) {
            float a = spec.penSize * spec.pressures[i - 1];
            float b = spec.penSize * spec.pressures[i];
            max = Math.max(max, Math.abs(b - a));
        }
        return max;
    }
}
