# v116：接入离线 PP-OCRv5 中文识别（:ocr 进程）

版本：`versionCode 116` / `versionName 6.0-safety-r17`（分支 `safety-rebuild-v1`，父 `bcba018`/v115）
范围继续限制在 `com.ruisui.fangsong` 模块自身：Notes 进程内仍只 hook Samsung 公开 SDK；新增内容全部位于模块 APK（自有 `:ocr` 进程、模型/字典资产、ARM64 ONNX Runtime）及其核心纯 Java 代码；无系统面改动、无联网权限、无识别请求出设备、无新的 Notes/LSPosed 配置。

## 1. 模型、字典、运行时来源与校验

- **文本识别模型**：`PP-OCRv5_mobile_rec_onnx` 的 `inference.onnx`（16.6 MB），来自 Hugging Face `PaddlePaddle/PP-OCRv5_mobile_rec_onnx`，revision `ed152b8b495f84de93cda5709d768548a9127622`，许可证 Apache-2.0（`licenses/Apache-2.0.txt`）。
  - 资产路径：`assets/ocr/ppocrv5_mobile_rec.onnx`
  - 大小：16,534,782 字节
  - SHA-256：`da72dc72ca4dc220df0dfde68c1dedc31c58d3e76a25871122e5056227d50092`
- **CTC 字典**：从同一 `inference.yml` 的 `character_dict` 提取（含全角空格 U+3000 与 emoji，均为 1 个条目；YAML 单引号已反转义），18383 条。
  - 资产路径：`assets/ocr/ppocrv5_dict.txt`
  - SHA-256：`d1979e9f794c464c0d2e0b70a7fe14dd978e9dc644c0e71f14158cdf8342af1b`
  - 模型输出类别数 18385 = 1 个 CTC blank（索引 0）+ 18383 个字典条目 + 1 个 ASCII 空格（索引 18384）。`OcrDictionary.buildTokens` 与 `OcrEngine` 启动校验、主机验证脚本均按此关系检查；主机真实模型加载时读到输出形状 `[-1, -1, 18385]`，与常量一致。
- **ONNX Runtime**：固定 `com.microsoft.onnxruntime:onnxruntime-android:1.19.2`（Maven Central，AAR SHA-256 `84737dd1fdb715f0ee695c0a9864f6949b66ecb4c46ca733bc9211bf0c2a7b5f`），MIT 许可证（`third_party/onnxruntime-android-1.19.2/LICENSE`）。仅打包 ARM64：
  - `third_party/onnxruntime-android-1.19.2/classes.jar`（SHA-256 `fe4c6cf4a6a944899f0b9769d6735936899097b6a86e5ee28f1f524f7b98adc3`）
  - `jni/arm64-v8a/libonnxruntime.so`（SHA-256 `b414d0bab0f1b1fcaf78423c9a8d9b74e15fb44297605861e8eeada325af7bc5`）
  - `jni/arm64-v8a/libonnxruntime4j_jni.so`（SHA-256 `b1cc22660e96a0a2e0617cbb99e7f5dc1dea33853fe9588ee48319984685b89e`）
  - 清单 `android:extractNativeLibs="true"`，`build.sh` 把 `classes.jar` 一起 dex，把两个 `.so` 放入 APK `lib/arm64-v8a/`，并在构建前校验模型/字典/ORT 的 SHA-256（`assets/ocr/SHA256SUMS`、`third_party/onnxruntime-android-1.19.2/SHA256SUMS`）。未更换签名密钥：仍用 `build/ks.jks`，APK 签名证书 DN `CN=FangSong, O=Ruism`，证书 SHA-256 `e055b368fbabdc0ccf3390fcc2f670ad025ea0f43b06b88d64417b69a6d9fe70`。
- **图像预处理/笔宽**：沿用同一样本评测的渲染口径并固化到纯 Java `OcrLineRenderer` 与 `OcrPreprocessor`：
  - 行图高 132px、白底、边距 16px、墨迹缩放到 100px 高、固定笔宽 **4.8px**（同评测报告“加粗到 4.8px”更优的设置；对应 `OcrLineRenderer` 常量）。
  - 识别前把灰度行图按三角形滤波（PIL 风格抗锯齿）缩到高 48px、宽度按比例并封顶 1024，再归一化 `(gray/127.5 - 1)`，按 `[1,3,48,W]` BGR/CHW（灰度三通道相同）送入模型。
  - 后处理为贪心 CTC：合并连续相同标签、丢弃 blank、最后一类映射为空格；置信度为每个输出标签首帧最大概率的均值；同时保留每字符 CTC 时间步区间并归一化为横向 `[0,1]` 区间，供对齐校验（只用于证据，不用于按 OCR 字数均分笔画）。
