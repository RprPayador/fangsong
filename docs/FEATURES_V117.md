# v117：修复 PP-OCRv5 真机请求全部回退（张量宽度未按白边补齐）

版本：`versionCode 117` / `versionName 6.0-safety-r18`（分支 `safety-rebuild-v1`，基于 v116 未提交改动）
范围：只改模块自身 `:ocr` 路径的错误根因、错误诊断与设备自包含探针；不动识别置信阈值、不动对齐规则、不动 Notes/Samsung 前台、不装包、不改系统。

## 1. 现象与真机证据

用户 12-19 00:16–00:18 多轮真机日志：

```
ocr: applied=false reason=ocr_error changed=0 ms=0/1
```

- 服务确实启动（`dumpsys activity services com.ruisui.fangsong` 有 `:ocr` ServiceRecord、PID 6950；maps 已映射 `libonnxruntime.so` 和 `libonnxruntime4j_jni.so`），但**没有任何一次成功推理**。
- 唯一一次「倩」也是 `ocr_error`，是三星 HWR 自己认对。
- 每次 `ms=0/1`：总耗时接近 0，说明异常发生在推理之前，而不是模型慢。
- `ocr_error` 是 `OcrTextAligner.statusReason()` 对 `STATUS_ERROR` 的笼统归类，丢掉了服务返回的 detail，导致上层日志看不出真正异常。

## 2. 根因（已在平板 Android ART 上重现）

v116 第二版把 `OcrPreprocessor.preprocess(...)` 改为按 32 的倍数在右侧白边补齐（`paddedWidth(resizedW)`），返回的 float 数组长度是
`3 * 48 * paddedWidth(resizedW)`；但 `OcrEngine.recognize(...)` 里创建张量时仍使用未补齐的 `resizedW`：

```java
// v116（错误）
int resizedW = OcrPreprocessor.resizedWidth(width, height);
float[] input = OcrPreprocessor.preprocess(gray, width, height, resizedW);
tensor = OnnxTensor.createTensor(env, buffer, new long[]{1, 3, 48, resizedW});
```

除 `resizedW` 恰好是 32 的倍数（约 1/32）外，其余所有请求都会在 `OnnxTensor.createTensor` 立刻抛
`OrtException: Shape [1, 3, 48, W], requires N elements but the buffer has M`，被 `OcrService.handleRecognize` 捕获 → `STATUS_ERROR` → 对齐器记作 `ocr_error` → 回退 HWR。这解释了「多轮全部回退、唯一一次成功是 HWR 自己认对、ms=0/1」。本机无 logcat 残留，但已在同型号平板真实 Android ART 上用同一模型与同一 ARM64 JNI 库完整复现（见第 4 节 `probe-legacy-shape-repro.log`）。

同批排查还发现并修复两个会让失败加重/难查的问题：

1. **失败缓存粘滞**：`OcrRemoteClient.storeCache` 会把失败的 `OcrResponse` 也写进预取缓存，`takeCache` 又会把它原样返回；同一行图重试会一直拿到旧的失败结果。现在只缓存 `STATUS_OK`，失败时清空缓存，读取时也拒绝非 OK。
2. **模型失败永久缓存**：`OcrEngine.ensureLoaded` 第一次失败后 `loadAttempted=true`，之后永远抛旧的 `IllegalStateException`，直到进程被杀。现在失败后 `LOAD_RETRY_COOLDOWN_MS=2000ms` 内直接复用错误，超过冷却会重新尝试加载。

## 3. 修复内容（最小范围）

