package com.ruisui.fangsong.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Controlled bitmap -> vector stroke tracer for the off-line HME formula
 * renderer. SpenHmeRenderer in the installed Notes SDK only exposes
 * {@code layout(String) -> Size} and {@code render(Bitmap, PointF, float)};
 * there is no outline/path API. The rendered transparent bitmap is therefore
 * thinned to a one-pixel skeleton and split into polyline strokes, which the
 * module turns into real Samsung InkPen2 SpenObjectStroke objects through
 * SamsungBridge.createStroke (never a bitmap/image object).
 *
 * Everything here is pure Java, bounded and fail-closed: too large bitmaps,
 * empty/white input, too many strokes or points throw instead of producing a
 * half-valid formula. Output geometry preserves the rendered aspect ratio by
 * mapping the full bitmap box linearly into the supplied target box.
 */
public final class FormulaTracer {
    public static final int MAX_WIDTH = 2048;
    public static final int MAX_HEIGHT = 1024;
    public static final int MAX_PIXELS = 2_000_000;
    public static final int MAX_STROKES = 400;
    public static final int MAX_POINTS_PER_STROKE = 1024;
    public static final int MAX_TOTAL_POINTS = 30000;
    public static final float MIN_PEN_SIZE = 1.0f;
    public static final float MAX_PEN_SIZE = 20.0f;
    public static final float DEFAULT_PEN_SIZE = 6.0f;
    private static final double RDP_EPSILON = 0.75d;
    private static final int MAX_THINNING_ITERATIONS = 64;

    private static final int[] DX = {1, -1, 0, 0, 1, -1, 1, -1};
    private static final int[] DY = {0, 0, 1, -1, 1, 1, -1, -1};

    private FormulaTracer() {}

    public static float clampPenSize(float penSize) {
        if (!Geom.finite(penSize) || penSize <= 0f) return DEFAULT_PEN_SIZE;
        if (penSize < MIN_PEN_SIZE) return MIN_PEN_SIZE;
        if (penSize > MAX_PEN_SIZE) return MAX_PEN_SIZE;
        return penSize;
    }