- **按需加载与校验**：`:ocr` 进程的 `OcrEngine` 在第一次 `warmup`/`recognize` 时才读资产并建 ONNX Runtime 会话；启动前校验模型字节数/SHA-256、字典 SHA-256/18383 条、输入形状 `[?,3,48,?]`、输出维度 18385；任一不符 fail-closed（不加载、返回不可用，Notes 回退原 HWR 流程）。

## 2. 自有 `:ocr` 进程、JNI 装包与受限 IPC

- **进程/组件**：模块清单新增 `<service android:name=".OcrService" android:process=":ocr" android:exported="true">`；模型与 ONNX Runtime 只在 `:ocr` 进程加载，Notes 进程不加载模型、不持有 ORT 本地库。
- **外部绑定与包可见性**：Notes 进程内的模块代码用显式 `ComponentName("com.ruisui.fangsong", "com.ruisui.fangsong.OcrService")` + `BIND_AUTO_CREATE` 从 Notes 自己的 `Application` Context 绑定。`OcrService` 必须 `exported=true` 才能被 Samsung 签名的 Notes 进程绑定。调用方可见性依赖 Notes 清单已声明的 `QUERY_ALL_PACKAGES`（已从 `/tmp/notes.apk` 清单核实；模块清单同时声明 `<queries><package android:name="com.samsung.android.app.notes"/></queries>`）；若绑定失败/服务不可见，客户端不重试风暴，直接返回不可用并回退原流程。
- **调用身份限制**：Notes 不持有模块的签名权限 `com.ruisui.fangsong.permission.CONTROL`，所以服务不能靠该权限拦截；改为 `OcrAccessGuard.isAllowedCaller(ctx, Binder.getCallingUid())`：解析调用 UID 的全部包名，**只允许 `com.samsung.android.app.notes` 与 `com.ruisui.fangsong` 自身包**，其它 UID/未知包/隔离进程一律拒绝。`OcrService.onBind` 与自定义 Binder 的每次 `onTransact` 都重新执行该检查，拒绝时不返回 Binder/事务返回 false。未新增任何 `uses-permission`（清单仍只有 CONTROL），无 INTERNET、无 socket/HTTP/URL 代码。
- **协议有界**：
  - 事务号：`PING=3`、`WARMUP=2`、`RECOGNIZE=1`，使用自定义 `Parcel` 协议，不依赖 AIDL 生成器。
  - 行图输入上限：宽 2048、高 160、像素字节 327,680，且必须满足 `declared == width*height` 与 `gray.length == declared`；超限返回 `STATUS_BAD_INPUT`。响应文本上限 128 字符。
  - 服务端用 `AtomicBoolean inFlight` 单并发：正在加载/识别时新请求立即返回 `STATUS_BUSY`，不排队。
  - Notes 客户端用 1 线程 + 单槽 `ArrayBlockingQueue(1)` 的后台守护线程执行 Binder 事务；`AtomicBoolean inFlight` 保证同时只有一个请求。等待上限分线程：工作线程 `REQUEST_TIMEOUT_MS=800ms`；**Notes 主线程硬上限 `MAIN_THREAD_WAIT_MS=120ms`，且冷绑定（尚未连接）时完全不等待**——`onServiceConnected` 也在同一主线程派发，等待它只能死等。超时后 `inFlight` 保持到后台事务真正结束，避免堆积后续请求。
  - 主线程不做等待的实际路径：防抖排定后（2500ms 静默期）`OcrPrefetchPlanner` 按与转换相同的 `Geom.splitSpatialGroups` 分行、用同一渲染器生成行图，`OcrRemoteClient.prefetch` 只把 Binder 往返排入后台单线程队列；结果按行图像素内容做单条缓存。转换时命中即用，未命中才按上面的有界规则处理，否则回退 HWR。详见第 6.1 节。
  - 服务 `warmup` 在自动转换防抖（2500ms）排定后异步触发，绑定/模型加载与防抖重叠，避免第一次转换卡在冷加载上；模型仍是按需加载（未开启自动转换/无新笔画不会绑定或加载）。
  - 进程死亡/超时：`linkToDeath`、`onServiceDisconnected`、`onBindingDied`、`onNullBinding` 均清理连接并解绑；传输异常（`DeadObjectException`/`RemoteException`）和超时/忙碌都返回失败信封，`Converter` 保留原 HWR 结果；下一次转换再重新按需绑定。

