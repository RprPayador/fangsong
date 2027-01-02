package com.ruisui.fangsong.core;

import java.util.Collections;
import java.util.List;

/**
 * Pluggable offline masked language model interface used by
 * {@link SentenceCandidateRescorer}. Pure Java so host tests can inject a
 * deterministic scorer while Android {@code :ocr} backs it with {@code LmEngine}.
 */
public interface MaskedLmScorer {
    /** High-confidence single-character semantic spelling correction proposal. */
    final class CscProposal {
        public final int position;
        public final char proposedChar;
        public final float proposedProb;
        public final float origProb;

        public CscProposal(int position, char proposedChar, float proposedProb, float origProb) {
            this.position = position;
            this.proposedChar = proposedChar;
            this.proposedProb = proposedProb;
            this.origProb = origProb;
        }
    }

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

    /**
     * Computes joint {@code [MASK][MASK]} contextual log-probabilities for
     * adjacent ambiguous character pairs {@code (pairStarts[k], pairStarts[k]+1)}
     * so 2-character errors (where each single mask is blinded by its broken
     * neighbour) are scored fairly under the same masked context.
     *
     * @return {@code float[P][2][]} where {@code [k][0][c]} scores
     *         {@code candsAtFirst[k][c]} and {@code [k][1][c]} scores
     *         {@code candsAtSecond[k][c]}, or {@code null} when unsupported/unavailable
     */
    default float[][][] scoreJointMaskedPairs(
            String visibleText,
            int[] pairStarts,
            char[][] candsAtFirst,
            char[][] candsAtSecond) throws Exception {
        return null;
    }

    /**
     * Runs one unmasked {@code MacBERT4CSC} forward pass to propose strictly
     * high-confidence CJK fixes at lexicon-broken singleton positions. Returned
     * proposals are still validated by lexicon segmentation and compete against
     * the HWR absent penalty inside {@link SentenceCandidateRescorer}.
     */
    default List<CscProposal> proposeSemanticFixes(
            String visibleText,
            int[] suspectPositions) throws Exception {
        return Collections.emptyList();
    }
}
