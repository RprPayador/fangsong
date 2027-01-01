package com.ruisui.fangsong.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java bounded binary IPC codec for {@code TRANSACTION_RESCORE_LM} payloads
 * and top-K CTC validation. Shared by Notes client, {@code :ocr} service, and
 * host unit tests so every serialization bound is verified on host JVM.
 */
public final class OcrIpcCodec {
    public static final int MAX_PAYLOAD_BYTES = 16384;
    private static final int CODEC_VERSION = 1;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private OcrIpcCodec() {}

    public static final class RescoreRequest {
        public final String baseVisible;
        public final SentenceCandidateRescorer.CandidateSlot[] slots;
        public final List<String> pageTerms;
        public final int maxAmbiguousLm;
        public final long cacheKeyHash;

        public RescoreRequest(String baseVisible,
                SentenceCandidateRescorer.CandidateSlot[] slots,
                List<String> pageTerms,
                int maxAmbiguousLm) {
            this.baseVisible = baseVisible == null ? "" : baseVisible;
            this.slots = slots == null
                    ? new SentenceCandidateRescorer.CandidateSlot[0] : slots;
            this.pageTerms = pageTerms == null
                    ? Collections.<String>emptyList()
                    : Collections.unmodifiableList(new ArrayList<String>(pageTerms));
            this.maxAmbiguousLm = Math.max(0,
                    Math.min(OcrProtocol.MAX_LM_AMBIGUOUS_POSITIONS, maxAmbiguousLm));
            this.cacheKeyHash = computeCacheHash(this.baseVisible, this.slots,
                    this.pageTerms, this.maxAmbiguousLm);
        }

        private static long computeCacheHash(String baseVisible,
                SentenceCandidateRescorer.CandidateSlot[] slots,
                List<String> pageTerms, int maxAmbiguousLm) {
            long h = 0xcbf29ce484222325L;
            h = mixInt(h, maxAmbiguousLm);
            h = mixString(h, baseVisible);
            for (int i = 0; i < slots.length; i++) {
                SentenceCandidateRescorer.CandidateSlot s = slots[i];
                if (s == null) continue;
                h = mixInt(h, s.cjk ? 1 : 0);
                h = mixInt(h, s.chars.length);
                for (int c = 0; c < s.chars.length; c++) {
                    h = mixInt(h, s.chars[c]);
                    h = mixInt(h, s.hwrRanks[c]);
                    h = mixInt(h, Float.floatToIntBits(s.ocrProbs[c]));
                }
            }
            long termHash = PageSemanticContext.hashTerms(pageTerms);
            h = mixInt(h, (int) termHash);
            h = mixInt(h, (int) (termHash >>> 32));
            return h;
        }

        private static long mixString(long h, String s) {
            if (s == null) return mixInt(h, -1);
            h = mixInt(h, s.length());
            for (int i = 0; i < s.length(); i++) {
                h = mixInt(h, s.charAt(i));
            }
            return h;
        }

        private static long mixInt(long h, int v) {
            h ^= (v & 0xffL);
            h *= 0x100000001b3L;
            h ^= ((v >>> 8) & 0xffL);
            h *= 0x100000001b3L;
            h ^= ((v >>> 16) & 0xffL);
            h *= 0x100000001b3L;
            h ^= ((v >>> 24) & 0xffL);
            h *= 0x100000001b3L;
            return h;
        }
    }

    public static final class RescoreResponse {
        public final int status;
        public final SentenceCandidateRescorer.RescoreOutput output;
        public final String detail;

        private RescoreResponse(int status,
                SentenceCandidateRescorer.RescoreOutput output, String detail) {
            this.status = status;
            this.output = output;
            this.detail = detail == null ? "" : detail;
        }

        public static RescoreResponse ok(SentenceCandidateRescorer.RescoreOutput output) {
            return new RescoreResponse(OcrProtocol.STATUS_OK, output, "");
        }

        public static RescoreResponse failure(int status, String detail) {
            return new RescoreResponse(status, null, detail);
        }

        public boolean isOk() {
            return status == OcrProtocol.STATUS_OK && output != null;
        }
    }

