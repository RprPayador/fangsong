package com.ruisui.fangsong.core;

/**
 * Conservative plausibility gate for optional formula (LaTeX) conversion.
 * Formula mode is off by default; this gate only rejects obviously non-math
 * or corrupted HME output. It does not improve HME recognition accuracy.
 *
 * Accepted shapes cover the LaTeX structures HME commonly emits: sub/superscripts,
 * braces, \left/\right delimiters, \frac/\sqrt/\lim/\int/\sum, relation and
 * operator tokens, absolute bars, Greek commands and punctuation. Anything
 * unknown, unbalanced, non-ASCII, too long or over the stroke budget is rejected.
 */
public final class FormulaGate {
    /**
     * Formula strings are short LaTeX expressions. Real HME results from the
     * derivative notes are well below this (F01 is ~100 chars, F12 ~35 chars);
     * 512 keeps a wide margin while rejecting runaway/corrupted output.
     */
    public static final int MAX_LENGTH = 512;
    /**
     * Real formulas observed in the 《9.偏导》 offline run: F01 = 40 strokes,
     * F07/F13 up to 46 strokes, F03/F05 = 12, F12 = 21. 64 leaves a modest
     * margin above 46 while staying far below the 136-stroke junk block that
     * took 23.4s in HME and returned garbage. HME latency grows nonlinearly,
     * so the cap stays conservative rather than scaling with page size.
     */
    public static final int MAX_STROKES = 64;
    public static final int MAX_BITMAP_EDGE = 4096;
    public static final int MAX_BRACE_DEPTH = 24;

    private static final String[] COMMANDS = {
            // big operators / structures
            "frac", "sqrt", "lim", "limsup", "liminf", "int", "iint", "iiint", "oint",
            "sum", "prod", "coprod", "bigcup", "bigcap", "limits", "nolimits",
            // delimiters
            "left", "right", "middle", "big", "Big", "bigg", "Bigg",
            "bigl", "bigr", "Bigl", "Bigr", "biggl", "biggr", "Biggl", "Biggr",
            "langle", "rangle", "lfloor", "rfloor", "lceil", "rceil", "lvert", "rvert",
            // relations / arrows / operators
            "leq", "le", "geq", "ge", "lt", "gt", "neq", "ne", "approx", "equiv",
            "sim", "simeq", "cong", "propto", "mid", "in", "notin", "ni", "subset",
            "subseteq", "supset", "supseteq", "cup", "cap", "emptyset", "varnothing",
            "forall", "exists",
            "perp", "parallel", "to", "rightarrow", "leftarrow", "leftrightarrow",
            "Rightarrow", "Leftarrow", "Leftrightarrow", "mapsto", "uparrow",
            "downarrow", "cdot", "times", "div", "pm", "mp", "ast", "star",
            "circ", "bullet", "oplus", "otimes", "cdots", "ldots", "dots", "vdots",
            "ddots", "prime", "infty", "partial", "nabla", "angle", "triangle",
            // functions / text / accents
            "sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos", "arctan",
            "sinh", "cosh", "tanh", "log", "ln", "lg", "exp", "max", "min", "sup",
            "inf", "det", "gcd", "bmod", "pmod", "mod", "operatorname",
            "mathrm", "mathbf", "mathit", "mathcal", "mathbb", "mathsf", "mathtt",
            "text", "textrm", "textbf", "overline", "underline", "hat", "bar",
            "vec", "tilde", "dot", "ddot", "widehat", "widetilde", "overset",
            "underset", "stackrel", "displaystyle", "textstyle", "quad", "qquad",
            // Greek
            "alpha", "beta", "gamma", "delta", "epsilon", "varepsilon", "zeta",
            "eta", "theta", "vartheta", "iota", "kappa", "lambda", "mu", "nu", "xi",
            "pi", "varpi", "rho", "varrho", "sigma", "varsigma", "tau", "upsilon",
            "phi", "varphi", "chi", "psi", "omega", "Gamma", "Delta", "Theta",
            "Lambda", "Xi", "Pi", "Sigma", "Upsilon", "Phi", "Psi", "Omega",
            "varDelta", "varGamma", "varTheta", "varLambda", "varSigma", "varPhi",
            "varPsi", "varOmega"
    };

