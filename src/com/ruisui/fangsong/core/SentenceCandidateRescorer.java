package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Strictly closed-set joint sentence candidate rescorer fusing:
 * <ul>
 *   <li>Samsung HWR N-best rank prior (anchored heavily on {@code cands[0]}),</li>
 *   <li>Auxiliary offline PP-OCRv5 top-K CTC prior (subordinate tie-breaker),</li>
 *   <li>{@link ChineseLexicon} {@code O(L^2)} whole-line segmentation bonus,</li>
 *   <li>{@code MacBERT4CSC} {@code [MASK]} contextual neural log-probabilities
 *       (floored against tail noise so proper nouns stay safe), and</li>
 *   <li>Same-page {@link PageSemanticContext} consistency bonus.</li>
 * </ul>
 * Candidate characters at every position {@code i} are strictly restricted to
 * {@code {HWR cands[0..k] ∪ OCR top-3 CTC}}, preventing open-vocabulary drift.
 */
public final class SentenceCandidateRescorer {
    public static final int MAX_CANDIDATES_PER_POS = OcrProtocol.MAX_LM_CANDIDATES_PER_POS;
    public static final int BEAM_WIDTH = 16;

    /** Minimum probability floor for MacBERT4CSC [MASK] outputs (~2x uniform 1/21128). */
    public static final float MIN_LM_PROB = 1e-4f;
    public static final float MIN_LM_LOG_PROB = (float) Math.log(MIN_LM_PROB);

    /** Fusion weights tuned to protect valid proper nouns while fixing CSC/OCR errors. */
    public static final float HWR_CAND1_PENALTY = -1.80f;
    public static final float HWR_RANK_STEP_PENALTY = -0.30f;
    public static final float HWR_ABSENT_PENALTY = -4.80f;
    public static final float OCR_WEIGHT = 0.55f;
    public static final float OCR_FLOOR_PROB = 0.01f;
    public static final float OCR_FLOOR_LOG_PROB = (float) Math.log(OCR_FLOOR_PROB);
    public static final float LEXICON_WEIGHT = 0.40f;
    public static final float LM_WEIGHT = 0.80f;
    public static final float PAGE_CONTEXT_WEIGHT = 3.50f;
    public static final float MIN_SWITCH_MARGIN = 0.40f;

    /** Minimum OCR top-K prob to enter the closed-set candidate list (top-1 always enters). */
    public static final float MIN_OCR_ALT_PROB = 0.02f;

    private SentenceCandidateRescorer() {}

    public static final class CandidateSlot {
        public final char[] chars;
        public final int[] hwrRanks;
        public final float[] ocrProbs;
        public final boolean cjk;

        public CandidateSlot(char[] chars, int[] hwrRanks, float[] ocrProbs, boolean cjk) {
            this.chars = chars;
            this.hwrRanks = hwrRanks;
            this.ocrProbs = ocrProbs;
            this.cjk = cjk;
        }

        public boolean isAmbiguous() {
            return cjk && chars.length >= 2;
        }
    }

    public static final class RescoreOutput {
        public final String text;
        public final boolean changed;
        public final boolean lmApplied;
        public final boolean lexiconApplied;
        public final float scoreDelta;
        public final int ambiguousCount;
        public final int lmScoredCount;
        public final String reason;
        public final List<String> extractedTerms;

        public RescoreOutput(String text, boolean changed, boolean lmApplied,
                boolean lexiconApplied, float scoreDelta, int ambiguousCount,
                int lmScoredCount, String reason, List<String> extractedTerms) {
            this.text = text == null ? "" : text;
            this.changed = changed;
            this.lmApplied = lmApplied;
            this.lexiconApplied = lexiconApplied;
            this.scoreDelta = scoreDelta;
            this.ambiguousCount = ambiguousCount;
            this.lmScoredCount = lmScoredCount;
            this.reason = reason == null ? "" : reason;
            this.extractedTerms = extractedTerms == null
                    ? Collections.<String>emptyList()
                    : Collections.unmodifiableList(new ArrayList<String>(extractedTerms));
        }
    }

