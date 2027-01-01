package com.ruisui.fangsong.core;

import java.util.List;

/**
 * Converter text-refinement hook: renders the candidate strokes in the Notes
 * process into a bounded line image, asks the :ocr process for PP-OCRv5 text
 * through the narrow OcrClient interface, then safely merges it with HWR's
 * per-character stroke mapping. Every failure returns the original HWR result.
 */
public final class OcrTextRefiner<T> implements Converter.TextRefiner<T> {
    public interface Listener {
        void onOcrResult(boolean applied, String reason, int changed, long elapsedMs);

        /**
         * Bounded whole-line spatial fallback outcome. Category is a stable
         * ASCII reason (accepted or rejection class), never recognized text.
         */
        default void onOcrSpatialFallback(boolean accepted, String category, int chars) {}
    }

    private final OcrClient client;
    private final Listener listener;
    private final long timeoutMs;

    public OcrTextRefiner(OcrClient client, Listener listener) {
        this(client, listener, OcrProtocol.REQUEST_TIMEOUT_MS);
    }

    public OcrTextRefiner(OcrClient client, Listener listener, long timeoutMs) {
        this.client = client;
        this.listener = listener;
        this.timeoutMs = timeoutMs > 0 ? timeoutMs : OcrProtocol.REQUEST_TIMEOUT_MS;
    }

    @Override
    public Converter.Recognition refine(List<T> strokes, List<List<Geom.Point>> points,
            Converter.Recognition hwr) {
        if (hwr == null || hwr.text == null || hwr.text.length() == 0) return hwr;
        if (client == null) {
            report(false, "no_client", 0, 0L);
            return hwr;
        }
        // Single-line 48px OCR must never run on multi-row selections; per-row
        // line conversion invokes refine() cleanly on each single spatial row.
        if (points != null && SelectionMath.spatialRows(points) > 1) {
            report(false, "multi_row_skipped", 0, 0L);
            return hwr;
        }
        long t0 = System.nanoTime();
        LineImage image;
        try {
            image = OcrLineRenderer.render(points);
        } catch (Throwable t) {
            image = null;
        }
        if (image == null) {
            report(false, "render_failed", 0, elapsed(t0));
            return hwr;
        }
        OcrResponse response;
        try {
            response = client.recognize(image, timeoutMs);
        } catch (Throwable t) {
            report(false, "ocr_exception", 0, elapsed(t0));
            return hwr;
        }
        OcrTextAligner.Result result;
        try {
            result = OcrTextAligner.align(hwr, points, response, image);
        } catch (Throwable t) {
            report(false, "align_exception", 0, elapsed(t0));
            return hwr;
        }
        report(result.applied, result.reason, result.changed, elapsed(t0));
        if (result.fallbackAttempted) reportFallback(result, elapsed(t0));
        return result.recognition == null ? hwr : result.recognition;
    }

    private void reportFallback(OcrTextAligner.Result result, long elapsedMs) {
        if (listener == null) return;
        try {
            listener.onOcrSpatialFallback(result.fallbackAccepted,
                    result.fallbackCategory == null ? "" : result.fallbackCategory,
                    result.applied ? result.changed : 0);
        } catch (Throwable ignored) {}
    }

    private void report(boolean applied, String reason, int changed, long elapsedMs) {
        if (listener == null) return;
        try {
            listener.onOcrResult(applied, reason == null ? "" : reason, changed, elapsedMs);
        } catch (Throwable ignored) {}
    }

    private static long elapsed(long t0) {
        return (System.nanoTime() - t0) / 1000000L;
    }
}
