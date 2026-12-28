package com.ruisui.fangsong.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Thread-safe bounded LRU cache for parsed immutable glyph stroke lists.
 * Compatible with Android API 23 and Java 8.
 */
public final class GlyphLruCache {
    public static final int DEFAULT_MAX_ENTRIES = 512;

    private final int maxEntries;
    private final LinkedHashMap<Character, List<List<Geom.Point>>> map;

    public GlyphLruCache(int maxEntries) {
        if (maxEntries <= 0) {
            throw new IllegalArgumentException("maxEntries must be positive: " + maxEntries);
        }
        this.maxEntries = maxEntries;
        int initialCapacity = Math.min(maxEntries, 64);
        this.map = new LinkedHashMap<Character, List<List<Geom.Point>>>(
                initialCapacity, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(
                    Map.Entry<Character, List<List<Geom.Point>>> eldest) {
                return size() > GlyphLruCache.this.maxEntries;
            }
        };
    }

    public synchronized List<List<Geom.Point>> get(char ch) {
        return map.get(Character.valueOf(ch));
    }

    public synchronized void put(char ch, List<List<Geom.Point>> strokes) {
        if (strokes == null) return;
        map.put(Character.valueOf(ch), strokes);
    }

    public synchronized int size() {
        return map.size();
    }

    public int maxEntries() {
        return maxEntries;
    }

    public synchronized void clear() {
        map.clear();
    }
}
