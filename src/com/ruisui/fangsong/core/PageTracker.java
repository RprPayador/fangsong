package com.ruisui.fangsong.core;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure visual-page resolver. Samsung Notes may expose the same visible page
 * through multiple SpenWPage wrappers with different wrapper/page ids. A page
 * is merged only when there is a public stable identity match (same wrapper,
 * same page id or same native runtime handle), a proven non-empty object-list
 * prefix/extension relationship (matching object UUID or runtime handle), or a
 * blank snapshot followed by first content on that same blank identity.
 * Otherwise snapshots are handled fail-closed: a different non-empty page is
 * isolated with baseline=size and undo cleared; an unprovable alias is never
 * converted.
 */
public final class PageTracker {
    public static final int MAX_EMPTY_CANDIDATES = 16;
    public static final int MAX_ALIASES = 32;

    public PageTracker() {}

    public static final class ObjectKey {
        public final String id;
        public final int runtimeHandle;

        public ObjectKey(String id, int runtimeHandle) {
            this.id = (id != null && id.length() > 0) ? id : null;
            this.runtimeHandle = runtimeHandle;
        }

        public boolean valid() {
            return id != null || runtimeHandle > 0;
        }

        public boolean sameAs(ObjectKey other) {
            if (other == null || !valid() || !other.valid()) return false;
            if (id != null && other.id != null) return id.equals(other.id);
            return runtimeHandle > 0 && runtimeHandle == other.runtimeHandle;
        }
    }

    /** 惰性提取页面对象键列表的提供接口（兼容 Android API 23，不依赖 java.util.function）。 */
    public interface ObjectKeyProvider {
        List<ObjectKey> provide();
    }

    public static final class Observation {
        public final Object wrapper;
        public final String pageId;
        public final int runtimeHandle;
        public final ArrayList<ObjectKey> objects;
        public final int objectCount;
        private ObjectKeyProvider keyProvider;
        private ArrayList<ObjectKey> materializedObjects;

        public Observation(Object wrapper, String pageId, int runtimeHandle,
                List<ObjectKey> objects) {
            if (wrapper == null) throw new IllegalArgumentException("wrapper required");
            this.wrapper = wrapper;
            this.pageId = (pageId != null && pageId.length() > 0) ? pageId : null;
            this.runtimeHandle = runtimeHandle;
            this.objects = objects == null
                    ? new ArrayList<ObjectKey>() : new ArrayList<ObjectKey>(objects);
            this.objectCount = this.objects.size();
            this.keyProvider = null;
            this.materializedObjects = this.objects;
        }

        public Observation(Object wrapper, String pageId, int runtimeHandle,
                int objectCount, ObjectKeyProvider keyProvider) {
            if (wrapper == null) throw new IllegalArgumentException("wrapper required");
            if (objectCount < 0) throw new IllegalArgumentException("negative objectCount");
            this.wrapper = wrapper;
            this.pageId = (pageId != null && pageId.length() > 0) ? pageId : null;
            this.runtimeHandle = runtimeHandle;
            this.objects = null;
            this.objectCount = objectCount;
            this.keyProvider = objectCount == 0 ? null : keyProvider;
            this.materializedObjects = null;
        }

        boolean isEmpty() {
            return objectCount == 0;
        }

        boolean hasMaterializedObjects() {
            return materializedObjects != null;
        }

        ArrayList<ObjectKey> materializedObjects() {
            return materializedObjects;
        }

        ObjectKeyProvider pendingKeyProvider() {
            return materializedObjects == null ? keyProvider : null;
        }

        ArrayList<ObjectKey> materializeKeys() {
            if (materializedObjects != null) return materializedObjects;
            ObjectKeyProvider provider = keyProvider;
            keyProvider = null;
            if (objectCount == 0 || provider == null) {
                materializedObjects = new ArrayList<ObjectKey>(0);
                return materializedObjects;
            }
            List<ObjectKey> provided = provider.provide();
            materializedObjects = provided == null
                    ? new ArrayList<ObjectKey>(0)
                    : new ArrayList<ObjectKey>(provided);
            return materializedObjects;
        }
    }

