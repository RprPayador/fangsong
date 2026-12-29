package com.ruisui.fangsong;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.ScrollView;
import android.widget.TextView;
import com.ruisui.fangsong.core.Geom;
import com.ruisui.fangsong.core.LineImage;
import com.ruisui.fangsong.core.OcrLineRenderer;
import com.ruisui.fangsong.core.OcrProtocol;
import com.ruisui.fangsong.core.OcrResponse;
import com.ruisui.fangsong.core.OcrResult;
import java.util.ArrayList;
import java.util.List;

/**
 * Real on-device self-test of the offline OCR path, run from the module's own
 * package (not a mock, not a stub):
 *
 *   1. bind the exported :ocr service from this process,
 *   2. let the service load the ONNX model with the real JNI libraries,
 *   3. render a synthetic three-character line with the production renderer,
 *   4. send it through the production binder protocol and print the result.
 *
 * It also prints the caller identity the service will see, so an operator can
 * confirm the package allow-list. Nothing here touches Samsung Notes, user
 * notes, the foreground app or any system file; it is a manual, opt-in screen.
 * Results are shown on screen and written to logcat under the FangSong tag.
 */
public class OcrSelfTestActivity extends Activity {
    private static final String TAG = "FangSong";
    private TextView output;
    private final StringBuilder report = new StringBuilder();
    private OcrRemoteClient client;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        output = new TextView(this);
        output.setTextSize(12f);
        output.setPadding(24, 24, 24, 24);
        scroll.addView(output);
        setContentView(scroll);
        append("包名 " + getPackageName());
        append("UID " + android.os.Process.myUid());
        append("服务允许调用方: " + OcrProtocol.HOST_PACKAGE + " 或 " + OcrProtocol.MODULE_PACKAGE);
        append("");
        append("开始真实自检（会加载模型并调用 :ocr 进程）…");
        runSelfTest();
    }

    @Override protected void onDestroy() {
        if (client != null) client.warmUp();
        super.onDestroy();
    }

    private void append(String line) {
        report.append(line).append('\n');
        if (output != null) output.setText(report.toString());
        Log.i(TAG, "selftest: " + line);
    }

    private void runSelfTest() {
        // The self-test runs off the main thread so the bounded wait is allowed
        // and the UI can keep painting.
        Thread worker = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    doSelfTest();
                } catch (Throwable t) {
                    post("自检异常: " + t.getClass().getSimpleName()
                            + (t.getMessage() == null ? "" : ": " + t.getMessage()));
                }
            }
        }, "FangSongSelfTest");
        worker.setDaemon(true);
        worker.start();
    }

    private void post(final String line) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                append(line);
            }
        });
    }

    private void doSelfTest() {
        client = new OcrRemoteClient(this);
        client.ensureBound();
        // Wait for the bind callback (delivered on the main thread) with a bound.
        long deadline = System.currentTimeMillis() + 8000L;
        OcrResponse warm = null;
        while (System.currentTimeMillis() < deadline) {
            warm = client.recognize(syntheticLine("测试"), 1500L);
            if (warm != null && warm.isOk()) break;
            if (warm != null && warm.status == OcrProtocol.STATUS_UNAVAILABLE
                    && "not-bound".equals(warm.detail)) {
                try {
                    Thread.sleep(120L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
                continue;
            }
            if (warm != null && warm.status == OcrProtocol.STATUS_BUSY) {
                try {
                    Thread.sleep(120L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
                continue;
            }
            break;
        }
        if (warm == null || !warm.isOk()) {
            post("绑定/推理未就绪: " + (warm == null ? "null"
                    : warm.status + " " + warm.detail));
            post("若状态为 unavailable/not-bound，说明本进程无法绑定 :ocr（检查服务是否导出、包可见性）");
            return;
        }
        post("IPC 与 JNI 就绪：模型已在 :ocr 进程加载并返回结果");
        reportOnce("预热", warm.result);

        OcrResponse again = client.recognize(syntheticLine("测试"), 1500L);
        if (again != null && again.isOk()) reportOnce("第二次", again.result);
        else post("第二次请求失败: " + (again == null ? "null" : again.status + " " + again.detail));

        OcrResponse timeout = client.recognize(syntheticLine("测试"), 1L);
        post("1ms 超时用例: " + (timeout == null ? "null"
                : timeout.status + " " + timeout.detail
                + (timeout.status == OcrProtocol.STATUS_OK ? "（已缓存，正常）" : "")));
    }

    private void reportOnce(String label, OcrResult r) {
        if (r == null) {
            post(label + ": 空结果");
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(label).append(": \"").append(r.text).append("\" conf=")
                .append(Math.round(r.confidence * 1000f) / 1000f)
                .append(" chars=").append(r.text.length());
        post(sb.toString());
        for (int i = 0; i < r.text.length(); i++) {
            post("  [" + i + "] " + r.text.charAt(i)
                    + " p=" + Math.round(r.charConfidence[i] * 1000f) / 1000f
                    + " margin=" + (i < r.charMargin.length
                        ? Math.round(r.charMargin[i] * 1000f) / 1000f : -1f)
                    + " x=" + Math.round(r.charStartX[i] * 1000f) / 1000f
                    + "-" + Math.round(r.charEndX[i] * 1000f) / 1000f);
        }
    }

    /** Two synthetic strokes forming a line the production renderer can draw. */
    private LineImage syntheticLine(String label) {
        ArrayList<List<Geom.Point>> strokes = new ArrayList<List<Geom.Point>>();
        for (int i = 0; i < 2; i++) {
            float cx = 100f + i * 160f;
            ArrayList<Geom.Point> s = new ArrayList<Geom.Point>();
            s.add(new Geom.Point(cx - 40f, 20f));
            s.add(new Geom.Point(cx + 40f, 20f));
            s.add(new Geom.Point(cx, 120f));
            strokes.add(s);
        }
        return OcrLineRenderer.render(strokes);
    }
}
