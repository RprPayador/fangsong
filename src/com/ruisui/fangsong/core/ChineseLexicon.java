package com.ruisui.fangsong.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Compact pure-Java Chinese lexicon backed by contiguous primitive arrays
 * ({@code char[] packedWords}, {@code int[] offsets}, {@code int[] freqs}) for
 * ~5 MB total memory footprint and fast {@code O(log N)} binary search.
 * Computes deterministic {@code O(L^2)} DP whole-line Chinese word-segmentation
 * scores favoring real multi-character words over unattested singleton pairs.
 */
public final class ChineseLexicon {
    public static final int MAX_WORD_LEN = 12;
    public static final double MULTI_CHAR_BONUS = 2.0d;
    private static final int INITIAL_WORD_CAP = 1024;
    private static final int INITIAL_CHAR_CAP = 4096;

    private final char[] packedWords;
    private final int[] offsets;
    private final int[] freqs;
    private final int wordCount;
    private final long totalFreq;
    private final int maxWordLen;
    private final double singletonAnchorLog;
    private final double oovSingletonScore;
    private final double logTotalFreq;

    private ChineseLexicon(char[] packedWords, int[] offsets, int[] freqs,
            int wordCount, long totalFreq, int maxWordLen) {
        this.packedWords = packedWords;
        this.offsets = offsets;
        this.freqs = freqs;
        this.wordCount = wordCount;
        this.totalFreq = Math.max(1L, totalFreq);
        this.maxWordLen = Math.max(1, Math.min(MAX_WORD_LEN, maxWordLen));
        this.logTotalFreq = Math.log((double) this.totalFreq);
        double anchorFreq = Math.min(1500.0d, Math.max(1.0d, this.totalFreq * 0.02d));
        this.singletonAnchorLog = Math.log((anchorFreq + 0.5d) / this.totalFreq);
        this.oovSingletonScore = Math.log(0.25d / this.totalFreq) - 2.0d;
    }

    public static ChineseLexicon load(InputStream in) throws IOException {
        if (in == null) throw new IllegalArgumentException("null lexicon stream");
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(in, Charset.forName("UTF-8")), 16384);
        char[] packed = new char[INITIAL_CHAR_CAP];
        int[] offs = new int[INITIAL_WORD_CAP + 1];
        int[] frq = new int[INITIAL_WORD_CAP];
        int count = 0;
        int charPos = 0;
        long total = 0L;
        int maxLen = 1;
        boolean sorted = true;
        int prevOff = 0;
        int prevLen = 0;

        String line;
        try {
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) continue;
                int tab = line.indexOf('\t');
                if (tab <= 0 || tab + 1 >= line.length()) continue;
                int wordLen = tab;
                if (wordLen > MAX_WORD_LEN) continue;
                int freq = parsePositiveInt(line, tab + 1);
                if (freq <= 0) continue;