    public static final class Decision {
        public final boolean accepted;
        public final boolean pageChanged;
        public final boolean clearUndo;
        public final boolean scheduleAuto;
        public final int baseline;
        public final int lastSeen;
        public final long groupId;
        public final Object activePage;
        public final String reason;

        Decision(boolean accepted, boolean pageChanged, boolean clearUndo,
                boolean scheduleAuto, int baseline, int lastSeen, long groupId,
                Object activePage, String reason) {
            this.accepted = accepted;
            this.pageChanged = pageChanged;
            this.clearUndo = clearUndo;
            this.scheduleAuto = scheduleAuto;
            this.baseline = baseline;
            this.lastSeen = lastSeen;
            this.groupId = groupId;
            this.activePage = activePage;
            this.reason = reason;
        }
    }

    private static final class Alias {
        WeakReference<Object> wrapperRef;
        String id;
        int handle;

        Alias(Object wrapper, String id, int handle) {
            this.wrapperRef = wrapper == null ? null : new WeakReference<Object>(wrapper);
            this.id = id;
            this.handle = handle;
        }

        Object wrapper() {
            return wrapperRef == null ? null : wrapperRef.get();
        }

        void setWrapper(Object wrapper) {
            this.wrapperRef = wrapper == null ? null : new WeakReference<Object>(wrapper);
        }

        boolean hasStrongIdentity() {
            return id != null || handle > 0;
        }
    }

    private boolean hasGroup = false;
    private long nextGroupId = 1L;
    private long currentGroupId = 0L;
    private WeakReference<Object> activePageRef;
    private final ArrayList<Alias> aliases = new ArrayList<Alias>();
    private final ArrayList<Alias> emptyCandidates = new ArrayList<Alias>();
    private int baseline = -1;
    private int lastSeen = -1;
    /** True when baseline came from a public appendObject observation. */
    private boolean authoritative = false;
    private final ArrayList<ObjectKey> contentKeys = new ArrayList<ObjectKey>();
    private ObjectKeyProvider pendingContentProvider = null;
    private int pendingContentCount = 0;

    private Object activePage() {
        return activePageRef == null ? null : activePageRef.get();
    }

    private void setActivePage(Object wrapper) {
        activePageRef = wrapper == null ? null : new WeakReference<Object>(wrapper);
    }

    /**
     * Adopts an externally proven content size as the new baseline without
     * scheduling conversion. Used when Samsung's own history restores ink: the
     * restored objects are existing content, not new handwriting.
     */
    public Decision forceBaseline(Object wrapper, String pageId, int runtimeHandle,
            int size, String reason) {
        if (wrapper == null) throw new IllegalArgumentException("wrapper required");
        if (size < 0) throw new IllegalArgumentException("negative size");
        String id = (pageId != null && pageId.length() > 0) ? pageId : null;
        boolean pageChanged = false;
        boolean clearUndo = false;
        if (!hasGroup) {
            hasGroup = true;
            currentGroupId = nextGroupId++;
            setActivePage(wrapper);
            aliases.clear();
            addAlias(wrapper, id, runtimeHandle);
        } else if (sameIdentity(wrapper, id, runtimeHandle)) {
            setActivePage(wrapper);
            addAlias(wrapper, id, runtimeHandle);
        } else {
            preserveEmptyActiveAsCandidates();
            currentGroupId = nextGroupId++;
            setActivePage(wrapper);
            aliases.clear();
            addAlias(wrapper, id, runtimeHandle);
            pageChanged = true;
            clearUndo = true;
        }
        baseline = size;
        lastSeen = size;
        authoritative = true;
        clearContentSnapshot();
        removeCandidate(wrapper, id, runtimeHandle);
        return new Decision(true, pageChanged, clearUndo, false, baseline, lastSeen,
                currentGroupId, wrapper, reason == null ? "forced-baseline" : reason);
    }