    private static final String SYMBOL_COMMANDS = "{}[]()|,;:!%.&#_$";
    private static final String OPERATORS = "+-*/=^_<>|";
    private static final String DELIMITERS = "([{|.<>) ]}";

    private FormulaGate() {}

    public static boolean isPlausible(String latex, int strokeCount) {
        if (latex == null || strokeCount <= 0 || strokeCount > MAX_STROKES) return false;
        String s = latex.trim();
        if (s.length() < 2 || s.length() > MAX_LENGTH) return false;

        boolean hasContent = false;
        boolean hasMathMarker = false;
        int braceDepth = 0;
        int parenDepth = 0;
        int bracketDepth = 0;
        int leftCount = 0;
        int rightCount = 0;
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c < 0x20 || c > 0x7E) return false; // control, CJK, replacement, PUA, non-ASCII
            if (c == '{') {
                braceDepth++;
                if (braceDepth > MAX_BRACE_DEPTH) return false;
                hasMathMarker = true;
                i++;
                continue;
            }
            if (c == '}') {
                braceDepth--;
                if (braceDepth < 0) return false;
                hasMathMarker = true;
                i++;
                continue;
            }
            if (c == '\\') {
                if (i + 1 >= s.length()) return false;
                char next = s.charAt(i + 1);
                String cmd;
                int after;
                if ((next >= 'a' && next <= 'z') || (next >= 'A' && next <= 'Z')) {
                    int j = i + 1;
                    while (j < s.length()) {
                        char cj = s.charAt(j);
                        if ((cj >= 'a' && cj <= 'z') || (cj >= 'A' && cj <= 'Z')) j++;
                        else break;
                    }
                    cmd = s.substring(i + 1, j);
                    after = j;
                    if (!isKnownCommand(cmd)) return false;
                } else {
                    if (SYMBOL_COMMANDS.indexOf(next) < 0) return false;
                    cmd = String.valueOf(next);
                    after = i + 2;
                }
                hasContent = true;
                hasMathMarker = true;
                if ("left".equals(cmd)) {
                    leftCount++;
                    int d = skipSpaces(s, after);
                    if (d >= s.length()) return false;
                    if (s.charAt(d) == '\\' && d + 1 < s.length()
                            && (s.charAt(d + 1) == '{' || s.charAt(d + 1) == '}')) {
                        after = d + 2;
                    } else if (isDelimiter(s.charAt(d))) {
                        after = d + 1;
                    } else {
                        return false;
                    }
                } else if ("right".equals(cmd)) {
                    rightCount++;
                    if (rightCount > leftCount) return false;
                    int d = skipSpaces(s, after);
                    if (d >= s.length()) return false;
                    if (s.charAt(d) == '\\' && d + 1 < s.length()
                            && (s.charAt(d + 1) == '{' || s.charAt(d + 1) == '}')) {
                        after = d + 2;
                    } else if (isDelimiter(s.charAt(d))) {
                        after = d + 1;
                    } else {
                        return false;
                    }
                } else if ("frac".equals(cmd)) {
                    int d = skipSpaces(s, after);
                    if (d >= s.length() || s.charAt(d) != '{') return false;
                    int second = skipBraceGroup(s, d, braceDepth);
                    if (second < 0) return false;
                    int d2 = skipSpaces(s, second);
                    if (d2 >= s.length() || s.charAt(d2) != '{') return false;
                    if (skipBraceGroup(s, d2, braceDepth) < 0) return false;
                } else if ("sqrt".equals(cmd)) {
                    int d = skipSpaces(s, after);
                    // 允许在必选 {...} 前携带一个非空且配对的可选 [...] 根次分组
                    if (d < s.length() && s.charAt(d) == '[') {
                        int afterBracket = skipBracketGroup(s, d);
                        if (afterBracket < 0) return false;
                        d = skipSpaces(s, afterBracket);
                    }
                    if (d >= s.length() || s.charAt(d) != '{') return false;
                    if (skipBraceGroup(s, d, braceDepth) < 0) return false;
                }
                i = after;
                continue;
            }
            if (Character.isLetterOrDigit(c)) {
                hasContent = true;
                i++;
                continue;
            }
            if (c == '(') parenDepth++;
            if (c == ')') {
                parenDepth--;
                if (parenDepth < 0) return false;
            }
            if (c == '[') bracketDepth++;
            if (c == ']') {
                bracketDepth--;
                if (bracketDepth < 0) return false;
            }
            if (OPERATORS.indexOf(c) >= 0) {
                hasMathMarker = true;
                if (c == '_' || c == '^') {
                    int d = skipSpaces(s, i + 1);
                    if (d >= s.length()) return false;
                    char arg = s.charAt(d);
                    if (arg == '_' || arg == '^' || arg == '}' || arg == ')' || arg == ']') {
                        return false;
                    }
                }
                i++;
                continue;
            }
            if ("()[].,;:!?'\"%".indexOf(c) >= 0) {
                if (c == '(' || c == ')' || c == '[' || c == ']') hasMathMarker = true;
                i++;
                continue;
            }
            // whitespace or unexpected printable char
            if (c == ' ' || c == '\t') { i++; continue; }
            return false;
        }
        if (braceDepth != 0 || parenDepth != 0 || bracketDepth != 0) return false;
        if (leftCount != rightCount) return false;
        int last = s.length() - 1;
        while (last >= 0 && Character.isWhitespace(s.charAt(last))) last--;
        if (last < 0) return false;
        if ("=+*/^_<>".indexOf(s.charAt(last)) >= 0) return false;
        return hasContent && hasMathMarker;
    }

    private static boolean isDelimiter(char c) {
        return DELIMITERS.indexOf(c) >= 0;
    }

    private static int skipSpaces(String s, int i) {
        while (i < s.length() && (s.charAt(i) == ' ' || s.charAt(i) == '\t')) i++;
        return i;
    }

    /** 跳过从 i 开始的配对 {...} 分组（忽略反斜杠转义并校验嵌套深度），返回分组后索引或 -1。 */
    private static int skipBraceGroup(String s, int i, int baseDepth) {
        if (i >= s.length() || s.charAt(i) != '{') return -1;
        int depth = 0;
        for (int j = i; j < s.length(); j++) {
            char c = s.charAt(j);
            if (c == '\\') {
                if (j + 1 >= s.length()) return -1;
                j++;
                continue;
            }
            if (c == '{') {
                depth++;
                if (baseDepth + depth > MAX_BRACE_DEPTH) return -1;
            } else if (c == '}') {
                depth--;
                if (depth == 0) return j + 1;
            }
        }
        return -1;
    }

    /** 跳过从 i 开始的非空且配对的 [...] 可选根次分组（忽略反斜杠转义），返回分组后索引或 -1。 */
    private static int skipBracketGroup(String s, int i) {
        if (i >= s.length() || s.charAt(i) != '[') return -1;
        int depth = 0;
        boolean hasNonSpace = false;
        for (int j = i; j < s.length(); j++) {
            char c = s.charAt(j);
            if (c == '\\') {
                if (j + 1 >= s.length()) return -1;
                hasNonSpace = true;
                j++;
                continue;
            }
            if (c == '[') {
                depth++;
                if (depth > MAX_BRACE_DEPTH) return -1;
                if (depth > 1) hasNonSpace = true;
            } else if (c == ']') {
                depth--;
                if (depth == 0) return hasNonSpace ? j + 1 : -1;
            } else if (c != ' ' && c != '\t') {
                hasNonSpace = true;
            }
        }
        return -1;
    }

    private static boolean isKnownCommand(String cmd) {
        for (String known : COMMANDS) {
            if (known.equals(cmd)) return true;
        }
        return false;
    }

    public static boolean isUsableLayout(int width, int height) {
        return width > 0 && height > 0
                && width <= MAX_BITMAP_EDGE && height <= MAX_BITMAP_EDGE;
    }
}
