package com.ruisui.fangsong;

import android.content.BroadcastReceiver;
import android.graphics.Bitmap;
import android.graphics.PointF;
import android.util.Size;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import com.ruisui.fangsong.core.ControlProtocol;
import com.ruisui.fangsong.core.Converter;
import com.ruisui.fangsong.core.Geom;
import com.ruisui.fangsong.core.ClosedNoteLogPolicy;
import com.ruisui.fangsong.core.FormulaGate;
import com.ruisui.fangsong.core.FormulaSizing;
import com.ruisui.fangsong.core.GlyphRenderer;
import com.ruisui.fangsong.core.HandStrokeBuilder;
import com.ruisui.fangsong.core.HandStyle;
import com.ruisui.fangsong.core.HandWrittenGlyphs;
import com.ruisui.fangsong.core.HistoryGuard;
import com.ruisui.fangsong.core.InkStyle;
import com.ruisui.fangsong.core.PageTracker;
import com.ruisui.fangsong.core.PageTypography;
import com.ruisui.fangsong.core.Replacement;
import com.ruisui.fangsong.core.StrokeSpec;
import com.ruisui.fangsong.core.UndoReconcile;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Safe minimal rebuild. Scope is strictly limited to the Samsung Notes
 * process and one public SpenWPage.getObjectList() hook. No native hooks,
 * no system files, no hidden Samsung page methods, and no test injection.
 */
public class FangSongModule implements IXposedHookLoadPackage {
    static final String TAG = "FangSong: ";
    static final int VERSION = 114;
    static final String HOST_PACKAGE = "com.samsung.android.app.notes";
    static final String MODULE_PACKAGE = "com.ruisui.fangsong";
    static final long AUTO_DEBOUNCE_MS = 2500L;
    static final int UNDO_LIMIT = 20;
    static final int INIT_RETRY_LIMIT = 40;
    static final long INIT_RETRY_MS = 250L;

    static final Object lock = new Object();
    static Context appCtx;
    static ClassLoader hostCl;
    static boolean bridgeReady = false;
    static Object page;
    static String lastPageId;
    static List<?> lastList;
    static int autoBaseline = -1;
    static int lastSeenSize = -1;
    static final PageTracker pageTracker = new PageTracker();
    static Method pageGetIdMethod;
    static Method pageGetRuntimeHandleMethod;
    static boolean autoEnabled = false;
    static InkStyle inkStyle = InkStyle.STANDARD;
    static HandStyle handStyle = HandStyle.REGULAR;
    static boolean mixedEnabled = false;
    static boolean formulaEnabled = false;
    static boolean settingsLoaded = false;
    static boolean modifying = false;
    static boolean reg = false;
    static boolean envFailureLogged = false;
    static Handler mainHandler;
    static Runnable pendingTask;
    static int initRetryCount = 0;
    static Object appendBeforePage;
    static int appendBeforeCount = -1;
    static final java.util.ArrayList<Object> registeredNotes = new java.util.ArrayList<Object>();
    static final java.util.ArrayList<Object> closedNotes = new java.util.ArrayList<Object>();
    static final int CLOSED_NOTE_LIMIT = 64;
    static final HistoryGuard historyGuard = new HistoryGuard();
    static final ClosedNoteLogPolicy closedNoteLog =
            new ClosedNoteLogPolicy(ClosedNoteLogPolicy.DEFAULT_REPORT_EVERY, CLOSED_NOTE_LIMIT);
    static GlyphRepository glyphs;

    static Object recognizer;
    static Method recClear;
    static Method recAdd;
    static Method recRecognize;

    static final ArrayList<UndoEntry> undoStack = new ArrayList<UndoEntry>();
    static final ArrayList<Object> pendingAdded = new ArrayList<Object>();
    static final ArrayList<PageTracker.ObjectKey> pendingKeys = new ArrayList<PageTracker.ObjectKey>();
    static long pendingGroupId = 0L;
    static final PageTypography<Object> pageTypography = new PageTypography<Object>();
    static final PageTypography.KeyOf<Object> OBJECT_KEY_OF = new PageTypography.KeyOf<Object>() {
        @Override public PageTracker.ObjectKey keyOf(Object obj) {
            return SamsungBridge.objectKey(obj);
        }
    };

    static final class UndoEntry {
        final ArrayList<SamsungBridge.StrokeData> originals;
        final ArrayList<Object> added;
        final String pageId;
        final Object pageRef;
        final long groupId;

        UndoEntry(ArrayList<SamsungBridge.StrokeData> originals, List<Object> added,
                String pageId, Object pageRef, long groupId) {
            this.originals = originals;
            this.added = new ArrayList<Object>(added);
            this.pageId = pageId;
            this.pageRef = pageRef;
            this.groupId = groupId;
        }
    }

    static final Replacement.PageOps<Object> PAGE_OPS = new Replacement.PageOps<Object>() {
        @Override public boolean append(Object obj) throws Exception {
            if (page == null) throw new IllegalStateException("no captured page");
            Object r = page.getClass().getMethod("appendObject", SamsungBridge.baseClass()).invoke(page, obj);
            return !(r instanceof Boolean) || (Boolean) r;
        }

        @Override public boolean remove(Object obj) throws Exception {
            if (page == null) throw new IllegalStateException("no captured page");
            Object r = page.getClass().getMethod("removeObject", SamsungBridge.baseClass()).invoke(page, obj);
            return !(r instanceof Boolean) || (Boolean) r;
        }
    };

    static void log(String s) {
        XposedBridge.log(TAG + s);
    }

    static void logT(String s, Throwable t) {
        Throwable root = t;
        while (root != null && root.getCause() != null && root.getCause() != root) root = root.getCause();
        XposedBridge.log(TAG + s + ": " + t + (root != null && root != t ? "; root=" + root : ""));
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) throws Throwable {
        if (lp == null) return;
        if (!HOST_PACKAGE.equals(lp.packageName)) {
            if (MODULE_PACKAGE.equals(lp.packageName)) {
                log("ignore module package " + lp.packageName + "; no Samsung hooks");
            }
            return;
        }
        hostCl = lp.classLoader;
        log("handleLoadPackage Notes v" + VERSION);
        // Start the control channel as early as possible. If the Application
        // context is not attached yet, scheduleInitRetryLocked() retries on the
        // main looper without hooking any framework class.
        synchronized (lock) {
            ensureEnvironmentLocked();
            if (!reg) regReceiverLocked();
            scheduleInitRetryLocked();
        }
        try {
            SamsungBridge.init(lp.classLoader);
            bridgeReady = true;
        } catch (Throwable t) {
            logT("bridge init failed; module dormant", t);
            return;
        }
        try {
            installHook(lp.classLoader);
        } catch (Throwable t) {
            logT("hook install failed; module dormant", t);
        }
    }