    /** True when the given public identity belongs to the active visual page. */
    /**
     * True when a snapshot must be treated as a passive read of another page
     * and ignored entirely: a confirmed pending batch exists for the active
     * group and the snapshot's identity is not the active page. Notes polls
     * other pages' object lists while the user keeps writing here; dropping
     * the batch then is what broke continue-after-partial-erase in v115.
     * A real page switch arrives through a user-add/append event instead.
     */
    public boolean shouldIgnorePassiveSnapshot(PendingBatch pending,
            Object wrapper, String pageId, int runtimeHandle) {
        if (pending == null || pending.isEmpty()) return false;
        if (pending.groupId() != currentGroupId()) return false;
        return !matchesActivePage(wrapper, pageId, runtimeHandle);
    }

    public boolean matchesActivePage(Object wrapper, String pageId, int runtimeHandle) {
        if (!hasGroup || wrapper == null) return false;
        String id = (pageId != null && pageId.length() > 0) ? pageId : null;
        return sameIdentity(wrapper, id, runtimeHandle);
    }

    /** True when the current baseline came from a public append/listener event. */
    public boolean hasAuthoritativeBaseline() {
        return hasGroup && authoritative;
    }

    public int currentBaseline() {
        return baseline;
    }

    public int currentLastSeen() {
        return lastSeen;
    }

    public long currentGroupId() {
        return hasGroup ? currentGroupId : 0L;
    }

    public void updateBaseline(int baseline, int lastSeen) {
        if (!hasGroup) return;
        this.baseline = baseline;
        this.lastSeen = lastSeen;
    }

    public Decision onObservation(Observation obs, boolean autoEnabled) {
        if (obs == null) throw new IllegalArgumentException("observation required");
        if (!hasGroup) {
            if (obs.isEmpty()) {
                return startNewGroup(obs, 0, 0, false, "empty-page-baseline");
            }
            return startNewGroup(obs, obs.objectCount, obs.objectCount, false,
                    "existing-page-baseline");
        }
        if (sameIdentity(obs)) {
            return acceptSameGroup(obs, autoEnabled, "same-identity");
        }
        if (obs.isEmpty()) {
            boolean known = hasCandidate(obs);
            recordCandidate(obs);
            return ignored(known
                    ? "empty-identity-known; active page preserved"
                    : "empty-candidate-recorded; active page preserved");
        }
        if (hasContentSnapshot()) {
            materializeContentKeys();
            if (!contentKeys.isEmpty()) {
                ArrayList<ObjectKey> obsKeys = obs.materializeKeys();
                if (contentProvesSamePage(contentKeys, obsKeys)) {
                    return mergeByContent(obs, obsKeys, autoEnabled);
                }
            }
        }
        boolean fromEmptyCandidate = hasCandidate(obs);
        if (fromEmptyCandidate) {
            removeCandidate(obs);
            if (obs.objectCount == 1) {
                return startNewGroup(obs, 0, 1, autoEnabled,
                        "empty-candidate-first-stroke");
            }
            return startNewGroup(obs, obs.objectCount, obs.objectCount, false,
                    "empty-candidate-loaded-content");
        }
        return startNewGroup(obs, obs.objectCount, obs.objectCount, false,
                "new-page-baseline");
    }

