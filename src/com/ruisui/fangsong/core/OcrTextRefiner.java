package com.ruisui.fangsong.core;

import java.util.Collections;
import java.util.List;

/**
 * Converter text-refinement hook: renders candidate strokes in the Notes process
 * into a bounded line image, requests offline PP-OCRv5 top-K CTC candidates via
 * {@link OcrClient}, then runs closed-set {@link SentenceCandidateRescorer}
 * fusion ({@code HWR N-best + PP-OCRv5 top-3 + ChineseLexicon + MacBERT4CSC
 * + PageSemanticContext}) via {@code :ocr} or an injected local rescorer.
 * Falls back gracefully to demoted {@link OcrTextAligner} if rescoring or LM
 * is unavailable, and never blocks or alters non-CJK / unprovable ink.
 */
public final class OcrTextRefiner<T> implements Converter.TextRefiner<T> {
    public interface PageContextProvider {
        List<String> currentPageTerms();
    }

    public interface Listener {
        void onOcrResult(boolean applied, String reason, int changed, long elapsedMs);

        /**
         * Bounded whole-line spatial fallback outcome. Category is a stable
         * ASCII reason (accepted or rejection class), never recognized text.
         */
        default void onOcrSpatialFallback(boolean accepted, String category, int chars) {}

        /**
         * Detailed recognition/rescore pipeline diagnostic for device logs.
         */
        default void onRescoreDiagnostic(String hwrTop, String hwrRunnerUp,
                String ocrTop, float ocrConf, boolean lexiconApplied, boolean lmApplied,
                float scoreDelta, String reason, String finalText, long elapsedMs) {}
    }

    private final OcrClient client;
    private final Listener listener;
    private final long timeoutMs;
    private final ChineseLexicon localLexicon;
    private final MaskedLmScorer localLmScorer;
    private volatile PageContextProvider pageContextProvider;

    public OcrTextRefiner(OcrClient client, Listener listener) {
        this(client, listener, OcrProtocol.REQUEST_TIMEOUT_MS, null, null, null);
    }

    public OcrTextRefiner(OcrClient client, Listener listener, long timeoutMs) {
        this(client, listener, timeoutMs, null, null, null);
    }

    public OcrTextRefiner(OcrClient client, Listener listener,
            PageContextProvider pageContextProvider) {
        this(client, listener, OcrProtocol.REQUEST_TIMEOUT_MS, null, null, pageContextProvider);
    }

    public OcrTextRefiner(OcrClient client, Listener listener, long timeoutMs,
            ChineseLexicon localLexicon, MaskedLmScorer localLmScorer,
            PageContextProvider pageContextProvider) {
        this.client = client;
        this.listener = listener;
        this.timeoutMs = timeoutMs > 0 ? timeoutMs : OcrProtocol.REQUEST_TIMEOUT_MS;
        this.localLexicon = localLexicon;
        this.localLmScorer = localLmScorer;
        this.pageContextProvider = pageContextProvider;
    }

    public void setPageContextProvider(PageContextProvider provider) {
        this.pageContextProvider = provider;
    }

    @Override
    public Converter.Recognition refine(List<T> strokes, List<List<Geom.Point>> points,
            Converter.Recognition hwr) {
        return refine(strokes, points, hwr, null);
    }

