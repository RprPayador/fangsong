package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Conservative alignment of PP-OCRv5 text to Samsung HWR's per-character stroke
 * ranges. The OCR result never repartitions strokes: a character may only be
 * replaced where Samsung already supplied a reliable stroke range for it, the
 * visible character counts agree, writing order and CTC horizontal centres
 * match the HWR stroke box, and that single character has its own reliable
 * evidence.
 *
 * Evidence is per character, not per line. A whole-line confidence gate is
 * wrong for this use: the real "卢玉倩" sample has a correctly recognised but
 * visually ambiguous third glyph, and a long line with one weak character
 * would otherwise discard every other character's independent evidence.
 * A character is replaced only when
 *   - its own CTC probability and its margin over the runner-up token both
 *     clear {@link #MIN_CHAR_CONFIDENCE} / {@link #MIN_CHAR_MARGIN},
 *   - its CTC interval overlaps the HWR stroke box and its centre is close,
 *   - the line-level mean probability clears {@link #MIN_LINE_CONFIDENCE},
 *     which is a coarse sanity check, not a per-character decision.
 * Non-CJK positions (punctuation, Latin/formula ink) always keep the HWR
 * character, and characters that fail the checks keep the HWR character too.
 */
public final class OcrTextAligner {
    /** Coarse line sanity check only; individual characters decide replacement. */
    public static final float MIN_LINE_CONFIDENCE = 0.35f;
    /** Per-character CTC probability for the emitted token. */
    public static final float MIN_CHAR_CONFIDENCE = 0.60f;
    /** Per-character probability margin over the runner-up token. */
    public static final float MIN_CHAR_MARGIN = 0.35f;
    public static final float MAX_CENTER_DEVIATION = 0.15f;
    public static final float ORDER_EPSILON = 0.02f;
    public static final float BOX_OVERLAP_MARGIN = 0.10f;
    /**
     * Whole-line spatial fallback thresholds for a single-row selection whose
     * HWR reading has no CJK or a different visible character count. This path
     * repartitions the strokes from OCR x intervals alone, so it requires much
     * stronger evidence than the one-to-one HWR alignment above.
     */
    public static final float FALLBACK_MIN_LINE_CONFIDENCE = 0.80f;
    public static final float FALLBACK_MIN_CHAR_CONFIDENCE = 0.80f;
    public static final float FALLBACK_MIN_CHAR_MARGIN = 0.50f;
    /** Outer half-width multiplier (of median pitch / line height) for edge characters. */
    public static final float FALLBACK_OUTER_HALF_RATIO = 0.75f;
    /** Conservative half-width around interior center midpoints treated as ambiguous. */
    public static final float FALLBACK_MID_AMBIGUITY_RATIO = 0.04f;
    /**
     * Corroborated thresholds used ONLY when a Samsung HWR N-best candidate
     * (cands[1..4]) independently agrees with offline PP-OCRv5.
     */
    public static final float CONSENSUS_MIN_CHAR_CONFIDENCE = 0.45f;
    public static final float CONSENSUS_MIN_CHAR_MARGIN = 0.15f;
    public static final float CONSENSUS_FALLBACK_MIN_LINE_CONFIDENCE = 0.65f;
    public static final float CONSENSUS_FALLBACK_MIN_CHAR_CONFIDENCE = 0.60f;
    public static final float CONSENSUS_FALLBACK_MIN_CHAR_MARGIN = 0.30f;
    private static final int MAX_NBEST_CANDIDATES = 5;

    private OcrTextAligner() {}

    public static final class Result {
        public final Converter.Recognition recognition;
        public final boolean applied;
        public final String reason;
        public final int changed;
        /** Per visible position: true when the OCR character was accepted. */
        public final boolean[] accepted;
        /** True when the whole-line spatial fallback was attempted. */
        public final boolean fallbackAttempted;
        /** True when the spatial fallback produced a usable recognition map. */
        public final boolean fallbackAccepted;
        /** Bounded category only (no recognized text), empty when not attempted. */
        public final String fallbackCategory;

        Result(Converter.Recognition recognition, boolean applied, String reason, int changed,
                boolean[] accepted) {
            this(recognition, applied, reason, changed, accepted, false, false, "");
        }

        Result(Converter.Recognition recognition, boolean applied, String reason, int changed,
                boolean[] accepted, boolean fallbackAttempted, boolean fallbackAccepted,
                String fallbackCategory) {
            this.recognition = recognition;
            this.applied = applied;
            this.reason = reason;
            this.changed = changed;
            this.accepted = accepted == null ? new boolean[0] : accepted;
            this.fallbackAttempted = fallbackAttempted;
            this.fallbackAccepted = fallbackAccepted;
            this.fallbackCategory = fallbackCategory == null ? "" : fallbackCategory;
        }
    }

    private static Result reject(Converter.Recognition hwr, String reason) {
        return new Result(hwr, false, reason, 0, null);
    }

    private static Result rejectWithFallback(Converter.Recognition hwr, String reason,
            String category) {
        return new Result(hwr, false, reason, 0, null, true, false, category);
    }

    private static final class SpatialResult {
        final Result result;
        final String category;

        SpatialResult(Result result, String category) {
            this.result = result;
            this.category = category;
        }
    }

    /**
     * Maps an IPC status to a stable reason prefix and appends a short
     * sanitized detail category (exception class / code) so a failing device
     * request is diagnosable without ever carrying user text or bitmaps.
     */
    static String statusReason(int status, String detail) {
        String prefix;
        switch (status) {
            case OcrProtocol.STATUS_TIMEOUT: prefix = "ocr_timeout"; break;
            case OcrProtocol.STATUS_UNAVAILABLE: prefix = "ocr_unavailable"; break;
            case OcrProtocol.STATUS_BUSY: prefix = "ocr_busy"; break;
            case OcrProtocol.STATUS_BAD_INPUT: prefix = "ocr_bad_input"; break;
            default: prefix = "ocr_error"; break;
        }
        String cat = sanitizeDetail(detail);
        return cat.isEmpty() ? prefix : prefix + ":" + cat;
    }

    /** Printable ASCII only, bounded: categories/codes, never user content. */
    static String sanitizeDetail(String detail) {
        if (detail == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < detail.length() && sb.length() < 48; i++) {
            char c = detail.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.'
                    || c == ':') {
                sb.append(c);
            } else if (c == ' ' || c == '(' || c == ')') {
                sb.append('_');
            }
        }
        return sb.toString();
    }

    public static Result align(Converter.Recognition hwr, List<List<Geom.Point>> points,
            OcrResponse response, LineImage image) {
        if (hwr == null || hwr.text == null || hwr.text.length() == 0) {
            return reject(hwr, "hwr_empty");
        }
        if (points == null || image == null) return reject(hwr, "invalid_input");
        int textLen = hwr.text.length();
        if (hwr.start == null || hwr.end == null
                || hwr.start.length != textLen || hwr.end.length != textLen) {
            return reject(hwr, "hwr_map_invalid");
        }
        if (response == null) return reject(hwr, "ocr_unavailable");
        if (!response.isOk()) return reject(hwr, statusReason(response.status, response.detail));
        OcrResult ocr = response.result;
        if (ocr.text == null || ocr.text.length() == 0) return reject(hwr, "ocr_empty");
        int ocrLen = ocr.text.length();
        if (ocr.charConfidence.length != ocrLen || ocr.charStartX.length != ocrLen
                || ocr.charEndX.length != ocrLen) {
            return reject(hwr, "ocr_shape_mismatch");
        }
        if (!Geom.finite(ocr.confidence) || ocr.confidence < MIN_LINE_CONFIDENCE) {
            return reject(hwr, "low_confidence");
        }

        ArrayList<Integer> hIdx = new ArrayList<Integer>();
        ArrayList<Integer> ocrIdx = new ArrayList<Integer>();
        for (int i = 0; i < textLen; i++) {
            if (!Character.isWhitespace(hwr.text.charAt(i))) hIdx.add(i);
        }
        for (int i = 0; i < ocrLen; i++) {
            if (!Character.isWhitespace(ocr.text.charAt(i))) ocrIdx.add(i);
        }
        if (hIdx.size() != ocrIdx.size()) {
            return fallbackOrReject(hwr, points, ocr, image, ocrIdx, "ocr_count_mismatch");
        }
        if (hIdx.isEmpty() || hIdx.size() > OcrProtocol.MAX_TEXT_CHARS) {
            return fallbackOrReject(hwr, points, ocr, image, ocrIdx, "ocr_count_mismatch");
        }

        boolean anyCjk = false;
        for (int j = 0; j < hIdx.size(); j++) {
            if (Converter.isCjkChar(hwr.text.charAt(hIdx.get(j)))) { anyCjk = true; break; }
        }
        if (!anyCjk) {
            return fallbackOrReject(hwr, points, ocr, image, ocrIdx, "no_cjk");
        }

        int n = hIdx.size();
        int[] strokeStart = new int[n];
        int[] strokeEnd = new int[n];
        int prevStrokeStart = -1;
        int prevStrokeEnd = -1;
        boolean hasSharedCursive = false;
        for (int j = 0; j < n; j++) {
            int hi = hIdx.get(j);
            char hc = hwr.text.charAt(hi);
            int s = hwr.start[hi];
            int e = hwr.end[hi];
            boolean valid = s >= 0 && e >= s && e < points.size();
            boolean cjk = Converter.isCjkChar(hc);
            if (cjk && !valid) return reject(hwr, "hwr_map_invalid");
            if (valid) {
                if (s < prevStrokeStart) return reject(hwr, "hwr_map_overlap");
                if (s <= prevStrokeEnd) {
                    hasSharedCursive = true;
                }
                prevStrokeStart = s;
                if (e > prevStrokeEnd) prevStrokeEnd = e;
            }
            strokeStart[j] = valid ? s : -1;
            strokeEnd[j] = valid ? e : -1;
        }

        // Build per-position HWR boxes, merging adjacent characters that share
        // a connected cursive stroke into contiguous horizontal sub-boxes while
        // rejecting non-contiguous holes or geometrically invalid overlaps.
        Geom.Box[] hwrBoxes = new Geom.Box[n];
        if (!hasSharedCursive) {
            for (int j = 0; j < n; j++) {
                if (strokeStart[j] < 0) continue;
                hwrBoxes[j] = strokeBox(points, strokeStart[j], strokeEnd[j]);
                if (hwrBoxes[j] == null) return reject(hwr, "geometry_invalid");
            }
        } else {
            int j = 0;
            while (j < n) {
                if (strokeStart[j] < 0) {
                    j++;
                    continue;
                }
                int spanStart = j;
                int spanEnd = j;
                int spanS = strokeStart[j];
                int spanE = strokeEnd[j];
                while (spanEnd + 1 < n && strokeStart[spanEnd + 1] >= 0
                        && strokeStart[spanEnd + 1] <= spanE) {
                    spanEnd++;
                    if (strokeEnd[spanEnd] > spanE) spanE = strokeEnd[spanEnd];
                }
                int spanLen = spanEnd - spanStart + 1;
                if (spanLen == 1) {
                    hwrBoxes[spanStart] = strokeBox(points, spanS, spanE);
                    if (hwrBoxes[spanStart] == null) return reject(hwr, "geometry_invalid");
                } else {
                    // Any merged cursive span must stay contiguous with its
                    // neighbouring strokes (no skipped strokes / holes).
                    for (int k = spanEnd + 1; k < n; k++) {
                        if (strokeStart[k] >= 0) {
                            if (strokeStart[k] > spanE + 1) {
                                return reject(hwr, "hwr_map_overlap");
                            }
                            break;
                        }
                    }
                    Geom.Box spanBox = strokeBox(points, spanS, spanE);
                    if (!TextRunGuard.isValidCursiveSpanGeometry(points, strokeStart, strokeEnd,
                            spanStart, spanEnd, spanBox, spanLen)) {
                        return reject(hwr, "hwr_map_overlap");
                    }
                    float subW = spanBox.width() / spanLen;
                    for (int m = 0; m < spanLen; m++) {
                        hwrBoxes[spanStart + m] = new Geom.Box(
                                spanBox.left + subW * m,
                                spanBox.top,
                                spanBox.left + subW * (m + 1),
                                spanBox.bottom);
                    }
                }
                j = spanEnd + 1;
            }
        }

        // Geometry must be consistent for every position before any text is
        // merged: a shifted or reordered OCR box means the two results do not
        // describe the same layout, so nothing is trusted.
        float prevHwrCenter = Float.NaN;
        float prevOcrCenter = Float.NaN;
        float[] hwrCenters = new float[n];
        for (int j = 0; j < n; j++) {
            int oi = ocrIdx.get(j);
            float c0 = ocr.charStartX[oi];
            float c1 = ocr.charEndX[oi];
            if (!Geom.finite(c0) || !Geom.finite(c1) || c1 < c0
                    || c0 < -0.02f || c1 > 1.02f) {
                return reject(hwr, "geometry_invalid");
            }
            float ocrCenter = (c0 + c1) * 0.5f;
            if (Geom.finite(prevOcrCenter) && ocrCenter < prevOcrCenter - ORDER_EPSILON) {
                return reject(hwr, "geometry_order");
            }
            prevOcrCenter = ocrCenter;
            if (strokeStart[j] < 0) {
                // No stroke box to compare against (non-CJK without a map).
                hwrCenters[j] = Float.NaN;
                continue;
            }
            Geom.Box box = hwrBoxes[j];
            if (box == null) return reject(hwr, "geometry_invalid");
            float hwrCenter = image.projectX(box.centerX());
            float hwrLeft = image.projectX(box.left);
            float hwrRight = image.projectX(box.right);
            if (!Geom.finite(hwrCenter) || !Geom.finite(hwrLeft) || !Geom.finite(hwrRight)) {
                return reject(hwr, "geometry_invalid");
            }
            if (Geom.finite(prevHwrCenter) && hwrCenter < prevHwrCenter - ORDER_EPSILON) {
                return reject(hwr, "geometry_order");
            }
            prevHwrCenter = hwrCenter;
            hwrCenters[j] = hwrCenter;
            if (Math.abs(ocrCenter - hwrCenter) > MAX_CENTER_DEVIATION) {
                return reject(hwr, "geometry_mismatch");
            }
            if (c1 < hwrLeft - BOX_OVERLAP_MARGIN || c0 > hwrRight + BOX_OVERLAP_MARGIN) {
                return reject(hwr, "geometry_mismatch");
            }
        }

        char[] merged = hwr.text.toCharArray();
        boolean[] accepted = new boolean[n];
        int changed = 0;
        int rejected = 0;
        String lastReject = "";
        for (int j = 0; j < n; j++) {
            int hi = hIdx.get(j);
            int oi = ocrIdx.get(j);
            char hc = hwr.text.charAt(hi);
            char oc = ocr.text.charAt(oi);
            boolean ocrCjk = Converter.isCjkChar(oc);
            boolean hwrCjk = Converter.isCjkChar(hc);
            // Punctuation, Latin and formula characters stay as HWR saw them.
            if (!ocrCjk || !hwrCjk) continue;
            float conf = ocr.charConfidence[oi];
            float margin = ocr.charMargin != null && oi < ocr.charMargin.length
                    ? ocr.charMargin[oi] : Float.NaN;
            boolean nbestConsensus = candidateAgreesChar(hwr.candidates, n, j, oc);
            float minCharConf = nbestConsensus ? CONSENSUS_MIN_CHAR_CONFIDENCE : MIN_CHAR_CONFIDENCE;
            float minCharMargin = nbestConsensus ? CONSENSUS_MIN_CHAR_MARGIN : MIN_CHAR_MARGIN;
            if (!Geom.finite(conf) || conf < minCharConf) {
                rejected++;
                lastReject = "low_char_confidence";
                continue;
            }
            if (!Geom.finite(margin) || margin < minCharMargin) {
                rejected++;
                lastReject = "low_char_margin";
                continue;
            }
            accepted[j] = true;
            if (oc != hc) {
                merged[hi] = oc;
                changed++;
            }
        }
        if (changed == 0) {
            // Nothing safely replaceable: report why without touching the text.
            if (rejected > 0) return reject(hwr, lastReject);
            return new Result(hwr, false, "no_change", 0, accepted);
        }

        Converter.Recognition out = new Converter.Recognition();
        out.text = new String(merged);
        out.candidates = hwr.candidates == null ? new String[0] : hwr.candidates.clone();
        out.start = hwr.start.clone();
        out.end = hwr.end.clone();
        out.ocrCorroborated = true;
        return new Result(out, true, "aligned", changed, accepted);
    }

    private static Result fallbackOrReject(Converter.Recognition hwr,
            List<List<Geom.Point>> points, OcrResult ocr, LineImage image,
            List<Integer> ocrIdx, String originalReason) {
        SpatialResult fallback = spatialFallback(hwr, points, ocr, image, ocrIdx);
        if (fallback.result != null && fallback.result.applied) return fallback.result;
        return rejectWithFallback(hwr, originalReason, fallback.category);
    }

    /**
     * Conservative whole-line OCR fallback for one-row selections: map the OCR
     * character x intervals (inverse LineImage transform) onto ordered
     * contiguous stroke groups. Every stroke must be covered exactly once, each
     * group must be glyph-sized and left-to-right ordered, and every character
     * must have high confidence/margin. Anything ambiguous returns null and the
     * caller keeps the original ink. No recognized text is ever logged here.
     */
    private static SpatialResult spatialFallback(Converter.Recognition hwr,
            List<List<Geom.Point>> points, OcrResult ocr, LineImage image,
            List<Integer> ocrIdx) {
        if (points == null || points.isEmpty() || image == null) {
            return new SpatialResult(null, "invalid_input");
        }
        if (ocrIdx == null || ocrIdx.isEmpty() || ocrIdx.size() > OcrProtocol.MAX_TEXT_CHARS) {
            return new SpatialResult(null, "char_count");
        }
        int n = ocrIdx.size();
        StringBuilder ocrVisSb = new StringBuilder(n);
        for (int j = 0; j < n; j++) ocrVisSb.append(ocr.text.charAt(ocrIdx.get(j)));
        boolean nbestConsensus = hwr != null
                && hasCandidateConsensus(hwr.candidates, ocrVisSb.toString());
        float minLineConf = nbestConsensus
                ? CONSENSUS_FALLBACK_MIN_LINE_CONFIDENCE : FALLBACK_MIN_LINE_CONFIDENCE;
        float minCharConf = nbestConsensus
                ? CONSENSUS_FALLBACK_MIN_CHAR_CONFIDENCE : FALLBACK_MIN_CHAR_CONFIDENCE;
        float minCharMargin = nbestConsensus
                ? CONSENSUS_FALLBACK_MIN_CHAR_MARGIN : FALLBACK_MIN_CHAR_MARGIN;
        if (!Geom.finite(ocr.confidence)
                || ocr.confidence < minLineConf) {
            return new SpatialResult(null, "low_line_confidence");
        }
        if (SelectionMath.spatialRows(points) != 1) {
            return new SpatialResult(null, "not_single_row");
        }
        char[] chars = new char[n];
        float[] startX = new float[n];
        float[] endX = new float[n];
        float[] centerX = new float[n];
        for (int j = 0; j < n; j++) {
            int oi = ocrIdx.get(j);
            char ch = ocr.text.charAt(oi);
            if (!Converter.isCjkChar(ch)) {
                return new SpatialResult(null, "non_cjk");
            }
            float conf = ocr.charConfidence[oi];
            float margin = ocr.charMargin != null && oi < ocr.charMargin.length
                    ? ocr.charMargin[oi] : Float.NaN;
            if (!Geom.finite(conf) || conf < minCharConf) {
                return new SpatialResult(null, "low_char_confidence");
            }
            if (!Geom.finite(margin) || margin < minCharMargin) {
                return new SpatialResult(null, "low_char_margin");
            }
            float c0 = ocr.charStartX[oi];
            float c1 = ocr.charEndX[oi];
            if (!Geom.finite(c0) || !Geom.finite(c1) || c1 <= c0
                    || c0 < -0.02f || c1 > 1.02f) {
                return new SpatialResult(null, "geometry_invalid");
            }
            if (j > 0) {
                float prevCenter = (startX[j - 1] + endX[j - 1]) * 0.5f;
                float center = (c0 + c1) * 0.5f;
                if (c0 < endX[j - 1] - ORDER_EPSILON || center <= prevCenter) {
                    return new SpatialResult(null, "geometry_order");
                }
            }
            chars[j] = ch;
            startX[j] = c0;
            endX[j] = c1;
            centerX[j] = (c0 + c1) * 0.5f;
        }
        int strokeCount = points.size();
        Geom.Box[] boxes = new Geom.Box[strokeCount];
        float[] strokeCenters = new float[strokeCount];
        float lineTop = Float.POSITIVE_INFINITY;
        float lineBottom = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < strokeCount; i++) {
            List<Geom.Point> pts = points.get(i);
            if (Geom.shapeOf(pts) == null) {
                return new SpatialResult(null, "geometry_invalid");
            }
            try {
                boxes[i] = Geom.bbox(pts);
            } catch (IllegalArgumentException e) {
                return new SpatialResult(null, "geometry_invalid");
            }
            strokeCenters[i] = boxes[i].centerX();
            if (boxes[i].top < lineTop) lineTop = boxes[i].top;
            if (boxes[i].bottom > lineBottom) lineBottom = boxes[i].bottom;
        }
        float lineHeight = lineBottom >= lineTop ? (lineBottom - lineTop) : 0f;
        // Convert OCR normalized x intervals back into source coordinates and
        // treat each CTC peak interval as a horizontal character centre anchor.
        float[] srcStart = new float[n];
        float[] srcEnd = new float[n];
        float[] srcCenter = new float[n];
        for (int j = 0; j < n; j++) {
            float s0 = image.sourceLeft
                    + (startX[j] * image.modelSpan - image.margin) / image.scale;
            float s1 = image.sourceLeft
                    + (endX[j] * image.modelSpan - image.margin) / image.scale;
            if (!Geom.finite(s0) || !Geom.finite(s1) || s1 <= s0) {
                return new SpatialResult(null, "geometry_invalid");
            }
            srcStart[j] = s0;
            srcEnd[j] = s1;
            srcCenter[j] = (s0 + s1) * 0.5f;
            if (j > 0 && srcCenter[j] <= srcCenter[j - 1]) {
                return new SpatialResult(null, "geometry_order");
            }
        }
        float medianPitch = 0f;
        float[] midBounds = n > 1 ? new float[n - 1] : new float[0];
        float[] midAmbiguity = n > 1 ? new float[n - 1] : new float[0];
        if (n > 1) {
            float[] pitches = new float[n - 1];
            for (int j = 0; j < n - 1; j++) {
                float gap = srcCenter[j + 1] - srcCenter[j];
                pitches[j] = gap;
                midBounds[j] = (srcCenter[j] + srcCenter[j + 1]) * 0.5f;
                midAmbiguity[j] = Math.max(0.5f, gap * FALLBACK_MID_AMBIGUITY_RATIO);
            }
            medianPitch = median(pitches);
        }
        float outerScale = n > 1 ? Math.max(medianPitch, lineHeight) : lineHeight;
        float outerHalf = Math.max(2f, outerScale * FALLBACK_OUTER_HALF_RATIO);
        float[] slotLeft = new float[n];
        float[] slotRight = new float[n];
        for (int j = 0; j < n; j++) {
            slotLeft[j] = j == 0
                    ? Math.min(srcStart[0], srcCenter[0] - outerHalf)
                    : midBounds[j - 1];
            slotRight[j] = j == n - 1
                    ? Math.max(srcEnd[n - 1], srcCenter[n - 1] + outerHalf)
                    : midBounds[j];
        }
        int[] minIdx = new int[n];
        int[] maxIdx = new int[n];
        int[] counts = new int[n];
        for (int j = 0; j < n; j++) {
            minIdx[j] = Integer.MAX_VALUE;
            maxIdx[j] = -1;
        }
        for (int i = 0; i < strokeCount; i++) {
            float x = strokeCenters[i];
            if (x < slotLeft[0] || x > slotRight[n - 1]) {
                return new SpatialResult(null, "mapping_uncovered");
            }
            int rawHits = 0;
            for (int j = 0; j < n; j++) {
                if (x >= srcStart[j] - 0.5f && x <= srcEnd[j] + 0.5f) {
                    rawHits++;
                    if (rawHits > 1) return new SpatialResult(null, "mapping_ambiguous");
                }
            }
            // Check if a wide connected cursive stroke spans 2+ consecutive
            // OCR character centers horizontally.
            int spanFirst = -1;
            int spanLast = -1;
            float strokeW = boxes[i].width();
            float strokeH = Math.max(1f, Math.max(boxes[i].height(), lineHeight * 0.5f));
            if (n >= 2 && strokeW >= strokeH
                    * MappingCoverage.MIN_CURSIVE_SPAN_WIDTH_PER_CHAR * 2f) {
                for (int j = 0; j < n; j++) {
                    if (boxes[i].left <= srcCenter[j] && boxes[i].right >= srcCenter[j]) {
                        if (spanFirst < 0) spanFirst = j;
                        spanLast = j;
                    }
                }
                int coveredChars = spanFirst >= 0 ? (spanLast - spanFirst + 1) : 0;
                if (coveredChars < 2 || strokeW < strokeH
                        * MappingCoverage.MIN_CURSIVE_SPAN_WIDTH_PER_CHAR * coveredChars) {
                    spanFirst = -1;
                    spanLast = -1;
                }
            }
            if (spanFirst >= 0 && spanLast > spanFirst) {
                for (int j = spanFirst; j <= spanLast; j++) {
                    counts[j]++;
                    if (i < minIdx[j]) minIdx[j] = i;
                    if (i > maxIdx[j]) maxIdx[j] = i;
                }
                continue;
            }
            for (int j = 0; j < n - 1; j++) {
                if (Math.abs(x - midBounds[j]) <= midAmbiguity[j]) {
                    return new SpatialResult(null, "mapping_ambiguous");
                }
            }
            int found = -1;
            for (int j = 0; j < n; j++) {
                if (x >= slotLeft[j] && x <= slotRight[j]) {
                    if (found >= 0) return new SpatialResult(null, "mapping_ambiguous");
                    found = j;
                }
            }
            if (found < 0) return new SpatialResult(null, "mapping_uncovered");
            counts[found]++;
            if (i < minIdx[found]) minIdx[found] = i;
            if (i > maxIdx[found]) maxIdx[found] = i;
        }
        int[] starts = new int[n];
        int[] ends = new int[n];
        int expected = 0;
        int prevMin = -1;
        for (int j = 0; j < n; j++) {
            if (counts[j] == 0) return new SpatialResult(null, "mapping_uncovered");
            if (maxIdx[j] - minIdx[j] + 1 != counts[j]) {
                return new SpatialResult(null, "mapping_noncontiguous");
            }
            if (j == 0) {
                if (minIdx[j] != 0) return new SpatialResult(null, "mapping_order");
            } else {
                if (minIdx[j] < prevMin || minIdx[j] > expected) {
                    return new SpatialResult(null, "mapping_order");
                }
            }
            starts[j] = minIdx[j];
            ends[j] = maxIdx[j];
            prevMin = minIdx[j];
            if (maxIdx[j] + 1 > expected) expected = maxIdx[j] + 1;
        }
        if (expected != strokeCount) {
            return new SpatialResult(null, "mapping_coverage");
        }
        boolean[] glyphOk = TextRunGuard.acceptable(points, starts, ends, 0, n - 1,
                TextRunGuard.CURSIVE_MAX_OVERLAP_RATIO);
        Geom.Box[] evalBoxes = new Geom.Box[n];
        int jIdx = 0;
        while (jIdx < n) {
            int spStart = jIdx;
            int spEnd = jIdx;
            int spS = starts[jIdx];
            int spE = ends[jIdx];
            while (spEnd + 1 < n && starts[spEnd + 1] <= spE) {
                spEnd++;
                if (ends[spEnd] > spE) spE = ends[spEnd];
            }
            Geom.Box spBox = null;
            for (int k = spS; k <= spE; k++) {
                if (spBox == null) spBox = boxes[k].copy();
                else spBox.include(boxes[k]);
            }
            int spLen = spEnd - spStart + 1;
            if (spBox != null) {
                if (spLen == 1) {
                    evalBoxes[spStart] = spBox;
                } else {
                    float subW = spBox.width() / spLen;
                    for (int m = 0; m < spLen; m++) {
                        evalBoxes[spStart + m] = new Geom.Box(
                                spBox.left + subW * m, spBox.top,
                                spBox.left + subW * (m + 1), spBox.bottom);
                    }
                }
            }
            jIdx = spEnd + 1;
        }
        float prevCharCenter = Float.NaN;
        for (int j = 0; j < n; j++) {
            if (!glyphOk[j]) return new SpatialResult(null, "glyph_geometry");
            Geom.Box charBox = evalBoxes[j];
            if (charBox == null) return new SpatialResult(null, "glyph_geometry");
            float hwrCenter = image.projectX(charBox.centerX());
            float hwrLeft = image.projectX(charBox.left);
            float hwrRight = image.projectX(charBox.right);
            if (!Geom.finite(hwrCenter) || !Geom.finite(hwrLeft) || !Geom.finite(hwrRight)) {
                return new SpatialResult(null, "geometry_invalid");
            }
            if (Geom.finite(prevCharCenter) && charBox.centerX() <= prevCharCenter) {
                return new SpatialResult(null, "glyph_order");
            }
            prevCharCenter = charBox.centerX();
            if (Math.abs(centerX[j] - hwrCenter) > MAX_CENTER_DEVIATION) {
                return new SpatialResult(null, "geometry_mismatch");
            }
            if (endX[j] < hwrLeft - BOX_OVERLAP_MARGIN
                    || startX[j] > hwrRight + BOX_OVERLAP_MARGIN) {
                return new SpatialResult(null, "geometry_mismatch");
            }
        }
        Converter.Recognition out = new Converter.Recognition();
        out.text = new String(chars);
        out.candidates = hwr.candidates == null
                ? new String[]{out.text} : hwr.candidates.clone();
        out.start = starts;
        out.end = ends;
        out.ocrCorroborated = true;
        boolean[] accepted = new boolean[n];
        for (int j = 0; j < n; j++) accepted[j] = true;
        Result result = new Result(out, true, "spatial_fallback", n, accepted,
                true, true, "accepted");
        return new SpatialResult(result, "accepted");
    }

    private static boolean candidateAgreesChar(String[] candidates, int expectedVisibleCount,
            int visiblePos, char oc) {
        if (candidates == null || candidates.length <= 1) return false;
        int limit = Math.min(MAX_NBEST_CANDIDATES, candidates.length);
        for (int c = 1; c < limit; c++) {
            String cand = candidates[c];
            if (cand == null || cand.isEmpty()) continue;
            int visCount = 0;
            char atPos = 0;
            for (int i = 0; i < cand.length(); i++) {
                char ch = cand.charAt(i);
                if (Character.isWhitespace(ch)) continue;
                if (visCount == visiblePos) atPos = ch;
                visCount++;
            }
            if (visCount == expectedVisibleCount && atPos == oc) return true;
        }
        return false;
    }

    private static boolean hasCandidateConsensus(String[] candidates, String ocrVisible) {
        if (candidates == null || candidates.length <= 1
                || ocrVisible == null || ocrVisible.isEmpty()) {
            return false;
        }
        int limit = Math.min(MAX_NBEST_CANDIDATES, candidates.length);
        for (int c = 1; c < limit; c++) {
            String cand = candidates[c];
            if (cand == null || cand.isEmpty()) continue;
            StringBuilder sb = new StringBuilder(cand.length());
            for (int i = 0; i < cand.length(); i++) {
                char ch = cand.charAt(i);
                if (!Character.isWhitespace(ch)) sb.append(ch);
            }
            if (ocrVisible.equals(sb.toString())) return true;
        }
        return false;
    }

    private static float median(float[] values) {
        if (values == null || values.length == 0) return 0f;
        float[] sorted = values.clone();
        java.util.Arrays.sort(sorted);
        int n = sorted.length;
        return n % 2 == 1 ? sorted[n / 2]
                : (sorted[n / 2 - 1] + sorted[n / 2]) * 0.5f;
    }

    private static Geom.Box strokeBox(List<List<Geom.Point>> points, int start, int end) {
        if (points == null || start < 0 || end < start || end >= points.size()) return null;
        ArrayList<Geom.Point> sub = new ArrayList<Geom.Point>();
        for (int k = start; k <= end; k++) {
            List<Geom.Point> pts = points.get(k);
            if (pts == null) return null;
            sub.addAll(pts);
        }
        try {
            return Geom.bbox(sub);
        } catch (IllegalArgumentException bad) {
            return null;
        }
    }
}
