package com.ruisui.fangsong.core;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Pure-Java streaming SHA-256 verifier and private-cache extractor for the
 * offline OCR ONNX model. Uses a fixed 8 KiB buffer so the 16.5 MB model is
 * never materialized as a single Java heap byte[]. Compatible with Java 8 and
 * Android API 23 (java.io.File only).
 */
public final class OcrModelCache {
    public static final int STREAM_BUFFER_BYTES = 8192;

    public interface StreamOpener {
        InputStream open() throws Exception;
    }

    public static final class VerifiedModel {
        public final File file;
        public final String canonicalPath;
        public final long byteCount;
        public final String sha256;
        public final boolean cacheHit;

        VerifiedModel(File file, String canonicalPath, long byteCount, String sha256,
                boolean cacheHit) {
            this.file = file;
            this.canonicalPath = canonicalPath;
            this.byteCount = byteCount;
            this.sha256 = sha256;
            this.cacheHit = cacheHit;
        }
    }

    private OcrModelCache() {}

    /**
     * Ensures a verified, read-only model file exists inside {@code cacheDir}.
     * If {@code fileName} already exists, it is stream-verified (length + SHA-256);
     * any corrupted or tampered cache file is deleted immediately and re-extracted
     * from {@code opener} using a fixed 8 KiB buffer before atomic rename.
     */
    public static VerifiedModel ensureCachedModel(File cacheDir, String fileName,
            long expectedBytes, String expectedSha256, StreamOpener opener) throws Exception {
        if (cacheDir == null || fileName == null || fileName.isEmpty()
                || fileName.indexOf('/') >= 0 || fileName.indexOf('\\') >= 0
                || fileName.contains("..")) {
            throw new IllegalArgumentException("invalid cache location");
        }
        if (expectedBytes <= 0L || expectedSha256 == null || expectedSha256.isEmpty()
                || opener == null) {
            throw new IllegalArgumentException("invalid model verification parameters");
        }
        if (!cacheDir.isDirectory() && !cacheDir.mkdirs() && !cacheDir.isDirectory()) {
            throw new IOException("unable to create private model cache dir");
        }
        String canonicalDir = cacheDir.getCanonicalPath();
        File target = new File(cacheDir, fileName);
        String targetCanonical = verifyContainedPath(canonicalDir, target);

        if (target.isFile()) {
            String existingSha = streamVerifyFile(target, expectedBytes);
            if (expectedSha256.equals(existingSha)) {
                return new VerifiedModel(target, targetCanonical, expectedBytes, existingSha, true);
            }
            deleteQuietly(target);
        }

        File tmp = File.createTempFile("ocr_model_", ".tmp", cacheDir);
        boolean renamed = false;
        try {
            verifyContainedPath(canonicalDir, tmp);
            String extractedSha = streamExtractAndHash(opener, tmp, expectedBytes);
            if (!expectedSha256.equals(extractedSha)) {
                throw new IllegalStateException("model sha256 mismatch");
            }
            tmp.setReadable(true, true);
            tmp.setWritable(false, false);
            if (!tmp.renameTo(target)) {
                deleteQuietly(target);
                if (!tmp.renameTo(target)) {
                    throw new IOException("failed to commit cached model file");
                }
            }
            renamed = true;
            String committedCanonical = verifyContainedPath(canonicalDir, target);
            return new VerifiedModel(target, committedCanonical, expectedBytes, extractedSha, false);
        } finally {
            if (!renamed) {
                deleteQuietly(tmp);
            }
        }
    }

    /**
     * Streams an existing file with an 8 KiB buffer and returns its SHA-256 hex
     * digest if and only if its exact byte count equals {@code expectedBytes};
     * returns {@code null} on length mismatch or unreadable file.
     */
    static String streamVerifyFile(File file, long expectedBytes) {
        if (file == null || !file.isFile()) return null;
        if (file.length() != expectedBytes) return null;
        InputStream in = null;
        try {
            MessageDigest md = newSha256();
            in = new FileInputStream(file);
            byte[] buf = new byte[STREAM_BUFFER_BYTES];
            long total = 0L;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > expectedBytes) return null;
                md.update(buf, 0, n);
            }
            if (total != expectedBytes) return null;
            return toHex(md.digest());
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }

    private static String streamExtractAndHash(StreamOpener opener, File dst,
            long expectedBytes) throws Exception {
        InputStream in = null;
        FileOutputStream out = null;
        try {
            MessageDigest md = newSha256();
            in = opener.open();
            if (in == null) {
                throw new IllegalStateException("null model asset stream");
            }
            out = new FileOutputStream(dst);
            byte[] buf = new byte[STREAM_BUFFER_BYTES];
            long total = 0L;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > expectedBytes) {
                    throw new IllegalStateException("model size mismatch: >" + expectedBytes);
                }
                md.update(buf, 0, n);
                out.write(buf, 0, n);
            }
            if (total != expectedBytes) {
                throw new IllegalStateException("model size mismatch: " + total);
            }
            out.flush();
            try {
                out.getFD().sync();
            } catch (Throwable ignored) {}
            return toHex(md.digest());
        } finally {
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }

    private static String verifyContainedPath(String canonicalDir, File file) throws IOException {
        String canonicalFile = file.getCanonicalPath();
        String prefix = canonicalDir.endsWith(File.separator)
                ? canonicalDir : canonicalDir + File.separator;
        if (!canonicalFile.startsWith(prefix)) {
            throw new SecurityException("cache path escapes private directory");
        }
        return canonicalFile;
    }

    private static void deleteQuietly(File file) {
        if (file == null || !file.exists()) return;
        try {
            file.setWritable(true, true);
        } catch (Throwable ignored) {}
        try {
            file.delete();
        } catch (Throwable ignored) {}
    }

    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String toHex(byte[] digest) {
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(Character.forDigit((b >> 4) & 0xf, 16));
            sb.append(Character.forDigit(b & 0xf, 16));
        }
        return sb.toString();
    }
}
