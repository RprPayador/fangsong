package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;

/**
 * 严格等价于对象引用相等与 {@link PageTracker.ObjectKey#sameAs} 语义的哈希索引。
 *
 * <p>通过组合引用表（{@code IdentityHashMap}）、UUID 表（{@code byId}）、全句柄表
 * （{@code handleAny}）与无 UUID 句柄表（{@code handleNoId}），将成员查询与首个命中
 * 对象查找降至 O(1) 均摊复杂度，且严格保持与线性扫描一致的首个命中顺序。
 * 零外部依赖，完全兼容 Android API 23。
 */
public final class ObjectKeyIndex {
    private final ArrayList<Object> items;
    private final IdentityHashMap<Object, Integer> byRef;
    private final HashMap<String, Integer> byId;
    private final HashMap<Integer, Integer> handleAny;
    private final HashMap<Integer, Integer> handleNoId;
    private boolean anyValidKey;

    public ObjectKeyIndex(int expectedSize) {
        int cap = Math.max(0, expectedSize);
        int mapCap = Math.max(4, cap);
        this.items = new ArrayList<Object>(cap);
        this.byRef = new IdentityHashMap<Object, Integer>(mapCap);
        this.byId = new HashMap<String, Integer>(mapCap);
        this.handleAny = new HashMap<Integer, Integer>(mapCap);
        this.handleNoId = new HashMap<Integer, Integer>();
    }

    /** 按顺序向索引中加入一个候选对象及其键，仅保留首次出现的索引位置。 */
    public void add(Object item, PageTracker.ObjectKey key) {
        int index = items.size();
        items.add(item);
        Integer boxedIndex = Integer.valueOf(index);
        if (!byRef.containsKey(item)) {
            byRef.put(item, boxedIndex);
        }
        if (key != null && key.valid()) {
            anyValidKey = true;
            if (key.id != null) {
                if (!byId.containsKey(key.id)) {
                    byId.put(key.id, boxedIndex);
                }
                if (key.runtimeHandle > 0) {
                    Integer handle = Integer.valueOf(key.runtimeHandle);
                    if (!handleAny.containsKey(handle)) {
                        handleAny.put(handle, boxedIndex);
                    }
                }
            } else if (key.runtimeHandle > 0) {
                Integer handle = Integer.valueOf(key.runtimeHandle);
                if (!handleAny.containsKey(handle)) {
                    handleAny.put(handle, boxedIndex);
                }
                if (!handleNoId.containsKey(handle)) {
                    handleNoId.put(handle, boxedIndex);
                }
            }
        }
    }

    /** 索引中是否存在至少一个有效的 {@link PageTracker.ObjectKey}。 */
    public boolean hasAnyValidKey() {
        return anyValidKey;
    }

    /** 返回首个命中候选对象的索引；未命中时返回 -1。 */
    public int findFirstIndex(Object target, PageTracker.ObjectKey targetKey) {
        int best = Integer.MAX_VALUE;
        Integer refIdx = byRef.get(target);
        if (refIdx != null) {
            best = refIdx.intValue();
        }
        if (targetKey != null && targetKey.valid()) {
            if (targetKey.id != null) {
                Integer idIdx = byId.get(targetKey.id);
                if (idIdx != null && idIdx.intValue() < best) {
                    best = idIdx.intValue();
                }
                if (targetKey.runtimeHandle > 0) {
                    Integer noIdIdx = handleNoId.get(Integer.valueOf(targetKey.runtimeHandle));
                    if (noIdIdx != null && noIdIdx.intValue() < best) {
                        best = noIdIdx.intValue();
                    }
                }
            } else if (targetKey.runtimeHandle > 0) {
                Integer anyIdx = handleAny.get(Integer.valueOf(targetKey.runtimeHandle));
                if (anyIdx != null && anyIdx.intValue() < best) {
                    best = anyIdx.intValue();
                }
            }
        }
        return best == Integer.MAX_VALUE ? -1 : best;
    }

    /** 判断候选集合中是否存在按引用或 {@code ObjectKey.sameAs} 匹配的目标对象。 */
    public boolean matches(Object target, PageTracker.ObjectKey targetKey) {
        return findFirstIndex(target, targetKey) >= 0;
    }

    /** 返回候选集合中首个匹配的目标对象实例；未命中时返回 {@code null}。 */
    public Object findFirst(Object target, PageTracker.ObjectKey targetKey) {
        int idx = findFirstIndex(target, targetKey);
        return idx >= 0 ? items.get(idx) : null;
    }
}
