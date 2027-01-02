package com.ruisui.fangsong;

import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks2;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.util.Size;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.FrameLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.ruisui.fangsong.core.ControlProtocol;
import com.ruisui.fangsong.core.ConversionSettings;
import com.ruisui.fangsong.core.PanelLayout;
import com.ruisui.fangsong.core.ToolbarEntryModel;
import com.ruisui.fangsong.core.ToolbarIdRegistry;
import com.ruisui.fangsong.core.ToolbarLayoutSpec;
import com.ruisui.fangsong.core.ToolbarThemeSpec;
import com.ruisui.fangsong.core.Converter;
import com.ruisui.fangsong.core.Geom;
import com.ruisui.fangsong.core.ClosedNoteLogPolicy;
import com.ruisui.fangsong.core.FaultLogPolicy;
import com.ruisui.fangsong.core.BrushProfile;
import com.ruisui.fangsong.core.FormulaTracer;
import com.ruisui.fangsong.core.SelectionAsyncCoordinator;
import com.ruisui.fangsong.core.SelectionBatch;
import com.ruisui.fangsong.core.SelectionBinding;
import com.ruisui.fangsong.core.SelectionMath;
import com.ruisui.fangsong.core.SelectionMode;
import com.ruisui.fangsong.core.SelectionPages;
import com.ruisui.fangsong.core.SelectionPolicy;
import com.ruisui.fangsong.core.SelectionRecognitionContext;
import com.ruisui.fangsong.core.FormulaGate;
import com.ruisui.fangsong.core.FormulaSizing;
import com.ruisui.fangsong.core.GlyphPrewarmCoordinator;
import com.ruisui.fangsong.core.GlyphRenderer;
import com.ruisui.fangsong.core.HandStrokeBuilder;
import com.ruisui.fangsong.core.HandStyle;
import com.ruisui.fangsong.core.HandwrittenFormulaRenderer;
import com.ruisui.fangsong.core.HandWrittenGlyphs;
import com.ruisui.fangsong.core.HistoryGuard;
import com.ruisui.fangsong.core.HostLifecyclePolicy;
import com.ruisui.fangsong.core.InkStyle;
import com.ruisui.fangsong.core.LineImage;
import com.ruisui.fangsong.core.NoteListenerProxyHandler;
import com.ruisui.fangsong.core.OcrPrefetchPlanner;
import com.ruisui.fangsong.core.OcrPrefetchPolicy;
import com.ruisui.fangsong.core.OcrProtocol;
import com.ruisui.fangsong.core.OcrTextRefiner;
import com.ruisui.fangsong.core.PageSemanticContext;
import com.ruisui.fangsong.core.PageTracker;
import com.ruisui.fangsong.core.PageTypography;
import com.ruisui.fangsong.core.PendingBatch;
import com.ruisui.fangsong.core.Replacement;
import com.ruisui.fangsong.core.StrokeSpec;
import com.ruisui.fangsong.core.ToolbarChain;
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
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Safe minimal rebuild. Scope is strictly limited to the Samsung Notes
 * process and one public SpenWPage.getObjectList() hook. No native hooks,
 * no system files, no hidden Samsung page methods, and no test injection.
 */
public class FangSongModule implements IXposedHookLoadPackage {
    static final String TAG = "FangSong: ";
    static final int VERSION = 132;
    static final String HOST_PACKAGE = "com.samsung.android.app.notes";
    static final String MODULE_PACKAGE = "com.ruisui.fangsong";
    static final long AUTO_DEBOUNCE_MS = 2500L;
    static final long OCR_PREFETCH_DEBOUNCE_MS = OcrPrefetchPolicy.DEFAULT_DEBOUNCE_MS;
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
    static Class<?> pageClass;
    static Method pageGetIdMethod;
    static Method pageGetRuntimeHandleMethod;
    static Method pageAppendObjectMethod;
    static Method pageRemoveObjectMethod;
    static Method pageGetObjectCountMethod;
    static Method pageIsValidMethod;
    static Method pageGetObjectListMethod;
    static boolean autoEnabled = false;
    static InkStyle inkStyle = InkStyle.STANDARD;
    static HandStyle handStyle = HandStyle.REGULAR;
    static String activeSourcePenName;
    static boolean mixedEnabled = false;
    static boolean formulaEnabled = false;
    static boolean settingsLoaded = false;
    private static SharedPreferences.Editor pendingPrefsEditor = null;
    static boolean modifying = false;
    static boolean reg = false;
    static boolean envFailureLogged = false;
    static Handler mainHandler;
    static Runnable pendingTask;
    static Runnable pendingOcrPrefetchTask;
    static final OcrPrefetchPolicy ocrPrefetchPolicy = new OcrPrefetchPolicy();
    static long ocrPrefetchGeneration = 0L;
    private static final Object ocrPrefetchExecLock = new Object();
    private static ThreadPoolExecutor ocrPrefetchExecutor;
    private static final AtomicReference<OcrPrefetchRequest> latestOcrPrefetchSlot =
            new AtomicReference<OcrPrefetchRequest>();
    static int initRetryCount = 0;
    static final HostLifecyclePolicy hostLifecycle = new HostLifecyclePolicy(INIT_RETRY_LIMIT);
    private static final String APPEND_BEFORE_COUNT_EXTRA = "fangsong.append_before_count";
    static final ArrayList<WeakReference<Object>> registeredNotes =
            new ArrayList<WeakReference<Object>>();
    static final ArrayList<WeakReference<Object>> closedNotes =
            new ArrayList<WeakReference<Object>>();
    static final int CLOSED_NOTE_LIMIT = 64;
    static final HistoryGuard historyGuard = new HistoryGuard();
    static final ClosedNoteLogPolicy closedNoteLog =
            new ClosedNoteLogPolicy(ClosedNoteLogPolicy.DEFAULT_REPORT_EVERY, CLOSED_NOTE_LIMIT);
    static GlyphRepository glyphs;
    static final GlyphPrewarmCoordinator<GlyphRepository> glyphPrewarm =
            new GlyphPrewarmCoordinator<GlyphRepository>();

    static OcrRemoteClient ocrClient;
    static Converter.TextRefiner<Object> ocrRefiner;
    static boolean ocrMemoryCallbackRegistered = false;
    static String selectionMode = SelectionMode.OFF;
    /** Auto preference captured when the selection switch pauses auto conversion. */
    static boolean autoEnabledBeforeArea = false;
    /** True once the restore value came from a real user state, not a default. */
    static boolean autoRestoreCaptured = false;
    /** True when the current selection was judged one 2D math group. */
    static boolean selectionGroupIsMath = false;
    /** True when the selection shows any math context (bound/stacked ink). */
    static boolean selectionGroupHasMath = false;
    /** True when the selection was decided to be an ordinary text line. */
    static boolean selectionGroupIsText = false;
    /** Selection bounding box: generated formula ink must stay inside it. */
    static Geom.Box selectionFormulaBound = null;
    /** Per-selection cached recognition context; always cleared in finally. */
    static SelectionRecognitionContext<Object> selectionGroupRecognitionContext = null;
    /** Pre-refined per-row contexts from async selection refinement; always cleared in finally. */
    static ArrayList<SelectionRecognitionContext<Object>> selectionPreRefinedRows = null;
    static final SelectionAsyncCoordinator selectionAsyncCoordinator =
            new SelectionAsyncCoordinator();
    private static final Object selectionRefineExecLock = new Object();
    private static ThreadPoolExecutor selectionRefineExecutor;
    private static final AtomicReference<SelectionAsyncTask> latestSelectionAsyncSlot =
            new AtomicReference<SelectionAsyncTask>();
    static float lastFormulaPenSize = FormulaTracer.DEFAULT_PEN_SIZE;
    static final ArrayList<WeakReference<View>> toolbarButtons =
            new ArrayList<WeakReference<View>>();
    static final int OWNED_TOOLBAR_ID_LIMIT = ToolbarIdRegistry.DEFAULT_LIMIT;
    static final ToolbarIdRegistry ownedToolbarViewIds =
            new ToolbarIdRegistry(OWNED_TOOLBAR_ID_LIMIT);
    static final String TOOLBAR_ICON_ASSET_LIGHT = "icons/toolbar_d_light.png";
    static final String TOOLBAR_ICON_ASSET_DARK = "icons/toolbar_d_dark.png";
    static volatile Bitmap toolbarIconLightBitmap;
    static volatile Bitmap toolbarIconDarkBitmap;
    static final ToolbarThemeSpec.IconLoadGate toolbarIconLoadGate =
            new ToolbarThemeSpec.IconLoadGate();
    static final FaultLogPolicy toolbarIconDecodeLog = new FaultLogPolicy();
    static final FaultLogPolicy toolbarPresenterLog = new FaultLogPolicy();
    static final FaultLogPolicy selectionTypeProbeLog = new FaultLogPolicy();
    static final FaultLogPolicy toolbarLayoutLog = new FaultLogPolicy();
    static final FaultLogPolicy toolbarRefreshLog = new FaultLogPolicy();
    static final String TOOLBAR_ENTRY_TAG = "fangsong_selection_entry";
    static final String TOOLBAR_MAIN_TAG = "fangsong_entry_main";
    static final String TOOLBAR_DETAIL_TAG = "fangsong_entry_detail";
    static final String TOOLBAR_ICON_TAG = "fangsong_entry_icon";
    static final String PANEL_TITLE_TAG = "fangsong_panel_title";
    static final String PANEL_CONTENT_TAG = "fangsong_panel_content";
    static final String PREF_RECT_TAG = "fangsong_pref_rect";
    static final String PREF_LASSO_TAG = "fangsong_pref_lasso";

    /** Compact line icon used in the main toolbar region. */
    static final class ConversionIcon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int color = 0xFFFFFFFF;

        void setColor(int value) {
            color = value;
            invalidateSelf();
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            float width = bounds.width();
            float height = bounds.height();
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.8f, width * 0.085f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            float x = bounds.left;
            float y = bounds.top;
            Path nib = new Path();
            nib.moveTo(x + width * 0.17f, y + height * 0.75f);
            nib.lineTo(x + width * 0.38f, y + height * 0.54f);
            nib.lineTo(x + width * 0.54f, y + height * 0.71f);
            nib.lineTo(x + width * 0.33f, y + height * 0.88f);
            nib.close();
            canvas.drawPath(nib, paint);
            canvas.drawLine(x + width * 0.17f, y + height * 0.75f,
                    x + width * 0.29f, y + height * 0.75f, paint);
            canvas.drawLine(x + width * 0.46f, y + height * 0.33f,
                    x + width * 0.83f, y + height * 0.33f, paint);
            canvas.drawLine(x + width * 0.46f, y + height * 0.50f,
                    x + width * 0.75f, y + height * 0.50f, paint);
        }

        @Override public int getIntrinsicWidth() { return 24; }
        @Override public int getIntrinsicHeight() { return 24; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) {
            paint.setColorFilter(filter);
        }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    static final class ConversionToolbarTextView extends TextView {
        private final ConversionIcon icon = new ConversionIcon();

        ConversionToolbarTextView(Context context) {
            super(context);
            setIncludeFontPadding(false);
            setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
            setPadding(1, 27, 1, 3);
        }

        void setIconColor(int color) {
            icon.setColor(color);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            int size = Math.max(28, Math.min(32, getWidth() - 8));
            int left = (getWidth() - size) / 2;
            icon.setBounds(left, 3, left + size, 3 + size);
            icon.draw(canvas);
            super.onDraw(canvas);
        }
    }

    private static boolean isValidBitmap(Bitmap bmp) {
        return bmp != null && !bmp.isRecycled();
    }

