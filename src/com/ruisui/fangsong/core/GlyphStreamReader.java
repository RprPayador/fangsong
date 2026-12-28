package com.ruisui.fangsong.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;

/**
 * Reads a gzip-compressed UTF-8 stream with nested try-with-resources and a
 * pre-sized buffer so the underlying stream is always closed on any error and
 * large glyph payloads avoid repeated buffer growth copies.
 */
public final class GlyphStreamReader {
    /** Decompressed glyphs.txt is ~7.46 MiB (7,823,287 bytes); pre-size to 8 MiB. */
    public static final int INITIAL_BUFFER_BYTES = 8 * 1024 * 1024;
    private static final int READ_CHUNK_BYTES = 8192;

    private GlyphStreamReader() {}

    public static String readGzipUtf8(InputStream rawStream) throws IOException {
        return readGzipUtf8(rawStream, INITIAL_BUFFER_BYTES);
    }

    public static String readGzipUtf8(InputStream rawStream, int initialCapacity) throws IOException {
        if (rawStream == null) throw new IllegalArgumentException("null stream");
        int cap = initialCapacity > 0 ? initialCapacity : INITIAL_BUFFER_BYTES;
        try (InputStream raw = rawStream) {
            try (GZIPInputStream gz = new GZIPInputStream(raw)) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream(cap);
                byte[] buf = new byte[READ_CHUNK_BYTES];
                int n;
                while ((n = gz.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                }
                return bo.toString("UTF-8");
            }
        }
    }
}