    public static byte[] encodeRescoreRequest(RescoreRequest req) throws IOException {
        if (req == null || req.baseVisible.isEmpty()
                || req.baseVisible.length() > OcrProtocol.MAX_TEXT_CHARS
                || req.slots.length != req.baseVisible.length()) {
            throw new IllegalArgumentException("invalid rescore request");
        }
        ByteArrayOutputStream bo = new ByteArrayOutputStream(512);
        DataOutputStream out = new DataOutputStream(bo);
        out.writeInt(CODEC_VERSION);
        writeBoundedString(out, req.baseVisible, OcrProtocol.MAX_TEXT_CHARS);
        out.writeInt(req.maxAmbiguousLm);
        int n = req.slots.length;
        out.writeInt(n);
        for (int i = 0; i < n; i++) {
            SentenceCandidateRescorer.CandidateSlot s = req.slots[i];
            if (s == null || s.chars.length <= 0
                    || s.chars.length > OcrProtocol.MAX_LM_CANDIDATES_PER_POS
                    || s.hwrRanks.length != s.chars.length
                    || s.ocrProbs.length != s.chars.length) {
                throw new IllegalArgumentException("invalid candidate slot at " + i);
            }
            out.writeBoolean(s.cjk);
            out.writeByte(s.chars.length);
            for (int c = 0; c < s.chars.length; c++) {
                out.writeChar(s.chars[c]);
                out.writeByte(s.hwrRanks[c]);
                out.writeFloat(Geom.finite(s.ocrProbs[c]) ? s.ocrProbs[c] : 0f);
            }
        }
        int termCount = Math.min(req.pageTerms.size(), OcrProtocol.MAX_LM_PAGE_TERMS);
        out.writeInt(termCount);
        for (int i = 0; i < termCount; i++) {
            String term = req.pageTerms.get(i);
            if (term == null) term = "";
            if (term.length() > OcrProtocol.MAX_LM_TERM_CHARS) {
                term = term.substring(0, OcrProtocol.MAX_LM_TERM_CHARS);
            }
            writeBoundedString(out, term, OcrProtocol.MAX_LM_TERM_CHARS);
        }
        out.flush();
        byte[] bytes = bo.toByteArray();
        if (bytes.length > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("rescore request exceeds payload cap");
        }
        return bytes;
    }