    /**
     * Builds strictly closed-set per-position candidate slots from HWR N-best and
     * aligned PP-OCRv5 top-3 CTC output.
     */
    public static CandidateSlot[] buildSlots(String hwrVisible, String[] hwrCandidates,
            OcrResult ocr, boolean includeOcr) {
        if (hwrVisible == null || hwrVisible.isEmpty()) return new CandidateSlot[0];
        int n = hwrVisible.length();
        String[] hwrVisCands = normalizeVisibleCandidates(hwrVisible, hwrCandidates);

        String ocrVis = null;
        int[] ocrVisIdx = null;
        if (includeOcr && ocr != null && ocr.text != null && !ocr.text.isEmpty()) {
            int[] idx = visibleIndices(ocr.text);
            if (idx.length == n) {
                StringBuilder sb = new StringBuilder(n);
                for (int j = 0; j < n; j++) sb.append(ocr.text.charAt(idx[j]));
                ocrVis = sb.toString();
                ocrVisIdx = idx;
            }
        }

        CandidateSlot[] slots = new CandidateSlot[n];
        for (int j = 0; j < n; j++) {
            char hc0 = hwrVisible.charAt(j);
            if (!Converter.isCjkChar(hc0)) {
                slots[j] = new CandidateSlot(new char[]{hc0}, new int[]{0}, new float[]{0f}, false);
                continue;
            }
            char[] bufChars = new char[MAX_CANDIDATES_PER_POS];
            int[] bufRanks = new int[MAX_CANDIDATES_PER_POS];
            float[] bufOcr = new float[MAX_CANDIDATES_PER_POS];
            int count = 0;

            bufChars[count] = hc0;
            bufRanks[count] = 0;
            bufOcr[count] = 0f;
            count++;

            for (int c = 1; c < hwrVisCands.length && count < MAX_CANDIDATES_PER_POS; c++) {
                String cand = hwrVisCands[c];
                if (cand == null) continue;
                char ch = cand.charAt(j);
                if (!Converter.isCjkChar(ch)) continue;
                if (indexOfChar(bufChars, count, ch) < 0) {
                    bufChars[count] = ch;
                    bufRanks[count] = c;
                    bufOcr[count] = 0f;
                    count++;
                }
            }

            if (ocrVis != null && ocrVisIdx != null) {
                int oi = ocrVisIdx[j];
                if (ocr.hasTopK()) {
                    for (int k = 0; k < OcrResult.TOP_K; k++) {
                        char oc = ocr.topKChar(oi, k);
                        float op = ocr.topKProb(oi, k);
                        if (!Converter.isCjkChar(oc) || !Geom.finite(op)) continue;
                        if (k > 0 && op < MIN_OCR_ALT_PROB) continue;
                        int existing = indexOfChar(bufChars, count, oc);
                        if (existing >= 0) {
                            if (op > bufOcr[existing]) bufOcr[existing] = op;
                        } else if (count < MAX_CANDIDATES_PER_POS) {
                            bufChars[count] = oc;
                            bufRanks[count] = -1;
                            bufOcr[count] = op;
                            count++;
                        }
                    }
                } else {
                    char oc = ocrVis.charAt(j);
                    float op = (ocr.charConfidence != null && oi < ocr.charConfidence.length
                            && Geom.finite(ocr.charConfidence[oi]))
                            ? ocr.charConfidence[oi] : 0f;
                    if (Converter.isCjkChar(oc) && op > 0f) {
                        int existing = indexOfChar(bufChars, count, oc);
                        if (existing >= 0) {
                            if (op > bufOcr[existing]) bufOcr[existing] = op;
                        } else if (count < MAX_CANDIDATES_PER_POS) {
                            bufChars[count] = oc;
                            bufRanks[count] = -1;
                            bufOcr[count] = op;
                            count++;
                        }
                    }
                }
            }

            slots[j] = new CandidateSlot(
                    Arrays.copyOf(bufChars, count),
                    Arrays.copyOf(bufRanks, count),
                    Arrays.copyOf(bufOcr, count),
                    true);
        }
        return slots;
    }

