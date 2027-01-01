package com.ruisui.fangsong.core;

import java.util.List;

/**
 * Pure-Java bounded line renderer used by the Notes process before IPC.
 *
 * Geometry matters for accuracy: PP-OCRv5 Mobile was evaluated on ink-cropped
 * lines, so the rendered canvas keeps only a thin margin around the ink
 * (default 6px vertical, 12px horizontal). An earlier version placed 100px ink
 * on a 132px canvas with 16px margins; after the mandatory resize to 48px the
 * glyphs occupied only ~76% of the height and the real "卢玉倩" sample dropped
 * from 0.98 to 0.668 confidence. See docs/FEATURES_V116.md section 5.
 * No Android framework is required here.
 */
public final class OcrLineRenderer {
    private static final long MAX_PIXEL_WORK = 6000000L;
    public static final float MIN_CANVAS_RADIUS = 2.0f;
    public static final float MAX_CANVAS_RADIUS = 2.8f;

    private OcrLineRenderer() {}

    /**
     * Normalizes the canvas-space stroke radius so small cursive writing does
     * not turn into fused black ink blobs at 48px OCR height and oversized
     * writing does not fade out to hairlines.
     */
    public static float normalizedCanvasRadius(float scale, float targetInkHeight,
            float renderedInkHeight) {
        float scaleFactor = targetInkHeight / OcrProtocol.TARGET_INK_HEIGHT;
        float heightFactor = targetInkHeight > 0f
                ? Math.max(0.25f, Math.min(1f, renderedInkHeight / targetInkHeight))
                : 1f;
        float minR = Math.max(0.8f, MIN_CANVAS_RADIUS * scaleFactor * heightFactor);
        float maxR = Math.max(minR, MAX_CANVAS_RADIUS * scaleFactor * heightFactor);
        float raw = (OcrProtocol.PEN_WIDTH / 2f) * scale;
        if (!Geom.finite(raw)) return minR;
        if (raw < minR) return minR;
        if (raw > maxR) return maxR;
        return raw;
    }

    public static LineImage render(List<List<Geom.Point>> strokes) {
        return render(strokes, OcrProtocol.TARGET_INK_HEIGHT, OcrProtocol.LINE_MARGIN);
    }

