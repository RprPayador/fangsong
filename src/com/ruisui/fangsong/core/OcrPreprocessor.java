package com.ruisui.fangsong.core;

import java.nio.FloatBuffer;

/**
 * Pure-Java preprocessing shared by the :ocr process and host verification.
 * Separable triangle-filter downscale to height 48 (the same antialiased
 * resampling PIL uses in the offline sample evaluation), grayscale normalized
 * to [-1,1], then white-padded on the right to a multiple of
 * {@link OcrProtocol#INPUT_WIDTH_PAD}. Output layout is [1,3,48,W] BGR/CHW
 * (channels identical for a gray source).
 *
 * The right-side white padding is required by the PP-OCRv5 Mobile ONNX graph:
 * feeding an unpadded narrow tensor changes the receptive-field alignment and
 * loses accuracy (real "卢玉倩" third character confidence 0.594 -> 0.99).
 */
public final class OcrPreprocessor {
    private OcrPreprocessor() {}

    public static int resizedWidth(int width, int height) {
        if (width <= 0 || height <= 0
                || width > OcrProtocol.MAX_IMAGE_WIDTH
                || height > OcrProtocol.MAX_IMAGE_HEIGHT) {
            throw new IllegalArgumentException("invalid image size");
        }
        int w = Math.max(1, Math.round(width * (float) OcrProtocol.INPUT_HEIGHT / height));
        return Math.min(w, OcrProtocol.MAX_MODEL_WIDTH);
    }

    /** Rendered width including right-side white padding, capped by the model limit. */
    public static int paddedWidth(int resizedW) {
        if (resizedW <= 0) throw new IllegalArgumentException("invalid resized width");
        int pad = OcrProtocol.INPUT_WIDTH_PAD;
        int padded = ((resizedW + pad - 1) / pad) * pad;
        return Math.min(Math.max(padded, resizedW), OcrProtocol.MAX_MODEL_WIDTH);
    }

    /**
     * Exact tensor shape for a line whose resized (unpadded) width is
     * {@code resizedW}. The last dimension is the *padded* width that
     * {@link #preprocess} actually fills; passing the unpadded width to the
     * runtime creates a tensor whose element count does not match the buffer
     * and fails every request.
     */
    public static long[] inputShape(int resizedW) {
        return new long[]{1L, 3L, OcrProtocol.INPUT_HEIGHT, paddedWidth(resizedW)};
    }

    /** Number of floats {@link #preprocess(byte[], int, int, int)} returns. */
    public static int inputElementCount(int resizedW) {
        return 3 * OcrProtocol.INPUT_HEIGHT * paddedWidth(resizedW);
    }

    public static float[] preprocess(byte[] gray, int width, int height) {
        return preprocess(gray, width, height, resizedWidth(width, height));
    }

    public static float[] preprocess(byte[] gray, int width, int height, int resizedW) {
        if (gray == null || width <= 0 || height <= 0
                || width > OcrProtocol.MAX_IMAGE_WIDTH
                || height > OcrProtocol.MAX_IMAGE_HEIGHT
                || resizedW <= 0 || resizedW > OcrProtocol.MAX_MODEL_WIDTH) {
            throw new IllegalArgumentException("invalid preprocess input");
        }
        long expectedBytes = (long) width * (long) height;
        if (expectedBytes > OcrProtocol.MAX_IMAGE_BYTES || gray.length != expectedBytes) {
            throw new IllegalArgumentException("invalid preprocess input");
        }
        int outH = OcrProtocol.INPUT_HEIGHT;
        int paddedW = paddedWidth(resizedW);
        // Horizontal pass: [height][resizedW] float luminance 0..255.
        float[] horiz = new float[height * resizedW];
        float scaleX = width / (float) resizedW;
        float supportX = scaleX > 1f ? scaleX : 1f;
        for (int y = 0; y < height; y++) {
            int row = y * width;
            for (int x = 0; x < resizedW; x++) {
                float center = (x + 0.5f) * scaleX;
                int xmin = (int) (center - supportX + 0.5f);
                int xmax = (int) (center + supportX + 0.5f);
                if (xmin < 0) xmin = 0;
                if (xmax > width) xmax = width;
                float sum = 0f, wsum = 0f;
                for (int xi = xmin; xi < xmax; xi++) {
                    float w = 1f - Math.abs((xi + 0.5f - center) / supportX);
                    if (w <= 0f) continue;
                    sum += (gray[row + xi] & 0xff) * w;
                    wsum += w;
                }
                horiz[y * resizedW + x] = wsum > 0f ? sum / wsum : 0f;
            }
        }
        int plane = outH * paddedW;
        float[] out = new float[3 * plane];
        // White (255) padding normalizes to +1.
        float padNorm = 255f / 127.5f - 1f;
        for (int i = 0; i < out.length; i++) out[i] = padNorm;
        float scaleY = height / (float) outH;
        float supportY = scaleY > 1f ? scaleY : 1f;
        for (int y = 0; y < outH; y++) {
            float center = (y + 0.5f) * scaleY;
            int ymin = (int) (center - supportY + 0.5f);
            int ymax = (int) (center + supportY + 0.5f);
            if (ymin < 0) ymin = 0;
            if (ymax > height) ymax = height;
            int rowBase = y * paddedW;
            for (int x = 0; x < resizedW; x++) {
                float sum = 0f, wsum = 0f;
                for (int yi = ymin; yi < ymax; yi++) {
                    float w = 1f - Math.abs((yi + 0.5f - center) / supportY);
                    if (w <= 0f) continue;
                    sum += horiz[yi * resizedW + x] * w;
                    wsum += w;
                }
                float v = wsum > 0f ? sum / wsum : 255f;
                float norm = v / 127.5f - 1f; // white(255)->1, black(0)->-1
                int idx = rowBase + x;
                out[idx] = norm;
                out[plane + idx] = norm;
                out[2 * plane + idx] = norm;
            }
        }
        return out;
    }