    /**
     * Authoritative baseline from a public appendObject/appendObjectList hook:
     * the index of the first appended object is exactly the number of objects
     * that already existed, so a blank page's first stroke gives baseline 0 and
     * an existing note's first added stroke keeps every earlier object out of
     * the conversion range. Only identity is used here; object content keys are
     * refreshed by the next getObjectList snapshot.
     */
    public Decision onUserAppend(Object wrapper, String pageId, int runtimeHandle,
            int newObjectIndex, int totalCount, boolean autoEnabled) {
        if (wrapper == null) throw new IllegalArgumentException("wrapper required");
        if (newObjectIndex < 0 || totalCount <= newObjectIndex) {
            return ignored("append-index-unusable");
        }
        String id = (pageId != null && pageId.length() > 0) ? pageId : null;
        // sameIdentity() already matches a different wrapper object through the
        // public page id / runtime handle, so an append on an existing note
        // keeps every earlier object outside the conversion range.
        boolean same = hasGroup && sameIdentity(wrapper, id, runtimeHandle);
        if (!same) {
            if (hasGroup) preserveEmptyActiveAsCandidates();
            hasGroup = true;
            currentGroupId = nextGroupId++;
            setActivePage(wrapper);
            aliases.clear();
            addAlias(wrapper, id, runtimeHandle);
            baseline = newObjectIndex;
            lastSeen = totalCount;
            authoritative = true;
            clearContentSnapshot();
            removeCandidate(wrapper, id, runtimeHandle);
            return new Decision(true, true, true, autoEnabled, baseline, lastSeen,
                    currentGroupId, wrapper, "append-baseline-" + newObjectIndex);
        }
        boolean baselineReanchored = false;
        if (baseline < 0) baseline = newObjectIndex;
        else if (baseline > newObjectIndex) {
            // 页面实际对象数已低于旧基线（如擦除未命中移除事件），
            // 重锚至真实追加前对象数，防止新笔迹被旧基线吞入。
            baseline = newObjectIndex;
            clearContentSnapshot();
            baselineReanchored = true;
        }
        boolean shrunkBeforeAppend = totalCount < lastSeen;
        if (shrunkBeforeAppend) {
            // 同页未低于基线但先缩小再追加时，旧对象键快照已过期，需同步 lastSeen。
            clearContentSnapshot();
        }
        boolean grew = totalCount > lastSeen;
        lastSeen = totalCount;
        boolean schedule = autoEnabled && totalCount > baseline
                && (grew || shrunkBeforeAppend || baselineReanchored);
        authoritative = true;
        setActivePage(wrapper);
        addAlias(wrapper, id, runtimeHandle);
        return new Decision(true, false, false, schedule,
                baseline, lastSeen, currentGroupId, wrapper, "append-same-page");
    }

    /** SpenWNote.ObjectEventListener history event types (public constants). */
    public static final int HISTORY_COMMIT = 0;
    public static final int HISTORY_UNDO = 1;
    public static final int HISTORY_REDO = 2;
    public static final int HISTORY_REMOVE = 3;
    public static final int HISTORY_SUBMIT = 4;

    /**
     * Only forward-direction user additions may establish a baseline. Undo,
     * redo and remove events re-introduce or delete existing ink and must never
     * arm automatic conversion.
     */
    public static boolean isUserAddEvent(int historyEventType) {
        return historyEventType == HISTORY_COMMIT || historyEventType == HISTORY_SUBMIT;
    }

    /**
     * Baseline decision from a public SpenWNote.ObjectEventListener
     * onObjectAdded callback: the event carries the added objects and the
     * page's current public object count, so the pre-add count is exact.
     */
    public Decision onObjectAddedEvent(Object wrapper, String pageId, int runtimeHandle,
            int addedCount, int afterCount, int historyEventType, boolean autoEnabled) {
        if (wrapper == null) throw new IllegalArgumentException("wrapper required");
        if (!isUserAddEvent(historyEventType)) {
            return ignored("history-event-" + historyEventType);
        }
        if (addedCount <= 0 || afterCount < addedCount) {
            return ignored("object-added-count-unusable");
        }
        int before = afterCount - addedCount;
        String id = (pageId != null && pageId.length() > 0) ? pageId : null;
        if (hasGroup && sameIdentity(wrapper, id, runtimeHandle) && baseline > before) {
            // The live page now has fewer objects than the stored baseline
            // (for example after an eraser or page edit whose removal preceded
            // this stroke, or an old-page snapshot mismatch). Re-anchor at the
            // true pre-add count so newly written strokes are never stranded.
            baseline = before;
            lastSeen = before;
            clearContentSnapshot();
        }
        return onUserAppend(wrapper, pageId, runtimeHandle, before, afterCount, autoEnabled);
    }

