package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bounded per-page semantic term memory for Samsung HWR {@code setUserDictionary}
 * and cross-line consistency rescoring. Pure Java, zero Android dependencies,
 * keyed strictly by visual page group id so host page objects are never retained.
 */
public final class PageSemanticContext {
    public static final int MAX_PAGES = 16;
    public static final int MAX_TERMS_PER_PAGE = 64;
    public static final int MIN_TERM_LEN = 2;
    public static final int MAX_DIRECT_RUN_LEN = 6;

    private static final class TermStats {
        int count;
        long lastSeenSeq;

        TermStats(int count, long lastSeenSeq) {
            this.count = count;
            this.lastSeenSeq = lastSeenSeq;
        }
    }

    private static final class PageState {
        final LinkedHashMap<String, TermStats> terms =
                new LinkedHashMap<String, TermStats>(16, 0.75f, true);
        long version = 0L;
    }

    private final int maxPages;
    private final int maxTermsPerPage;
    private final LinkedHashMap<Long, PageState> pages =
            new LinkedHashMap<Long, PageState>(8, 0.75f, true);
    private long sequence = 0L;

    public PageSemanticContext() {
        this(MAX_PAGES, MAX_TERMS_PER_PAGE);
    }

    public PageSemanticContext(int maxPages, int maxTermsPerPage) {
        if (maxPages <= 0 || maxTermsPerPage <= 0) {
            throw new IllegalArgumentException("bounds must be positive");
        }
        this.maxPages = maxPages;
        this.maxTermsPerPage = maxTermsPerPage;
    }

    /** Records converted text for {@code groupId} using contiguous CJK chunk extraction. */
    public synchronized boolean recordConvertedText(long groupId, String text) {
        return recordConvertedText(groupId, text, null, null);
    }

    /** Records converted text using an optional lexicon to segment long CJK runs cleanly. */
    public synchronized boolean recordConvertedText(long groupId, String text,
            ChineseLexicon lexicon) {
        return recordConvertedText(groupId, text, lexicon, null);
    }

    /**
     * Records recognized/converted CJK terms for {@code groupId}. Prefers explicit
     * {@code extractedTerms} (e.g. segmented in {@code :ocr}) or {@code lexicon}
     * segmentation when available, and also keeps short contiguous 2..6-char CJK
     * phrases so domain proper nouns remain consistent across lines on the page.
     */
    public synchronized boolean recordConvertedText(long groupId, String text,
            ChineseLexicon lexicon, List<String> extractedTerms) {
        if (groupId <= 0L) return false;
        ArrayList<String> termsToRecord = new ArrayList<String>();
        if (extractedTerms != null) {
            for (int i = 0; i < extractedTerms.size(); i++) {
                String term = extractedTerms.get(i);
                if (isValidCjkTerm(term)) termsToRecord.add(term);
            }
        }
        if (text != null && !text.isEmpty()) {
            collectTermsFromText(text, lexicon, termsToRecord);
        }
        if (termsToRecord.isEmpty()) return false;

        PageState state = pages.get(groupId);
        if (state == null) {
            state = new PageState();
            pages.put(groupId, state);
            evictPagesIfNeeded();
        }
        boolean changed = false;
        for (int i = 0; i < termsToRecord.size(); i++) {
            String term = termsToRecord.get(i);
            if (!isValidCjkTerm(term)) continue;
            long seq = ++sequence;
            TermStats existing = state.terms.get(term);
            if (existing != null) {
                existing.count++;
                existing.lastSeenSeq = seq;
            } else {
                state.terms.put(term, new TermStats(1, seq));
                evictTermsIfNeeded(state);
                changed = true;
            }
        }
        if (changed) {
            state.version++;
        }
        return changed || !termsToRecord.isEmpty();
    }

    /** Returns non-null bounded list of active-page terms (most recent / frequent first). */
    public synchronized List<String> userDictionaryWords(long groupId) {
        if (groupId <= 0L) return Collections.emptyList();
        PageState state = pages.get(groupId);
        if (state == null || state.terms.isEmpty()) return Collections.emptyList();
        ArrayList<Map.Entry<String, TermStats>> entries =
                new ArrayList<Map.Entry<String, TermStats>>(state.terms.entrySet());
        Collections.sort(entries, new java.util.Comparator<Map.Entry<String, TermStats>>() {
            @Override public int compare(Map.Entry<String, TermStats> a,
                    Map.Entry<String, TermStats> b) {
                int cmp = Integer.compare(b.getValue().count, a.getValue().count);
                if (cmp != 0) return cmp;
                return Long.compare(b.getValue().lastSeenSeq, a.getValue().lastSeenSeq);
            }
        });
        ArrayList<String> out = new ArrayList<String>(
                Math.min(maxTermsPerPage, entries.size()));
        for (int i = 0; i < entries.size() && out.size() < maxTermsPerPage; i++) {
            out.add(entries.get(i).getKey());
        }
        return out;
    }