    /** Traces a mask (non-zero = ink) to simplified polylines in pixel space. */
    public static List<List<Geom.Point>> traceMask(byte[] mask, int width, int height) {
        validateMask(mask, width, height);
        int n = width * height;
        byte[] work = new byte[n];
        int ink = 0;
        int minX = width;
        int maxX = -1;
        int minY = height;
        int maxY = -1;
        for (int y = 0; y < height; y++) {
            int row = y * width;
            for (int x = 0; x < width; x++) {
                int i = row + x;
                if (mask[i] != 0) {
                    work[i] = 1;
                    ink++;
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (ink == 0) throw new IllegalArgumentException("empty bitmap");
        thinInPlace(work, width, height, minX, maxX, minY, maxY);
        List<List<Geom.Point>> raw = extractPolylines(work, width, height, minX, maxX, minY, maxY);
        ArrayList<List<Geom.Point>> out = new ArrayList<List<Geom.Point>>();
        int totalPoints = 0;
        for (List<Geom.Point> line : raw) {
            if (line == null || line.isEmpty()) continue;
            List<Geom.Point> simplified = simplify(line, RDP_EPSILON);
            if (simplified.isEmpty()) continue;
            if (simplified.size() > MAX_POINTS_PER_STROKE) {
                throw new IllegalArgumentException("stroke points over limit");
            }
            totalPoints += simplified.size();
            if (totalPoints > MAX_TOTAL_POINTS) {
                throw new IllegalArgumentException("total points over limit");
            }
            out.add(simplified);
            if (out.size() > MAX_STROKES) {
                throw new IllegalArgumentException("too many strokes");
            }
        }
        if (out.isEmpty()) throw new IllegalArgumentException("empty bitmap");
        return out;
    }

    public static List<StrokeSpec> toStrokeSpecs(List<List<Geom.Point>> polylines,
            int width, int height, Geom.Box target, int color, float penSize) {
        validateSize(width, height);
        if (target == null || !Geom.validBox(target)
                || !(target.width() > 0f) || !(target.height() > 0f)) {
            throw new IllegalArgumentException("invalid target box");
        }
        if (polylines == null || polylines.isEmpty()) {
            throw new IllegalArgumentException("no traced strokes");
        }
        float pen = clampPenSize(penSize);
        float sx = target.width() / (float) width;
        float sy = target.height() / (float) height;
        ArrayList<StrokeSpec> out = new ArrayList<StrokeSpec>();
        int totalPoints = 0;
        int clock = 0;
        for (List<Geom.Point> line : polylines) {
            if (line == null || line.isEmpty()) continue;
            if (line.size() > MAX_POINTS_PER_STROKE) {
                throw new IllegalArgumentException("stroke points over limit");
            }
            ArrayList<Geom.Point> mapped = new ArrayList<Geom.Point>(line.size());
            for (Geom.Point p : line) {
                if (p == null || !Geom.finite(p.x) || !Geom.finite(p.y)
                        || p.x < -0.5f || p.y < -0.5f
                        || p.x > width + 0.5f || p.y > height + 0.5f) {
                    throw new IllegalArgumentException("invalid traced point");
                }
                float x = target.left + p.x * sx;
                float y = target.top + p.y * sy;
                if (!Geom.finite(x) || !Geom.finite(y)
                        || x < target.left - 0.01f || x > target.right + 0.01f
                        || y < target.top - 0.01f || y > target.bottom + 0.01f) {
                    throw new IllegalArgumentException("mapped point out of target");
                }
                mapped.add(new Geom.Point(x, y));
            }
            if (mapped.size() == 1) {
                Geom.Point p = mapped.get(0);
                float dx = 0.25f * sx;
                if (p.x + dx > target.right) dx = -dx;
                mapped.add(new Geom.Point(p.x + dx, p.y));
            }
            if (mapped.size() < 2) continue;
            if (out.size() >= MAX_STROKES) {
                throw new IllegalArgumentException("too many strokes");
            }
            int m = mapped.size();
            float[] xs = new float[m];
            float[] ys = new float[m];
            float[] pressures = new float[m];
            int[] timestamps = new int[m];
            int t0 = clock;
            for (int i = 0; i < m; i++) {
                Geom.Point p = mapped.get(i);
                xs[i] = p.x;
                ys[i] = p.y;
                pressures[i] = 1.0f;
                timestamps[i] = t0 + i * 8;
            }
            clock = t0 + m * 8 + 8;
            totalPoints += m;
            if (totalPoints > MAX_TOTAL_POINTS) {
                throw new IllegalArgumentException("total points over limit");
            }
            out.add(new StrokeSpec(GlyphRenderer.FIXED_PEN_NAME, color, pen,
                    xs, ys, pressures, timestamps));
        }
        if (out.isEmpty()) throw new IllegalArgumentException("no traced strokes");
        return out;
    }

    public static List<StrokeSpec> trace(byte[] mask, int width, int height,
            Geom.Box target, int color, float penSize) {
        return toStrokeSpecs(traceMask(mask, width, height), width, height,
                target, color, penSize);
    }

    private static void validateMask(byte[] mask, int width, int height) {
        validateSize(width, height);
        if (mask == null || mask.length != width * height) {
            throw new IllegalArgumentException("invalid mask size");
        }
    }

    private static void validateSize(int width, int height) {
        if (width <= 0 || height <= 0 || width > MAX_WIDTH || height > MAX_HEIGHT
                || (long) width * height > MAX_PIXELS) {
            throw new IllegalArgumentException("bitmap too large");
        }
    }

    /** Zhang-Suen thinning in place within the foreground bounding box (bounded iterations). */
    private static void thinInPlace(byte[] img, int w, int h,
            int minX, int maxX, int minY, int maxY) {
        if (w < 3 || h < 3) return;
        int startX = Math.max(1, minX);
        int endX = Math.min(w - 2, maxX);
        int startY = Math.max(1, minY);
        int endY = Math.min(h - 2, maxY);
        if (startX > endX || startY > endY) return;
        int boxArea = (endX - startX + 1) * (endY - startY + 1);
        int[] removed = new int[Math.min(boxArea, 1024)];
        for (int iter = 0; iter < MAX_THINNING_ITERATIONS; iter++) {
            boolean changed = false;
            for (int pass = 0; pass < 2; pass++) {
                int removals = 0;
                for (int y = startY; y <= endY; y++) {
                    int row = y * w;
                    for (int x = startX; x <= endX; x++) {
                        int idx = row + x;
                        if (img[idx] == 0) continue;
                        int p2 = img[idx - w] & 1;
                        int p3 = img[idx - w + 1] & 1;
                        int p4 = img[idx + 1] & 1;
                        int p5 = img[idx + w + 1] & 1;
                        int p6 = img[idx + w] & 1;
                        int p7 = img[idx + w - 1] & 1;
                        int p8 = img[idx - 1] & 1;
                        int p9 = img[idx - w - 1] & 1;
                        int b = p2 + p3 + p4 + p5 + p6 + p7 + p8 + p9;
                        if (b < 2 || b > 6) continue;
                        int a = (p2 == 0 && p3 == 1 ? 1 : 0)
                                + (p3 == 0 && p4 == 1 ? 1 : 0)
                                + (p4 == 0 && p5 == 1 ? 1 : 0)
                                + (p5 == 0 && p6 == 1 ? 1 : 0)
                                + (p6 == 0 && p7 == 1 ? 1 : 0)
                                + (p7 == 0 && p8 == 1 ? 1 : 0)
                                + (p8 == 0 && p9 == 1 ? 1 : 0)
                                + (p9 == 0 && p2 == 1 ? 1 : 0);
                        if (a != 1) continue;
                        if (pass == 0) {
                            if ((p2 & p4 & p6) != 0 || (p4 & p6 & p8) != 0) continue;
                        } else {
                            if ((p2 & p4 & p8) != 0 || (p2 & p6 & p8) != 0) continue;
                        }
                        if (removals == removed.length) {
                            removed = Arrays.copyOf(removed, Math.min(boxArea, removed.length * 2));
                        }
                        removed[removals++] = idx;
                    }
                }
                if (removals > 0) {
                    changed = true;
                    for (int i = 0; i < removals; i++) {
                        img[removed[i]] = 0;
                    }
                }
            }
            if (!changed) break;
        }
    }

    /**
     * Neighbor indices of a skeleton pixel. Diagonal edges are dropped when
     * either orthogonal pixel of the 2x2 square exists, preventing corner
     * triangles from creating false junctions.
     */
    private static int neighbors(byte[] sk, int w, int h, int idx, int[] out) {
        int x = idx % w;
        int y = idx / w;
        int count = 0;
        for (int d = 0; d < 8; d++) {
            int dx = DX[d];
            int dy = DY[d];
            int nx = x + dx;
            int ny = y + dy;
            if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
            int nidx = ny * w + nx;
            if (sk[nidx] == 0) continue;
            if (dx != 0 && dy != 0) {
                boolean bridgeH = sk[y * w + nx] != 0;
                boolean bridgeV = sk[ny * w + x] != 0;
                if (bridgeH || bridgeV) continue;
            }
            out[count++] = nidx;
        }
        return count;
    }

    /**
     * Maps any undirected 8-neighbor edge (a, b) symmetrically to a unique slot
     * in {@code boolean[sk.length * 4]} using the smaller pixel index and its
     * four forward directions: right (0), down (1), down-right (2), down-left (3).
     */
    private static int edgeIndex(int a, int b, int w) {
        int lo = a < b ? a : b;
        int hi = a < b ? b : a;
        int x0 = lo % w;
        int y0 = lo / w;
        int x1 = hi % w;
        int y1 = hi / w;
        int dir;
        if (y1 == y0) {
            dir = 0;
        } else if (x1 == x0) {
            dir = 1;
        } else if (x1 > x0) {
            dir = 2;
        } else {
            dir = 3;
        }
        return (lo << 2) | dir;
    }

    private static List<List<Geom.Point>> extractPolylines(byte[] sk, int w, int h,
            int minX, int maxX, int minY, int maxY) {
        ArrayList<List<Geom.Point>> out = new ArrayList<List<Geom.Point>>();
        boolean[] used = new boolean[sk.length * 4];
        int[] nb = new int[8];
        for (int y = minY; y <= maxY; y++) {
            int row = y * w;
            for (int x = minX; x <= maxX; x++) {
                int idx = row + x;
                if (sk[idx] == 0) continue;
                int deg = neighbors(sk, w, h, idx, nb);
                if (deg == 0) {
                    ArrayList<Geom.Point> p = new ArrayList<Geom.Point>(1);
                    p.add(center(idx, w));
                    out.add(p);
                } else if (deg != 2) {
                    int[] ncopy = new int[deg];
                    System.arraycopy(nb, 0, ncopy, 0, deg);
                    for (int k = 0; k < deg; k++) {
                        int first = ncopy[k];
                        if (used[edgeIndex(idx, first, w)]) continue;
                        out.add(walk(sk, w, h, idx, first, used));
                    }
                }
            }
        }
        // Remaining edges belong to closed loops where every pixel has degree 2.
        for (int y = minY; y <= maxY; y++) {
            int row = y * w;
            for (int x = minX; x <= maxX; x++) {
                int idx = row + x;
                if (sk[idx] == 0) continue;
                int deg = neighbors(sk, w, h, idx, nb);
                if (deg != 2) continue;
                boolean anyUnused = false;
                for (int k = 0; k < deg; k++) {
                    if (!used[edgeIndex(idx, nb[k], w)]) { anyUnused = true; break; }
                }
                if (!anyUnused) continue;
                out.add(walk(sk, w, h, idx, -1, used));
            }
        }
        return out;
    }

    private static List<Geom.Point> walk(byte[] sk, int w, int h, int start,
            int first, boolean[] used) {
        ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>();
        int[] nb = new int[8];
        pts.add(center(start, w));
        int cur;
        if (first >= 0) {
            cur = first;
            used[edgeIndex(start, cur, w)] = true;
            pts.add(center(cur, w));
        } else {
            int deg = neighbors(sk, w, h, start, nb);
            int next = -1;
            for (int k = 0; k < deg; k++) {
                if (!used[edgeIndex(start, nb[k], w)]) { next = nb[k]; break; }
            }
            if (next < 0) return pts;
            cur = next;
            used[edgeIndex(start, cur, w)] = true;
            pts.add(center(cur, w));
        }
        int prev = start;
        int guard = 0;
        while (guard++ < MAX_PIXELS) {
            if (cur == start) break;
            int deg = neighbors(sk, w, h, cur, nb);
            if (deg != 2) break;
            int next = -1;
            for (int k = 0; k < deg; k++) {
                int cand = nb[k];
                if (cand == prev) continue;
                if (used[edgeIndex(cur, cand, w)]) continue;
                next = cand;
                break;
            }
            if (next < 0) break;
            used[edgeIndex(cur, next, w)] = true;
            pts.add(center(next, w));
            prev = cur;
            cur = next;
        }
        return pts;
    }

    private static Geom.Point center(int idx, int w) {
        int x = idx % w;
        int y = idx / w;
        return new Geom.Point(x + 0.5f, y + 0.5f);
    }

    private static List<Geom.Point> simplify(List<Geom.Point> pts, double epsilon) {
        int n = pts.size();
        if (n <= 2) return new ArrayList<Geom.Point>(pts);
        boolean[] keep = new boolean[n];
        keep[0] = true;
        keep[n - 1] = true;
        ArrayDeque<int[]> stack = new ArrayDeque<int[]>();
        stack.push(new int[]{0, n - 1});
        while (!stack.isEmpty()) {
            int[] seg = stack.pop();
            int s = seg[0], e = seg[1];
            if (e <= s + 1) continue;
            Geom.Point a = pts.get(s), b = pts.get(e);
            double maxDist = -1.0;
            int maxIdx = -1;
            for (int i = s + 1; i < e; i++) {
                double d = pointSegmentDistance(pts.get(i), a, b);
                if (d > maxDist) { maxDist = d; maxIdx = i; }
            }
            if (maxDist > epsilon && maxIdx > s) {
                keep[maxIdx] = true;
                stack.push(new int[]{s, maxIdx});
                stack.push(new int[]{maxIdx, e});
            }
        }
        ArrayList<Geom.Point> out = new ArrayList<Geom.Point>();
        for (int i = 0; i < n; i++) if (keep[i]) out.add(pts.get(i));
        return out;
    }

    private static double pointSegmentDistance(Geom.Point p, Geom.Point a, Geom.Point b) {
        double dx = b.x - a.x;
        double dy = b.y - a.y;
        double len2 = dx * dx + dy * dy;
        double t = len2 <= 1e-12 ? 0.0 : ((p.x - a.x) * dx + (p.y - a.y) * dy) / len2;
        if (t < 0.0) t = 0.0;
        else if (t > 1.0) t = 1.0;
        double qx = a.x + t * dx;
        double qy = a.y + t * dy;
        return Math.hypot(p.x - qx, p.y - qy);
    }
}
