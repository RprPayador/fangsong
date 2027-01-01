package com.ruisui.fangsong.core;

/**
 * Pluggable offline masked language model interface used by
 * {@link SentenceCandidateRescorer}. Pure Java so host tests can inject a
 * deterministic scorer while Android {@code :ocr} backs it with {@code LmEngine}.
 */
public interface MaskedLmScorer {
    /**
     * Computes contextual {@code [MASK]} log-probabilities for each target
     * visible character position in {@code visibleText}.
     *
     * @param visibleText non-whitespace sentence string
     * @param maskedPositions 0-based indices into {@code visibleText}
     * @param candidatesPerPosition candidate characters at each masked position
     * @return log-probabilities matching {@code candidatesPerPosition[p][c]}, or
     *         {@code null} when the LM is unavailable/not-ready (never throws to
     *         block conversion)
     */
    float[][] scoreMaskedPositions(
            String visibleText,
            int[] maskedPositions,
            char[][] candidatesPerPosition) throws Exception;
}
