package com.ruisui.fangsong.core;

/**
 * Conservative gate for optional formula (LaTeX) conversion. Formula mode is
 * off by default and only accepts short, unambiguous math expressions; any
 * doubt leaves the original handwriting untouched.
 */
public final class FormulaGate {
    public static final int MAX_LENGTH = 1000;
    public static final int MAX_STROKES = 40;
    public static final int MAX_BITMAP_EDGE = 4096;

    private FormulaGate() {}

    public static boolean isPlausible(String latex, int strokeCount) {
        if (latex == null || strokeCount <= 0 || strokeCount > MAX_STROKES) return false;
        String s = latex.trim();
        if (s.length() < 2 || s.length() > MAX_LENGTH) return false;
        boolean alphaNumeric = false, strongMath = false, digit = false, minus = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Converter.isCjkChar(c)) return false;
            if (Character.isLetterOrDigit(c)) alphaNumeric = true;
            if (Character.isDigit(c)) digit = true;
            if (c == '=' || c == '+' || c == '*' || c == '/' || c == '^') strongMath = true;
            if (c == '-') minus = true;
            if (c == '\uFFFD' || (c >= 0xE000 && c <= 0xF8FF)) return false;
        }
        String lower = s.toLowerCase();
        String[] strong = {"\\frac", "\\sqrt", "\\sum", "\\int", "\\lim",
                "\\sin", "\\cos", "\\tan"};
        for (String token : strong) {
            if (lower.contains(token)) strongMath = true;
        }
        return alphaNumeric && (strongMath || (digit && minus));
    }

    public static boolean isUsableLayout(int width, int height) {
        return width > 0 && height > 0
                && width <= MAX_BITMAP_EDGE && height <= MAX_BITMAP_EDGE;
    }
}
