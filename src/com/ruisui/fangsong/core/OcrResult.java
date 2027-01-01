package com.ruisui.fangsong.core;

/**
 * Raw PP-OCRv5 CTC decode result. The per-character arrays are aligned with the
 * decoded tokens: probability of the emitted token, probability margin over the
 * runner-up token, the CTC time-step interval normalized to [0,1] width, and
 * optional top-3 non-blank single-character CTC alternatives per emitted slot.
 */
public final class OcrResult {
    public static final int TOP_K = 3;

    public final String text;
    public final float confidence;
    public final float[] charConfidence;
    public final float[] charMargin;
    public final float[] charStartX;
    public final float[] charEndX;
    public final char[] topKChars;
    public final float[] topKProbs;

    public OcrResult(String text, float confidence, float[] charConfidence,
            float[] charStartX, float[] charEndX) {
        this(text, confidence, charConfidence, null, charStartX, charEndX, null, null);
    }

    public OcrResult(String text, float confidence, float[] charConfidence, float[] charMargin,
            float[] charStartX, float[] charEndX) {
        this(text, confidence, charConfidence, charMargin, charStartX, charEndX, null, null);
    }

    public OcrResult(String text, float confidence, float[] charConfidence, float[] charMargin,
            float[] charStartX, float[] charEndX, char[] topKChars, float[] topKProbs) {
        this.text = text == null ? "" : text;
        this.confidence = confidence;
        this.charConfidence = charConfidence == null ? new float[0] : charConfidence.clone();
        this.charMargin = charMargin == null ? new float[0] : charMargin.clone();
        this.charStartX = charStartX == null ? new float[0] : charStartX.clone();
        this.charEndX = charEndX == null ? new float[0] : charEndX.clone();
        int expectedTopK = this.text.length() * TOP_K;
        if (topKChars != null && topKProbs != null
                && topKChars.length == expectedTopK && topKProbs.length == expectedTopK) {
            this.topKChars = topKChars.clone();
            this.topKProbs = topKProbs.clone();
        } else {
            this.topKChars = new char[0];
            this.topKProbs = new float[0];
        }
    }

    public boolean hasTopK() {
        int expected = text.length() * TOP_K;
        return expected > 0 && topKChars.length == expected && topKProbs.length == expected;
    }

    public char topKChar(int charIndex, int k) {
        if (k < 0 || k >= TOP_K) return '\0';
        int idx = charIndex * TOP_K + k;
        if (idx < 0 || idx >= topKChars.length) return '\0';
        return topKChars[idx];
    }

    public float topKProb(int charIndex, int k) {
        if (k < 0 || k >= TOP_K) return 0f;
        int idx = charIndex * TOP_K + k;
        if (idx < 0 || idx >= topKProbs.length) return 0f;
        return topKProbs[idx];
    }

    public static OcrResult empty() {
        return new OcrResult("", 0f, new float[0], new float[0], new float[0], new float[0],
                new char[0], new float[0]);
    }
}
