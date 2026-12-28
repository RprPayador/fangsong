package com.ruisui.fangsong.core;

/**
 * Verifies that a recognizer character-to-stroke map covers every candidate
 * stroke exactly once. A map that only covers part of the ink (for example a
 * Hanzi recognized while a trailing Latin stroke was ignored) must never drive
 * a full-line replacement, otherwise unmapped ink would be deleted.
 */
public final class MappingCoverage {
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

    /** First stroke index covered by the map, or -1. */
    public static int firstStroke(int[] start) {
        if (start == null) return -1;
        int min = Integer.MAX_VALUE;
        for (int s : start) if (s >= 0 && s < min) min = s;
        return min == Integer.MAX_VALUE ? -1 : min;
    }
}
