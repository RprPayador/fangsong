package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Plans safe mixed-line conversion. Only contiguous CJK runs whose character
 * to stroke ranges come from candidate zero and are complete, ordered and
 * non-overlapping are converted; Latin, digits, punctuation, whitespace and
 * unmapped ink are never in a removal list. Any doubt rejects the whole plan.
 */
public final class MixedPlanner {
    private MixedPlanner() {}

    public static final class Run {
        public final String text;
        public final int charStart;
        public final int strokeStart;
        public final int strokeEnd;

        Run(String text, int charStart, int strokeStart, int strokeEnd) {
            this.text = text;
            this.charStart = charStart;
            this.strokeStart = strokeStart;
            this.strokeEnd = strokeEnd;
        }
    }

    public interface GlyphLookup {
        boolean hasGlyph(char ch);
    }

    /**
     * Returns null when the plan is unsafe (missing map, bad range, overlap,
     * missing glyph or no CJK run). An empty list means "nothing to convert".
     */
    public static List<Run> plan(String text, int[] start, int[] end, int strokeCount,
            GlyphLookup glyphs) {
        if (text == null || text.length() == 0 || start == null || end == null
                || start.length != text.length() || end.length != text.length()
                || strokeCount <= 0 || glyphs == null) {
            return null;
        }
        // Validate writing-order monotonicity across all visible characters and
        // record every stroke index occupied by mapped non-CJK characters so a
        // CJK run can never overlap or silently remove non-CJK ink.
        boolean[] nonCjkOccupied = new boolean[strokeCount];
        int prevCharEnd = -1;
        for (int idx = 0; idx < text.length(); idx++) {
            char ch = text.charAt(idx);
            if (Character.isWhitespace(ch)) continue;
            int s = start[idx];
            int e = end[idx];
            if (Converter.isCjkChar(ch)) {
                if (!glyphs.hasGlyph(ch)) return null;
                if (s < 0 || e < s || e >= strokeCount) return null;
                if (s <= prevCharEnd) return null;
                prevCharEnd = e;
            } else if (s >= 0) {
                if (e < s || e >= strokeCount) return null;
                if (s <= prevCharEnd) return null;
                prevCharEnd = e;
                for (int k = s; k <= e; k++) nonCjkOccupied[k] = true;
            } else if (e >= 0) {
                return null;
            }
        }
        ArrayList<Run> runs = new ArrayList<Run>();
        int previousRunEnd = -1;
        int i = 0;
        while (i < text.length()) {
            char ch = text.charAt(i);
            if (!Converter.isCjkChar(ch)) {
                i++;
                continue;
            }
            int runCharStart = i;
            int runStrokeStart = -1;
            int runStrokeEnd = -1;
            StringBuilder run = new StringBuilder();
            while (i < text.length() && Converter.isCjkChar(text.charAt(i))) {
                char cjk = text.charAt(i);
                if (!glyphs.hasGlyph(cjk)) return null;
                int s = start[i];
                int e = end[i];
                if (s < 0 || e < s || e >= strokeCount) return null;
                if (runStrokeStart >= 0 && s != runStrokeEnd + 1) return null;
                for (int k = s; k <= e; k++) {
                    if (nonCjkOccupied[k]) return null;
                }
                if (runStrokeStart < 0) runStrokeStart = s;
                runStrokeEnd = e;
                run.append(cjk);
                i++;
            }
            if (runStrokeStart <= previousRunEnd) return null;
            previousRunEnd = runStrokeEnd;
            runs.add(new Run(run.toString(), runCharStart, runStrokeStart, runStrokeEnd));
        }
        return runs;
    }

    /** True when the recognition text contains any non-CJK visible character. */
    public static boolean hasNonCjkText(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (!Character.isWhitespace(ch) && !Converter.isCjkChar(ch)) return true;
        }
        return false;
    }
}