## 3. Converter 数据流与安全对齐

**最终职责分工**：三星 HWR 继续是“字符→笔画范围”的唯一对齐来源；PP-OCRv5 只在其行图识别结果与 HWR 一对一字符映射有足够证据时替换文本字符，不改变任何 `start/end` 笔画索引，也不按 OCR 字符数重新分配笔画。

1. 现有流程：`Converter.convertLine` 过滤有效笔画/注释 → `recognizer.recognize(candidates)` 调 Samsung HWR 候选零，得到 `text` 与逐字符 `start/end` 笔画范围。
2. 新增可选 `Converter.TextRefiner` 钩子：`FangSongModule` 注入 `OcrTextRefiner<Object>`；HWR 结果非空时调用。
3. Notes 进程侧 `OcrTextRefiner`：
   - `OcrLineRenderer.render(candidatePoints)` 纯 Java 生成小行图（上限 160 笔/24000 点/像素 2048×160，超限返回 null），不调用 Android 图形栈、不加载模型；
   - 通过 `OcrRemoteClient.recognize(image, timeout)` 发送安全 IPC 请求；任何渲染失败、未连接、忙碌、超时、远端异常都直接返回**原 HWR 识别结果**。
4. `:ocr` 进程 `OcrService` → `OcrEngine.recognize`：预处理 → ONNX Runtime 1.19.2 推理 → `OcrCtcDecoder` → 返回 `OcrResult`（文本、行置信度、逐字符置信度、CTC 横坐标区间）。
5. `OcrTextAligner.align(hwr, candidatePoints, response, image)` 保守合并（**逐字符证据**而非整行单一阈值）：
   - HWR 映射必须存在；CJK HWR 字符必须有合法、有序、不重叠的 `start/end`；否则拒绝。
   - 去除空白后的可见字符数必须与 HWR 完全相等（**OCR 字数不同直接拒绝，绝不均分笔画**）。
   - 行均值置信度只作粗筛（≥ 0.35）；**每个待替换字符**必须独立满足：自身 CTC 概率 ≥ 0.60 且领先次优 token 的 margin ≥ 0.35。不满足的字符保留 HWR 原字，不拖累其他有证据的字符。
   - 用渲染行图的模型空间变换（`LineImage.projectX`，含右侧白边补齐）把 HWR 每个字符的笔画包围盒投影到 `[0,1]` 横坐标，与 CTC 字符区间比较：全部可见位置横向单调，CJK 位置中心偏差 ≤ 0.15 且区间有重叠；任何几何不符/顺序颠倒则整行拒绝（两侧不是同一布局，不能只信其中几个字）。
   - 只有 **HWR 字符与 OCR 字符同为 CJK** 且该字符通过上述自身证据门槛的位置才用 OCR 字符替换文本；标点、拉丁字母、公式字符位置保留 HWR 字符，保证邻接公式/标点不被 OCR 改写，混排保笔画仍由既有 `MixedPlanner`/`MixedFormulaPlanner` 处理。
   - 合并结果复制 HWR 的 `candidates` 与原始 `start/end` 数组（`start/end` 只 clone，不重算）；因此既有纯 CJK 全覆盖检查、混排 CJK run、混排公式分段、渲染缺字检查、append-first + 回滚 + 撤销事务全部原样复用。
   - 若 OCR 文本在某个位置含字库缺失字符（且该字符被采用），合并结果进入既有 `hasGlyph` 保护：纯 CJK 缺字不再满足全覆盖，混排计划遇缺字返回 null，最终保留原笔迹（不会删除原笔画）。
   - 没有「情」→「倩」或任何人名硬编码：可执行代码中不存在 `情`/`倩`/`卢`/`玉` 字面量（注释可以引用真实样本说明）；「倩」「情」两个方向都只由 OCR 文本、逐字概率/margin 和几何对齐决定。
