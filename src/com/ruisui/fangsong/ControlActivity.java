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
import com.ruisui.fangsong.core.HandStyle;
import com.ruisui.fangsong.core.InkStyle;
import com.ruisui.fangsong.core.SelectionMode;
import com.ruisui.fangsong.core.ToolbarLayoutSpec;

/** A real launcher entry for users who should never need adb to stay safe. */
public class ControlActivity extends Activity {
    private TextView stateView;
    private TextView styleView;
    private TextView handView;
    private TextView featureView;
    private TextView selectionView;
    private String currentSelectionMode = SelectionMode.OFF;
    private String currentStyle = InkStyle.KEY_STANDARD;
    private boolean currentMixed = false;
    private boolean currentFormula = false;
    private final Handler handler = new Handler();

    private int dp(float value) {
        return ToolbarLayoutSpec.dpToPx(value, getResources().getDisplayMetrics().density);
    }

    private TextView text(String value, float size, int color) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setGravity(Gravity.START);
        int vPad = dp(6f);
        v.setPadding(0, vPad, 0, vPad);
        return v;
    }

    private Button button(String value, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(value);
        b.setTextSize(20);
        b.setMinHeight(dp(60f));
        b.setOnClickListener(listener);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        int vMargin = dp(6f);
        p.setMargins(0, vMargin, 0, vMargin);
        b.setLayoutParams(p);
        return b;
    }

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(28f);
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
        handView = text("字迹候选：读取中…", 20, Color.rgb(25, 25, 25));
        content.addView(handView);
        for (HandStyle hand : HandStyle.all()) {
            final String handKey = hand.key;
            content.addView(button("字迹：" + hand.label + " — " + hand.description,
                    new View.OnClickListener() {
                @Override public void onClick(View v) { setHandStyle(handKey); }
            }));
        }
        content.addView(text("字迹候选只改字形摆放与行气（工整均衡 / 自然微斜 / 紧凑连势），笔画仍由同一个 Notes 笔画生成器写出；切换后新写的字才生效。", 16,
                Color.rgb(100, 100, 100)));
        styleView = text("笔形：读取中…", 20, Color.rgb(25, 25, 25));
        content.addView(styleView);
        for (InkStyle style : InkStyle.all()) {
            final String key = style.key;
            content.addView(button("笔形：" + style.label + " — " + style.description,
                    new View.OnClickListener() {
                @Override public void onClick(View v) { setInkStyle(key); }
            }));
        }
        featureView = text("公式与混排：读取中…", 20, Color.rgb(25, 25, 25));
        content.addView(featureView);
        content.addView(button("开启安全混排中文转换", new View.OnClickListener() {
            @Override public void onClick(View v) { setFeature(ControlProtocol.OP_MIXED, true); }
        }));
        content.addView(button("关闭安全混排中文转换", new View.OnClickListener() {
            @Override public void onClick(View v) { setFeature(ControlProtocol.OP_MIXED, false); }
        }));
        content.addView(button("开启公式转换（实验，默认关闭）", new View.OnClickListener() {
            @Override public void onClick(View v) { setFeature(ControlProtocol.OP_FORMULA, true); }
        }));
        content.addView(button("关闭公式转换（安全）", new View.OnClickListener() {
            @Override public void onClick(View v) { setFeature(ControlProtocol.OP_FORMULA, false); }
        }));
        content.addView(text("混排只替换映射可靠的连续中文段，英文/数字/标点保持原笔迹；公式仅在 HME 模型存在、结果可验证时替换，否则保留原笔迹。公式与混排默认关闭。", 16,
                Color.rgb(100, 100, 100)));
        selectionView = text("框选转换入口：读取中…", 20, Color.rgb(25, 25, 25));
        content.addView(selectionView);
        content.addView(button("仿宋选区转换：开/关（矩形+套索都接受）", new View.OnClickListener() {
            @Override public void onClick(View v) {
                setSelectionMode(SelectionMode.isAreaMode(currentSelectionMode)
                        ? SelectionMode.OFF : SelectionMode.ON);
            }
        }));
        content.addView(button("选择转换：关闭（恢复自动）", new View.OnClickListener() {
            @Override public void onClick(View v) { setSelectionMode(SelectionMode.OFF); }
        }));
        content.addView(button("选择转换：矩形框选", new View.OnClickListener() {
            @Override public void onClick(View v) { setSelectionMode(SelectionMode.RECT); }
        }));
        content.addView(button("选择转换：套索框选", new View.OnClickListener() {
            @Override public void onClick(View v) { setSelectionMode(SelectionMode.LASSO); }
        }));
        content.addView(text("工具栏上的「仿宋」按钮现在是一个开关：开启后同时接受三星原生矩形与套索的真实选区，无需再切模块形状；此处的矩形/套索按钮仅用于兼容旧偏好值。开关打开时暂停自动转换，选中区域后一次事务替换；公式输出为可擦除的普通笔画对象。", 16,
                Color.rgb(100, 100, 100)));
        content.addView(text("撤销仅作用于当前 Samsung Notes 页面、当前 Notes 进程内最近一次转换；退出 Notes 或切换页面后历史清空。", 16,
                Color.rgb(100, 100, 100)));
        content.addView(button("打开三星笔记", new View.OnClickListener() {
            @Override public void onClick(View v) { openNotes(); }
        }));
        content.addView(text("控制广播受同签名权限保护：只有本模块 App 可控制，第三方 App 和普通 adb shell 无法 on/off/undo。仅支持 status / on / off / undo / inkstyle / handstyle / mixed / formula，设置会持久保存。", 16,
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
                currentStyle = extras.getString(ControlProtocol.EXTRA_INK_STYLE, InkStyle.KEY_STANDARD);
                String handKey = extras.getString(ControlProtocol.EXTRA_HAND_STYLE, HandStyle.KEY_REGULAR);
                HandStyle hand = HandStyle.byKey(handKey);
                handView.setText("当前字迹候选：" + hand.label + "（" + hand.description + "）");
                currentMixed = extras.getBoolean(ControlProtocol.EXTRA_MIXED, false);
                currentFormula = extras.getBoolean(ControlProtocol.EXTRA_FORMULA, false);
                InkStyle style = InkStyle.byKey(currentStyle);
                styleView.setText("当前笔形：" + style.label + "（" + style.description + "）");
                featureView.setText("当前：混排" + (currentMixed ? "已开启" : "已关闭")
                        + "，公式" + (currentFormula ? "已开启（实验）" : "已关闭（安全）"));
                featureView.setTextColor(currentFormula ? Color.rgb(170, 85, 0) : Color.rgb(0, 110, 55));
                currentSelectionMode = SelectionMode.byKey(
                        extras.getString(ControlProtocol.EXTRA_SELECTION_MODE, SelectionMode.OFF));
                selectionView.setText("框选转换入口：" + SelectionMode.label(currentSelectionMode)
                        + (SelectionMode.isAreaMode(currentSelectionMode) ? "（自动转换已暂停）" : ""));
                selectionView.setTextColor(SelectionMode.isAreaMode(currentSelectionMode)
                        ? Color.rgb(170, 85, 0) : Color.rgb(0, 110, 55));
            }
        }, handler, Activity.RESULT_CANCELED, null, null);
    }

    private void setInkStyle(final String key) {
        if (!hasControlPermission()) {
            stateView.setText("缺少同签名控制权限，无法修改笔形。");
            return;
        }
        Intent intent = new Intent(ControlProtocol.ACTION)
                .putExtra(ControlProtocol.EXTRA_OP, ControlProtocol.OP_INK_STYLE)
                .putExtra(ControlProtocol.EXTRA_VALUE, key);
        sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                Bundle extras = getResultExtras(false);
                if (getResultCode() != ControlProtocol.RESULT_HANDLED || extras == null
                        || !extras.containsKey(ControlProtocol.EXTRA_INK_STYLE)) {
                    stateView.setText("未收到三星笔记回应，笔形未确认。请先打开三星笔记，再返回这里操作。");
                    stateView.setTextColor(Color.rgb(170, 85, 0));
                    return;
                }
                String actual = extras.getString(ControlProtocol.EXTRA_INK_STYLE, key);
                if (key.equals(actual)) {
                    stateView.setText("笔形已切换为「" + InkStyle.byKey(actual).label + "」，Notes 已确认。");
                    stateView.setTextColor(Color.rgb(0, 110, 55));
                } else {
                    stateView.setText("笔形未切换，Notes 当前为「" + InkStyle.byKey(actual).label + "」。");
                    stateView.setTextColor(Color.rgb(170, 85, 0));
                }
                queryStatus();
            }
        }, handler, Activity.RESULT_CANCELED, null, null);
    }

    private void setHandStyle(final String key) {
        if (!hasControlPermission()) {
            stateView.setText("缺少同签名控制权限，无法修改字迹候选。");
            return;
        }
        Intent intent = new Intent(ControlProtocol.ACTION)
                .putExtra(ControlProtocol.EXTRA_OP, ControlProtocol.OP_HAND_STYLE)
                .putExtra(ControlProtocol.EXTRA_VALUE, key);
        sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                Bundle extras = getResultExtras(false);
                if (getResultCode() != ControlProtocol.RESULT_HANDLED || extras == null
                        || !extras.containsKey(ControlProtocol.EXTRA_HAND_STYLE)) {
                    stateView.setText("未收到三星笔记回应，字迹候选未确认。请先打开三星笔记，再返回这里操作。");
                    stateView.setTextColor(Color.rgb(170, 85, 0));
                    return;
                }
                String actual = extras.getString(ControlProtocol.EXTRA_HAND_STYLE, key);
                if (key.equals(actual)) {
                    stateView.setText("字迹候选已切换为「" + HandStyle.byKey(actual).label + "」，Notes 已确认。");
                    stateView.setTextColor(Color.rgb(0, 110, 55));
                } else {
                    stateView.setText("字迹候选未切换，Notes 当前为「"
                            + HandStyle.byKey(actual).label + "」。");
                    stateView.setTextColor(Color.rgb(170, 85, 0));
                }
                queryStatus();
            }
        }, handler, Activity.RESULT_CANCELED, null, null);
    }

    private void setFeature(String op, final boolean enable) {
        if (!hasControlPermission()) {
            stateView.setText("缺少同签名控制权限，无法修改该开关。");
            return;
        }
        Intent intent = new Intent(ControlProtocol.ACTION)
                .putExtra(ControlProtocol.EXTRA_OP, op)
                .putExtra(ControlProtocol.EXTRA_VALUE, enable);
        sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                Bundle extras = getResultExtras(false);
                if (getResultCode() != ControlProtocol.RESULT_HANDLED || extras == null) {
                    stateView.setText("未收到三星笔记回应，设置未确认。请先打开三星笔记，再返回这里操作。");
                    stateView.setTextColor(Color.rgb(170, 85, 0));
                    return;
                }
                boolean mixed = extras.getBoolean(ControlProtocol.EXTRA_MIXED, false);
                boolean formula = extras.getBoolean(ControlProtocol.EXTRA_FORMULA, false);
                stateView.setText("已确认：混排" + (mixed ? "开启" : "关闭")
                        + "，公式" + (formula ? "开启（实验）" : "关闭（安全）"));
                stateView.setTextColor(Color.rgb(0, 110, 55));
                queryStatus();
            }
        }, handler, Activity.RESULT_CANCELED, null, null);
    }


    private void setSelectionMode(final String key) {
        if (!hasControlPermission()) {
            stateView.setText("缺少同签名控制权限，无法修改框选模式。");
            return;
        }
        Intent intent = new Intent(ControlProtocol.ACTION)
                .putExtra(ControlProtocol.EXTRA_OP, ControlProtocol.OP_SELECTION_MODE)
                .putExtra(ControlProtocol.EXTRA_VALUE, key);
        sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                Bundle extras = getResultExtras(false);
                if (getResultCode() != ControlProtocol.RESULT_HANDLED || extras == null
                        || !extras.containsKey(ControlProtocol.EXTRA_SELECTION_MODE)) {
                    stateView.setText("未收到三星笔记回应，框选模式未确认。请先打开三星笔记，再返回这里操作。");
                    stateView.setTextColor(Color.rgb(170, 85, 0));
                    return;
                }
                String actual = SelectionMode.byKey(
                        extras.getString(ControlProtocol.EXTRA_SELECTION_MODE, SelectionMode.OFF));
                stateView.setText("已确认框选模式：" + SelectionMode.label(actual));
                stateView.setTextColor(Color.rgb(0, 110, 55));
                queryStatus();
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