    public static RescoreRequest decodeRescoreRequest(byte[] payload) throws IOException {
        if (payload == null || payload.length < 16 || payload.length > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("invalid rescore payload length");
        }
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload));
        int ver = in.readInt();
        if (ver != CODEC_VERSION) throw new IllegalArgumentException("unsupported codec version");
        String baseVisible = readBoundedString(in, OcrProtocol.MAX_TEXT_CHARS);
        if (baseVisible.isEmpty()) throw new IllegalArgumentException("empty baseVisible");
        int maxAmb = in.readInt();
        if (maxAmb < 0 || maxAmb > OcrProtocol.MAX_LM_AMBIGUOUS_POSITIONS) {
            throw new IllegalArgumentException("maxAmbiguousLm out of bounds");
        }
        int n = in.readInt();
        if (n != baseVisible.length() || n <= 0 || n > OcrProtocol.MAX_TEXT_CHARS) {
            throw new IllegalArgumentException("slot count mismatch");
        }
        SentenceCandidateRescorer.CandidateSlot[] slots =
                new SentenceCandidateRescorer.CandidateSlot[n];
        for (int i = 0; i < n; i++) {
            boolean cjk = in.readBoolean();
            int candCount = in.readUnsignedByte();
            if (candCount <= 0 || candCount > OcrProtocol.MAX_LM_CANDIDATES_PER_POS) {
                throw new IllegalArgumentException("candidate count out of bounds");
            }
            char[] chars = new char[candCount];
            int[] ranks = new int[candCount];
            float[] probs = new float[candCount];
            for (int c = 0; c < candCount; c++) {
                chars[c] = in.readChar();
                ranks[c] = in.readByte();
                float p = in.readFloat();
                if (!Geom.finite(p) || p < 0f || p > 1.0001f) {
                    throw new IllegalArgumentException("invalid ocr prob");
                }
                probs[c] = p;
            }
            slots[i] = new SentenceCandidateRescorer.CandidateSlot(chars, ranks, probs, cjk);
        }
        int termCount = in.readInt();
        if (termCount < 0 || termCount > OcrProtocol.MAX_LM_PAGE_TERMS) {
            throw new IllegalArgumentException("term count out of bounds");
        }
        ArrayList<String> terms = new ArrayList<String>(termCount);
        for (int i = 0; i < termCount; i++) {
            String term = readBoundedString(in, OcrProtocol.MAX_LM_TERM_CHARS);
            if (!term.isEmpty()) terms.add(term);
        }
        return new RescoreRequest(baseVisible, slots, terms, maxAmb);
    }

    public static byte[] encodeRescoreResponse(SentenceCandidateRescorer.RescoreOutput outObj)
            throws IOException {
        if (outObj == null || outObj.text.isEmpty()
                || outObj.text.length() > OcrProtocol.MAX_TEXT_CHARS) {
            throw new IllegalArgumentException("invalid rescore output");
        }
        ByteArrayOutputStream bo = new ByteArrayOutputStream(256);
        DataOutputStream out = new DataOutputStream(bo);
        out.writeInt(CODEC_VERSION);
        writeBoundedString(out, outObj.text, OcrProtocol.MAX_TEXT_CHARS);
        out.writeBoolean(outObj.changed);
        out.writeBoolean(outObj.lmApplied);
        out.writeBoolean(outObj.lexiconApplied);
        out.writeFloat(Geom.finite(outObj.scoreDelta) ? outObj.scoreDelta : 0f);
        out.writeInt(outObj.ambiguousCount);
        out.writeInt(outObj.lmScoredCount);
        writeBoundedString(out, outObj.reason, 48);
        int termCount = Math.min(outObj.extractedTerms.size(), OcrProtocol.MAX_LM_PAGE_TERMS);
        out.writeInt(termCount);
        for (int i = 0; i < termCount; i++) {
            String t = outObj.extractedTerms.get(i);
            if (t == null) t = "";
            if (t.length() > OcrProtocol.MAX_LM_TERM_CHARS) {
                t = t.substring(0, OcrProtocol.MAX_LM_TERM_CHARS);
            }
            writeBoundedString(out, t, OcrProtocol.MAX_LM_TERM_CHARS);
        }
        out.flush();
        byte[] bytes = bo.toByteArray();
        if (bytes.length > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("rescore response exceeds payload cap");
        }
        return bytes;
    }

    public static SentenceCandidateRescorer.RescoreOutput decodeRescoreResponse(byte[] payload)
            throws IOException {
        if (payload == null || payload.length < 16 || payload.length > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("invalid rescore response length");
        }
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload));
        int ver = in.readInt();
        if (ver != CODEC_VERSION) throw new IllegalArgumentException("unsupported codec version");
        String text = readBoundedString(in, OcrProtocol.MAX_TEXT_CHARS);
        if (text.isEmpty()) throw new IllegalArgumentException("empty rescore response text");
        boolean changed = in.readBoolean();
        boolean lmApplied = in.readBoolean();
        boolean lexiconApplied = in.readBoolean();
        float delta = in.readFloat();
        if (!Geom.finite(delta)) delta = 0f;
        int ambCount = in.readInt();
        int lmCount = in.readInt();
        if (ambCount < 0 || ambCount > OcrProtocol.MAX_TEXT_CHARS
                || lmCount < 0 || lmCount > OcrProtocol.MAX_LM_AMBIGUOUS_POSITIONS) {
            throw new IllegalArgumentException("rescore counts out of bounds");
        }
        String reason = readBoundedString(in, 48);
        int termCount = in.readInt();
        if (termCount < 0 || termCount > OcrProtocol.MAX_LM_PAGE_TERMS) {
            throw new IllegalArgumentException("term count out of bounds");
        }
        ArrayList<String> terms = new ArrayList<String>(termCount);
        for (int i = 0; i < termCount; i++) {
            String t = readBoundedString(in, OcrProtocol.MAX_LM_TERM_CHARS);
            if (!t.isEmpty()) terms.add(t);
        }
        return new SentenceCandidateRescorer.RescoreOutput(
                text, changed, lmApplied, lexiconApplied, delta,
                ambCount, lmCount, reason, terms);
    }

    public static boolean validateTopK(int charCount, String topKCharsStr, float[] topKProbs) {
        if (charCount < 0 || charCount > OcrProtocol.MAX_TEXT_CHARS) return false;
        int expected = charCount * OcrResult.TOP_K;
        if (topKCharsStr == null || topKProbs == null) return false;
        if (topKCharsStr.length() != expected || topKProbs.length != expected) return false;
        for (int i = 0; i < expected; i++) {
            float p = topKProbs[i];
            if (!Geom.finite(p) || p < 0f || p > 1.0001f) return false;
        }
        return true;
    }

    private static void writeBoundedString(DataOutputStream out, String s, int maxChars)
            throws IOException {
        if (s == null) s = "";
        if (s.length() > maxChars) throw new IllegalArgumentException("string exceeds max chars");
        byte[] bytes = s.getBytes(UTF8);
        if (bytes.length > maxChars * 4) throw new IllegalArgumentException("string exceeds max bytes");
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String readBoundedString(DataInputStream in, int maxChars) throws IOException {
        int byteLen = in.readInt();
        if (byteLen < 0 || byteLen > maxChars * 4) {
            throw new IllegalArgumentException("string bytes out of bounds: " + byteLen);
        }
        if (byteLen == 0) return "";
        byte[] bytes = new byte[byteLen];
        in.readFully(bytes);
        String s = new String(bytes, UTF8);
        if (s.length() > maxChars) {
            throw new IllegalArgumentException("decoded string exceeds max chars");
        }
        return s;
    }
}