    public static RescoreOutput rescore(String baseVisible, CandidateSlot[] slots,
            ChineseLexicon lexicon, MaskedLmScorer lmScorer, List<String> pageTerms,
            int maxAmbiguousLm) {
        if (baseVisible == null || baseVisible.isEmpty() || slots == null
                || slots.length != baseVisible.length()) {
            return new RescoreOutput(baseVisible == null ? "" : baseVisible,
                    false, false, false, 0f, 0, 0, "invalid_input",
                    extractTermsSafe(baseVisible, lexicon));
        }

        int n = baseVisible.length();
        ArrayList<Integer> ambiguousIdx = new ArrayList<Integer>();
        for (int j = 0; j < n; j++) {
            if (slots[j] != null && slots[j].isAmbiguous()) {
                ambiguousIdx.add(j);
            }
        }
        if (ambiguousIdx.isEmpty()) {
            return new RescoreOutput(baseVisible, false, false, false, 0f, 0, 0,
                    "unanimous", extractTermsSafe(baseVisible, lexicon));
        }

        int cap = Math.max(0, maxAmbiguousLm);
        int lmCount = Math.min(cap, ambiguousIdx.size());
        int[] selectedPositions = new int[lmCount];
        char[][] selectedCands = new char[lmCount][];
        if (lmCount > 0) {
            Integer[] ordered = ambiguousIdx.toArray(new Integer[ambiguousIdx.size()]);
            if (ordered.length > lmCount) {
                final CandidateSlot[] slotRef = slots;
                Arrays.sort(ordered, new java.util.Comparator<Integer>() {
                    @Override public int compare(Integer a, Integer b) {
                        float pa = positionPriority(slotRef[a.intValue()]);
                        float pb = positionPriority(slotRef[b.intValue()]);
                        int cmp = Float.compare(pb, pa);
                        return cmp != 0 ? cmp : Integer.compare(a.intValue(), b.intValue());
                    }
                });
            }
            for (int i = 0; i < lmCount; i++) {
                int pos = ordered[i].intValue();
                selectedPositions[i] = pos;
                selectedCands[i] = slots[pos].chars;
            }
        }

        float[][] lmLogProbs = null;
        boolean lmApplied = false;
        if (lmScorer != null && lmCount > 0) {
            try {
                float[][] raw = lmScorer.scoreMaskedPositions(
                        baseVisible, selectedPositions, selectedCands);
                if (raw != null && raw.length == lmCount) {
                    boolean shapeOk = true;
                    for (int i = 0; i < lmCount; i++) {
                        if (raw[i] == null || raw[i].length != selectedCands[i].length) {
                            shapeOk = false;
                            break;
                        }
                    }
                    if (shapeOk) {
                        lmLogProbs = raw;
                        lmApplied = true;
                    }
                }
            } catch (Throwable ignored) {
                lmApplied = false;
                lmLogProbs = null;
            }
        }

        int[] posToLmIdx = new int[n];
        Arrays.fill(posToLmIdx, -1);
        for (int i = 0; i < lmCount; i++) {
            posToLmIdx[selectedPositions[i]] = i;
        }

        // Beam search across ambiguous slots using local priors + LM scores,
        // then re-rank top complete sentences with whole-line lexicon DP + page context.
        List<BeamState> beam = new ArrayList<BeamState>(BEAM_WIDTH);
        beam.add(new BeamState(baseVisible.toCharArray(), 0f));

        for (int idx = 0; idx < ambiguousIdx.size(); idx++) {
            int pos = ambiguousIdx.get(idx).intValue();
            CandidateSlot slot = slots[pos];
            int lmIdx = posToLmIdx[pos];
            boolean hasOcrForPos = hasAnyOcr(slot);

            ArrayList<BeamState> nextBeam = new ArrayList<BeamState>(
                    beam.size() * slot.chars.length);
            for (int b = 0; b < beam.size(); b++) {
                BeamState cur = beam.get(b);
                for (int c = 0; c < slot.chars.length; c++) {
                    char[] copy = cur.chars.clone();
                    copy[pos] = slot.chars[c];
                    float local = scorePositionLocal(
                            slot.hwrRanks[c], slot.ocrProbs[c], hasOcrForPos,
                            lmApplied && lmIdx >= 0 ? lmLogProbs[lmIdx][c] : Float.NaN);
                    nextBeam.add(new BeamState(copy, cur.localScore + local));
                }
            }
            Collections.sort(nextBeam, BEAM_DESC);
            if (nextBeam.size() > BEAM_WIDTH) {
                beam = new ArrayList<BeamState>(nextBeam.subList(0, BEAM_WIDTH));
            } else {
                beam = nextBeam;
            }
        }

        boolean lexiconApplied = lexicon != null;
        float baseScore = scoreCompleteLine(
                baseVisible, slots, posToLmIdx, lmApplied ? lmLogProbs : null,
                lexicon, pageTerms);

        String bestText = baseVisible;
        float bestScore = baseScore;
        for (int b = 0; b < beam.size(); b++) {
            String cand = new String(beam.get(b).chars);
            float sc = cand.equals(baseVisible)
                    ? baseScore
                    : scoreCompleteLine(cand, slots, posToLmIdx,
                            lmApplied ? lmLogProbs : null, lexicon, pageTerms);
            if (sc > bestScore) {
                bestScore = sc;
                bestText = cand;
            }
        }

        float delta = bestScore - baseScore;
        boolean changed = !bestText.equals(baseVisible) && delta >= MIN_SWITCH_MARGIN;
        String finalText = changed ? bestText : baseVisible;
        String reason;
        if (changed) {
            if (lmApplied && lexiconApplied) reason = "lm_lexicon_rescore";
            else if (lmApplied) reason = "lm_rescore";
            else if (lexiconApplied) reason = "lexicon_rescore";
            else reason = "prior_rescore";
        } else {
            if (lmApplied && lexiconApplied) reason = "lm_lexicon_keep";
            else if (lmApplied) reason = "lm_keep";
            else if (lexiconApplied) reason = "lexicon_keep";
            else reason = "prior_keep";
        }

        return new RescoreOutput(
                finalText,
                changed,
                lmApplied,
                lexiconApplied,
                changed ? delta : 0f,
                ambiguousIdx.size(),
                lmApplied ? lmCount : 0,
                reason,
                extractTermsSafe(finalText, lexicon));
    }