6. 失败回退：IPC 失败/超时/低置信/字数不符/几何不符/HWR 映射不可靠时 `OcrTextAligner`/`OcrTextRefiner` 返回原 HWR 识别结果，`Converter` 继续按 v115 原流程处理；无法安全替换时既有逻辑保留原笔迹。公式识别（HME）、公式渲染与落位、单事务替换/撤销保持不变。

## 4. v115 日志版本修复

- `FangSongModule.VERSION` 从硬编码的 114 改为 **116**（v115 日志里仍打印 v114 的问题）；`handleLoadPackage`、`hooked SpenWPage.getObjectList`、`hooked SpenWNote constructors`、`hooked appendObject/appendObjectList` 等日志均使用该常量，现在输出 `v116`。
- 清单 `versionCode=116` / `versionName=6.0-safety-r17`；静态检查同时断言源码常量与清单版本一致。

## 5. 测试与真实模型验证

```sh
bash test.sh    # 纯 Java 核心测试 + 控制面/OCR 静态检查（6827 断言）
bash build.sh   # 生成 build/fangsong-p0.apk（versionCode 116）
```

针对性回归覆盖（`tests/com/ruisui/fangsong/core/CoreTests.java` 新增 v116 用例，`tools/check_control_security.sh` 新增静态检查）：
- 协议/元数据：输出维数 18385 = 18383 字典 + blank + space，模型/字典/ORT 版本与上限常量，`SHA256SUMS` 与资产实际字节哈希（静态检查）。
- 字典/CTC：空白与空格索引、重复标签合并、blank 分隔的同字重复、逐字置信度、CTC 横坐标单调、空输出、输出维度不匹配拒绝。
- 行图渲染：132 高、边距/比例投影、墨迹生成、点数/笔数/宽度上限、非法点拒绝。
- 对齐器：一对一同字/改字（含 `卢玉清`→`卢玉倩`、`卢玉情` 与反向）、OCR 字数多/少拒绝、行/字低置信拒绝、中心偏移/顺序错误拒绝、HWR 重叠/越界/缺失映射拒绝、标点/拉丁/公式位置只保留 HWR 字符、ASCII/全角标点、返回形状异常拒绝、超时/不可用/忙碌原因。
- Refiner：渲染失败跳过 IPC、远端异常/超时回退原 HWR 对象、空 HWR 不调用 OCR、单次调用且上传递有界图像。
- **实际 `Converter` 入口**：OCR 文本驱动字形选择（倩/情均按 OCR，不硬编码）、字数不符回退 HWR、超时/异常/低置信回退 HWR、渲染缺字整行保留原笔迹、中英混排只删 CJK 笔画保留拉丁笔、邻接标点保留、部分覆盖只删已映射笔画、重复字符两字都渲染、混排 CJK+公式仍走 HME 且单事务、append-first 顺序/观察者快照/可撤销事务。
- IPC/静态：服务声明在 `:ocr` 且 exported、`OcrAccessGuard` 包名白名单、`onBind`/每次 `onTransact` 重新验 UID、单槽队列/单并发/超时/死亡处理、模型与字典哈希/维度校验、清单无额外权限、源码无网络调用、无 `情`/`倩` 硬编码、APK 含模型/字典/ARM64 ORT 与 `:ocr` 服务、签名证书未变。

### 真实模型验证（Linux ARM64 主机 chroot，非 Android 真机）

使用与 APK 相同的纯 Java 路径（`OcrLineRenderer` → `OcrPreprocessor` → ONNX Runtime 1.19.2 Linux ARM64 Java 原生库 → `OcrCtcDecoder` → `OcrTextAligner`，`tools/ocr/OcrHostVerify.java`；主机验证用 Maven Central `com.microsoft.onnxruntime:onnxruntime:1.19.2` jar 的 linux-aarch64 原生库，不是 APK 内的 Android AAR），输入协调者提供的同轮评测原图（`/tmp/fangsong-v116-fixtures.PM2OZzAd`，仓库外）与由 `assets/glyphs.txt` 生成的本地对齐样例（仓库外）。模型加载约 90–150ms；完整日志 `evidence/v116/host-verify.log`。

#### 5.1 报告 0.98 与本次 0.668 的差异根因（已定位并修复）

同一 `cb_luyuqian.jpg`、同一模型、同一字典、同一 CTC 解码，只改预处理几何：

