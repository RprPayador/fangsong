package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Pure geometry helpers shared by the safe rebuild and host JVM tests. */
public final class Geom {
    public static final float MAX_COORD = 1000000f;
    public static final int MAX_PATH_POINTS = 4096;
    public static final float MIN_CELL = 18f;
    public static final float DEFAULT_LINE_GAP = 80f;
    public static final float CARRIAGE_RETURN_MIN_GAP = 24f;
    /** Center-to-center pitch for contiguous CJK cells (glyph fills 0.80 em). */
    public static final float CHAR_PITCH_RATIO = 0.96f;
    /** Horizontal center gap beyond which consecutive chars start a new run. */
    public static final float RUN_BREAK_RATIO = 1.85f;
    /** Minimum center spacing across an explicit space or intentional break. */
    public static final float SPACE_GAP_RATIO = 1.45f;

    /** Optional page/line typography hint for uniform multi-batch layout. */
    public static final class LineAnchor {
        public final float em;
        public final float centerY;
        public final float startCenterX;
        public final float minCenterX;

        public LineAnchor(float em, float centerY, float startCenterX, float minCenterX) {
            this.em = em;
            this.centerY = centerY;
            this.startCenterX = startCenterX;
            this.minCenterX = minCenterX;
        }
    }

    private Geom() {}

    public static final class Point {
        public final float x;
        public final float y;

        public Point(float x, float y) {
            this.x = x;
            this.y = y;
        }
    }

    public static final class Box {
        public float left;
        public float top;
        public float right;
        public float bottom;

        public Box(float left, float top, float right, float bottom) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }

        public Box copy() {
            return new Box(left, top, right, bottom);
        }

        public float width() { return right - left; }
        public float height() { return bottom - top; }
        public float centerX() { return (left + right) / 2f; }
        public float centerY() { return (top + bottom) / 2f; }

        public boolean contains(float x, float y) {
            return x >= left && x <= right && y >= top && y <= bottom;
        }

