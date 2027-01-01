package com.ruisui.fangsong.core;

import java.nio.FloatBuffer;
import java.util.List;

/**
 * Greedy CTC decoder matching PaddleOCR's CTCLabelDecode:
 * collapse consecutive equal labels, drop blank (index 0), map the last class
 * to ASCII space. For each emitted token it records the peak probability, the
 * margin over the runner-up token at that peak frame, and the time-step
 * interval (normalized to [0,1]) so later stages can judge each character
 * independently instead of trusting one whole-line number.
 */
public final class OcrCtcDecoder {
    private OcrCtcDecoder() {}

    public static OcrResult decode(float[] logits, int timeSteps, int classes,
            List<String> dict) {
        if (logits == null || dict == null || dict.isEmpty()
                || timeSteps <= 0 || timeSteps > OcrProtocol.MAX_TIME_STEPS
                || classes <= 0 || classes != dict.size() + 2) {
            throw new IllegalArgumentException("invalid ctc logits shape");
        }
        long expected = (long) timeSteps * (long) classes;
        if (expected <= 0 || expected > Integer.MAX_VALUE || logits.length != expected) {
            throw new IllegalArgumentException("invalid ctc logits shape");
        }
        DecoderState state = new DecoderState(timeSteps, dict);
        for (int t = 0; t < timeSteps; t++) {
            state.step(logits, t * classes, classes, t);
        }
        return state.finish();
    }

    public static OcrResult decode(FloatBuffer logits, int timeSteps, int classes,
            List<String> dict) {
        if (logits == null || dict == null || dict.isEmpty()
                || timeSteps <= 0 || timeSteps > OcrProtocol.MAX_TIME_STEPS
                || classes <= 0 || classes != dict.size() + 2) {
            throw new IllegalArgumentException("invalid ctc logits shape");
        }
        long expected = (long) timeSteps * (long) classes;
        if (expected <= 0 || expected > Integer.MAX_VALUE || logits.remaining() < expected) {
            throw new IllegalArgumentException("invalid ctc logits shape");
        }
        FloatBuffer cursor = logits.duplicate();
        float[] frame = new float[classes];
        DecoderState state = new DecoderState(timeSteps, dict);
        for (int t = 0; t < timeSteps; t++) {
            cursor.get(frame, 0, classes);
            state.step(frame, 0, classes, t);
        }
        return state.finish();
    }

    /**
     * Reusable-buffer overload of {@link #decode(FloatBuffer, int, int, List)}
     * that avoids reallocating the per-call {@code float[classes]} frame buffer.
     */
    public static OcrResult decode(FloatBuffer logits, int timeSteps, int classes,
            List<String> dict, OcrScratchBuffer scratch) {
        if (scratch == null) {
            throw new IllegalArgumentException("null scratch buffer");
        }
        if (logits == null || dict == null || dict.isEmpty()
                || timeSteps <= 0 || timeSteps > OcrProtocol.MAX_TIME_STEPS
                || classes <= 0 || classes != dict.size() + 2) {
            throw new IllegalArgumentException("invalid ctc logits shape");
        }
        long expected = (long) timeSteps * (long) classes;
        if (expected <= 0 || expected > Integer.MAX_VALUE || logits.remaining() < expected) {
            throw new IllegalArgumentException("invalid ctc logits shape");
        }
        FloatBuffer cursor = logits.duplicate();
        float[] frame = scratch.ctcFrame(classes);
        DecoderState state = new DecoderState(timeSteps, dict);
        for (int t = 0; t < timeSteps; t++) {
            cursor.get(frame, 0, classes);
            state.step(frame, 0, classes, t);
        }
        return state.finish();
    }

    private static final class DecoderState {
        private final int timeSteps;
        private final List<String> dict;
        private final float[] charConf;
        private final float[] charMargin;
        private final float[] charStart;
        private final float[] charEnd;
        private final StringBuilder text = new StringBuilder();
        private int out = 0;
        private int prevLabel = -1;
        private float sumConf = 0f;

        DecoderState(int timeSteps, List<String> dict) {
            this.timeSteps = timeSteps;
            this.dict = dict;
            this.charConf = new float[timeSteps];
            this.charMargin = new float[timeSteps];
            this.charStart = new float[timeSteps];
            this.charEnd = new float[timeSteps];
        }

        void step(float[] frame, int base, int classes, int t) {
            int best = 0;
            float bestProb = Float.NEGATIVE_INFINITY;
            float secondProb = Float.NEGATIVE_INFINITY;
            boolean found = false;
            for (int c = 0; c < classes; c++) {
                float v = frame[base + c];
                if (!Geom.finite(v)) continue;
                if (!found || v > bestProb) {
                    secondProb = found ? bestProb : Float.NEGATIVE_INFINITY;
                    found = true;
                    bestProb = v;
                    best = c;
                } else if (v > secondProb) {
                    secondProb = v;
                }
            }
            if (!found) best = 0;
            if (best == prevLabel) {
                if (best != 0 && out > 0) charEnd[out - 1] = (t + 1f) / timeSteps;
                return;
            }
            prevLabel = best;
            if (best == 0) return;
            String token;
            if (best <= dict.size()) token = dict.get(best - 1);
            else token = " ";
            if (token == null || token.isEmpty()) return;
            // The per-character arrays are indexed by Java char; a token that
            // is not exactly one char (dict emoji/surrogate pair) cannot be
            // aligned and would make text.length() disagree with the arrays.
            if (token.length() != 1) return;
            if (out >= OcrProtocol.MAX_TEXT_CHARS) {
                throw new IllegalArgumentException("ctc output too long");
            }
            text.append(token);
            charConf[out] = bestProb;
            charMargin[out] = secondProb == Float.NEGATIVE_INFINITY
                    ? 1f : bestProb - secondProb;
            charStart[out] = t / (float) timeSteps;
            charEnd[out] = (t + 1f) / timeSteps;
            sumConf += bestProb;
            out++;
        }

        OcrResult finish() {
            float confidence = out == 0 ? 0f : sumConf / out;
            return new OcrResult(text.toString(), confidence,
                    trim(charConf, out), trim(charMargin, out),
                    trim(charStart, out), trim(charEnd, out));
        }
    }

    private static float[] trim(float[] src, int n) {
        float[] dst = new float[n];
        System.arraycopy(src, 0, dst, 0, n);
        return dst;
    }
}