    public synchronized long versionForPage(long groupId) {
        if (groupId <= 0L) return 0L;
        PageState state = pages.get(groupId);
        return state == null ? 0L : state.version;
    }

    public synchronized int termCount(long groupId) {
        if (groupId <= 0L) return 0;
        PageState state = pages.get(groupId);
        return state == null ? 0 : state.terms.size();
    }

    public synchronized int pageCount() {
        return pages.size();
    }

    public synchronized void clearPage(long groupId) {
        pages.remove(groupId);
    }

    public synchronized void clearAll() {
        pages.clear();
    }

    /**
     * Scores cross-line consistency against {@code pageTerms} for a candidate line.
     * Rewards occurrences of multi-char page terms without penalizing novel words.
     */
    public static float consistencyScore(String candidateText, List<String> pageTerms) {
        if (candidateText == null || candidateText.isEmpty()
                || pageTerms == null || pageTerms.isEmpty()) {
            return 0f;
        }
        float score = 0f;
        for (int i = 0; i < pageTerms.size(); i++) {
            String term = pageTerms.get(i);
            if (!isValidCjkTerm(term)) continue;
            if (candidateText.indexOf(term) >= 0) {
                // Longer exact matches (e.g. 3+ char names/terms) carry stronger consistency signal.
                score += term.length() >= 3 ? 1.0f : 0.75f;
            }
        }
        return score;
    }

    /** Stable hash over a page term list for bounded LRU rescore cache keying. */
    public static long hashTerms(List<String> pageTerms) {
        if (pageTerms == null || pageTerms.isEmpty()) return 0L;
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < pageTerms.size(); i++) {
            String term = pageTerms.get(i);
            if (term == null) continue;
            for (int j = 0; j < term.length(); j++) {
                h ^= term.charAt(j);
                h *= 0x100000001b3L;
            }
            h ^= 0xffL;
            h *= 0x100000001b3L;
        }
        return h;
    }

    public static List<String> extractTerms(String text, ChineseLexicon lexicon) {
        ArrayList<String> out = new ArrayList<String>();
        if (text != null && !text.isEmpty()) {
            collectTermsFromText(text, lexicon, out);
        }
        return out;
    }

    private static void collectTermsFromText(String text, ChineseLexicon lexicon,
            List<String> out) {
        int i = 0;
        int n = text.length();
        while (i < n) {
            if (!Converter.isCjkChar(text.charAt(i))) {
                i++;
                continue;
            }
            int j = i + 1;
            while (j < n && Converter.isCjkChar(text.charAt(j))) j++;
            int runLen = j - i;
            if (runLen >= MIN_TERM_LEN) {
                String run = text.substring(i, j);
                if (runLen <= MAX_DIRECT_RUN_LEN) {
                    addUnique(out, run);
                }
                if (lexicon != null) {
                    List<String> words = lexicon.segmentWords(run);
                    for (int w = 0; w < words.size(); w++) {
                        String word = words.get(w);
                        if (word.length() >= MIN_TERM_LEN) {
                            addUnique(out, word);
                        }
                        // Capture 2..4 char proper-noun compounds formed by a singleton + adjacent word.
                        if (w + 1 < words.size()) {
                            String next = words.get(w + 1);
                            int combinedLen = word.length() + next.length();
                            if ((word.length() == 1 || next.length() == 1)
                                    && combinedLen >= 2 && combinedLen <= 4) {
                                addUnique(out, word + next);
                            }
                        }
                    }
                }
            }
            i = j;
        }
    }

    private static void addUnique(List<String> out, String term) {
        if (!isValidCjkTerm(term)) return;
        for (int i = 0; i < out.size(); i++) {
            if (term.equals(out.get(i))) return;
        }
        out.add(term);
    }

    private static boolean isValidCjkTerm(String term) {
        if (term == null) return false;
        int len = term.length();
        if (len < MIN_TERM_LEN || len > OcrProtocol.MAX_LM_TERM_CHARS) return false;
        for (int i = 0; i < len; i++) {
            if (!Converter.isCjkChar(term.charAt(i))) return false;
        }
        return true;
    }

    private void evictPagesIfNeeded() {
        while (pages.size() > maxPages) {
            Iterator<Map.Entry<Long, PageState>> it = pages.entrySet().iterator();
            if (!it.hasNext()) break;
            it.next();
            it.remove();
        }
    }

    private void evictTermsIfNeeded(PageState state) {
        while (state.terms.size() > maxTermsPerPage) {
            Iterator<Map.Entry<String, TermStats>> it = state.terms.entrySet().iterator();
            if (!it.hasNext()) break;
            it.next();
            it.remove();
        }
    }
}