    public static LineImage render(List<List<Geom.Point>> strokes, float targetInkHeight,
            int margin) {
        if (strokes == null || strokes.isEmpty()) return null;
        if (!Geom.finite(targetInkHeight) || targetInkHeight < 8f) return null;
        if (margin < 0 || margin > 64) return null;
        int strokeCount = 0;
        int pointCount = 0;
        float left = Float.POSITIVE_INFINITY, top = Float.POSITIVE_INFINITY;
        float right = Float.NEGATIVE_INFINITY, bottom = Float.NEGATIVE_INFINITY;
        for (List<Geom.Point> stroke : strokes) {
            if (stroke == null || stroke.size() < 2) continue;
            if (++strokeCount > OcrProtocol.MAX_RENDER_STROKES) return null;
            for (Geom.Point p : stroke) {
                if (!Geom.validPoint(p)) return null;
                if (++pointCount > OcrProtocol.MAX_RENDER_POINTS) return null;
                if (p.x < left) left = p.x;
                if (p.x > right) right = p.x;
                if (p.y < top) top = p.y;
                if (p.y > bottom) bottom = p.y;
            }
        }
        if (strokeCount == 0 || pointCount == 0) return null;
        float contentW = Math.max(1f, right - left);
        float contentH = Math.max(1f, bottom - top);
        float nominalRadius = (OcrProtocol.PEN_WIDTH / 2f)
                * (targetInkHeight / OcrProtocol.TARGET_INK_HEIGHT);
        float availH = Math.max(1f, targetInkHeight - 2f * nominalRadius);
        float availW = Math.max(1f,
                OcrProtocol.MAX_IMAGE_WIDTH - 2f * margin - 2f * nominalRadius);
        float scale = Math.min(availH / contentH, availW / contentW);
        if (!Geom.finite(scale) || scale <= 0f) return null;
        float renderedInkH = contentH * scale;
        float canvasRadius = normalizedCanvasRadius(scale, targetInkHeight, renderedInkH);
        if (canvasRadius > nominalRadius) {
            float adjH = Math.max(1f, targetInkHeight - 2f * canvasRadius);
            float adjW = Math.max(1f,
                    OcrProtocol.MAX_IMAGE_WIDTH - 2f * margin - 2f * canvasRadius);
            scale = Math.min(adjH / contentH, adjW / contentW);
            if (!Geom.finite(scale) || scale <= 0f) return null;
            renderedInkH = contentH * scale;
            canvasRadius = normalizedCanvasRadius(scale, targetInkHeight, renderedInkH);
        }
        int width = (int) Math.ceil(contentW * scale + 2f * margin + 2f * canvasRadius);
        int height = (int) Math.ceil(targetInkHeight + 2f * margin);
        if (width < 1) width = 1;
        if (width > OcrProtocol.MAX_IMAGE_WIDTH) width = OcrProtocol.MAX_IMAGE_WIDTH;
        if (height > OcrProtocol.MAX_IMAGE_HEIGHT) height = OcrProtocol.MAX_IMAGE_HEIGHT;
        float offsetX = margin + canvasRadius;
        float offsetY = (height - renderedInkH) / 2f;
        byte[] gray = new byte[width * height];
        for (int i = 0; i < gray.length; i++) gray[i] = (byte) 255;
        long work = 0L;
        for (List<Geom.Point> stroke : strokes) {
            if (stroke == null || stroke.size() < 2) continue;
            Geom.Point prev = stroke.get(0);
            float px = offsetX + (prev.x - left) * scale;
            float py = offsetY + (prev.y - top) * scale;
            for (int i = 1; i < stroke.size(); i++) {
                Geom.Point cur = stroke.get(i);
                float cx = offsetX + (cur.x - left) * scale;
                float cy = offsetY + (cur.y - top) * scale;
                work += drawSegment(gray, width, height, px, py, cx, cy, canvasRadius);
                if (work > MAX_PIXEL_WORK) return null;
                px = cx;
                py = cy;
            }
        }
        try {
            return new LineImage(width, height, gray, left, top, scale, offsetX);
        } catch (IllegalArgumentException bad) {
            return null;
        }
    }

    private static long drawSegment(byte[] gray, int width, int height,
            float x0, float y0, float x1, float y1, float radius) {
        if (radius < 0.5f) radius = 0.5f;
        float minX = Math.min(x0, x1) - radius - 1f;
        float maxX = Math.max(x0, x1) + radius + 1f;
        float minY = Math.min(y0, y1) - radius - 1f;
        float maxY = Math.max(y0, y1) + radius + 1f;
        int ix0 = Math.max(0, (int) Math.floor(minX));
        int ix1 = Math.min(width - 1, (int) Math.ceil(maxX));
        int iy0 = Math.max(0, (int) Math.floor(minY));
        int iy1 = Math.min(height - 1, (int) Math.ceil(maxY));
        if (ix1 < ix0 || iy1 < iy0) return 0L;
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len2 = dx * dx + dy * dy;
        long work = 0L;
        for (int y = iy0; y <= iy1; y++) {
            float py = y + 0.5f;
            int row = y * width;
            for (int x = ix0; x <= ix1; x++) {
                float px = x + 0.5f;
                float t = len2 <= 1e-6f ? 0f : ((px - x0) * dx + (py - y0) * dy) / len2;
                if (t < 0f) t = 0f;
                else if (t > 1f) t = 1f;
                float qx = x0 + t * dx;
                float qy = y0 + t * dy;
                float dist = (float) Math.sqrt((px - qx) * (px - qx) + (py - qy) * (py - qy));
                float alpha = radius + 0.5f - dist;
                work++;
                if (alpha <= 0f) continue;
                if (alpha > 1f) alpha = 1f;
                int value = (int) (255f * (1f - alpha) + 0.5f);
                int idx = row + x;
                if (value < (gray[idx] & 0xff)) gray[idx] = (byte) value;
            }
        }
        return work;
    }
}
