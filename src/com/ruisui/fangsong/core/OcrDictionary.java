package com.ruisui.fangsong.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

/** PP-OCRv5 CTC dictionary parsing: [blank] + dictionary entries + [space]. */
public final class OcrDictionary {
    private OcrDictionary() {}

    public static List<String> parse(InputStream in) throws IOException {
        if (in == null) throw new IllegalArgumentException("null dictionary stream");
        InputStreamReader reader = new InputStreamReader(in, Charset.forName("UTF-8"));
        return parse(new BufferedReader(reader));
    }

    public static List<String> parse(String text) throws IOException {
        return parse(new BufferedReader(new StringReader(text == null ? "" : text)));
    }

    private static List<String> parse(BufferedReader reader) throws IOException {
        ArrayList<String> lines = new ArrayList<String>();
        String line;
        try {
            while ((line = reader.readLine()) != null) {
                if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
                lines.add(line);
            }
        } finally {
            try { reader.close(); } catch (Throwable ignored) {}
        }
        // A trailing newline yields no extra entry with readLine(), but tolerate
        // one empty tail line from other parsers.
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        if (lines.isEmpty()) throw new IllegalArgumentException("empty dictionary");
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).isEmpty()) throw new IllegalArgumentException("empty dictionary entry");
        }
        return lines;
    }

    /** tokens[0] is the CTC blank (null), 1..n map to dict, n+1 is ASCII space. */
    public static String[] buildTokens(List<String> dict) {
        if (dict == null || dict.isEmpty()) throw new IllegalArgumentException("empty dictionary");
        String[] tokens = new String[dict.size() + 2];
        tokens[0] = null;
        for (int i = 0; i < dict.size(); i++) {
            String s = dict.get(i);
            if (s == null || s.isEmpty()) throw new IllegalArgumentException("bad dictionary entry");
            tokens[i + 1] = s;
        }
        tokens[dict.size() + 1] = " ";
        return tokens;
    }
}