    /**
     * Re-anchors the conversion range at the first confirmed stroke of a pending
     * user batch. Called after a passive read of another page replaced the
     * active group: the batch strokes were each confirmed by a real user-add
     * event, so they are new ink and must stay inside the range. Never lowers
     * the baseline below the batch start, and never applies to history ink.
     */
    public Decision adoptPendingStart(Object wrapper, String pageId, int runtimeHandle,
            int batchStart, int totalCount, boolean autoEnabled) {
        if (wrapper == null) throw new IllegalArgumentException("wrapper required");
        if (batchStart < 0 || totalCount < batchStart) {
            return ignored("pending-start-unusable");
        }
        String id = (pageId != null && pageId.length() > 0) ? pageId : null;
        boolean same = hasGroup && sameIdentity(wrapper, id, runtimeHandle);
        if (!same) {
            if (hasGroup) preserveEmptyActiveAsCandidates();
            hasGroup = true;
            currentGroupId = nextGroupId++;
            setActivePage(wrapper);
            aliases.clear();
            addAlias(wrapper, id, runtimeHandle);
            baseline = batchStart;
            lastSeen = totalCount;
            authoritative = true;
            clearContentSnapshot();
            removeCandidate(wrapper, id, runtimeHandle);
            return new Decision(true, true, true, autoEnabled && totalCount > batchStart,
                    baseline, lastSeen, currentGroupId, wrapper,
                    "pending-start-" + batchStart);
        }
        if (baseline < 0 || baseline > batchStart) baseline = batchStart;
        lastSeen = Math.max(lastSeen, totalCount);
        authoritative = true;
        setActivePage(wrapper);
        addAlias(wrapper, id, runtimeHandle);
        return new Decision(true, false, false, autoEnabled && totalCount > baseline,
                baseline, lastSeen, currentGroupId, wrapper,
                "pending-start-resumed-" + batchStart);
    }

    /**
     * Authoritative removal update from SpenWNote.ObjectEventListener
     * onObjectRemoved (for example stroke/area eraser or delete). Keeps the
     * baseline aligned with the shrunk page so subsequent strokes convert
     * normally instead of stalling behind a stale oversized baseline.
     */
    public Decision onObjectRemovedEvent(Object wrapper, String pageId, int runtimeHandle,
            int removedCount, int afterCount, int remainingPendingCount) {
        if (wrapper == null) throw new IllegalArgumentException("wrapper required");
        if (afterCount < 0) return ignored("object-removed-count-unusable");
        if (!hasGroup) return ignored("object-removed-no-group");
        String id = (pageId != null && pageId.length() > 0) ? pageId : null;
        if (!sameIdentity(wrapper, id, runtimeHandle)) {
            return ignored("object-removed-other-page");
        }
        int pending = Math.max(0, Math.min(remainingPendingCount, afterCount));
        if (pending == 0) {
            baseline = afterCount;
            lastSeen = afterCount;
        } else {
            int maxBaseline = afterCount - pending;
            if (baseline < 0 || baseline > maxBaseline) baseline = maxBaseline;
            lastSeen = afterCount;
        }
        authoritative = true;
        setActivePage(wrapper);
        addAlias(wrapper, id, runtimeHandle);
        clearContentSnapshot();
        return new Decision(true, false, false, false, baseline, lastSeen,
                currentGroupId, wrapper, "object-removed-" + Math.max(0, removedCount));
    }

    private static boolean pruneDeadEntry(ArrayList<Alias> list, int index) {
        Alias a = list.get(index);
        if (a.wrapper() == null) {
            a.wrapperRef = null;
            if (!a.hasStrongIdentity()) {
                list.remove(index);
                return true;
            }
        }
        return false;
    }

    private boolean sameIdentity(Object wrapper, String id, int handle) {
        boolean matched = false;
        for (int i = aliases.size() - 1; i >= 0; i--) {
            if (pruneDeadEntry(aliases, i)) continue;
            if (!matched && identityMatches(aliases.get(i), wrapper, id, handle)) {
                matched = true;
            }
        }
        return matched;
    }

    private void addAlias(Object wrapper, String id, int handle) {
        Alias existing = null;
        for (int i = aliases.size() - 1; i >= 0; i--) {
            if (pruneDeadEntry(aliases, i)) continue;
            Alias a = aliases.get(i);
            Object aw = a.wrapper();
            if (existing == null && ((aw != null && aw == wrapper)
                    || (aw == null && identityMatches(a, wrapper, id, handle)))) {
                existing = a;
            }
        }
        if (existing != null) {
            if (wrapper != null) existing.setWrapper(wrapper);
            if (id != null) existing.id = id;
            if (handle > 0) existing.handle = handle;
            return;
        }
        aliases.add(new Alias(wrapper, id, handle));
        while (aliases.size() > MAX_ALIASES) aliases.remove(0);
    }