    public static FloatBuffer preprocess(byte[] gray, int width, int height,
            OcrScratchBuffer scratch) {
        return preprocess(gray, width, height, resizedWidth(width, height), scratch);
    }

    /**
     * Reusable-buffer overload writing directly into a native-order direct
     * FloatBuffer so ONNX Runtime can consume it without copying.
     */
    public static FloatBuffer preprocess(byte[] gray, int width, int height, int resizedW,
            OcrScratchBuffer scratch) {
        if (scratch == null) {
            throw new IllegalArgumentException("null scratch buffer");
        }
        if (gray == null || width <= 0 || height <= 0
                || width > OcrProtocol.MAX_IMAGE_WIDTH
                || height > OcrProtocol.MAX_IMAGE_HEIGHT
                || resizedW <= 0 || resizedW > OcrProtocol.MAX_MODEL_WIDTH) {
            throw new IllegalArgumentException("invalid preprocess input");
        }
        long expectedBytes = (long) width * (long) height;
        if (expectedBytes > OcrProtocol.MAX_IMAGE_BYTES || gray.length != expectedBytes) {
            throw new IllegalArgumentException("invalid preprocess input");
        }
        int outH = OcrProtocol.INPUT_HEIGHT;
        int paddedW = paddedWidth(resizedW);
        // Horizontal pass into reusable scratch buffer: [height][resizedW].
        float[] horiz = scratch.horiz(height * resizedW);
        float scaleX = width / (float) resizedW;
        float supportX = scaleX > 1f ? scaleX : 1f;
        for (int y = 0; y < height; y++) {
            int row = y * width;
            for (int x = 0; x < resizedW; x++) {
                float center = (x + 0.5f) * scaleX;
                int xmin = (int) (center - supportX + 0.5f);
                int xmax = (int) (center + supportX + 0.5f);
                if (xmin < 0) xmin = 0;
                if (xmax > width) xmax = width;
                float sum = 0f, wsum = 0f;
                for (int xi = xmin; xi < xmax; xi++) {
                    float w = 1f - Math.abs((xi + 0.5f - center) / supportX);
                    if (w <= 0f) continue;
                    sum += (gray[row + xi] & 0xff) * w;
                    wsum += w;
                }
                horiz[y * resizedW + x] = wsum > 0f ? sum / wsum : 0f;
            }
        }
        int plane = outH * paddedW;
        int totalElements = 3 * plane;
        FloatBuffer out = scratch.directInput(totalElements);
        // White (255) padding normalizes to +1.
        float padNorm = 255f / 127.5f - 1f;
        float scaleY = height / (float) outH;
        float supportY = scaleY > 1f ? scaleY : 1f;
        for (int y = 0; y < outH; y++) {
            float center = (y + 0.5f) * scaleY;
            int ymin = (int) (center - supportY + 0.5f);
            int ymax = (int) (center + supportY + 0.5f);
            if (ymin < 0) ymin = 0;
            if (ymax > height) ymax = height;
            int rowBase = y * paddedW;
            for (int x = 0; x < resizedW; x++) {
                float sum = 0f, wsum = 0f;
                for (int yi = ymin; yi < ymax; yi++) {
                    float w = 1f - Math.abs((yi + 0.5f - center) / supportY);
                    if (w <= 0f) continue;
                    sum += horiz[yi * resizedW + x] * w;
                    wsum += w;
                }
                float v = wsum > 0f ? sum / wsum : 255f;
                float norm = v / 127.5f - 1f; // white(255)->1, black(0)->-1
                int idx = rowBase + x;
                out.put(idx, norm);
                out.put(plane + idx, norm);
                out.put(2 * plane + idx, norm);
            }
            for (int x = resizedW; x < paddedW; x++) {
                int idx = rowBase + x;
                out.put(idx, padNorm);
                out.put(plane + idx, padNorm);
                out.put(2 * plane + idx, padNorm);
            }
        }
        out.position(0);
        out.limit(totalElements);
        return out;
    }
}
