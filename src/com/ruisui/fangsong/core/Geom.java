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

    public static <T> List<List<T>> splitSpatialGroups(List<T> items, BoxOf<T> boxOf, float minGap) {
        ArrayList<List<T>> groups = new ArrayList<List<T>>();
        if (items == null || items.isEmpty() || boxOf == null) return groups;
        ArrayList<T> current = new ArrayList<T>();
        Box currentBox = null;
        Box prevStrokeBox = null;
        for (T item : items) {
            Box b = boxOf.boxOf(item);
            if (b == null || !validBox(b)) continue;
            if (!current.isEmpty() && currentBox != null) {
                float gap = Math.max(b.top - currentBox.bottom, currentBox.top - b.bottom);
                float height = Math.max(20f, Math.max(currentBox.height(), b.height()));
                boolean bigVerticalGap = gap > Math.max(minGap, height * 0.3f);
                // Detect tight multi-line carriage return (stroke moved strictly
                // below the current line AND jumped back left from the previous
                // stroke) without splitting top-bottom components of one char.
                boolean carriageReturn = b.top > currentBox.bottom
                        && (b.top - currentBox.bottom) > Math.max(CARRIAGE_RETURN_MIN_GAP, height * 0.25f)
                        && currentBox.width() > height * 1.5f
                        && prevStrokeBox != null
                        && b.right < prevStrokeBox.left;
                if (bigVerticalGap || carriageReturn) {
                    groups.add(current);
                    current = new ArrayList<T>();
                    currentBox = null;
                    prevStrokeBox = null;
                }
            }
            current.add(item);
            if (currentBox == null) currentBox = b.copy();
            else currentBox.include(b);
            prevStrokeBox = b;
        }
        if (!current.isEmpty()) groups.add(current);
        return groups;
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
