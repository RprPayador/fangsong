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
    /** Minimum CJK length to allow strictly-gated MacBERT4CSC broken-singleton proposals. */
    public static final int MIN_CSC_PROPOSAL_CJK = 6;
    /** Minimum MacBERT4CSC probability for a broken-singleton semantic proposal. */
    public static final float MIN_CSC_PROPOSAL_PROB = 0.90f;
    /** Maximum MacBERT4CSC probability on the broken original char to allow CSC proposal. */
    public static final float MAX_CSC_ORIG_PROB = 0.02f;
    /** Minimum jieba multi-char word frequency required for a CSC proposal to enter a slot. */
    public static final int MIN_CSC_WORD_FREQ = 100;
    /** Minimum whole-line lexicon DP score gain required for a CSC proposal to enter a slot. */
    public static final double MIN_CSC_LEXICON_DELTA = 3.0d;
    /** Maximum adjacent ambiguous pairs scored with joint 2-char [MASK][MASK]. */
    public static final int MAX_JOINT_MASK_PAIRS = 4;
    /** Pure grammatical particles/connectors that legitimately stand alone as singletons. */
    private static final String SINGLETON_SAFE_PARTICLES =
            "\u7684\u4e86\u662f\u5728\u548c\u4e0e\u6216\u4e3a\u6709\u4e0d\u4e5f\u90fd\u5f88"
            + "\u5c31\u628a\u88ab\u5c06\u5bf9\u4ece\u5411\u7ed9\u4e4b\u5219\u82e5\u8bbe\u8fd9\u90a3\u5176";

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
        int[] alignedOcrIdx = null;
        if (includeOcr && ocr != null && ocr.text != null && !ocr.text.isEmpty()
                && hwrVisible != null && !hwrVisible.isEmpty()) {
            int[] idx = visibleIndices(ocr.text);
            if (idx.length == hwrVisible.length()) {
                alignedOcrIdx = idx;
            }
        }
        return buildSlots(hwrVisible, hwrCandidates, ocr, alignedOcrIdx);
    }

    /**
     * Builds per-position candidate slots using an explicit per-position OCR
     * alignment table ({@code alignedOcrIdx[j] = raw index into ocr.text}, or
     * {@code -1} when unmatched), plus DP-aligned Samsung HWR N-best candidates
     * even when a runner-up candidate differs slightly in character count.
     */
    public static CandidateSlot[] buildSlots(String hwrVisible, String[] hwrCandidates,
            OcrResult ocr, int[] alignedOcrIdx) {
        if (hwrVisible == null || hwrVisible.isEmpty()) return new CandidateSlot[0];
        int n = hwrVisible.length();
        char[][] alignedHwrCands = alignVisibleCandidates(hwrVisible, hwrCandidates);
        boolean hasAlignedOcr = ocr != null && ocr.text != null && !ocr.text.isEmpty()
                && alignedOcrIdx != null && alignedOcrIdx.length == n;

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

            for (int c = 1; c < alignedHwrCands.length && count < MAX_CANDIDATES_PER_POS; c++) {
                char ch = alignedHwrCands[c][j];
                if (ch == 0 || !Converter.isCjkChar(ch)) continue;
                if (indexOfChar(bufChars, count, ch) < 0) {
                    bufChars[count] = ch;
                    bufRanks[count] = c;
                    bufOcr[count] = 0f;
                    count++;
                }
            }

            if (hasAlignedOcr) {
                int oi = alignedOcrIdx[j];
                if (oi >= 0 && oi < ocr.text.length()) {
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
                        char oc = ocr.text.charAt(oi);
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
        // Work on a local shallow copy of slots so optional strictly-gated CSC
        // proposals never mutate caller-owned arrays.
        CandidateSlot[] activeSlots = slots.clone();
        boolean cscInjected = false;
        if (lexicon != null && lmScorer != null && maxAmbiguousLm > 0
                && countCjkChars(baseVisible) >= MIN_CSC_PROPOSAL_CJK) {
            cscInjected = injectStrictlyGatedCscProposals(
                    baseVisible, activeSlots, lexicon, lmScorer, pageTerms);
        }

        ArrayList<Integer> ambiguousIdx = new ArrayList<Integer>();
        for (int j = 0; j < n; j++) {
            if (activeSlots[j] != null && activeSlots[j].isAmbiguous()) {
                ambiguousIdx.add(j);
            }
        }
        if (ambiguousIdx.isEmpty()) {
            return new RescoreOutput(baseVisible, false, false, lexicon != null, 0f, 0, 0,
                    "unanimous", extractTermsSafe(baseVisible, lexicon));
        }

        int cap = Math.max(0, Math.min(OcrProtocol.MAX_LM_AMBIGUOUS_POSITIONS, maxAmbiguousLm));
        int lmCount = Math.min(cap, ambiguousIdx.size());
        int[] selectedPositions = new int[lmCount];
        char[][] selectedCands = new char[lmCount][];
        if (lmCount > 0) {
            Integer[] ordered = ambiguousIdx.toArray(new Integer[ambiguousIdx.size()]);
            if (ordered.length > lmCount) {
                final CandidateSlot[] slotRef = activeSlots;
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
                selectedCands[i] = activeSlots[pos].chars;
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

        // Joint 2-char [MASK][MASK] scoring for adjacent ambiguous positions
        // where an alternative pair forms a real multi-character lexicon word
        // (e.g. 王强->互联 in 互联网, 和秋->称为). Both original and alternative
        // chars are scored under the identical [MASK][MASK] context so comparison
        // remains strictly unbiased.
        if (lmApplied && lmScorer != null && lexicon != null && lmCount >= 2) {
            applyJointTwoCharMasking(baseVisible, activeSlots, posToLmIdx, lmLogProbs,
                    lexicon, lmScorer);
        }

        // Beam search across ambiguous slots using local priors + LM scores,
        // then re-rank top complete sentences with whole-line lexicon DP + page context.
        List<BeamState> beam = new ArrayList<BeamState>(BEAM_WIDTH);
        beam.add(new BeamState(baseVisible.toCharArray(), 0f));

        for (int idx = 0; idx < ambiguousIdx.size(); idx++) {
            int pos = ambiguousIdx.get(idx).intValue();
            CandidateSlot slot = activeSlots[pos];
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
                baseVisible, activeSlots, posToLmIdx, lmApplied ? lmLogProbs : null,
                lexicon, pageTerms);

        String bestText = baseVisible;
        float bestScore = baseScore;
        for (int b = 0; b < beam.size(); b++) {
            String cand = new String(beam.get(b).chars);
            float sc = cand.equals(baseVisible)
                    ? baseScore
                    : scoreCompleteLine(cand, activeSlots, posToLmIdx,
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
            if (cscInjected && lmApplied && lexiconApplied) reason = "lm_csc_lexicon_rescore";
            else if (lmApplied && lexiconApplied) reason = "lm_lexicon_rescore";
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

    private static int countCjkChars(String s) {
        int count = 0;
        for (int i = 0; i < s.length(); i++) {
            if (Converter.isCjkChar(s.charAt(i))) count++;
        }
        return count;
    }

    /**
     * Identifies lexicon-broken singleton CJK positions (not inside any multi-char
     * lexicon word, not a grammatical particle, and not covered by {@code pageTerms})
     * and asks {@code lmScorer.proposeSemanticFixes} for ultra-high-confidence
     * semantic spelling fixes. Every proposal must form a high-frequency lexicon
     * word ({@code freq >= 100}) or known page term AND raise whole-line lexicon
     * DP score by {@code >= 3.0}; accepted proposals enter the slot with
     * {@code hwrRank = -1} so they still compete against {@link #HWR_ABSENT_PENALTY}.
     */
    private static boolean injectStrictlyGatedCscProposals(String baseVisible,
            CandidateSlot[] slots, ChineseLexicon lexicon, MaskedLmScorer lmScorer,
            List<String> pageTerms) {
        int n = baseVisible.length();
        boolean[] inMultiWord = markMultiCharWordPositions(baseVisible, lexicon);
        boolean[] inPageTerm = markPageTermPositions(baseVisible, pageTerms);
        ArrayList<Integer> suspects = new ArrayList<Integer>();
        for (int j = 0; j < n; j++) {
            if (inMultiWord[j] || inPageTerm[j]) continue;
            CandidateSlot slot = slots[j];
            if (slot == null || !slot.cjk) continue;
            char ch = baseVisible.charAt(j);
            if (!Converter.isCjkChar(ch)) continue;
            if (SINGLETON_SAFE_PARTICLES.indexOf(ch) >= 0) continue;
            suspects.add(Integer.valueOf(j));
        }
        if (suspects.isEmpty()) return false;
        int[] suspectArr = new int[suspects.size()];
        for (int i = 0; i < suspects.size(); i++) suspectArr[i] = suspects.get(i).intValue();

        List<MaskedLmScorer.CscProposal> proposals;
        try {
            proposals = lmScorer.proposeSemanticFixes(baseVisible, suspectArr);
        } catch (Throwable ignored) {
            return false;
        }
        if (proposals == null || proposals.isEmpty()) return false;

        double baseLexScore = lexicon.segmentScore(baseVisible);
        boolean injectedAny = false;
        for (int i = 0; i < proposals.size(); i++) {
            MaskedLmScorer.CscProposal prop = proposals.get(i);
            if (prop == null) continue;
            int pos = prop.position;
            if (pos < 0 || pos >= n || inMultiWord[pos] || inPageTerm[pos]) continue;
            CandidateSlot slot = slots[pos];
            if (slot == null || !slot.cjk) continue;
            char proposed = prop.proposedChar;
            char orig = baseVisible.charAt(pos);
            if (!Converter.isCjkChar(proposed) || proposed == orig) continue;
            if (!Geom.finite(prop.proposedProb) || !Geom.finite(prop.origProb)) continue;
            if (prop.proposedProb < MIN_CSC_PROPOSAL_PROB || prop.origProb > MAX_CSC_ORIG_PROB) {
                continue;
            }
            if (indexOfChar(slot.chars, slot.chars.length, proposed) >= 0) continue;
            if (slot.chars.length >= MAX_CANDIDATES_PER_POS) continue;

            char[] trial = baseVisible.toCharArray();
            trial[pos] = proposed;
            String trialStr = new String(trial);
            boolean formsPageTerm = formsPageTermAt(trialStr, pos, pageTerms);
            if (!formsPageTerm) {
                boolean formsStrongWord = formsStrongLexiconWordAt(trialStr, pos, lexicon);
                if (!formsStrongWord) continue;
                double lexDelta = lexicon.segmentScore(trialStr) - baseLexScore;
                if (lexDelta < MIN_CSC_LEXICON_DELTA) continue;
            }

            int oldLen = slot.chars.length;
            char[] newChars = Arrays.copyOf(slot.chars, oldLen + 1);
            int[] newRanks = Arrays.copyOf(slot.hwrRanks, oldLen + 1);
            float[] newOcr = Arrays.copyOf(slot.ocrProbs, oldLen + 1);
            newChars[oldLen] = proposed;
            newRanks[oldLen] = -1;
            newOcr[oldLen] = 0f;
            slots[pos] = new CandidateSlot(newChars, newRanks, newOcr, true);
            injectedAny = true;
        }
        return injectedAny;
    }

    private static boolean[] markMultiCharWordPositions(String text, ChineseLexicon lexicon) {
        int n = text.length();
        boolean[] covered = new boolean[n];
        List<String> words = lexicon.segmentWords(text);
        int cursor = 0;
        for (int i = 0; i < words.size(); i++) {
            String w = words.get(i);
            if (w == null || w.isEmpty()) continue;
            int idx = text.indexOf(w, cursor);
            if (idx < 0) continue;
            if (w.length() >= 2) {
                for (int k = idx; k < idx + w.length() && k < n; k++) covered[k] = true;
            }
            cursor = idx + w.length();
        }
        return covered;
    }

    private static boolean[] markPageTermPositions(String text, List<String> pageTerms) {
        int n = text.length();
        boolean[] covered = new boolean[n];
        if (pageTerms == null || pageTerms.isEmpty()) return covered;
        for (int i = 0; i < pageTerms.size(); i++) {
            String term = pageTerms.get(i);
            if (term == null || term.length() < 2) continue;
            int from = 0;
            while (from < n) {
                int idx = text.indexOf(term, from);
                if (idx < 0) break;
                for (int k = idx; k < idx + term.length() && k < n; k++) covered[k] = true;
                from = idx + 1;
            }
        }
        return covered;
    }

    private static boolean formsPageTermAt(String trial, int pos, List<String> pageTerms) {
        if (pageTerms == null || pageTerms.isEmpty()) return false;
        for (int i = 0; i < pageTerms.size(); i++) {
            String term = pageTerms.get(i);
            if (term == null || term.length() < 2) continue;
            int startMin = Math.max(0, pos - term.length() + 1);
            for (int s = startMin; s <= pos && s + term.length() <= trial.length(); s++) {
                if (trial.regionMatches(s, term, 0, term.length())) return true;
            }
        }
        return false;
    }

    private static boolean formsStrongLexiconWordAt(String trial, int pos,
            ChineseLexicon lexicon) {
        List<String> words = lexicon.segmentWords(trial);
        int cursor = 0;
        for (int i = 0; i < words.size(); i++) {
            String w = words.get(i);
            if (w == null || w.isEmpty()) continue;
            int idx = trial.indexOf(w, cursor);
            if (idx < 0) continue;
            if (pos >= idx && pos < idx + w.length()) {
                return w.length() >= 2 && lexicon.freq(w) >= MIN_CSC_WORD_FREQ;
            }
            cursor = idx + w.length();
        }
        return false;
    }

    private static void applyJointTwoCharMasking(String baseVisible, CandidateSlot[] slots,
            int[] posToLmIdx, float[][] lmLogProbs, ChineseLexicon lexicon,
            MaskedLmScorer lmScorer) {
        int n = baseVisible.length();
        ArrayList<Integer> pairStartsList = new ArrayList<Integer>(MAX_JOINT_MASK_PAIRS);
        for (int p = 0; p + 1 < n && pairStartsList.size() < MAX_JOINT_MASK_PAIRS; p++) {
            if (posToLmIdx[p] < 0 || posToLmIdx[p + 1] < 0) continue;
            CandidateSlot s0 = slots[p];
            CandidateSlot s1 = slots[p + 1];
            if (s0 == null || s1 == null || !s0.isAmbiguous() || !s1.isAmbiguous()) continue;
            if (!hasLexiconAltPair(baseVisible, p, s0, s1, lexicon)) continue;
            pairStartsList.add(Integer.valueOf(p));
            p++; // non-overlapping adjacent pairs
        }
        if (pairStartsList.isEmpty()) return;
        int count = pairStartsList.size();
        int[] pairStarts = new int[count];
        char[][] cands0 = new char[count][];
        char[][] cands1 = new char[count][];
        for (int k = 0; k < count; k++) {
            int p = pairStartsList.get(k).intValue();
            pairStarts[k] = p;
            cands0[k] = slots[p].chars;
            cands1[k] = slots[p + 1].chars;
        }
        float[][][] joint;
        try {
            joint = lmScorer.scoreJointMaskedPairs(baseVisible, pairStarts, cands0, cands1);
        } catch (Throwable ignored) {
            return;
        }
        if (joint == null || joint.length != count) return;
        for (int k = 0; k < count; k++) {
            if (joint[k] == null || joint[k].length != 2
                    || joint[k][0] == null || joint[k][1] == null
                    || joint[k][0].length != cands0[k].length
                    || joint[k][1].length != cands1[k].length) {
                continue;
            }
            int p = pairStarts[k];
            int idx0 = posToLmIdx[p];
            int idx1 = posToLmIdx[p + 1];
            if (idx0 >= 0 && idx1 >= 0) {
                lmLogProbs[idx0] = joint[k][0];
                lmLogProbs[idx1] = joint[k][1];
            }
        }
    }

    private static boolean hasLexiconAltPair(String baseVisible, int p,
            CandidateSlot s0, CandidateSlot s1, ChineseLexicon lexicon) {
        char orig0 = baseVisible.charAt(p);
        char orig1 = baseVisible.charAt(p + 1);
        char[] buf = baseVisible.toCharArray();
        int len = buf.length;
        for (int a = 0; a < s0.chars.length; a++) {
            for (int b = 0; b < s1.chars.length; b++) {
                char c0 = s0.chars[a];
                char c1 = s1.chars[b];
                if (c0 == orig0 && c1 == orig1) continue;
                buf[p] = c0;
                buf[p + 1] = c1;
                String pair = new String(buf, p, 2);
                if (lexicon.freq(pair) > 0) return true;
                if (p + 2 < len && lexicon.freq(new String(buf, p, 3)) > 0) return true;
                if (p > 0 && lexicon.freq(new String(buf, p - 1, 3)) > 0) return true;
            }
        }
        return false;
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

    private static char[][] alignVisibleCandidates(String hwrVisible, String[] rawCandidates) {
        int targetLen = hwrVisible.length();
        ArrayList<char[]> out = new ArrayList<char[]>(
                rawCandidates == null ? 1 : rawCandidates.length + 1);
        out.add(hwrVisible.toCharArray());
        if (rawCandidates == null || rawCandidates.length == 0) {
            return out.toArray(new char[out.size()][]);
        }
        ArrayList<String> seen = new ArrayList<String>(rawCandidates.length + 1);
        seen.add(hwrVisible);
        for (int i = 0; i < rawCandidates.length; i++) {
            String raw = rawCandidates[i];
            if (raw == null || raw.isEmpty()) continue;
            String vis = stripWhitespace(raw);
            if (vis.isEmpty() || seen.contains(vis)) continue;
            seen.add(vis);
            if (vis.length() == targetLen) {
                out.add(vis.toCharArray());
            } else if (targetLen >= 3 && Math.abs(vis.length() - targetLen) <= 4
                    && vis.length() <= OcrProtocol.MAX_TEXT_CHARS) {
                char[] aligned = alignCandidateChars(hwrVisible, vis);
                if (aligned != null) out.add(aligned);
            }
        }
        return out.toArray(new char[out.size()][]);
    }

    /** Aligns a slightly different-length HWR N-best candidate onto {@code base}. */
    private static char[] alignCandidateChars(String base, String cand) {
        int n = base.length();
        int m = cand.length();
        int[][] dp = new int[n + 1][m + 1];
        byte[][] dir = new byte[n + 1][m + 1];
        for (int i = 1; i <= n; i++) {
            dp[i][0] = -i * 2;
            dir[i][0] = 2;
        }
        for (int j = 1; j <= m; j++) {
            dp[0][j] = -j * 2;
            dir[0][j] = 3;
        }
        for (int i = 1; i <= n; i++) {
            char bc = base.charAt(i - 1);
            boolean bCjk = Converter.isCjkChar(bc);
            for (int j = 1; j <= m; j++) {
                char cc = cand.charAt(j - 1);
                boolean cCjk = Converter.isCjkChar(cc);
                int best = dp[i - 1][j] - 2;
                byte d = 2;
                int left = dp[i][j - 1] - 2;
                if (left > best) { best = left; d = 3; }
                if (bc == cc || (bCjk && cCjk) || (!bCjk && !cCjk)) {
                    int sub = (bc == cc) ? 5 : (bCjk && cCjk ? 1 : 0);
                    int diag = dp[i - 1][j - 1] + sub;
                    if (diag > best) { best = diag; d = 1; }
                }
                dp[i][j] = best;
                dir[i][j] = d;
            }
        }
        char[] out = new char[n];
        int i = n;
        int j = m;
        int matches = 0;
        while (i > 0 || j > 0) {
            byte d = dir[i][j];
            if (d == 1 && i > 0 && j > 0) {
                char bc = base.charAt(i - 1);
                char cc = cand.charAt(j - 1);
                if (bc == cc) matches++;
                if (Converter.isCjkChar(bc) && Converter.isCjkChar(cc)) {
                    out[i - 1] = cc;
                }
                i--;
                j--;
            } else if (d == 2 && i > 0) {
                i--;
            } else if (j > 0) {
                j--;
            } else {
                break;
            }
        }
        // Require anchor agreement so completely unrelated runner-up noise is ignored.
        return matches * 2 >= Math.min(n, m) ? out : null;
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
