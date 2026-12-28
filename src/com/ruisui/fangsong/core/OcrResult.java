package com.ruisui.fangsong.core;

/**
 * Raw PP-OCRv5 CTC decode result. The per-character arrays are aligned with the
 * decoded tokens: probability of the emitted token, probability margin over the
 * runner-up token, and the CTC time-step interval normalized to [0,1] width.
 */
public final class OcrResult {
    public final String text;
    public final float confidence;
    public final float[] charConfidence;
    public final float[] charMargin;
    public final float[] charStartX;
    public final float[] charEndX;

    public OcrResult(String text, float confidence, float[] charConfidence,
            float[] charStartX, float[] charEndX) {
        this(text, confidence, charConfidence, null, charStartX, charEndX);
    }

    public OcrResult(String text, float confidence, float[] charConfidence, float[] charMargin,
            float[] charStartX, float[] charEndX) {
        this.text = text == null ? "" : text;
        this.confidence = confidence;
        this.charConfidence = charConfidence == null ? new float[0] : charConfidence.clone();
        this.charMargin = charMargin == null ? new float[0] : charMargin.clone();
        this.charStartX = charStartX == null ? new float[0] : charStartX.clone();
        this.charEndX = charEndX == null ? new float[0] : charEndX.clone();
    }

    public static OcrResult empty() {
        return new OcrResult("", 0f, new float[0], new float[0], new float[0], new float[0]);
    }
}