| 预处理 | 画布→模型宽 | 卢 / 玉 / 倩 概率 | 行均值 |
| --- | --- | --- | --- |
| v116 初版：整张 645×252 图直接缩到高 48（无白边填充） | 123×48 | 0.480 / 0.954 / 0.562 | **0.665** |
| 同上，右侧白边填到 320 | 320×48 | 0.996 / 0.949 / 0.757 | 0.901 |
| 墨迹裁剪 + 5% 边距 + 白边到 320 | 320×48 | 1.000 / 0.975 / 0.952 | 0.976 |
| 墨迹裁剪 + 10% 边距 + 白边到 320 | 320×48 | 1.000 / 0.972 / 0.952 | **0.975** |
| 新版模块几何：墨迹→100px 高、6px 边距、白边到 32 倍数 | 128×48 | 0.999 / 0.918 / 0.847 | 0.921 |

结论：**0.98 与 0.668 的差异不是模型版本、字典、CTC 解码或置信度口径不同，而是预处理几何**。原评测把行图裁到墨迹附近再缩放；v116 初版把整张 645×252 白底图（墨迹只占 241×153）整幅缩到高 48，字形实际只有约 29px 高、左右还有大片白边，第三个字落到低置信区。同一张图在评测式裁切下稳定回到 0.97 左右（`evidence/v116/qian-confidence-gap.txt` 有全部 22 组对照）。逐字符证据也显示 `倩` 的 runner-up 是 `情`/`借`/`请`，且 0.668 时 `倩` 的 margin 只有 0.248 —— 这正是用户看到「倩」被识别成「情」的形态。

修复：`OcrLineRenderer` 改为墨迹紧贴画布（墨迹 bbox 缩放到 100px 高、边距 6px、笔宽按比例），`OcrPreprocessor` 右侧白边补齐到 32 的倍数（模型图对窄张量敏感，见上表第二行），`LineImage` 记录模型空间宽度供 CTC 横坐标投影。

#### 5.2 真实样本逐字符结果（含模拟笔画映射，明确标注）

`cb_luyuqian.jpg` 的真实模型输出（新版几何）：

```
text="卢玉倩" conf=0.776
  卢 p=0.587 margin=0.217 x=0.250-0.313
  玉 p=0.971 margin=0.960 x=0.375-0.438
  倩 p=0.768 margin=0.604 x=0.500-0.563
```

查找过既有离线探针/样本目录（`/tmp/opencode/prev/fangsong-native-preview`、`/tmp/ref/fangsong-native-preview`、`/tmp/measure`、`/tmp/dump`、`/sdcard` 下的 json/笔画数据）后，**没有可用的「卢玉倩」原始笔画或真实 Samsung HWR 逐笔映射**，只有原图与字形资产。该 jpg 因此用**显式标注为模拟**的三等分笔画映射（`REALSAMPLE` 行，`tools/ocr/OcrHostVerify.java`）：

| 用例 | OCR 真实输出 | 模拟 HWR | 对齐结果 | accepted | 说明 |
| --- | --- | --- | --- | --- | --- |
| 正向 | `卢玉倩` | `卢玉清` | `卢玉倩` | `011` | 只替换有独立证据的「倩」；「卢」证据不足保持 HWR |
| 反向 | `卢玉倩` | `卢玉情` | `卢玉倩` | — | 真实 OCR 说「倩」时，HWR 的「情」被改正 |
| 反例 | 人工置为 `卢玉清` | `卢玉情` | `卢玉情` | — | OCR 没说「倩」时**绝不**写成「倩」 |

「卢」在该真实样本上 p=0.587/margin=0.217，低于字级门槛，因此保持 HWR 原字 —— 这正是「只替换有独立可靠证据的字符、保留旁边字符」的行为，而不是整行放行或整行丢弃。

#### 5.3 同批行样本（真实模型，新版几何）