                if (count >= frq.length) {
                    int newCap = frq.length * 2;
                    frq = Arrays.copyOf(frq, newCap);
                    offs = Arrays.copyOf(offs, newCap + 1);
                }
                if (charPos + wordLen > packed.length) {
                    int newCharCap = Math.max(packed.length * 2, charPos + wordLen);
                    packed = Arrays.copyOf(packed, newCharCap);
                }
                offs[count] = charPos;
                for (int i = 0; i < wordLen; i++) {
                    packed[charPos + i] = line.charAt(i);
                }
                if (sorted && count > 0) {
                    int cmp = comparePacked(packed, prevOff, prevLen, packed, charPos, wordLen);
                    if (cmp >= 0) sorted = false;
                }
                prevOff = charPos;
                prevLen = wordLen;
                charPos += wordLen;
                frq[count] = freq;
                count++;
                total += freq;
                if (wordLen > maxLen) maxLen = wordLen;
            }
        } finally {
            try { reader.close(); } catch (Throwable ignored) {}
        }
        if (count == 0) throw new IllegalArgumentException("empty lexicon");
        offs[count] = charPos;

        if (!sorted) {
            return buildSorted(packed, offs, frq, count, total, maxLen);
        }
        return new ChineseLexicon(
                Arrays.copyOf(packed, charPos),
                Arrays.copyOf(offs, count + 1),
                Arrays.copyOf(frq, count),
                count, total, maxLen);
    }

    private static ChineseLexicon buildSorted(final char[] packed, final int[] offs,
            final int[] frq, int count, long total, int maxLen) {
        Integer[] order = new Integer[count];
        for (int i = 0; i < count; i++) order[i] = i;
        Arrays.sort(order, new java.util.Comparator<Integer>() {
            @Override public int compare(Integer a, Integer b) {
                int ia = a.intValue();
                int ib = b.intValue();
                return comparePacked(
                        packed, offs[ia], offs[ia + 1] - offs[ia],
                        packed, offs[ib], offs[ib + 1] - offs[ib]);
            }
        });
        char[] sPacked = new char[offs[count]];
        int[] sOffs = new int[count + 1];
        int[] sFreqs = new int[count];
        int pos = 0;
        int unique = 0;
        long uniqueTotal = 0L;
        for (int i = 0; i < count; i++) {
            int idx = order[i].intValue();
            int len = offs[idx + 1] - offs[idx];
            if (unique > 0) {
                int prevOff = sOffs[unique - 1];
                int prevLen = pos - prevOff;
                if (comparePacked(sPacked, prevOff, prevLen, packed, offs[idx], len) == 0) {
                    if (frq[idx] > sFreqs[unique - 1]) {
                        uniqueTotal += (frq[idx] - sFreqs[unique - 1]);
                        sFreqs[unique - 1] = frq[idx];
                    }
                    continue;
                }
            }
            sOffs[unique] = pos;
            System.arraycopy(packed, offs[idx], sPacked, pos, len);
            pos += len;
            sFreqs[unique] = frq[idx];
            uniqueTotal += frq[idx];
            unique++;
        }
        sOffs[unique] = pos;
        return new ChineseLexicon(
                Arrays.copyOf(sPacked, pos),
                Arrays.copyOf(sOffs, unique + 1),
                Arrays.copyOf(sFreqs, unique),
                unique, uniqueTotal > 0L ? uniqueTotal : total, maxLen);
    }

    private static int parsePositiveInt(String line, int start) {
        int val = 0;
        boolean any = false;
        for (int i = start; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\r' || c == ' ') continue;
            if (c < '0' || c > '9') return -1;
            any = true;
            if (val > 100_000_000) return Integer.MAX_VALUE;
            val = val * 10 + (c - '0');
        }
        return any ? val : -1;
    }

    private static int comparePacked(char[] a, int aOff, int aLen,
            char[] b, int bOff, int bLen) {
        int lim = Math.min(aLen, bLen);
        for (int k = 0; k < lim; k++) {
            char ca = a[aOff + k];
            char cb = b[bOff + k];
            if (ca != cb) return ca - cb;
        }
        return aLen - bLen;
    }

    public int size() {
        return wordCount;
    }

    public long totalFreq() {
        return totalFreq;
    }

    public int maxWordLen() {
        return maxWordLen;
    }

    /** Exact {@code O(log N)} frequency lookup for {@code word}; 0 if absent. */
    public int freq(String word) {
        if (word == null || word.isEmpty() || word.length() > maxWordLen) return 0;
        return freq(word, 0, word.length());
    }

    /** Zero-allocation {@code O(log N)} frequency lookup on {@code text[start..end)}. */
    public int freq(CharSequence text, int start, int end) {
        if (text == null || start < 0 || end <= start || end > text.length()) return 0;
        int len = end - start;
        if (len > maxWordLen) return 0;
        int lo = 0;
        int hi = wordCount - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int mOff = offsets[mid];
            int mLen = offsets[mid + 1] - mOff;
            int cmp = compareSlice(packedWords, mOff, mLen, text, start, len);
            if (cmp < 0) {
                lo = mid + 1;
            } else if (cmp > 0) {
                hi = mid - 1;
            } else {
                return freqs[mid];
            }
        }
        return 0;
    }

    private static int compareSlice(char[] packed, int pOff, int pLen,
            CharSequence seq, int sOff, int sLen) {
        int lim = Math.min(pLen, sLen);
        for (int k = 0; k < lim; k++) {
            char ca = packed[pOff + k];
            char cb = seq.charAt(sOff + k);
            if (ca != cb) return ca - cb;
        }
        return pLen - sLen;
    }

    /** Computes deterministic {@code O(L^2)} DP segmentation score over all CJK spans. */
    public double segmentScore(CharSequence text) {
        if (text == null || text.length() == 0) return 0d;
        double total = 0d;
        int i = 0;
        int n = text.length();
        while (i < n) {
            if (!Converter.isCjkChar(text.charAt(i))) {
                i++;
                continue;
            }
            int j = i + 1;
            while (j < n && Converter.isCjkChar(text.charAt(j))) j++;
            total += scoreCjkSpan(text, i, j, null);
            i = j;
        }
        return total;
    }

    /** Returns deterministic DP word segmentation for CJK spans inside {@code text}. */
    public List<String> segmentWords(String text) {
        if (text == null || text.isEmpty()) return Collections.emptyList();
        ArrayList<String> out = new ArrayList<String>();
        int i = 0;
        int n = text.length();
        while (i < n) {
            if (!Converter.isCjkChar(text.charAt(i))) {
                i++;
                continue;
            }
            int j = i + 1;
            while (j < n && Converter.isCjkChar(text.charAt(j))) j++;
            int spanLen = j - i;
            int[] back = new int[spanLen + 1];
            scoreCjkSpan(text, i, j, back);
            int cur = 0;
            while (cur < spanLen) {
                int next = back[cur];
                if (next <= cur || next > spanLen) next = cur + 1;
                out.add(text.substring(i + cur, i + next));
                cur = next;
            }
            i = j;
        }
        return out;
    }

    private double scoreCjkSpan(CharSequence text, int start, int end, int[] nextOut) {
        int len = end - start;
        if (len <= 0) return 0d;
        double[] dp = new double[len + 1];
        Arrays.fill(dp, Double.NEGATIVE_INFINITY);
        dp[len] = 0d;
        for (int pos = len - 1; pos >= 0; pos--) {
            int maxSpan = Math.min(maxWordLen, len - pos);
            double best = Double.NEGATIVE_INFINITY;
            int bestNext = pos + 1;
            for (int wLen = 1; wLen <= maxSpan; wLen++) {
                int f = freq(text, start + pos, start + pos + wLen);
                double wordScore;
                if (wLen == 1) {
                    wordScore = singletonScore(f);
                } else if (f > 0) {
                    wordScore = multiCharWordScore(f, wLen);
                } else {
                    continue;
                }
                double cand = wordScore + dp[pos + wLen];
                if (cand > best) {
                    best = cand;
                    bestNext = pos + wLen;
                }
            }
            dp[pos] = best;
            if (nextOut != null) nextOut[pos] = bestNext;
        }
        return dp[0];
    }

    private double singletonScore(int freq) {
        if (freq <= 0) return oovSingletonScore;
        double rawLog = Math.log(freq + 0.5d) - logTotalFreq;
        return 0.30d * rawLog + 0.70d * singletonAnchorLog;
    }

    private double multiCharWordScore(int freq, int len) {
        return (Math.log(freq + 0.5d) - logTotalFreq) + MULTI_CHAR_BONUS * (len - 1);
    }
}
