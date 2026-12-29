package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Per-character geometry verification before text ink is replaced by glyphs.
 *
 * A recognition can split one handwritten glyph into two characters (a real
 * device case wrote "小生" where the ink was one "性") or merge two glyphs into
 * one. Only characters whose own ink box is glyph-like relative to the line and
 * does not overlap a neighbour's ink may be replaced; everything else keeps its
 * original ink instead of being written back as the wrong text.
 */
public final class TextRunGuard {
    /** Accepted character width band relative to the run's median glyph size. */
    public static final float MIN_WIDTH_RATIO = 0.45f;
    public static final float MAX_WIDTH_RATIO = 1.90f;
    /** Neighbour ink overlap tolerated, relative to the smaller character box. */
    public static final float MAX_OVERLAP_RATIO = 0.30f;
    public static final int MAX_CHARS = 512;

    private TextRunGuard() {}

    /**
     * Returns a per-character flag: true when that character's ink may be
     * replaced. Rejected characters keep their original strokes untouched.
     */
    public static boolean[] acceptable(List<List<Geom.Point>> points, int[] start, int[] end,
            int charStart, int charEnd) {
        long span = (long) charEnd - (long) charStart + 1L;
        if (span <= 0L || span > MAX_CHARS) {
            return new boolean[0];
        }
        int len = (int) span;
        boolean[] ok = new boolean[len];
        if (points == null || start == null || end == null
                || charStart < 0 || charEnd >= start.length || charEnd >= end.length) {
            return ok;
        }
        Geom.Box[] boxes = new Geom.Box[len];
        ArrayList<Float> sizes = new ArrayList<Float>();
        for (int i = 0; i < len; i++) {
            int s = start[charStart + i];
            int e = end[charStart + i];
            if (s < 0 || e < s || e >= points.size()) continue;
            Geom.Box box = null;
            for (int k = s; k <= e; k++) {
                List<Geom.Point> pts = points.get(k);
                if (Geom.shapeOf(pts) == null) continue;
                Geom.Box b;
                try {
                    b = Geom.bbox(pts);
                } catch (IllegalArgumentException ex) {
                    continue;
                }
                if (box == null) box = b.copy();
                else box.include(b);
            }
            boxes[i] = box;
            if (box != null) {
                // Glyph size uses the larger ink dimension so a single flat or
                // single vertical stroke is not mistaken for a mis-split glyph.
                float size = Math.max(box.width(), box.height());
                if (size > 0f) sizes.add(size);
            }
        }
        if (sizes.isEmpty()) return ok;
        float medianSize = median(sizes);
        // Pass 1: size/aspect. A character box far larger than its neighbours is
        // an outlier (for example a long intersecting line recognized as one
        // character); it is rejected on its own and must NOT veto every
        // neighbouring glyph through the overlap test.
        boolean[] sizeOk = new boolean[len];
        for (int i = 0; i < len; i++) {
            Geom.Box box = boxes[i];
            if (box == null) continue;
            float size = Math.max(box.width(), box.height());
            if (size <= 0f) continue;
            boolean good = size >= medianSize * MIN_WIDTH_RATIO
                    && size <= medianSize * MAX_WIDTH_RATIO;
            // A glyph split into two characters leaves narrow half-width boxes:
            // a CJK character is roughly square, so a box far narrower than it
            // is tall is rejected (wide/flat punctuation-like boxes stay).
            if (good && box.height() > 0f && box.width() > 0f) {
                float aspect = box.width() / box.height();
                if (aspect < 0.35f || aspect > 2.8f) good = false;
            }
            sizeOk[i] = good;
        }
        // Pass 2: overlap only between size-accepted characters, so one outlier
        // box cannot poison the whole line.
        for (int i = 0; i < len; i++) {
            if (!sizeOk[i]) continue;
            Geom.Box box = boxes[i];
            boolean overlapOk = true;
            for (int j = 0; j < len; j++) {
                if (j == i || !sizeOk[j] || boxes[j] == null) continue;
                float overlapX = Math.min(box.right, boxes[j].right)
                        - Math.max(box.left, boxes[j].left);
                float overlapY = Math.min(box.bottom, boxes[j].bottom)
                        - Math.max(box.top, boxes[j].top);
                if (overlapX <= 0f || overlapY <= 0f) continue;
                float smaller = Math.min(box.width(), boxes[j].width());
                if (smaller > 0f && overlapX > smaller * MAX_OVERLAP_RATIO) {
                    overlapOk = false;
                    break;
                }
            }
            ok[i] = overlapOk;
        }
        return ok;
    }

    private static float median(List<Float> values) {
        if (values.isEmpty()) return 0f;
        ArrayList<Float> sorted = new ArrayList<Float>(values);
        java.util.Collections.sort(sorted);
        int n = sorted.size();
        return n % 2 == 1 ? sorted.get(n / 2)
                : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2f;
    }
}