| 输入 | 实际输出 | 置信度 | 同轮报告 |
| --- | --- | --- | --- |
| cb_T01 | `2.内上，外点.边界点` | 0.864 | `2.内上，外点.也界点`/0.84 |
| cb_T03 | `4.开区城与闲区域` | 0.862 | 0.85 |
| cb_T04 | `连通的开集称为开区域，简称区域` | 0.954 | 0.94 |
| cb_T05 | `开区域连同它的边界一起称为闭区域` | 0.887 | 100%（本次正确） |
| cb_T06 | `(整个平面是最大的开城，也是最大的闭域)` | 0.903 | 0.91 |
| cb_T08 | `11.偏导数` | 0.867 | 0.89 |
| cb_T09 | `(求分界点、不连续点处的偏导数要用定义求)` | 0.932 | 0.91 |
| cb_T10 | `12.全微分` | 0.917 | 0.92 |
| cb_T11 | `若点集正的点者内内点，则称已为开集` | 0.809 | 0.81 |
| cb_T14 | `则称D为有界域，否则称为无界域)` | 0.901 | 0.88 |
| cb_T16 | `(2).f(P)在D上可取得最大值及最小值` | 0.842 | 0.86 |
| cb_T18 | `存在，则称此极限为函数(.y)在点(h，40对的偏导数` | 0.669 | 0.73 |

cb_T18 的长行仍有多个低证据字符（`在` 0.403、`函` 0.227、`h` 0.236、`4` 0.251…），字级门槛会逐个拒绝它们并保留 HWR 原字，而不是整行丢弃；这是刻意的保守取舍。

#### 5.4 合成笔画样例（模块字形渲染，用于验证对齐链路本身）

| 渲染行 | 模拟 HWR | PP-OCRv5 | 置信度 | 对齐结果 | 中心最大偏差 |
| --- | --- | --- | --- | --- | --- |
| 卢玉倩 | 卢玉清 | `卢玉倩` | 0.998 | `卢玉倩` | 0.024 |
| 卢玉情 | 卢玉清 | `卢玉情` | 0.999 | `卢玉情` | 0.022 |
| 情 | 清 | `情` | 0.999 | `情` | 0.062 |
| 倩 | 清 | `倩` | 0.999 | `倩` | 0.062 |
| 事情 | 事清 | `事情` | 0.998 | `事情` | 0.036 |
| 感情 | 感清 | `感情` | 1.000 | `感情` | 0.042 |
| 倩影 | 清影 | `倩影` | 0.999 | `倩影` | 0.030 |
| 情 | 情 | `情` | 1.000 | `情`（no_change） | 0.052 |

这些是**模块字形渲染的合成行**，只证明渲染→IPC→解码→对齐链路和「情/倩」判别本身可用，不代表真实 HWR 笔画映射质量。

- 主机真实模型行推理耗时：合成行约 12–41ms；原图行约 19–78ms；模型加载约 90–150ms。Android 真机 `:ocr` 进程与 Binder IPC 的实际耗时未测。

## 6. Android 运行时风险走查（主线程、JNI 打包、调用者校验）

### 6.1 主线程死等风险（已修复）

走查发现 v116 初版确实存在死等风险：

- 转换在 Notes 主线程执行（`scheduleAutoLocked` → `mainHandler.postDelayed` → `processNewGroup` → `convertLineLocked` → `OcrTextRefiner`）。
- `bindService` 的 `onServiceConnected` **也**在 Notes 主线程派发。
- 初版 `OcrRemoteClient.recognize` 在主线程上最多等 `REQUEST_TIMEOUT_MS=800ms`。首次转换时服务尚未连接，主线程一边等 Binder 回包、一边阻塞了派发 `onServiceConnected` 的 Looper —— 冷启动第一次转换会白等满 800ms（严重卡 UI），并且依赖“服务早已连上”这个巧合才能工作。

规避（三处一起）：

1. **主线程绝不等待冷绑定**：`onMainThread()` 为真且 binder 尚未连接时，直接返回 `STATUS_UNAVAILABLE`/`main-thread-not-ready`，转换用 HWR 原结果；同时把该行图排入后台预取。
2. **主线程等待硬上限 120ms**（`OcrProtocol.MAIN_THREAD_WAIT_MS`）：已连接时 Binder 事务由 `:ocr` 进程执行并唤醒客户端工作线程，短等待安全；仍未返回就放弃，绝不长时间占住 Looper。
3. **预取**：防抖排定后（2500ms 静默期）用 `OcrPrefetchPlanner` 按与转换相同的 `Geom.splitSpatialGroups` 分行、用同一 `OcrLineRenderer` 渲染，然后 `OcrRemoteClient.prefetch` 只把 Binder 往返排进后台单线程队列（主线程不等待）。结果按行图像素内容做单条缓存，转换时命中即用；未命中则按上面第 1/2 条安全回退。

