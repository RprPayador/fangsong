package com.ruisui.fangsong.core;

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

    public static final class Observation {
        public final Object wrapper;
        public final String pageId;
        public final int runtimeHandle;
        public final ArrayList<ObjectKey> objects;

        public Observation(Object wrapper, String pageId, int runtimeHandle,
                List<ObjectKey> objects) {
            if (wrapper == null) throw new IllegalArgumentException("wrapper required");
            this.wrapper = wrapper;
            this.pageId = (pageId != null && pageId.length() > 0) ? pageId : null;
            this.runtimeHandle = runtimeHandle;
            this.objects = objects == null
                    ? new ArrayList<ObjectKey>() : new ArrayList<ObjectKey>(objects);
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
        Object wrapper;
        String id;
        int handle;
    }

    private boolean hasGroup = false;
    private long nextGroupId = 1L;
    private long currentGroupId = 0L;
    private Object activePage;
    private final ArrayList<Alias> aliases = new ArrayList<Alias>();
    private final ArrayList<Alias> emptyCandidates = new ArrayList<Alias>();
    private int baseline = -1;
    private int lastSeen = -1;
    private final ArrayList<ObjectKey> contentKeys = new ArrayList<ObjectKey>();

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
            if (obs.objects.isEmpty()) {
                return startNewGroup(obs, 0, 0, false, "empty-page-baseline");
            }
            return startNewGroup(obs, obs.objects.size(), obs.objects.size(), false,
                    "existing-page-baseline");
        }
        if (sameIdentity(obs)) {
            return acceptSameGroup(obs, autoEnabled, "same-identity");
        }
        if (obs.objects.isEmpty()) {
            boolean known = hasCandidate(obs);
            recordCandidate(obs);
            return ignored(known
                    ? "empty-identity-known; active page preserved"
                    : "empty-candidate-recorded; active page preserved");
        }
        if (!contentKeys.isEmpty() && contentProvesSamePage(contentKeys, obs.objects)) {
            return mergeByContent(obs, autoEnabled);
        }
        boolean fromEmptyCandidate = hasCandidate(obs);
        if (fromEmptyCandidate) {
            removeCandidate(obs);
            preserveEmptyActiveAsCandidates();
            if (obs.objects.size() == 1) {
                return startNewGroup(obs, 0, 1, autoEnabled,
                        "empty-candidate-first-stroke");
            }
            return startNewGroup(obs, obs.objects.size(), obs.objects.size(), false,
                    "empty-candidate-loaded-content");
        }
        preserveEmptyActiveAsCandidates();
        return startNewGroup(obs, obs.objects.size(), obs.objects.size(), false,
                "new-page-baseline");
    }

    private Decision acceptSameGroup(Observation obs, boolean autoEnabled, String reason) {
        PageBaseline.Decision bd = PageBaseline.onSnapshot(
                true, activePage, null, baseline, lastSeen,
                activePage, null, obs.objects.size(), autoEnabled);
        baseline = bd.baseline;
        lastSeen = bd.lastSeen;
        contentKeys.clear();
        contentKeys.addAll(obs.objects);
        activePage = obs.wrapper;
        addAlias(obs);
        return new Decision(true, false, false, bd.scheduleAuto,
                baseline, lastSeen, currentGroupId, activePage, reason);
    }

    private Decision mergeByContent(Observation obs, boolean autoEnabled) {
        String relation = contentRelation(contentKeys, obs.objects);
        PageBaseline.Decision bd = PageBaseline.onSnapshot(
                true, activePage, null, baseline, lastSeen,
                activePage, null, obs.objects.size(), autoEnabled);
        baseline = bd.baseline;
        lastSeen = bd.lastSeen;
        contentKeys.clear();
        contentKeys.addAll(obs.objects);
        activePage = obs.wrapper;
        addAlias(obs);
        removeCandidate(obs);
        return new Decision(true, false, false, bd.scheduleAuto,
                baseline, lastSeen, currentGroupId, activePage,
                "same-visual-page:" + relation);
    }

    private Decision startNewGroup(Observation obs, int newBaseline, int newLastSeen,
            boolean scheduleAuto, String reason) {
        if (hasGroup) preserveEmptyActiveAsCandidates();
        hasGroup = true;
        currentGroupId = nextGroupId++;
        activePage = obs.wrapper;
        aliases.clear();
        addAlias(obs);
        baseline = newBaseline;
        lastSeen = newLastSeen;
        contentKeys.clear();
        contentKeys.addAll(obs.objects);
        removeCandidate(obs);
        return new Decision(true, true, true, scheduleAuto,
                baseline, lastSeen, currentGroupId, activePage, reason);
    }

    private Decision ignored(String reason) {
        return new Decision(false, false, false, false, baseline, lastSeen,
                currentGroupId, activePage, reason);
    }

    private boolean sameIdentity(Observation obs) {
        for (Alias a : aliases) {
            if (identityMatches(a, obs.wrapper, obs.pageId, obs.runtimeHandle)) return true;
        }
        return false;
    }

    private void addAlias(Observation obs) {
        for (Alias a : aliases) {
            if (a.wrapper == obs.wrapper) {
                if (obs.pageId != null) a.id = obs.pageId;
                if (obs.runtimeHandle > 0) a.handle = obs.runtimeHandle;
                return;
            }
        }
        Alias a = new Alias();
        a.wrapper = obs.wrapper;
        a.id = obs.pageId;
        a.handle = obs.runtimeHandle;
        aliases.add(a);
    }

    private void preserveEmptyActiveAsCandidates() {
        if (!hasGroup || !contentKeys.isEmpty()) return;
        for (Alias a : aliases) recordCandidate(a.wrapper, a.id, a.handle);
    }

    private static boolean identityMatches(Alias a, Object wrapper, String id, int handle) {
        if (a.wrapper == wrapper) return true;
        boolean hasId = id != null && id.length() > 0;
        if (hasId && a.id != null) return id.equals(a.id);
        if (hasId != (a.id != null)) {
            return handle > 0 && handle == a.handle;
        }
        return handle > 0 && handle == a.handle;
    }

    private boolean hasCandidate(Observation obs) {
        for (Alias a : emptyCandidates) {
            if (identityMatches(a, obs.wrapper, obs.pageId, obs.runtimeHandle)) return true;
        }
        return false;
    }

    private void recordCandidate(Observation obs) {
        recordCandidate(obs.wrapper, obs.pageId, obs.runtimeHandle);
    }

    private void recordCandidate(Object wrapper, String id, int handle) {
        for (Alias a : emptyCandidates) {
            if (identityMatches(a, wrapper, id, handle)) {
                if (wrapper != null) a.wrapper = wrapper;
                if (id != null) a.id = id;
                if (handle > 0) a.handle = handle;
                return;
            }
        }
        Alias a = new Alias();
        a.wrapper = wrapper;
        a.id = id;
        a.handle = handle;
        emptyCandidates.add(a);
        while (emptyCandidates.size() > MAX_EMPTY_CANDIDATES) emptyCandidates.remove(0);
    }

    private void removeCandidate(Observation obs) {
        for (int i = emptyCandidates.size() - 1; i >= 0; i--) {
            Alias a = emptyCandidates.get(i);
            if (identityMatches(a, obs.wrapper, obs.pageId, obs.runtimeHandle)) {
                emptyCandidates.remove(i);
            }
        }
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
