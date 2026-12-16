package com.ruisui.fangsong;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.ruisui.fangsong.core.ControlProtocol;

/** A real launcher entry for users who should never need adb to stay safe. */
public class ControlActivity extends Activity {
    private TextView stateView;
    private final Handler handler = new Handler();

    private TextView text(String value, float size, int color) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setGravity(Gravity.START);
        v.setPadding(0, 12, 0, 12);
        return v;
    }

    private Button button(String value, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(value);
        b.setTextSize(20);
        b.setMinHeight(120);
        b.setOnClickListener(listener);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, 12, 0, 12);
        b.setLayoutParams(p);
        return b;
    }

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(28 * getResources().getDisplayMetrics().density);
        content.setPadding(pad, pad, pad, pad);
        content.addView(text("仿宋手写开关", 30, Color.rgb(25, 25, 25)));
        content.addView(text("安全重建最小版：仅作用于三星笔记，自动转换默认关闭。开启后只处理新增中文笔画，连续 2.5 秒无新笔画才转换；不确定时保留原笔迹。", 18,
                Color.rgb(70, 70, 70)));
        stateView = text("正在读取三星笔记中的开关状态…", 22, Color.rgb(25, 25, 25));
        content.addView(stateView);
        content.addView(button("关闭自动转换（安全）", new View.OnClickListener() {
            @Override public void onClick(View v) { setAuto(false); }
        }));
        content.addView(button("开启自动转换", new View.OnClickListener() {
            @Override public void onClick(View v) { setAuto(true); }
        }));
        content.addView(button("撤销最近一次仿宋转换", new View.OnClickListener() {
            @Override public void onClick(View v) { undoLast(); }
        }));
        content.addView(text("撤销仅作用于当前 Samsung Notes 页面、当前 Notes 进程内最近一次转换；退出 Notes 或切换页面后历史清空。", 16,
                Color.rgb(100, 100, 100)));
        content.addView(button("打开三星笔记", new View.OnClickListener() {
            @Override public void onClick(View v) { openNotes(); }
        }));
        content.addView(text("控制广播受同签名权限保护：只有本模块 App 可控制，第三方 App 和普通 adb shell 无法 on/off/undo。仅支持 status / on / off / undo，开关会持久保存。", 16,
                Color.rgb(100, 100, 100)));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        scroll.setBackgroundColor(Color.WHITE);
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        if (stateView != null) queryStatus();
    }

    private void openNotes() {
        // Prefer the explicit normal Notes home (MemoListActivity). The package
        // launcher intent can be null on this tablet, while am start -n with
        // this component works. Never open a fixed test note/editor activity
        // and never use an implicit cross-app intent.
        Intent launch = new Intent(Intent.ACTION_MAIN);
        launch.addCategory(Intent.CATEGORY_LAUNCHER);
        launch.setComponent(new ComponentName(
                ControlProtocol.NOTES_PACKAGE, ControlProtocol.NOTES_HOME_ACTIVITY));
        try {
            startActivity(launch);
            return;
        } catch (ActivityNotFoundException first) {
            // Reliable package-scoped fallback to the launcher entry.
            Intent fallback = getPackageManager()
                    .getLaunchIntentForPackage(ControlProtocol.NOTES_PACKAGE);
            if (fallback != null) {
                fallback.setPackage(ControlProtocol.NOTES_PACKAGE);
                try {
                    startActivity(fallback);
                    return;
                } catch (ActivityNotFoundException | SecurityException ignored) {}
            }
            Toast.makeText(this, "找不到三星笔记", Toast.LENGTH_LONG).show();
        }
    }

    private boolean hasControlPermission() {
        return checkSelfPermission(ControlProtocol.PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    private void setAuto(boolean enabled) {
        if (!hasControlPermission()) {
            stateView.setText("缺少同签名控制权限，无法发送开关指令。");
            return;
        }
        Intent intent = new Intent(ControlProtocol.ACTION)
                .putExtra(ControlProtocol.EXTRA_OP, enabled ? ControlProtocol.OP_ON : ControlProtocol.OP_OFF);
        stateView.setText(enabled ? "正在请求开启…" : "正在请求关闭…");
        stateView.setTextColor(Color.rgb(25, 25, 25));
        // Sender-side permission is granted by uses-permission in our own
        // manifest; the receiver checks it via broadcastPermission. Use an
        // ordered broadcast so the UI only reports the confirmed Notes state.
        sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                Bundle extras = getResultExtras(false);
                if (getResultCode() != ControlProtocol.RESULT_HANDLED || extras == null
                        || !extras.containsKey(ControlProtocol.EXTRA_AUTO)) {
                    stateView.setText("未收到三星笔记回应，开关状态未确认。请先打开三星笔记，再返回这里操作。");
                    stateView.setTextColor(Color.rgb(170, 85, 0));
                    return;
                }
                boolean actual = extras.getBoolean(ControlProtocol.EXTRA_AUTO, false);
                if (actual == enabled) {
                    stateView.setText(actual
                            ? "已开启自动转换（Notes 已确认）。"
                            : "已关闭自动转换（安全，Notes 已确认）。");
                    stateView.setTextColor(actual ? Color.rgb(170, 85, 0) : Color.rgb(0, 110, 55));
                } else {
                    stateView.setText("Notes 返回的开关状态与请求不一致：auto=" + actual);
                    stateView.setTextColor(Color.rgb(170, 85, 0));
                }
            }
        }, handler, Activity.RESULT_CANCELED, null, null);
    }

    private void queryStatus() {
        if (!hasControlPermission()) {
            stateView.setText("缺少同签名控制权限，无法查询状态。");
            return;
        }
        Intent intent = new Intent(ControlProtocol.ACTION)
                .putExtra(ControlProtocol.EXTRA_OP, ControlProtocol.OP_STATUS);
        // Receiver permission is deliberately null: Notes does not hold and
        // must not be asked to declare this module permission.
        sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                Bundle extras = getResultExtras(false);
                if (getResultCode() != ControlProtocol.RESULT_HANDLED || extras == null
                        || !extras.containsKey(ControlProtocol.EXTRA_AUTO)) {
                    stateView.setText("未收到三星笔记回应。请先打开三星笔记，再返回这里操作。");
                    return;
                }
                boolean enabled = extras.getBoolean(ControlProtocol.EXTRA_AUTO, false);
                stateView.setText(enabled ? "当前：自动转换已开启" : "当前：自动转换已关闭（安全）");
                stateView.setTextColor(enabled ? Color.rgb(170, 85, 0) : Color.rgb(0, 110, 55));
            }
        }, handler, Activity.RESULT_CANCELED, null, null);
    }

    private void undoLast() {
        if (!hasControlPermission()) {
            stateView.setText("缺少同签名控制权限，无法发送撤销指令。");
            return;
        }
        Intent intent = new Intent(ControlProtocol.ACTION)
                .putExtra(ControlProtocol.EXTRA_OP, ControlProtocol.OP_UNDO);
        stateView.setText("正在撤销最近一次转换…");
        stateView.setTextColor(Color.rgb(25, 25, 25));
        // Same signature-protected ordered broadcast chain; receiverPermission
        // stays null so Notes does not need to declare this permission.
        sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                Bundle extras = getResultExtras(false);
                if (getResultCode() != ControlProtocol.RESULT_HANDLED || extras == null
                        || !extras.containsKey(ControlProtocol.EXTRA_UNDO_RESULT)) {
                    stateView.setText("未收到三星笔记回应，无法确认撤销结果。请先打开三星笔记，再返回这里操作。");
                    return;
                }
                String result = extras.getString(ControlProtocol.EXTRA_UNDO_RESULT);
                if (ControlProtocol.UNDO_OK.equals(result)) {
                    stateView.setText("撤销成功：已恢复当前页面最近一次转换的原笔迹。");
                    stateView.setTextColor(Color.rgb(0, 110, 55));
                } else if (ControlProtocol.UNDO_NONE.equals(result)) {
                    stateView.setText("无可撤销：当前页面没有本进程内最近一次转换。");
                    stateView.setTextColor(Color.rgb(100, 100, 100));
                } else {
                    stateView.setText("撤销失败：未能确认原笔迹恢复，请保持页面并查看日志。");
                    stateView.setTextColor(Color.rgb(170, 85, 0));
                }
            }
        }, handler, Activity.RESULT_CANCELED, null, null);
    }
}