    /** Convenience helper scoring one candidate character directly for unit/debug checks. */
    public static float clampLmLogProb(float rawLogProb) {
        if (!Geom.finite(rawLogProb)) return MIN_LM_LOG_PROB;
        return Math.max(MIN_LM_LOG_PROB, Math.min(0f, rawLogProb));
    }

    private static float scoreCompleteLine(String line, CandidateSlot[] slots,
            int[] posToLmIdx, float[][] lmLogProbs, ChineseLexicon lexicon,
            List<String> pageTerms) {
        float total = 0f;
        for (int j = 0; j < line.length(); j++) {
            CandidateSlot slot = slots[j];
            if (slot == null || !slot.cjk) continue;
            char ch = line.charAt(j);
            int cIdx = indexOfChar(slot.chars, slot.chars.length, ch);
            int hwrRank = cIdx >= 0 ? slot.hwrRanks[cIdx] : -1;
            float ocrProb = cIdx >= 0 ? slot.ocrProbs[cIdx] : 0f;
            boolean hasOcr = hasAnyOcr(slot);
            int lmIdx = posToLmIdx[j];
            float lmLog = (lmLogProbs != null && lmIdx >= 0 && cIdx >= 0)
                    ? lmLogProbs[lmIdx][cIdx] : Float.NaN;
            total += scorePositionLocal(hwrRank, ocrProb, hasOcr, lmLog);
        }
        if (lexicon != null) {
            total += LEXICON_WEIGHT * (float) lexicon.segmentScore(line);
        }
        if (pageTerms != null && !pageTerms.isEmpty()) {
            total += PAGE_CONTEXT_WEIGHT * PageSemanticContext.consistencyScore(line, pageTerms);
        }
        return total;
    }