    private void removeCandidate(Object wrapper, String id, int handle) {
        for (int i = emptyCandidates.size() - 1; i >= 0; i--) {
            if (pruneDeadEntry(emptyCandidates, i)) continue;
            if (identityMatches(emptyCandidates.get(i), wrapper, id, handle)) {
                emptyCandidates.remove(i);
            }
        }
    }

    /**
     * Baseline update for a snapshot already proven to be the same page. When
     * the baseline was established by a public append observation the exact
     * new-object range is known, so a later large snapshot must not be treated
     * as "existing content" (that protection is only for unproven first loads).
     */
    private PageBaseline.Decision samePageBaseline(Object currentWrapper, int size,
            boolean autoEnabled) {
        if (!authoritative) {
            return PageBaseline.onSnapshot(true, currentWrapper, null, baseline, lastSeen,
                    currentWrapper, null, size, autoEnabled);
        }
        int newBaseline = (baseline < 0 || size < baseline) ? size : baseline;
        boolean grew = size > lastSeen;
        boolean schedule = autoEnabled && grew && size > newBaseline;
        return new PageBaseline.Decision(false, false, schedule, newBaseline, size);
    }

    private void clearContentSnapshot() {
        contentKeys.clear();
        pendingContentProvider = null;
        pendingContentCount = 0;
    }

    private boolean hasContentSnapshot() {
        return !contentKeys.isEmpty() || (pendingContentProvider != null && pendingContentCount > 0);
    }

    private void materializeContentKeys() {
        if (pendingContentProvider == null) return;
        ObjectKeyProvider provider = pendingContentProvider;
        pendingContentProvider = null;
        pendingContentCount = 0;
        contentKeys.clear();
        List<ObjectKey> provided = provider.provide();
        if (provided != null && !provided.isEmpty()) {
            contentKeys.addAll(provided);
        }
    }

    private void setContentSnapshot(Observation obs) {
        clearContentSnapshot();
        if (obs.hasMaterializedObjects()) {
            contentKeys.addAll(obs.materializedObjects());
        } else if (obs.objectCount > 0 && obs.pendingKeyProvider() != null) {
            pendingContentProvider = obs.pendingKeyProvider();
            pendingContentCount = obs.objectCount;
        }
    }

    private void setMaterializedContentKeys(List<ObjectKey> keys) {
        clearContentSnapshot();
        if (keys != null && !keys.isEmpty()) {
            contentKeys.addAll(keys);
        }
    }

    private Decision acceptSameGroup(Observation obs, boolean autoEnabled, String reason) {
        PageBaseline.Decision bd = samePageBaseline(obs.wrapper, obs.objectCount, autoEnabled);
        baseline = bd.baseline;
        lastSeen = bd.lastSeen;
        setContentSnapshot(obs);
        setActivePage(obs.wrapper);
        addAlias(obs);
        return new Decision(true, false, false, bd.scheduleAuto,
                baseline, lastSeen, currentGroupId, obs.wrapper, reason);
    }

    private Decision mergeByContent(Observation obs, List<ObjectKey> obsKeys, boolean autoEnabled) {
        String relation = contentRelation(contentKeys, obsKeys);
        PageBaseline.Decision bd = samePageBaseline(obs.wrapper, obs.objectCount, autoEnabled);
        baseline = bd.baseline;
        lastSeen = bd.lastSeen;
        setMaterializedContentKeys(obsKeys);
        setActivePage(obs.wrapper);
        addAlias(obs);
        removeCandidate(obs);
        return new Decision(true, false, false, bd.scheduleAuto,
                baseline, lastSeen, currentGroupId, obs.wrapper,
                "same-visual-page:" + relation);
    }

