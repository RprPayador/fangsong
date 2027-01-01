package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Verifies that a recognizer character-to-stroke map covers every candidate
 * stroke exactly once. A map that only covers part of the ink (for example a
 * Hanzi recognized while a trailing Latin stroke was ignored) must never drive
 * a full-line replacement, otherwise unmapped ink would be deleted.
 */
public final class MappingCoverage {
    /**
     * Minimum horizontal width ratio per character (relative to span height)
     * required for a merged multi-character cursive span to be geometrically
     * plausible (prevents a single glyph split into two overlapping chars).
     */
    public static final float MIN_CURSIVE_SPAN_WIDTH_PER_CHAR = 0.65f;

    /**
     * Contiguous character-to-stroke span formed by merging adjacent visible
     * characters that share a connected cursive stroke (start[i] <= prevEnd).
     */
    public static final class CursiveSpan {
        public final int charStart;
        public final int charEnd;
        public final int strokeStart;
        public final int strokeEnd;
        public final int charCount;

        CursiveSpan(int charStart, int charEnd, int strokeStart, int strokeEnd, int charCount) {
            this.charStart = charStart;
            this.charEnd = charEnd;
            this.strokeStart = strokeStart;
            this.strokeEnd = strokeEnd;
            this.charCount = charCount;
        }
    }

    private MappingCoverage() {}

    public static boolean fullCoverage(int[] start, int[] end, int textLength, int strokeCount) {
        if (start == null || end == null || strokeCount <= 0 || textLength <= 0) return false;
        if (start.length != textLength || end.length != textLength) return false;
        int expected = 0;
        int mapped = 0;
        for (int i = 0; i < textLength; i++) {
            int s = start[i];
            int e = end[i];
            if (s < 0 || e < s || e >= strokeCount) return false;
            if (s != expected) return false;
            expected = e + 1;
            mapped++;
        }
        return mapped > 0 && expected == strokeCount;
    }

    /**
     * Text-aware coverage check: skips unmapped whitespace characters
     * (start[i] < 0) while strictly requiring all visible characters to map
     * contiguously across 0 .. strokeCount - 1.
     */
    public static boolean fullCoverage(String text, int[] start, int[] end, int strokeCount) {
        if (text == null || text.length() == 0 || start == null || end == null
                || strokeCount <= 0) {
            return false;
        }
        int textLength = text.length();
        if (start.length != textLength || end.length != textLength) return false;
        int expected = 0;
        int mapped = 0;
        for (int i = 0; i < textLength; i++) {
            int s = start[i];
            int e = end[i];
            if (Character.isWhitespace(text.charAt(i))) {
                if (s < 0) continue;
                return false;
            }
            if (s < 0 || e < s || e >= strokeCount) return false;
            if (s != expected) return false;
            expected = e + 1;
            mapped++;
        }
        return mapped > 0 && expected == strokeCount;
    }

    /**
     * Merges adjacent visible characters that share a connected cursive stroke
     * ({@code s <= prevEnd} with monotonic {@code s >= prevStart}) into atomic
     * contiguous spans covering {@code 0 .. strokeCount - 1} with zero holes.
     * Returns null on any out-of-range, backwards jump, whitespace mapping, or
     * uncovered stroke.
     */
    public static List<CursiveSpan> mergeCursiveSpans(String text, int[] start, int[] end,
            int strokeCount) {
        if (text == null || text.length() == 0 || start == null || end == null
                || strokeCount <= 0) {
            return null;
        }
        int textLength = text.length();
        if (start.length != textLength || end.length != textLength) return null;
        ArrayList<CursiveSpan> spans = new ArrayList<CursiveSpan>();
        int curCharStart = -1;
        int curCharEnd = -1;
        int curStrokeStart = -1;
        int curStrokeEnd = -1;
        int curCharCount = 0;
        int prevStart = -1;
        int expectedNext = 0;
        for (int i = 0; i < textLength; i++) {
            int s = start[i];
            int e = end[i];
            if (Character.isWhitespace(text.charAt(i))) {
                if (s < 0) continue;
                return null;
            }
            if (s < 0 || e < s || e >= strokeCount) return null;
            if (curCharCount == 0) {
                if (s != 0) return null;
                curCharStart = i;
                curCharEnd = i;
                curStrokeStart = s;
                curStrokeEnd = e;
                curCharCount = 1;
                prevStart = s;
                expectedNext = e + 1;
                continue;
            }
            if (s < prevStart) return null;
            if (s <= curStrokeEnd) {
                // Connected cursive stroke shared with the preceding character.
                curCharEnd = i;
                if (e > curStrokeEnd) curStrokeEnd = e;
                curCharCount++;
                prevStart = s;
                expectedNext = curStrokeEnd + 1;
            } else if (s == expectedNext) {
                spans.add(new CursiveSpan(curCharStart, curCharEnd,
                        curStrokeStart, curStrokeEnd, curCharCount));
                curCharStart = i;
                curCharEnd = i;
                curStrokeStart = s;
                curStrokeEnd = e;
                curCharCount = 1;
                prevStart = s;
                expectedNext = e + 1;
            } else {
                // Uncovered stroke hole between spans.
                return null;
            }
        }
        if (curCharCount == 0 || expectedNext != strokeCount) return null;
        spans.add(new CursiveSpan(curCharStart, curCharEnd,
                curStrokeStart, curStrokeEnd, curCharCount));
        return spans;
    }

    /**
     * Full-coverage check allowing contiguous shared-stroke cursive spans.
     * Callers must still verify span geometry (width >= height * 0.65 * chars)
     * before replacing ink so a single split glyph cannot pass.
     */
    public static boolean fullCoverageWithCursiveSpans(String text, int[] start, int[] end,
            int strokeCount) {
        return mergeCursiveSpans(text, start, end, strokeCount) != null;
    }

    /** First stroke index covered by the map, or -1. */
    public static int firstStroke(int[] start) {
        if (start == null) return -1;
        int min = Integer.MAX_VALUE;
        for (int s : start) if (s >= 0 && s < min) min = s;
        return min == Integer.MAX_VALUE ? -1 : min;
    }
}
