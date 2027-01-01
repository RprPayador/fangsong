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
    /** Wider overlap tolerated when OCR corroborated a cursive line. */
    public static final float CURSIVE_MAX_OVERLAP_RATIO = 0.45f;
    public static final int MAX_CHARS = 512;

    private TextRunGuard() {}

    /**
     * Returns a per-character flag: true when that character's ink may be
     * replaced. Rejected characters keep their original strokes untouched.
     */
    public static boolean[] acceptable(List<List<Geom.Point>> points, int[] start, int[] end,
            int charStart, int charEnd) {
        return acceptable(points, start, end, charStart, charEnd, MAX_OVERLAP_RATIO);
    }

    /**
     * Geometry verification with configurable neighbour overlap ratio. Adjacent
     * characters that share a connected cursive stroke ({@code start[i] <= end[i-1]})
     * are evaluated atomically via their subdivided span boxes so valid cursive
     * ligatures pass while single-glyph splits remain rejected.
     */
    public static boolean[] acceptable(List<List<Geom.Point>> points, int[] start, int[] end,
            int charStart, int charEnd, float maxOverlapRatio) {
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
        float overlapLimit = Geom.finite(maxOverlapRatio) && maxOverlapRatio >= 0f
                ? maxOverlapRatio : MAX_OVERLAP_RATIO;
        Geom.Box[] boxes = new Geom.Box[len];
        int[] spanStartOf = new int[len];
        int[] spanEndOf = new int[len];
        ArrayList<Float> sizes = new ArrayList<Float>();
        int idx = 0;
        while (idx < len) {
            int s0 = start[charStart + idx];
            int e0 = end[charStart + idx];
            if (s0 < 0 || e0 < s0 || e0 >= points.size()) {
                spanStartOf[idx] = idx;
                spanEndOf[idx] = idx;
                idx++;
                continue;
            }
            int spanStart = idx;
            int spanEnd = idx;
            int spanStrokeStart = s0;
            int spanStrokeEnd = e0;
            int prevS = s0;
            while (spanEnd + 1 < len) {
                int ns = start[charStart + spanEnd + 1];
                int ne = end[charStart + spanEnd + 1];
                if (ns < 0 || ne < ns || ne >= points.size()) break;
                if (ns >= prevS && ns <= spanStrokeEnd) {
                    spanEnd++;
                    if (ne > spanStrokeEnd) spanStrokeEnd = ne;
                    prevS = ns;
                } else {
                    break;
                }
            }
            for (int m = spanStart; m <= spanEnd; m++) {
                spanStartOf[m] = spanStart;
                spanEndOf[m] = spanEnd;
            }
            Geom.Box spanBox = unionBox(points, spanStrokeStart, spanStrokeEnd);
            int spanLen = spanEnd - spanStart + 1;
            if (spanBox != null) {
                if (spanLen == 1) {
                    boxes[spanStart] = spanBox;
                    float size = Math.max(spanBox.width(), spanBox.height());
                    if (size > 0f) sizes.add(size);
                } else if (isValidCursiveSpanGeometry(points, start, end,
                        charStart + spanStart, charStart + spanEnd, spanBox, spanLen)) {
                    float subW = spanBox.width() / spanLen;
                    for (int m = 0; m < spanLen; m++) {
                        Geom.Box sub = new Geom.Box(
                                spanBox.left + subW * m,
                                spanBox.top,
                                spanBox.left + subW * (m + 1),
                                spanBox.bottom);
                        boxes[spanStart + m] = sub;
                        float size = Math.max(sub.width(), sub.height());
                        if (size > 0f) sizes.add(size);
                    }
                }
            }
            idx = spanEnd + 1;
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
                if (aspect < 0.35f) good = false;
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
                if (smaller > 0f && overlapX > smaller * overlapLimit) {
                    overlapOk = false;
                    break;
                }
            }
            ok[i] = overlapOk;
        }
        // Shared-stroke cursive spans are atomic: if any character in a merged
        // span fails, reject all characters in that span so a shared stroke is
        // never partially removed.
        for (int i = 0; i < len; i++) {
            if (spanStartOf[i] != spanEndOf[i] && !ok[i]) {
                for (int m = spanStartOf[i]; m <= spanEndOf[i]; m++) ok[m] = false;
            }
        }
        return ok;
    }

    static Geom.Box unionBox(List<List<Geom.Point>> points, int s, int e) {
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
        return box;
    }

    static boolean isValidCursiveSpanGeometry(List<List<Geom.Point>> points, int[] start,
            int[] end, int firstChar, int lastChar, Geom.Box spanBox, int charCount) {
        if (spanBox == null || charCount < 2) return false;
        float h = Math.max(1f, spanBox.height());
        if (spanBox.width() < h * MappingCoverage.MIN_CURSIVE_SPAN_WIDTH_PER_CHAR * charCount) {
            return false;
        }
        Geom.Box prevBox = null;
        int prevS = -1;
        int prevE = -1;
        for (int c = firstChar; c <= lastChar; c++) {
            int s = start[c];
            int e = end[c];
            if (s < 0 || e < s || e >= points.size()) return false;
            Geom.Box curBox = unionBox(points, s, e);
            if (curBox == null) return false;
            if (prevBox != null && (s != prevS || e != prevE)) {
                if (curBox.centerX() <= prevBox.centerX()) return false;
            }
            prevBox = curBox;
            prevS = s;
            prevE = e;
        }
        return true;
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