    /**
     * Thread-safe refinement overload accepting an explicit snapshot of page
     * terms so background multi-row selection refinement can propagate terms
     * across rows without touching UI-thread state.
     */
    public Converter.Recognition refine(List<T> strokes, List<List<Geom.Point>> points,
            Converter.Recognition hwr, List<String> pageTermsOverride) {
        if (hwr == null || hwr.text == null || hwr.text.length() == 0) return hwr;
        if (client == null && localLexicon == null && localLmScorer == null) {
            report(false, "no_client", 0, 0L);
            return hwr;
        }
        // Single-line 48px OCR must never run on multi-row selections; per-row
        // line conversion invokes refine() cleanly on each single spatial row.
        if (points != null && SelectionMath.spatialRows(points) > 1) {
            report(false, "multi_row_skipped", 0, 0L);
            return hwr;
        }
        long t0 = System.nanoTime();
        LineImage image = null;
        if (client != null) {
            try {
                image = OcrLineRenderer.render(points);
            } catch (Throwable t) {
                image = null;
            }
            if (image == null) {
                report(false, "render_failed", 0, elapsed(t0));
                return hwr;
            }
        }
        OcrResponse response = null;
        if (client != null) {
            try {
                response = client.recognize(image, timeoutMs);
            } catch (Throwable t) {
                if (localLexicon == null && localLmScorer == null) {
                    report(false, "ocr_exception", 0, elapsed(t0));
                    return hwr;
                }
            }
        }

        String ocrTop = (response != null && response.isOk() && response.result != null)
                ? response.result.text : "";
        float ocrConf = (response != null && response.isOk() && response.result != null)
                ? response.result.confidence : 0f;
        String hwrTop = hwr.text;
        String hwrRunnerUp = (hwr.candidates != null && hwr.candidates.length > 1
                && hwr.candidates[1] != null) ? hwr.candidates[1] : "";

        OcrTextAligner.GeometryCheck geom = (response != null && response.isOk() && image != null)
                ? OcrTextAligner.checkOneToOneGeometry(hwr, points, response.result, image)
                : null;

        int hwrCjkCount = 0;
        for (int j = 0; j < hwr.text.length(); j++) {
            if (Converter.isCjkChar(hwr.text.charAt(j))) hwrCjkCount++;
        }

        // Only when HWR produced ZERO CJK characters at all ("no_cjk" or
        // non-CJK count mismatch) do we shortcut to whole-line OCR
        // spatialFallback. When HWR has CJK text, ocr_count_mismatch /
        // low_confidence / ocr_timeout MUST NOT abort DP alignment or
        // MacBERT4CSC + lexicon semantic rescoring.
        if (geom != null && !geom.ok) {
            if ("no_cjk".equals(geom.reason)
                    || ("ocr_count_mismatch".equals(geom.reason) && hwrCjkCount == 0)) {
                OcrTextAligner.Result fbResult;
                try {
                    fbResult = OcrTextAligner.align(hwr, points, response, image);
                } catch (Throwable t) {
                    report(false, "align_exception", 0, elapsed(t0));
                    return hwr;
                }
                long ms = elapsed(t0);
                report(fbResult.applied, fbResult.reason, fbResult.changed, ms);
                if (fbResult.fallbackAttempted) reportFallback(fbResult, ms);
                Converter.Recognition outRec = fbResult.recognition == null ? hwr : fbResult.recognition;
                reportDiagnostic(hwrTop, hwrRunnerUp, ocrTop, ocrConf,
                        false, false, 0f, fbResult.reason, outRec.text, ms);
                return outRec;
            }
            if ("hwr_map_invalid".equals(geom.reason)
                    || "hwr_map_overlap".equals(geom.reason)) {
                long ms = elapsed(t0);
                report(false, geom.reason, 0, ms);
                reportDiagnostic(hwrTop, hwrRunnerUp, ocrTop, ocrConf,
                        false, false, 0f, geom.reason, hwrTop, ms);
                return hwr;
            }
        }

        // Verify HWR stroke map before closed-set candidate fusion.
        String hwrVisible = SentenceCandidateRescorer.stripWhitespace(hwr.text);
        int[] hwrVisIdx = SentenceCandidateRescorer.visibleIndices(hwr.text);
        boolean mapOk = hasValidCjkStrokeMap(hwr, hwrVisIdx, points);
        if (!mapOk) {
            long ms = elapsed(t0);
            String reason = response != null && !response.isOk()
                    ? OcrTextAligner.statusReason(response.status, response.detail)
                    : "hwr_map_invalid";
            report(false, reason, 0, ms);
            return hwr;
        }

        // Sequence-align auxiliary OCR onto HWR (handles ocr_count_mismatch,
        // dropped/merged OCR chars, and low line confidence cleanly).
        OcrTextAligner.SequenceAlignment seqAlign =
                (response != null && response.isOk() && response.result != null && image != null)
                        ? OcrTextAligner.alignSequence(hwr, points, response.result, image)
                        : null;
        boolean includeOcr = seqAlign != null && seqAlign.ok;
        SentenceCandidateRescorer.CandidateSlot[] slots = SentenceCandidateRescorer.buildSlots(
                hwrVisible, hwr.candidates,
                includeOcr ? response.result : null,
                includeOcr ? seqAlign.alignedOcrIdx : null);

        int cjkCount = 0;
        for (int j = 0; j < hwrVisible.length(); j++) {
            if (Converter.isCjkChar(hwrVisible.charAt(j))) cjkCount++;
        }
        boolean ocrCorroboratedLine = includeOcr && cjkCount > 0
                && (seqAlign.exactCjkMatches * 2 >= cjkCount || (geom != null && geom.ok));

        boolean anyAmbiguous = false;
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] != null && slots[i].isAmbiguous()) {
                anyAmbiguous = true;
                break;
            }
        }
        boolean eligibleForCsc = cjkCount >= SentenceCandidateRescorer.MIN_CSC_PROPOSAL_CJK
                && (localLmScorer != null || (localLexicon == null && client != null));

        if (!anyAmbiguous && !eligibleForCsc) {
            long ms = elapsed(t0);
            if (response != null && !response.isOk() && localLexicon == null && localLmScorer == null) {
                String r = OcrTextAligner.statusReason(response.status, response.detail);
                report(false, r, 0, ms);
                reportDiagnostic(hwrTop, hwrRunnerUp, ocrTop, ocrConf,
                        false, false, 0f, r, hwrTop, ms);
                return hwr;
            }
            if (ocrCorroboratedLine) hwr.ocrCorroborated = true;
            report(false, "no_change", 0, ms);
            reportDiagnostic(hwrTop, hwrRunnerUp, ocrTop, ocrConf,
                    false, false, 0f, "unanimous", hwrTop, ms);
            return hwr;
        }

        List<String> pageTerms = pageTermsOverride != null
                ? pageTermsOverride
                : (pageContextProvider != null
                        ? pageContextProvider.currentPageTerms()
                        : Collections.<String>emptyList());
        int maxAmbiguousLm = OcrProtocol.MAX_LM_AMBIGUOUS_POSITIONS;
        long remainingBudget = timeoutMs - elapsed(t0);
        if (timeoutMs <= OcrProtocol.MAIN_THREAD_WAIT_MS
                || remainingBudget < OcrProtocol.MIN_LM_REMAINING_BUDGET_MS * 3L) {
            maxAmbiguousLm = OcrProtocol.MAX_MAIN_THREAD_LM_AMBIGUOUS_POSITIONS;
        }

        SentenceCandidateRescorer.RescoreOutput rescored = null;
        if (localLexicon != null || localLmScorer != null) {
            rescored = SentenceCandidateRescorer.rescore(
                    hwrVisible, slots, localLexicon, localLmScorer, pageTerms, maxAmbiguousLm);
        } else if (client != null) {
            try {
                OcrIpcCodec.RescoreRequest req = new OcrIpcCodec.RescoreRequest(
                        hwrVisible, slots, pageTerms, maxAmbiguousLm);
                long remaining = Math.max(120L, timeoutMs);
                OcrIpcCodec.RescoreResponse resp = client.rescore(req, remaining);
                if (resp != null && resp.isOk()) {
                    rescored = resp.output;
                }
            } catch (Throwable ignored) {
                rescored = null;
            }
        }

        if (rescored != null) {
            long ms = elapsed(t0);
            if (rescored.changed && rescored.text.length() == hwrVisIdx.length) {
                char[] merged = hwr.text.toCharArray();
                int changedCount = 0;
                for (int j = 0; j < hwrVisIdx.length; j++) {
                    int hi = hwrVisIdx[j];
                    char hc = merged[hi];
                    char rc = rescored.text.charAt(j);
                    if (Converter.isCjkChar(hc) && Converter.isCjkChar(rc) && rc != hc) {
                        merged[hi] = rc;
                        changedCount++;
                    }
                }
                if (changedCount > 0) {
                    Converter.Recognition out = new Converter.Recognition();
                    out.text = new String(merged);
                    out.candidates = hwr.candidates == null
                            ? new String[0] : hwr.candidates.clone();
                    out.start = hwr.start.clone();
                    out.end = hwr.end.clone();
                    out.ocrCorroborated = ocrCorroboratedLine || includeOcr;
                    out.extractedTerms = rescored.extractedTerms;
                    report(true, rescored.reason, changedCount, ms);
                    reportDiagnostic(hwrTop, hwrRunnerUp, ocrTop, ocrConf,
                            rescored.lexiconApplied, rescored.lmApplied,
                            rescored.scoreDelta, rescored.reason, out.text, ms);
                    return out;
                }
            }
            if (ocrCorroboratedLine) hwr.ocrCorroborated = true;
            if (!rescored.extractedTerms.isEmpty()) {
                hwr.extractedTerms = rescored.extractedTerms;
            }
            report(false, rescored.reason, 0, ms);
            reportDiagnostic(hwrTop, hwrRunnerUp, ocrTop, ocrConf,
                    rescored.lexiconApplied, rescored.lmApplied,
                    rescored.scoreDelta, rescored.reason, hwrTop, ms);
            return hwr;
        }

        // Fallback to demoted heuristic OcrTextAligner when rescore IPC is unavailable.
        if (response == null) {
            long ms = elapsed(t0);
            report(false, "ocr_unavailable", 0, ms);
            reportDiagnostic(hwrTop, hwrRunnerUp, ocrTop, ocrConf,
                    false, false, 0f, "ocr_unavailable", hwrTop, ms);
            return hwr;
        }
        OcrTextAligner.Result result;
        try {
            result = OcrTextAligner.align(hwr, points, response, image);
        } catch (Throwable t) {
            report(false, "align_exception", 0, elapsed(t0));
            return hwr;
        }
        long ms = elapsed(t0);
        report(result.applied, result.reason, result.changed, ms);
        if (result.fallbackAttempted) reportFallback(result, ms);
        Converter.Recognition outRec = result.recognition == null ? hwr : result.recognition;
        if (ocrCorroboratedLine && outRec != null) outRec.ocrCorroborated = true;
        reportDiagnostic(hwrTop, hwrRunnerUp, ocrTop, ocrConf,
                false, false, 0f, result.reason, outRec.text, ms);
        return outRec;
    }

    private static boolean hasValidCjkStrokeMap(Converter.Recognition hwr,
            int[] hwrVisIdx, List<List<Geom.Point>> points) {
        if (hwr.start == null || hwr.end == null || points == null) return false;
        int len = hwr.text.length();
        if (hwr.start.length != len || hwr.end.length != len) return false;
        int prevStart = -1;
        for (int j = 0; j < hwrVisIdx.length; j++) {
            int hi = hwrVisIdx[j];
            int s = hwr.start[hi];
            int e = hwr.end[hi];
            boolean valid = s >= 0 && e >= s && e < points.size();
            if (Converter.isCjkChar(hwr.text.charAt(hi)) && !valid) return false;
            if (valid) {
                if (s < prevStart) return false;
                prevStart = s;
            }
        }
        return true;
    }

    private void reportFallback(OcrTextAligner.Result result, long elapsedMs) {
        if (listener == null) return;
        try {
            listener.onOcrSpatialFallback(result.fallbackAccepted,
                    result.fallbackCategory == null ? "" : result.fallbackCategory,
                    result.applied ? result.changed : 0);
        } catch (Throwable ignored) {}
    }

    private void report(boolean applied, String reason, int changed, long elapsedMs) {
        if (listener == null) return;
        try {
            listener.onOcrResult(applied, reason == null ? "" : reason, changed, elapsedMs);
        } catch (Throwable ignored) {}
    }

    private void reportDiagnostic(String hwrTop, String hwrRunnerUp,
            String ocrTop, float ocrConf, boolean lexiconApplied, boolean lmApplied,
            float scoreDelta, String reason, String finalText, long elapsedMs) {
        if (listener == null) return;
        try {
            listener.onRescoreDiagnostic(hwrTop, hwrRunnerUp, ocrTop, ocrConf,
                    lexiconApplied, lmApplied, scoreDelta, reason, finalText, elapsedMs);
        } catch (Throwable ignored) {}
    }

    private static long elapsed(long t0) {
        return (System.nanoTime() - t0) / 1000000L;
    }
}