因此转换路径现在是：主线程渲染行图（纯 CPU、有界）→ 命中缓存就用 → 未命中则最多等 120ms（且只在服务已连接时）→ 都不行就保留 HWR 原结果。回归测试覆盖了 `main-thread-not-ready`、缓存命中、单槽队列、超时、死亡与忙碌回退（`CoreTests` + 静态检查 `ocr_main_thread_safety_v116`）。

### 6.2 Android ARM64 JNI 打包依赖闭包（静态已验）

`tools/ocr/check_android_packaging.sh`（接入构建流程之外的独立脚本）验证：

- APK 只含 `lib/arm64-v8a/libonnxruntime.so` 与 `libonnxruntime4j_jni.so`，没有 32 位/x86 载荷。
- 两个 `.so` 的 `Machine` 均为 `AArch64`。
- `NEEDED` 闭包只有 `libc.so`、`libm.so`、`libdl.so`、`liblog.so`（`libonnxruntime4j_jni.so` 另加 `libonnxruntime.so`），**不需要 `libc++_shared.so`**，所以不必额外打包 C++ 运行库。
- `libonnxruntime4j_jni.so` 导出 `Java_ai_onnxruntime*` JNI 符号（JNI 注册名与 `ai.onnxruntime` 包一致）。
- 清单保留 `:ocr` 服务与 `extractNativeLibs=true`，签名证书 SHA-256 仍为 `e055b368…fe70`。

这**只证明包内容与 ELF 元数据正确**，不证明 Android 能 `dlopen`；后者必须真机（见 6.4）。

### 6.3 Binder 调用者校验位置（已核对）

- `OcrService.onBind`：`Binder.getCallingUid()` → `OcrAccessGuard.isAllowedCaller(this, uid)`，不通过则返回 `null`（绑定失败，Notes 侧立刻 `onNullBinding`/失败）。
- `OcrBinder.onTransact`：**每次事务**重新取 `Binder.getCallingUid()` 并再次校验，不通过直接 `return false`；没有只靠 `onBind` 一次性放行的窗口。
- 白名单来自 `PackageManager.getPackagesForUid(uid)`，只接受 `com.samsung.android.app.notes` 与 `com.ruisui.fangsong`；`shell`(uid 2000)、第三方 App、隔离进程都不在其中。
- 服务在 `:ocr` 进程，Notes 进程不加载模型与 ORT 原生库。

### 6.4 从模块自包真实验证 IPC/JNI 的方法（已备好，未执行）

`OcrSelfTestActivity`（`android:exported="false"`，只能由本模块自身启动）用**生产代码**做真实自检：绑定 `:ocr` → 让服务用真实 JNI 加载模型 → 用生产 `OcrLineRenderer` 渲染合成行 → 走生产 Binder 协议 → 打印文本、逐字 p/margin/x，并跑一次 1ms 超时用例。它不碰三星笔记、用户笔记、前台或系统文件。

`tools/ocr/device_selftest.sh` 给出真机步骤（默认 dry-run，只有 `--run` 才执行 `am start`，因为会把自检页带到前台，需要用户同意），并给出 shell uid 2000 的反例检查。这些脚本与 Activity 都**没有在本轮执行**，`adb`/前台操作一行未跑。

## 7. 部分擦除后续写无法转换（用户实测 bug，已修复）

现象：连续写字 → 中途用橡皮擦掉部分字迹 → 继续写完 → 停笔后不触发转换。

日志线索（v115 平板日志，+0800 12-18）：21:31:01 活跃页有 10 个 pending；21:31:02.474–02.876 四次 `historyType=4` 删除把 pending 正确缩到 6；21:31:03.476–07.111 续写涨到 18 并每次重排 2500ms 防抖；但 21:31:08.116 在防抖执行前收到**另一个 pageId** 的 `page changed ... baseline=114 reason=new-page-baseline`，随后该批次没有 `recog`，之后在原页续写起点直接变成 `append-baseline-18`。

根因（已用单元回归复现）：`getObjectList` 是公开快照入口，Notes 也会用它**被动轮询旁页**。v115 的 `PageTracker.onObservation` 只要看到不同身份就 `startNewGroup`（`new-page-baseline`），`onPageObjects` 随即 `cancelPendingLocked()` + `clearPendingAddedLocked()` —— 于是一个只读旁页快照清空了同一页上已由真实落笔确认的 pending 批次和防抖。橡皮 `type=4` 事件本身是对的（pending 从 10 缩到 6 完全正确），坏在随后被旁页读取抹掉。

