package com.ruisui.fangsong.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * Pure-Java BERT WordPiece vocabulary table for {@code macbert4csc_int8.onnx}.
 * Parses strictly on {@code '\n'} (LF) so Unicode line separators such as
 * {@code U+2028} stay intact as valid vocabulary entries at exact indices
 * {@code 0..21127}.
 */
public final class BertWordPieceTokenizer {
    public static final int PAD_ID = 0;
    public static final int UNK_ID = 100;
    public static final int CLS_ID = 101;
    public static final int SEP_ID = 102;
    public static final int MASK_ID = 103;

    private final String[] idToToken;
    private final HashMap<String, Integer> tokenToId;

    private BertWordPieceTokenizer(String[] idToToken, HashMap<String, Integer> tokenToId) {
        this.idToToken = idToToken;
        this.tokenToId = tokenToId;
    }

    public static BertWordPieceTokenizer load(InputStream in) throws IOException {
        if (in == null) throw new IllegalArgumentException("null vocab stream");
        Charset utf8 = Charset.forName("UTF-8");
        ArrayList<String> tokens = new ArrayList<String>(OcrProtocol.LM_VOCAB_ENTRIES);
        ByteArrayOutputStream lineBuf = new ByteArrayOutputStream(64);
        byte[] buf = new byte[8192];
        int n;
        try {
            while ((n = in.read(buf)) > 0) {
                for (int i = 0; i < n; i++) {
                    byte b = buf[i];
                    if (b == '\n') {
                        byte[] bytes = lineBuf.toByteArray();
                        int len = bytes.length;
                        if (len > 0 && bytes[len - 1] == '\r') len--;
                        tokens.add(new String(bytes, 0, len, utf8));
                        lineBuf.reset();
                    } else {
                        lineBuf.write(b);
                    }
                }
            }
            if (lineBuf.size() > 0) {
                byte[] bytes = lineBuf.toByteArray();
                int len = bytes.length;
                if (len > 0 && bytes[len - 1] == '\r') len--;
                tokens.add(new String(bytes, 0, len, utf8));
            }
        } finally {
            try { in.close(); } catch (Throwable ignored) {}
        }
        if (tokens.isEmpty()) throw new IllegalArgumentException("empty vocab");
        String[] idToToken = tokens.toArray(new String[tokens.size()]);
        HashMap<String, Integer> tokenToId = new HashMap<String, Integer>(idToToken.length * 2);
        for (int i = 0; i < idToToken.length; i++) {
            tokenToId.put(idToToken[i], i);
        }
        validateSpecialToken(idToToken, PAD_ID, "[PAD]");
        validateSpecialToken(idToToken, UNK_ID, "[UNK]");
        validateSpecialToken(idToToken, CLS_ID, "[CLS]");
        validateSpecialToken(idToToken, SEP_ID, "[SEP]");
        validateSpecialToken(idToToken, MASK_ID, "[MASK]");
        return new BertWordPieceTokenizer(idToToken, tokenToId);
    }

    private static void validateSpecialToken(String[] idToToken, int id, String expected) {
        if (id >= idToToken.length || !expected.equals(idToToken[id])) {
            throw new IllegalArgumentException("vocab special token mismatch at " + id);
        }
    }

    public int vocabSize() {
        return idToToken.length;
    }

    public String tokenAt(int id) {
        if (id < 0 || id >= idToToken.length) return "[UNK]";
        return idToToken[id];
    }

    /** Maps a single visible character to its uncased BERT token ID (or {@link #UNK_ID}). */
    public int charTokenId(char ch) {
        if (Character.isWhitespace(ch)) return UNK_ID;
        Integer exact = tokenToId.get(String.valueOf(ch));
        if (exact != null) return exact.intValue();
        char lower = Character.toLowerCase(ch);
        if (lower != ch) {
            Integer lowId = tokenToId.get(String.valueOf(lower));
            if (lowId != null) return lowId.intValue();
        }
        if (ch >= '\uFF01' && ch <= '\uFF5E') {
            char half = (char) (ch - 0xFEE0);
            Integer halfId = tokenToId.get(String.valueOf(Character.toLowerCase(half)));
            if (halfId != null) return halfId.intValue();
        }
        return UNK_ID;
    }

    /**
     * Encodes {@code visibleText[start..end)} as {@code [CLS] chars... [SEP]}
     * with 1-to-1 alignment: {@code visibleText.charAt(start + i)} maps to
     * output token index {@code i + 1}.
     */
    public long[] encodeVisibleSpan(String visibleText, int start, int end) {
        if (visibleText == null || start < 0 || end < start || end > visibleText.length()) {
            throw new IllegalArgumentException("invalid span");
        }
        int len = end - start;
        long[] ids = new long[len + 2];
        ids[0] = CLS_ID;
        for (int i = 0; i < len; i++) {
            ids[i + 1] = charTokenId(visibleText.charAt(start + i));
        }
        ids[len + 1] = SEP_ID;
        return ids;
    }

    public int[] candidateTokenIds(char[] candidates) {
        if (candidates == null) return new int[0];
        int[] ids = new int[candidates.length];
        for (int i = 0; i < candidates.length; i++) {
            ids[i] = charTokenId(candidates[i]);
        }
        return ids;
    }

    public List<String> tokens() {
        return java.util.Arrays.asList(idToToken);
    }
}