        public void include(Box other) {
            if (other == null) return;
            if (other.left < left) left = other.left;
            if (other.top < top) top = other.top;
            if (other.right > right) right = other.right;
            if (other.bottom > bottom) bottom = other.bottom;
        }
    }

    public static final class Shape {
        public Box box;
        public float length;
        public float chord;
        public float straight;
        public int reversals;
        public boolean closed;
    }

    public interface BoxOf<T> {
        Box boxOf(T item);
    }

    public static boolean finite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }

    /** Validates that a raw host point array has at least 2 non-null points. */
    public static void requireValidPointArray(Object[] pts) {
        if (pts == null || pts.length < 2) {
            throw new IllegalStateException("invalid original stroke points");
        }
        for (int i = 0; i < pts.length; i++) {
            if (pts[i] == null) {
                throw new IllegalStateException("null point in original stroke at index " + i);
            }
        }
    }

    public static boolean validPoint(Point p) {
        return p != null && finite(p.x) && finite(p.y)
                && Math.abs(p.x) <= MAX_COORD && Math.abs(p.y) <= MAX_COORD;
    }

    public static boolean validBox(Box b) {
        return b != null && finite(b.left) && finite(b.top) && finite(b.right) && finite(b.bottom)
                && b.right >= b.left && b.bottom >= b.top
                && Math.abs(b.left) <= MAX_COORD && Math.abs(b.right) <= MAX_COORD
                && Math.abs(b.top) <= MAX_COORD && Math.abs(b.bottom) <= MAX_COORD;
    }

    /**
     * Parse a test/inspection gesture path ("x,y;x,y;..."). This helper is not
     * wired to any broadcast or page mutation in the module.
     */
    public static List<Point> parseGesturePath(String path) {
        if (path == null || path.trim().isEmpty()) {
            throw new IllegalArgumentException("empty gesture path");
        }
        String[] pairs = path.split(";", -1);
        if (pairs.length < 2 || pairs.length > MAX_PATH_POINTS) {
            throw new IllegalArgumentException("path needs 2.." + MAX_PATH_POINTS + " points");
        }
        List<Point> out = new ArrayList<Point>(pairs.length);
        for (int i = 0; i < pairs.length; i++) {
            String raw = pairs[i].trim();
            if (raw.isEmpty()) throw new IllegalArgumentException("empty path point at " + i);
            String[] xy = raw.split(",", -1);
            if (xy.length != 2) throw new IllegalArgumentException("bad path point: " + pairs[i]);
            float x;
            float y;
            try {
                x = Float.parseFloat(xy[0].trim());
                y = Float.parseFloat(xy[1].trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("bad path number: " + pairs[i]);
            }
            if (!finite(x) || !finite(y)) throw new IllegalArgumentException("non-finite path point");
            if (Math.abs(x) > MAX_COORD || Math.abs(y) > MAX_COORD) {
                throw new IllegalArgumentException("path point out of range");
            }
            out.add(new Point(x, y));
        }
        return out;
    }

    public static boolean isValidStroke(List<Point> pts) {
        if (pts == null || pts.size() < 2) return false;
        for (Point p : pts) if (!validPoint(p)) return false;
        return true;
    }

    public static float pathLength(List<Point> pts) {
        if (pts == null || pts.size() < 2) return 0f;
        float len = 0f;
        for (int i = 1; i < pts.size(); i++) {
            Point a = pts.get(i - 1);
            Point b = pts.get(i);
            len += (float) Math.hypot(b.x - a.x, b.y - a.y);
        }
        return len;
    }

    public static Box bbox(List<Point> pts) {
        if (!isValidStroke(pts)) throw new IllegalArgumentException("invalid stroke points");
        float left = pts.get(0).x, right = left;
        float top = pts.get(0).y, bottom = top;
        for (int i = 1; i < pts.size(); i++) {
            Point p = pts.get(i);
            if (p.x < left) left = p.x;
            if (p.x > right) right = p.x;
            if (p.y < top) top = p.y;
            if (p.y > bottom) bottom = p.y;
        }
        return new Box(left, top, right, bottom);
    }

    public static Shape shapeOf(List<Point> pts) {
        if (!isValidStroke(pts)) return null;
        Shape s = new Shape();
        s.box = bbox(pts);
        s.length = pathLength(pts);
        s.chord = (float) Math.hypot(pts.get(0).x - pts.get(pts.size() - 1).x,
                pts.get(0).y - pts.get(pts.size() - 1).y);
        float longest = Math.max(s.box.width(), s.box.height());
        s.straight = s.chord / Math.max(1f, s.length);
        s.closed = pts.size() >= 5 && longest > 20f && s.chord < 0.24f * longest
                && s.length > 2.0f * longest;
        int xReversals = 0, yReversals = 0, lastX = 0, lastY = 0;
        for (int i = 1; i < pts.size(); i++) {
            float dx = pts.get(i).x - pts.get(i - 1).x;
            float dy = pts.get(i).y - pts.get(i - 1).y;
            if (Math.abs(dx) >= 2f) {
                int sign = dx > 0 ? 1 : -1;
                if (lastX != 0 && sign != lastX) xReversals++;
                lastX = sign;
            }
            if (Math.abs(dy) >= 2f) {
                int sign = dy > 0 ? 1 : -1;
                if (lastY != 0 && sign != lastY) yReversals++;
                lastY = sign;
            }
        }
        s.reversals = Math.max(xReversals, yReversals);
        return s;
    }

    public static float median(List<Float> values, float fallback) {
        if (values == null || values.isEmpty()) return fallback;
        ArrayList<Float> sorted = new ArrayList<Float>(values);
        Collections.sort(sorted);
        int mid = sorted.size() / 2;
        if (sorted.size() % 2 == 1) return sorted.get(mid);
        return (sorted.get(mid - 1) + sorted.get(mid)) * 0.5f;
    }

    public static <T> List<List<T>> splitSpatialGroups(List<T> items, BoxOf<T> boxOf) {
        return splitSpatialGroups(items, boxOf, DEFAULT_LINE_GAP);
    }

    /**
     * Splits strokes in writing order into visual lines using robust local
     * line geometry (median center/height) instead of the aggregate bounding
     * box. A tall fraction or descender in the current line no longer inflates
     * the line's height and glues following rows into one group; writing-order
     * returns to the left margin are also detected as line breaks, while
     * stacked components of one character stay together by column overlap.
     */
    public static <T> List<List<T>> splitSpatialGroups(List<T> items, BoxOf<T> boxOf, float minGap) {
        ArrayList<List<T>> groups = new ArrayList<List<T>>();
        if (items == null || items.isEmpty() || boxOf == null) return groups;
        ArrayList<T> current = new ArrayList<T>();
        ArrayList<Float> centers = new ArrayList<Float>(); // sorted, for local median
        ArrayList<Float> sizes = new ArrayList<Float>();   // sorted, max(w,h)
        ArrayList<Box> recent = new ArrayList<Box>();
        Box lineBounds = null;
        for (T item : items) {
            Box b = boxOf.boxOf(item);
            if (b == null || !validBox(b)) continue;
            if (!current.isEmpty() && lineBounds != null) {
                float lineCy = sortedMedian(centers, b.centerY());
                float lineSize = Math.max(MIN_CELL, sortedMedian(sizes, MIN_CELL));
                float dy = b.centerY() - lineCy;
                float absDy = Math.abs(dy);
                float coreTop = lineCy - lineSize * 0.5f;
                float coreBottom = lineCy + lineSize * 0.5f;
                float topGap = b.top - lineBounds.bottom;
                float bottomGap = lineBounds.top - b.bottom;
                float coreGap = b.top - coreBottom;
                float coreAboveGap = coreTop - b.bottom;
                boolean local = hasLocalContinuity(b, recent, lineSize, minGap);
                boolean below = dy > lineSize * 0.90f;
                boolean above = -dy > lineSize * 0.90f;
                boolean startsLeft = b.centerX() < lineBounds.right - lineSize * 0.50f;
                boolean farBelow = b.top > coreBottom + Math.max(minGap, lineSize * 0.55f);
                boolean farAbove = b.bottom < coreTop - Math.max(minGap, lineSize * 0.55f);
                boolean deepGap = topGap > Math.max(minGap, lineSize * 0.75f);
                boolean deepAboveGap = bottomGap > Math.max(minGap, lineSize * 0.75f);
                float combinedHeight = Math.max(b.bottom, lineBounds.bottom)
                        - Math.min(b.top, lineBounds.top);
                boolean coreSeparated = combinedHeight > lineSize * 1.45f
                        && ((below && coreGap > lineSize * 0.50f)
                                || (above && coreAboveGap > lineSize * 0.50f));
                boolean newLine = !local && ((absDy > lineSize * 0.90f && startsLeft)
                        || coreSeparated || farBelow || farAbove || deepGap || deepAboveGap);
                if (newLine) {
                    groups.add(current);
                    current = new ArrayList<T>();
                    centers = new ArrayList<Float>();
                    sizes = new ArrayList<Float>();
                    recent = new ArrayList<Box>();
                    lineBounds = null;
                }
            }
            current.add(item);
            if (lineBounds == null) lineBounds = b.copy();
            else lineBounds.include(b);
            insertSorted(centers, b.centerY());
            insertSorted(sizes, Math.max(b.width(), b.height()));
            recent.add(b);
            if (recent.size() > 2) recent.remove(0);
        }
        if (!current.isEmpty()) groups.add(current);
        return groups;
    }

    private static boolean hasLocalContinuity(Box b, List<Box> recent, float lineSize, float minGap) {
        float maxGap = Math.min(minGap * 0.60f, lineSize * 0.40f);
        float maxUnionHeight = lineSize * 1.50f;
        for (int i = recent.size() - 1; i >= 0; i--) {
            Box r = recent.get(i);
            float hOverlap = Math.min(b.right, r.right) - Math.max(b.left, r.left);
            if (hOverlap <= 0f) continue;
            float vGap = Math.max(b.top - r.bottom, r.top - b.bottom);
            if (vGap <= 0f) return true;
            float unionHeight = Math.max(b.bottom, r.bottom) - Math.min(b.top, r.top);
            if (vGap <= maxGap && unionHeight <= maxUnionHeight) return true;
        }
        return false;
    }

    private static void insertSorted(ArrayList<Float> list, float v) {
        int idx = Collections.binarySearch(list, v);
        if (idx < 0) idx = -(idx + 1);
        list.add(idx, v);
    }

    private static float sortedMedian(ArrayList<Float> sorted, float fallback) {
        if (sorted == null || sorted.isEmpty()) return fallback;
        int mid = sorted.size() / 2;
        if ((sorted.size() & 1) == 1) return sorted.get(mid);
        return (sorted.get(mid - 1) + sorted.get(mid)) * 0.5f;
    }

    /**
     * Build one uniform square glyph cell per non-whitespace character from
     * each character's original ink box, sharing one uniform em size, one
     * horizontal center line, and even character spacing within contiguous runs.
     * Returns null when the mapping is incomplete or geometrically unsafe.
     */
    public static Box[] layoutMappedCells(String text, Box[] charBoxes) {
        return layoutMappedCells(text, charBoxes, null);
    }

    public static Box[] layoutMappedCells(String text, Box[] charBoxes, LineAnchor anchor) {
        if (text == null || text.length() == 0 || charBoxes == null
                || charBoxes.length != text.length()) return null;
        ArrayList<Integer> indices = new ArrayList<Integer>();
        ArrayList<Float> sizes = new ArrayList<Float>();
        ArrayList<Float> centerYs = new ArrayList<Float>();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isWhitespace(ch)) continue;
            Box cb = charBoxes[i];
            if (!validBox(cb)) return null;
            if (cb.width() <= 0f && cb.height() <= 0f) return null;
            indices.add(i);
            sizes.add(Math.max(cb.width(), cb.height()));
            centerYs.add(cb.centerY());
        }
        if (indices.isEmpty()) return null;
        float rawEm = Math.max(MIN_CELL, median(sizes, MIN_CELL));
        float em = (anchor != null && finite(anchor.em) && anchor.em >= MIN_CELL)
                ? anchor.em : rawEm;
        float rawCy = median(centerYs, 0f);
        float lineCy = (anchor != null && finite(anchor.centerY)) ? anchor.centerY : rawCy;
        if (!finite(em) || !finite(lineCy)) return null;
        float half = em * 0.5f;
        float top = lineCy - half;
        float bottom = lineCy + half;
        float pitch = em * CHAR_PITCH_RATIO;

        Box[] cells = new Box[text.length()];
        float prevPlacedCx = Float.NaN;
        float prevRawCx = Float.NaN;
        int prevTextIdx = -1;
        for (int k = 0; k < indices.size(); k++) {
            int ti = indices.get(k);
            Box cb = charBoxes[ti];
            float rawCx = cb.centerX();
            float cx;
            if (k == 0) {
                cx = (anchor != null && finite(anchor.startCenterX)) ? anchor.startCenterX : rawCx;
                if (anchor != null && finite(anchor.minCenterX) && cx < anchor.minCenterX) {
                    cx = anchor.minCenterX;
                }
            } else {
                boolean hadSpace = (ti - prevTextIdx) > 1;
                float rawDx = rawCx - prevRawCx;
                if (!hadSpace && rawDx >= -em * 0.35f && rawDx <= em * RUN_BREAK_RATIO) {
                    cx = prevPlacedCx + pitch;
                } else if (hadSpace || rawDx > em * RUN_BREAK_RATIO) {
                    cx = Math.max(rawCx, prevPlacedCx + em * SPACE_GAP_RATIO);
                } else {
                    cx = rawCx;
                }
            }
            Box cell = new Box(cx - half, top, cx + half, bottom);
            if (!validBox(cell)) return null;
            cells[ti] = cell;
            prevPlacedCx = cx;
            prevRawCx = rawCx;
            prevTextIdx = ti;
        }
        return cells;
    }
}