- **`OcrEngine.recognize`**：张量形状改用 `OcrPreprocessor.inputShape(resizedW)`（最后一维是 paddedWidth），并断言 `preprocess` 返回长度与形状元素数一致。
- **`OcrPreprocessor.inputShape/inputElementCount`**（纯 Java，可单测）：提供唯一正确的 `[1,3,48,padded]` 形状与元素数，避免再次错配。
- **`OcrEngine.ensureLoaded`**：加载/热身后校验不变（大小、SHA-256、字典 18383 条、输入 `[?,3,48,?]`、输出 `18385`）；新增一次 64×112 空白小图预热推理（`ocr-engine warmed`），让 JIT/算子首次调用提前完成，避免第一条真实请求耗时逼近主线程等待上限；失败后按 2s 冷却重试而不是永久失败。
- **输出读取**：`FloatBuffer.position(0)` 后显式检查 `remaining() < expected` 再 `get(logits, 0, len)`，防止 JDK/ART 缓冲视图差异造成误判。
- **错误诊断**：`OcrService` 失败时记录并回传 `ClassSimpleName + 安全化的 message`（仅可打印 ASCII、截断），`OcrTextAligner.statusReason` 把 detail 过滤成 `[A-Za-z0-9_.:-]`、48 字符以内并拼到原因后（`ocr_error:OrtException:Shape_...`、`ocr_timeout:timeout`、`ocr_busy:busy`、`ocr_unavailable:not-bound` 等）。绝不包含用户文字或位图；`FangSongModule` 原有 `ocr: applied=false reason=...` 日志会自动带上该类别。
- **CTC 形状不变量**：字典中可能有非单 Java char 的 token（emoji 代理对）；`OcrCtcDecoder` 跳过这类 token，保证 `text.length() == charConfidence.length == charMargin.length == charStartX.length == charEndX.length`，避免服务端 `result-shape` 校验偶发失败。
- **主线程等待**：`MAIN_THREAD_WAIT_MS` 120→200ms（仍硬上限、仅 binder 已连接时；实测本机三字行推理 57–94ms）。预取命中时仍为 0 等待。
- 未改任何识别置信阈值（行 0.35/字 0.60/margin 0.35/中心偏差 0.15），未改 情/倩 或人名规则，未改混排/公式/撤销/页面与 pending 逻辑。

## 4. 真实 Android 运行时验证（可重放，不依赖用户笔记）

`tools/ocr/run_device_probe.sh` + `tools/ocr/OcrDeviceProbe.java`：

- 直接在**平板自身的 Android ART** 上用 `/apex/com.android.art/bin/dalvikvm -Xnoimage-dex2oat` 运行；不需要安装、不需要 binder、不启动 Notes、不打开任何 Activity、不碰用户笔记。
- 运行时 `CLASSPATH` 直接指向**已构建 APK 本身**（`classes.dex`，含实际 `OcrEngine`、ONNX Runtime Java API、core）加一个只含探针类的临时 dex；`LD_LIBRARY_PATH` 指向从同一 APK 解压出的 `libonnxruntime.so`/`libonnxruntime4j_jni.so`；模型与字典从同一 APK 的 `assets/ocr/` 读取。即覆盖真实打包产物、真实 ARM64 JNI、同一模型、真实预处理/解码代码。
- 输入：
  - 合成行（由 APK 内 `glyphs.txt` 字形笔画经生产 `OcrLineRenderer` 渲染）：卢玉倩/卢玉情/情/倩/事情/感情/倩影；
  - 可选真实原图 PGM（`cb_luyuqian.jpg` 转灰度 PGM，仓库外 `/tmp/fangsong-v117-work/cb_luyuqian.pgm`）。
- 结果（`evidence/v117/probe-android-art.log`，本轮实跑）：

```
PROBE android=The Android Project arch=aarch64
PROBE loaded ms=492
PROBE synthetic ok text=卢玉倩 conf=0.998 img=413x112 ms=94
PROBE synthetic ok text=卢玉情 conf=0.999 img=410x112 ms=57
PROBE synthetic ok text=情 conf=1.000 img=110x112 ms=25
PROBE synthetic ok text=倩 conf=0.999 img=113x112 ms=24
PROBE synthetic ok text=事情 conf=0.998 img=262x112 ms=38
PROBE synthetic ok text=感情 conf=1.000 img=264x112 ms=38
PROBE synthetic ok text=倩影 conf=0.999 img=260x112 ms=38
PROBE_OK
```

