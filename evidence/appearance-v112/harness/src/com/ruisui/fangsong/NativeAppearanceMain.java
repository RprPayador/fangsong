package com.ruisui.fangsong;

import android.content.AttributionSource;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.IContentProvider;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import android.graphics.BitmapFactory;
import com.ruisui.fangsong.core.Geom;
import com.ruisui.fangsong.core.HandStrokeBuilder;
import com.ruisui.fangsong.core.HandStyle;
import com.ruisui.fangsong.core.HandWrittenGlyphs;
import com.ruisui.fangsong.core.InkStyle;
import com.ruisui.fangsong.core.StrokeSpec;
import java.util.Arrays;
import java.util.List;

/** Native v112 appearance renderer: real module stroke generator + Samsung SDK write-back. */
public class NativeAppearanceMain {
    static final String PEN = "com.samsung.android.sdk.pen.pen.preload.InkPen2";
    static final int COLOR = 0xff202020;
    static final float PEN_SIZE = 15.0f;
    static final int CELL_W = 260;
    static final int CELL_H = 234;
    static final int GAP = 52;
    static final int MARGIN_X = 60;
    static final int MARGIN_Y = 68;
    static final int PAGE_W = MARGIN_X * 2 + CELL_W * 5 + GAP * 4;
    static final int PAGE_H = 380;
    /** Only local files and the preview ClassLoader are exposed to the SDK. */
    static class PreviewContext extends ContextWrapper {
        final File root;
        final String notesApk, libDir;
        ClassLoader notesLoader;
        Resources notesResources;
        PreviewContext(Context base, File root, String notesApk, String libDir) {
            super(base); this.root=root; this.notesApk=notesApk; this.libDir=libDir;
        }
        @Override public File getFilesDir() { return mkdir("runtime/files"); }
        @Override public File getCacheDir() { return mkdir("runtime/cache"); }
        @Override public File getDir(String name,int mode) { return mkdir("runtime/"+name); }
        File mkdir(String relative) { File f=new File(root,relative); f.mkdirs(); return f; }
        Resources notesResources() {
            if (notesResources!=null) return notesResources;
            try {
                AssetManager assets=(AssetManager)AssetManager.class.getDeclaredConstructor().newInstance();
                Method add=AssetManager.class.getDeclaredMethod("addAssetPath",String.class);
                add.setAccessible(true); add.invoke(assets,notesApk);
                notesResources=new Resources(assets,Resources.getSystem().getDisplayMetrics(),Resources.getSystem().getConfiguration());
                return notesResources;
            } catch (Exception e) { throw new RuntimeException(e); }
        }
        @Override public Resources getResources() { return notesResources(); }
        @Override public AssetManager getAssets() { return getResources().getAssets(); }
        @Override public Resources.Theme getTheme() {
            Resources.Theme t=getResources().newTheme();
            t.applyStyle(android.R.style.Theme_Material_Light,true); return t;
        }
        @Override public Context getApplicationContext() { return this; }
        @Override public ClassLoader getClassLoader() {
            return notesLoader==null ? getClass().getClassLoader() : notesLoader;
        }
        @Override public ApplicationInfo getApplicationInfo() {
            ApplicationInfo a=new ApplicationInfo(); a.packageName=getPackageName(); a.targetSdkVersion=35;
            a.sourceDir=notesApk; a.publicSourceDir=notesApk; a.nativeLibraryDir=libDir; return a;
        }
        @Override public PackageManager getPackageManager() {
            return new android.test.mock.MockPackageManager() {
                @Override public boolean hasSystemFeature(String name) { return true; }
                @Override public android.content.pm.PackageInfo getPackageInfo(String name,int flags) throws NameNotFoundException {
                    throw new NameNotFoundException(name);
                }
                @Override public Resources getResourcesForApplication(String name) { return notesResources(); }
            };
        }
        @Override public String getPackageName() { return "local.fangsong.preview"; }
        public String getOpPackageName() { return getPackageName(); }
        public int getDisplayId() { return 0; }
        public int getUserId() { return 0; }
        public AttributionSource getAttributionSource() { return AttributionSource.myAttributionSource(); }
        @Override public Looper getMainLooper() { return Looper.getMainLooper(); }
        @Override public int checkCallingOrSelfPermission(String permission) { return 0; }
        @Override public int checkCallingPermission(String permission) { return 0; }
        @Override public int checkSelfPermission(String permission) { return 0; }
        @Override public ContentResolver getContentResolver() { return new PreviewResolver(this); }
        @Override public SharedPreferences getSharedPreferences(String name,int mode) {
            InvocationHandler h=new InvocationHandler() {
                public Object invoke(Object proxy,Method m,Object[] a) {
                    if (m.getName().equals("edit")) return prefsStub(SharedPreferences.Editor.class);
                    Class<?> r=m.getReturnType();
                    if (r==boolean.class) return a!=null && a.length>1 && a[1] instanceof Boolean ? a[1] : false;
                    if (r==int.class) return a!=null && a.length>1 && a[1] instanceof Integer ? a[1] : 0;
                    if (r==long.class) return a!=null && a.length>1 && a[1] instanceof Long ? a[1] : 0L;
                    if (r==float.class) return a!=null && a.length>1 && a[1] instanceof Float ? a[1] : 0f;
                    if (m.getName().startsWith("get") && a!=null && a.length>1) return a[1];
                    if (m.getName().equals("commit")) return true;
                    return null;
                }
            };
            return (SharedPreferences)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.class},h);
        }
        Object prefsStub(final Class<?> iface) {
            return Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{iface},new InvocationHandler() {
                public Object invoke(Object proxy,Method m,Object[] a) {
                    if (m.getName().equals("commit")) return true;
                    if (m.getName().startsWith("put") || m.getName().startsWith("remove") || m.getName().equals("clear")) return proxy;
                    return null;
                }
            });
        }
        public String getSystemServiceName(Class<?> cls) {
            if (cls==WindowManager.class) return WINDOW_SERVICE;
            if (cls==DisplayManager.class) return DISPLAY_SERVICE;
            if (cls==android.view.accessibility.AccessibilityManager.class) return ACCESSIBILITY_SERVICE;
            if (cls==android.app.NotificationManager.class) return NOTIFICATION_SERVICE;
            if (cls==android.view.inputmethod.InputMethodManager.class) return INPUT_METHOD_SERVICE;
            if (cls==android.view.LayoutInflater.class) return LAYOUT_INFLATER_SERVICE;
            if (cls==android.hardware.SensorManager.class) return SENSOR_SERVICE;
            return super.getSystemServiceName(cls);
        }
        @Override public Object getSystemService(String name) {
            try {
                if (WINDOW_SERVICE.equals(name)) {
                    Constructor<?> k=Class.forName("android.view.WindowManagerImpl").getDeclaredConstructor(Context.class);
                    k.setAccessible(true); return k.newInstance(this);
                }
                if (DISPLAY_SERVICE.equals(name)) {
                    Constructor<?> k=Class.forName("android.hardware.display.DisplayManager").getDeclaredConstructor(Context.class);
                    k.setAccessible(true); return k.newInstance(this);
                }
                if (SENSOR_SERVICE.equals(name)) {
                    Constructor<?> k=Class.forName("android.hardware.SystemSensorManager").getDeclaredConstructor(Context.class,Looper.class);
                    k.setAccessible(true); return k.newInstance(this,getMainLooper());
                }
                if (LAYOUT_INFLATER_SERVICE.equals(name)) {
                    Constructor<?> k=Class.forName("com.android.internal.policy.PhoneLayoutInflater").getDeclaredConstructor(Context.class);
                    k.setAccessible(true); return k.newInstance(this);
                }
                if (ACCESSIBILITY_SERVICE.equals(name)) {
                    Method m=Class.forName("android.view.accessibility.AccessibilityManager").getDeclaredMethod("getInstance",Context.class);
                    m.setAccessible(true); return m.invoke(null,this);
                }
                if (INPUT_METHOD_SERVICE.equals(name)) {
                    Method m=Class.forName("android.view.inputmethod.InputMethodManager").getDeclaredMethod("getInstance");
                    m.setAccessible(true); return m.invoke(null);
                }
            } catch (Exception e) { throw new RuntimeException(e); }
            return super.getSystemService(name);
        }
        public android.view.Display getDisplayNoVerify() { return ((DisplayManager)getSystemService(DISPLAY_SERVICE)).getDisplay(0); }
        public android.view.Display getDisplay() { return getDisplayNoVerify(); }
    }

    /** Return empty setting bundles; no application/provider registration is needed. */
    static class PreviewResolver extends ContentResolver {
        PreviewResolver(Context c) { super(c); }
        IContentProvider provider(Context c,String authority) {
            try {
                return (IContentProvider)Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class[]{Class.forName("android.content.IContentProvider")},new InvocationHandler() {
                        public Object invoke(Object proxy,Method m,Object[] a) {
                            if (m.getName().equals("call")) return new android.os.Bundle();
                            if (m.getName().equals("toString")) return "PreviewProvider";
                            if (m.getName().equals("hashCode")) return System.identityHashCode(proxy);
                            if (m.getName().equals("equals")) return proxy==a[0];
                            Class<?> r=m.getReturnType();
                            if (r==boolean.class) return false;
                            if (r==int.class) return 0;
                            if (r==long.class) return 0L;
                            if (r==float.class) return 0f;
                            return null;
                        }
                    });
            } catch (Exception e) { throw new RuntimeException(e); }
        }
        protected IContentProvider acquireProvider(Context c,String n) { return provider(c,n); }
        protected IContentProvider acquireUnstableProvider(Context c,String n) { return provider(c,n); }
        public boolean releaseProvider(IContentProvider p) { return true; }
        public boolean releaseUnstableProvider(IContentProvider p) { return true; }
        public void unstableProviderDied(IContentProvider p) {}
    }

    static Object call(Object o,String name,Class<?>[] types,Object... args) throws Exception {
        Method m=(o instanceof Class ? (Class<?>)o : o.getClass()).getMethod(name,types);
        m.setAccessible(true); return m.invoke(o instanceof Class ? null:o,args);
    }
    static void field(Class<?> c,Object o,String name,Object value) throws Exception {
        Field f=c.getDeclaredField(name); f.setAccessible(true); f.set(o,value);
    }
    static String readUtf8(File f) throws Exception {
        FileInputStream in=new FileInputStream(f); ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] b=new byte[8192]; int n; while((n=in.read(b))>0) out.write(b,0,n); in.close();
        return new String(out.toByteArray(),"UTF-8");
    }
    static void writeUtf8(File f,String text) throws Exception {
        FileOutputStream out=new FileOutputStream(f); out.write(text.getBytes("UTF-8")); out.close();
    }

    static void initializeSpen(PreviewContext ctx,ClassLoader cl) throws Exception {
        Class<?> spenC=Class.forName("com.samsung.android.sdk.pen.Spen",true,cl);
        Object spen=spenC.getConstructor().newInstance();
        field(spenC,spen,"mCreateMode",1); field(spenC,spen,"mContext",ctx);
        String[] libs={"c++_shared","SPenZlib","SPenLibpng","SPenLibjpeg","SPenLibgif","SPenUuid","SPenSkia",
            "SPenLibxml2","SPenBase","SPenPluginFW","SPenModel","SPenRenderer","SPenGraphics","SPenEngine","SPenInit",
            "SPenPaintingCompat","SPenContent","SPenView","SPenText","SPenObjectControl","SPenDrawing","SPenWidget",
            "SPenRecogUIFeature","SPenPdfiumB","SPenPdf","SPenPdfViewer","SPenComposer","SPenBodytext","SPenSDoc",
            "SPenWDoc","SPenXmlSerializer","SPenWordDocCoedit","SPenPenCommon","SPenGestureModel","SPenRecognizerShape",
            "SPenSnet","SPenInference","SPenRecognizerMathLineSplitter","SPenRecognizerMathRecognition","SPenRecognizerMathRender"};
        for(String lib:libs) {
            Object ok=call(spen,"loadLibrary",new Class[]{String.class},lib);
            if(!Boolean.TRUE.equals(ok)) throw new IllegalStateException("Cannot load "+lib);
        }
        Object init=call(spenC,"access$SPenSdk_init2",new Class[]{String.class,int.class,int.class,int.class},
            ctx.getFilesDir().getAbsolutePath(),2560,1600,16);
        if(!Boolean.TRUE.equals(init)) throw new IllegalStateException("SPenSdk_init2 failed");
        field(spenC,null,"mIsInitialized",true); field(spenC,null,"spenPackageName",ctx.getPackageName());
        call(spenC,"access$SPenSdk_setScreenDensity",new Class[]{float.class},3.0f);
    }

    static final String TEXT = "手写转字体";
    static final String[] IDS = {"A-regular", "B-natural", "C-flowing"};
    static final int HEADER_H = 34;
    static final int ROW_SEP = 20;
    static final int DIFF_RADIUS = 4;

    static boolean[] darkMask(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        boolean[] m = new boolean[px.length];
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            if (((c >>> 24) >= 128) && (((c & 0xff) < 235) || (((c >> 8) & 0xff) < 235) || (((c >> 16) & 0xff) < 235))) {
                m[i] = true;
            }
        }
        return m;
    }

    static boolean[] dilate(boolean[] m, int w, int h, int r) {
        boolean[] cur = m.clone();
        for (int it = 0; it < r; it++) {
            boolean[] next = cur.clone();
            for (int y = 1; y < h - 1; y++) {
                for (int x = 1; x < w - 1; x++) {
                    int i = y * w + x;
                    if (!cur[i] && (cur[i - 1] || cur[i + 1] || cur[i - w] || cur[i + w])) next[i] = true;
                }
            }
            cur = next;
        }
        return cur;
    }

    static int countTrue(boolean[] m) {
        int c = 0;
        for (boolean b : m) if (b) c++;
        return c;
    }

    static double overlapFraction(boolean[] a, boolean[] bDilated) {
        int hit = 0, total = 0;
        for (int i = 0; i < a.length; i++) {
            if (a[i]) { total++; if (bDilated[i]) hit++; }
        }
        return total == 0 ? 0.0 : (double) hit / (double) total;
    }

    static int[] bbox(boolean[] m, int w, int x0, int x1, int h) {
        int minx = w, miny = h, maxx = -1, maxy = -1;
        x0 = Math.max(0, x0); x1 = Math.min(w, x1);
        for (int y = 0; y < h; y++) {
            for (int x = x0; x < x1; x++) {
                if (m[y * w + x]) {
                    if (x < minx) minx = x;
                    if (x > maxx) maxx = x;
                    if (y < miny) miny = y;
                    if (y > maxy) maxy = y;
                }
            }
        }
        return maxx < 0 ? new int[]{0, 0, 0, 0} : new int[]{minx, miny, maxx, maxy};
    }

    static JSONObject bboxJson(int[] bb) throws Exception {
        JSONObject j = new JSONObject();
        j.put("left", bb[0]); j.put("top", bb[1]);
        j.put("right", bb[2]); j.put("bottom", bb[3]);
        j.put("width", bb[2] - bb[0]); j.put("height", bb[3] - bb[1]);
        return j;
    }

    static String idFor(HandStyle hs) {
        if (HandStyle.KEY_NATURAL.equals(hs.key)) return "B-natural";
        if (HandStyle.KEY_FLOWING.equals(hs.key)) return "C-flowing";
        return "A-regular";
    }

    static class Result {
        HandStyle hand;
        String id, pngName, docName;
        Bitmap bitmap;
        boolean[] mask;
        int expectedStrokes, points, readbackObjects, darkPixels;
        float minPressure = Float.MAX_VALUE, maxPressure = -1f;
        float penSizeMin = Float.MAX_VALUE, penSizeMax = 0f;
        float maxGap, maxPressureJump, maxWidthJump;
        double inkLength;
        int[] charStrokes = new int[5];
        JSONArray strokesJson = new JSONArray();
        JSONArray charJson = new JSONArray();
        double refToOut, outToRef, refToOut1, outToRef1, refToOut2, outToRef2;
        int refDarkPixels;
        float readbackMaxPressureDiff, readbackMaxPointDiff;
    }

    static Result renderCandidate(PreviewContext ctx, ClassLoader cl, HandStyle hs, File outDir) throws Exception {
        Result r = new Result();
        r.hand = hs;
        r.id = idFor(hs);
        r.docName = "v112-" + r.id + ".sdocx";
        r.pngName = "v112-" + r.id + ".png";
        Class<?> strokeC = Class.forName("com.samsung.android.sdk.pen.document.SpenObjectStroke", true, cl);
        Class<?> noteC = Class.forName("com.samsung.android.sdk.pen.document.SpenNoteDoc", true, cl);
        Object note = noteC.getConstructor(Context.class, int.class, int.class).newInstance(ctx, PAGE_W, PAGE_H);
        Object page = call(note, "appendPage", new Class[]{});
        call(page, "setBackgroundColor", new Class[]{int.class}, 0xffffffff);

        ArrayList<StrokeSpec> specs = new ArrayList<StrokeSpec>();
        int charIndexStroke = 0;
        for (int ci = 0; ci < TEXT.length(); ci++) {
            final char ch = TEXT.charAt(ci);
            Geom.Box cell = new Geom.Box(
                    MARGIN_X + ci * (CELL_W + GAP), MARGIN_Y,
                    MARGIN_X + ci * (CELL_W + GAP) + CELL_W, MARGIN_Y + CELL_H);
            List<List<Geom.Point>> logicalStrokes = HandWrittenGlyphs.strokes(ch);
            r.charStrokes[ci] = logicalStrokes.size();
            int charIndex = HandWrittenGlyphs.styleIndex(ch);
            for (int si = 0; si < logicalStrokes.size(); si++) {
                List<Geom.Point> logical = logicalStrokes.get(si);
                List<Geom.Point> placed = hs.placeStroke(logical, cell, charIndex);
                StrokeSpec spec = HandStrokeBuilder.build(placed, cell, COLOR, InkStyle.STANDARD, hs);
                if (spec == null) throw new IllegalStateException(r.id + " builder returned null for " + ch + "#" + si);
                specs.add(spec);
                r.points += spec.xs.length;
                r.maxGap = Math.max(r.maxGap, HandStrokeBuilder.maxGap(spec));
                r.maxPressureJump = Math.max(r.maxPressureJump, HandStrokeBuilder.maxPressureJump(spec));
                r.maxWidthJump = Math.max(r.maxWidthJump, HandStrokeBuilder.maxWidthJump(spec));
                r.penSizeMin = Math.min(r.penSizeMin, spec.penSize);
                r.penSizeMax = Math.max(r.penSizeMax, spec.penSize);
                for (int k = 0; k < spec.xs.length; k++) {
                    r.minPressure = Math.min(r.minPressure, spec.pressures[k]);
                    r.maxPressure = Math.max(r.maxPressure, spec.pressures[k]);
                    if (k > 0) r.inkLength += Math.hypot(spec.xs[k] - spec.xs[k - 1], spec.ys[k] - spec.ys[k - 1]);
                }
                JSONObject sj = new JSONObject();
                sj.put("char", String.valueOf(ch)); sj.put("charIndex", ci); sj.put("strokeIndex", si);
                sj.put("points", spec.xs.length); sj.put("pen", spec.penName);
                sj.put("penSize", (double) spec.penSize);
                sj.put("maxGap", (double) HandStrokeBuilder.maxGap(spec));
                sj.put("maxPressureJump", (double) HandStrokeBuilder.maxPressureJump(spec));
                sj.put("maxWidthJump", (double) HandStrokeBuilder.maxWidthJump(spec));
                sj.put("curveStart", new JSONArray(Arrays.asList((double) spec.xs[0], (double) spec.ys[0])));
                sj.put("curveEnd", new JSONArray(Arrays.asList((double) spec.xs[spec.xs.length - 1], (double) spec.ys[spec.ys.length - 1])));
                r.strokesJson.put(sj);

                Object stroke = SamsungBridge.createStroke(spec);
                call(page, "appendObject", new Class[]{SamsungBridge.baseClass()}, stroke);
                r.expectedStrokes++;
                charIndexStroke++;
            }
        }
        if (r.expectedStrokes != 30) throw new IllegalStateException(r.id + " expected 30 logical strokes, got " + r.expectedStrokes);
        int before = (Integer) call(page, "getObjectCount", new Class[]{boolean.class}, false);
        if (before != 30) throw new IllegalStateException(r.id + " native page count " + before);
        File doc = new File(outDir, r.docName);
        call(note, "save", new Class[]{String.class}, doc.getAbsolutePath());

        Context viewCtx = new android.view.ContextThemeWrapper(ctx, android.R.style.Theme_Material_Light);
        Class<?> viewC = Class.forName("com.samsung.android.sdk.pen.engine.writingview.SpenWritingView", true, cl);
        Object view = viewC.getConstructor(Context.class).newInstance(viewCtx);
        Class<?> factoryC = Class.forName("com.samsung.android.sdk.pen.engine.writingview.document.SpenWritingDocumentFactory", true, cl);
        Class<?> pageC = Class.forName("com.samsung.android.sdk.pen.document.SpenPageDoc", true, cl);
        Object document = call(factoryC, "createDocument", new Class[]{pageC}, page);
        Object accepted = call(view, "setDocument", new Class[]{Class.forName("com.samsung.android.sdk.pen.engine.writingview.document.SpenWritingDocument", true, cl)}, document);
        if (!Boolean.TRUE.equals(accepted)) throw new IllegalStateException(r.id + " setDocument failed");
        call(view, "setContentRect", new Class[]{float.class, float.class, float.class, float.class}, 0f, 0f, (float) PAGE_W, (float) PAGE_H);
        View vv = (View) view;
        vv.measure(View.MeasureSpec.makeMeasureSpec(PAGE_W, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(PAGE_H, View.MeasureSpec.EXACTLY));
        vv.layout(0, 0, PAGE_W, PAGE_H);
        Bitmap bitmap = (Bitmap) call(view, "captureContent", new Class[]{Rect.class, int.class, int.class, int.class},
                new Rect(0, 0, PAGE_W, PAGE_H), PAGE_W, PAGE_H, 0xffffffff);
        if (bitmap == null) throw new IllegalStateException(r.id + " captureContent returned null");
        Bitmap flattened = Bitmap.createBitmap(PAGE_W, PAGE_H, Bitmap.Config.ARGB_8888);
        Canvas flattenCanvas = new Canvas(flattened);
        flattenCanvas.drawColor(0xffffffff);
        flattenCanvas.drawBitmap(bitmap, 0, 0, null);
        r.bitmap = flattened;
        FileOutputStream png = new FileOutputStream(new File(outDir, r.pngName));
        if (!flattened.compress(Bitmap.CompressFormat.PNG, 100, png)) throw new IllegalStateException(r.id + " PNG compression failed");
        png.close();
        r.mask = darkMask(flattened);
        r.darkPixels = countTrue(r.mask);
        if (r.darkPixels < 1000) throw new IllegalStateException(r.id + " capture appears blank: " + r.darkPixels);
        call(view, "close", new Class[]{});
        call(note, "close", new Class[]{});

        Object read = noteC.getConstructor(Context.class, String.class, int.class, int.class)
                .newInstance(ctx, doc.getAbsolutePath(), PAGE_W, PAGE_H);
        if ((Integer) call(read, "getPageCount", new Class[]{}) != 1) throw new IllegalStateException(r.id + " readback page count");
        Object readPage = call(read, "getPage", new Class[]{int.class}, 0);
        r.readbackObjects = (Integer) call(readPage, "getObjectCount", new Class[]{boolean.class}, false);
        ArrayList<?> objects = (ArrayList<?>) call(readPage, "getObjectList", new Class[]{});
        if (r.readbackObjects != 30 || objects.size() != 30) throw new IllegalStateException(r.id + " readback object count");
        int readbackPoints = 0;
        int readIndex = 0;
        for (Object o : objects) {
            if (!strokeC.isInstance(o)) throw new IllegalStateException(r.id + " non-stroke object " + o.getClass());
            if (!GLYPH_PEN.equals(call(o, "getPenName", new Class[]{}))) throw new IllegalStateException(r.id + " wrong pen");
            float size = (Float) call(o, "getPenSize", new Class[]{});
            if (Math.abs(size - specs.get(readIndex).penSize) > 0.001f) throw new IllegalStateException(r.id + " wrong pen size " + size);
            PointF[] pts = (PointF[]) call(o, "getPoints", new Class[]{});
            float[] pressures = (float[]) call(o, "getPressures", new Class[]{});
            StrokeSpec spec = specs.get(readIndex);
            if (pts.length != spec.xs.length || pressures.length != spec.xs.length) {
                throw new IllegalStateException(r.id + " readback point count mismatch " + pts.length + " vs " + spec.xs.length);
            }
            for (int k = 0; k < pressures.length; k++) {
                r.readbackMaxPressureDiff = Math.max(r.readbackMaxPressureDiff, Math.abs(pressures[k] - spec.pressures[k]));
                r.readbackMaxPointDiff = Math.max(r.readbackMaxPointDiff,
                        (float) Math.hypot(pts[k].x - spec.xs[k], pts[k].y - spec.ys[k]));
            }
            if (r.readbackMaxPressureDiff > 0.02f) {
                throw new IllegalStateException(r.id + " readback pressure mismatch obj=" + readIndex
                        + " maxDiff=" + r.readbackMaxPressureDiff);
            }
            if (r.readbackMaxPointDiff > 1.5f) {
                throw new IllegalStateException(r.id + " readback point mismatch obj=" + readIndex
                        + " maxDiff=" + r.readbackMaxPointDiff);
            }
            readbackPoints += pts.length;
            readIndex++;
        }
        if (readbackPoints != r.points) throw new IllegalStateException(r.id + " readback total points " + readbackPoints + " vs " + r.points);
        call(read, "close", new Class[]{});
        return r;
    }

    static final String GLYPH_PEN = "com.samsung.android.sdk.pen.pen.preload.InkPen2";

    static JSONObject resultJson(Result r) throws Exception {
        JSONObject j = new JSONObject();
        j.put("id", r.id); j.put("styleKey", r.hand.key); j.put("label", r.hand.label);
        j.put("text", TEXT);
        j.put("document", r.docName); j.put("png", r.pngName);
        j.put("width", PAGE_W); j.put("height", PAGE_H);
        j.put("pen", GLYPH_PEN); j.put("penSize", (double) r.penSizeMin);
        j.put("penSizeRatioOfCell", (double) (r.penSizeMin / (float) Math.max(CELL_W, CELL_H)));
        j.put("color", String.format("#%08X", COLOR));
        j.put("sourceStrokes", r.expectedStrokes);
        j.put("strokesPerChar", new JSONArray(Arrays.asList(
                r.charStrokes[0], r.charStrokes[1], r.charStrokes[2], r.charStrokes[3], r.charStrokes[4])));
        j.put("densifiedPoints", r.points);
        j.put("nativeReadbackPages", 1);
        j.put("nativeReadbackStrokeObjects", r.readbackObjects);
        j.put("pressureMin", (double) r.minPressure);
        j.put("pressureMax", (double) r.maxPressure);
        j.put("readbackMaxPressureDiff", (double) r.readbackMaxPressureDiff);
        j.put("readbackMaxPointDiff", (double) r.readbackMaxPointDiff);
        j.put("maxGap", (double) r.maxGap);
        j.put("maxPressureJump", (double) r.maxPressureJump);
        j.put("maxWidthJump", (double) r.maxWidthJump);
        j.put("inkLength", r.inkLength);
        j.put("captureDarkPixels", r.darkPixels);
        j.put("refDarkPixels", r.refDarkPixels);
        j.put("meanRenderedStrokeWidthPx", r.darkPixels / Math.max(1.0, r.inkLength));
        j.put("refMeanRenderedStrokeWidthPx", r.refDarkPixels / Math.max(1.0, r.inkLength));
        j.put("refToOutputInkCoverageWithin1px", r.refToOut1);
        j.put("outputToRefInkCoverageWithin1px", r.outToRef1);
        j.put("refToOutputInkCoverageWithin2px", r.refToOut2);
        j.put("outputToRefInkCoverageWithin2px", r.outToRef2);
        j.put("refToOutputInkCoverageWithin4px", r.refToOut);
        j.put("outputToRefInkCoverageWithin4px", r.outToRef);
        j.put("characters", r.charJson);
        j.put("strokes", r.strokesJson);
        j.put("validation", "native-capture-and-readback-pass");
        return j;
    }


    /** Minimal self-contained 5x7 bitmap font for board header labels (no system fonts). */
    static final String[][] FONT_5X7 = {
        {"A","01110","10001","10001","11111","10001","10001","10001"},
        {"B","11110","10001","10001","11110","10001","10001","11110"},
        {"C","01110","10001","10000","10000","10000","10001","01110"},
        {"D","11110","10001","10001","10001","10001","10001","11110"},
        {"E","11111","10000","10000","11110","10000","10000","11111"},
        {"F","11111","10000","10000","11110","10000","10000","10000"},
        {"G","01110","10001","10000","10111","10001","10001","01111"},
        {"H","10001","10001","10001","11111","10001","10001","10001"},
        {"I","01110","00100","00100","00100","00100","00100","01110"},
        {"J","00111","00010","00010","00010","00010","10010","01100"},
        {"K","10001","10010","10100","11000","10100","10010","10001"},
        {"L","10000","10000","10000","10000","10000","10000","11111"},
        {"M","10001","11011","10101","10101","10001","10001","10001"},
        {"N","10001","11001","10101","10011","10001","10001","10001"},
        {"O","01110","10001","10001","10001","10001","10001","01110"},
        {"P","11110","10001","10001","11110","10000","10000","10000"},
        {"Q","01110","10001","10001","10001","10101","10010","01101"},
        {"R","11110","10001","10001","11110","10100","10010","10001"},
        {"S","01111","10000","10000","01110","00001","00001","11110"},
        {"T","11111","00100","00100","00100","00100","00100","00100"},
        {"U","10001","10001","10001","10001","10001","10001","01110"},
        {"V","10001","10001","10001","10001","10001","01010","00100"},
        {"W","10001","10001","10001","10101","10101","10101","01010"},
        {"X","10001","10001","01010","00100","01010","10001","10001"},
        {"Y","10001","10001","01010","00100","00100","00100","00100"},
        {"Z","11111","00001","00010","00100","01000","10000","11111"},
        {"0","01110","10001","10011","10101","11001","10001","01110"},
        {"1","00100","01100","00100","00100","00100","00100","01110"},
        {"2","01110","10001","00001","00010","00100","01000","11111"},
        {"3","11110","00001","00001","01110","00001","00001","11110"},
        {"4","00010","00110","01010","10010","11111","00010","00010"},
        {"5","11111","10000","11110","00001","00001","10001","01110"},
        {"6","00110","01000","10000","11110","10001","10001","01110"},
        {"7","11111","00001","00010","00100","01000","01000","01000"},
        {"8","01110","10001","10001","01110","10001","10001","01110"},
        {"9","01110","10001","10001","01111","00001","00010","01100"},
        {"-","00000","00000","00000","11111","00000","00000","00000"},
        {".","00000","00000","00000","00000","00000","01100","01100"},
        {"+","00000","00100","00100","11111","00100","00100","00000"},
        {"/","00001","00010","00010","00100","01000","01000","10000"},
        {"(","00010","00100","01000","01000","01000","00100","00010"},
        {")","01000","00100","00010","00010","00010","00100","01000"},
        {":","00000","00100","00100","00000","00100","00100","00000"},
        {" ","00000","00000","00000","00000","00000","00000","00000"}
    };

    static void drawBitmapLabel(Canvas c, Paint p, String text, int x, int top, int scale) {
        String up = text.toUpperCase();
        int cx = x;
        for (int ci = 0; ci < up.length(); ci++) {
            char ch = up.charAt(ci);
            String[] glyph = null;
            for (String[] g : FONT_5X7) if (g[0].charAt(0) == ch) { glyph = g; break; }
            if (glyph == null) { cx += 6 * scale; continue; }
            for (int row = 0; row < 7; row++) {
                String bits = glyph[row + 1];
                for (int col = 0; col < 5; col++) {
                    if (bits.charAt(col) == '1') {
                        c.drawRect(cx + col * scale, top + row * scale,
                                cx + (col + 1) * scale, top + (row + 1) * scale, p);
                    }
                }
            }
            cx += 6 * scale;
        }
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> options = new HashMap<String, String>();
        for (int i = 0; i + 1 < args.length; i += 2) options.put(args[i], args[i + 1]);
        String notesApk = options.get("--notes"), libDir = options.get("--libs");
        File outDir = new File(options.get("--out")); outDir.mkdirs();
        File refFile = new File(options.get("--ref"));
        String commit = options.containsKey("--commit") ? options.get("--commit") : "unknown";
        File runtimeDir = options.containsKey("--runtime") ? new File(options.get("--runtime")) : new File(outDir, "runtime");
        runtimeDir.mkdirs();
        if (!refFile.isFile()) throw new IllegalArgumentException("missing reference sheet " + refFile);
        Bitmap refSheet = BitmapFactory.decodeFile(refFile.getAbsolutePath());
        if (refSheet == null || refSheet.getWidth() != PAGE_W || refSheet.getHeight() != PAGE_H * 3 + 24 * 2) {
            throw new IllegalArgumentException("unexpected reference sheet dimensions");
        }
        Looper.prepareMainLooper();
        Object at = Class.forName("android.app.ActivityThread").getMethod("systemMain").invoke(null);
        Context base = (Context) at.getClass().getMethod("getSystemContext").invoke(at);
        PreviewContext ctx = new PreviewContext(base, runtimeDir, notesApk, libDir);
        dalvik.system.DexClassLoader cl = new dalvik.system.DexClassLoader(notesApk,
                new File(outDir, "runtime/optimized").getAbsolutePath(), libDir, NativeAppearanceMain.class.getClassLoader());
        ctx.notesLoader = cl;
        initializeSpen(ctx, cl);
        SamsungBridge.init(cl);

        Bitmap[] refs = new Bitmap[3];
        for (int i = 0; i < 3; i++) {
            refs[i] = Bitmap.createBitmap(refSheet, 0, i * (PAGE_H + 24), PAGE_W, PAGE_H);
            FileOutputStream ro = new FileOutputStream(new File(outDir, "ref-" + IDS[i] + ".png"));
            if (!refs[i].compress(Bitmap.CompressFormat.PNG, 100, ro)) throw new IllegalStateException("ref crop compress failed");
            ro.close();
        }

        ArrayList<Result> results = new ArrayList<Result>();
        for (HandStyle hs : HandStyle.all()) {
            System.out.println("render " + idFor(hs) + " (" + hs.key + ") ...");
            System.out.flush();
            Result r = renderCandidate(ctx, cl, hs, outDir);
            int idx = results.size();
            boolean[] refMask = darkMask(refs[idx]);
            r.refDarkPixels = countTrue(refMask);
            boolean[] refDil = dilate(refMask, PAGE_W, PAGE_H, DIFF_RADIUS);
            boolean[] outDil = dilate(r.mask, PAGE_W, PAGE_H, DIFF_RADIUS);
            r.refToOut = overlapFraction(refMask, outDil);
            r.outToRef = overlapFraction(r.mask, refDil);
            r.refToOut1 = overlapFraction(refMask, dilate(r.mask, PAGE_W, PAGE_H, 1));
            r.outToRef1 = overlapFraction(r.mask, dilate(refMask, PAGE_W, PAGE_H, 1));
            r.refToOut2 = overlapFraction(refMask, dilate(r.mask, PAGE_W, PAGE_H, 2));
            r.outToRef2 = overlapFraction(r.mask, dilate(refMask, PAGE_W, PAGE_H, 2));
            for (int ci = 0; ci < TEXT.length(); ci++) {
                int x0 = MARGIN_X + ci * (CELL_W + GAP) - 6;
                int x1 = x0 + CELL_W + 12;
                int[] rb = bbox(refMask, PAGE_W, x0, x1, PAGE_H);
                int[] ob = bbox(r.mask, PAGE_W, x0, x1, PAGE_H);
                JSONObject cj = new JSONObject();
                cj.put("char", String.valueOf(TEXT.charAt(ci)));
                cj.put("cellLeft", MARGIN_X + ci * (CELL_W + GAP));
                cj.put("cellWidth", CELL_W); cj.put("cellHeight", CELL_H);
                cj.put("referenceBBox", bboxJson(rb));
                cj.put("outputBBox", bboxJson(ob));
                cj.put("centerDx", ((ob[0] + ob[2]) - (rb[0] + rb[2])) / 2.0);
                cj.put("centerDy", ((ob[1] + ob[3]) - (rb[1] + rb[3])) / 2.0);
                cj.put("widthDelta", (ob[2] - ob[0]) - (rb[2] - rb[0]));
                cj.put("heightDelta", (ob[3] - ob[1]) - (rb[3] - rb[1]));
                r.charJson.put(cj);
            }
            results.add(r);
            System.out.println("PASS " + r.id + " strokes=" + r.expectedStrokes + " points=" + r.points
                    + " readback=" + r.readbackObjects + " penSize=" + r.penSizeMin
                    + " gap=" + r.maxGap + " pJump=" + r.maxPressureJump + " wJump=" + r.maxWidthJump
                    + " dark=" + r.darkPixels + " refDark=" + r.refDarkPixels
                    + " cov1=" + String.format("%.3f/%.3f", r.refToOut1, r.outToRef1)
                    + " cov2=" + String.format("%.3f/%.3f", r.refToOut2, r.outToRef2)
                    + " cov4=" + String.format("%.3f/%.3f", r.refToOut, r.outToRef));
            System.out.flush();
        }

        // Comparison board: for each candidate, Ruihui reference on top,
        // current v112 output below. Labels live in header strips only; the
        // 1628x380 rendered pages are copied untouched at full resolution.
        int blockH = HEADER_H + PAGE_H + HEADER_H + PAGE_H;
        int boardH = 3 * blockH + 2 * ROW_SEP;
        Bitmap board = Bitmap.createBitmap(PAGE_W, boardH, Bitmap.Config.ARGB_8888);
        Canvas bc = new Canvas(board);
        bc.drawColor(0xffffffff);
        Paint labelPaint = new Paint();
        labelPaint.setColor(0xff333333);
        Paint headerBg = new Paint();
        headerBg.setColor(0xfff2f4f7);
        Paint sepPaint = new Paint();
        sepPaint.setColor(0xffeeeeee);
        JSONArray candidatesJson = new JSONArray();
        int y = 0;
        for (int i = 0; i < results.size(); i++) {
            Result r = results.get(i);
            bc.drawRect(0, y, PAGE_W, y + HEADER_H, headerBg);
            drawBitmapLabel(bc, labelPaint, "REF  RUIHUI COMPARISON.PNG  -  " + r.id, 16, y + 6, 3);
            y += HEADER_H;
            bc.drawBitmap(refs[i], 0, y, null);
            y += PAGE_H;

            bc.drawRect(0, y, PAGE_W, y + HEADER_H, headerBg);
            drawBitmapLabel(bc, labelPaint, "V112 OUTPUT - " + r.id + " - HANDWRITTENGLYPHS+HANDSTYLE+HANDSTROKEBUILDER+SAMSUNGBRIDGE", 16, y + 6, 3);
            y += HEADER_H;
            bc.drawBitmap(r.bitmap, 0, y, null);
            y += PAGE_H;

            if (i + 1 < results.size()) {
                bc.drawRect(0, y, PAGE_W, y + ROW_SEP, sepPaint);
                y += ROW_SEP;
            }
            candidatesJson.put(resultJson(r));
        }
        FileOutputStream sheet = new FileOutputStream(new File(outDir, "board.png"));
        if (!board.compress(Bitmap.CompressFormat.PNG, 100, sheet)) throw new IllegalStateException("board compress failed");
        sheet.close();

        JSONObject pairDiff = new JSONObject();
        for (int a = 0; a < results.size(); a++) {
            for (int b = a + 1; b < results.size(); b++) {
                boolean[] ma = results.get(a).mask, mb = results.get(b).mask;
                int diff = 0;
                for (int k = 0; k < ma.length; k++) if (ma[k] != mb[k]) diff++;
                pairDiff.put(results.get(a).id + "_vs_" + results.get(b).id, diff);
            }
        }
        JSONObject report = new JSONObject();
        report.put("commit", commit);
        report.put("text", TEXT);
        report.put("generator", "com.ruisui.fangsong.core.HandWrittenGlyphs + HandStyle + HandStrokeBuilder + com.ruisui.fangsong.SamsungBridge.createStroke -> real SpenObjectStroke/InkPen2 write-back");
        report.put("layout", "same 1628x380 page and 260x234 cells as the Ruihui reference; 30 logical strokes");
        report.put("referenceSheet", "comparison.png from fangsong-native-preview-worktree-20261217.tar.gz");
        report.put("board", "board.png");
        report.put("boardNote", "Per candidate: Ruihui reference crop on top, current v112 output below. Header labels use a harness-internal 5x7 bitmap font (no system fonts, no Pillow); full-resolution 1628x380 bitmaps untouched.");
        report.put("candidatePairDiffPixels", pairDiff);
        report.put("candidates", candidatesJson);
        writeUtf8(new File(outDir, "validation.json"), report.toString(2));
        System.out.println("ALL PASS: 3 candidates, 30 native SpenObjectStroke objects each; board.png, per-candidate PNGs, ref crops and validation.json written.");
        System.out.flush();
        System.exit(0);
    }
}
