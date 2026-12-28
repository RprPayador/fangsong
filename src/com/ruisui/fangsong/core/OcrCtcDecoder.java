package com.ruisui.fangsong.core;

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
                || classes != dict.size() + 2
                || (long) timeSteps * (long) classes != logits.length) {
            throw new IllegalArgumentException("invalid ctc logits shape");
        }
        float[] charConf = new float[timeSteps];
        float[] charMargin = new float[timeSteps];
        float[] charStart = new float[timeSteps];
        float[] charEnd = new float[timeSteps];
        StringBuilder text = new StringBuilder();
        int out = 0;
        int prevLabel = -1;
        float sumConf = 0f;
        for (int t = 0; t < timeSteps; t++) {
            int base = t * classes;
            int best = 0;
            float bestProb = Float.NEGATIVE_INFINITY;
            float secondProb = Float.NEGATIVE_INFINITY;
            boolean found = false;
            for (int c = 0; c < classes; c++) {
                float v = logits[base + c];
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
                continue;
            }
            prevLabel = best;
            if (best == 0) continue;
            String token;
            if (best <= dict.size()) token = dict.get(best - 1);
            else token = " ";
            if (token == null || token.isEmpty()) continue;
            // The per-character arrays are indexed by Java char; a token that
            // is not exactly one char (dict emoji/surrogate pair) cannot be
            // aligned and would make text.length() disagree with the arrays.
            if (token.length() != 1) continue;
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
        float confidence = out == 0 ? 0f : sumConf / out;
        return new OcrResult(text.toString(), confidence,
                trim(charConf, out), trim(charMargin, out),
                trim(charStart, out), trim(charEnd, out));
    }

    private static float[] trim(float[] src, int n) {
        float[] dst = new float[n];
        System.arraycopy(src, 0, dst, 0, n);
        return dst;
    }
}
