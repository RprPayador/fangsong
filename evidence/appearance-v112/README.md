# v112 外观验证（「手写转字体」，真机 SDK 渲染）

任务范围：只验证 `手写转字体` 外观，不做 HWR / 模拟 stylus 输入，不改识别率相关产品代码，不做混排/公式。

## 结论先行

- 产品代码未改动：仍在 `safety-rebuild-v1` 的 `e5cc16a`（v112），APK `build/fangsong-p0.apk` 仍为
  `fcb6c741b35405d9e6d2846f786f79e325c2eb76c28820197c5a148f5b197cc2`。本目录只新增验证 harness 与证据。
- harness 编译的就是仓库里的真实生成器源码（`HandWrittenGlyphs` + `HandStyle` + `HandStrokeBuilder`），
  写回调用真实 `SamsungBridge.createStroke`（`SpenObjectStroke` / `InkPen2` / `setCurveEnabled(true)`），
  再用 Notes APK 的 `SpenWritingView.captureContent` 出图并重新打开 sdocx 读回 30 个原生对象。
  run.log 中 `class-match core/*.class` 证明生成器字节码与 `build/classes`（APK 产物）逐类一致。
- 三种候选（A-regular / B-natural / C-flowing）各 30 个逻辑笔画（手4 写5 转8 字6 体7），
  每笔恰好一个 `SpenObjectStroke`；点距 ≤ 1.749px（无断缝）、pressure 0.926–0.992、
  最大压力跳变 0.037、最大真实宽度跳变 0.563px、penSize = 15.08 = 260×0.058、字形比例/包围盒与参考基本逐像素一致。
- 亲自看图结论：三候选均无断墨/锯齿/粗细台阶，转折圆顺、起收笔仅有约 0.6px 的轻微收锋，
  与瑞穗参考在 1628×380 原尺寸下几乎无法分辨（像素统计：平均绝对差 0.10–0.11/255，
  墨迹 XOR 仅 270–287px，1px 容差双向覆盖率均为 1.000）；A/B/C 差异（倾斜/紧凑/连势）肉眼可辨。
  没有发现需要修改共享生成器的明显视觉差距，因此未改产品代码。

## 目录

- `out/board.png`：6 行全分辨率对照板（1628×2524，无缩放）——每候选上为瑞穗参考、下为 v112 实际输出。
  标题条为 harness 内置 5×7 点阵字（未用 Pillow/网页/系统字体，也不覆盖任何墨迹）。
- `out/v112-A-regular.png`、`out/v112-B-natural.png`、`out/v112-C-flowing.png`：v112 单独输出（1628×380）。
- `out/ref-A-regular.png`、`out/ref-B-natural.png`、`out/ref-C-flowing.png`：参考 comparison.png 对应裁剪（1628×380）。
- `out/v112-*.sdocx`：真机 SDK 保存的笔记文档（含 30 个真实 SpenObjectStroke，可读回）。
- `out/validation.json`：逐候选验证数据（笔画拓扑、每笔点数、压力/宽度跳变、读回误差、包围盒差异、
  1/2/4px 覆盖率、候选两两像素差等）。
- `out/SHA256SUMS`、`out/run.log`：哈希与运行日志。
- `ref-source/comparison.png`：只读归档 backup 里取出的瑞穗参考原图
  （SHA-256 `2e962e851e1294983c651b3e1b793ed6c09d53fdb625a77653bbb72f03a68372`）。
- `harness/`：可复现的 app_process harness（`src/com/ruisui/fangsong/NativeAppearanceMain.java`、`run.sh`、
  以及归档 preview 自带的 `android.content.IContentProvider/AttributionSource` 最小桩）。

## 复现

```sh
bash /root/work/fangsong/evidence/appearance-v112/harness/run.sh
```

使用只读本地输入：`/tmp/notes.apk`、`/tmp/r8.jar`、`/usr/lib/android-sdk/platforms/android-23/android.jar`。
本 chroot 的 `/dev/binder*` 原先指向失效节点，运行前把 chroot 内 `/dev/binder`、`/dev/hwbinder`、
`/dev/vndbinder` 指向 `/proc/1/root/dev/binderfs/*` 才可让 `app_process` 打开 Android 真实 binder；
这是 chroot 内 `/dev` tmpfs 的临时链接，不涉及系统改动或安装。渲染为后台进程，无前台操作。

## 关键数据

| 候选 | 笔画/点 | penSize (ratio) | pressure | maxGap | maxPressureJump | maxWidthJump | 墨迹像素 (ref) | 像素均差 |
|---|---|---|---|---|---|---|---|---|
| A-regular | 30 / 2212 | 15.08 (0.058) | 0.9264–0.9924 | 1.747 | 0.0373 | 0.563 | 58802 (58519) | 0.111 |
| B-natural | 30 / 2615 | 15.08 (0.058) | 0.9264–0.9916 | 1.749 | 0.0331 | 0.498 | 58289 (58019) | 0.103 |
| C-flowing | 30 / 2525 | 15.08 (0.058) | 0.9264–0.9924 | 1.747 | 0.0331 | 0.498 | 55518 (55231) | 0.098 |

- 字格 260×234，与前一次参考验证同布局；`HandStyle.place` 使用统一比例尺 `min(w/1000,h/900)`，比例 1000:900 不拉伸。
- 原生读回核验：每候选 30 个 `SpenObjectStroke`、笔名 `InkPen2`、penSize 一致、点数/压力/坐标与写入 `StrokeSpec`
  逐点一致（最大压力差 ≤0.0021，最大点差 ≤0.022px）。
- A/B/C 两两输出差异（墨迹像素异或）：A–B 14589、B–C 15725、A–C 26666。