    private static void ensureToolbarIconBitmapsLoaded(Context ctx) {
        if (ctx == null) return;
        boolean lightReady = isValidBitmap(toolbarIconLightBitmap);
        boolean darkReady = isValidBitmap(toolbarIconDarkBitmap);
        long nowMs = SystemClock.uptimeMillis();
        if (!toolbarIconLoadGate.shouldAttempt(lightReady, darkReady, nowMs)) return;
        try {
            Context mod = ctx.createPackageContext(MODULE_PACKAGE, Context.CONTEXT_IGNORE_SECURITY);
            if (!lightReady) {
                Bitmap decoded = decodeModuleAssetBitmap(mod, TOOLBAR_ICON_ASSET_LIGHT);
                if (isValidBitmap(decoded)) toolbarIconLightBitmap = decoded;
            }
            if (!darkReady) {
                Bitmap decoded = decodeModuleAssetBitmap(mod, TOOLBAR_ICON_ASSET_DARK);
                if (isValidBitmap(decoded)) toolbarIconDarkBitmap = decoded;
            }
            lightReady = isValidBitmap(toolbarIconLightBitmap);
            darkReady = isValidBitmap(toolbarIconDarkBitmap);
            toolbarIconLoadGate.recordResult(lightReady, darkReady, nowMs);
            log("toolbar: icon D assets loaded light="
                    + (lightReady ? toolbarIconLightBitmap.getWidth() + "x"
                            + toolbarIconLightBitmap.getHeight() : "null")
                    + " dark="
                    + (darkReady ? toolbarIconDarkBitmap.getWidth() + "x"
                            + toolbarIconDarkBitmap.getHeight() : "null"));
        } catch (Throwable t) {
            toolbarIconLoadGate.recordResult(
                    isValidBitmap(toolbarIconLightBitmap),
                    isValidBitmap(toolbarIconDarkBitmap),
                    nowMs);
            log("toolbar: icon D asset load fallback: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static Bitmap decodeModuleAssetBitmap(Context modCtx, String assetPath) {
        InputStream in = null;
        try {
            in = modCtx.getAssets().open(assetPath);
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeStream(in, null, opts);
        } catch (Throwable t) {
            if (toolbarIconDecodeLog.shouldLog()) {
                log("toolbar: icon decode failed asset=" + assetPath
                        + " err=" + FaultLogPolicy.safeExceptionName(t)
                        + " count=" + toolbarIconDecodeLog.occurrences());
            }
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }

    private static int readContextNightMask(Context ctx) {
        if (ctx == null) return 0;
        try {
            return ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static boolean isContextNightMode(Context ctx) {
        return readContextNightMask(ctx) == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Detects dark toolbar theme from Notes' own inflated native ImageView tint. */
    private static Boolean detectDarkToolbarFromNativeView(View root) {
        if (root == null) return null;
        if (root instanceof ImageView) {
            try {
                ColorStateList tint = ((ImageView) root).getImageTintList();
                if (tint != null) {
                    int color = tint.getDefaultColor();
                    Boolean classified = ToolbarThemeSpec.classifyMonochromeTintDark(color);
                    if (classified != null) return classified;
                }
            } catch (Throwable ignored) {}
        }
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                Boolean found = detectDarkToolbarFromNativeView(g.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    /** Detects dark toolbar theme from neighboring native toolbar children in mItemContainer. */
    private static Boolean detectDarkToolbarFromContainer(ViewGroup container) {
        if (container == null) return null;
        int selectionId = nativeToolbarSelectionId();
        View selectionChild = null;
        if (selectionId > 0) {
            for (int i = 0; i < container.getChildCount(); i++) {
                View child = container.getChildAt(i);
                if (child == null || TOOLBAR_ENTRY_TAG.equals(child.getTag())) continue;
                if (child.getId() == selectionId) {
                    selectionChild = child;
                    Boolean found = detectDarkToolbarFromNativeView(child);
                    if (found != null) return found;
                    break;
                }
            }
        }
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child == null || child == selectionChild
                    || TOOLBAR_ENTRY_TAG.equals(child.getTag())) {
                continue;
            }
            Boolean found = detectDarkToolbarFromNativeView(child);
            if (found != null) return found;
        }
        return null;
    }

    private static void refreshShowingDetailPanelIfAny() {
        synchronized (lock) {
            PopupWindow popup = detailPopupRef == null ? null : detailPopupRef.get();
            if (popup != null && popup.isShowing()) {
                refreshPanelLocked();
            }
        }
    }

    private static void scheduleDetailPopupRepositionIfShowing() {
        synchronized (lock) {
            PopupWindow popup = detailPopupRef == null ? null : detailPopupRef.get();
            if (popup != null && popup.isShowing()) {
                scheduleDetailPopupRepositionLocked();
            }
        }
    }

    /**
     * Syncs an existing toolbar entry's LayoutParams width/height in-place to match
     * adjacent native toolbar buttons or current display density without removing
     * or recreating the view.
     */
    private static boolean syncToolbarEntrySize(View entry, ViewGroup container) {
        if (entry == null) return false;
        ViewGroup.LayoutParams lp = entry.getLayoutParams();
        if (lp == null) return false;
        ViewGroup parent = container;
        if (parent == null && entry.getParent() instanceof ViewGroup) {
            parent = (ViewGroup) entry.getParent();
        }
        int[] siblingSize = findNativeToolbarSiblingSize(parent);
        Context ctx = parent != null ? parent.getContext() : entry.getContext();
        float density = (ctx != null && ctx.getResources() != null)
                ? ctx.getResources().getDisplayMetrics().density
                : ToolbarLayoutSpec.DEFAULT_DENSITY;
        int[] targetSize = ToolbarLayoutSpec.resolveEntrySizePx(
                0, 0, siblingSize[0], siblingSize[1], density);
        if (!ToolbarLayoutSpec.needsSizeUpdate(
                lp.width, lp.height, targetSize[0], targetSize[1])) {
            return false;
        }
        lp.width = targetSize[0];
        lp.height = targetSize[1];
        entry.setLayoutParams(lp);
        entry.requestLayout();
        return true;
    }

    /** Syncs toolbar entry icon theme in-place and triggers cooldown-gated icon recovery. */
    private static void syncToolbarEntryTheme(View entry, ViewGroup container, Boolean detectedDark) {
        if (entry == null) return;
        Boolean dark = detectedDark;
        if (dark == null) {
            ViewGroup parent = container;
            if (parent == null && entry.getParent() instanceof ViewGroup) {
                parent = (ViewGroup) entry.getParent();
            }
            dark = detectDarkToolbarFromContainer(parent);
        }
        ensureToolbarIconBitmapsLoaded(entry.getContext());
        View icon = entry.findViewWithTag(TOOLBAR_ICON_TAG);
        if (icon instanceof ConversionIconView) {
            ConversionIconView iconView = (ConversionIconView) icon;
            if (dark != null) {
                iconView.setNativeDarkToolbar(dark);
            } else {
                iconView.refreshTheme();
            }
        }
    }

    static final class ConversionIconView extends View {
        private static final int LIGHT_ON_PILL = 0x1C1F8A7B;
        private static final int DARK_ON_PILL = 0x2841C3B0;
        private static final int OFF_ALPHA = 158;
        private static final ColorMatrixColorFilter OFF_DESAT_FILTER;
        static {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(0f);
            OFF_DESAT_FILTER = new ColorMatrixColorFilter(cm);
        }

        private final ConversionIcon fallbackIcon = new ConversionIcon();
        private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect destRect = new Rect();
        private final RectF pillRect = new RectF();
        private boolean enabledState = true;
        private Boolean nativeDarkToolbar;
        private int lastNightMask;
        private Runnable pendingThemeReprobe;

        ConversionIconView(Context context) {
            super(context);
            setWillNotDraw(false);
            setClickable(true);
            setFocusable(true);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            setTag(TOOLBAR_ICON_TAG);
            lastNightMask = readContextNightMask(context);
            ensureToolbarIconBitmapsLoaded(context);
        }

        void setNativeDarkToolbar(Boolean dark) {
            nativeDarkToolbar = dark;
            fallbackIcon.setColor(resolveFallbackColor());
            invalidate();
        }

        void refreshTheme() {
            fallbackIcon.setColor(resolveFallbackColor());
            invalidate();
        }

        void setEnabledState(boolean enabled) {
            enabledState = enabled;
            fallbackIcon.setColor(resolveFallbackColor());
            invalidate();
        }

        void setIconColor(int color) {
            fallbackIcon.setColor(color);
            invalidate();
        }

        boolean isDarkTheme() {
            return ToolbarThemeSpec.resolveDark(nativeDarkToolbar, isContextNightMode(getContext()));
        }

        private int resolveFallbackColor() {
            boolean dark = isDarkTheme();
            if (enabledState) return dark ? 0xFF41C3B0 : 0xFF1F8A7B;
            return dark ? 0x99EEF1F7 : 0x994F555A;
        }

        private void cancelPendingThemeReprobe() {
            if (pendingThemeReprobe != null) {
                removeCallbacks(pendingThemeReprobe);
                pendingThemeReprobe = null;
            }
        }

        private void scheduleDeferredThemeReprobe() {
            cancelPendingThemeReprobe();
            final Runnable task = new Runnable() {
                @Override public void run() {
                    if (pendingThemeReprobe != this) return;
                    pendingThemeReprobe = null;
                    if (!isAttachedToWindow()) return;
                    View entry = resolveToolbarEntryView(ConversionIconView.this);
                    ViewGroup toolbarContainer = (entry != null && entry.getParent() instanceof ViewGroup)
                            ? (ViewGroup) entry.getParent() : null;
                    Boolean probed = detectDarkToolbarFromContainer(toolbarContainer);
                    if (probed == null && nativeDarkToolbar == null) return;
                    boolean prevDark = isDarkTheme();
                    boolean changed = (probed == null)
                            ? (nativeDarkToolbar != null)
                            : !probed.equals(nativeDarkToolbar);
                    nativeDarkToolbar = probed;
                    if (changed || isDarkTheme() != prevDark) {
                        fallbackIcon.setColor(resolveFallbackColor());
                        invalidate();
                        refreshShowingDetailPanelIfAny();
                    }
                }
            };
            pendingThemeReprobe = task;
            if (!post(task)) {
                pendingThemeReprobe = null;
            }
        }

        @Override protected void onDetachedFromWindow() {
            cancelPendingThemeReprobe();
            super.onDetachedFromWindow();
        }

        @Override protected void onConfigurationChanged(Configuration newConfig) {
            super.onConfigurationChanged(newConfig);
            int currentNightMask = newConfig != null
                    ? (newConfig.uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    : readContextNightMask(getContext());
            boolean nightChanged = ToolbarThemeSpec.shouldResetNativeProbe(
                    lastNightMask, currentNightMask);
            if (nightChanged) {
                lastNightMask = currentNightMask;
                nativeDarkToolbar = null;
            }
            View entry = resolveToolbarEntryView(this);
            if (entry != null) {
                ViewGroup toolbarContainer = entry.getParent() instanceof ViewGroup
                        ? (ViewGroup) entry.getParent() : null;
                syncToolbarEntrySize(entry, toolbarContainer);
            }
            ensureToolbarIconBitmapsLoaded(getContext());
            fallbackIcon.setColor(resolveFallbackColor());
            invalidate();
            if (nightChanged) {
                refreshShowingDetailPanelIfAny();
                scheduleDeferredThemeReprobe();
            }
            scheduleDetailPopupRepositionIfShowing();
        }

        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            boolean dark = isDarkTheme();
            float density = ToolbarLayoutSpec.safeDensity(
                    getResources().getDisplayMetrics().density);
            if (enabledState) {
                float insetX = Math.max(4f, 3f * density);
                float insetY = Math.max(3f, 2f * density);
                float radius = Math.max(10f, 7f * density);
                if (w > insetX * 2f && h > insetY * 2f) {
                    pillPaint.setColor(dark ? DARK_ON_PILL : LIGHT_ON_PILL);
                    pillPaint.setStyle(Paint.Style.FILL);
                    pillRect.set(insetX, insetY, w - insetX, h - insetY);
                    canvas.drawRoundRect(pillRect, radius, radius, pillPaint);
                }
            }
            int targetPx = ToolbarLayoutSpec.dpToPx(24f, density);
            int padPx = Math.max(4, Math.round(4f * density));
            int minSide = Math.min(w, h);
            int availPx = Math.max(1, minSide - padPx * 2);
            int size = Math.max(1, Math.min(minSide, Math.min(targetPx, availPx)));
            int left = (w - size) / 2;
            int top = (h - size) / 2;
            Bitmap bmp = dark ? toolbarIconDarkBitmap : toolbarIconLightBitmap;
            if (bmp != null && !bmp.isRecycled()) {
                bitmapPaint.setAlpha(enabledState ? 255 : OFF_ALPHA);
                bitmapPaint.setColorFilter(enabledState ? null : OFF_DESAT_FILTER);
                destRect.set(left, top, left + size, top + size);
                canvas.drawBitmap(bmp, null, destRect, bitmapPaint);
            } else {
                fallbackIcon.setColor(resolveFallbackColor());
                fallbackIcon.setBounds(left, top, left + size, top + size);
                fallbackIcon.draw(canvas);
            }
        }
    }

    /** Master switch + feature settings behind the real toolbar entry. */
    static final ConversionSettings conversionSettings = new ConversionSettings();
    static final ToolbarEntryModel toolbarEntryModel = new ToolbarEntryModel();
    static WeakReference<android.widget.PopupWindow> detailPopupRef;
    static WeakReference<View> detailPopupAnchorRef;
    static View.OnAttachStateChangeListener detailPopupAttachListener;
    static View.OnLayoutChangeListener detailPopupLayoutListener;
    static Runnable pendingDetailPopupRepositionTask;
    static int detailPopupLastX = Integer.MIN_VALUE;
    static int detailPopupLastY = Integer.MIN_VALUE;
    static int detailPopupLastWidth;
    static int detailPopupLastHeight;
    static WeakReference<View> activeToolbarEntryRef;
    static long SELECTION_SETTLE_MS = 350L;
    static volatile int nativeSelectionType = -1;
    static volatile String nativeSelectionTypeName = "";
    static final WeakHashMap<View, WeakReference<Object>> hostToolbarPresenters =
            new WeakHashMap<View, WeakReference<Object>>();
    static WeakReference<Object> fallbackToolbarPresenterRef;
    static final ArrayList<Object> pendingSelectionPages = new ArrayList<Object>();
    static final ArrayList<Object> pendingSelectionObjects = new ArrayList<Object>();
    static String pendingSelectionType = "";
    static String pendingSelectionMode = SelectionMode.OFF;
    static Runnable pendingSelectionTask;

    static final OcrTextRefiner.Listener OCR_LISTENER = new OcrTextRefiner.Listener() {
        @Override public void onOcrResult(boolean applied, String reason, int changed, long elapsedMs) {
            log("ocr: applied=" + applied + " reason=" + reason
                    + " changed=" + changed + " ms=" + elapsedMs);
        }
        @Override public void onOcrSpatialFallback(boolean accepted, String category, int chars) {
            log("ocr: spatial fallback accepted=" + accepted
                    + " category=" + category + " chars=" + chars);
        }
        @Override public void onRescoreDiagnostic(String hwrTop, String hwrRunnerUp,
                String ocrTop, float ocrConf, boolean lexiconApplied, boolean lmApplied,
                float scoreDelta, String reason, String finalText, long elapsedMs) {
            log("recog-rescore: engine=" + recognizerEngineName
                    + (recognizerEngineVersion.isEmpty() ? "" : "/" + recognizerEngineVersion)
                    + " hwr=[" + (hwrTop == null ? "" : hwrTop) + "]"
                    + (hwrRunnerUp == null || hwrRunnerUp.isEmpty()
                            ? "" : " runnerUp=[" + hwrRunnerUp + "]")
                    + " rawOcr=[" + (ocrTop == null ? "" : ocrTop) + "]"
                    + " ocrConf=" + (Math.round(ocrConf * 100f) / 100f)
                    + " lexicon=" + lexiconApplied
                    + " lm=" + lmApplied
                    + " delta=" + (Math.round(scoreDelta * 100f) / 100f)
                    + " reason=" + (reason == null ? "" : reason)
                    + " final=[" + (finalText == null ? "" : finalText) + "]"
                    + " ms=" + elapsedMs);
        }
    };

    static final int MAX_HWR_CANDIDATES = 8;
    static final PageSemanticContext pageSemanticContext = new PageSemanticContext();
    static final OcrTextRefiner.PageContextProvider PAGE_CONTEXT_PROVIDER =
            new OcrTextRefiner.PageContextProvider() {
                @Override public List<String> currentPageTerms() {
                    return pageSemanticContext.userDictionaryWords(pageTracker.currentGroupId());
                }
            };
    static final ArrayList<Converter.Outcome> selectionPlannedOutcomes =
            new ArrayList<Converter.Outcome>();

    static Object recognizer;
    static Method recClear;
    static Method recAdd;
    static Method recRecognize;
    static Method recClose;
    static Method recSetRecognitionMode;
    static Method recSetUserDictionary;
    static Object recModeSingleLine;
    static Object recModeMultiLine;
    static Boolean lastRecModeMulti;
    static long lastUserDictGroup;
    static long lastUserDictVersion = -1L;
    static String recognizerEngineName = "";
    static String recognizerEngineVersion = "";
    static boolean recognizerIsV10;
    static boolean recognizerV10Verified;
    static boolean recognizerPrimaryFallbackDone;
    static Class<?> recResultClass;
    static Method recResultGetCandidates;
    static Method recResultGetStartStrokeIndex;
    static Method recResultGetEndStrokeIndex;

    static final ArrayList<UndoEntry> undoStack = new ArrayList<UndoEntry>();
    static final PendingBatch pending = new PendingBatch();
    static final PendingBatch.KeyOf PENDING_KEY_OF = new PendingBatch.KeyOf() {
        @Override public PageTracker.ObjectKey keyOf(Object obj) {
            return SamsungBridge.objectKey(obj);
        }
    };
    static final SelectionBinding.KeyOf SELECTION_KEY_OF = new SelectionBinding.KeyOf() {
        @Override public PageTracker.ObjectKey keyOf(Object obj) {
            return SamsungBridge.objectKey(obj);
        }
    };
    static final SelectionPages.Identity PAGE_KEY_OF = new SelectionPages.Identity() {
        @Override public PageTracker.ObjectKey keyOf(Object obj) {
            String id = pageIdOf(obj);
            return new PageTracker.ObjectKey(id, pageRuntimeHandleOf(obj));
        }
    };
    static final SelectionPages.PageObjects PAGE_OBJECTS_OF = new SelectionPages.PageObjects() {
        @Override public List<?> objectsOf(Object pageObj) throws Exception {
            return readPageObjectListLocked(pageObj);
        }
    };
    static final SelectionPages.ObjectKeyOf PAGE_OBJECT_KEY_OF =
            new SelectionPages.ObjectKeyOf() {
        @Override public PageTracker.ObjectKey keyOf(Object obj) {
            return SamsungBridge.objectKey(obj);
        }
    };
    static final PageTypography<Object> pageTypography = new PageTypography<Object>();
    static final PageTypography.KeyOf<Object> OBJECT_KEY_OF = new PageTypography.KeyOf<Object>() {
        @Override public PageTracker.ObjectKey keyOf(Object obj) {
            return SamsungBridge.objectKey(obj);
        }
    };

    static final UndoReconcile.KeyResolver<Object> UNDO_KEY_RESOLVER =
            new UndoReconcile.KeyResolver<Object>() {
        @Override public PageTracker.ObjectKey keyOf(Object obj) {
            return SamsungBridge.objectKey(obj);
        }
    };
    static final UndoReconcile.EndpointProbe<Object> UNDO_ENDPOINT_PROBE =
            new UndoReconcile.EndpointProbe<Object>() {
        @Override public boolean fillEndpoints(Object obj, float[] out5) {
            return SamsungBridge.strokeEndpoints(obj, out5);
        }
    };
    static Runnable pendingPostHistorySyncTask;
    static int pendingPostHistoryType = -1;
    static int historyBurstEventCount = 0;
    static long lastHistoryBurstLogMs = 0L;

    static final class UndoEntry {
        final ArrayList<SamsungBridge.StrokeData> originals;
        final ArrayList<Object> added;
        final String pageId;
        final long groupId;
        final UndoReconcile.TransactionTracker<Object> tracker;

        UndoEntry(ArrayList<SamsungBridge.StrokeData> originals, List<Object> added,
                String pageId, long groupId) {
            this.originals = originals;
            this.added = new ArrayList<Object>(added);
            this.pageId = pageId;
            this.groupId = groupId;
            ArrayList<PageTracker.ObjectKey> origKeys =
                    new ArrayList<PageTracker.ObjectKey>(originals.size());
            ArrayList<UndoReconcile.StrokeFingerprint> origFps =
                    new ArrayList<UndoReconcile.StrokeFingerprint>(originals.size());
            for (int i = 0; i < originals.size(); i++) {
                SamsungBridge.StrokeData d = originals.get(i);
                if (d == null) continue;
                if (d.objectKey != null) origKeys.add(d.objectKey);
                if (d.xs != null && d.ys != null && d.xs.length >= 2) {
                    int last = d.xs.length - 1;
                    origFps.add(new UndoReconcile.StrokeFingerprint(
                            d.xs.length, d.xs[0], d.ys[0], d.xs[last], d.ys[last]));
                }
            }
            this.tracker = new UndoReconcile.TransactionTracker<Object>(
                    this.added, origKeys, origFps, UNDO_KEY_RESOLVER);
        }
    }

    static final class NoteHistoryScope {
        final Object note;
        final boolean startedGroup;

        NoteHistoryScope(Object note, boolean startedGroup) {
            this.note = note;
            this.startedGroup = startedGroup;
        }
    }

    static final Replacement.PageOps<Object> PAGE_OPS = new Replacement.PageOps<Object>() {
        @Override public boolean append(Object obj) throws Exception {
            if (page == null) throw new IllegalStateException("no captured page");
            Method m = (pageClass != null && pageClass.isInstance(page)
                    && pageAppendObjectMethod != null)
                    ? pageAppendObjectMethod
                    : page.getClass().getMethod("appendObject", SamsungBridge.baseClass());
            Object r = m.invoke(page, obj);
            return !(r instanceof Boolean) || (Boolean) r;
        }

        @Override public boolean remove(Object obj) throws Exception {
            if (page == null) throw new IllegalStateException("no captured page");
            Method m = (pageClass != null && pageClass.isInstance(page)
                    && pageRemoveObjectMethod != null)
                    ? pageRemoveObjectMethod
                    : page.getClass().getMethod("removeObject", SamsungBridge.baseClass());
            Object r = m.invoke(page, obj);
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
        // 仅附着三星笔记主进程，拒绝后台子进程，避免子进程预热与控制广播回执碰撞。
        if (!HostLifecyclePolicy.isHostMainProcess(lp.packageName, lp.processName)) {
            log("skip host subprocess " + lp.processName + "; no Samsung hooks");
            return;
        }
        log("handleLoadPackage Notes v" + VERSION);
        // 尽早启动控制通道，并在同一锁内对桥接初始化与钩子挂载执行幂等保护；
        // 若 Application 上下文尚未就绪，则通过 scheduleInitRetryLocked() 在主线程去重重试。
        synchronized (lock) {
            hostCl = lp.classLoader;
            ensureEnvironmentLocked();
            if (!reg) regReceiverLocked();
            scheduleInitRetryLocked();
            if (hostLifecycle.shouldInitBridge()) {
                try {
                    SamsungBridge.init(lp.classLoader);
                    bridgeReady = true;
                    hostLifecycle.markBridgeInitialized();
                } catch (Throwable t) {
                    logT("bridge init failed; module dormant", t);
                    return;
                }
            }
            if (hostLifecycle.shouldInstallHooks()) {
                try {
                    if (installHook(lp.classLoader)) {
                        hostLifecycle.markHooksInstalled();
                    }
                } catch (Throwable t) {
                    logT("hook install failed; module dormant", t);
                }
            }
        }
    }

    private static boolean installHook(ClassLoader cl) throws Exception {
        // 先将核心类与反射方法解析到局部变量，校验通过后再一次性写入静态字段。
        Class<?> wp = XposedHelpers.findClass("com.samsung.android.sdk.pen.worddoc.SpenWPage", cl);
        Method resolvedPageGetIdMethod = null;
        Method resolvedPageGetRuntimeHandleMethod = null;
        Method resolvedPageAppendObjectMethod = null;
        Method resolvedPageRemoveObjectMethod = null;
        Method resolvedPageGetObjectCountMethod = null;
        Method resolvedPageIsValidMethod = null;
        Method resolvedPageGetObjectListMethod = null;
        try { resolvedPageGetIdMethod = wp.getMethod("getId"); } catch (Throwable ignored) {}
        try { resolvedPageGetRuntimeHandleMethod = wp.getMethod("getRuntimeHandle"); } catch (Throwable ignored) {}
        try { resolvedPageAppendObjectMethod = wp.getMethod("appendObject", SamsungBridge.baseClass()); } catch (Throwable ignored) {}
        try { resolvedPageRemoveObjectMethod = wp.getMethod("removeObject", SamsungBridge.baseClass()); } catch (Throwable ignored) {}
        try { resolvedPageGetObjectCountMethod = wp.getMethod("getObjectCount", boolean.class); } catch (Throwable ignored) {}
        try { resolvedPageIsValidMethod = wp.getMethod("isValid"); } catch (Throwable ignored) {}
        Method target = null;
        try {
            target = wp.getMethod("getObjectList");
            resolvedPageGetObjectListMethod = target;
        } catch (Throwable ignored) {
            try {
                target = wp.getDeclaredMethod("getObjectList");
            } catch (Throwable ignored2) {}
        }
        if (target == null || target.getParameterTypes().length != 0) {
            log("SpenWPage.getObjectList() not found; module dormant");
            return false;
        }
        pageClass = wp;
        pageGetIdMethod = resolvedPageGetIdMethod;
        pageGetRuntimeHandleMethod = resolvedPageGetRuntimeHandleMethod;
        pageAppendObjectMethod = resolvedPageAppendObjectMethod;
        pageRemoveObjectMethod = resolvedPageRemoveObjectMethod;
        pageGetObjectCountMethod = resolvedPageGetObjectCountMethod;
        pageIsValidMethod = resolvedPageIsValidMethod;
        pageGetObjectListMethod = resolvedPageGetObjectListMethod;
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
        hookSelectionType(cl);
        hookSelectionObserver(cl);
        hookToolbar(cl);
        return true;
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

    private static boolean containsNoteLocked(ArrayList<WeakReference<Object>> list, Object note) {
        boolean found = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            Object existing = list.get(i).get();
            if (existing == null) {
                list.remove(i);
            } else if (existing == note) {
                found = true;
            }
        }
        return found;
    }

    private static void registerNoteListener(final Object note, Class<?> pageClass,
            Class<?> listenerClass) {
        try {
            synchronized (lock) {
                if (containsNoteLocked(registeredNotes, note)) return;
                if (containsNoteLocked(closedNotes, note)) return;
                if (isNoteClosed(note)) {
                    // Samsung reuses/closes note instances during load; a closed
                    // note can never deliver events, so stop retrying it instead
                    // of throwing SpenAlreadyClosedException on every stroke.
                    // Logging is throttled: first degrade, then sparse summaries.
                    if (closedNotes.size() < CLOSED_NOTE_LIMIT) {
                        closedNotes.add(new WeakReference<Object>(note));
                    }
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
                    new NoteListenerProxyHandler(new NoteListenerProxyHandler.Callbacks() {
                        @Override public void onObjectAdded(Object[] args) {
                            onObjectAddedEvent(note, args);
                        }

                        @Override public void onObjectRemoved(Object[] args) {
                            onObjectRemovedEvent(note, args);
                        }

                        @Override public void onError(Throwable t) {
                            logT("object listener", t);
                        }
                    }));
            note.getClass().getMethod("registerObjectEventListener", listenerClass)
                    .invoke(note, listener);
            synchronized (lock) {
                if (!containsNoteLocked(registeredNotes, note)) {
                    registeredNotes.add(new WeakReference<Object>(note));
                }
            }
            log("object listener registered on note @" + Integer.toHexString(
                    System.identityHashCode(note)));
        } catch (Throwable t) {
            Throwable root = rootCause(t);
            if (isAlreadyClosed(root) || isAlreadyClosed(t)) {
                synchronized (lock) {
                    if (!containsNoteLocked(closedNotes, note)
                            && closedNotes.size() < CLOSED_NOTE_LIMIT) {
                        closedNotes.add(new WeakReference<Object>(note));
                    }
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

    private static Object resolveActiveNoteLocked(Object targetPage) {
        if (targetPage == null) return null;
        String targetPageId = pageIdOf(targetPage);
        for (int i = registeredNotes.size() - 1; i >= 0; i--) {
            Object note = registeredNotes.get(i).get();
            if (note == null) {
                registeredNotes.remove(i);
                continue;
            }
            if (isNoteClosed(note)) continue;
            if (pageClass != null && pageClass.isInstance(targetPage)) {
                try {
                    Object idx = note.getClass().getMethod("getPageIndex", pageClass)
                            .invoke(note, targetPage);
                    if (idx instanceof Integer && ((Integer) idx).intValue() >= 0) {
                        return note;
                    }
                } catch (Throwable ignored) {}
            }
            if (targetPageId != null && !targetPageId.isEmpty()) {
                try {
                    Object idx = note.getClass().getMethod("getPageIndexById", String.class)
                            .invoke(note, targetPageId);
                    if (idx instanceof Integer && ((Integer) idx).intValue() >= 0) {
                        return note;
                    }
                } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    private static boolean isNoteGroupingHistory(Object note) {
        if (note == null) return false;
        try {
            Object v = note.getClass().getMethod("isGroupingHistory").invoke(note);
            return v instanceof Boolean && ((Boolean) v).booleanValue();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static NoteHistoryScope beginNoteHistoryGroupLocked(Object targetPage) {
        Object note = resolveActiveNoteLocked(targetPage);
        if (note == null || isNoteClosed(note)) return null;
        if (isNoteGroupingHistory(note)) {
            return new NoteHistoryScope(note, false);
        }
        try {
            note.getClass().getMethod("commitHistory").invoke(note);
        } catch (Throwable ignored) {}
        boolean started = false;
        try {
            Object ok = note.getClass().getMethod("beginHistoryGroup").invoke(note);
            started = !(ok instanceof Boolean) || ((Boolean) ok).booleanValue();
        } catch (Throwable t) {
            log("history: beginHistoryGroup failed err=" + FaultLogPolicy.safeExceptionName(t));
        }
        return new NoteHistoryScope(note, started);
    }

    private static void finishNoteHistoryGroupLocked(NoteHistoryScope scope, boolean committed) {
        if (scope == null || scope.note == null || isNoteClosed(scope.note)) return;
        if (scope.startedGroup) {
            try {
                scope.note.getClass().getMethod("endHistoryGroup").invoke(scope.note);
            } catch (Throwable t) {
                log("history: endHistoryGroup failed err=" + FaultLogPolicy.safeExceptionName(t));
            }
        }
        if (committed && !isNoteGroupingHistory(scope.note)) {
            try {
                scope.note.getClass().getMethod("commitHistory").invoke(scope.note);
            } catch (Throwable t) {
                log("history: commitHistory failed err=" + FaultLogPolicy.safeExceptionName(t));
            }
        }
    }

    private static boolean isNoteUndoableLocked(Object targetPage) {
        Object note = resolveActiveNoteLocked(targetPage);
        if (note == null || isNoteClosed(note)) return false;
        try {
            Object v = note.getClass().getMethod("isUndoable").invoke(note);
            return v instanceof Boolean && ((Boolean) v).booleanValue();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void schedulePostHistorySyncLocked(int historyType) {
        pendingPostHistoryType = historyType;
        if (pendingPostHistorySyncTask != null) return;
        if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
        final Runnable[] selfRef = new Runnable[1];
        Runnable task = new Runnable() {
            @Override public void run() {
                synchronized (lock) {
                    if (pendingPostHistorySyncTask != selfRef[0]) return;
                    pendingPostHistorySyncTask = null;
                    int burstEvents = historyBurstEventCount;
                    historyBurstEventCount = 0;
                    int hType = pendingPostHistoryType;
                    if (modifying || page == null) return;
                    refreshLastListForceLocked();
                    if (lastList != null) {
                        pageTypography.pruneMissing(lastList, OBJECT_KEY_OF);
                    }
                    int count = livePageCountLocked();
                    if (count >= 0) {
                        autoBaseline = count;
                        lastSeenSize = count;
                        pageTracker.updateBaseline(count, count);
                    }
                    reconcileUndoWithSnapshotLocked(hType);
                    log("history: post-sync type=" + hType + " events=" + burstEvents
                            + " count=" + count + " undoDepth=" + undoStack.size());
                }
            }
        };
        selfRef[0] = task;
        pendingPostHistorySyncTask = task;
        if (!mainHandler.post(task)) {
            pendingPostHistorySyncTask = null;
        }
    }

    private static void onObjectAddedEvent(Object note, Object[] args) {
        if (args == null || args.length < 3) return;
        Object pageObj = args[0];
        Object listObj = args[1];
        int historyType = args[2] instanceof Integer ? (Integer) args[2] : -1;
        if (!(pageObj instanceof Object) || !(listObj instanceof List)) return;
        List<?> addedList = (List<?>) listObj;
        int added = addedList.size();
        synchronized (lock) {
            if (modifying) {
                log("object listener: module write ignored (modifying)");
                return;
            }
            if (HistoryGuard.isHistoryEvent(historyType)) {
                // Samsung's own undo/redo/remove restored existing ink. It is not
                // new handwriting: cancel pending work, adopt the restored object
                // count as the new baseline, and suppress auto conversion until a
                // genuine user addition arrives. Keep per-stroke work O(K) and
                // coalesce full snapshot refresh + typography prune to one task
                // after the history replay unwinds to avoid UI-thread ANR.
                cancelPendingLocked();
                clearPendingAddedLocked();
                invalidateSelectionAsyncLocked("history-add");
                int restored = publicObjectCount(pageObj);
                if (restored < 0) restored = Math.max(0, lastSeenSize + added);
                page = pageObj;
                String histId = pageIdOf(pageObj);
                PageTracker.Decision adopted = pageTracker.forceBaseline(pageObj, histId,
                        pageRuntimeHandleOf(pageObj), restored, "history-" + historyType);
                if (histId != null || adopted.pageChanged) lastPageId = histId;
                historyGuard.onHistoryEvent(historyType, adopted.groupId);
                autoBaseline = adopted.baseline;
                lastSeenSize = adopted.lastSeen;
                if (adopted.pageChanged) {
                    pageTypography.ensureGroup(adopted.groupId);
                }
                if (adopted.clearUndo && !undoStack.isEmpty()) {
                    undoStack.clear();
                    log("history: page group changed; cleared in-memory undo");
                }
                reconcileUndoAfterHistoryLocked(historyType, addedList, null);
                historyBurstEventCount++;
                schedulePostHistorySyncLocked(historyType);
                long nowMs = SystemClock.uptimeMillis();
                if (historyBurstEventCount == 1 || nowMs - lastHistoryBurstLogMs >= 250L) {
                    lastHistoryBurstLogMs = nowMs;
                    log("history: type=" + historyType + " restored=" + restored
                            + " baseline=" + adopted.baseline + " auto suppressed"
                            + " undoDepth=" + undoStack.size());
                }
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
            invalidateSelectionAsyncLocked("user-add");
            page = pageObj;
            if (id != null || decision.pageChanged) lastPageId = id;
            autoBaseline = decision.baseline;
            lastSeenSize = decision.lastSeen;
            if (decision.pageChanged) {
                clearPendingAddedLocked();
                pageTypography.ensureGroup(decision.groupId);
            }
            boolean autoActive = autoEnabled
                    && conversionSettings.shouldRunAutoConversion(pendingSelectionTask != null);
            if (autoActive) {
                recordPendingAddedLocked(decision.groupId, (List<?>) listObj);
            } else if (!pending.isEmpty()) {
                clearPendingAddedLocked();
            }
            refreshLastListForceLocked();
            if (decision.clearUndo && !undoStack.isEmpty()) {
                undoStack.clear();
                log("object listener: page group changed; cleared in-memory undo");
            }
            log("object added: wrapper=@" + Integer.toHexString(
                            System.identityHashCode(pageObj))
                    + " id=" + id + " added=" + added + " after=" + after
                    + " baseline=" + decision.baseline + " pending=" + pending.size()
                    + " reason=" + decision.reason);
            if (decision.scheduleAuto && autoActive) {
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

            if (HistoryGuard.isHistoryEvent(historyType)) {
                // Fast O(K) path during Samsung history replay: never marshal the
                // full page object list or prune all typography per stroke.
                cancelPendingLocked();
                clearPendingAddedLocked();
                invalidateSelectionAsyncLocked("history-remove");
                removePendingObjectsLocked(removedList);
                pageTypography.onObjectsRemoved(removedList, OBJECT_KEY_OF);
                int after = publicObjectCount(pageObj);
                if (after < 0) after = Math.max(0, lastSeenSize - removed);
                if (after == 0) {
                    pageTypography.clear();
                }
                historyGuard.onHistoryEvent(historyType, pageTracker.currentGroupId());
                PageTracker.Decision adopted = pageTracker.forceBaseline(pageObj, id,
                        runtimeHandle, after, "remove-history-" + historyType);
                autoBaseline = adopted.baseline;
                lastSeenSize = adopted.lastSeen;
                reconcileUndoAfterHistoryLocked(historyType, null, removedList);
                historyBurstEventCount++;
                schedulePostHistorySyncLocked(historyType);
                long nowMs = SystemClock.uptimeMillis();
                if (historyBurstEventCount == 1 || nowMs - lastHistoryBurstLogMs >= 250L) {
                    lastHistoryBurstLogMs = nowMs;
                    log("object removed (history): type=" + historyType + " removed=" + removed
                            + " after=" + after + " baseline=" + adopted.baseline
                            + " undoDepth=" + undoStack.size());
                }
                return;
            }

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

            int remainingPending = (pending.groupId() == pageTracker.currentGroupId())
                    ? pending.size() : 0;
            PageTracker.Decision decision = pageTracker.onObjectRemovedEvent(
                    pageObj, id, runtimeHandle, removed, after, remainingPending);
            if (!decision.accepted) {
                log("object removed ignored: removed=" + removed + " after=" + after
                        + " reason=" + decision.reason);
                return;
            }
            autoBaseline = decision.baseline;
            lastSeenSize = decision.lastSeen;
            cancelOcrPrefetchLocked();
            invalidateSelectionAsyncLocked("user-remove");
            if (remainingPending == 0 || decision.lastSeen <= decision.baseline) {
                cancelPendingLocked();
                clearPendingAddedLocked();
            } else if (autoEnabled
                    && conversionSettings.shouldRunAutoConversion(pendingSelectionTask != null)) {
                scheduleAutoLocked(AUTO_DEBOUNCE_MS);
            }
            log("object removed: removed=" + removed + " after=" + after
                    + " baseline=" + decision.baseline + " pending=" + remainingPending
                    + " historyType=" + historyType);
        }
    }

    private static void clearPendingAddedLocked() {
        pending.clear();
    }

    private static void recordPendingAddedLocked(long groupId, List<?> objects) {
        pending.add(groupId, objects, PENDING_KEY_OF);
    }

    private static void removePendingObjectsLocked(List<?> removed) {
        pending.remove(removed, PENDING_KEY_OF);
    }

    private static void prunePendingAgainstLastListLocked() {
        PendingBatch.Resolved resolved = pending.resolveAgainst(lastList, PENDING_KEY_OF);
        if (resolved.identityUnusable) {
            log("auto: pending identity unusable; dropped " + resolved.dropped);
        } else if (resolved.dropped > 0) {
            log("auto: pending resolved dropped=" + resolved.dropped
                    + " kept=" + resolved.strokes.size());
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
                    int before = publicObjectCount(p.thisObject);
                    if (before >= 0) {
                        p.setObjectExtra(APPEND_BEFORE_COUNT_EXTRA, Integer.valueOf(before));
                    }
                }
            }

            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.thisObject == null || p.hasThrowable()) return;
                Object rawBefore = p.getObjectExtra(APPEND_BEFORE_COUNT_EXTRA);
                if (!(rawBefore instanceof Integer)) return;
                int before = (Integer) rawBefore;
                if (before < 0) return;
                int added = appendedCount(p);
                if (added <= 0) return;
                synchronized (lock) {
                    if (modifying) return;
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
            Method m = (pageClass != null && pageClass.isInstance(pageObj)
                    && pageGetObjectCountMethod != null)
                    ? pageGetObjectCountMethod
                    : pageObj.getClass().getMethod("getObjectCount", boolean.class);
            Object v = m.invoke(pageObj, false);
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
        invalidateSelectionAsyncLocked("user-append");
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
        if (decision.scheduleAuto && autoEnabled
                && conversionSettings.shouldRunAutoConversion(pendingSelectionTask != null)) {
            log("auto: append " + decision.baseline + "->" + decision.lastSeen
                    + ", wait " + AUTO_DEBOUNCE_MS + " ms");
            scheduleAutoLocked(AUTO_DEBOUNCE_MS);
        }
    }

    private static boolean pageIsValid(Object p) {
        if (p == null) return false;
        try {
            Method m = (pageClass != null && pageClass.isInstance(p)
                    && pageIsValidMethod != null)
                    ? pageIsValidMethod
                    : p.getClass().getMethod("isValid");
            Object v = m.invoke(p);
            return !(v instanceof Boolean) || (Boolean) v;
        } catch (Throwable t) {
            return false;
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
     * the depth stays consistent and no entry is consumed twice. Uses O(K)
     * incremental identity/UUID/handle/endpoint tracking without scanning the
     * whole page or allocating point lists on each history callback.
     */
    private static void reconcileUndoAfterHistoryLocked(int historyType) {
        reconcileUndoWithSnapshotLocked(historyType);
    }

    private static void reconcileUndoAfterHistoryLocked(int historyType,
            List<?> eventAdded, List<?> eventRemoved) {
        if (undoStack.isEmpty()) return;
        UndoEntry entry = undoStack.get(undoStack.size() - 1);
        if (eventRemoved != null && !eventRemoved.isEmpty()) {
            entry.tracker.onHistoryRemoved(eventRemoved, UNDO_KEY_RESOLVER);
        }
        if (eventAdded != null && !eventAdded.isEmpty()) {
            entry.tracker.onHistoryAdded(eventAdded, UNDO_KEY_RESOLVER, UNDO_ENDPOINT_PROBE);
        }
        applyUndoReconcileDecisionLocked(historyType, entry, false);
    }

    private static void reconcileUndoWithSnapshotLocked(int historyType) {
        if (undoStack.isEmpty()) return;
        UndoEntry entry = undoStack.get(undoStack.size() - 1);
        entry.tracker.reconcileWithSnapshot(lastList, UNDO_KEY_RESOLVER, UNDO_ENDPOINT_PROBE);
        applyUndoReconcileDecisionLocked(historyType, entry, true);
    }

    private static void applyUndoReconcileDecisionLocked(int historyType, UndoEntry entry,
            boolean logKeep) {
        UndoReconcile.Action action = UndoReconcile.decide(historyType,
                entry.groupId, pageTracker.currentGroupId(),
                entry.tracker.anyAddedStillPresent(),
                entry.tracker.anyOriginalPresent());
        if (action == UndoReconcile.Action.CLEAR) {
            undoStack.clear();
            log("history: page group changed; cleared in-memory undo");
        } else if (action == UndoReconcile.Action.DROP) {
            undoStack.remove(undoStack.size() - 1);
            log("history: module transaction undone by Notes; undo depth=" + undoStack.size());
        } else if (logKeep) {
            log("history: undo entry kept; depth=" + undoStack.size());
        }
    }

    private static void onPageObjects(XC_MethodHook.MethodHookParam p) {
        Object result = p.getResult();
        synchronized (lock) {
            if (modifying) return;
            // Empty/background pages must still initialize the control channel
            // so status/on/off/undo work before any ink exists.
            ensureEnvironmentLocked();
            if (!reg) regReceiverLocked();
            if (!reg) scheduleInitRetryLocked();
            if (!(result instanceof List) || p.thisObject == null) return;
            List<?> list = (List<?>) result;
            String id = pageIdOf(p.thisObject);
            int runtimeHandle = pageRuntimeHandleOf(p.thisObject);
            String wrapperTag = "@" + Integer.toHexString(System.identityHashCode(p.thisObject));
            // A confirmed pending batch means the user is still writing on the
            // active page. Notes also polls other pages' object lists; such a
            // passive read must not steal the active page, reset its baseline or
            // clear the batch. Real page switches always arrive with a user-add
            // or append event, which is handled separately.
            if (pageTracker.shouldIgnorePassiveSnapshot(
                    pending, p.thisObject, id, runtimeHandle)) {
                pending.markPassivePreserved("passive-page-read id=" + id
                        + " count=" + list.size());
                log("snapshot ignored (pending batch preserved); wrapper=" + wrapperTag
                        + " id=" + id + " runtime=" + runtimeHandle + " count=" + list.size()
                        + " pending=" + pending.size());
                return;
            }
            final List<?> snapshotList = list;
            PageTracker.Observation observation = new PageTracker.Observation(
                    p.thisObject, id, runtimeHandle, snapshotList.size(),
                    new PageTracker.ObjectKeyProvider() {
                        @Override
                        public List<PageTracker.ObjectKey> provide() {
                            ArrayList<PageTracker.ObjectKey> objectKeys =
                                    new ArrayList<PageTracker.ObjectKey>(snapshotList.size());
                            for (Object o : snapshotList) {
                                objectKeys.add(SamsungBridge.objectKey(o));
                            }
                            return objectKeys;
                        }
                    });
            PageTracker.Decision decision = pageTracker.onObservation(observation, autoEnabled);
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
                invalidateSelectionAsyncLocked("page-changed");
                pageTypography.ensureGroup(decision.groupId);
                log("page changed; wrapper=" + wrapperTag + " id=" + id
                        + " runtime=" + runtimeHandle + " baseline=" + decision.baseline
                        + (list.isEmpty() ? " (empty page)" : "")
                        + " reason=" + decision.reason);
            } else {
                boolean autoActive = autoEnabled
                        && conversionSettings.shouldRunAutoConversion(pendingSelectionTask != null);
                if (list.size() < previousLastSeen || list.size() < previousBaseline) {
                    prunePendingAgainstLastListLocked();
                    if (suppressed || list.size() <= decision.baseline) {
                        cancelPendingLocked();
                        clearPendingAddedLocked();
                    } else if (autoActive) {
                        cancelOcrPrefetchLocked();
                        log("auto: shrunk with remaining strokes " + decision.baseline + "->"
                                + list.size() + ", reschedule " + AUTO_DEBOUNCE_MS
                                + " ms reason=" + decision.reason);
                        scheduleAutoLocked(AUTO_DEBOUNCE_MS);
                    } else {
                        cancelPendingLocked();
                    }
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
                } else if (decision.scheduleAuto && autoActive) {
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
                if (ocrClient == null) {
                    ocrClient = new OcrRemoteClient(appCtx);
                    OcrTextRefiner<Object> r = new OcrTextRefiner<Object>(ocrClient, OCR_LISTENER);
                    r.setPageContextProvider(PAGE_CONTEXT_PROVIDER);
                    ocrRefiner = r;
                }
            } else if (!envFailureLogged && (activityError != null || helperError != null)) {
                envFailureLogged = true;
                log("application context unavailable after ActivityThread and AndroidAppHelper; "
                        + "will retry/fail closed");
            }
        }
        if (appCtx != null) {
            registerOcrMemoryCallbacksLocked();
            loadSettingsLocked();
            startGlyphPrewarmLocked();
        }
    }

    /** 通过 Android 公开 ComponentCallbacks2 监听宿主后台与低内存裁剪，按需解绑 :ocr 服务。 */
    private static void registerOcrMemoryCallbacksLocked() {
        if (ocrMemoryCallbackRegistered || appCtx == null) return;
        try {
            appCtx.registerComponentCallbacks(new ComponentCallbacks2() {
                @Override public void onTrimMemory(int level) {
                    if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
                        unbindOcrClientForMemory("trim:" + level);
                    }
                }

                @Override public void onConfigurationChanged(Configuration newConfig) {
                }

                @Override public void onLowMemory() {
                    unbindOcrClientForMemory("low-memory");
                }
            });
            ocrMemoryCallbackRegistered = true;
        } catch (Throwable t) {
            logT("register ocr memory callbacks", t);
        }
    }

    private static void unbindOcrClientForMemory(String reason) {
        OcrRemoteClient client;
        synchronized (lock) {
            client = ocrClient;
        }
        if (client != null) {
            client.unbind(reason);
        }
    }

    private static void startGlyphPrewarmLocked() {
        if (glyphs != null || appCtx == null) return;
        final Context ctx = appCtx;
        glyphPrewarm.startPrewarmOnce(
                new Callable<GlyphRepository>() {
                    @Override public GlyphRepository call() throws Exception {
                        return new GlyphRepository(ctx, MODULE_PACKAGE);
                    }
                },
                new GlyphPrewarmCoordinator.PrewarmListener<GlyphRepository>() {
                    @Override public void onPrewarmSuccess(GlyphRepository repo, long elapsedMs) {
                        log("glyphs prewarmed " + repo.size() + " in " + elapsedMs + "ms (background)");
                    }
                    @Override public void onPrewarmFailure(Throwable error, long elapsedMs) {
                        log("glyphs prewarm failed in " + elapsedMs
                                + "ms (will retry on demand): "
                                + (error != null ? error.getClass().getSimpleName() + ": " + error.getMessage() : "unknown"));
                    }
                });
    }

    private static void scheduleInitRetryLocked() {
        HostLifecyclePolicy.RetryDecision decision = hostLifecycle.requestInitRetry(reg);
        if (decision == HostLifecyclePolicy.RetryDecision.ALREADY_REGISTERED) {
            initRetryCount = hostLifecycle.retryCount();
            return;
        }
        if (decision == HostLifecyclePolicy.RetryDecision.ALREADY_PENDING) {
            return;
        }
        if (decision == HostLifecyclePolicy.RetryDecision.LIMIT_REACHED) {
            log("init retry limit reached (" + INIT_RETRY_LIMIT + "); control receiver remains fail-closed");
            return;
        }
        initRetryCount = hostLifecycle.retryCount();
        try {
            if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
            boolean posted = mainHandler.postDelayed(new Runnable() {
                @Override public void run() {
                    synchronized (lock) {
                        hostLifecycle.onInitRetryRun();
                        if (reg) {
                            hostLifecycle.onReceiverRegistered();
                            initRetryCount = 0;
                            return;
                        }
                        ensureEnvironmentLocked();
                        if (!reg) regReceiverLocked();
                        if (!reg) scheduleInitRetryLocked();
                    }
                }
            }, INIT_RETRY_MS);
            if (!posted) {
                hostLifecycle.onInitRetryScheduleFailed();
            }
        } catch (Throwable t) {
            hostLifecycle.onInitRetryScheduleFailed();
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
            selectionMode = SelectionMode.byKey(
                    prefs.getString("selectionMode", SelectionMode.OFF));
            // A cold start in area mode must remember the user's own auto
            // preference, otherwise turning the switch off would overwrite it.
            autoEnabledBeforeArea = autoEnabled;
            autoRestoreCaptured = true;
            // Master switch and detail-panel settings share the same persisted
            // preferences; a cold start restores exactly what the user chose.
            conversionSettings.enabled = prefs.getBoolean(ConversionSettings.KEY_ENABLED, true);
            conversionSettings.auto = prefs.getBoolean(ConversionSettings.KEY_AUTO, autoEnabled);
            conversionSettings.formula = prefs.getBoolean(ConversionSettings.KEY_FORMULA,
                    formulaEnabled);
            conversionSettings.selection = prefs.getBoolean(
                    ConversionSettings.KEY_SELECTION,
                    SelectionMode.isAreaMode(selectionMode));
            conversionSettings.preferred = ConversionSettings.byTool(prefs.getString(
                    ConversionSettings.KEY_PREFERRED, ConversionSettings.TOOL_RECT));
            // Keep explicit area selection (and formula) active on cold start when
            // selectionEnabled=true and selectionMode != off, even if stale enabled=false
            // was left on disk alongside auto=false. Genuine master-off persists
            // selectionMode="off" and stays gated off below.
            if (conversionSettings.resolveColdStartActiveSelection(selectionMode)) {
                conversionSettings.enabled = true;
                saveBoolLocked(ConversionSettings.KEY_ENABLED, true);
                log("settings: cold-start kept active selection mode=" + selectionMode
                        + " formula=" + conversionSettings.formula + " auto=" + conversionSettings.auto);
            }
            if (!conversionSettings.enabled) {
                selectionMode = SelectionMode.OFF;
                autoEnabled = false;
                formulaEnabled = false;
            } else {
                autoEnabled = conversionSettings.runtimeAutoEnabled();
                formulaEnabled = conversionSettings.runtimeFormulaEnabled();
                if (conversionSettings.selection && !SelectionMode.isAreaMode(selectionMode)) {
                    selectionMode = conversionSettings.selectionModeKey();
                } else if (!conversionSettings.selection) {
                    selectionMode = SelectionMode.OFF;
                }
            }
            log("settings: loaded enabled=" + conversionSettings.enabled
                    + " auto=" + autoEnabled + " formula=" + formulaEnabled
                    + " selection=" + conversionSettings.selection
                    + " preferred=" + conversionSettings.preferred
                    + " mode=" + selectionMode);
            // A cold start in area mode must remember the user's own auto
            // preference, otherwise turning the switch off overwrites it with
            // the process default false.
            autoEnabledBeforeArea = autoEnabled;
            settingsLoaded = true;
            if (SelectionMode.isAreaMode(selectionMode)) {
                warmOcrForAreaLocked();
            }
            log("settings loaded: auto=" + autoEnabled + " inkStyle=" + inkStyle.key
                    + " handStyle=" + handStyle.key
                    + " mixed=" + mixedEnabled + " formula=" + formulaEnabled
                    + " selectionMode=" + selectionMode);
        } catch (Throwable t) {
            logT("settings load", t);
        }
    }

    private static void saveAutoLocked(boolean value) {
        if (appCtx == null) return;
        try {
            if (pendingPrefsEditor != null) {
                pendingPrefsEditor.putBoolean("auto", value);
                return;
            }
            appCtx.getSharedPreferences("fangsong", Context.MODE_PRIVATE)
                    .edit().putBoolean("auto", value).apply();
            log("setting queued: auto=" + value);
        } catch (Throwable t) {
            logT("setting save auto", t);
        }
    }

    private static void saveStringLocked(String key, String value) {
        if (appCtx == null) return;
        try {
            if (pendingPrefsEditor != null) {
                pendingPrefsEditor.putString(key, value);
                return;
            }
            appCtx.getSharedPreferences("fangsong", Context.MODE_PRIVATE)
                    .edit().putString(key, value).apply();
            log("setting queued: " + key + "=" + value);
        } catch (Throwable t) {
            logT("setting save " + key, t);
        }
    }

    private static void saveBoolLocked(String key, boolean value) {
        if (appCtx == null) return;
        try {
            if (pendingPrefsEditor != null) {
                pendingPrefsEditor.putBoolean(key, value);
                return;
            }
            appCtx.getSharedPreferences("fangsong", Context.MODE_PRIVATE)
                    .edit().putBoolean(key, value).apply();
            log("setting queued: " + key + "=" + value);
        } catch (Throwable t) {
            logT("setting save " + key, t);
        }
    }

    private static final class OcrPrefetchRequest {
        final OcrRemoteClient client;
        final List<List<Geom.Point>> points;
        final long generation;
        final OcrPrefetchPolicy.Signature signature;
        final String logPrefix;

        OcrPrefetchRequest(OcrRemoteClient client, List<List<Geom.Point>> points,
                long generation, OcrPrefetchPolicy.Signature signature, String logPrefix) {
            this.client = client;
            this.points = points;
            this.generation = generation;
            this.signature = signature;
            this.logPrefix = logPrefix;
        }
    }

    private static final Runnable OCR_PREFETCH_DRAIN = new Runnable() {
        @Override public void run() {
            while (true) {
                OcrPrefetchRequest req = latestOcrPrefetchSlot.getAndSet(null);
                if (req == null) return;
                runOcrPrefetchRequest(req);
            }
        }
    };

    private static ThreadPoolExecutor getOcrPrefetchExecutor() {
        synchronized (ocrPrefetchExecLock) {
            if (ocrPrefetchExecutor == null) {
                ThreadFactory factory = new ThreadFactory() {
                    @Override public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "FangSongOcrRender");
                        t.setDaemon(true);
                        return t;
                    }
                };
                ThreadPoolExecutor exec = new ThreadPoolExecutor(
                        1, 1, 60L, TimeUnit.SECONDS,
                        new ArrayBlockingQueue<Runnable>(1),
                        factory,
                        new ThreadPoolExecutor.DiscardPolicy());
                exec.allowCoreThreadTimeOut(true);
                ocrPrefetchExecutor = exec;
            }
            return ocrPrefetchExecutor;
        }
    }

    private static void dispatchOcrPrefetchAsync(OcrPrefetchRequest request) {
        if (request == null) return;
        latestOcrPrefetchSlot.set(request);
        try {
            getOcrPrefetchExecutor().execute(OCR_PREFETCH_DRAIN);
        } catch (Throwable t) {
            ocrPrefetchPolicy.onRenderAborted(request.generation);
            logT("ocr prefetch dispatch", t);
        }
    }

    /**
     * Runs spatial grouping and software rasterization on the dedicated
     * single daemon render thread without holding {@code lock}. Discards
     * stale results before dispatching IPC prefetch calls.
     */
    private static void runOcrPrefetchRequest(OcrPrefetchRequest req) {
        boolean committed = false;
        try {
            if (!ocrPrefetchPolicy.isGenerationCurrent(req.generation)) return;
            req.client.ensureBound();
            List<LineImage> images = OcrPrefetchPlanner.plan(req.points);
            if (images.isEmpty()) return;
            int queued = 0;
            for (int i = 0; i < images.size(); i++) {
                if (!ocrPrefetchPolicy.isGenerationCurrent(req.generation)) return;
                if (req.client.prefetch(images.get(i))) {
                    queued++;
                }
            }
            if (queued <= 0) return;
            if (!ocrPrefetchPolicy.markCommittedIfCurrent(req.generation, req.signature)) return;
            committed = true;
            log(req.logPrefix + ": ocr prefetch queued lines=" + queued + "/" + images.size());
        } catch (Throwable t) {
            logT("ocr prefetch", t);
        } finally {
            if (!committed) ocrPrefetchPolicy.onRenderAborted(req.generation);
        }
    }

    private static List<List<Geom.Point>> snapshotStrokePointsLocked(List<?> source, int startIndex) {
        if (source == null || source.isEmpty()) return Collections.emptyList();
        int from = Math.max(0, startIndex);
        if (from >= source.size()) return Collections.emptyList();
        ArrayList<List<Geom.Point>> points = new ArrayList<List<Geom.Point>>();
        for (int i = from; i < source.size(); i++) {
            Object o = source.get(i);
            if (!SamsungBridge.isStroke(o)) continue;
            List<Geom.Point> pts = SamsungBridge.points(o);
            if (pts != null && pts.size() >= 2) {
                points.add(Collections.unmodifiableList(pts));
                if (points.size() > OcrProtocol.MAX_RENDER_STROKES) {
                    return Collections.emptyList();
                }
            }
        }
        if (points.isEmpty()) return Collections.emptyList();
        return Collections.unmodifiableList(points);
    }

    private static void cancelOcrPrefetchLocked() {
        if (pendingOcrPrefetchTask != null && mainHandler != null) {
            mainHandler.removeCallbacks(pendingOcrPrefetchTask);
        }
        pendingOcrPrefetchTask = null;
        latestOcrPrefetchSlot.set(null);
        ocrPrefetchGeneration = ocrPrefetchPolicy.invalidate();
    }

    private static void cancelPendingLocked() {
        if (pendingTask != null && mainHandler != null) mainHandler.removeCallbacks(pendingTask);
        pendingTask = null;
        cancelOcrPrefetchLocked();
    }

    private static void scheduleAutoLocked(long delayMs) {
        if (!conversionSettings.conversionAllowed()) {
            // Master switch off: no automatic conversion runs.
            cancelPendingLocked();
            clearPendingAddedLocked();
            return;
        }
        if (!conversionSettings.shouldRunAutoConversion(pendingSelectionTask != null)) {
            // Auto off or an active selection settlement is in flight: cancel
            // only auto debounce without disturbing any selection OCR prefetch.
            if (pendingSelectionTask != null) {
                if (pendingTask != null && mainHandler != null) {
                    mainHandler.removeCallbacks(pendingTask);
                }
                pendingTask = null;
            } else {
                cancelPendingLocked();
            }
            clearPendingAddedLocked();
            return;
        }
        if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
        if (pendingTask != null) {
            mainHandler.removeCallbacks(pendingTask);
            pendingTask = null;
        }
        final Runnable[] selfRef = new Runnable[1];
        Runnable task = new Runnable() {
            @Override public void run() {
                synchronized (lock) {
                    if (pendingTask != selfRef[0]) return;
                    pendingTask = null;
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
        };
        selfRef[0] = task;
        pendingTask = task;
        mainHandler.postDelayed(task, delayMs);
        // Demand-driven OCR: bind and schedule a debounced background render
        // while the 2500ms conversion debounce is pending. The main thread
        // never runs OcrPrefetchPlanner.plan synchronously or waits for IPC.
        if (ocrClient != null) {
            ocrClient.ensureBound();
            scheduleOcrPrefetchLocked();
        } else {
            cancelOcrPrefetchLocked();
        }
    }

    /**
     * Schedules a debounced OCR prefetch on {@code mainHandler}. When the
     * debounce expires, the main thread briefly copies an immutable snapshot of
     * pending stroke points under {@code lock}, releases {@code lock}, and
     * dispatches rasterization to the single-thread background renderer.
     */
    private static void scheduleOcrPrefetchLocked() {
        if (ocrClient == null || lastList == null) return;
        if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
        if (pendingOcrPrefetchTask != null) {
            mainHandler.removeCallbacks(pendingOcrPrefetchTask);
            pendingOcrPrefetchTask = null;
        }
        latestOcrPrefetchSlot.set(null);
        final long gen = ocrPrefetchPolicy.scheduleDebounce();
        ocrPrefetchGeneration = gen;
        final Runnable[] selfRef = new Runnable[1];
        Runnable task = new Runnable() {
            @Override public void run() {
                OcrPrefetchRequest request;
                synchronized (lock) {
                    if (pendingOcrPrefetchTask != selfRef[0]) return;
                    pendingOcrPrefetchTask = null;
                    request = captureAutoOcrPrefetchLocked(gen);
                }
                if (request != null) dispatchOcrPrefetchAsync(request);
            }
        };
        selfRef[0] = task;
        pendingOcrPrefetchTask = task;
        mainHandler.postDelayed(task, OCR_PREFETCH_DEBOUNCE_MS);
    }

    private static OcrPrefetchRequest captureAutoOcrPrefetchLocked(long expectedGeneration) {
        try {
            if (ocrClient == null || lastList == null || modifying) return null;
            if (!autoEnabled || !conversionSettings.shouldRunAutoConversion(
                    pendingSelectionTask != null)) {
                return null;
            }
            int start = Math.max(0, autoBaseline);
            List<List<Geom.Point>> snapshot = snapshotStrokePointsLocked(lastList, start);
            if (snapshot.isEmpty()) return null;
            OcrPrefetchPolicy.Signature sig = OcrPrefetchPolicy.Signature.of(start, snapshot);
            if (!ocrPrefetchPolicy.shouldDispatchDebounced(expectedGeneration, sig)) return null;
            return new OcrPrefetchRequest(ocrClient, snapshot, expectedGeneration, sig, "ocr");
        } catch (Throwable t) {
            logT("ocr prefetch snapshot", t);
            return null;
        }
    }

    private static void processNewGroupLocked() throws Exception {
        if (!autoEnabled || !bridgeReady || page == null || modifying) return;
        if (!conversionSettings.shouldRunAutoConversion(pendingSelectionTask != null)) return;
        cancelOcrPrefetchLocked();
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
        if (!pending.isEmpty() && pending.groupId() == currentGroup) {
            usedPending = true;
            prunePendingAgainstLastListLocked();
            if (pending.isEmpty()) {
                int cur = livePageCountLocked();
                autoBaseline = cur;
                lastSeenSize = cur;
                pageTracker.updateBaseline(cur, cur);
                log("auto: pending strokes already removed; baseline=" + cur);
                return;
            }
            PendingBatch.Resolved resolved = pending.resolveAgainst(lastList, PENDING_KEY_OF);
            for (Object o : resolved.strokes) {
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
            if (ocrClient != null) ocrClient.beginMainThreadBatch();
            try {
                for (List<Object> line : lines) {
                    Converter.Outcome out = convertLineLocked(line);
                    if (out.converted) delta += out.added - out.removed;
                    if (out.rollbackIncomplete) rebaseline = true;
                    log("auto: " + out.toString()
                            + (out.rollbackIncomplete ? " (ROLLBACK INCOMPLETE; rebaseline)" : ""));
                }
            } finally {
                if (ocrClient != null) ocrClient.endMainThreadBatch();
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
     * Reads a page's public object list while holding {@code lock} with
     * {@code modifying=true} so the module's own reflective call cannot
     * re-enter the {@code getObjectList()} snapshot hook.
     */
    private static List<?> readPageObjectListLocked(Object pageObj) throws Exception {
        if (pageObj == null) return null;
        boolean previous = modifying;
        modifying = true;
        try {
            Method m = (pageClass != null && pageClass.isInstance(pageObj)
                    && pageGetObjectListMethod != null)
                    ? pageGetObjectListMethod
                    : pageObj.getClass().getMethod("getObjectList");
            Object v = m.invoke(pageObj);
            return v instanceof List ? (List<?>) v : null;
        } finally {
            modifying = previous;
        }
    }

    private static void clearClosedPageStateLocked(String reason) {
        page = null;
        lastList = null;
        autoBaseline = -1;
        lastSeenSize = -1;
        pageTracker.updateBaseline(-1, -1);
        log("refreshLastList: skipped closed page (" + reason + ")");
    }

    /**
     * Re-reads the public object list unconditionally (including after erasures
     * that shrink the page). Delegates to {@link #readPageObjectListLocked} so
     * the module's own read cannot re-enter the snapshot hook. Guards cleanly
     * against closed {@code SpenWPage} wrappers after a note is closed.
     */
    private static void refreshLastListForceLocked() {
        if (page == null) return;
        if (pageIsValidMethod != null && !pageIsValid(page)) {
            clearClosedPageStateLocked("invalid");
            return;
        }
        try {
            List<?> list = readPageObjectListLocked(page);
            if (list != null) {
                lastList = list;
            }
        } catch (Throwable t) {
            Throwable root = rootCause(t);
            if (isAlreadyClosed(root) || isAlreadyClosed(t)) {
                clearClosedPageStateLocked("already-closed");
                return;
            }
            logT("refreshLastList", t);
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
        if (strokes == null || strokes.isEmpty()) return new ArrayList<StrokeSpec>();
        ArrayList<StrokeSpec> out = new ArrayList<StrokeSpec>(strokes.size());
        BrushProfile brush = BrushProfile.forPenName(activeSourcePenName);
        for (List<Geom.Point> logical : strokes) {
            if (logical == null || logical.size() < 2) continue;
            List<Geom.Point> placed = placeSkeletonStroke(logical, cell);
            placed = brush.transform(placed, cell);
            StrokeSpec spec = HandStrokeBuilder.build(placed, cell, color, inkStyle, handStyle,
                    penSize, brush);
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
        final Context ctx = appCtx;
        glyphs = glyphPrewarm.getOrLoad(
                new Callable<GlyphRepository>() {
                    @Override public GlyphRepository call() throws Exception {
                        return new GlyphRepository(ctx, MODULE_PACKAGE);
                    }
                },
                new GlyphPrewarmCoordinator.LoadListener<GlyphRepository>() {
                    @Override public void onReusedPrewarmed(GlyphRepository repo) {
                        log("glyphs ready " + repo.size() + " (reused background prewarm)");
                    }
                    @Override public void onWaitedForPrewarm(GlyphRepository repo, long waitMs) {
                        log("glyphs ready " + repo.size() + " (waited " + waitMs + "ms for background prewarm)");
                    }
                    @Override public void onPrewarmFailedRetrying(Throwable prewarmError) {
                        log("glyphs prewarm failed; retrying on demand: "
                                + (prewarmError != null ? prewarmError.getClass().getSimpleName() + ": " + prewarmError.getMessage() : "unknown"));
                    }
                    @Override public void onLoadedOnDemand(GlyphRepository repo, long elapsedMs) {
                        log("glyphs loaded " + repo.size() + " in " + elapsedMs + "ms (on-demand)");
                    }
                });
    }

    private static String dominantPenName(List<Object> strokes) {
        if (strokes == null || strokes.isEmpty()) return null;
        ArrayList<String> names = new ArrayList<String>(strokes.size());
        for (Object stroke : strokes) {
            String candidate;
            try { candidate = SamsungBridge.penName(stroke); } catch (Throwable ignored) { candidate = null; }
            if (candidate != null && candidate.length() > 0) {
                names.add(candidate);
            }
        }
        return BrushProfile.dominantPenName(names);
    }

    private static Converter.Outcome convertLineLocked(final List<Object> line) {
        String previousPen = activeSourcePenName;
        activeSourcePenName = dominantPenName(line);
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
        if (ocrClient != null) ocrClient.ensureBound();
        Converter<Object> converter = new Converter<Object>(
                recognizerAdapter, factory, PAGE_OPS, adapter, observer,
                formulaFactory, diagnostics, mixedEnabled, formulaEnabled,
                pageTypography, OBJECT_KEY_OF, ocrRefiner);
        NoteHistoryScope historyScope = beginNoteHistoryGroupLocked(page);
        Converter.Outcome outcome = null;
        try {
            outcome = converter.convertLine(line);
        } finally {
            finishNoteHistoryGroupLocked(historyScope, outcome != null && outcome.converted);
            activeSourcePenName = previousPen;
        }
        if (outcome.converted && outcome.text != null && !outcome.text.isEmpty()) {
            pageSemanticContext.recordConvertedText(
                    pageTracker.currentGroupId(), outcome.text, null, outcome.extractedTerms);
        }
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


    // ------------------------------------------------------------------
    // v118: real Samsung Notes toolbar entry, native selection conversion
    // ------------------------------------------------------------------

    /** Tracks the native selection tool type pushed to the writing view. */
    private static void hookSelectionType(ClassLoader cl) {
        try {
            Class<?> wtm = Class.forName(
                    "com.samsung.android.support.senl.nt.composer.main.base.model.composer.WritingToolManager",
                    false, cl);
            Class<?> infoCls = Class.forName(
                    "com.samsung.android.sdk.pen.SpenSettingSelectionInfo", false, cl);
            Method setter = wtm.getMethod("setSelectionSettingInfo", infoCls);
            XposedBridge.hookMethod(setter, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable() || p.args == null || p.args.length == 0
                            || p.args[0] == null) return;
                    try {
                        updateNativeSelectionType(XposedHelpers.getIntField(p.args[0], "type"));
                    } catch (Throwable t) {
                        logT("selection tool type", t);
                    }
                }
            });
            log("hooked WritingToolManager.setSelectionSettingInfo selection tracker v"
                    + VERSION);
        } catch (Throwable t) {
            log("selection tool tracker unavailable (fail-closed): "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /** Observes the host's real selection callback without replacing a host listener. */
    private static void hookSelectionObserver(ClassLoader cl) {
        try {
            Class<?> impl = Class.forName(
                    "com.samsung.android.support.senl.nt.composer.main.base.presenter.composer.listener.SpenObjectSelectListenerImpl",
                    false, cl);
            Method callback = impl.getMethod("onObjectSelected",
                    ArrayList.class, ArrayList.class, boolean.class);
            XposedBridge.hookMethod(callback, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        if (p.args != null && p.args.length == 3) {
                            onHostObjectSelected(p.args);
                        }
                    } catch (Throwable t) {
                        logT("host selection observer", t);
                    }
                }
            });
            log("hooked SpenObjectSelectListenerImpl.onObjectSelected observer v" + VERSION);
        } catch (Throwable t) {
            log("selection observer unavailable (fail-closed; no listener hijack): "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void updateNativeSelectionType(int type) {
        String mapped = SelectionMode.selectionTypeFromSpenSetting(type);
        boolean changed;
        synchronized (lock) {
            changed = type != nativeSelectionType
                    || !mapped.equals(nativeSelectionTypeName);
            nativeSelectionType = type;
            nativeSelectionTypeName = mapped;
            if (changed && pendingSelectionTask != null) {
                cancelPendingSelectionLocked();
                log("selection: pending canceled (native tool type changed)");
            }
        }
        if (changed) {
            log("selection: native-tool type=" + type + " selectionType=" + mapped);
        }
    }

    private static Object invokePublicNoArg(Object target, String method) throws Exception {
        if (target == null) return null;
        Method m = target.getClass().getMethod(method);
        m.setAccessible(true);
        return m.invoke(target);
    }

    private static void recordToolbarPresenterLocked(View entry, Object manager) {
        if (manager == null) return;
        try {
            Object presenter = XposedHelpers.getObjectField(manager, "mHwToolbarPresenter");
            if (presenter != null) {
                WeakReference<Object> ref = new WeakReference<Object>(presenter);
                if (entry != null) {
                    hostToolbarPresenters.put(entry, ref);
                }
                fallbackToolbarPresenterRef = ref;
            }
        } catch (Throwable t) {
            if (toolbarPresenterLog.shouldLog()) {
                log("toolbar: presenter capture failed err="
                        + FaultLogPolicy.safeExceptionName(t)
                        + " count=" + toolbarPresenterLog.occurrences());
            }
        }
    }

    private static Object resolveActiveToolbarPresenterLocked() {
        View activeEntry = activeToolbarEntryRef == null ? null : activeToolbarEntryRef.get();
        if (activeEntry != null) {
            WeakReference<Object> ref = hostToolbarPresenters.get(activeEntry);
            Object presenter = ref == null ? null : ref.get();
            if (presenter != null) return presenter;
        }
        View popupAnchor = detailPopupAnchorRef == null ? null : detailPopupAnchorRef.get();
        if (popupAnchor != null && popupAnchor != activeEntry) {
            WeakReference<Object> ref = hostToolbarPresenters.get(popupAnchor);
            Object presenter = ref == null ? null : ref.get();
            if (presenter != null) return presenter;
        }
        return fallbackToolbarPresenterRef == null ? null : fallbackToolbarPresenterRef.get();
    }

    private static void refreshNativeSelectionTypeLocked() {
        Object presenter = resolveActiveToolbarPresenterLocked();
        if (presenter == null) return;
        try {
            Object setting = invokePublicNoArg(presenter, "getSettingInstance");
            if (setting == null) return;
            Object manager = invokePublicNoArg(setting, "getSettingInfoManager");
            if (manager == null) return;
            Object data = invokePublicNoArg(manager, "getSelectionInfoData");
            if (data == null) return;
            Object info = invokePublicNoArg(data, "getSettingSelectionInfo");
            if (info == null) return;
            int type = XposedHelpers.getIntField(info, "type");
            if (type != nativeSelectionType) updateNativeSelectionType(type);
        } catch (Throwable t) {
            if (selectionTypeProbeLog.shouldLog()) {
                log("selection: native-tool probe failed err="
                        + FaultLogPolicy.safeExceptionName(t)
                        + " count=" + selectionTypeProbeLog.occurrences());
            }
        }
    }

    /** Hooks the ordering owner so the entry joins the real toolbar chain. */
    private static void hookToolbar(ClassLoader cl) {
        try {
            Class<?> managerClass = Class.forName(
                    "com.samsung.android.support.senl.nt.composer.main.base.view.menu.toolbar.hw.item.HwToolbarOrderManager",
                    false, cl);
            Method build = null;
            for (Method m : managerClass.getDeclaredMethods()) {
                if ("buildItemViewByOrder".equals(m.getName())
                        && m.getParameterTypes().length == 2) {
                    build = m;
                    break;
                }
            }
            if (build == null) {
                log("toolbar: HwToolbarOrderManager.buildItemViewByOrder not found "
                        + "(fail-closed; no overlay/fallback)");
                return;
            }
            XposedBridge.hookMethod(build, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable() || p.thisObject == null) return;
                    try {
                        attachToolbarEntryToOrder(p.thisObject);
                    } catch (Throwable t) {
                        logT("toolbar entry", t);
                    }
                }
            });
            log("hooked HwToolbarOrderManager.buildItemViewByOrder toolbar entry v"
                    + VERSION);
        } catch (Throwable t) {
            log("toolbar hook unavailable (fail-closed; no overlay/fallback): "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static boolean isVerticalLinearLayout(ViewGroup container) {
        return container instanceof LinearLayout
                && ((LinearLayout) container).getOrientation() == LinearLayout.VERTICAL;
    }

    private static boolean isConstraintLayout(ViewGroup container) {
        Class<?> c = container == null ? null : container.getClass();
        while (c != null) {
            if ("androidx.constraintlayout.widget.ConstraintLayout".equals(c.getName())) {
                return true;
            }
            c = c.getSuperclass();
        }
        return false;
    }

    private static ViewGroup.LayoutParams createConstraintLayoutParams(ViewGroup container) {
        try {
            Class<?> lpClass = Class.forName(
                    "androidx.constraintlayout.widget.ConstraintLayout$LayoutParams",
                    false, container.getClass().getClassLoader());
            Constructor<?> ctor = lpClass.getConstructor(int.class, int.class);
            Object lp = ctor.newInstance(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            if (lp instanceof ViewGroup.LayoutParams) return (ViewGroup.LayoutParams) lp;
        } catch (Throwable ignored) {}
        return null;
    }

    private static void logToolbarUnavailableOnce(String reason) {
        if (toolbarUnavailableLogged) return;
        toolbarUnavailableLogged = true;
        log("toolbar: " + reason + " (selection entry not added; fail-closed)");
    }

    /** Notes' own toolbar button layout; keeps the native item size/appearance. */
    private static int nativeToolbarItemLayout() {
        try {
            Class<?> rid = Class.forName(
                    "com.samsung.android.support.senl.nt.composer.R$layout", false, hostCl);
            return rid.getField("comp_btn_selection_type").getInt(null);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static int nativeToolbarSelectionId() {
        try {
            Class<?> rid = Class.forName(
                    "com.samsung.android.support.senl.nt.composer.R$id", false, hostCl);
            return rid.getField("hw_toolbar_selection").getInt(null);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static void clearDescendantIds(View view) {
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null) continue;
            child.setId(View.NO_ID);
            try {
                child.setImportantForAccessibility(
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            } catch (Throwable ignored) {}
            clearDescendantIds(child);
        }
    }

    private static boolean everyChildHasId(ViewGroup container) {
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child != null && child.getId() <= 0) return false;
        }
        return true;
    }

    private static int[] collectChildIds(ViewGroup container, boolean excludeToolbarEntries) {
        int count = container.getChildCount();
        ArrayList<Integer> ids = new ArrayList<Integer>(count);
        for (int i = 0; i < count; i++) {
            View child = container.getChildAt(i);
            if (child == null) continue;
            if (excludeToolbarEntries && TOOLBAR_ENTRY_TAG.equals(child.getTag())) continue;
            int childId = child.getId();
            if (childId > 0) ids.add(childId);
        }
        int[] out = new int[ids.size()];
        for (int i = 0; i < ids.size(); i++) out[i] = ids.get(i);
        return out;
    }

    private static void pruneToolbarButtonsLocked() {
        for (int i = toolbarButtons.size() - 1; i >= 0; i--) {
            View old = toolbarButtons.get(i).get();
            if (old == null || old.getParent() == null) {
                toolbarButtons.remove(i);
            }
        }
    }

    private static void recordOwnedToolbarViewIdLocked(int id) {
        if (id <= 0) return;
        java.util.HashSet<Integer> activeIds = new java.util.HashSet<Integer>();
        for (int i = toolbarButtons.size() - 1; i >= 0; i--) {
            View v = toolbarButtons.get(i).get();
            if (v == null || v.getParent() == null) {
                toolbarButtons.remove(i);
            } else if (v.getId() > 0) {
                activeIds.add(Integer.valueOf(v.getId()));
            }
        }
        ownedToolbarViewIds.record(id, activeIds);
    }

    /** Visual distinction for the main on/off switch and the detail button. */
    private static void applyToolbarEntryStyle(TextView main, TextView detail) {
        boolean on = conversionSettings.enabled;
        if (main != null) {
            main.setText("");
            main.setBackgroundColor(0x00000000);
            main.setTextColor(0x00000000);
            main.setSelected(on);
            main.setContentDescription(conversionSettings.mainDescription());
            if (main instanceof ConversionToolbarTextView) {
                ((ConversionToolbarTextView) main).setIconColor(on ? 0xFF4F555A : 0xFF777C81);
            }
            if (main.getParent() instanceof ViewGroup) {
                View icon = ((ViewGroup) main.getParent()).findViewWithTag(TOOLBAR_ICON_TAG);
                if (icon instanceof ConversionIconView) {
                    ((ConversionIconView) icon).setEnabledState(on);
                }
            }
        }
        if (detail != null) {
            detail.setText(conversionSettings.detailLabel());
            detail.setBackgroundColor(0xFFE0E0E0);
            detail.setTextColor(0xFF212121);
            detail.setContentDescription(conversionSettings.detailDescription());
        }
    }

    private static int[] findNativeToolbarSiblingSize(ViewGroup container) {
        int siblingWidth = 0;
        int siblingHeight = 0;
        if (container == null) return new int[]{0, 0};
        int selectionId = nativeToolbarSelectionId();
        if (selectionId > 0) {
            for (int i = 0; i < container.getChildCount(); i++) {
                View child = container.getChildAt(i);
                if (child == null || TOOLBAR_ENTRY_TAG.equals(child.getTag())) continue;
                if (child.getId() == selectionId) {
                    ViewGroup.LayoutParams clp = child.getLayoutParams();
                    int w = child.getWidth();
                    if (w <= 0 && clp != null && clp.width > 0) w = clp.width;
                    int h = child.getHeight();
                    if (h <= 0 && clp != null && clp.height > 0) h = clp.height;
                    if (w > 0) siblingWidth = w;
                    if (h > 0) siblingHeight = h;
                    break;
                }
            }
        }
        if (siblingWidth > 0 && siblingHeight > 0) {
            return new int[]{siblingWidth, siblingHeight};
        }
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child == null || TOOLBAR_ENTRY_TAG.equals(child.getTag())) continue;
            ViewGroup.LayoutParams clp = child.getLayoutParams();
            if (siblingWidth <= 0) {
                int w = child.getWidth();
                if (w <= 0 && clp != null && clp.width > 0) w = clp.width;
                if (w > 0) siblingWidth = w;
            }
            if (siblingHeight <= 0) {
                int h = child.getHeight();
                if (h <= 0 && clp != null && clp.height > 0) h = clp.height;
                if (h > 0) siblingHeight = h;
            }
            if (siblingWidth > 0 && siblingHeight > 0) break;
        }
        return new int[]{siblingWidth, siblingHeight};
    }

    private static void attachToolbarEntryToOrder(Object manager) {
        ViewGroup container = null;
        try {
            Object v = XposedHelpers.getObjectField(manager, "mItemContainer");
            if (v instanceof ViewGroup) container = (ViewGroup) v;
        } catch (Throwable ignored) {}
        if (container == null) {
            logToolbarUnavailableOnce("mItemContainer missing");
            return;
        }
        boolean verticalList = isVerticalLinearLayout(container);
        if (!isConstraintLayout(container) && !verticalList) {
            logToolbarUnavailableOnce("mItemContainer is neither ConstraintLayout nor vertical list");
            return;
        }
        int[] chain = null;
        try {
            Object c = XposedHelpers.getObjectField(manager, "mChainViewIds");
            if (c instanceof int[]) chain = (int[]) c;
        } catch (Throwable ignored) {}
        if (!verticalList && (chain == null || chain.length == 0)) {
            logToolbarUnavailableOnce("mChainViewIds empty");
            return;
        }
        // If our entry is already attached in this container and present in the
        // live ConstraintLayout chain, reuse it in-place instead of removing
        // and re-adding it (removing a chained child severs neighbor constraints).
        View existingEntry = null;
        int existingCount = 0;
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child != null && TOOLBAR_ENTRY_TAG.equals(child.getTag())) {
                existingEntry = child;
                existingCount++;
            }
        }
        if (existingCount == 1 && existingEntry != null) {
            int existingId = existingEntry.getId();
            if (verticalList || (existingId > 0 && ToolbarChain.contains(chain, existingId))) {
                syncToolbarEntrySize(existingEntry, container);
                Boolean containerDark = detectDarkToolbarFromContainer(container);
                syncToolbarEntryTheme(existingEntry, container, containerDark);
                synchronized (lock) {
                    pruneToolbarButtonsLocked();
                    boolean tracked = false;
                    for (int i = toolbarButtons.size() - 1; i >= 0; i--) {
                        if (toolbarButtons.get(i).get() == existingEntry) {
                            tracked = true;
                            break;
                        }
                    }
                    if (!tracked) toolbarButtons.add(new WeakReference<View>(existingEntry));
                    if (existingId > 0) recordOwnedToolbarViewIdLocked(existingId);
                    recordToolbarPresenterLocked(existingEntry, manager);
                    updateToolbarButtonTextsLocked();
                    if (detailPopupRef != null) refreshPanelLocked();
                }
                return;
            }
            if (!verticalList && existingId > 0) {
                // Host rebuilt mChainViewIds without our existing single entry;
                // validate and re-chain it in-place instead of removing/recreating.
                if (!everyChildHasId(container)) {
                    logToolbarUnavailableOnce("container child without id; skip rechain");
                    return;
                }
                int[] baseChain = removeOldToolbarIds(chain, null);
                int[] rechained = ToolbarChain.insertAfter(
                        baseChain, nativeToolbarSelectionId(), existingId);
                int[] containerChildIds = collectChildIds(container, false);
                if (!ToolbarChain.isValidForContainer(rechained, containerChildIds, 0)) {
                    logToolbarUnavailableOnce("invalid toolbar rechain target");
                    return;
                }
                try {
                    XposedHelpers.setObjectField(manager, "mChainViewIds", rechained);
                } catch (Throwable t) {
                    logT("toolbar rechain writeback", t);
                    return;
                }
                syncToolbarEntrySize(existingEntry, container);
                if (container.isAttachedToWindow()) {
                    try {
                        invokePublicNoArg(manager, "updateGapMargin");
                    } catch (Throwable t) {
                        if (toolbarLayoutLog.shouldLog()) {
                            logT("toolbar rechain updateGapMargin", t);
                        }
                    }
                }
                Boolean containerDark = detectDarkToolbarFromContainer(container);
                syncToolbarEntryTheme(existingEntry, container, containerDark);
                synchronized (lock) {
                    pruneToolbarButtonsLocked();
                    boolean tracked = false;
                    for (int i = toolbarButtons.size() - 1; i >= 0; i--) {
                        if (toolbarButtons.get(i).get() == existingEntry) {
                            tracked = true;
                            break;
                        }
                    }
                    if (!tracked) toolbarButtons.add(new WeakReference<View>(existingEntry));
                    recordOwnedToolbarViewIdLocked(existingId);
                    recordToolbarPresenterLocked(existingEntry, manager);
                    updateToolbarButtonTextsLocked();
                    if (detailPopupRef != null) refreshPanelLocked();
                    log("toolbar: entry rechained container="
                            + container.getClass().getSimpleName()
                            + " chainIds=" + rechained.length
                            + " viewId=" + existingId
                            + " index=" + toolbarIndex(container, existingEntry)
                            + " count=" + container.getChildCount()
                            + " enabled=" + conversionSettings.enabled);
                }
                return;
            }
        }
        // Prepare phase: validate every precondition and build the replacement
        // entry + chain BEFORE mutating container or mChainViewIds.
        if (!everyChildHasId(container)) {
            logToolbarUnavailableOnce("container child without id; skip entry");
            return;
        }
        if (!verticalList) chain = removeOldToolbarIds(chain, container);
        int layoutId = nativeToolbarItemLayout();
        if (layoutId == 0) {
            logToolbarUnavailableOnce("native toolbar item layout not found");
            return;
        }
        View entry;
        try {
            entry = android.view.LayoutInflater.from(container.getContext())
                    .inflate(layoutId, container, false);
        } catch (Throwable t) {
            logToolbarUnavailableOnce("native toolbar item inflate failed: "
                    + t.getClass().getSimpleName());
            return;
        }
        if (entry == null) {
            logToolbarUnavailableOnce("native toolbar item inflate returned null");
            return;
        }
        int id = View.generateViewId();
        // Place the entry immediately after Notes' native selection tool so it
        // stays in the visible toolbar viewport.
        int[] extended = null;
        ViewGroup.LayoutParams lp = entry.getLayoutParams();
        int nativeWidth = (lp != null && lp.width > 0) ? lp.width : 0;
        int nativeHeight = (lp != null && lp.height > 0) ? lp.height : 0;
        int[] siblingSize = findNativeToolbarSiblingSize(container);
        float density = container.getResources().getDisplayMetrics().density;
        int[] resolvedSize = ToolbarLayoutSpec.resolveEntrySizePx(
                nativeWidth, nativeHeight, siblingSize[0], siblingSize[1], density);
        if (verticalList) {
            lp = new LinearLayout.LayoutParams(resolvedSize[0], resolvedSize[1]);
        } else {
            extended = ToolbarChain.insertAfter(chain, nativeToolbarSelectionId(), id);
            if (lp == null || !"androidx.constraintlayout.widget.ConstraintLayout$LayoutParams"
                    .equals(lp.getClass().getName())) {
                lp = createConstraintLayoutParams(container);
            }
            if (extended == null || lp == null) {
                logToolbarUnavailableOnce("unable to prepare toolbar chain/layout params");
                return;
            }
            int[] keptChildIds = collectChildIds(container, true);
            if (!ToolbarChain.isValidForContainer(extended, keptChildIds, id)) {
                logToolbarUnavailableOnce("invalid toolbar chain target");
                return;
            }
            lp.width = resolvedSize[0];
            lp.height = resolvedSize[1];
        }
        // Inspect Notes' native toolbar item tint before clearing its children
        // so our icon matches Samsung Notes' exact light/dark toolbar theme.
        Boolean nativeDarkToolbar = detectDarkToolbarFromNativeView(entry);
        if (nativeDarkToolbar == null) {
            nativeDarkToolbar = detectDarkToolbarFromContainer(container);
        }
        clearDescendantIds(entry);
        entry.setId(id);
        entry.setTag(TOOLBAR_ENTRY_TAG);
        entry.setLayoutParams(lp);
        entry.setContentDescription(conversionSettings.description());
        entry.setFocusable(true);
        entry.setClickable(true);
        entry.setAlpha(1f);
        entry.setBackground(null);
        if (Build.VERSION.SDK_INT >= 23) entry.setForeground(null);
        // Composite native item with TWO independent tap regions (r20):
        //   main   - "仿宋 开/关" switch (only toggles the master switch)
        //   detail - explicit full-width "详情 ▾" button below the main region
        // The detail panel is a PopupWindow anchored to this item.
        final Context entryCtx = container.getContext();
        LinearLayout composite = new LinearLayout(entryCtx);
        composite.setOrientation(LinearLayout.VERTICAL);
        composite.setGravity(Gravity.CENTER_HORIZONTAL);
        composite.setBackground(null);
        final TextView main = new TextView(entryCtx);
        main.setTag(TOOLBAR_MAIN_TAG);
        main.setText("");
        main.setTextSize(TypedValue.COMPLEX_UNIT_SP, ToolbarLayoutSpec.MAIN_TEXT_SP);
        main.setTypeface(Typeface.DEFAULT_BOLD);
        main.setGravity(Gravity.CENTER);
        main.setIncludeFontPadding(false);
        main.setSingleLine(true);
        main.setMaxLines(1);
        main.setPadding(0, 0, 0, 0);
        main.setClickable(true);
        main.setFocusable(true);
        main.setContentDescription(conversionSettings.mainDescription());
        final TextView detail = new TextView(entryCtx);
        detail.setTag(TOOLBAR_DETAIL_TAG);
        detail.setText(conversionSettings.detailLabel());
        detail.setTextSize(TypedValue.COMPLEX_UNIT_SP, ToolbarLayoutSpec.DETAIL_TEXT_SP);
        detail.setTypeface(Typeface.DEFAULT_BOLD);
        detail.setGravity(Gravity.CENTER);
        detail.setIncludeFontPadding(false);
        detail.setSingleLine(true);
        detail.setMaxLines(1);
        detail.setPadding(1, 0, 1, 0);
        detail.setClickable(true);
        detail.setFocusable(true);
        detail.setContentDescription(conversionSettings.detailDescription());
        applyToolbarEntryStyle(main, detail);
        main.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onToolbarMasterClick(v); }
        });
        detail.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onToolbarDetailClick(v); }
        });
        FrameLayout mainArea = new FrameLayout(entryCtx);
        mainArea.setClipChildren(false);
        mainArea.addView(main, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ConversionIconView iconView = new ConversionIconView(entryCtx);
        FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        iconParams.gravity = Gravity.CENTER;
        mainArea.addView(iconView, iconParams);
        iconView.setNativeDarkToolbar(nativeDarkToolbar);
        iconView.setEnabledState(conversionSettings.enabled);
        iconView.setContentDescription(conversionSettings.mainDescription());
        iconView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onToolbarMasterClick(v); }
        });
        composite.addView(mainArea, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // Icon-only toolbar. Settings open from the icon click.
        // Replace the inflated native item's own content so only our composite
        // remains clickable, keeping the native item's 68px toolbar width.
        if (entry instanceof ViewGroup) {
            ((ViewGroup) entry).removeAllViews();
            ((ViewGroup) entry).addView(composite, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        entry.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onToolbarMasterClick(v); }
        });
        final ViewGroup parentContainer = container;
        entry.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            private boolean logged;
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                    int ol, int ot, int or, int ob) {
                if (logged || (r - l) <= 0) return;
                logged = true;
                View parent = (View) v.getParent();
                View mainV = v.findViewWithTag(TOOLBAR_MAIN_TAG);
                View detailV = v.findViewWithTag(TOOLBAR_DETAIL_TAG);
                log("toolbar: entry size=" + (r - l) + "x" + (b - t)
                        + " main=" + (mainV == null ? 0 : mainV.getWidth()) + "x"
                        + (mainV == null ? 0 : mainV.getHeight())
                        + " detail=" + (detailV == null ? 0 : detailV.getWidth()) + "x"
                        + (detailV == null ? 0 : detailV.getHeight())
                        + " parent=" + (parent == null ? 0
                                : parent.getWidth()) + "x"
                        + (parent == null ? 0 : parent.getHeight())
                        + " index=" + toolbarIndex(parentContainer, v)
                        + " count=" + parentContainer.getChildCount()
                        + " enabled=" + conversionSettings.enabled);
            }
        });
        // Commit phase: drop stale entries only after the replacement view and
        // chain are fully prepared, then add and write back with rollback.
        for (int i = container.getChildCount() - 1; i >= 0; i--) {
            View child = container.getChildAt(i);
            if (child != null && TOOLBAR_ENTRY_TAG.equals(child.getTag())) {
                int staleId = child.getId();
                synchronized (lock) {
                    if (staleId > 0) recordOwnedToolbarViewIdLocked(staleId);
                    hostToolbarPresenters.remove(child);
                    if (detailPopupRef != null) {
                        View popupAnchor = detailPopupAnchorRef == null
                                ? null : detailPopupAnchorRef.get();
                        if (popupAnchor == child || !isValidPopupAnchor(popupAnchor)) {
                            dismissDetailPanelLocked();
                        }
                    }
                }
                container.removeViewAt(i);
            }
        }
        container.addView(entry, lp);
        if (!verticalList) {
            try {
                XposedHelpers.setObjectField(manager, "mChainViewIds", extended);
            } catch (Throwable t) {
                try {
                    container.removeView(entry);
                } catch (Throwable rollbackErr) {
                    logT("toolbar entry rollback", rollbackErr);
                }
                logT("toolbar chain writeback", t);
                return;
            }
            if (container.isAttachedToWindow()) {
                // Re-apply ConstraintSet chain whenever adding an entry to an
                // already-attached toolbar (including host rebuilds that cleared
                // stale views before buildItemViewByOrder).
                try {
                    invokePublicNoArg(manager, "updateGapMargin");
                } catch (Throwable t) {
                    if (toolbarLayoutLog.shouldLog()) {
                        logT("toolbar updateGapMargin", t);
                    }
                }
            }
        }
        synchronized (lock) {
            pruneToolbarButtonsLocked();
            toolbarButtons.add(new WeakReference<View>(entry));
            recordOwnedToolbarViewIdLocked(id);
            recordToolbarPresenterLocked(entry, manager);
            if (ocrClient == null) ensureEnvironmentLocked();
            warmOcrForAreaLocked();
            log("toolbar: entry added container="
                    + container.getClass().getSimpleName()
                    + (verticalList ? " verticalList=true"
                            : " chainIds=" + extended.length)
                    + " viewId=" + id + " index=" + toolbarIndex(container, entry)
                    + " count=" + container.getChildCount()
                    + " enabled=" + conversionSettings.enabled);
        }
    }

    private static int[] removeOldToolbarIds(int[] chain, ViewGroup container) {
        if (chain == null || chain.length == 0) return chain;
        LinkedHashSet<Integer> ownedSnapshot;
        synchronized (lock) {
            ownedSnapshot = ownedToolbarViewIds.snapshot();
            for (int i = toolbarButtons.size() - 1; i >= 0; i--) {
                View old = toolbarButtons.get(i).get();
                if (old == null) {
                    toolbarButtons.remove(i);
                } else if (old.getId() > 0
                        && TOOLBAR_ENTRY_TAG.equals(old.getTag())) {
                    ownedSnapshot.add(old.getId());
                }
            }
        }
        if (container != null) {
            for (int i = 0; i < container.getChildCount(); i++) {
                View child = container.getChildAt(i);
                if (child != null && child.getId() > 0
                        && TOOLBAR_ENTRY_TAG.equals(child.getTag())) {
                    ownedSnapshot.add(child.getId());
                }
            }
        }
        return ToolbarIdRegistry.filterChain(chain, ownedSnapshot);
    }

    private static int toolbarIndex(ViewGroup container, View entry) {
        for (int i = 0; i < container.getChildCount(); i++) {
            if (container.getChildAt(i) == entry) return i;
        }
        return -1;
    }

    private static String toolbarEntryDescription() {
        return conversionSettings.description();
    }

    /**
     * Binds and warms the :ocr process in the background as soon as area mode is
     * armed (and when the toolbar appears in the editor), so the first selection
     * does not answer main-thread-not-ready. Never waits on the main thread.
     */
    private static void warmOcrForAreaLocked() {
        try {
            if (ocrClient == null) return;
            ocrClient.ensureBound();
            ocrClient.warmUp();
            log("selection: ocr warmup requested (area mode)");
        } catch (Throwable t) {
            logT("ocr warmup", t);
        }
    }

    private static View resolveToolbarEntryView(View clickedView) {
        View cur = clickedView;
        while (cur != null) {
            if (TOOLBAR_ENTRY_TAG.equals(cur.getTag())) {
                return cur;
            }
            ViewParent parent = cur.getParent();
            cur = parent instanceof View ? (View) parent : null;
        }
        return null;
    }

    private static boolean isValidPopupAnchor(View v) {
        return v != null
                && v.getParent() != null
                && v.isAttachedToWindow()
                && v.getWindowToken() != null
                && v.isShown();
    }

    private static boolean isHorizontalToolbarAnchor(View anchor) {
        if (anchor == null) return false;
        ViewParent parent = anchor.getParent();
        if (parent instanceof LinearLayout) {
            return ((LinearLayout) parent).getOrientation() == LinearLayout.HORIZONTAL;
        }
        if (parent instanceof View) {
            View pv = (View) parent;
            int pw = pv.getWidth();
            int ph = pv.getHeight();
            if (pw > 0 && ph > 0) {
                return pw > ph;
            }
        }
        return false;
    }

    private static void markActiveToolbarEntryLocked(View entry) {
        if (entry == null) return;
        activeToolbarEntryRef = new WeakReference<View>(entry);
        WeakReference<Object> ref = hostToolbarPresenters.get(entry);
        if (ref != null && ref.get() != null) {
            fallbackToolbarPresenterRef = ref;
        }
    }

    /** Main area tap: toggles the master switch in-place without rebuilding the ConstraintLayout chain. */
    private static void onToolbarMasterClick() {
        onToolbarMasterClick(null);
    }

    private static void onToolbarMasterClick(View clickedView) {
        synchronized (lock) {
            if (appCtx == null) ensureEnvironmentLocked();
            View entry = resolveToolbarEntryView(clickedView);
            markActiveToolbarEntryLocked(entry);
            ToolbarEntryModel.Action action = toolbarEntryModel.onMainClick(conversionSettings);
            if (action == ToolbarEntryModel.Action.NONE) {
                dismissDetailPanelLocked();
                refreshToolbarButtonsLocked();
                return;
            }
            applyConversionSettingsLocked("master");
            if (action == ToolbarEntryModel.Action.OPEN_DETAILS) {
                showDetailPanelLocked(entry);
            } else {
                dismissDetailPanelLocked();
            }
            log("toolbar: master enabled=" + conversionSettings.enabled
                    + " mode=" + selectionMode + " auto=" + autoEnabled
                    + " details=" + toolbarEntryModel.isDetailsOpen());
        }
    }

    /** Detail button tap: expands/collapses the anchored settings panel. */
    private static void onToolbarDetailClick() {
        onToolbarDetailClick(null);
    }

    private static void onToolbarDetailClick(View clickedView) {
        synchronized (lock) {
            if (appCtx == null) ensureEnvironmentLocked();
            View entry = resolveToolbarEntryView(clickedView);
            markActiveToolbarEntryLocked(entry);
            ToolbarEntryModel.Action action = toolbarEntryModel.onDetailClick();
            if (action == ToolbarEntryModel.Action.OPEN_DETAILS) {
                showDetailPanelLocked(entry);
            } else {
                dismissDetailPanelLocked();
            }
        }
    }

    /**
     * Applies the master/feature settings to the live module state: selection
     * mode, auto conversion, formula and preferred native selection tool.
     */
    private static void applyConversionSettingsLocked(String reason) {
        boolean previousSelection = SelectionMode.isAreaMode(selectionMode);
        boolean allowed = conversionSettings.conversionAllowed();
        selectionMode = allowed ? conversionSettings.selectionModeKey() : SelectionMode.OFF;
        autoEnabled = conversionSettings.runtimeAutoEnabled();
        formulaEnabled = conversionSettings.runtimeFormulaEnabled();
        if (allowed) {
            autoEnabledBeforeArea = autoEnabled;
            autoRestoreCaptured = true;
        }
        SharedPreferences.Editor batchEditor = null;
        if (appCtx != null) {
            try {
                batchEditor = appCtx.getSharedPreferences("fangsong", Context.MODE_PRIVATE).edit();
            } catch (Throwable t) {
                logT("settings batch open", t);
            }
        }
        SharedPreferences.Editor prevEditor = pendingPrefsEditor;
        if (batchEditor != null) pendingPrefsEditor = batchEditor;
        try {
            saveStringLocked("selectionMode", selectionMode);
            // Persist the user's desired preferences, never the master-off runtime
            // gate, so a restart with master off cannot erase auto/formula choices.
            saveAutoLocked(conversionSettings.auto);
            saveBoolLocked(ConversionSettings.KEY_FORMULA, conversionSettings.formula);
            saveBoolLocked(ConversionSettings.KEY_SELECTION, conversionSettings.selection);
            saveStringLocked(ConversionSettings.KEY_PREFERRED, conversionSettings.preferred);
            saveBoolLocked(ConversionSettings.KEY_ENABLED, conversionSettings.enabled);
        } finally {
            pendingPrefsEditor = prevEditor;
            if (batchEditor != null) {
                try {
                    batchEditor.apply();
                } catch (Throwable t) {
                    logT("settings batch apply", t);
                }
            }
        }
        if (ConversionSettings.shouldApplyPreferredSelectionTool(
                reason, allowed, previousSelection, conversionSettings.selection)) {
            applyPreferredSelectionToolLocked();
        }
        cancelPendingSelectionLocked();
        cancelPendingLocked();
        clearPendingAddedLocked();
        if (!allowed && ocrClient != null) {
            ocrClient.unbind("conversion-disabled");
        }
        if (page != null) {
            refreshLastListForceLocked();
            if (page != null) {
                int n = livePageCountLocked();
                autoBaseline = n;
                lastSeenSize = n;
                pageTracker.updateBaseline(n, n);
            }
        }
        if (SelectionMode.isAreaMode(selectionMode)) warmOcrForAreaLocked();
        refreshToolbarButtonsLocked();
        log("settings: reason=" + reason + " enabled=" + conversionSettings.enabled
                + " auto=" + autoEnabled + " formula=" + formulaEnabled
                + " selection=" + conversionSettings.selection
                + " preferred=" + conversionSettings.preferred
                + " mode=" + selectionMode);
    }

    /**
     * Pushes the preferred native selection tool (rectangle or lasso) to Notes
     * through its own public setting object, so the native tool matches the
     * user's choice in the detail panel.
     */
    private static void applyPreferredSelectionToolLocked() {
        Object presenter = resolveActiveToolbarPresenterLocked();
        if (presenter == null) return;
        try {
            Object setting = invokePublicNoArg(presenter, "getSettingInstance");
            if (setting == null) return;
            Object manager = invokePublicNoArg(setting, "getSettingInfoManager");
            if (manager == null) return;
            Object data = invokePublicNoArg(manager, "getSelectionInfoData");
            if (data == null) return;
            Object info = invokePublicNoArg(data, "getSettingSelectionInfo");
            if (info == null) return;
            int type = ConversionSettings.TOOL_LASSO.equals(conversionSettings.preferred)
                    ? SelectionMode.SPEN_SETTING_TYPE_LASSO
                    : SelectionMode.SPEN_SETTING_TYPE_RECT;
            XposedHelpers.setIntField(info, "type", type);
            Class<?> infoCls = Class.forName(
                    "com.samsung.android.sdk.pen.SpenSettingSelectionInfo", false, hostCl);
            setting.getClass().getMethod("setSelectionSettingInfo", infoCls).invoke(setting, info);
            log("settings: preferred selection tool applied type=" + type);
        } catch (Throwable t) {
            logT("preferred selection tool", t);
        }
    }

    private static boolean resolvePanelDarkTheme(View anchor) {
        if (anchor != null) {
            View icon = anchor.findViewWithTag(TOOLBAR_ICON_TAG);
            if (icon instanceof ConversionIconView) {
                return ((ConversionIconView) icon).isDarkTheme();
            }
            ViewGroup parent = anchor.getParent() instanceof ViewGroup
                    ? (ViewGroup) anchor.getParent() : null;
            Boolean detected = detectDarkToolbarFromContainer(parent);
            return ToolbarThemeSpec.resolveDark(detected, isContextNightMode(anchor.getContext()));
        }
        return isContextNightMode(appCtx);
    }

    /** Settings panel anchored to the real toolbar item. */
    private static void showDetailPanelLocked() {
        showDetailPanelLocked(null);
    }

    private static void showDetailPanelLocked(View preferredAnchor) {
        View anchor = null;
        View resolvedPreferred = resolveToolbarEntryView(preferredAnchor);
        if (isValidPopupAnchor(resolvedPreferred)) {
            anchor = resolvedPreferred;
        } else if (isValidPopupAnchor(preferredAnchor)) {
            anchor = preferredAnchor;
        } else {
            for (int i = toolbarButtons.size() - 1; i >= 0; i--) {
                View v = toolbarButtons.get(i).get();
                if (isValidPopupAnchor(v)) {
                    anchor = v;
                    break;
                }
            }
        }
        if (anchor == null) {
            dismissDetailPanelLocked();
            logToolbarUnavailableOnce("detail panel has no anchored toolbar item");
            return;
        }
        markActiveToolbarEntryLocked(anchor);
        syncToolbarEntryTheme(anchor, null, null);
        // Always dismiss any previous popup instance before constructing a new one.
        dismissDetailPanelLocked(false);

        Context ctx = anchor.getContext();
        boolean darkTheme = resolvePanelDarkTheme(anchor);
        ToolbarThemeSpec.Palette palette = ToolbarThemeSpec.palette(darkTheme);
        float density = ctx.getResources().getDisplayMetrics().density;
        int margin = Math.round(8f * density);
        int gap = Math.round(8f * density);
        LinearLayout panel = new LinearLayout(ctx);
        panel.setTag(PANEL_CONTENT_TAG);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(palette.panelBg);
        panel.setClickable(true);
        int pad = Math.round(8f * density);
        panel.setPadding(pad, pad, pad, pad);
        // Clear panel title so the popup is self-explanatory.
        TextView title = new TextView(ctx);
        title.setTag(PANEL_TITLE_TAG);
        title.setText(ConversionSettings.PANEL_TITLE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, ToolbarLayoutSpec.PANEL_TITLE_SP);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(palette.titleText);
        title.setGravity(Gravity.CENTER_VERTICAL);
        int titlePad = Math.round(6f * density);
        title.setPadding(titlePad, titlePad, titlePad, titlePad);
        panel.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addPanelToggleRow(panel, ConversionSettings.KEY_ENABLED, "\u603b\u5f00\u5173", palette);
        addPanelToggleRow(panel, ConversionSettings.KEY_AUTO, "\u81ea\u52a8\u505c\u7b14\u8f6c\u6362", palette);
        addPanelToggleRow(panel, ConversionSettings.KEY_FORMULA, "\u516c\u5f0f\u8f6c\u6362", palette);
        addPanelToggleRow(panel, ConversionSettings.KEY_SELECTION, "\u9009\u533a\u8f6c\u6362", palette);
        addPanelToolRow(panel, palette);

        ScrollView scrollView = new ScrollView(ctx);
        scrollView.setFillViewport(true);
        scrollView.setVerticalScrollBarEnabled(true);
        scrollView.setBackgroundColor(palette.panelBg);
        scrollView.addView(panel, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Measure the visible window first, then clamp the panel position so
        // it is always fully on screen even when the toolbar entry is near a
        // screen edge or docked horizontally (never blind showAsDropDown).
        Rect area = new Rect();
        try { anchor.getWindowVisibleDisplayFrame(area); } catch (Throwable ignored) {}
        if (area.width() <= 0 || area.height() <= 0) {
            area.set(0, 0, ctx.getResources().getDisplayMetrics().widthPixels,
                    ctx.getResources().getDisplayMetrics().heightPixels);
        }
        int maxW = Math.max(1, area.width() - 2 * margin);
        int maxH = Math.max(1, area.height() - 2 * margin);
        int wSpec = View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST);
        int hSpec = View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST);
        scrollView.measure(wSpec, hSpec);
        int[] clampedSize = PanelLayout.clampSize(
                scrollView.getMeasuredWidth(), scrollView.getMeasuredHeight(),
                area.left, area.top, area.right, area.bottom, margin);
        int panelW = clampedSize[0];
        int panelH = clampedSize[1];
        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        boolean horizontalToolbar = isHorizontalToolbarAnchor(anchor);
        int[] pos = PanelLayout.position(loc[0], loc[1],
                loc[0] + anchor.getWidth(), loc[1] + anchor.getHeight(),
                panelW, panelH, area.left, area.top, area.right, area.bottom,
                gap, margin, horizontalToolbar);
        final PopupWindow popup;
        final View anchoredView = anchor;
        try {
            popup = new PopupWindow(scrollView, panelW, panelH, true);
            popup.setFocusable(true);
            popup.setOutsideTouchable(true);
            popup.setTouchable(true);
            popup.setClippingEnabled(true);
            popup.setBackgroundDrawable(new ColorDrawable(palette.windowBg));
            popup.setOnDismissListener(new PopupWindow.OnDismissListener() {
                @Override public void onDismiss() {
                    synchronized (lock) {
                        PopupWindow current = detailPopupRef == null ? null : detailPopupRef.get();
                        if (current == popup) {
                            detachDetailPopupAnchorListenerLocked();
                            detailPopupRef = null;
                            toolbarEntryModel.closeDetails();
                            log("settings: panel dismissed");
                        }
                    }
                }
            });
            View.OnAttachStateChangeListener attachListener =
                    new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {}
                @Override public void onViewDetachedFromWindow(View v) {
                    synchronized (lock) {
                        PopupWindow current = detailPopupRef == null ? null : detailPopupRef.get();
                        if (current == popup) {
                            dismissDetailPanelLocked();
                        } else if (v == anchoredView) {
                            try { v.removeOnAttachStateChangeListener(this); }
                            catch (Throwable ignored) {}
                        }
                    }
                }
            };
            View.OnLayoutChangeListener layoutListener =
                    new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View v, int left, int top, int right,
                        int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    if (left == oldLeft && top == oldTop
                            && right == oldRight && bottom == oldBottom) {
                        return;
                    }
                    synchronized (lock) {
                        PopupWindow current = detailPopupRef == null ? null : detailPopupRef.get();
                        if (current == popup) {
                            scheduleDetailPopupRepositionLocked();
                        } else if (v == anchoredView) {
                            try { v.removeOnLayoutChangeListener(this); }
                            catch (Throwable ignored) {}
                        }
                    }
                }
            };
            detailPopupRef = new WeakReference<PopupWindow>(popup);
            detailPopupAnchorRef = new WeakReference<View>(anchoredView);
            detailPopupAttachListener = attachListener;
            detailPopupLayoutListener = layoutListener;
            anchoredView.addOnAttachStateChangeListener(attachListener);
            anchoredView.addOnLayoutChangeListener(layoutListener);
            popup.showAtLocation(anchoredView, Gravity.NO_GRAVITY, pos[0], pos[1]);
            detailPopupLastX = pos[0];
            detailPopupLastY = pos[1];
            detailPopupLastWidth = panelW;
            detailPopupLastHeight = panelH;
        } catch (Throwable t) {
            logT("detail panel", t);
            detachDetailPopupAnchorListenerLocked();
            detailPopupRef = null;
            toolbarEntryModel.closeDetails();
            return;
        }
        log("settings: panel shown title=" + ConversionSettings.PANEL_TITLE
                + " rows=5 size=" + panelW + "x" + panelH
                + " pos=" + pos[0] + "," + pos[1]
                + " area=" + area.left + "," + area.top + "," + area.right + "," + area.bottom
                + " anchor=" + anchor.getWidth() + "x" + anchor.getHeight()
                + " horizontal=" + horizontalToolbar
                + " dark=" + darkTheme);
    }

    private static void addPanelToggleRow(LinearLayout panel, final String key, String label,
            ToolbarThemeSpec.Palette palette) {
        final Context ctx = panel.getContext();
        float density = ctx.getResources().getDisplayMetrics().density;
        TextView row = new TextView(ctx);
        row.setTag(key);
        row.setText(conversionSettings.panelRowText(key));
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, ToolbarLayoutSpec.PANEL_ROW_SP);
        row.setTextColor(palette.bodyText);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Math.round(ToolbarLayoutSpec.PANEL_ROW_MIN_DP * density));
        int pad = Math.round(10f * density);
        row.setPadding(pad, pad, pad, pad);
        row.setClickable(true);
        row.setBackgroundColor(palette.rowBg);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                synchronized (lock) {
                    boolean current = readSettingBoolLocked(key);
                    conversionSettings.apply(key, current ? "off" : "on");
                    applyConversionSettingsLocked("panel-" + key);
                    refreshPanelLocked();
                }
            }
        });
        panel.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static void addPanelToolRow(LinearLayout panel, ToolbarThemeSpec.Palette palette) {
        final Context ctx = panel.getContext();
        float density = ctx.getResources().getDisplayMetrics().density;
        int minH = Math.round(ToolbarLayoutSpec.PANEL_ROW_MIN_DP * density);
        LinearLayout row = new LinearLayout(ctx);
        row.setTag(ConversionSettings.KEY_PREFERRED);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(minH);
        row.setBackgroundColor(palette.rowBg);
        int pad = Math.round(8f * density);
        TextView label = new TextView(ctx);
        label.setText("\u9009\u533a\u65b9\u5f0f");
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, ToolbarLayoutSpec.PANEL_ROW_SP);
        label.setTextColor(palette.bodyText);
        label.setPadding(pad, 0, pad, 0);
        final TextView rect = new TextView(ctx);
        rect.setTag(PREF_RECT_TAG);
        rect.setTextSize(TypedValue.COMPLEX_UNIT_SP, ToolbarLayoutSpec.PANEL_ROW_SP);
        rect.setGravity(Gravity.CENTER);
        rect.setMinimumHeight(minH);
        rect.setMinimumWidth(Math.round(72f * density));
        rect.setPadding(pad, pad, pad, pad);
        rect.setClickable(true);
        final TextView lasso = new TextView(ctx);
        lasso.setTag(PREF_LASSO_TAG);
        lasso.setTextSize(TypedValue.COMPLEX_UNIT_SP, ToolbarLayoutSpec.PANEL_ROW_SP);
        lasso.setGravity(Gravity.CENTER);
        lasso.setMinimumHeight(minH);
        lasso.setMinimumWidth(Math.round(72f * density));
        lasso.setPadding(pad, pad, pad, pad);
        lasso.setClickable(true);
        applyPreferredOptionStyle(rect, lasso, palette);
        rect.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                synchronized (lock) {
                    conversionSettings.apply(ConversionSettings.KEY_PREFERRED,
                            ConversionSettings.TOOL_RECT);
                    applyConversionSettingsLocked("panel-preferred");
                    refreshPanelLocked();
                }
            }
        });
        lasso.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                synchronized (lock) {
                    conversionSettings.apply(ConversionSettings.KEY_PREFERRED,
                            ConversionSettings.TOOL_LASSO);
                    applyConversionSettingsLocked("panel-preferred");
                    refreshPanelLocked();
                }
            }
        });
        row.addView(label);
        row.addView(rect);
        row.addView(lasso);
        panel.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static void applyPreferredOptionStyle(TextView rect, TextView lasso,
            ToolbarThemeSpec.Palette palette) {
        boolean isRect = ConversionSettings.TOOL_RECT.equals(conversionSettings.preferred);
        if (rect != null) {
            rect.setText((isRect ? "\u25cf " : "\u25cb ") + "\u77e9\u5f62");
            rect.setTextColor(isRect ? palette.selectedText : palette.unselectedText);
            rect.setSelected(isRect);
        }
        if (lasso != null) {
            lasso.setText((isRect ? "\u25cb " : "\u25cf ") + "\u5957\u7d22");
            lasso.setTextColor(isRect ? palette.unselectedText : palette.selectedText);
            lasso.setSelected(!isRect);
        }
    }

    private static boolean readSettingBoolLocked(String key) {
        if (ConversionSettings.KEY_ENABLED.equals(key)) return conversionSettings.enabled;
        if (ConversionSettings.KEY_AUTO.equals(key)) return conversionSettings.auto;
        if (ConversionSettings.KEY_FORMULA.equals(key)) return conversionSettings.formula;
        if (ConversionSettings.KEY_SELECTION.equals(key)) return conversionSettings.selection;
        return false;
    }

    private static void refreshPanelLocked() {
        PopupWindow popup = detailPopupRef == null ? null : detailPopupRef.get();
        if (popup == null || !popup.isShowing()) {
            dismissDetailPanelLocked();
            return;
        }
        View anchor = detailPopupAnchorRef == null ? null : detailPopupAnchorRef.get();
        if (!isValidPopupAnchor(anchor)) {
            dismissDetailPanelLocked();
            return;
        }
        boolean darkTheme = resolvePanelDarkTheme(anchor);
        ToolbarThemeSpec.Palette palette = ToolbarThemeSpec.palette(darkTheme);
        popup.setBackgroundDrawable(new ColorDrawable(palette.windowBg));
        View content = popup.getContentView();
        if (content != null && content.getParent() instanceof View) {
            try {
                ((View) content.getParent()).setBackgroundColor(palette.windowBg);
            } catch (Throwable ignored) {}
        }
        if (content instanceof ScrollView) {
            content.setBackgroundColor(palette.panelBg);
        }
        View panelView = content == null ? null : content.findViewWithTag(PANEL_CONTENT_TAG);
        if (panelView == null && content instanceof ScrollView
                && ((ScrollView) content).getChildCount() > 0) {
            panelView = ((ScrollView) content).getChildAt(0);
        }
        if (panelView == null) panelView = content;
        if (panelView != null) {
            panelView.setBackgroundColor(palette.panelBg);
        }
        if (panelView instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) panelView;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                Object tag = child.getTag();
                if (!(tag instanceof String)) continue;
                String key = (String) tag;
                if (PANEL_TITLE_TAG.equals(key)) {
                    if (child instanceof TextView) {
                        ((TextView) child).setTextColor(palette.titleText);
                    }
                    continue;
                }
                if (ConversionSettings.KEY_PREFERRED.equals(key) && child instanceof ViewGroup) {
                    ViewGroup row = (ViewGroup) child;
                    row.setBackgroundColor(palette.rowBg);
                    TextView rect = null;
                    TextView lasso = null;
                    for (int j = 0; j < row.getChildCount(); j++) {
                        View opt = row.getChildAt(j);
                        if (PREF_RECT_TAG.equals(opt.getTag()) && opt instanceof TextView) {
                            rect = (TextView) opt;
                        } else if (PREF_LASSO_TAG.equals(opt.getTag())
                                && opt instanceof TextView) {
                            lasso = (TextView) opt;
                        } else if (opt instanceof TextView) {
                            ((TextView) opt).setTextColor(palette.bodyText);
                        }
                    }
                    applyPreferredOptionStyle(rect, lasso, palette);
                } else if (child instanceof TextView) {
                    TextView rowView = (TextView) child;
                    rowView.setText(conversionSettings.panelRowText(key));
                    rowView.setTextColor(palette.bodyText);
                    rowView.setBackgroundColor(palette.rowBg);
                }
            }
        }
        repositionDetailPanelLocked();
        log("settings: panel refreshed enabled=" + conversionSettings.enabled
                + " auto=" + conversionSettings.auto + " formula=" + conversionSettings.formula
                + " selection=" + conversionSettings.selection
                + " preferred=" + conversionSettings.preferred
                + " dark=" + darkTheme);
    }

    private static void cancelPendingDetailPopupRepositionLocked() {
        if (pendingDetailPopupRepositionTask != null) {
            if (mainHandler != null) {
                mainHandler.removeCallbacks(pendingDetailPopupRepositionTask);
            }
            pendingDetailPopupRepositionTask = null;
        }
    }

    private static void scheduleDetailPopupRepositionLocked() {
        PopupWindow popup = detailPopupRef == null ? null : detailPopupRef.get();
        if (popup == null || !popup.isShowing()) return;
        if (pendingDetailPopupRepositionTask != null) return;
        if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
        final Runnable task = new Runnable() {
            @Override public void run() {
                synchronized (lock) {
                    if (pendingDetailPopupRepositionTask != this) return;
                    pendingDetailPopupRepositionTask = null;
                    repositionDetailPanelLocked();
                }
            }
        };
        pendingDetailPopupRepositionTask = task;
        try {
            if (!mainHandler.post(task)) {
                pendingDetailPopupRepositionTask = null;
            }
        } catch (Throwable t) {
            pendingDetailPopupRepositionTask = null;
            logT("detail panel reposition schedule", t);
        }
    }

    private static void repositionDetailPanelLocked() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scheduleDetailPopupRepositionLocked();
            return;
        }
        PopupWindow popup = detailPopupRef == null ? null : detailPopupRef.get();
        if (popup == null || !popup.isShowing()) {
            dismissDetailPanelLocked();
            return;
        }
        View anchor = detailPopupAnchorRef == null ? null : detailPopupAnchorRef.get();
        if (!isValidPopupAnchor(anchor)) {
            dismissDetailPanelLocked();
            return;
        }
        try {
            View content = popup.getContentView();
            if (content == null) {
                dismissDetailPanelLocked();
                return;
            }
            Context ctx = anchor.getContext();
            float density = (ctx != null && ctx.getResources() != null)
                    ? ToolbarLayoutSpec.safeDensity(ctx.getResources().getDisplayMetrics().density)
                    : ToolbarLayoutSpec.DEFAULT_DENSITY;
            int margin = Math.round(8f * density);
            int gap = Math.round(8f * density);
            Rect area = new Rect();
            try { anchor.getWindowVisibleDisplayFrame(area); } catch (Throwable ignored) {}
            if (area.width() <= 0 || area.height() <= 0) {
                if (ctx != null && ctx.getResources() != null) {
                    area.set(0, 0, ctx.getResources().getDisplayMetrics().widthPixels,
                            ctx.getResources().getDisplayMetrics().heightPixels);
                } else {
                    dismissDetailPanelLocked();
                    return;
                }
            }
            int maxW = Math.max(1, area.width() - 2 * margin);
            int maxH = Math.max(1, area.height() - 2 * margin);
            int wSpec = View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST);
            int hSpec = View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST);
            content.measure(wSpec, hSpec);
            int[] clampedSize = PanelLayout.clampSize(
                    content.getMeasuredWidth(), content.getMeasuredHeight(),
                    area.left, area.top, area.right, area.bottom, margin);
            int panelW = clampedSize[0];
            int panelH = clampedSize[1];
            int[] loc = new int[2];
            anchor.getLocationOnScreen(loc);
            boolean horizontalToolbar = isHorizontalToolbarAnchor(anchor);
            int[] pos = PanelLayout.position(loc[0], loc[1],
                    loc[0] + anchor.getWidth(), loc[1] + anchor.getHeight(),
                    panelW, panelH, area.left, area.top, area.right, area.bottom,
                    gap, margin, horizontalToolbar);
            if (!PanelLayout.hasGeometryChanged(
                    detailPopupLastX, detailPopupLastY,
                    detailPopupLastWidth, detailPopupLastHeight,
                    pos[0], pos[1], panelW, panelH)) {
                return;
            }
            popup.update(pos[0], pos[1], panelW, panelH);
            detailPopupLastX = pos[0];
            detailPopupLastY = pos[1];
            detailPopupLastWidth = panelW;
            detailPopupLastHeight = panelH;
        } catch (Throwable t) {
            logT("detail panel reposition", t);
            dismissDetailPanelLocked();
        }
    }

    private static void detachDetailPopupAnchorListenerLocked() {
        cancelPendingDetailPopupRepositionLocked();
        View prevAnchor = detailPopupAnchorRef == null ? null : detailPopupAnchorRef.get();
        View.OnAttachStateChangeListener prevAttachListener = detailPopupAttachListener;
        View.OnLayoutChangeListener prevLayoutListener = detailPopupLayoutListener;
        detailPopupAnchorRef = null;
        detailPopupAttachListener = null;
        detailPopupLayoutListener = null;
        detailPopupLastX = Integer.MIN_VALUE;
        detailPopupLastY = Integer.MIN_VALUE;
        detailPopupLastWidth = 0;
        detailPopupLastHeight = 0;
        if (prevAnchor != null && prevAttachListener != null) {
            try { prevAnchor.removeOnAttachStateChangeListener(prevAttachListener); }
            catch (Throwable ignored) {}
        }
        if (prevAnchor != null && prevLayoutListener != null) {
            try { prevAnchor.removeOnLayoutChangeListener(prevLayoutListener); }
            catch (Throwable ignored) {}
        }
    }

    private static void dismissDetailPanelLocked() {
        dismissDetailPanelLocked(true);
    }

    private static void dismissDetailPanelLocked(boolean closeModel) {
        detachDetailPopupAnchorListenerLocked();
        PopupWindow popup = detailPopupRef == null ? null : detailPopupRef.get();
        detailPopupRef = null;
        if (popup != null && popup.isShowing()) {
            try { popup.dismiss(); } catch (Throwable ignored) {}
        }
        if (closeModel) {
            toolbarEntryModel.closeDetails();
        }
    }

    private static void refreshToolbarButtonsLocked() {
        if (toolbarButtons.isEmpty()) return;
        try {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                updateToolbarButtonTextsLocked();
            } else {
                if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
                mainHandler.post(new Runnable() {
                    @Override public void run() {
                        synchronized (lock) { updateToolbarButtonTextsLocked(); }
                    }
                });
            }
        } catch (Throwable t) {
            if (toolbarRefreshLog.shouldLog()) {
                log("toolbar: button refresh dispatch failed err="
                        + FaultLogPolicy.safeExceptionName(t)
                        + " count=" + toolbarRefreshLog.occurrences());
            }
        }
    }

    private static void updateToolbarButtonTextsLocked() {
        pruneToolbarButtonsLocked();
        String description = toolbarEntryDescription();
        for (int i = toolbarButtons.size() - 1; i >= 0; i--) {
            View entry = toolbarButtons.get(i).get();
            if (entry == null) {
                toolbarButtons.remove(i);
                continue;
            }
            try {
                entry.setContentDescription(description);
                entry.setSelected(conversionSettings.enabled);
                entry.setAlpha(1f);
                syncToolbarEntryTheme(entry, null, null);
                View mainV = entry.findViewWithTag(TOOLBAR_MAIN_TAG);
                View detailV = entry.findViewWithTag(TOOLBAR_DETAIL_TAG);
                applyToolbarEntryStyle(mainV instanceof TextView ? (TextView) mainV : null,
                        detailV instanceof TextView ? (TextView) detailV : null);
            } catch (Throwable t) {
                if (toolbarRefreshLog.shouldLog()) {
                    log("toolbar: button style refresh failed err="
                            + FaultLogPolicy.safeExceptionName(t)
                            + " count=" + toolbarRefreshLog.occurrences());
                }
            }
        }
    }

    private static void setSelectionModeLocked(String key) {
        String next = SelectionMode.byKey(key);
        boolean changed = !next.equals(selectionMode);
        boolean wasArea = SelectionMode.isAreaMode(selectionMode);
        boolean nowArea = SelectionMode.isAreaMode(next);
        boolean restoreAuto = false;
        if (nowArea && !wasArea) {
            // Remember the user's auto preference so turning the switch off
            // restores exactly the previous behaviour instead of enabling auto.
            autoEnabledBeforeArea = autoEnabled;
            autoRestoreCaptured = true;
        } else if (wasArea && !nowArea) {
            // Cold start in area mode never saw the transition, so fall back to
            // the persisted auto preference rather than the process default.
            if (autoRestoreCaptured) {
                restoreAuto = true;
            } else if (appCtx != null) {
                try {
                    autoEnabledBeforeArea = appCtx
                            .getSharedPreferences("fangsong", Context.MODE_PRIVATE)
                            .getBoolean("auto", autoEnabled);
                    restoreAuto = true;
                } catch (Throwable t) {
                    log("selection: prefs read auto failed err="
                            + FaultLogPolicy.safeExceptionName(t)
                            + "; keeping auto=" + autoEnabled);
                }
            }
        }
        selectionMode = next;
        conversionSettings.selection = SelectionMode.isAreaMode(next);
        if (SelectionMode.isAreaMode(next)) conversionSettings.enabled = true;
        saveStringLocked("selectionMode", selectionMode);
        saveBoolLocked(ConversionSettings.KEY_SELECTION, conversionSettings.selection);
        saveBoolLocked(ConversionSettings.KEY_ENABLED, conversionSettings.enabled);
        if (nowArea) warmOcrForAreaLocked();
        if (!nowArea && wasArea) {
            if (restoreAuto) {
                autoEnabled = autoEnabledBeforeArea;
            }
            autoRestoreCaptured = false;
        }
        cancelPendingSelectionLocked();
        cancelPendingLocked();
        clearPendingAddedLocked();
        if (page != null) {
            refreshLastListForceLocked();
            if (page != null) {
                int n = livePageCountLocked();
                autoBaseline = n;
                lastSeenSize = n;
                pageTracker.updateBaseline(n, n);
            }
        }
        refreshToolbarButtonsLocked();
        if (changed || nowArea) {
            log("selection: mode=" + selectionMode + " label=" + SelectionMode.label(selectionMode)
                    + " autoPaused=" + nowArea + " autoEnabled=" + autoEnabled
                    + " autoRestore=" + autoEnabledBeforeArea);
        }
    }

    private static String selectionTypeName(Object type) {
        if (type == null) return "";
        try {
            Object name = type.getClass().getMethod("name").invoke(type);
            if (name instanceof String) return (String) name;
        } catch (Throwable ignored) {}
        String s = String.valueOf(type);
        int dot = s.lastIndexOf('.');
        return dot >= 0 ? s.substring(dot + 1) : s;
    }

    private static void invalidateSelectionAsyncLocked(String reason) {
        selectionAsyncCoordinator.invalidate();
        latestSelectionAsyncSlot.set(null);
    }

    private static void cancelPendingSelectionLocked() {
        if (pendingSelectionTask != null && mainHandler != null) {
            mainHandler.removeCallbacks(pendingSelectionTask);
        }
        pendingSelectionTask = null;
        clearPendingSelectionDataLocked();
        cancelOcrPrefetchLocked();
        invalidateSelectionAsyncLocked("cancel-pending-selection");
    }

    private static void clearPendingSelectionDataLocked() {
        pendingSelectionPages.clear();
        pendingSelectionObjects.clear();
        pendingSelectionType = "";
        pendingSelectionMode = SelectionMode.OFF;
    }

    private static void onHostObjectSelected(Object[] args) {
        if (args == null || args.length < 3) return;
        boolean selected = args[2] instanceof Boolean && (Boolean) args[2];
        ArrayList<Object> pages = new ArrayList<Object>();
        if (args[0] instanceof List) {
            for (Object o : (List<?>) args[0]) pages.add(o);
        }
        ArrayList<Object> objects = new ArrayList<Object>();
        if (args[1] instanceof List) {
            for (Object o : (List<?>) args[1]) objects.add(o);
        }
        OcrPrefetchRequest selectionPrefetch = null;
        synchronized (lock) {
            String mode = selectionMode;
            if (!SelectionMode.isAreaMode(mode)) return;
            refreshNativeSelectionTypeLocked();
            String type = nativeSelectionTypeName;
            if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
            if (!selected) {
                cancelPendingSelectionLocked();
                log("selection: callback cleared type=" + type + " (no conversion)");
                return;
            }
            if (!SelectionMode.matchesSelectionType(mode, type)) {
                log("selection: callback ignored mode=" + mode + " type=" + type
                        + " pages=" + pages.size() + " objects=" + objects.size());
                return;
            }
            if (pendingSelectionTask != null) {
                mainHandler.removeCallbacks(pendingSelectionTask);
                pendingSelectionTask = null;
            }
            if (pendingTask != null) {
                mainHandler.removeCallbacks(pendingTask);
                pendingTask = null;
            }
            invalidateSelectionAsyncLocked("new-selection");
            clearPendingAddedLocked();
            pendingSelectionPages.clear();
            pendingSelectionPages.addAll(pages);
            pendingSelectionObjects.clear();
            pendingSelectionObjects.addAll(objects);
            pendingSelectionType = type;
            pendingSelectionMode = mode;
            final Runnable[] selfRef = new Runnable[1];
            Runnable task = new Runnable() {
                @Override public void run() {
                    synchronized (lock) {
                        if (pendingSelectionTask != selfRef[0]) return;
                        pendingSelectionTask = null;
                        String currentMode = selectionMode;
                        if (!SelectionMode.isAreaMode(currentMode)
                                || !currentMode.equals(pendingSelectionMode)) {
                            clearPendingSelectionDataLocked();
                            return;
                        }
                        ArrayList<Object> snapPages = new ArrayList<Object>(pendingSelectionPages);
                        ArrayList<Object> snapObjects = new ArrayList<Object>(pendingSelectionObjects);
                        String typeNow = pendingSelectionType;
                        clearPendingSelectionDataLocked();
                        try {
                            performSelectionConversionLocked(snapPages, snapObjects, typeNow,
                                    currentMode);
                        } catch (Throwable t) {
                            logT("selection action", t);
                        }
                    }
                }
            };
            selfRef[0] = task;
            pendingSelectionTask = task;
            selectionPrefetch = prefetchSelectionOcrLocked(objects);
            mainHandler.postDelayed(task, SELECTION_SETTLE_MS);
            SelectionPages.Result pageSummary = SelectionPages.normalize(
                    pages, objects.size(), PAGE_KEY_OF);
            log("selection: callback mode=" + mode + " type=" + type
                    + " pages=" + pages.size() + " pagesDistinct=" + pageSummary.distinctCount
                    + " paired=" + pageSummary.paired
                    + " objects=" + objects.size()
                    + " settleMs=" + SELECTION_SETTLE_MS);
        }
        if (selectionPrefetch != null) {
            dispatchOcrPrefetchAsync(selectionPrefetch);
        }
    }

    /**
     * Extracts an immutable point snapshot of the selected strokes under
     * {@code lock} so the caller can dispatch rasterization and OCR prefetch to
     * the single-thread background renderer after releasing {@code lock}.
     */
    private static OcrPrefetchRequest prefetchSelectionOcrLocked(List<Object> objects) {
        try {
            if (ocrClient == null || objects == null || objects.isEmpty()) return null;
            List<List<Geom.Point>> snapshot = snapshotStrokePointsLocked(objects, 0);
            if (snapshot.isEmpty()) return null;
            OcrPrefetchPolicy.Signature sig = OcrPrefetchPolicy.Signature.of(
                    OcrPrefetchPolicy.SELECTION_BASELINE, snapshot);
            long gen = ocrPrefetchPolicy.tryBeginImmediate(sig);
            if (gen <= 0L) return null;
            if (pendingOcrPrefetchTask != null && mainHandler != null) {
                mainHandler.removeCallbacks(pendingOcrPrefetchTask);
                pendingOcrPrefetchTask = null;
            }
            ocrPrefetchGeneration = gen;
            ocrClient.ensureBound();
            return new OcrPrefetchRequest(ocrClient, snapshot, gen, sig, "selection");
        } catch (Throwable t) {
            logT("selection ocr prefetch", t);
            return null;
        }
    }

    private static void performSelectionConversionLocked(ArrayList<Object> pages,
            ArrayList<Object> selected, String typeName, String mode) throws Exception {
        if (modifying) {
            log("selection: action ignored (modifying)");
            return;
        }
        cancelOcrPrefetchLocked();
        if (!conversionSettings.conversionAllowed()) {
            log("selection: action rejected reason=master-off");
            return;
        }
        ensureEnvironmentLocked();
        if (!bridgeReady || appCtx == null) {
            log("selection: action rejected reason=not-ready");
            return;
        }
        SelectionPages.Result pageNorm = SelectionPages.normalize(
                pages, selected.size(), PAGE_KEY_OF, selected, PAGE_OBJECTS_OF,
                PAGE_OBJECT_KEY_OF);
        if ("invalid-page-object".equals(pageNorm.error)
                || "page-object-mismatch".equals(pageNorm.error)) {
            log("selection: action rejected reason=" + pageNorm.error + " mode=" + mode
                    + " type=" + typeName + " rawPages=" + pageNorm.rawCount
                    + " pagesDistinct=" + pageNorm.distinctCount
                    + " selected=" + selected.size());
            return;
        }
        ArrayList<Object> normalizedPages = pageNorm.distinctPages;
        Object pageObj = normalizedPages.size() == 1 ? normalizedPages.get(0) : null;
        String id = pageObj == null ? null : pageIdOf(pageObj);
        int handle = pageObj == null ? 0 : pageRuntimeHandleOf(pageObj);
        int activeHandle = pageRuntimeHandleOf(page);
        int strokeCount = 0;
        for (Object o : selected) {
            if (SamsungBridge.isStroke(o)) strokeCount++;
        }
        List<?> live = null;
        boolean liveReadFailed = false;
        String liveReadError = "";
        if (pageObj != null) {
            try {
                live = readPageObjectListLocked(pageObj);
            } catch (Throwable t) {
                liveReadFailed = true;
                liveReadError = FaultLogPolicy.safeExceptionName(t);
                log("selection: getObjectList failed err=" + liveReadError);
            }
        }
        SelectionBinding.Result binding = SelectionBinding.resolve(
                selected, live, SELECTION_KEY_OF);
        boolean allLive = binding.allLive;
        int distinct = binding.distinctResolved;
        boolean trackedActive = pageObj != null && (pageObj == page
                || pageTracker.matchesActivePage(pageObj, id, handle)
                || (handle > 0 && activeHandle > 0 && handle == activeHandle)
                || (id != null && id.equals(lastPageId)));
        // In two-page display the user may select on the second visible page,
        // not the module's last tracked page. Accept it only when the page is
        // valid (not closed/stale) AND every selected object is proven live on
        // that same page; true cross-page selections are already rejected by
        // the normalized distinct page count and SelectionBinding.
        boolean liveSameSpreadPage = pageObj != null && pageIsValid(pageObj) && allLive
                && binding.liveObjects.size() == selected.size();
        boolean sameActive = trackedActive || liveSameSpreadPage;
        SelectionPolicy.Observation obs = new SelectionPolicy.Observation(
                mode, typeName, pageNorm.distinctCount, selected.size(), strokeCount,
                sameActive, allLive, distinct, liveReadFailed);
        String rejected = SelectionPolicy.check(obs);
        if (rejected != null) {
            String extra = "";
            if ("contains-non-stroke".equals(rejected)) {
                extra = " nonStrokeClasses=" + nonStrokeClassSummary(selected);
            } else if ("page-object-list-failed".equals(rejected)) {
                extra = " err=" + liveReadError;
            }
            log("selection: action rejected reason=" + rejected + " mode=" + mode
                    + " type=" + typeName + " pages=" + pages.size()
                    + " pagesDistinct=" + pageNorm.distinctCount
                    + " selected=" + selected.size() + " strokes=" + strokeCount
                    + " sameActive=" + sameActive + " allLive=" + allLive
                    + " distinct=" + distinct + extra);
            return;
        }
        ArrayList<Object> liveSelected = new ArrayList<Object>(selected.size());
        for (Object o : binding.liveObjects) {
            if (o == null) {
                log("selection: action rejected reason=object-not-on-live-page mode=" + mode
                        + " type=" + typeName);
                return;
            }
            liveSelected.add(o);
        }
        ensureGlyphsLocked();
        page = pageObj;
        refreshLastListForceLocked();
        if (!pageTracker.matchesActivePage(pageObj, id, handle)) {
            int preCount = livePageCountLocked();
            PageTracker.Decision switched = pageTracker.forceBaseline(
                    pageObj, id, handle, preCount, "selection-" + mode + "-switch");
            autoBaseline = switched.baseline;
            lastSeenSize = switched.lastSeen;
            if (id != null || switched.pageChanged) lastPageId = id;
            if (switched.pageChanged) {
                cancelPendingLocked();
                clearPendingAddedLocked();
            }
            pageTypography.ensureGroup(switched.groupId);
            if (switched.clearUndo && !undoStack.isEmpty()) {
                undoStack.clear();
                log("selection: page group changed; cleared in-memory undo");
            }
        } else if (id != null) {
            lastPageId = id;
        }
        cancelPendingLocked();
        clearPendingAddedLocked();
        // Split selected strokes into spatial rows so multi-row and text/mixed
        // selections can run PP-OCRv5 + MacBERT4CSC + jieba rescoring off the
        // main UI thread with full per-row timeout budgets (zero 200ms batch
        // starvation and zero UI-thread ANR risk). Compact standalone 2D math
        // expressions stay on the direct synchronous whole-group path.
        if (shouldRunAsyncSelectionRefineLocked(liveSelected)) {
            SelectionAsyncTask asyncTask = prepareSelectionAsyncTaskLocked(
                    pageObj, liveSelected, typeName, mode);
            if (asyncTask != null) {
                dispatchSelectionAsyncRefine(asyncTask);
                return;
            }
        }
        commitSelectionConversionLocked(liveSelected, mode, typeName, null);
    }

    private static final class SelectionAsyncTask {
        final long generation;
        final Object pageObj;
        final ArrayList<Object> selected;
        final String typeName;
        final String mode;
        final ArrayList<SelectionAsyncCoordinator.RowWork<Object>> rows;
        final List<String> initialPageTerms;
        final OcrTextRefiner<Object> refiner;

        SelectionAsyncTask(long generation, Object pageObj, ArrayList<Object> selected,
                String typeName, String mode,
                ArrayList<SelectionAsyncCoordinator.RowWork<Object>> rows,
                List<String> initialPageTerms, OcrTextRefiner<Object> refiner) {
            this.generation = generation;
            this.pageObj = pageObj;
            this.selected = selected;
            this.typeName = typeName;
            this.mode = mode;
            this.rows = rows;
            this.initialPageTerms = initialPageTerms;
            this.refiner = refiner;
        }
    }

    private static final Runnable SELECTION_ASYNC_DRAIN = new Runnable() {
        @Override public void run() {
            while (true) {
                SelectionAsyncTask task = latestSelectionAsyncSlot.getAndSet(null);
                if (task == null) return;
                runSelectionAsyncRefine(task);
            }
        }
    };

    private static ThreadPoolExecutor getSelectionRefineExecutor() {
        synchronized (selectionRefineExecLock) {
            if (selectionRefineExecutor == null) {
                ThreadFactory factory = new ThreadFactory() {
                    @Override public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "FangSongSelRefine");
                        t.setDaemon(true);
                        return t;
                    }
                };
                ThreadPoolExecutor exec = new ThreadPoolExecutor(
                        1, 1, 60L, TimeUnit.SECONDS,
                        new ArrayBlockingQueue<Runnable>(1),
                        factory,
                        new ThreadPoolExecutor.DiscardPolicy());
                exec.allowCoreThreadTimeOut(true);
                selectionRefineExecutor = exec;
            }
            return selectionRefineExecutor;
        }
    }

    private static final Geom.BoxOf<Object> STROKE_BOX_OF = new Geom.BoxOf<Object>() {
        @Override public Geom.Box boxOf(Object o) {
            List<Geom.Point> pts = SamsungBridge.points(o);
            if (Geom.shapeOf(pts) == null) return null;
            try {
                return Geom.bbox(pts);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    };

    @SuppressWarnings("unchecked")
    private static boolean shouldRunAsyncSelectionRefineLocked(List<Object> liveSelected) {
        if (ocrClient == null || !(ocrRefiner instanceof OcrTextRefiner)) return false;
        if (liveSelected == null || liveSelected.isEmpty()) return false;
        ArrayList<List<Geom.Point>> allPts = new ArrayList<List<Geom.Point>>(liveSelected.size());
        for (Object o : liveSelected) {
            if (!SamsungBridge.isStroke(o)) continue;
            List<Geom.Point> pts = SamsungBridge.points(o);
            if (Geom.shapeOf(pts) != null) allPts.add(pts);
        }
        if (allPts.isEmpty()) return false;
        int rows = SelectionMath.spatialRows(allPts);
        // Compact standalone 2D math groups (<= 64 strokes, <= 2 rows, strong
        // bound math geometry) stay on the synchronous whole-group HME path so
        // limits/fractions can be evaluated as one 2D expression without
        // splitting across rows.
        if (allPts.size() <= SelectionMath.MAX_WHOLE_STROKES && rows <= 2) {
            SelectionMath.Structure probe = SelectionMath.analyze(allPts);
            if (SelectionMath.hasMathContext(allPts) && probe.strong && probe.boundCount >= 2) {
                return false;
            }
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static SelectionAsyncTask prepareSelectionAsyncTaskLocked(Object pageObj,
            ArrayList<Object> liveSelected, String typeName, String mode) {
        try {
            List<List<Object>> spatialRows = Geom.splitSpatialGroups(liveSelected, STROKE_BOX_OF);
            if (spatialRows.isEmpty()) return null;
            ArrayList<SelectionAsyncCoordinator.RowWork<Object>> rowWorks =
                    new ArrayList<SelectionAsyncCoordinator.RowWork<Object>>(spatialRows.size());
            for (int r = 0; r < spatialRows.size(); r++) {
                List<Object> row = spatialRows.get(r);
                ArrayList<Object> valid = new ArrayList<Object>(row.size());
                ArrayList<List<Geom.Point>> ptsList = new ArrayList<List<Geom.Point>>(row.size());
                for (Object o : row) {
                    if (!SamsungBridge.isStroke(o)) continue;
                    List<Geom.Point> pts = SamsungBridge.points(o);
                    if (Geom.shapeOf(pts) == null) continue;
                    valid.add(o);
                    ptsList.add(Collections.unmodifiableList(pts));
                }
                Converter.Recognition rawRec = null;
                if (!valid.isEmpty()) {
                    try {
                        // Run Samsung HWR per row on UI thread (preserving native
                        // thread affinity); PP-OCRv5 + MacBERT4CSC run off-thread.
                        rawRec = recognizeStrokes(valid, false);
                    } catch (Throwable t) {
                        log("selection: async-phase1 row=" + r + " hwr err="
                                + FaultLogPolicy.safeExceptionName(t));
                    }
                }
                rowWorks.add(new SelectionAsyncCoordinator.RowWork<Object>(
                        r, valid, ptsList, rawRec));
            }
            List<String> initialTerms = pageSemanticContext.userDictionaryWords(
                    pageTracker.currentGroupId());
            long gen = selectionAsyncCoordinator.begin();
            ocrClient.ensureBound();
            if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
            log("selection: async refine dispatched gen=" + gen
                    + " rows=" + rowWorks.size()
                    + " selected=" + liveSelected.size() + " mode=" + mode);
            return new SelectionAsyncTask(gen, pageObj, liveSelected, typeName, mode,
                    rowWorks, initialTerms, (OcrTextRefiner<Object>) ocrRefiner);
        } catch (Throwable t) {
            logT("selection async prepare", t);
            return null;
        }
    }

    private static void dispatchSelectionAsyncRefine(SelectionAsyncTask task) {
        if (task == null) return;
        latestSelectionAsyncSlot.set(task);
        try {
            getSelectionRefineExecutor().execute(SELECTION_ASYNC_DRAIN);
        } catch (Throwable t) {
            selectionAsyncCoordinator.invalidate();
            logT("selection async dispatch", t);
        }
    }

    private static void runSelectionAsyncRefine(final SelectionAsyncTask task) {
        if (task == null || !selectionAsyncCoordinator.isCurrent(task.generation)) return;
        final SelectionAsyncCoordinator.BatchResult<Object> batch =
                selectionAsyncCoordinator.refineBatch(
                        task.generation,
                        task.rows,
                        task.initialPageTerms,
                        new SelectionAsyncCoordinator.RowRefiner<Object>() {
                            @Override public Converter.Recognition refineRow(
                                    SelectionAsyncCoordinator.RowWork<Object> row,
                                    List<String> rollingPageTerms) {
                                return task.refiner.refine(
                                        row.strokes, row.points, row.rawHwr, rollingPageTerms);
                            }
                        });
        if (batch == null || !selectionAsyncCoordinator.isCurrent(task.generation)) {
            log("selection: async refine canceled gen=" + task.generation);
            return;
        }
        log("selection: async refine done gen=" + task.generation
                + " rows=" + batch.rows.size()
                + " refined=" + batch.refinedCount
                + " ms=" + batch.elapsedMs);
        Handler h = mainHandler != null ? mainHandler : new Handler(Looper.getMainLooper());
        h.post(new Runnable() {
            @Override public void run() {
                synchronized (lock) {
                    try {
                        commitAsyncSelectionLocked(task, batch);
                    } catch (Throwable t) {
                        logT("selection async commit", t);
                    }
                }
            }
        });
    }

    private static void commitAsyncSelectionLocked(SelectionAsyncTask task,
            SelectionAsyncCoordinator.BatchResult<Object> batch) throws Exception {
        if (task == null || batch == null
                || !selectionAsyncCoordinator.isCurrent(task.generation)) {
            log("selection: async commit skipped (stale-gen)");
            return;
        }
        if (modifying) {
            log("selection: async commit skipped (modifying)");
            return;
        }
        if (!conversionSettings.conversionAllowed() || !bridgeReady
                || !SelectionMode.isAreaMode(selectionMode)
                || !task.mode.equals(selectionMode)) {
            log("selection: async commit skipped (mode-changed)");
            return;
        }
        if (task.pageObj == null || !pageIsValid(task.pageObj)) {
            log("selection: async commit skipped (page-closed)");
            return;
        }
        List<?> liveNow;
        try {
            liveNow = readPageObjectListLocked(task.pageObj);
        } catch (Throwable t) {
            log("selection: async commit skipped (live-read-failed err="
                    + FaultLogPolicy.safeExceptionName(t) + ")");
            return;
        }
        SelectionBinding.Result rebind = SelectionBinding.resolve(
                task.selected, liveNow, SELECTION_KEY_OF);
        if (!rebind.allLive || rebind.distinctResolved != task.selected.size()
                || rebind.liveObjects.size() != task.selected.size()) {
            log("selection: async commit skipped (stale-live-strokes allLive="
                    + rebind.allLive + " distinct=" + rebind.distinctResolved
                    + "/" + task.selected.size() + ")");
            return;
        }
        IdentityHashMap<Object, Object> oldToLive =
                new IdentityHashMap<Object, Object>(task.selected.size());
        ArrayList<Object> liveSelected = new ArrayList<Object>(task.selected.size());
        for (int i = 0; i < task.selected.size(); i++) {
            Object liveObj = rebind.liveObjects.get(i);
            if (liveObj == null) {
                log("selection: async commit skipped (null-live-object)");
                return;
            }
            oldToLive.put(task.selected.get(i), liveObj);
            liveSelected.add(liveObj);
        }
        ArrayList<SelectionRecognitionContext<Object>> preRefined =
                new ArrayList<SelectionRecognitionContext<Object>>(batch.rows.size());
        for (int r = 0; r < batch.rows.size(); r++) {
            SelectionAsyncCoordinator.RowOutcome<Object> ro = batch.rows.get(r);
            ArrayList<Object> liveRowStrokes = new ArrayList<Object>(ro.strokes.size());
            boolean rowOk = true;
            for (int k = 0; k < ro.strokes.size(); k++) {
                Object mapped = oldToLive.get(ro.strokes.get(k));
                if (mapped == null) { rowOk = false; break; }
                liveRowStrokes.add(mapped);
            }
            if (rowOk && !liveRowStrokes.isEmpty()) {
                preRefined.add(new SelectionRecognitionContext<Object>(
                        liveRowStrokes, ro.points, null, null,
                        ro.rawHwr, true, ro.refined, true));
            }
        }
        page = task.pageObj;
        commitSelectionConversionLocked(liveSelected, task.mode, task.typeName, preRefined);
    }

    private static void commitSelectionConversionLocked(ArrayList<Object> liveSelected,
            String mode, String typeName,
            ArrayList<SelectionRecognitionContext<Object>> preRefinedRows) throws Exception {
        modifying = true;
        boolean useMainThreadBatch = preRefinedRows == null && ocrClient != null;
        selectionPreRefinedRows = preRefinedRows;
        if (useMainThreadBatch) ocrClient.beginMainThreadBatch();
        try {
            SelectionBatch.Result<Object> result = convertSelectionLocked(liveSelected, mode);
            if (result.ok && result.removed == 0 && result.added == 0 && result.kept > 0) {
                log("selection: action kept math structure mode=" + mode + " type=" + typeName
                        + " selected=" + liveSelected.size() + " keptMathStrokes=" + result.kept
                        + " (no ink changed)");
                refreshLastListForceLocked();
                int keptCount = livePageCountLocked();
                autoBaseline = keptCount;
                lastSeenSize = keptCount;
                clearPendingAddedLocked();
                cancelPendingLocked();
                pageTracker.forceBaseline(page, lastPageId, pageRuntimeHandleOf(page),
                        keptCount, "selection-" + mode + "-protected");
                return;
            }
            if (!result.ok) {
                if (result.rollbackIncomplete) {
                    autoBaseline = -1;
                    lastSeenSize = -1;
                    pageTracker.updateBaseline(-1, -1);
                }
                log("selection: action failed mode=" + mode + " type=" + typeName
                        + " selected=" + liveSelected.size() + " lines=" + result.lines
                        + " reason=" + result.error
                        + " rollbackIncomplete=" + result.rollbackIncomplete);
                return;
            }
            refreshLastListForceLocked();
            int n = livePageCountLocked();
            autoBaseline = n;
            lastSeenSize = n;
            clearPendingAddedLocked();
            cancelPendingLocked();
            pageTracker.forceBaseline(page, lastPageId, pageRuntimeHandleOf(page), n,
                    "selection-" + mode);
            log("selection: action ok mode=" + mode + " type=" + typeName
                    + " selected=" + liveSelected.size() + " lines=" + result.lines
                    + " removed=" + result.removed + " addedStrokes=" + result.added
                    + " keptMathStrokes=" + result.kept
                    + " undoDepth=" + undoStack.size()
                    + " noteUndoable=" + isNoteUndoableLocked(page)
                    + " baseline=" + autoBaseline);
        } finally {
            selectionPreRefinedRows = null;
            if (useMainThreadBatch) ocrClient.endMainThreadBatch();
            modifying = false;
        }
    }

    /** One selection -> spatial lines -> one append-first Replacement transaction. */
    private static SelectionBatch.Result<Object> convertSelectionLocked(
            List<Object> selected, String mode) throws Exception {
        final ArrayList<SamsungBridge.StrokeData> snapshot =
                new ArrayList<SamsungBridge.StrokeData>();
        Replacement.Observer<Object> observer = new Replacement.Observer<Object>() {
            @Override public void beforeRemove(List<Object> originals, List<Object> additions)
                    throws Exception {
                snapshot.clear();
                for (Object o : originals) snapshot.add(SamsungBridge.StrokeData.from(o));
            }
            @Override public void onCommitted(List<Object> originals, List<Object> additions) {
                pushUndo(snapshot, additions);
            }
            @Override public void onRolledBack(List<Object> originals, List<Object> additions,
                    boolean complete) {
                snapshot.clear();
            }
        };
        selectionGroupIsMath = false;
        selectionGroupHasMath = false;
        selectionGroupIsText = false;
        selectionGroupRecognitionContext = null;
        selectionPlannedOutcomes.clear();
        selectionFormulaBound = selectionBoundsLocked(selected);
        SelectionBatch.Planner<Object> planner = new SelectionBatch.Planner<Object>() {
            @Override public SelectionBatch.Plan<Object> planLine(List<Object> line)
                    throws Exception {
                // A group already judged one 2D math expression must never be
                // converted as independent per-line formulas.
                return planSelectionLineLocked(line,
                        !selectionGroupIsMath && !selectionGroupHasMath,
                        selectionGroupIsText);
            }

            @Override public SelectionBatch.Plan<Object> planGroup(List<Object> all)
                    throws Exception {
                return planSelectionGroupFormulaLocked(all);
            }
        };
        NoteHistoryScope historyScope = beginNoteHistoryGroupLocked(page);
        SelectionBatch.Result<Object> batchResult = null;
        try {
            batchResult = SelectionBatch.convert(
                    selected, planner, new Geom.BoxOf<Object>() {
            @Override public Geom.Box boxOf(Object o) {
                List<Geom.Point> pts = SamsungBridge.points(o);
                if (Geom.shapeOf(pts) == null) return null;
                try {
                    return Geom.bbox(pts);
                } catch (IllegalArgumentException e) {
                    return null;
                }
            }
        }, PAGE_OPS, observer);
            if (batchResult.ok && batchResult.removed > 0) {
                long gid = pageTracker.currentGroupId();
                for (Converter.Outcome o : selectionPlannedOutcomes) {
                    if (o != null && o.converted && o.text != null && !o.text.isEmpty()) {
                        pageSemanticContext.recordConvertedText(gid, o.text, null, o.extractedTerms);
                    }
                }
            }
            return batchResult;
        } finally {
            finishNoteHistoryGroupLocked(historyScope,
                    batchResult != null && batchResult.ok && batchResult.removed > 0);
            selectionPlannedOutcomes.clear();
            selectionFormulaBound = null;
            selectionGroupRecognitionContext = null;
            selectionGroupIsMath = false;
            selectionGroupHasMath = false;
            selectionGroupIsText = false;
        }
    }

    private static Geom.Box selectionBoundsLocked(List<Object> selected) {
        Geom.Box bound = null;
        for (Object o : selected) {
            if (!SamsungBridge.isStroke(o)) continue;
            List<Geom.Point> pts = SamsungBridge.points(o);
            if (Geom.shapeOf(pts) == null) continue;
            Geom.Box b;
            try {
                b = Geom.bbox(pts);
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (bound == null) bound = b.copy();
            else bound.include(b);
        }
        return bound;
    }

    /**
     * Whole-selection math attempt before spatial line splitting: a limit or
     * fraction spans rows, so HME must see all selected strokes together.
     * Returns null when there is no credible whole-group math evidence.
     */
    private static SelectionBatch.Plan<Object> planSelectionGroupFormulaLocked(
            List<Object> all) throws Exception {
        if (all == null || all.isEmpty()) return null;
        if (selectionPreRefinedRows != null && !selectionPreRefinedRows.isEmpty()) {
            // Already routed through the per-row async OCR+LM pipeline; let
            // each row consume its pre-refined SelectionRecognitionContext.
            selectionGroupIsMath = false;
            selectionGroupHasMath = false;
            selectionGroupIsText = selectionPreRefinedRows.size() <= 1;
            return null;
        }
        ArrayList<Object> valid = new ArrayList<Object>();
        ArrayList<List<Geom.Point>> points = new ArrayList<List<Geom.Point>>();
        for (Object o : all) {
            if (!SamsungBridge.isStroke(o)) continue;
            List<Geom.Point> pts = SamsungBridge.points(o);
            if (Geom.shapeOf(pts) != null) {
                valid.add(o);
                points.add(pts);
            }
        }
        if (points.isEmpty()) return null;
        SelectionMath.Structure probe = SelectionMath.analyze(points);
        // Any math context (bound super/subscript, fraction bar or several
        // stacked pairs) means this selection is one math expression: per-line
        // independent formulas and CJK rewrites of math ink are both forbidden.
        boolean mathContext = SelectionMath.hasMathContext(points);
        boolean strongMath = probe.strong && probe.boundCount >= 2;
        int rows = SelectionMath.spatialRows(points);
        if (mathContext && !strongMath) {
            mathContext = false;
        }
        SelectionRecognitionContext<Object> groupContext = null;
        // Text-first override: a mostly-CJK reading with a small math cluster is
        // a numbered CJK line, not an expression. HME must not rewrite it.
        if (mathContext) {
            String reading = "";
            Converter.Recognition rawRec = null;
            boolean hwrFailed = false;
            String hwrError = "";
            try {
                rawRec = recognizeStrokes(new ArrayList<Object>(valid), rows > 1);
                if (rawRec != null && rawRec.text != null) reading = rawRec.text;
            } catch (Throwable t) {
                hwrFailed = true;
                hwrError = FaultLogPolicy.safeExceptionName(t);
            }
            if (hwrFailed) {
                selectionGroupHasMath = false;
                selectionGroupIsMath = false;
                selectionGroupIsText = false;
                selectionGroupRecognitionContext = null;
                log("selection: group hwr failed err=" + hwrError
                        + " objects=" + points.size()
                        + " rows=" + rows
                        + " bound=" + probe.boundCount);
                return SelectionBatch.Plan.failure("hwr-failed");
            }
            groupContext = new SelectionRecognitionContext<Object>(
                    valid, points, probe, Boolean.TRUE, rawRec, true, null, false);
            selectionGroupRecognitionContext = groupContext;
            boolean textDominant = SelectionMath.textDominantReading(
                    reading, points, probe.protect);
            boolean singleRowText = SelectionMath.singleRowTextLine(reading, points);
            // One bounded line per decision: the object count lets the device
            // log be matched to the intended selection (a scrolled page can
            // select fewer strokes), and no recognized text is logged.
            log("selection: group reading decision objects=" + points.size()
                    + " cjkChars=" + SelectionMath.cjkCharCount(reading)
                    + " rows=" + rows
                    + " textDominant=" + textDominant
                    + " singleRowText=" + singleRowText
                    + " bound=" + probe.boundCount);
            if (textDominant || singleRowText) {
                log("selection: group text decision; math context ignored"
                        + " strokes=" + points.size() + " bound=" + probe.boundCount
                        + " reason=" + (singleRowText ? "single-row-text" : "text-dominant"));
                mathContext = false;
            }
        } else {
            selectionGroupRecognitionContext = new SelectionRecognitionContext<Object>(
                    valid, points, probe, Boolean.FALSE, null, false, null, false);
        }
        selectionGroupHasMath = mathContext;
        if (mathContext) {
            Geom.Box cluster = SelectionMath.clusterBox(points, probe.protect);
            log("selection: group math-context strokes=" + points.size()
                    + " bound=" + probe.boundCount + " strong=" + probe.strong
                    + " rows=" + rows
                    + " cluster=" + (cluster == null ? "none"
                            : Math.round(cluster.width()) + "x" + Math.round(cluster.height())));
        }
        if (!mathContext) {
            // Not a 2D math group: let per-line planning convert each row.
            // Only ignore the geometry math mask on single-row text lines; for
            // multi-row selections each split row evaluates its own geometry so
            // formula rows stay protected even when the whole block is mostly CJK.
            selectionGroupIsMath = false;
            selectionGroupIsText = rows <= 1;
            log("selection: group plan text strokes=" + points.size()
                    + " strong=" + probe.strong + " bound=" + probe.boundCount
                    + " rows=" + rows);
            return null;
        }
        // Once a 2D math group is proven, sub-lines must never be converted as
        // independent formulas (even when the whole group is over HME bounds).
        selectionGroupIsMath = true;
        final CollectingPageOps collector = new CollectingPageOps();
        Converter<Object> converter = buildSelectionConverter(collector);
        String previousPen = activeSourcePenName;
        activeSourcePenName = dominantPenName(all);
        Converter.SelectionOutcome<Object> sel;
        SelectionRecognitionContext.Slot<Object> refinedSlot =
                new SelectionRecognitionContext.Slot<Object>();
        try {
            sel = converter.convertSelectionGroup(all, groupContext, refinedSlot);
        } finally {
            activeSourcePenName = previousPen;
        }
        if (refinedSlot.value != null) {
            selectionGroupRecognitionContext = refinedSlot.value;
        }
        if (sel == null) {
            selectionGroupIsMath = false;
            selectionGroupHasMath = false;
            log("selection: group plan unavailable strokes=" + points.size());
            return null;
        }
        if (sel.outcome != null && sel.outcome.converted
                && !collector.removed.isEmpty() && !collector.added.isEmpty()) {
            // Coverage: cluster strokes replaced, separated neighbour ink kept.
            int covered = collector.removed.size() + sel.kept.size();
            log("selection: group coverage removed=" + collector.removed.size()
                    + " added=" + collector.added.size()
                    + " kept=" + sel.kept.size()
                    + " total=" + points.size() + " covered=" + covered);
            for (Object o : collector.removed) {
                if (!SamsungBridge.isStroke(o)) {
                    return SelectionBatch.Plan.failure("group-non-stroke-original");
                }
            }
            for (Object o : collector.added) {
                if (!SamsungBridge.isStroke(o)) {
                    return SelectionBatch.Plan.failure("group-non-stroke-addition");
                }
            }
            log("selection: group plan mode=" + sel.mode
                    + " strokes=" + points.size()
                    + " removed=" + collector.removed.size()
                    + " addedStrokes=" + collector.added.size()
                    + " kept=" + sel.kept.size()
                    + " latexLen=" + (sel.outcome.text == null ? 0 : sel.outcome.text.length()));
            return SelectionBatch.Plan.success(sel.outcome.text, collector.removed,
                    collector.added, sel.kept);
        }
        // Strong 2D math group that could not be converted as a whole: keep the
        // entire group. Per-line independent formulas must never be committed
        // for a group that was recognised as one expression.
        log("selection: group plan keep-whole mode=" + sel.mode
                + " strokes=" + points.size()
                + " bound=" + probe.boundCount
                + " rows=" + SelectionMath.spatialRows(points)
                + " reason=" + (sel.outcome == null ? "null" : sel.outcome.error));
        return SelectionBatch.Plan.success("", null, null, new ArrayList<Object>(all));
    }

    /** Builds the explicit-selection Converter writing into a collecting page. */
    private static Converter<Object> buildSelectionConverter(CollectingPageOps collector) {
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
                return SamsungBridge.penSize(stroke);
            }
            @Override public String penName(Object stroke) {
                return SamsungBridge.penName(stroke);
            }
        };
        Converter.GlyphFactory<Object> factory = new Converter.GlyphFactory<Object>() {
            @Override public boolean hasGlyph(char ch) {
                return glyphs != null && glyphs.hasGlyph(ch);
            }
            @Override public List<StrokeSpec> render(char ch, Geom.Box cell, int color)
                    throws Exception {
                return render(ch, cell, color, -1f);
            }
            @Override public List<StrokeSpec> render(char ch, Geom.Box cell, int color, float penSize)
                    throws Exception {
                if (glyphs == null) throw new IllegalStateException("glyph repository not loaded");
                return renderGlyphLocked(ch, cell, color, penSize);
            }
            @Override public Object create(StrokeSpec spec) throws Exception {
                return SamsungBridge.createStroke(spec);
            }
        };
        Converter.Recognizer<Object> recognizerAdapter = new Converter.Recognizer<Object>() {
            @Override public Converter.Recognition recognize(List<Object> strokes)
                    throws Exception {
                return recognizeStrokes(strokes);
            }
        };
        Converter.FormulaFactory<Object> formulaFactory = new Converter.FormulaFactory<Object>() {
            @Override public String recognizeLatex(List<Object> strokes) throws Exception {
                return recognizeLatexLocked(strokes);
            }
            @Override public List<Object> buildObjects(String latex, Geom.Box box, int color)
                    throws Exception {
                return buildFormulaObjectsLocked(latex, box, color);
            }
        };
        Converter.Diagnostics diagnostics = new Converter.Diagnostics() {
            @Override public void onFormulaFailure(String stage, Throwable cause) {
                logFormulaFailure(stage, cause);
            }
        };
        // Explicit selection conversion honours the same safety gates for
        // CJK/formula/mixed runs regardless of the auto-conversion toggles.
        Converter<Object> converter = new Converter<Object>(
                recognizerAdapter, factory, collector, adapter, null,
                formulaFactory, diagnostics, true, true,
                pageTypography, OBJECT_KEY_OF, ocrRefiner);
        converter.setDecisionSink(new Converter.DecisionSink() {
            @Override public void onSelectionDecision(String scope, int cjkChars,
                    int cjkMapped, boolean textEvidence, boolean singleRowText) {
                log("selection: " + scope + " decision cjkChars=" + cjkChars
                        + " cjkMapped=" + cjkMapped
                        + " textEvidence=" + textEvidence
                        + " singleRowText=" + singleRowText);
            }
            @Override public void onCjkSplit(int outside, int inside, int mapped) {
                log("selection: group cjk split outside=" + outside
                        + " inside=" + inside + " mapped=" + mapped);
            }
            @Override public void onCleanLine(int annotations, int replaced, int keptChars,
                    String reason) {
                log("selection: line annotation-excluded annotations=" + annotations
                        + " removed=" + replaced + " keptChars=" + keptChars
                        + " reason=" + reason);
            }
            @Override public void onFormulaDecision(String scope, boolean accepted,
                    String reason) {
                log("selection: formula decision scope=" + scope
                        + " accepted=" + accepted
                        + " reason=" + (reason == null || reason.isEmpty() ? "none" : reason));
            }
        });
        return converter;
    }

    /** Plans one selected line on a collecting page (no real page mutation). */
    private static SelectionBatch.Plan<Object> planSelectionLineLocked(List<Object> line)
            throws Exception {
        return planSelectionLineLocked(line, true, false);
    }

    private static SelectionBatch.Plan<Object> planSelectionLineLocked(List<Object> line,
            boolean allowFormula) throws Exception {
        return planSelectionLineLocked(line, allowFormula, false);
    }

    private static SelectionBatch.Plan<Object> planSelectionLineLocked(List<Object> line,
            boolean allowFormula, boolean ignoreMathMask) throws Exception {
        final CollectingPageOps collector = new CollectingPageOps();
        Converter<Object> converter = buildSelectionConverter(collector);
        // Explicit selection: whole-group math first (keeps 2D structure), then
        // proven CJK text runs with math structure protected. Never flatten a
        // math block into the wrong HWR CJK reading.
        String previousPen = activeSourcePenName;
        activeSourcePenName = dominantPenName(line);
        SelectionRecognitionContext<Object> prevGroupCtx = selectionGroupRecognitionContext;
        if (selectionPreRefinedRows != null) {
            for (int i = 0; i < selectionPreRefinedRows.size(); i++) {
                SelectionRecognitionContext<Object> candidate = selectionPreRefinedRows.get(i);
                if (candidate != null && candidate.matchesStrokes(line)) {
                    selectionGroupRecognitionContext = candidate;
                    break;
                }
            }
        }
        Converter.SelectionOutcome<Object> sel;
        try {
            sel = converter.convertSelectionLine(
                    line, allowFormula, ignoreMathMask, selectionGroupRecognitionContext);
        } finally {
            selectionGroupRecognitionContext = prevGroupCtx;
            activeSourcePenName = previousPen;
        }
        Converter.Outcome outcome = sel == null ? null : sel.outcome;
        if (outcome == null || !outcome.converted) {
            ArrayList<Object> protectedStrokes = new ArrayList<Object>();
            if (sel != null && sel.kept != null) {
                for (Object o : sel.kept) if (SamsungBridge.isStroke(o)) protectedStrokes.add(o);
            }
            int usable = 0;
            for (Object o : line) {
                if (Geom.shapeOf(SamsungBridge.points(o)) != null) usable++;
            }
            if (!protectedStrokes.isEmpty() && protectedStrokes.size() == usable) {
                // Whole line is math structure with no trustworthy text: keep it.
                log("selection: line plan mode=" + sel.mode + " kept="
                        + protectedStrokes.size() + " (whole line protected)");
                return SelectionBatch.Plan.success("", null, null, protectedStrokes);
            }
            log("selection: line plan mode=" + (sel == null ? "" : sel.mode)
                    + " total=" + line.size() + " removed=0 added=0"
                    + " kept=" + (sel == null ? 0 : sel.kept.size())
                    + " reason=" + (outcome == null ? "null-outcome" : outcome.error));
            return SelectionBatch.Plan.failure(
                    outcome == null ? "null-outcome"
                            : (sel.mode.isEmpty() ? "" : sel.mode + ":") + outcome);
        }
        if (collector.removed.isEmpty() || collector.added.isEmpty()) {
            log("selection: line plan mode=" + sel.mode
                    + " total=" + line.size() + " removed=0 added=0"
                    + " kept=" + sel.kept.size() + " reason=empty-plan");
            return SelectionBatch.Plan.failure("empty-plan");
        }
        // Diagnostics only: counts and coverage, never user text.
        log("selection: line plan mode=" + sel.mode
                + " total=" + line.size()
                + " removed=" + collector.removed.size()
                + " added=" + collector.added.size()
                + " kept=" + sel.kept.size()
                + " covered=" + (collector.removed.size() + sel.kept.size()));
        for (Object o : collector.removed) {
            if (!SamsungBridge.isStroke(o)) {
                return SelectionBatch.Plan.failure("non-stroke-original");
            }
        }
        for (Object o : collector.added) {
            if (!SamsungBridge.isStroke(o)) {
                return SelectionBatch.Plan.failure("non-stroke-addition");
            }
        }
        ArrayList<Object> kept = new ArrayList<Object>();
        if (sel.kept != null) {
            for (Object o : sel.kept) {
                if (o == null) continue;
                if (SamsungBridge.isStroke(o)) kept.add(o);
            }
        }
        selectionPlannedOutcomes.add(outcome);
        return SelectionBatch.Plan.success(outcome.text, collector.removed,
                collector.added, kept);
    }

    private static final class CollectingPageOps implements Replacement.PageOps<Object> {
        final ArrayList<Object> added = new ArrayList<Object>();
        final ArrayList<Object> removed = new ArrayList<Object>();
        @Override public boolean append(Object obj) {
            if (obj == null) return false;
            added.add(obj);
            return true;
        }
        @Override public boolean remove(Object obj) {
            if (obj == null) return false;
            removed.add(obj);
            return true;
        }
    }

    private static boolean toolbarUnavailableLogged = false;

    private static void pushUndo(ArrayList<SamsungBridge.StrokeData> snapshot, List<Object> additions) {
        if (snapshot == null || snapshot.isEmpty() || additions == null || additions.isEmpty()) return;
        undoStack.add(new UndoEntry(new ArrayList<SamsungBridge.StrokeData>(snapshot),
                additions, lastPageId, pageTracker.currentGroupId()));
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
    /**
     * Bounded class-name-only summary for a rejected non-stroke selection.
     * Never reads object content/geometry and never unwraps containers: the
     * installed Notes public page API exposes container getObjectList but no
     * safe transaction/undo model for replacing child strokes in place, so
     * real text/image/container objects stay untouched.
     */
    private static String nonStrokeClassSummary(List<?> selected) {
        if (selected == null || selected.isEmpty()) return "none";
        LinkedHashSet<String> names = new LinkedHashSet<String>();
        for (Object o : selected) {
            if (o == null || SamsungBridge.isStroke(o)) continue;
            String raw = o.getClass().getName();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < raw.length() && sb.length() < 96; i++) {
                char c = raw.charAt(i);
                if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                        || (c >= '0' && c <= '9') || c == '.' || c == '$' || c == '_') {
                    sb.append(c);
                }
            }
            if (sb.length() > 0) names.add(sb.toString());
            if (names.size() >= 4) break;
        }
        if (names.isEmpty()) return "none";
        StringBuilder out = new StringBuilder();
        for (String name : names) {
            if (out.length() > 0) out.append(',');
            out.append(name);
        }
        return out.toString();
    }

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
        ArrayList<Float> penSizes = new ArrayList<Float>();
        for (Object o : strokes) {
            if (!SamsungBridge.isStroke(o)) continue;
            PointF[] pts = (PointF[]) SamsungBridge.strokeClass().getMethod("getPoints").invoke(o);
            if (pts == null || pts.length == 0) continue;
            ArrayList<PointF> one = new ArrayList<PointF>(pts.length);
            for (PointF p : pts) one.add(new PointF(p.x, p.y));
            paths.add(one);
            float ps = SamsungBridge.penSize(o);
            if (Geom.finite(ps) && ps > 0f) penSizes.add(ps);
        }
        if (paths.isEmpty()) return "";
        lastFormulaPenSize = FormulaTracer.clampPenSize(
                Geom.median(penSizes, FormulaTracer.DEFAULT_PEN_SIZE));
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

    /**
     * Renders the HME LaTeX with the Samsung renderer, then converts the
     * rendered ink bitmap into real InkPen2 strokes (FormulaTracer skeleton
     * polylines -> StrokeSpec -> SamsungBridge.createStroke). No bitmap/image
     * object is ever inserted into the page; every generated object is an
     * ordinary SpenObjectStroke that goes through the same Replacement / undo
     * transaction as generated Chinese strokes.
     */
    private static String safeCategoryToken(String raw) {
        if (raw == null) return "error";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length() && sb.length() < 32; i++) {
            char c = raw.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_') {
                sb.append(c);
            }
        }
        return sb.length() == 0 ? "error" : sb.toString();
    }

    private static byte[] extractFormulaMask(Bitmap bitmap, int bw, int bh) {
        int[] pixels = new int[bw * bh];
        bitmap.getPixels(pixels, 0, bw, 0, 0, bw, bh);
        byte[] mask = new byte[bw * bh];
        int ink = 0;
        for (int i = 0; i < pixels.length; i++) {
            if ((pixels[i] >>> 24) >= 32) {
                mask[i] = 1;
                ink++;
            }
        }
        if (ink == 0) throw new IllegalStateException("formula bitmap has no ink");
        return mask;
    }

    private static List<Object> buildFormulaObjectsLocked(String latex, Geom.Box box, int color)
            throws Exception {
        // Use Samsung's actual LaTeX renderer for the visual result. Its
        // transparent bitmap is immediately thinned and converted to ordinary
        // InkPen2 strokes, so Notes receives editable stroke objects rather
        // than a bitmap while the appearance stays typeset.
        Bitmap bitmap = renderFormulaBitmapLocked(latex, color, box);
        try {
            int bw = bitmap.getWidth();
            int bh = bitmap.getHeight();
            if (bw <= 0 || bh <= 0 || bw > FormulaTracer.MAX_WIDTH
                    || bh > FormulaTracer.MAX_HEIGHT
                    || (long) bw * bh > FormulaTracer.MAX_PIXELS) {
                throw new IllegalStateException("formula bitmap over trace limit "
                        + bw + "x" + bh);
            }
            Geom.Box target;
            if (selectionFormulaBound != null) {
                // Explicit selection: keep generated formula ink inside the
                // selection's own bounding box so neighbouring page ink can
                // never be covered by a wide formula.
                target = com.ruisui.fangsong.core.FormulaPlacement.fitWithin(
                        bw, bh, box, selectionFormulaBound,
                        com.ruisui.fangsong.core.FormulaPlacement.maxWidthFor(box),
                        com.ruisui.fangsong.core.FormulaPlacement.MAX_HEIGHT);
            } else {
                target = com.ruisui.fangsong.core.FormulaPlacement.fit(
                        bw, bh, box,
                        com.ruisui.fangsong.core.FormulaPlacement.maxWidthFor(box),
                        com.ruisui.fangsong.core.FormulaPlacement.MAX_HEIGHT);
            }
            if (target == null) throw new IllegalStateException("unsafe formula placement");
            byte[] mask = extractFormulaMask(bitmap, bw, bh);
            if (!bitmap.isRecycled()) {
                bitmap.recycle();
            }
            bitmap = null;
            float penSize = FormulaTracer.clampPenSize(lastFormulaPenSize);
            List<StrokeSpec> specs = FormulaTracer.toStrokeSpecs(
                    FormulaTracer.traceMask(mask, bw, bh), bw, bh, target, color, penSize);
            mask = null;
            ArrayList<Object> out = new ArrayList<Object>(specs.size());
            int points = 0;
            for (StrokeSpec spec : specs) {
                Object stroke = SamsungBridge.createStroke(spec);
                if (!SamsungBridge.isStroke(stroke)) {
                    throw new IllegalStateException("formula object is not a stroke");
                }
                out.add(stroke);
                points += spec.xs.length;
            }
            if (out.isEmpty()) throw new IllegalStateException("formula produced no strokes");
            log("formula: vector strokes=" + out.size() + " points=" + points
                    + " penSize=" + penSize + " path=latex-trace"
                    + " place ink=" + Math.round(box.width()) + "x" + Math.round(box.height())
                    + " target=" + Math.round(target.width()) + "x" + Math.round(target.height())
                    + " bitmap=" + bw + "x" + bh);
            return out;
        } finally {
            if (bitmap != null && !bitmap.isRecycled()) {
                try { bitmap.recycle(); } catch (Throwable ignored) {}
            }
        }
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
        Bitmap bitmap = null;
        boolean handedOff = false;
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
            bitmap = Bitmap.createBitmap(s.getWidth() + pad * 2,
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
            handedOff = true;
            return bitmap;
        } finally {
            if (!handedOff && bitmap != null && !bitmap.isRecycled()) {
                try { bitmap.recycle(); } catch (Throwable ignored) {}
            }
            if (renderer != null) {
                try { rendererClass.getMethod("close").invoke(renderer); } catch (Throwable ignored) {}
            }
        }
    }

    private static Object getRecognizerLocked() throws Exception {
        if (recognizer != null) return recognizer;
        if (appCtx == null) throw new IllegalStateException("no application context");
        return initRecognizerLocked(!recognizerPrimaryFallbackDone);
    }

    private static Object initRecognizerLocked(boolean tryV10) throws Exception {
        String primaryName = tryV10
                ? "com.samsung.android.sdk.pen.recogengine.SpenTextRecognizer"
                : "com.samsung.android.sdk.pen.recogengine.SpenHwrTextRecognizer";
        Object rec = null;
        try {
            Class<?> rc = Class.forName(primaryName, false, hostCl);
            rec = instantiateRecognizerLocked(rc, appCtx);
            String ver = tryV10 ? readRecognizerVersion(rc, rec) : "legacy";
            boolean langOk = configureRecognizerLanguage(rc, rec);
            if (!langOk && tryV10) {
                throw new IllegalStateException("SpenTextRecognizer setLanguage failed");
            }
            configureRecognizerTypePlain(rc, rec);
            configureRecognizerStrokeMode(rc, rec);
            resolveRecognitionModes(rc);
            if (recSetRecognitionMode != null && recModeSingleLine != null) {
                try {
                    recSetRecognitionMode.invoke(rec, recModeSingleLine);
                } catch (Throwable modeErr) {
                    log("recog: initial setRecognitionMode(SINGLE_LINE) failed: "
                            + FaultLogPolicy.safeExceptionName(modeErr));
                }
            }
            recSetUserDictionary = findOptionalMethod(rc, "setUserDictionary", List.class);
            recClear = rc.getMethod("clearStrokes");
            recRecognize = rc.getMethod("recognize");
            recAdd = rc.getMethod("addStroke", SamsungBridge.strokeClass());
            recClose = findOptionalMethod(rc, "close");
            recognizer = rec;
            recognizerEngineName = tryV10 ? "SpenTextRecognizer" : "SpenHwrTextRecognizer";
            recognizerEngineVersion = ver;
            recognizerIsV10 = tryV10;
            recognizerV10Verified = false;
            lastRecModeMulti = null;
            lastUserDictGroup = 0L;
            lastUserDictVersion = -1L;
            recResultClass = null;
            recResultGetCandidates = null;
            recResultGetStartStrokeIndex = null;
            recResultGetEndStrokeIndex = null;
            log("recog: initialized engine=" + recognizerEngineName
                    + (ver.isEmpty() ? "" : "/" + ver)
                    + " modeSupport=" + (recSetRecognitionMode != null)
                    + " userDictSupport=" + (recSetUserDictionary != null));
            return rec;
        } catch (Throwable t) {
            closeRecognizerSilently(rec);
            resetRecognizerStateLocked();
            if (tryV10) {
                recognizerPrimaryFallbackDone = true;
                log("recog: SpenTextRecognizer unavailable ("
                        + FaultLogPolicy.safeExceptionName(t)
                        + "); falling back to SpenHwrTextRecognizer");
                return initRecognizerLocked(false);
            }
            if (t instanceof Exception) throw (Exception) t;
            throw new IllegalStateException("recognizer init failed", t);
        }
    }

    private static Object instantiateRecognizerLocked(Class<?> rc, Context ctx) throws Exception {
        try {
            Constructor<?> ctor = rc.getDeclaredConstructor(Context.class, boolean.class);
            ctor.setAccessible(true);
            return ctor.newInstance(ctx, false);
        } catch (NoSuchMethodException missingBoolCtor) {
            try {
                Method factory = rc.getMethod("createSpenRecognizer", Context.class);
                return factory.invoke(null, ctx);
            } catch (NoSuchMethodException missingFactory) {
                Constructor<?> ctor = rc.getDeclaredConstructor(Context.class);
                ctor.setAccessible(true);
                return ctor.newInstance(ctx);
            }
        }
    }

    private static String readRecognizerVersion(Class<?> rc, Object rec) {
        try {
            Method m = rc.getMethod("getTextEngineVersion");
            Object val = m.invoke(rec);
            return val == null ? "" : String.valueOf(val);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static boolean configureRecognizerLanguage(Class<?> rc, Object rec) {
        try {
            Method setLang = rc.getMethod("setLanguage", String.class);
            try {
                setLang.invoke(rec, "zh_CN");
                log("recog language zh_CN");
                return true;
            } catch (Throwable t) {
                try {
                    setLang.invoke(rec, "en_US");
                    log("recog language en_US");
                    return true;
                } catch (Throwable t2) {
                    logT("recog setLanguage", t2);
                    return false;
                }
            }
        } catch (Throwable t) {
            logT("recog getMethod(setLanguage)", t);
            return false;
        }
    }

    private static void configureRecognizerTypePlain(Class<?> rc, Object rec) {
        try {
            Class<?> typeEnum = Class.forName(rc.getName() + "$RecognitionType", false, rc.getClassLoader());
            Object plain = enumValueOf(typeEnum, "TEXT_PLAIN");
            if (plain != null) {
                rc.getMethod("setRecognitionType", typeEnum).invoke(rec, plain);
            }
        } catch (Throwable ignored) {}
    }

    private static void configureRecognizerStrokeMode(Class<?> rc, Object rec) {
        try {
            rc.getMethod("setStrokeModeEnabled", boolean.class).invoke(rec, true);
        } catch (Throwable ignored) {}
    }

    private static void resolveRecognitionModes(Class<?> rc) {
        recSetRecognitionMode = null;
        recModeSingleLine = null;
        recModeMultiLine = null;
        try {
            Class<?> modeEnum = Class.forName(rc.getName() + "$RecognitionMode", false, rc.getClassLoader());
            Object single = enumValueOf(modeEnum, "SINGLE_LINE");
            Object multi = enumValueOf(modeEnum, "MULTI_LINE");
            Method setMode = rc.getMethod("setRecognitionMode", modeEnum);
            recSetRecognitionMode = setMode;
            recModeSingleLine = single;
            recModeMultiLine = multi;
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object enumValueOf(Class<?> enumClass, String name) {
        if (enumClass == null || !enumClass.isEnum()) return null;
        try {
            return Enum.valueOf((Class<? extends Enum>) enumClass, name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Method findOptionalMethod(Class<?> rc, String name, Class<?>... params) {
        try {
            return rc.getMethod(name, params);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void closeRecognizerSilently(Object rec) {
        if (rec == null) return;
        try {
            Method m = recClose != null ? recClose : findOptionalMethod(rec.getClass(), "close");
            if (m != null) m.invoke(rec);
        } catch (Throwable ignored) {}
    }

    private static void resetRecognizerStateLocked() {
        recognizer = null;
        recClear = null;
        recAdd = null;
        recRecognize = null;
        recClose = null;
        recSetRecognitionMode = null;
        recSetUserDictionary = null;
        recModeSingleLine = null;
        recModeMultiLine = null;
        lastRecModeMulti = null;
        lastUserDictGroup = 0L;
        lastUserDictVersion = -1L;
        recResultClass = null;
        recResultGetCandidates = null;
        recResultGetStartStrokeIndex = null;
        recResultGetEndStrokeIndex = null;
    }

    private static void syncRecognizerConfigLocked(Object rec, boolean multiLine) {
        if (recSetRecognitionMode != null) {
            Object targetMode = multiLine ? recModeMultiLine : recModeSingleLine;
            if (targetMode != null
                    && (lastRecModeMulti == null || lastRecModeMulti.booleanValue() != multiLine)) {
                try {
                    recSetRecognitionMode.invoke(rec, targetMode);
                    lastRecModeMulti = Boolean.valueOf(multiLine);
                } catch (Throwable modeErr) {
                    log("recog: setRecognitionMode(" + (multiLine ? "MULTI_LINE" : "SINGLE_LINE")
                            + ") failed: " + FaultLogPolicy.safeExceptionName(modeErr));
                }
            }
        }
        if (recSetUserDictionary != null) {
            long gid = pageTracker.currentGroupId();
            long ver = pageSemanticContext.versionForPage(gid);
            if (gid != lastUserDictGroup || ver != lastUserDictVersion) {
                List<String> dictWords = pageSemanticContext.userDictionaryWords(gid);
                try {
                    recSetUserDictionary.invoke(rec, dictWords);
                    lastUserDictGroup = gid;
                    lastUserDictVersion = ver;
                } catch (Throwable udErr) {
                    log("recog: setUserDictionary failed: "
                            + FaultLogPolicy.safeExceptionName(udErr));
                }
            }
        }
    }

    private static Object runRecognizeAttemptLocked(Object rec, List<Object> strokes,
            boolean multiLine, int[] addedOut) throws Exception {
        syncRecognizerConfigLocked(rec, multiLine);
        recClear.invoke(rec);
        int added = 0;
        for (Object o : strokes) {
            if (!SamsungBridge.isStroke(o)) continue;
            recAdd.invoke(rec, o);
            added++;
        }
        addedOut[0] = added;
        if (added == 0) return null;
        return recRecognize.invoke(rec);
    }

    private static ArrayList<String> extractCandidatesLocked(Object res, String[] errOut)
            throws Exception {
        Class<?> resClass = res.getClass();
        Method getCandidates = recResultGetCandidates;
        if (recResultClass != resClass || getCandidates == null) {
            try {
                getCandidates = resClass.getMethod("getCandidates");
            } catch (Throwable resolveErr) {
                errOut[0] = FaultLogPolicy.safeExceptionName(resolveErr);
                return new ArrayList<String>(0);
            }
            recResultClass = resClass;
            recResultGetCandidates = getCandidates;
            recResultGetStartStrokeIndex = null;
            recResultGetEndStrokeIndex = null;
        }
        String[] cands = null;
        try {
            Object rawCands = getCandidates.invoke(res);
            if (rawCands instanceof String[]) cands = (String[]) rawCands;
        } catch (Throwable candErr) {
            errOut[0] = FaultLogPolicy.safeExceptionName(candErr);
            return new ArrayList<String>(0);
        }
        if (cands == null) cands = new String[0];
        ArrayList<String> topCands = new ArrayList<String>(Math.min(MAX_HWR_CANDIDATES, cands.length));
        for (int i = 0; i < cands.length && topCands.size() < MAX_HWR_CANDIDATES; i++) {
            String c = cands[i];
            if (c != null && c.length() > 0 && !topCands.contains(c)) {
                topCands.add(c);
            }
        }
        return topCands;
    }

    private static Converter.Recognition recognizeStrokes(List<Object> strokes) throws Exception {
        return recognizeStrokes(strokes, false);
    }

    private static Converter.Recognition recognizeStrokes(
            List<Object> strokes, boolean multiLine) throws Exception {
        Converter.Recognition out = new Converter.Recognition();
        Object rec = getRecognizerLocked();
        Object res = null;
        int[] addedOut = new int[1];
        String v10FailureReason = null;
        try {
            res = runRecognizeAttemptLocked(rec, strokes, multiLine, addedOut);
        } catch (Throwable recogErr) {
            if (recognizerIsV10 && !recognizerPrimaryFallbackDone) {
                v10FailureReason = "runtime-" + FaultLogPolicy.safeExceptionName(recogErr);
            } else {
                if (recogErr instanceof Exception) throw (Exception) recogErr;
                throw new IllegalStateException("recognize failed", recogErr);
            }
        }
        int added = addedOut[0];
        if (added == 0 && v10FailureReason == null) return out;

        ArrayList<String> topCands = null;
        boolean needV10SilentCheck = recognizerIsV10
                && !recognizerPrimaryFallbackDone && !recognizerV10Verified && added > 0;
        if (v10FailureReason == null) {
            if (res == null) {
                if (needV10SilentCheck) {
                    v10FailureReason = "null-result";
                } else {
                    log("recog: null result");
                    return out;
                }
            } else {
                String[] candErr = new String[1];
                topCands = extractCandidatesLocked(res, candErr);
                if (candErr[0] != null) {
                    if (needV10SilentCheck) {
                        v10FailureReason = "getCandidates-" + candErr[0];
                    } else {
                        log("recog: getCandidates failed: " + candErr[0]);
                    }
                } else if (topCands.isEmpty() && needV10SilentCheck) {
                    v10FailureReason = "empty-candidates";
                }
            }
        }

        if (v10FailureReason != null && recognizerIsV10 && !recognizerPrimaryFallbackDone) {
            closeRecognizerSilently(rec);
            resetRecognizerStateLocked();
            recognizerPrimaryFallbackDone = true;
            recognizerV10Verified = false;
            log("recog: SpenTextRecognizer fallback (" + v10FailureReason
                    + "); retrying with SpenHwrTextRecognizer");
            rec = initRecognizerLocked(false);
            addedOut[0] = 0;
            res = runRecognizeAttemptLocked(rec, strokes, multiLine, addedOut);
            added = addedOut[0];
            if (added == 0) return out;
            if (res == null) {
                log("recog: null result");
                return out;
            }
            String[] legacyErr = new String[1];
            topCands = extractCandidatesLocked(res, legacyErr);
            if (legacyErr[0] != null) {
                log("recog: getCandidates failed: " + legacyErr[0]);
            }
        }

        if (topCands != null && !topCands.isEmpty()) {
            out.text = topCands.get(0);
            if (recognizerIsV10 && !out.text.isEmpty()) {
                recognizerV10Verified = true;
            }
        }
        out.candidates = topCands == null
                ? new String[0]
                : topCands.toArray(new String[topCands.size()]);
        Class<?> resClass = res.getClass();
        Method gs = recResultGetStartStrokeIndex;
        Method ge = recResultGetEndStrokeIndex;
        if (out.text.length() > 0) {
            int len = out.text.length();
            out.start = new int[len];
            out.end = new int[len];
            if (gs == null || ge == null) {
                gs = resClass.getMethod("getStartStrokeIndex", int.class);
                ge = resClass.getMethod("getEndStrokeIndex", int.class);
                recResultGetStartStrokeIndex = gs;
                recResultGetEndStrokeIndex = ge;
            }
            int startIndexFailures = 0;
            int endIndexFailures = 0;
            String firstIndexErr = null;
            for (int i = 0; i < len; i++) {
                int s = -1, e = -1;
                try {
                    s = (Integer) gs.invoke(res, i);
                } catch (Throwable t) {
                    startIndexFailures++;
                    if (firstIndexErr == null) firstIndexErr = FaultLogPolicy.safeExceptionName(t);
                }
                try {
                    e = (Integer) ge.invoke(res, i);
                } catch (Throwable t) {
                    endIndexFailures++;
                    if (firstIndexErr == null) firstIndexErr = FaultLogPolicy.safeExceptionName(t);
                }
                out.start[i] = s;
                out.end[i] = e;
            }
            if (startIndexFailures > 0 || endIndexFailures > 0) {
                log("recog: stroke-index reflection failed startErr=" + startIndexFailures
                        + " endErr=" + endIndexFailures
                        + " chars=" + len
                        + " err=" + firstIndexErr);
            }
            String runnerUp = out.candidates.length > 1 ? out.candidates[1] : "";
            log("recog: engine=" + recognizerEngineName
                    + (recognizerEngineVersion.isEmpty() ? "" : "/" + recognizerEngineVersion)
                    + " mode=" + (multiLine ? "MULTI_LINE" : "SINGLE_LINE")
                    + " added=" + added
                    + " cands=" + out.candidates.length
                    + " hwr=[" + out.text + "]"
                    + (runnerUp.isEmpty() ? "" : " runnerUp=[" + runnerUp + "]")
                    + " textLen=" + out.text.length()
                    + " mappedChars=" + len);
        } else {
            log("recog: engine=" + recognizerEngineName
                    + " mode=" + (multiLine ? "MULTI_LINE" : "SINGLE_LINE")
                    + " added=" + added + " textLen=0");
        }
        return out;
    }

    private static String doUndoLocked() {
        invalidateSelectionAsyncLocked("module-undo");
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
            NoteHistoryScope historyScope = beginNoteHistoryGroupLocked(page);
            Replacement.Result<Object> r = null;
            try {
                r = Replacement.replace(entry.added, restored, PAGE_OPS, null);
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
                finishNoteHistoryGroupLocked(historyScope, r != null && r.ok);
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
                // module-app control UI process to reach this receiver.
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
            hostLifecycle.onReceiverRegistered();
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
                            + ",mixed=" + mixedEnabled + ",formula=" + formulaEnabled
                            + ",selectionMode=" + selectionMode;
                    Bundle values = new Bundle();
                    values.putBoolean(ControlProtocol.EXTRA_AUTO, autoEnabled);
                    values.putString(ControlProtocol.EXTRA_INK_STYLE, inkStyle.key);
                    values.putString(ControlProtocol.EXTRA_HAND_STYLE, handStyle.key);
                    values.putBoolean(ControlProtocol.EXTRA_MIXED, mixedEnabled);
                    values.putBoolean(ControlProtocol.EXTRA_FORMULA, formulaEnabled);
                    values.putString(ControlProtocol.EXTRA_SELECTION_MODE, selectionMode);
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
                    conversionSettings.enabled = true;
                    conversionSettings.auto = enable;
                    if (SelectionMode.isAreaMode(selectionMode)) {
                        // Area mode pauses auto conversion; remember the user's
                        // choice so turning the switch off restores it exactly.
                        autoEnabledBeforeArea = enable;
                        autoRestoreCaptured = true;
                    }
                    saveAutoLocked(enable);
                    if (enable) saveBoolLocked(ConversionSettings.KEY_ENABLED, true);
                    clearPendingAddedLocked();
                    if (enable) {
                        refreshLastListForceLocked();
                        if (page != null) {
                            int n = livePageCountLocked();
                            autoBaseline = n;
                            lastSeenSize = n;
                            pageTracker.updateBaseline(n, n);
                            log("auto ON baseline=" + n);
                        } else {
                            log("auto ON (no active page)");
                        }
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
                    if (formulaOp) {
                        formulaEnabled = enable;
                        conversionSettings.formula = enable;
                    } else {
                        mixedEnabled = enable;
                    }
                    saveBoolLocked(formulaOp ? "formula" : "mixed", enable);
                    Bundle values = new Bundle();
                    values.putBoolean(ControlProtocol.EXTRA_MIXED, mixedEnabled);
                    values.putBoolean(ControlProtocol.EXTRA_FORMULA, formulaEnabled);
                    self.setResultCode(ControlProtocol.RESULT_HANDLED);
                    self.setResultData("mixed=" + mixedEnabled + ",formula=" + formulaEnabled);
                    self.setResultExtras(values);
                    log("op " + op + " -> mixed=" + mixedEnabled + " formula=" + formulaEnabled);
                } else if (ControlProtocol.OP_SELECTION_MODE.equals(op)) {
                    String key = intent.getStringExtra(ControlProtocol.EXTRA_VALUE);
                    if (!SelectionMode.isKnownKey(key)) {
                        Bundle values = new Bundle();
                        values.putString(ControlProtocol.EXTRA_SELECTION_MODE, selectionMode);
                        self.setResultCode(ControlProtocol.RESULT_HANDLED);
                        self.setResultData("selectionMode=" + selectionMode + " rejected");
                        self.setResultExtras(values);
                        log("selectionmode rejected: " + key);
                        return;
                    }
                    setSelectionModeLocked(key);
                    Bundle values = new Bundle();
                    values.putString(ControlProtocol.EXTRA_SELECTION_MODE, selectionMode);
                    self.setResultCode(ControlProtocol.RESULT_HANDLED);
                    self.setResultData("selectionMode=" + selectionMode);
                    self.setResultExtras(values);
                    log("op " + op + " -> selectionMode=" + selectionMode);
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