    private static float scorePositionLocal(int hwrRank, float ocrProb, boolean hasOcr,
            float lmLogProb) {
        float s = 0f;
        if (hwrRank == 0) {
            s += 0f;
        } else if (hwrRank > 0) {
            s += HWR_CAND1_PENALTY + HWR_RANK_STEP_PENALTY * (hwrRank - 1);
        } else {
            s += HWR_ABSENT_PENALTY;
        }
        if (hasOcr) {
            float p = Math.max(OCR_FLOOR_PROB, Geom.finite(ocrProb) ? ocrProb : 0f);
            s += OCR_WEIGHT * (float) Math.log(p);
        }
        if (Geom.finite(lmLogProb)) {
            s += LM_WEIGHT * clampLmLogProb(lmLogProb);
        }
        return s;
    }

    private static float positionPriority(CandidateSlot slot) {
        float maxAltOcr = 0f;
        boolean hasHwrAlt = false;
        for (int i = 1; i < slot.chars.length; i++) {
            if (slot.hwrRanks[i] > 0) hasHwrAlt = true;
            if (slot.ocrProbs[i] > maxAltOcr) maxAltOcr = slot.ocrProbs[i];
        }
        float c0Ocr = slot.ocrProbs[0];
        return maxAltOcr - c0Ocr + (hasHwrAlt ? 0.25f : 0f);
    }

    private static boolean hasAnyOcr(CandidateSlot slot) {
        for (int i = 0; i < slot.ocrProbs.length; i++) {
            if (slot.ocrProbs[i] > 0f) return true;
        }
        return false;
    }

    private static String[] normalizeVisibleCandidates(String hwrVisible, String[] rawCandidates) {
        if (rawCandidates == null || rawCandidates.length == 0) {
            return new String[]{hwrVisible};
        }
        ArrayList<String> out = new ArrayList<String>(rawCandidates.length);
        out.add(hwrVisible);
        int targetLen = hwrVisible.length();
        for (int i = 0; i < rawCandidates.length; i++) {
            String raw = rawCandidates[i];
            if (raw == null || raw.isEmpty()) continue;
            String vis = stripWhitespace(raw);
            if (vis.length() != targetLen || vis.equals(hwrVisible)) continue;
            boolean dup = false;
            for (int j = 0; j < out.size(); j++) {
                if (vis.equals(out.get(j))) { dup = true; break; }
            }
            if (!dup) out.add(vis);
        }
        return out.toArray(new String[out.size()]);
    }

    public static String stripWhitespace(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isWhitespace(c)) sb.append(c);
        }
        return sb.toString();
    }

    public static int[] visibleIndices(String s) {
        if (s == null || s.isEmpty()) return new int[0];
        int count = 0;
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isWhitespace(s.charAt(i))) count++;
        }
        int[] idx = new int[count];
        int at = 0;
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isWhitespace(s.charAt(i))) idx[at++] = i;
        }
        return idx;
    }

    private static int indexOfChar(char[] arr, int len, char target) {
        for (int i = 0; i < len; i++) {
            if (arr[i] == target) return i;
        }
        return -1;
    }

    private static List<String> extractTermsSafe(String text, ChineseLexicon lexicon) {
        if (text == null || text.isEmpty()) return Collections.emptyList();
        return PageSemanticContext.extractTerms(text, lexicon);
    }

    private static final class BeamState {
        final char[] chars;
        final float localScore;

        BeamState(char[] chars, float localScore) {
            this.chars = chars;
            this.localScore = localScore;
        }
    }

    private static final java.util.Comparator<BeamState> BEAM_DESC =
            new java.util.Comparator<BeamState>() {
                @Override public int compare(BeamState a, BeamState b) {
                    return Float.compare(b.localScore, a.localScore);
                }
            };
}