    private static void installHook(ClassLoader cl) throws Exception {
        Class<?> wp = XposedHelpers.findClass("com.samsung.android.sdk.pen.worddoc.SpenWPage", cl);
        try { pageGetIdMethod = wp.getMethod("getId"); } catch (Throwable ignored) {}
        try { pageGetRuntimeHandleMethod = wp.getMethod("getRuntimeHandle"); } catch (Throwable ignored) {}
        Method target = null;
        try {
            target = wp.getMethod("getObjectList");
        } catch (Throwable ignored) {
            try {
                target = wp.getDeclaredMethod("getObjectList");
            } catch (Throwable ignored2) {}
        }
        if (target == null || target.getParameterTypes().length != 0) {
            log("SpenWPage.getObjectList() not found; module dormant");
            return;
        }
        XposedBridge.hookMethod(target, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    onPageObjects(p);
                } catch (Throwable t) {
                    logT("hook callback", t);
                }
            }
        });
        log("hooked SpenWPage.getObjectList v" + VERSION);
        hookUserAppend(wp);
        hookNoteObjectListener(cl);
    }

    /**
     * Registers the public SpenWNote.ObjectEventListener on every note instance
     * so real handwriting additions are observed through Samsung's own public
     * listener instead of assuming the public appendObject wrapper is used.
     * Only public SpenWNote constructors are hooked; no native/private method.
     */
    private static void hookNoteObjectListener(ClassLoader cl) {
        Class<?> noteClass;
        final Class<?> pageClass;
        final Class<?> listenerClass;
        try {
            noteClass = XposedHelpers.findClass("com.samsung.android.sdk.pen.worddoc.SpenWNote", cl);
            pageClass = XposedHelpers.findClass("com.samsung.android.sdk.pen.worddoc.SpenWPage", cl);
            listenerClass = XposedHelpers.findClass(
                    "com.samsung.android.sdk.pen.worddoc.SpenWNote$ObjectEventListener", cl);
        } catch (Throwable t) {
            logT("note listener classes unavailable; listener path disabled", t);
            return;
        }
        try {
            XposedBridge.hookAllConstructors(noteClass, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.thisObject == null || p.hasThrowable()) return;
                    registerNoteListener(p.thisObject, pageClass, listenerClass);
                }
            });
            log("hooked SpenWNote constructors for ObjectEventListener v" + VERSION);
        } catch (Throwable t) {
            logT("note constructor hook", t);
        }
    }

    private static void registerNoteListener(final Object note, Class<?> pageClass,
            Class<?> listenerClass) {
        try {
            synchronized (lock) {
                if (registeredNotes.contains(note)) return;
                if (closedNotes.contains(note)) return;
                if (isNoteClosed(note)) {
                    // Samsung reuses/closes note instances during load; a closed
                    // note can never deliver events, so stop retrying it instead
                    // of throwing SpenAlreadyClosedException on every stroke.
                    // Logging is throttled: first degrade, then sparse summaries.
                    if (closedNotes.size() < CLOSED_NOTE_LIMIT) closedNotes.add(note);
                    if (closedNoteLog.shouldLog(closedNotes.size())) {
                        log("note already closed; listener skipped ("
                                + closedNotes.size() + " closed notes known, "
                                + "limit=" + CLOSED_NOTE_LIMIT + ")");
                    }
                    return;
                }
            }
            Object listener = java.lang.reflect.Proxy.newProxyInstance(
                    listenerClass.getClassLoader(), new Class<?>[]{listenerClass},
                    new java.lang.reflect.InvocationHandler() {
                        @Override public Object invoke(Object proxy, Method m, Object[] args) {
                            try {
                                if ("onObjectAdded".equals(m.getName())) {
                                    onObjectAddedEvent(note, args);
                                } else if ("onObjectRemoved".equals(m.getName())) {
                                    onObjectRemovedEvent(note, args);
                                }
                                return null;
                            } catch (Throwable t) {
                                logT("object listener", t);
                                return null;
                            }
                        }
                    });
            note.getClass().getMethod("registerObjectEventListener", listenerClass)
                    .invoke(note, listener);
            synchronized (lock) {
                registeredNotes.add(note);
            }
            log("object listener registered on note @" + Integer.toHexString(
                    System.identityHashCode(note)));
        } catch (Throwable t) {
            Throwable root = rootCause(t);
            if (isAlreadyClosed(root) || isAlreadyClosed(t)) {
                synchronized (lock) {
                    if (closedNotes.size() < CLOSED_NOTE_LIMIT) closedNotes.add(note);
                    if (closedNoteLog.shouldLog(closedNotes.size())) {
                        log("registerObjectEventListener skipped: note already closed"
                                + " (closed notes known=" + closedNotes.size()
                                + ", limit=" + CLOSED_NOTE_LIMIT + ")");
                    }
                }
                return;
            }
            log("registerObjectEventListener failed: " + t.getClass().getName()
                    + ": " + t.getMessage() + (root != t && root != null
                    ? "; root=" + root.getClass().getName() + ": " + root.getMessage() : ""));
        }
    }

    private static Throwable rootCause(Throwable t) {
        Throwable root = t;
        int depth = 0;
        while (root != null && root.getCause() != null && root.getCause() != root && depth < 8) {
            root = root.getCause();
            depth++;
        }
        return root;
    }

    private static boolean isAlreadyClosed(Throwable t) {
        return t != null && t.getClass().getName().contains("SpenAlreadyClosedException");
    }

    /**
     * Public SpenWNote.isClosed()/getHandle(): a closed note or an invalid
     * handle can never deliver listener events, so it is skipped once.
     */
    private static boolean isNoteClosed(Object note) {
        if (note == null) return true;
        try {
            Object closed = note.getClass().getMethod("isClosed").invoke(note);
            if (closed instanceof Boolean && (Boolean) closed) return true;
        } catch (Throwable ignored) {}
        try {
            Object handle = note.getClass().getMethod("getHandle").invoke(note);
            if (handle instanceof Integer && (Integer) handle == 0) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    private static void onObjectAddedEvent(Object note, Object[] args) {
        if (args == null || args.length < 3) return;
        Object pageObj = args[0];
        Object listObj = args[1];
        int historyType = args[2] instanceof Integer ? (Integer) args[2] : -1;
        if (!(pageObj instanceof Object) || !(listObj instanceof List)) return;
        int added = ((List<?>) listObj).size();
        synchronized (lock) {
            if (modifying) {
                log("object listener: module write ignored (modifying)");
                return;
            }
            if (HistoryGuard.isHistoryEvent(historyType)) {
                // Samsung's own undo/redo/remove restored existing ink. It is not
                // new handwriting: cancel pending work, adopt the restored object
                // count as the new baseline, and suppress auto conversion until a
                // genuine user addition arrives.
                cancelPendingLocked();
                clearPendingAddedLocked();
                historyGuard.onHistoryEvent(historyType, pageTracker.currentGroupId());
                int restored = publicObjectCount(pageObj);
                if (restored < 0) restored = lastSeenSize;
                page = pageObj;
                String histId = pageIdOf(pageObj);
                if (histId != null) lastPageId = histId;
                PageTracker.Decision adopted = pageTracker.forceBaseline(pageObj, histId,
                        pageRuntimeHandleOf(pageObj), restored, "history-" + historyType);
                autoBaseline = adopted.baseline;
                lastSeenSize = adopted.lastSeen;
                refreshLastListForceLocked();
                pageTypography.pruneMissing(lastList, OBJECT_KEY_OF);
                reconcileUndoAfterHistoryLocked(historyType);
                log("history: type=" + historyType + " restored=" + restored
                        + " baseline=" + adopted.baseline + " auto suppressed"
                        + " undoDepth=" + undoStack.size());
                return;
            }
            if (!PageTracker.isUserAddEvent(historyType)) {
                log("object listener: ignored history event " + historyType);
                return;
            }
            ensureEnvironmentLocked();
            if (!reg) regReceiverLocked();
            int after = publicObjectCount(pageObj);
            if (after < added) after = lastSeenSize + added;
            String id = pageIdOf(pageObj);
            int runtimeHandle = pageRuntimeHandleOf(pageObj);
            PageTracker.Decision decision = pageTracker.onObjectAddedEvent(
                    pageObj, id, runtimeHandle, added, after, historyType, autoEnabled);
            if (decision.accepted) historyGuard.onUserAdd(decision.groupId);
            if (!decision.accepted) {
                log("object listener ignored: added=" + added + " after=" + after
                        + " reason=" + decision.reason);
                return;
            }
            page = pageObj;
            if (id != null || decision.pageChanged) lastPageId = id;
            autoBaseline = decision.baseline;
            lastSeenSize = decision.lastSeen;
            if (decision.pageChanged) {
                clearPendingAddedLocked();
                pageTypography.ensureGroup(decision.groupId);
            }
            recordPendingAddedLocked(decision.groupId, (List<?>) listObj);
            refreshLastListForceLocked();
            if (decision.clearUndo && !undoStack.isEmpty()) {
                undoStack.clear();
                log("object listener: page group changed; cleared in-memory undo");
            }
            log("object added: wrapper=@" + Integer.toHexString(
                            System.identityHashCode(pageObj))
                    + " id=" + id + " added=" + added + " after=" + after
                    + " baseline=" + decision.baseline + " pending=" + pendingAdded.size()
                    + " reason=" + decision.reason);
            if (decision.scheduleAuto) {
                log("auto: object added " + decision.baseline + "->" + decision.lastSeen
                        + ", wait " + AUTO_DEBOUNCE_MS + " ms");
                scheduleAutoLocked(AUTO_DEBOUNCE_MS);
            }
        }
    }

    private static void onObjectRemovedEvent(Object note, Object[] args) {
        if (args == null || args.length < 3) return;
        Object pageObj = args[0];
        Object listObj = args[1];
        int historyType = args[2] instanceof Integer ? (Integer) args[2] : -1;
        if (pageObj == null || !(listObj instanceof List)) return;
        List<?> removedList = (List<?>) listObj;
        int removed = removedList.size();
        synchronized (lock) {
            if (modifying) {
                log("object listener: module remove ignored (modifying)");
                return;
            }
            String id = pageIdOf(pageObj);
            int runtimeHandle = pageRuntimeHandleOf(pageObj);
            if (!pageTracker.matchesActivePage(pageObj, id, runtimeHandle)) {
                log("object removed ignored (non-active page): removed=" + removed
                        + " historyType=" + historyType);
                return;
            }
            page = pageObj;
            if (id != null) lastPageId = id;
            refreshLastListForceLocked();
            int after = publicObjectCount(pageObj);
            if (after < 0 && lastList != null) after = lastList.size();
            if (after < 0) after = Math.max(0, lastSeenSize - removed);

            removePendingObjectsLocked(removedList);
            pageTypography.onObjectsRemoved(removedList, OBJECT_KEY_OF);
            if (after == 0) {
                clearPendingAddedLocked();
                pageTypography.clear();
            } else {
                prunePendingAgainstLastListLocked();
                pageTypography.pruneMissing(lastList, OBJECT_KEY_OF);
            }

            if (HistoryGuard.isHistoryEvent(historyType)) {
                cancelPendingLocked();
                clearPendingAddedLocked();
                historyGuard.onHistoryEvent(historyType, pageTracker.currentGroupId());
                PageTracker.Decision adopted = pageTracker.forceBaseline(pageObj, id,
                        runtimeHandle, after, "remove-history-" + historyType);
                autoBaseline = adopted.baseline;
                lastSeenSize = adopted.lastSeen;
                reconcileUndoAfterHistoryLocked(historyType);
                log("object removed (history): type=" + historyType + " removed=" + removed
                        + " after=" + after + " baseline=" + adopted.baseline
                        + " undoDepth=" + undoStack.size());
                return;
            }

            int remainingPending = (pendingGroupId == pageTracker.currentGroupId())
                    ? pendingAdded.size() : 0;
            PageTracker.Decision decision = pageTracker.onObjectRemovedEvent(
                    pageObj, id, runtimeHandle, removed, after, remainingPending);
            if (!decision.accepted) {
                log("object removed ignored: removed=" + removed + " after=" + after
                        + " reason=" + decision.reason);
                return;
            }
            autoBaseline = decision.baseline;
            lastSeenSize = decision.lastSeen;
            if (remainingPending == 0 || decision.lastSeen <= decision.baseline) {
                cancelPendingLocked();
                clearPendingAddedLocked();
            } else if (autoEnabled) {
                scheduleAutoLocked(AUTO_DEBOUNCE_MS);
            }
            log("object removed: removed=" + removed + " after=" + after
                    + " baseline=" + decision.baseline + " pending=" + remainingPending
                    + " historyType=" + historyType);
        }
    }

    private static void clearPendingAddedLocked() {
        pendingAdded.clear();
        pendingKeys.clear();
        pendingGroupId = 0L;
    }

    private static void recordPendingAddedLocked(long groupId, List<?> objects) {
        if (objects == null || objects.isEmpty()) return;
        if (pendingGroupId != 0L && pendingGroupId != groupId) {
            clearPendingAddedLocked();
        }
        pendingGroupId = groupId;
        for (Object o : objects) {
            if (o == null) continue;
            PageTracker.ObjectKey key = SamsungBridge.objectKey(o);
            boolean dup = false;
            for (int i = 0; i < pendingAdded.size(); i++) {
                if (pendingAdded.get(i) == o
                        || (key.valid() && pendingKeys.get(i).sameAs(key))) {
                    dup = true;
                    break;
                }
            }
            if (!dup) {
                pendingAdded.add(o);
                pendingKeys.add(key);
            }
        }
    }

    private static void removePendingObjectsLocked(List<?> removed) {
        if (removed == null || removed.isEmpty() || pendingAdded.isEmpty()) return;
        for (Object rem : removed) {
            if (rem == null) continue;
            PageTracker.ObjectKey rKey = SamsungBridge.objectKey(rem);
            for (int i = pendingAdded.size() - 1; i >= 0; i--) {
                if (pendingAdded.get(i) == rem
                        || (rKey.valid() && pendingKeys.get(i).sameAs(rKey))) {
                    pendingAdded.remove(i);
                    pendingKeys.remove(i);
                }
            }
        }
    }

    private static void prunePendingAgainstLastListLocked() {
        if (pendingAdded.isEmpty() || lastList == null) return;
        if (lastList.isEmpty()) {
            clearPendingAddedLocked();
            return;
        }
        ArrayList<PageTracker.ObjectKey> liveKeys =
                new ArrayList<PageTracker.ObjectKey>(lastList.size());
        boolean anyValidLiveKey = false;
        for (Object live : lastList) {
            PageTracker.ObjectKey lk = SamsungBridge.objectKey(live);
            liveKeys.add(lk);
            if (lk.valid()) anyValidLiveKey = true;
        }
        for (int i = pendingAdded.size() - 1; i >= 0; i--) {
            Object p = pendingAdded.get(i);
            PageTracker.ObjectKey pk = pendingKeys.get(i);
            Object matchedLive = null;
            for (int j = 0; j < lastList.size(); j++) {
                Object live = lastList.get(j);
                if (live == p || (pk.valid() && pk.sameAs(liveKeys.get(j)))) {
                    matchedLive = live;
                    break;
                }
            }
            if (matchedLive != null) {
                pendingAdded.set(i, matchedLive);
            } else if (anyValidLiveKey || !pk.valid()) {
                pendingAdded.remove(i);
                pendingKeys.remove(i);
            }
        }
    }

    private static int livePageCountLocked() {
        int count = publicObjectCount(page);
        if (count >= 0) return count;
        return lastList == null ? 0 : lastList.size();
    }

    /**
     * Optional precise-baseline hook on the public appendObject /
     * appendObjectList methods. A cold-start first snapshot can already contain
     * several strokes, so the exact index of a user append is the only reliable
     * way to know how much ink is new. Module writes run with modifying=true and
     * are ignored here.
     */
    private static void hookUserAppend(Class<?> wp) {
        Method single = null;
        Method list = null;
        try { single = wp.getMethod("appendObject", SamsungBridge.baseClass()); }
        catch (Throwable ignored) {}
        try { list = wp.getMethod("appendObjectList", ArrayList.class); }
        catch (Throwable ignored) {}
        if (single == null && list == null) {
            log("appendObject hook unavailable; getObjectList baseline only");
            return;
        }
        XC_MethodHook appendHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (p.thisObject == null) return;
                synchronized (lock) {
                    if (modifying) return;
                    appendBeforePage = p.thisObject;
                    appendBeforeCount = publicObjectCount(p.thisObject);
                }
            }

            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.thisObject == null || p.hasThrowable()) return;
                synchronized (lock) {
                    if (modifying) return;
                    if (appendBeforePage != p.thisObject || appendBeforeCount < 0) return;
                    int added = appendedCount(p);
                    if (added <= 0) return;
                    int before = appendBeforeCount;
                    appendBeforePage = null;
                    appendBeforeCount = -1;
                    onUserAppendLocked(p.thisObject, before, before + added);
                }
            }
        };
        try { if (single != null) XposedBridge.hookMethod(single, appendHook); }
        catch (Throwable t) { logT("appendObject hook", t); }
        try { if (list != null) XposedBridge.hookMethod(list, appendHook); }
        catch (Throwable t) { logT("appendObjectList hook", t); }
        log("hooked appendObject/appendObjectList v" + VERSION);
    }

    private static int publicObjectCount(Object pageObj) {
        if (pageObj == null) return -1;
        try {
            Object v = pageObj.getClass().getMethod("getObjectCount", boolean.class).invoke(pageObj, false);
            return v instanceof Integer ? (Integer) v : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static int appendedCount(XC_MethodHook.MethodHookParam p) {
        if (p.args == null || p.args.length == 0) return 0;
        Object arg = p.args[0];
        if (arg instanceof List) return ((List<?>) arg).size();
        return arg == null ? 0 : 1;
    }

    private static void onUserAppendLocked(Object pageObj, int before, int after) {
        if (before < 0 || after <= before) return;
        ensureEnvironmentLocked();
        if (!reg) regReceiverLocked();
        if (lastList == null) {
            // No snapshot yet: the append itself gives an exact baseline.
            lastList = new ArrayList<Object>();
        }
        String id = pageIdOf(pageObj);
        int runtimeHandle = pageRuntimeHandleOf(pageObj);
        PageTracker.Decision decision = pageTracker.onUserAppend(
                pageObj, id, runtimeHandle, before, after, autoEnabled);
        if (!decision.accepted) {
            log("append ignored: before=" + before + " after=" + after
                    + " reason=" + decision.reason);
            return;
        }
        page = pageObj;
        if (id != null || decision.pageChanged) lastPageId = id;
        autoBaseline = decision.baseline;
        lastSeenSize = decision.lastSeen;
        if (decision.pageChanged) {
            clearPendingAddedLocked();
            pageTypography.ensureGroup(decision.groupId);
        }
        if (decision.clearUndo && !undoStack.isEmpty()) {
            undoStack.clear();
            log("append: page group changed; cleared in-memory undo");
        }
        log("append: wrapper=@" + Integer.toHexString(System.identityHashCode(pageObj))
                + " id=" + id + " before=" + before + " after=" + after
                + " baseline=" + decision.baseline + " reason=" + decision.reason);
        if (decision.scheduleAuto) {
            log("auto: append " + decision.baseline + "->" + decision.lastSeen
                    + ", wait " + AUTO_DEBOUNCE_MS + " ms");
            scheduleAutoLocked(AUTO_DEBOUNCE_MS);
        }
    }

    private static String pageIdOf(Object p) {
        if (p == null || pageGetIdMethod == null) return null;
        try {
            Object v = pageGetIdMethod.invoke(p);
            return v instanceof String ? (String) v : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static int pageRuntimeHandleOf(Object p) {
        if (p == null || pageGetRuntimeHandleMethod == null) return 0;
        try {
            Object v = pageGetRuntimeHandleMethod.invoke(p);
            return v instanceof Integer ? (Integer) v : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * Drops the module's top undo entry only when Samsung's own history removed
     * every object it added and the restored originals are back on the page, so
     * the depth stays consistent and no entry is consumed twice.
     */
    private static void reconcileUndoAfterHistoryLocked(int historyType) {
        if (undoStack.isEmpty()) return;
        UndoEntry entry = undoStack.get(undoStack.size() - 1);
        ArrayList<Object> current = new ArrayList<Object>();
        if (lastList != null) {
            for (Object o : lastList) if (o != null) current.add(o);
        }
        boolean anyAdded = false;
        for (Object added : entry.added) {
            for (Object o : current) {
                if (o == added) { anyAdded = true; break; }
            }
            if (anyAdded) break;
        }
        boolean anyOriginal = false;
        if (!anyAdded) {
            for (SamsungBridge.StrokeData data : entry.originals) {
                for (Object o : current) {
                    if (sameStrokeShape(data, o)) { anyOriginal = true; break; }
                }
                if (anyOriginal) break;
            }
        }
        UndoReconcile.Action action = UndoReconcile.decide(historyType,
                entry.groupId, pageTracker.currentGroupId(), anyAdded, anyOriginal);
        if (action == UndoReconcile.Action.CLEAR) {
            undoStack.clear();
            log("history: page group changed; cleared in-memory undo");
        } else if (action == UndoReconcile.Action.DROP) {
            undoStack.remove(undoStack.size() - 1);
            log("history: module transaction undone by Notes; undo depth=" + undoStack.size());
        } else {
            log("history: undo entry kept; depth=" + undoStack.size());
        }
    }

    /** Compares a saved snapshot with a live stroke by point count and ends only. */
    private static boolean sameStrokeShape(SamsungBridge.StrokeData data, Object live) {
        if (data == null || live == null || !SamsungBridge.isStroke(live)) return false;
        List<Geom.Point> pts = SamsungBridge.points(live);
        if (pts == null || pts.size() != data.xs.length || pts.size() < 2) return false;
        Geom.Point first = pts.get(0);
        Geom.Point last = pts.get(pts.size() - 1);
        float tol = 2f;
        return Math.abs(first.x - data.xs[0]) <= tol
                && Math.abs(first.y - data.ys[0]) <= tol
                && Math.abs(last.x - data.xs[data.xs.length - 1]) <= tol
                && Math.abs(last.y - data.ys[data.ys.length - 1]) <= tol;
    }

    private static void onPageObjects(XC_MethodHook.MethodHookParam p) {
        Object result = p.getResult();
        synchronized (lock) {
            if (modifying) return;
            // Empty/background pages must still initialize the control channel
            // so status/on/off/undo work before any ink exists.
            ensureEnvironmentLocked();
            if (!reg) regReceiverLocked();
            if (!reg && appCtx == null) scheduleInitRetryLocked();
            if (!(result instanceof List) || p.thisObject == null) return;
            List<?> list = (List<?>) result;
            String id = pageIdOf(p.thisObject);
            int runtimeHandle = pageRuntimeHandleOf(p.thisObject);
            ArrayList<PageTracker.ObjectKey> objectKeys = new ArrayList<PageTracker.ObjectKey>(list.size());
            for (Object o : list) objectKeys.add(SamsungBridge.objectKey(o));
            PageTracker.Observation observation = new PageTracker.Observation(
                    p.thisObject, id, runtimeHandle, objectKeys);
            PageTracker.Decision decision = pageTracker.onObservation(observation, autoEnabled);
            String wrapperTag = "@" + Integer.toHexString(System.identityHashCode(p.thisObject));
            if (!decision.accepted) {
                if (!decision.reason.contains("already-known")) {
                    log("snapshot ignored; wrapper=" + wrapperTag + " id=" + id
                            + " runtime=" + runtimeHandle + " count=" + list.size()
                            + " reason=" + decision.reason);
                }
                return;
            }
            Object previousPage = page;
            int previousBaseline = autoBaseline;
            int previousLastSeen = lastSeenSize;
            boolean suppressed = historyGuard.isSuppressedFor(pageTracker.currentGroupId());
            page = decision.activePage != null ? decision.activePage : p.thisObject;
            if (id != null || decision.pageChanged) lastPageId = id;
            lastList = list;
            autoBaseline = decision.baseline;
            lastSeenSize = decision.lastSeen;
            if (decision.clearUndo && !undoStack.isEmpty()) {
                undoStack.clear();
                log("page group changed: cleared in-memory undo; reason=" + decision.reason);
            }
            if (decision.pageChanged) {
                cancelPendingLocked();
                clearPendingAddedLocked();
                pageTypography.ensureGroup(decision.groupId);
                log("page changed; wrapper=" + wrapperTag + " id=" + id
                        + " runtime=" + runtimeHandle + " baseline=" + decision.baseline
                        + (list.isEmpty() ? " (empty page)" : "")
                        + " reason=" + decision.reason);
            } else {
                if (list.size() < previousLastSeen || list.size() < previousBaseline) {
                    cancelPendingLocked();
                }
                boolean aliasChanged = previousPage != page;
                if (decision.reason.startsWith("same-visual-page")
                        && (aliasChanged || list.size() != previousLastSeen)) {
                    log("same visual page merged; wrapper=" + wrapperTag + " id=" + id
                            + " runtime=" + runtimeHandle + " count=" + list.size()
                            + " baseline=" + decision.baseline + " reason=" + decision.reason);
                }
                if (decision.scheduleAuto && suppressed) {
                    // The page grew only because Samsung restored ink with its own
                    // history; keep the restored content as baseline instead of
                    // converting it again.
                    cancelPendingLocked();
                    clearPendingAddedLocked();
                    pageTracker.forceBaseline(page, lastPageId,
                            pageRuntimeHandleOf(page), list.size(), "history-restored-baseline");
                    autoBaseline = list.size();
                    lastSeenSize = list.size();
                    log("auto: suppressed after history; adopted restored baseline="
                            + list.size() + " reason=" + decision.reason);
                } else if (decision.scheduleAuto) {
                    log("auto: strokes " + decision.baseline + "->" + list.size()
                            + ", wait " + AUTO_DEBOUNCE_MS + " ms reason=" + decision.reason);
                    scheduleAutoLocked(AUTO_DEBOUNCE_MS);
                }
            }
        }
    }

    private static void ensureEnvironmentLocked() {
        if (appCtx == null) {
            Throwable activityError = null;
            Throwable helperError = null;
            try {
                Context ctx = (Context) Class.forName("android.app.ActivityThread")
                        .getMethod("currentApplication").invoke(null);
                if (ctx != null) appCtx = ctx;
            } catch (Throwable t) {
                activityError = t;
            }
            if (appCtx == null) {
                try {
                    Object ctx = Class.forName("android.app.AndroidAppHelper")
                            .getMethod("currentApplication").invoke(null);
                    if (ctx instanceof Context) appCtx = (Context) ctx;
                } catch (Throwable t) {
                    helperError = t;
                }
            }
            if (appCtx != null) {
                envFailureLogged = false;
            } else if (!envFailureLogged && (activityError != null || helperError != null)) {
                envFailureLogged = true;
                log("application context unavailable after ActivityThread and AndroidAppHelper; "
                        + "will retry/fail closed");
            }
        }
        if (appCtx != null) loadSettingsLocked();
    }

    private static void scheduleInitRetryLocked() {
        if (reg || (appCtx != null && settingsLoaded)) {
            if (reg) initRetryCount = 0;
            return;
        }
        if (initRetryCount >= INIT_RETRY_LIMIT) {
            log("init retry limit reached; control receiver remains fail-closed");
            return;
        }
        try {
            if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
            initRetryCount++;
            mainHandler.postDelayed(new Runnable() {
                @Override public void run() {
                    synchronized (lock) {
                        if (reg) return;
                        ensureEnvironmentLocked();
                        if (!reg) regReceiverLocked();
                        if (!reg) scheduleInitRetryLocked();
                    }
                }
            }, INIT_RETRY_MS);
        } catch (Throwable t) {
            logT("scheduleInitRetry", t);
        }
    }

    private static void loadSettingsLocked() {
        if (settingsLoaded || appCtx == null) return;
        try {
            android.content.SharedPreferences prefs =
                    appCtx.getSharedPreferences("fangsong", Context.MODE_PRIVATE);
            autoEnabled = prefs.getBoolean("auto", false);
            inkStyle = InkStyle.byKey(prefs.getString("inkStyle", InkStyle.KEY_STANDARD));
            handStyle = HandStyle.byKey(prefs.getString("handStyle", HandStyle.KEY_REGULAR));
            mixedEnabled = prefs.getBoolean("mixed", false);
            formulaEnabled = prefs.getBoolean("formula", false);
            settingsLoaded = true;
            log("settings loaded: auto=" + autoEnabled + " inkStyle=" + inkStyle.key
                    + " handStyle=" + handStyle.key
                    + " mixed=" + mixedEnabled + " formula=" + formulaEnabled);
        } catch (Throwable t) {
            logT("settings load", t);
        }
    }

    private static void saveAutoLocked(boolean value) {
        if (appCtx == null) return;
        try {
            boolean ok = appCtx.getSharedPreferences("fangsong", Context.MODE_PRIVATE)
                    .edit().putBoolean("auto", value).commit();
            if (ok) log("setting saved: auto=" + value);
            else log("setting save failed: auto=" + value);
        } catch (Throwable t) {
            logT("setting save auto", t);
        }
    }

    private static void saveStringLocked(String key, String value) {
        if (appCtx == null) return;
        try {
            boolean ok = appCtx.getSharedPreferences("fangsong", Context.MODE_PRIVATE)
                    .edit().putString(key, value).commit();
            log("setting saved: " + key + "=" + value + " ok=" + ok);
        } catch (Throwable t) {
            logT("setting save " + key, t);
        }
    }

    private static void saveBoolLocked(String key, boolean value) {
        if (appCtx == null) return;
        try {
            boolean ok = appCtx.getSharedPreferences("fangsong", Context.MODE_PRIVATE)
                    .edit().putBoolean(key, value).commit();
            log("setting saved: " + key + "=" + value + " ok=" + ok);
        } catch (Throwable t) {
            logT("setting save " + key, t);
        }
    }

    private static void cancelPendingLocked() {
        if (pendingTask != null && mainHandler != null) mainHandler.removeCallbacks(pendingTask);
        pendingTask = null;
    }

    private static void scheduleAutoLocked(long delayMs) {
        if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
        cancelPendingLocked();
        pendingTask = new Runnable() {
            @Override public void run() {
                pendingTask = null;
                try {
                    processNewGroup();
                } catch (Throwable t) {
                    logT("auto run", t);
                }
            }
        };
        mainHandler.postDelayed(pendingTask, delayMs);
    }

    private static void processNewGroup() {
        synchronized (lock) {
            try {
                processNewGroupLocked();
            } catch (Throwable t) {
                logT("processNewGroup", t);
                // Re-baseline from the next real page snapshot instead of
                // guessing a partial size and reprocessing generated strokes.
                autoBaseline = -1;
                lastSeenSize = -1;
                pageTracker.updateBaseline(-1, -1);
                cancelPendingLocked();
            }
        }
    }

    private static void processNewGroupLocked() throws Exception {
        if (!autoEnabled || !bridgeReady || page == null || modifying) return;
        long currentGroup = pageTracker.currentGroupId();
        if (historyGuard.isSuppressedFor(currentGroup)) {
            refreshLastListForceLocked();
            int cur = livePageCountLocked();
            log("auto: skipped; history restore suppression active (baseline="
                    + autoBaseline + " list=" + cur + ")");
            clearPendingAddedLocked();
            autoBaseline = cur;
            lastSeenSize = cur;
            pageTracker.updateBaseline(autoBaseline, lastSeenSize);
            return;
        }
        refreshLastListForceLocked();
        ArrayList<Object> newObjects = new ArrayList<Object>();
        boolean usedPending = false;
        if (!pendingAdded.isEmpty() && pendingGroupId == currentGroup) {
            usedPending = true;
            prunePendingAgainstLastListLocked();
            if (pendingAdded.isEmpty()) {
                int cur = livePageCountLocked();
                autoBaseline = cur;
                lastSeenSize = cur;
                pageTracker.updateBaseline(cur, cur);
                log("auto: pending strokes already removed; baseline=" + cur);
                return;
            }
            for (Object o : pendingAdded) {
                if (!SamsungBridge.isStroke(o)) {
                    int cur = livePageCountLocked();
                    log("auto: new range contains non-stroke; keep page");
                    clearPendingAddedLocked();
                    autoBaseline = cur;
                    lastSeenSize = cur;
                    pageTracker.updateBaseline(cur, cur);
                    return;
                }
                newObjects.add(o);
            }
            clearPendingAddedLocked();
        } else {
            if (lastList == null) return;
            int n = lastList.size();
            if (autoBaseline < 0) {
                autoBaseline = n;
                lastSeenSize = n;
                pageTracker.updateBaseline(n, n);
                return;
            }
            if (n <= autoBaseline || n != lastSeenSize) return;
            int base = autoBaseline;
            for (int i = base; i < n; i++) {
                Object o = lastList.get(i);
                if (!SamsungBridge.isStroke(o)) {
                    log("auto: new range contains non-stroke; keep page");
                    autoBaseline = n;
                    lastSeenSize = n;
                    pageTracker.updateBaseline(n, n);
                    return;
                }
                newObjects.add(o);
            }
        }
        if (newObjects.isEmpty()) {
            int cur = livePageCountLocked();
            autoBaseline = cur;
            lastSeenSize = cur;
            pageTracker.updateBaseline(cur, cur);
            return;
        }
        modifying = true;
        int delta = 0;
        boolean rebaseline = false;
        int preCount = usedPending ? livePageCountLocked()
                : (lastList != null ? lastList.size() : livePageCountLocked());
        try {
            ensureGlyphsLocked();
            pageTypography.ensureGroup(currentGroup);
            pageTypography.pruneMissing(lastList, OBJECT_KEY_OF);
            List<List<Object>> lines = Geom.splitSpatialGroups(newObjects, new Geom.BoxOf<Object>() {
                @Override public Geom.Box boxOf(Object o) {
                    List<Geom.Point> pts = SamsungBridge.points(o);
                    if (Geom.shapeOf(pts) == null) return null;
                    try {
                        return Geom.bbox(pts);
                    } catch (IllegalArgumentException e) {
                        return null;
                    }
                }
            });
            for (List<Object> line : lines) {
                Converter.Outcome out = convertLineLocked(line);
                if (out.converted) delta += out.added - out.removed;
                if (out.rollbackIncomplete) rebaseline = true;
                log("auto: " + out.toString()
                        + (out.rollbackIncomplete ? " (ROLLBACK INCOMPLETE; rebaseline)" : ""));
            }
        } finally {
            if (rebaseline) {
                autoBaseline = -1;
                lastSeenSize = -1;
            } else {
                refreshLastListForceLocked();
                int postCount = usedPending ? livePageCountLocked()
                        : (lastList != null ? lastList.size() : preCount + delta);
                autoBaseline = postCount >= 0 ? postCount : (preCount + delta);
                lastSeenSize = autoBaseline;
            }
            modifying = false;
            pageTracker.updateBaseline(autoBaseline, lastSeenSize);
            log("auto: baseline=" + autoBaseline
                    + (usedPending ? " (exact-pending)" : " (snapshot-range)"));
        }
    }

    /**
     * Re-reads the public object list unconditionally (including after erasures
     * that shrink the page). Runs with modifying=true so the module's own read
     * cannot re-enter the snapshot hook.
     */
    private static void refreshLastListForceLocked() {
        if (page == null) return;
        boolean previous = modifying;
        modifying = true;
        try {
            Object v = page.getClass().getMethod("getObjectList").invoke(page);
            if (v instanceof List) {
                lastList = (List<?>) v;
            }
        } catch (Throwable t) {
            logT("refreshLastList", t);
        } finally {
            modifying = previous;
        }
    }

    /**
     * One logical pen stroke -> exactly one Notes stroke. Hand-authored
     * characters keep their real stroke order; other characters still use the
     * font skeleton but each skeleton fragment stays a single continuous path.
     */
    private static List<StrokeSpec> renderGlyphLocked(char ch, Geom.Box cell, int color,
            float penSize) {
        if (glyphs == null) throw new IllegalStateException("glyph repository not loaded");
        List<List<Geom.Point>> strokes = glyphs.getGlyph(ch);
        ArrayList<StrokeSpec> out = new ArrayList<StrokeSpec>();
        if (strokes == null || strokes.isEmpty()) return out;
        for (List<Geom.Point> logical : strokes) {
            if (logical == null || logical.size() < 2) continue;
            List<Geom.Point> placed = placeSkeletonStroke(logical, cell);
            StrokeSpec spec = HandStrokeBuilder.build(placed, cell, color, inkStyle, handStyle,
                    penSize);
            if (spec == null) return new ArrayList<StrokeSpec>();
            out.add(spec);
        }
        return out;
    }

    private static List<Geom.Point> placeSkeletonStroke(List<Geom.Point> glyph, Geom.Box cell) {
        float size = Math.max(Math.max(cell.width(), cell.height()), 12f);
        float scale = size / 1000f;
        float ox = cell.left + (cell.width() - size) / 2f;
        float oy = cell.top + (cell.height() - size) / 2f;
        ArrayList<Geom.Point> out = new ArrayList<Geom.Point>(glyph.size());
        for (Geom.Point p : glyph) {
            out.add(new Geom.Point(ox + p.x * scale, oy + (1000f - p.y) * scale));
        }
        return out;
    }

    private static void ensureGlyphsLocked() throws Exception {
        if (glyphs != null) return;
        if (appCtx == null) throw new IllegalStateException("no application context");
        long t0 = System.currentTimeMillis();
        glyphs = new GlyphRepository(appCtx, MODULE_PACKAGE);
        log("glyphs loaded " + glyphs.size() + " in " + (System.currentTimeMillis() - t0) + "ms");
    }

    private static Converter.Outcome convertLineLocked(final List<Object> line) {
        final ArrayList<SamsungBridge.StrokeData> snapshot = new ArrayList<SamsungBridge.StrokeData>();
        final float[] lastLayout = new float[]{-1f, -1f, -1f};
        final String[] lastPenName = new String[]{null};
        Converter.StrokeAdapter<Object> adapter = new Converter.StrokeAdapter<Object>() {
            @Override public List<Geom.Point> points(Object stroke) {
                return SamsungBridge.points(stroke);
            }
            @Override public int color(Object stroke) {
                try {
                    return SamsungBridge.color(stroke);
                } catch (Throwable t) {
                    throw new IllegalStateException("color read failed", t);
                }
            }
            @Override public float penSize(Object stroke) {
                float ps = SamsungBridge.penSize(stroke);
                if (ps > 0f) lastLayout[2] = ps;
                return ps;
            }
            @Override public String penName(Object stroke) {
                String pn = SamsungBridge.penName(stroke);
                if (pn != null) lastPenName[0] = pn;
                return pn;
            }
        };
        Converter.GlyphFactory<Object> factory = new Converter.GlyphFactory<Object>() {
            @Override public boolean hasGlyph(char ch) {
                return glyphs != null && glyphs.hasGlyph(ch);
            }
            @Override public List<StrokeSpec> render(char ch, Geom.Box cell, int color) throws Exception {
                return render(ch, cell, color, -1f);
            }
            @Override public List<StrokeSpec> render(char ch, Geom.Box cell, int color, float penSize)
                    throws Exception {
                if (glyphs == null) throw new IllegalStateException("glyph repository not loaded");
                lastLayout[0] = cell != null ? Math.max(cell.width(), cell.height()) : -1f;
                lastLayout[1] = penSize;
                return renderGlyphLocked(ch, cell, color, penSize);
            }
            @Override public Object create(StrokeSpec spec) throws Exception {
                return SamsungBridge.createStroke(spec);
            }
        };
        Converter.Recognizer<Object> recognizerAdapter = new Converter.Recognizer<Object>() {
            @Override public Converter.Recognition recognize(List<Object> strokes) throws Exception {
                return recognizeStrokes(strokes);
            }
        };
        Replacement.Observer<Object> observer = new Replacement.Observer<Object>() {
            @Override public void beforeRemove(List<Object> originals, List<Object> additions) throws Exception {
                snapshot.clear();
                for (Object o : originals) snapshot.add(SamsungBridge.StrokeData.from(o));
            }
            @Override public void onCommitted(List<Object> originals, List<Object> additions) {
                pushUndo(snapshot, additions);
            }
            @Override public void onRolledBack(List<Object> originals, List<Object> additions, boolean complete) {
                snapshot.clear();
            }
        };
        Converter.FormulaFactory<Object> formulaFactory = new Converter.FormulaFactory<Object>() {
            @Override public String recognizeLatex(List<Object> strokes) throws Exception {
                return recognizeLatexLocked(strokes);
            }
            @Override public List<Object> buildObjects(String latex, Geom.Box box, int color) throws Exception {
                return buildFormulaObjectsLocked(latex, box, color);
            }
        };
        Converter.Diagnostics diagnostics = new Converter.Diagnostics() {
            @Override public void onFormulaFailure(String stage, Throwable cause) {
                logFormulaFailure(stage, cause);
            }
        };
        Converter<Object> converter = new Converter<Object>(
                recognizerAdapter, factory, PAGE_OPS, adapter, observer,
                formulaFactory, diagnostics, mixedEnabled, formulaEnabled,
                pageTypography, OBJECT_KEY_OF);
        Converter.Outcome outcome = converter.convertLine(line);
        if (outcome.converted && lastLayout[0] > 0f) {
            String pn = lastPenName[0];
            if (pn != null) {
                int dot = pn.lastIndexOf('.');
                if (dot >= 0 && dot + 1 < pn.length()) pn = pn.substring(dot + 1);
            }
            log("auto: layout em=" + Math.round(lastLayout[0])
                    + " pen=" + (pn == null ? "?" : pn)
                    + " userSize=" + lastLayout[2] + " outSize=" + lastLayout[1]
                    + " linesTracked=" + pageTypography.lineCount());
        }
        return outcome;
    }

    private static void pushUndo(ArrayList<SamsungBridge.StrokeData> snapshot, List<Object> additions) {
        if (snapshot == null || snapshot.isEmpty() || additions == null || additions.isEmpty()) return;
        undoStack.add(new UndoEntry(new ArrayList<SamsungBridge.StrokeData>(snapshot),
                additions, lastPageId, page, pageTracker.currentGroupId()));
        while (undoStack.size() > UNDO_LIMIT) undoStack.remove(0);
        log("undo: saved originals=" + snapshot.size() + " added=" + additions.size()
                + " depth=" + undoStack.size());
    }

    /**
     * Optional formula path: Samsung's own HME models already released into the
     * Notes files dir. Everything is read-only and failure simply keeps ink.
     */
    /**
     * Bounded root-cause log for the optional formula path. Only the stage, the
     * exception class/message and the unwrapped root are logged; no ink text,
     * coordinates or other handwriting content is added.
     */
    private static void logFormulaFailure(String stage, Throwable t) {
        Throwable root = t;
        int depth = 0;
        while (root != null && root.getCause() != null && root.getCause() != root && depth < 8) {
            root = root.getCause();
            depth++;
        }
        String message = t == null ? "null" : String.valueOf(t.getMessage());
        String rootText = root == null || root == t ? ""
                : "; root=" + root.getClass().getName() + ": " + root.getMessage();
        log("formula: failed stage=" + stage + " cause="
                + (t == null ? "null" : t.getClass().getName()) + ": " + message + rootText);
    }

    /** Cheap sanity check so a silently empty render is not written back. */
    private static int countOpaquePixels(Bitmap bitmap) {
        if (bitmap == null || bitmap.getWidth() <= 0 || bitmap.getHeight() <= 0) return 0;
        int step = Math.max(1, Math.min(bitmap.getWidth(), bitmap.getHeight()) / 64);
        int drawn = 0;
        for (int y = 0; y < bitmap.getHeight(); y += step) {
            for (int x = 0; x < bitmap.getWidth(); x += step) {
                if ((bitmap.getPixel(x, y) >>> 24) != 0) drawn++;
            }
        }
        return drawn;
    }

    private static String recognizeLatexLocked(List<Object> strokes) throws Exception {
        java.io.File model = new java.io.File(appCtx.getFilesDir(), "hme");
        if (!new java.io.File(model, "hme_language.dat").isFile()
                || !new java.io.File(model, "PcmgLstm.dat").isFile()) {
            log("formula: HME model missing at " + model);
            return "";
        }
        ArrayList<ArrayList<PointF>> paths = new ArrayList<ArrayList<PointF>>();
        for (Object o : strokes) {
            if (!SamsungBridge.isStroke(o)) continue;
            PointF[] pts = (PointF[]) SamsungBridge.strokeClass().getMethod("getPoints").invoke(o);
            if (pts == null || pts.length == 0) continue;
            ArrayList<PointF> one = new ArrayList<PointF>(pts.length);
            for (PointF p : pts) one.add(new PointF(p.x, p.y));
            paths.add(one);
        }
        if (paths.isEmpty()) return "";
        Class<?> hc = Class.forName(
                "com.samsung.android.sdk.pen.recogengine.hme.SpenHmeRecognizerLatex", false, hostCl);
        Object h = null;
        try {
            h = hc.getConstructor(String.class).newInstance(model.getAbsolutePath());
            Object latex = hc.getMethod("recognize", ArrayList.class).invoke(h, paths);
            return latex instanceof String ? ((String) latex).trim() : "";
        } finally {
            if (h != null) try { hc.getMethod("close").invoke(h); } catch (Throwable ignored) {}
        }
    }

    private static List<Object> buildFormulaObjectsLocked(String latex, Geom.Box box, int color)
            throws Exception {
        Bitmap bitmap = renderFormulaBitmapLocked(latex, color, box);
        Geom.Box target = com.ruisui.fangsong.core.FormulaPlacement.fit(
                bitmap.getWidth(), bitmap.getHeight(), box,
                com.ruisui.fangsong.core.FormulaPlacement.maxWidthFor(box),
                com.ruisui.fangsong.core.FormulaPlacement.MAX_HEIGHT);
        if (target == null) {
            try { bitmap.recycle(); } catch (Throwable ignored) {}
            throw new IllegalStateException("unsafe formula placement");
        }
        log("formula: place ink=" + Math.round(box.width()) + "x" + Math.round(box.height())
                + " target=" + Math.round(target.width()) + "x" + Math.round(target.height())
                + " bitmap=" + bitmap.getWidth() + "x" + bitmap.getHeight());
        Object image;
        try {
            image = SamsungBridge.createFormulaImage(bitmap, box, color, latex,
                    com.ruisui.fangsong.core.FormulaPlacement.maxWidthFor(box));
        } catch (Throwable t) {
            try { bitmap.recycle(); } catch (Throwable ignored) {}
            throw t;
        }
        ArrayList<Object> out = new ArrayList<Object>();
        out.add(image);
        return out;
    }

    private static Bitmap renderFormulaBitmapLocked(String latex, int color, Geom.Box box)
            throws Exception {
        String fonts = new java.io.File(appCtx.getFilesDir(), "hme/fonts").getAbsolutePath();
        Class<?> settingsClass = Class.forName(
                "com.samsung.android.sdk.pen.recogengine.hme.SpenHmeRendererSettings", false, hostCl);
        Object settings = settingsClass.getConstructor().newInstance();
        settingsClass.getMethod("setTextColor", int.class).invoke(settings, color);
        settingsClass.getMethod("setBgColor", int.class).invoke(settings, 0);
        Class<?> rendererClass = Class.forName(
                "com.samsung.android.sdk.pen.recogengine.hme.SpenHmeRenderer", false, hostCl);
        Object renderer = null;
        try {
            // Height-driven font size: the renderer lays out LaTeX at a fixed
            // font size, so using the ink width made long formulas explode
            // (8078x2023 for a 12430px-wide box). See FormulaSizing.
            float fontSize = FormulaSizing.fontSize(box.width(), box.height());
            renderer = rendererClass.getConstructor(String.class, float.class, float.class,
                    settingsClass).newInstance(fonts, fontSize, 160f, settings);
            log("formula: renderer ready font=" + fontSize + " path=" + fonts);
            Object size = rendererClass.getMethod("layout", String.class).invoke(renderer, latex);
            if (!(size instanceof Size)) throw new IllegalStateException("invalid layout");
            Size s = (Size) size;
            log("formula: layout " + s.getWidth() + "x" + s.getHeight());
            if (!FormulaGate.isUsableLayout(s.getWidth(), s.getHeight())) {
                throw new IllegalStateException("unsafe formula layout " + s);
            }
            int pad = 8;
            Bitmap bitmap = Bitmap.createBitmap(s.getWidth() + pad * 2,
                    s.getHeight() + pad * 2, Bitmap.Config.ARGB_8888);
            Object ok = rendererClass.getMethod("render", Bitmap.class, PointF.class, float.class)
                    .invoke(renderer, bitmap, new PointF(pad, pad), 1f);
            if (ok instanceof Boolean && !(Boolean) ok) {
                throw new IllegalStateException("HME render returned false");
            }
            int drawn = countOpaquePixels(bitmap);
            if (drawn <= 0) {
                throw new IllegalStateException("HME render produced an empty bitmap "
                        + bitmap.getWidth() + "x" + bitmap.getHeight());
            }
            log("formula: rendered " + bitmap.getWidth() + "x" + bitmap.getHeight()
                    + " opaque=" + drawn + " font=" + fontSize);
            return bitmap;
        } finally {
            if (renderer != null) {
                try { rendererClass.getMethod("close").invoke(renderer); } catch (Throwable ignored) {}
            }
        }
    }

    private static Object getRecognizerLocked() throws Exception {
        if (recognizer != null) return recognizer;
        if (appCtx == null) throw new IllegalStateException("no application context");
        Class<?> rc = Class.forName("com.samsung.android.sdk.pen.recogengine.SpenHwrTextRecognizer", false, hostCl);
        Constructor<?> ctor = rc.getDeclaredConstructor(Context.class, boolean.class);
        ctor.setAccessible(true);
        Object rec = ctor.newInstance(appCtx, false);
        Method setLang = rc.getMethod("setLanguage", String.class);
        try {
            setLang.invoke(rec, "zh_CN");
            log("recog language zh_CN");
        } catch (Throwable t) {
            try {
                setLang.invoke(rec, "en_US");
                log("recog language en_US");
            } catch (Throwable t2) {
                logT("recog setLanguage", t2);
            }
        }
        recClear = rc.getMethod("clearStrokes");
        recRecognize = rc.getMethod("recognize");
        recAdd = rc.getMethod("addStroke", SamsungBridge.strokeClass());
        recognizer = rec;
        return rec;
    }

    private static Converter.Recognition recognizeStrokes(List<Object> strokes) throws Exception {
        Converter.Recognition out = new Converter.Recognition();
        Object rec = getRecognizerLocked();
        recClear.invoke(rec);
        int added = 0;
        for (Object o : strokes) {
            if (!SamsungBridge.isStroke(o)) continue;
            recAdd.invoke(rec, o);
            added++;
        }
        if (added == 0) return out;
        Object res = recRecognize.invoke(rec);
        if (res == null) {
            log("recog: null result");
            return out;
        }
        String[] cands = (String[]) res.getClass().getMethod("getCandidates").invoke(res);
        if (cands == null) cands = new String[0];
        out.candidates = cands;
        if (cands.length > 0 && cands[0] != null) out.text = cands[0];
        if (out.text.length() > 0) {
            int len = out.text.length();
            out.start = new int[len];
            out.end = new int[len];
            Method gs = res.getClass().getMethod("getStartStrokeIndex", int.class);
            Method ge = res.getClass().getMethod("getEndStrokeIndex", int.class);
            StringBuilder map = new StringBuilder();
            for (int i = 0; i < len; i++) {
                int s = -1, e = -1;
                try { s = (Integer) gs.invoke(res, i); } catch (Throwable ignored) {}
                try { e = (Integer) ge.invoke(res, i); } catch (Throwable ignored) {}
                out.start[i] = s;
                out.end[i] = e;
                map.append(i).append(":").append(out.text.charAt(i)).append("=").append(s).append("-").append(e).append(" ");
            }
            log("recog: added=" + added + " text=\"" + out.text + "\" map=" + map);
        } else {
            log("recog: added=" + added + " text=\"\"");
        }
        return out;
    }

    private static String doUndoLocked() {
        if (page == null || undoStack.isEmpty()) {
            log("undo: nothing");
            return ControlProtocol.UNDO_NONE;
        }
        UndoEntry entry = undoStack.get(undoStack.size() - 1);
        long currentGroup = pageTracker.currentGroupId();
        if (entry.groupId == 0 || entry.groupId != currentGroup) {
            log("undo: page group changed; clearing stale history");
            undoStack.clear();
            return ControlProtocol.UNDO_NONE;
        }
        try {
            ArrayList<Object> restored = new ArrayList<Object>();
            for (SamsungBridge.StrokeData data : entry.originals) restored.add(data.build());
            if (restored.isEmpty() || entry.added.isEmpty()) {
                log("undo: invalid history entry");
                return ControlProtocol.UNDO_FAILED;
            }
            if (modifying) {
                log("undo: busy");
                return ControlProtocol.UNDO_FAILED;
            }
            modifying = true;
            try {
                Replacement.Result<Object> r = Replacement.replace(entry.added, restored, PAGE_OPS, null);
                if (r.ok) {
                    undoStack.remove(undoStack.size() - 1);
                    clearPendingAddedLocked();
                    refreshLastListForceLocked();
                    pageTypography.onObjectsRemoved(entry.added, OBJECT_KEY_OF);
                    // Restored originals are existing ink: adopt them as the new
                    // baseline and suppress auto conversion until a real user
                    // addition arrives, so our own undo is not re-converted.
                    int restoredSize = livePageCountLocked();
                    if (restoredSize < restored.size()) restoredSize = restored.size();
                    autoBaseline = restoredSize;
                    lastSeenSize = restoredSize;
                    pageTracker.forceBaseline(page, lastPageId, pageRuntimeHandleOf(page),
                            restoredSize, "module-undo-baseline");
                    historyGuard.onHistoryEvent(PageTracker.HISTORY_UNDO,
                            pageTracker.currentGroupId());
                    cancelPendingLocked();
                    log("undo: removedAdded=" + r.removed.size() + " restored=" + r.added.size()
                            + " depth=" + undoStack.size());
                    return ControlProtocol.UNDO_OK;
                }
                log("undo failed: " + r.error + " rollbackComplete=" + r.rollbackComplete);
                if (!r.rollbackComplete) {
                    autoBaseline = -1;
                    lastSeenSize = -1;
                    pageTracker.updateBaseline(-1, -1);
                }
                return ControlProtocol.UNDO_FAILED;
            } finally {
                modifying = false;
            }
        } catch (Throwable t) {
            logT("doUndo", t);
            return ControlProtocol.UNDO_FAILED;
        }
    }

    private static void regReceiverLocked() {
        if (reg || appCtx == null) return;
        try {
            if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
            IntentFilter filter = new IntentFilter(ControlProtocol.ACTION);
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override public void onReceive(Context context, Intent intent) {
                    handleBroadcast(this, intent);
                }
            };
            if (Build.VERSION.SDK_INT >= 33) {
                // API 33 overload:
                // registerReceiver(BroadcastReceiver, IntentFilter,
                //                  String broadcastPermission, Handler, int flags)
                // RECEIVER_EXPORTED (not a public compile-time symbol in the
                // old android-23 compile SDK) is required for the separate
                // module-app ControlActivity process to reach this receiver.
                // broadcastPermission limits senders to holders of the
                // signature-level module permission; third-party apps cannot
                // toggle/undo or query state. Fail closed if either API is absent.
                Field flagField = Context.class.getField("RECEIVER_EXPORTED");
                int exportedFlag = flagField.getInt(null);
                Method register5 = Context.class.getMethod("registerReceiver",
                        BroadcastReceiver.class, IntentFilter.class, String.class,
                        Handler.class, int.class);
                register5.invoke(appCtx, receiver, filter, ControlProtocol.PERMISSION,
                        mainHandler, exportedFlag);
                log("receiver registered: exportedFlag=" + exportedFlag
                        + " broadcasterPermission=" + ControlProtocol.PERMISSION);
            } else {
                // Pre-33 has no exported/not-exported flags; the same
                // broadcastPermission check still restricts senders.
                Method register4 = Context.class.getMethod("registerReceiver",
                        BroadcastReceiver.class, IntentFilter.class, String.class, Handler.class);
                register4.invoke(appCtx, receiver, filter, ControlProtocol.PERMISSION, mainHandler);
                log("receiver registered (pre-33) broadcasterPermission=" + ControlProtocol.PERMISSION);
            }
            reg = true;
            initRetryCount = 0;
        } catch (Throwable t) {
            logT("regReceiver fail-closed", t);
        }
    }

    private static void handleBroadcast(BroadcastReceiver self, Intent intent) {
        String op = intent == null ? null : intent.getStringExtra(ControlProtocol.EXTRA_OP);
        log("bc op=" + op);
        synchronized (lock) {
            try {
                if (!ControlProtocol.isAllowedOp(op)) {
                    log("bc op ignored");
                    return;
                }
                if (ControlProtocol.OP_STATUS.equals(op)) {
                    String state = "auto=" + autoEnabled + ",inkStyle=" + inkStyle.key
                            + ",handStyle=" + handStyle.key
                            + ",mixed=" + mixedEnabled + ",formula=" + formulaEnabled;
                    Bundle values = new Bundle();
                    values.putBoolean(ControlProtocol.EXTRA_AUTO, autoEnabled);
                    values.putString(ControlProtocol.EXTRA_INK_STYLE, inkStyle.key);
                    values.putString(ControlProtocol.EXTRA_HAND_STYLE, handStyle.key);
                    values.putBoolean(ControlProtocol.EXTRA_MIXED, mixedEnabled);
                    values.putBoolean(ControlProtocol.EXTRA_FORMULA, formulaEnabled);
                    self.setResultCode(ControlProtocol.RESULT_HANDLED);
                    self.setResultData(state);
                    self.setResultExtras(values);
                    log("status: " + state + " baseline=" + autoBaseline
                            + " lastSeen=" + lastSeenSize
                            + " list=" + (lastList == null ? -1 : lastList.size())
                            + " page=" + (page != null) + " undo=" + undoStack.size());
                } else if (ControlProtocol.OP_ON.equals(op) || ControlProtocol.OP_OFF.equals(op)) {
                    boolean enable = ControlProtocol.OP_ON.equals(op);
                    autoEnabled = enable;
                    saveAutoLocked(enable);
                    clearPendingAddedLocked();
                    if (enable) {
                        refreshLastListForceLocked();
                        int n = livePageCountLocked();
                        autoBaseline = n;
                        lastSeenSize = n;
                        pageTracker.updateBaseline(n, n);
                        log("auto ON baseline=" + n);
                    } else {
                        log("auto OFF");
                    }
                    cancelPendingLocked();
                    Bundle values = new Bundle();
                    values.putBoolean(ControlProtocol.EXTRA_AUTO, autoEnabled);
                    self.setResultCode(ControlProtocol.RESULT_HANDLED);
                    self.setResultData("auto=" + autoEnabled);
                    self.setResultExtras(values);
                    log("op " + op + " confirmed auto=" + autoEnabled);
                } else if (ControlProtocol.OP_INK_STYLE.equals(op)) {
                    String key = intent.getStringExtra(ControlProtocol.EXTRA_VALUE);
                    if (!InkStyle.isKnownKey(key)) {
                        log("inkstyle rejected: " + key);
                        Bundle values = new Bundle();
                        values.putString(ControlProtocol.EXTRA_INK_STYLE, inkStyle.key);
                        values.putString(ControlProtocol.EXTRA_HAND_STYLE, handStyle.key);
                        self.setResultCode(ControlProtocol.RESULT_HANDLED);
                        self.setResultData("inkStyle=" + inkStyle.key + " rejected");
                        self.setResultExtras(values);
                        return;
                    }
                    inkStyle = InkStyle.byKey(key);
                    saveStringLocked("inkStyle", inkStyle.key);
                    Bundle values = new Bundle();
                    values.putString(ControlProtocol.EXTRA_INK_STYLE, inkStyle.key);
                    values.putString(ControlProtocol.EXTRA_HAND_STYLE, handStyle.key);
                    self.setResultCode(ControlProtocol.RESULT_HANDLED);
                    self.setResultData("inkStyle=" + inkStyle.key);
                    self.setResultExtras(values);
                    log("inkstyle=" + inkStyle.key);
                } else if (ControlProtocol.OP_HAND_STYLE.equals(op)) {
                    String key = intent.getStringExtra(ControlProtocol.EXTRA_VALUE);
                    if (!HandStyle.isKnownKey(key)) {
                        Bundle values = new Bundle();
                        values.putString(ControlProtocol.EXTRA_HAND_STYLE, handStyle.key);
                        self.setResultCode(ControlProtocol.RESULT_HANDLED);
                        self.setResultData("handStyle=" + handStyle.key + " rejected");
                        self.setResultExtras(values);
                        log("handstyle rejected: " + key);
                        return;
                    }
                    handStyle = HandStyle.byKey(key);
                    saveStringLocked("handStyle", handStyle.key);
                    Bundle values = new Bundle();
                    values.putString(ControlProtocol.EXTRA_HAND_STYLE, handStyle.key);
                    self.setResultCode(ControlProtocol.RESULT_HANDLED);
                    self.setResultData("handStyle=" + handStyle.key);
                    self.setResultExtras(values);
                    log("handstyle=" + handStyle.key);
                } else if (ControlProtocol.OP_MIXED.equals(op)
                        || ControlProtocol.OP_FORMULA.equals(op)) {
                    boolean formulaOp = ControlProtocol.OP_FORMULA.equals(op);
                    boolean enable = intent.getBooleanExtra(ControlProtocol.EXTRA_VALUE, false);
                    if (formulaOp) formulaEnabled = enable; else mixedEnabled = enable;
                    saveBoolLocked(formulaOp ? "formula" : "mixed", enable);
                    Bundle values = new Bundle();
                    values.putBoolean(ControlProtocol.EXTRA_MIXED, mixedEnabled);
                    values.putBoolean(ControlProtocol.EXTRA_FORMULA, formulaEnabled);
                    self.setResultCode(ControlProtocol.RESULT_HANDLED);
                    self.setResultData("mixed=" + mixedEnabled + ",formula=" + formulaEnabled);
                    self.setResultExtras(values);
                    log("op " + op + " -> mixed=" + mixedEnabled + " formula=" + formulaEnabled);
                } else if (ControlProtocol.OP_UNDO.equals(op)) {
                    String undo = doUndoLocked();
                    Bundle values = new Bundle();
                    values.putString(ControlProtocol.EXTRA_UNDO_RESULT, undo);
                    self.setResultCode(ControlProtocol.RESULT_HANDLED);
                    self.setResultData("undo=" + undo);
                    self.setResultExtras(values);
                    log("undo result=" + undo + " depth=" + undoStack.size());
                }
            } catch (Throwable t) {
                logT("bc op=" + op, t);
            }
        }
    }
}