    private Decision startNewGroup(Observation obs, int newBaseline, int newLastSeen,
            boolean scheduleAuto, String reason) {
        if (hasGroup) preserveEmptyActiveAsCandidates();
        hasGroup = true;
        currentGroupId = nextGroupId++;
        setActivePage(obs.wrapper);
        aliases.clear();
        addAlias(obs);
        baseline = newBaseline;
        lastSeen = newLastSeen;
        authoritative = false;
        setContentSnapshot(obs);
        removeCandidate(obs);
        return new Decision(true, true, true, scheduleAuto,
                baseline, lastSeen, currentGroupId, obs.wrapper, reason);
    }

    private Decision ignored(String reason) {
        return new Decision(false, false, false, false, baseline, lastSeen,
                currentGroupId, activePage(), reason);
    }

    private boolean sameIdentity(Observation obs) {
        return sameIdentity(obs.wrapper, obs.pageId, obs.runtimeHandle);
    }

    private void addAlias(Observation obs) {
        addAlias(obs.wrapper, obs.pageId, obs.runtimeHandle);
    }

    private boolean isProvenEmptyActivePage() {
        return hasGroup && baseline == 0 && lastSeen == 0 && !hasContentSnapshot();
    }

    private void preserveEmptyActiveAsCandidates() {
        if (!isProvenEmptyActivePage()) return;
        for (int i = aliases.size() - 1; i >= 0; i--) {
            if (pruneDeadEntry(aliases, i)) continue;
            Alias a = aliases.get(i);
            recordCandidate(a.wrapper(), a.id, a.handle);
        }
    }

    private static boolean identityMatches(Alias a, Object wrapper, String id, int handle) {
        Object aliasWrapper = a.wrapper();
        if (aliasWrapper != null && wrapper != null && aliasWrapper == wrapper) return true;
        boolean hasId = id != null && id.length() > 0;
        if (hasId && a.id != null) return id.equals(a.id);
        if (hasId != (a.id != null)) {
            return handle > 0 && handle == a.handle;
        }
        return handle > 0 && handle == a.handle;
    }

    private boolean hasCandidate(Observation obs) {
        boolean matched = false;
        for (int i = emptyCandidates.size() - 1; i >= 0; i--) {
            if (pruneDeadEntry(emptyCandidates, i)) continue;
            if (!matched && identityMatches(emptyCandidates.get(i),
                    obs.wrapper, obs.pageId, obs.runtimeHandle)) {
                matched = true;
            }
        }
        return matched;
    }

    private void recordCandidate(Observation obs) {
        recordCandidate(obs.wrapper, obs.pageId, obs.runtimeHandle);
    }

    private void recordCandidate(Object wrapper, String id, int handle) {
        if (wrapper == null && id == null && handle <= 0) return;
        Alias existing = null;
        for (int i = emptyCandidates.size() - 1; i >= 0; i--) {
            if (pruneDeadEntry(emptyCandidates, i)) continue;
            Alias a = emptyCandidates.get(i);
            if (existing == null && identityMatches(a, wrapper, id, handle)) {
                existing = a;
            }
        }
        if (existing != null) {
            if (wrapper != null) existing.setWrapper(wrapper);
            if (id != null) existing.id = id;
            if (handle > 0) existing.handle = handle;
            return;
        }
        emptyCandidates.add(new Alias(wrapper, id, handle));
        while (emptyCandidates.size() > MAX_EMPTY_CANDIDATES) emptyCandidates.remove(0);
    }

    private void removeCandidate(Observation obs) {
        removeCandidate(obs.wrapper, obs.pageId, obs.runtimeHandle);
    }

    private static boolean contentProvesSamePage(List<ObjectKey> previous, List<ObjectKey> next) {
        if (previous == null || next == null || previous.isEmpty() || next.isEmpty()) return false;
        int min = Math.min(previous.size(), next.size());
        for (int i = 0; i < min; i++) {
            ObjectKey a = previous.get(i);
            ObjectKey b = next.get(i);
            if (a == null || b == null || !a.sameAs(b)) return false;
        }
        return true;
    }

    private static String contentRelation(List<ObjectKey> previous, List<ObjectKey> next) {
        if (previous.size() == next.size()) return "content-equal";
        if (next.size() > previous.size()) return "content-prefix-extension";
        return "content-prefix-truncation";
    }
}
