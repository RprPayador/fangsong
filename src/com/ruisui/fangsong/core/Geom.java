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
        // 线性预扫描整批有效包围盒，提取非短点笔画上四分位数作为稳健批次尺度先验。
        ArrayList<T> validItems = new ArrayList<T>(items.size());
        ArrayList<Box> validBoxes = new ArrayList<Box>(items.size());
        ArrayList<Float> allSizes = new ArrayList<Float>(items.size());
        ArrayList<Float> nonDotSizes = new ArrayList<Float>(items.size());
        for (T item : items) {
            Box b = boxOf.boxOf(item);
            if (b == null || !validBox(b)) continue;
            validItems.add(item);
            validBoxes.add(b);
            float sz = Math.max(b.width(), b.height());
            allSizes.add(sz);
            if (sz > MIN_CELL) nonDotSizes.add(sz);
        }
        if (validItems.isEmpty()) return groups;
        ArrayList<Float> scaleSource = nonDotSizes.isEmpty() ? allSizes : nonDotSizes;
        Collections.sort(scaleSource);
        float batchScale = Math.max(MIN_CELL, sortedPercentile(scaleSource, 0.75f, MIN_CELL));
        float safeMinGap = (finite(minGap) && minGap > 0f) ? minGap : 0f;

        ArrayList<T> current = new ArrayList<T>();
        ArrayList<Float> centers = new ArrayList<Float>(); // 已排序，用于局部中心中位数
        ArrayList<Float> sizes = new ArrayList<Float>();   // 已排序，记录 max(w, h)
        ArrayList<Box> recent = new ArrayList<Box>();
        Box lineBounds = null;
        for (int i = 0; i < validItems.size(); i++) {
            T item = validItems.get(i);
            Box b = validBoxes.get(i);
            if (!current.isEmpty() && lineBounds != null) {
                float lineCy = sortedMedian(centers, b.centerY());
                float lineSize = Math.max(MIN_CELL, sortedMedian(sizes, MIN_CELL));
                float bSize = Math.max(b.width(), b.height());
                // 行首冷启动窗口（含三点/四点起笔字）融合批次尺度先验与受控的当前笔画尺寸，
                // 避免首笔短点将有效尺度锚定在 18f，同时防止长页超高分式拉大后续行尺度。
                boolean coldStart = current.size() <= 3
                        || (current.size() <= 5 && lineSize <= MIN_CELL * 1.5f);
                float effectiveScale = lineSize;
                if (coldStart) {
                    float priorFloor = Math.max(MIN_CELL, batchScale * 0.80f);
                    float cappedBSize = Math.min(bSize, Math.max(batchScale * 1.25f, lineSize * 2.0f));
                    effectiveScale = Math.max(effectiveScale, Math.max(priorFloor, cappedBSize));
                }
                float dy = b.centerY() - lineCy;
                float coreTop = lineCy - effectiveScale * 0.5f;
                float coreBottom = lineCy + effectiveScale * 0.5f;
                float topGap = b.top - lineBounds.bottom;
                float bottomGap = lineBounds.top - b.bottom;
                float coreGap = b.top - coreBottom;
                float coreAboveGap = coreTop - b.bottom;
                boolean local = hasLocalContinuity(b, recent, effectiveScale, safeMinGap);
                boolean below = dy > effectiveScale * 0.90f;
                boolean above = -dy > effectiveScale * 0.90f;
                // 回车判定要求当前行已具备有效水平跨度并产生真实垂直核心间隙，
                // 防止行首窄点在字内左移（如 宀、氵）时被误判为回到左边界。
                float carriageMinGap = Math.min(CARRIAGE_RETURN_MIN_GAP, safeMinGap * 0.30f);
                boolean hasLineSpan = lineBounds.width() >= effectiveScale * 1.10f;
                boolean startsLeft = hasLineSpan
                        && b.centerX() < lineBounds.right - effectiveScale * 0.50f;
                boolean carriageReturn = startsLeft
                        && ((below && coreGap >= carriageMinGap)
                                || (above && coreAboveGap >= carriageMinGap));
                boolean farBelow = b.top > coreBottom + Math.max(safeMinGap, effectiveScale * 0.55f);
                boolean farAbove = b.bottom < coreTop - Math.max(safeMinGap, effectiveScale * 0.55f);
                boolean deepGap = topGap > Math.max(safeMinGap, effectiveScale * 0.75f);
                boolean deepAboveGap = bottomGap > Math.max(safeMinGap, effectiveScale * 0.75f);
                float combinedHeight = Math.max(b.bottom, lineBounds.bottom)
                        - Math.min(b.top, lineBounds.top);
                // 叠加与 minGap 挂钩的最小物理间隙下限，防止 5~20px 字内间隙触发误拆。
                float minCoreGap = Math.max(effectiveScale * 0.50f, safeMinGap * 0.30f);
                boolean coreSeparated = combinedHeight > effectiveScale * 1.45f
                        && ((below && coreGap > minCoreGap)
                                || (above && coreAboveGap > minCoreGap));
                boolean newLine = !local && (carriageReturn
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

    private static boolean hasLocalContinuity(Box b, List<Box> recent, float effectiveScale, float minGap) {
        float maxGap = Math.min(minGap * 0.60f, effectiveScale * 0.40f);
        float maxUnionHeight = effectiveScale * 1.50f;
        // 允许有限的水平邻近容差（轻微负重叠），保护水平略微错位的字内点画与主笔画。
        float maxHorizGap = effectiveScale * 0.35f;
        for (int i = recent.size() - 1; i >= 0; i--) {
            Box r = recent.get(i);
            float hOverlap = Math.min(b.right, r.right) - Math.max(b.left, r.left);
            if (hOverlap < -maxHorizGap) continue;
            float vGap = Math.max(b.top - r.bottom, r.top - b.bottom);
            if (hOverlap > 0f && vGap <= 0f) return true;
            float unionHeight = Math.max(b.bottom, r.bottom) - Math.min(b.top, r.top);
            if (vGap <= maxGap && unionHeight <= maxUnionHeight) return true;
        }
        return false;
    }

    private static float sortedPercentile(ArrayList<Float> sorted, float p, float fallback) {
        if (sorted == null || sorted.isEmpty()) return fallback;
        int n = sorted.size();
        if (n == 1) return sorted.get(0);
        float pos = Math.max(0f, Math.min(1f, p)) * (n - 1);
        int lo = (int) Math.floor(pos);
        int hi = Math.min(n - 1, lo + 1);
        float frac = pos - lo;
        return sorted.get(lo) * (1f - frac) + sorted.get(hi) * frac;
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