- 旧缺陷复现（`LEGACY_SHAPE=1`，用 v116 的未补齐形状调用，`evidence/v117/probe-legacy-shape-repro.log`）：

```
PROBE legacy input resizedW=43 padded=64 floats=9216
PROBE legacy expected failure: OrtException: Shape [1, 3, 48, 43], requires 6192 elements but the buffer has 9216 elements.
```

- 真实原图（`evidence/v117/probe-real-sample.log`）：`cb_luyuqian.pgm 645x252 text="卢玉倩" conf=0.776 ms=63 chars=3`。
- 探针同时检查每次结果的 `text.length()==charConfidence.length==charMargin.length==charStartX.length==charEndX.length`（即服务端 `result-shape` 校验与客户端解包校验所依赖的不变量）。

### 验证边界（不冒充完整真机链路）

- 已证明：平板上真实 Android ART + 真实 APK 内 classes.dex/ARM64 `.so`/模型/字典下，`OcrEngine` 加载与推理成功且结果正确；v116 的张量形状缺陷可稳定复现。
- **尚未在真机实际安装 v117 并走完整 Binder IPC**：本 chroot 的 `/dev/binder` 不可打开（`pm`/`app_process` 报 `No such device or address`），按约束未改动 `/dev`、未安装 APK、未操作前台。Binder 协议（Parcel 字段顺序、`onBind`/`onTransact` 鉴权、`OcrService.handleRecognize` 分支）只做了静态核对与普通 JVM 单测；需要在用户同意下由协调者安装 v117 后用真机日志复核：`ocr-engine loaded` → `ocr-ipc recognize ok ...` → `ocr: applied=true ...`。若还有错误，现在会直接带出安全化类别（如 `ocr_error:OrtException:...` / `ocr_timeout:...`），可直接定位。

## 5. 测试与构建

- 新增/调整回归（`CoreTests.testOcrShapeContractV117` 等）：`inputShape/paddedWidth/preprocess` 长度一致性覆盖 14 个宽度（含 43/50/75/226 等非 32 倍数）；非单 char 字典 token 不破坏数组不变量；错误 detail 透传与 ASCII 净化；`ocr_timeout` 等旧断言适配带 detail 的新 reason 格式。
- `tools/check_control_security.sh` 新增静态检查：`OcrEngine` 必须使用 `OcrPreprocessor.inputShape`、不得用未补齐 `resizedW` 建张量、失败不可永久缓存、`safeCategory` 存在、失败缓存清空、客户端拒绝非 OK 缓存、探针可复现 legacy 形状；版本断言更新为 117 / `6.0-safety-r18`。
- `bash test.sh` → `OK: 6971 assertions passed` + `CONTROL_STATIC_CHECKS_OK: ... ocr_tensor_shape_v117, ocr_error_detail_v117, no_sticky_failure_v117, ocr_device_probe_v117 (source/static only)`（`evidence/v117/test.log`）。
- `bash build.sh` → `build/fangsong-p0.apk`，23,667,528 字节，SHA-256 `892fab4006827f4183eb945cd518e212a7bf7a48e7174be9c274d3b36ca5e522`，versionCode 117 / versionName `6.0-safety-r18`，签名证书仍为 `e055b368...fe70`（`evidence/v117/apk-*.log`、`packaging-check.log`）。
- `tools/ocr/check_android_packaging.sh`：`PACKAGING_CHECKS_OK`（模型/字典/ARM64 ORT/`:ocr` 服务/签名）。

## 6. 仍待真机确认

- 安装 v117 后的真实 Notes 交互（快速连写「倩」约十次）应能看到至少一次 `ocr-engine loaded`、`ocr-engine warmed`、`ocr-ipc recognize ok` 与 `ocr: applied=true ...`；若仍失败，新的 reason 会带出具体异常类别。
- 真实 Samsung HWR 逐笔映射质量与主线程等待（200ms 上限）在真机 UI 下的实际表现未验证（本轮只验证引擎路径与计时）。
- 现有系统/Notes/LSPosed/Magisk 均未改动；未 commit / push / 安装 / 重启 Notes。
