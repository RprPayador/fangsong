package com.ruisui.fangsong.core;

import java.nio.FloatBuffer;
import java.util.List;

/**
 * Greedy CTC decoder matching PaddleOCR's CTCLabelDecode:
 * collapse consecutive equal labels, drop blank (index 0), map the last class
 * to ASCII space. For each emitted token it records the probability, the margin
 * over the runner-up token, the time-step interval normalized to [0,1], and
 * the top-3 non-blank single-character CTC alternatives at the peak frame of
 * that emitted slot.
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
        private final char[] topKChars;
        private final float[] topKProbs;
        private final float[] peakTop1Prob;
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
            this.topKChars = new char[timeSteps * OcrResult.TOP_K];
            this.topKProbs = new float[timeSteps * OcrResult.TOP_K];
            this.peakTop1Prob = new float[timeSteps];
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
                if (best != 0 && out > 0) {
                    charEnd[out - 1] = (t + 1f) / timeSteps;
                    if (bestProb > peakTop1Prob[out - 1]) {
                        char emitted = text.charAt(out - 1);
                        peakTop1Prob[out - 1] = bestProb;
                        fillTopK(out - 1, emitted, best, bestProb, frame, base, classes);
                    }
                }
                return;
            }
            prevLabel = best;
            if (best == 0) return;
            char ch = resolveSingleChar(best);
            if (ch == '\0') return;
            if (out >= OcrProtocol.MAX_TEXT_CHARS) {
                throw new IllegalArgumentException("ctc output too long");
            }
            text.append(ch);
            charConf[out] = bestProb;
            charMargin[out] = secondProb == Float.NEGATIVE_INFINITY
                    ? 1f : bestProb - secondProb;
            charStart[out] = t / (float) timeSteps;
            charEnd[out] = (t + 1f) / timeSteps;
            peakTop1Prob[out] = bestProb;
            fillTopK(out, ch, best, bestProb, frame, base, classes);
            sumConf += bestProb;
            out++;
        }

        private char resolveSingleChar(int classIdx) {
            if (classIdx <= 0) return '\0';
            String token = classIdx <= dict.size() ? dict.get(classIdx - 1) : " ";
            // The per-character arrays are indexed by Java char; a token that
            // is not exactly one char (dict emoji/surrogate pair) cannot be
            // aligned and would make text.length() disagree with the arrays.
            if (token == null || token.length() != 1) return '\0';
            return token.charAt(0);
        }

        private void fillTopK(int slot, char bestChar, int bestIdx, float bestProb,
                float[] frame, int base, int classes) {
            int kBase = slot * OcrResult.TOP_K;
            topKChars[kBase] = bestChar;
            topKProbs[kBase] = Geom.finite(bestProb) ? bestProb : 0f;

            char secondChar = '\0';
            float secondP = Float.NEGATIVE_INFINITY;
            char thirdChar = '\0';
            float thirdP = Float.NEGATIVE_INFINITY;
            for (int c = 1; c < classes; c++) {
                if (c == bestIdx) continue;
                float v = frame[base + c];
                if (!Geom.finite(v)) continue;
                if (v > secondP) {
                    char cand = resolveSingleChar(c);
                    if (cand == '\0' || cand == bestChar) continue;
                    thirdChar = secondChar;
                    thirdP = secondP;
                    secondChar = cand;
                    secondP = v;
                } else if (v > thirdP) {
                    char cand = resolveSingleChar(c);
                    if (cand == '\0' || cand == bestChar || cand == secondChar) continue;
                    thirdChar = cand;
                    thirdP = v;
                }
            }
            topKChars[kBase + 1] = secondChar;
            topKProbs[kBase + 1] = secondChar != '\0' ? secondP : 0f;
            topKChars[kBase + 2] = thirdChar;
            topKProbs[kBase + 2] = thirdChar != '\0' ? thirdP : 0f;
        }

        OcrResult finish() {
            float confidence = out == 0 ? 0f : sumConf / out;
            return new OcrResult(text.toString(), confidence,
                    trimFloat(charConf, out), trimFloat(charMargin, out),
                    trimFloat(charStart, out), trimFloat(charEnd, out),
                    trimChar(topKChars, out * OcrResult.TOP_K),
                    trimFloat(topKProbs, out * OcrResult.TOP_K));
        }
    }

    private static float[] trimFloat(float[] src, int n) {
        float[] dst = new float[n];
        System.arraycopy(src, 0, dst, 0, n);
        return dst;
    }

    private static char[] trimChar(char[] src, int n) {
        char[] dst = new char[n];
        System.arraycopy(src, 0, dst, 0, n);
        return dst;
    }
}