修复：

- 新增纯 Java `PendingBatch`：按视觉页组保存“已由真实用户新增事件确认”的笔画（对象身份 + 活体引用），有界（`MAX_PENDING=512`），支持 `remove`（擦除）、`resolveAgainst(live)`（只保留仍存在的笔画并刷新引用）、`markPassivePreserved`。若活体快照完全没有可用身份，则丢弃批次而不是“信任转换”。
- `onPageObjects`：当存在属于当前组的 pending 批次、且快照身份**不是**当前活跃页时，只记一行 `snapshot ignored (pending batch preserved)` 并返回，不切页、不清批次、不取消防抖。真实换页/重开笔记仍由用户新增事件（`onObjectAddedEvent` / `onUserAppend`）驱动，走 `startNewGroup`。
- `processNewGroupLocked`：到点后强制刷新原页活体快照，再用 `PendingBatch.resolveAgainst` 只转换仍存在且身份可证的 pending 笔画；被擦掉的不复活，旧墨迹不进范围。
- 新增 `PageTracker.adoptPendingStart`（需要时把范围锚定到批次首笔）与 `PageTracker.onObservation` 的旁页保留分支；`HistoryGuard`/`UndoReconcile`/`modifying` 等既有保护不变。

回归（`CoreTests.testPartialErasureThenContinueV116`，v115 会失败、现在通过）：A..J 十个真实新增 → 擦掉中间 4 笔 → 续写 8 笔 → **旁页只读快照抢在防抖前** → 停笔后只转换原页存活的 14 笔；另覆盖纯擦除整行、擦已提交旧字后续写、真正切页、撤销/重做、旁页移除事件、活体快照身份不可用、以及 `PendingBatch` 本身的去重/有界/身份不可用丢弃。

## 8. 仍待验证（不声称已真机通过）

- **未安装 APK、未在 Android 真机/三星笔记运行**：`OcrService` 在 `:ocr` 进程的真实创建与绑定、`extractNativeLibs` 解压 ARM64 `.so` 后 `dlopen` 是否成功、ONNX Runtime 1.19.2 Android Java API 在 Samsung Notes 的 LSPosed 进程里绑定服务的包可见性/后台限制、Binder 鉴权与 120ms/800ms 等待的真实表现、模型加载内存与耗时，都需真机验证。`tools/ocr/device_selftest.sh` 与 `OcrSelfTestActivity` 已备好真实（非 mock）验证手段，但本轮**未执行**。
- **真实「卢玉倩」样本仍缺 Samsung HWR 逐笔映射**：只有原图，所以正/反向与反例用的是显式标注为模拟的三等分笔画映射（第 5.2 节）。真实 HWR 对连笔/标点的 `start/end` 质量、是否一字一段、以及 0.60/0.35/0.15 这组阈值需要真机样本校准；映射不可靠时对齐器 fail-closed 回退 HWR。
- **真实笔迹行图与离线评测图仍有差异**：Notes 里的采样密度、笔宽换算、超长行缩放与评测截图不同；本轮把渲染几何对齐到评测式裁切（墨迹紧贴、6px 边距、白边到 32 倍数）后，真实原图从 0.668 回到 0.776–0.921（取决于是否带评测式裁切），但仍低于报告里在评测管线下的 0.98。真机行图是否还能进一步提高需实测。
- **部分擦除修复只在纯 Java 层回归**：`PendingBatch` + 旁页保留分支的判定全部由 `CoreTests` 覆盖，真机上 Notes 被动轮询旁页的时机、`getObjectList` 是否真的会给出另一个 pageId、以及 `historyType=4` 的其它形态（拆笔、原地变更）仍需真机日志确认。若真机上出现“真实换页却没有用户新增事件”的形态，现有逻辑会保守地不转换（保留原笔迹），不会误写。
- 公式 HME、渲染、落位仍按 v115 原路径，本轮未重做真机验收。
- 签名：仍沿用 `build/ks.jks`（证书 SHA-256 `e055b368…fe70`）；若设备上已安装的旧模块 APK 使用不同签名，需要卸载重装或同签名覆盖。
