# 安全重建方案与旧功能清单

日期：2026-12-16（chroot 本地时间，含跨应用控制复审修复）
分支：`safety-rebuild-v1`（基于 `master` / `96b19fd`，本分支提交、未 push/merge；未安装）
旧源码保留：`legacy/v57/`（从 `master` 工作树原样复制；`master` 与 git 历史保持不变）
原始证据保留：`evidence/2026-12-17-pre-reboot/`（未修改）与 `evidence/pre-rebuild/`（重建前 git/证据快照）

## 1. 事故发生前的证据（只陈述证据，不推断未证实原因）

`evidence/2026-12-17-pre-reboot/` 记录了重启前现场：

- `crash.log` / `system-tail.log`：大量进程在打开 `/dev/binder` 时失败（`Opening '/dev/binder' failed: No such device or address`），`dumpsys`、`cmd` 等以 `SIGABRT` 退出；日志有 `Not able to get context object on /dev/binder`。
- `binder-devices.txt`：`/dev/binder`、`/dev/hwbinder`、`/dev/vndbinder` 符号链接及 `/dev/binderfs/*` 字符设备节点仍存在，说明问题不是简单的节点缺失。
- `storage.txt`：`/sdcard`、`/mnt/sdcard` 为 `Transport endpoint is not connected`；`/system` 使用率 100%（仅剩约 3.4M），`/vendor`、`/product` 也接近满。
- `mountinfo.txt`：`/system`、`/vendor`、`/product` 为只读挂载；`/sdcard`、`/mnt/sdcard` 为 FUSE。
- `memory.txt`：可用内存约 6.9Gi，不是内存耗尽。
- git 历史与重建前 `git status/diff`：只有未跟踪的 `evidence/`；已跟踪文件无未提交修改，历史中没有修改 `/dev`、挂载、系统字体或系统框架的提交。

结论边界：现有证据能确认重启前 binder 打开失败、sdcard FUSE 断开、`/system` 满；不能仅凭仓库内证据断言是哪条命令或哪个模块造成。安全重建不依赖也不重复任何系统级改动。

## 2. 安全架构（最小作用域重写）

### 2.1 进程与 Hook 边界

- 入口 `FangSongModule.handleLoadPackage` 第一行严格检查 `lp.packageName == "com.samsung.android.app.notes"`，其他任何进程/包直接返回，不安装任何 hook；若被加载到模块自身包只记录 `ignore module package ... no Samsung hooks` 日志，明确不初始化 Samsung bridge/hook/控制接收器。
- 仅在 Notes 的 `handleLoadPackage` 中尽早初始化控制通道：优先用 `ActivityThread.currentApplication()`，为空时才尝试 `AndroidAppHelper.currentApplication()` 获取 Context，加载设置并注册签名保护接收器；若此时 Application 尚未就绪，用主 Looper 定时重试（最多 40 次 × 250ms，fail-closed），不 hook `Application`/系统框架类。`AndroidAppHelper` 的预期缺失只作为内部回退，不单独打印栈；只有两种方式都未取得 Context 时告警一次，避免 ActivityThread 已成功时误报。`getObjectList` 回调处理空列表/空白页快照时也先执行环境初始化与接收器注册，并用 `PageTracker`/`PageBaseline` 建立页面组与基线，因此空白页不依赖任何笔迹即可响应 status/on/off/undo。
- 唯一 hook：在三星笔记进程内，对 `com.samsung.android.sdk.pen.worddoc.SpenWPage` 的**公开无参方法 `getObjectList()`** 安装一个精确的 `hookMethod` after 回调。
- 不 hook `WPage_GetObjectList` 等 native/静态方法，不用 `hookAllMethods`，不 hook 构造器、`ActivityThread`、`system_server`、其他 App 或 zygote。
- 如果目标类/方法不存在或 hook 安装失败：只记录日志并保持休眠，不 panic、不尝试其他全局 hook。
- 不调用任何隐藏 native 方法（删除旧版 `WPage_AppendObject` / `WPage_RemoveObject` / `WPage_GetObjectList` 反射兜底）。仅通过捕获到的 `SpenWPage` 公开实例方法 `appendObject` / `removeObject` 操作当前页面。

### 2.2 禁止触碰的系统面

代码与构建/测试流程都不修改：`/dev`、`/proc`、`/sys`、挂载点、binder、系统字体、系统框架、启动脚本或任何系统级文件；不安装/卸载 APK，不重启，不执行 adb，不在真实平板上做试验。所有仓库改动与构建产物都在项目目录内（构建只读取现有只读工具链 `/tmp/api-82.jar`、`/tmp/r8.jar` 与 `/usr/lib/android-sdk`）。

### 2.3 默认安全与保守转换策略

- 自动转换默认关闭；只有 Notes 进程内 `fangsong` 偏好里的 `auto=true` 才工作；首次打开已有页面只建立基线，不转换旧内容；真实切换页面/笔记建立新 group、baseline=size 并清旧 undo。
- 页面归并由 `PageTracker` 依据公开稳定信号证明同一视觉页（wrapper/pageId/runtimeHandle 直接匹配；非空对象列表按公开对象 UUID/runtimeHandle 的有序前缀关系；空白页候选）；两个不同 wrapper/id 的空白页交替首笔/次笔可合并同组并保持 baseline=0 与 undo；无法证明同页的非空未知页 fail-closed 仅建基线不转换，空探针只记候选不破坏当前页/定时器/undo。详见 `docs/PAGE_IDENTITY_ANALYSIS.md`。
- 仅处理基线之后新增的连续对象；新增区间若包含非笔画对象则整段跳过；2500ms 静默防抖，任何新笔画重置计时；转换期间用 `modifying` 锁防止自身 `append/remove` 触发递归 hook。
- 只处理新增笔画中按垂直间距拆分的每一行；明显注释（孤立小点、长直线、包围其他笔画的闭环、反复涂黑、长下划线/删除线）不进入识别和删除列表。
- 只接受**候选零**为纯中文（CJK 加空白）、字库全覆盖、且识别器给出完整合法字符→笔画映射的行；映射缺失、越界、重叠、非中文、缺字、映射不合法时整行保留。不做候选回退、不做笔画数重打分、不做混排局部替换、不做公式转换。
- 所有新笔画先完整构造；所有追加成功后才删除原笔画；任何追加/删除/回调失败都回滚（删除已追加对象；若已删原笔画则重新追加），失败时保留原笔迹或明确报告回滚不完整。
- 所有 hook 回调、定时任务、识别、字库加载、转换、广播处理均有 `Throwable` 兜底；失败推进基线并取消任务，避免反复重试或卡死。

### 2.4 数据与渲染

- 字形数据继续使用项目内 `assets/glyphs.txt`（gzip JSON），由模块通过 `createPackageContext("com.ruisui.fangsong", 2)` 只读加载；不读取/修改系统字体。
- 输出笔型固定 `com.samsung.android.sdk.pen.pen.preload.InkPen2`，颜色取当前行最后一个候选原笔画颜色，笔宽按字格固定比例计算；保留旧版中线平滑、加密采样、压力包络和时间戳生成方式。
- 写回仅使用 `SpenObjectStroke` 公开构造器与 `setColor`/`setPenSize`；不改原笔画对象。
- 内存撤销：最多保留 20 次成功转换的原始笔画快照与新对象引用；进程退出清空；撤销也用同一追加/删除回滚事务。

### 2.5 对外控制面（复审修复：跨应用签名权限）

- 仅保留动态广播 action `com.ruisui.fangsong.OP` 的四个安全操作：`status`、`on`、`off`、`undo`；统一由纯 Java `ControlProtocol` 常量和 allow-list 定义，代码中无其它 op。
- 删除旧版所有测试/破坏性广播操作：`addstroke`、`tryconvert`、`fangsong`、`formula`、`inktest`、`inkclear`、`size`、`color`、`redall`、`shift`、`line`、`info`、`methods`、`recog`、`latex`、`formulaon`、`formulaoff`、`preferhanzi`。
- 模块清单声明 `com.ruisui.fangsong.permission.CONTROL`，`protectionLevel="signature"`；模块 App 自身通过 `<uses-permission>` 请求该权限，供独立进程的 `ControlActivity` 作为发送者使用。**不要求 Notes 声明任何权限**。
- Notes 进程内动态接收器仅在 API 33+ 通过 5 参重载 `registerReceiver(BroadcastReceiver, IntentFilter, String broadcastPermission, Handler, int flags)` 注册：`broadcastPermission` 为上述 signature 权限，flags 显式取 `Context.RECEIVER_EXPORTED`（旧编译 SDK 无该常量，因此运行时反射读取，缺失则 fail-closed 不注册），以允许独立模块 App 进程送达；同时权限检查保证任意第三方 App 或无权限 adb shell 无法 on/off/undo/status。API <33 使用带同一 `broadcastPermission` 的 4 参重载。绝不使用无权限公开导出或 3 参无权限注册。
- `ControlActivity` 仅保留状态显示、关闭、开启、撤销最近一次仿宋转换、打开三星笔记五个动作，复用上述 `status`/`on`/`off`/`undo`；`onResume` 重新 `queryStatus` 刷新前台状态；发送前用 `checkSelfPermission` 校验自身签名权限；`on/off/status/undo` 全部走有序广播且 `receiverPermission` 传 `null`，不要求 Notes 持有/声明该权限。`on/off` 仅在收到 Notes `RESULT_HANDLED` + `auto` 确认后显示最终状态（失败/未送达显示未确认）。
- 「打开三星笔记」优先显式组件 `ComponentName(com.samsung.android.app.notes, com.samsung.android.app.notes.memolist.MemoListActivity)`（正常笔记主页，不打开固定测试笔记或 ComposerActivity，不依赖本机返回 null 的 launcher intent）；失败后用 `getLaunchIntentForPackage` 得到的 intent 强制 `setPackage` 做包内回退，仍失败保留 Toast“找不到三星笔记”，避免隐式跨应用。
- 撤销按钮使用同一 `ControlProtocol.OP_UNDO` 有序广播；Notes 进程接收器把 `doUndoLocked()` 结果写入 extras（`undoResult=ok/none/failed`）并设置 `RESULT_HANDLED`，ControlActivity 将成功/无可撤销/失败明确显示在界面；界面说明撤销仅作用于当前页面、当前 Notes 进程内最近一次转换（切换页面或退出 Notes 后清空）。没有为 undo 放开权限或新增导出入口。`status` 在无 page/空白页时仍返回 `auto`（默认 false）；`on/off` 只读写 SharedPreferences 与内存状态、不依赖页对象；`undo` 在空白页/无历史时返回 `none`。
- 静态验证覆盖：清单 signature protectionLevel + uses-permission、API 33 5 参注册与 `RECEIVER_EXPORTED`/`broadcastPermission`、无 3 参无权限注册、无危险 op、ControlActivity 发送链。真机权限授予、跨进程送达与第三方拒绝行为仍需隔离真机验证。

### 2.6 可测试的纯 Java 核心

核心逻辑放在 `src/com/ruisui/fangsong/core/`，不依赖 Android/Xposed，主机 JVM 可直接编译测试：

- `PageTracker`：视觉页组/alias 归并状态机（身份匹配、对象列表前缀证明、空候选、fail-closed、groupId）。
- `PageBaseline`：基线数值状态机（空页首笔、已有页首快照、空→多笔安全基线）。
- `Geom`：手势坐标路径解析与边界校验、包围盒、空间分行、字符格布局。
- `GlyphRenderer`：字形中线→`StrokeSpec`，固定笔型/压力/时间戳/坐标变换。
- `MarkerFilter`：注释过滤（纯几何）。
- `Replacement`：追加/删除事务与回滚，记录可观察生命周期。
- `Converter`：识别→校验→布局→构造→事务的完整纯 Java 转换管线，所有异常内部回退。
- `ControlProtocol`：广播 action、signature 权限名、四个允许 op 的常量与 allow-list、op/auto/undoResult extras 键、handled 结果码及 undo `ok`/`none`/`failed` 结果常量。
- `SafeCall`：统一 Throwable 兜底。

## 3. 旧版功能清单（来自 README、源码与 git 历史，未猜测）

旧版 `master`（`FangSongModule.java` 1647 行、`ControlActivity.java` 111 行、版本 v57）功能：

1. **LSPosed 入口与进程范围**：`IXposedHookLoadPackage`，仅 `com.samsung.android.app.notes`；同时 hook `SpenWPage.getObjectList` 与 `SpenWPage.WPage_GetObjectList`（native 静态方法 after hook）。
2. **默认关闭的自动转换**：`auto` 默认 false；`autoFormula`、`preferHanzi` 默认 true；保存在 Notes 的 `shared_prefs/fangsong.xml`，同步 `commit()`；广播 `on`/`off` 重置基线、取消任务。
3. **防抖与页面基线**：`WPage_GetObjectList`/`getObjectList` 捕获当前页与对象列表；页面切换建立基线；只处理 `autoBaseline` 之后新增对象；2500ms 静默防抖；`modifying` 防重入。
4. **空间分行与注释过滤**：按垂直间距拆行；过滤孤立小点、长直线、包含其他笔画中心的闭环、反复折返涂黑、局部/整行下划线、斜删除线；多笔画内小点仍参与识别。
5. **中文手写识别**：`SpenHwrTextRecognizer`（优先 `zh_CN`，回退 `en_US`）`addStroke`/`recognize`，读取候选列表和候选零的字符起止笔画索引。
6. **候选选择**：`preferHanzi` 时，对至少 3 笔且候选零不是纯中文覆盖时，仅从前两名候选回退到全覆盖中文候选（如 `I`→`工`）；候选变化后清空字符索引映射；v56 增加基于字形骨架分段数的尺度无关笔画数重打分（`pickBestByStrokeCount`）。
7. **纯中文整行替换**：要求候选零为纯中文、非空白均有字形；可用识别映射按字符原笔画框统一字高和共同基线布局；映射不可用时用整行框等分兜底。
8. **混排中文分段替换**：v48 用候选零字符→笔画映射拆分连续 CJK 片段，只替换映射连续、不重叠、无缺字的段；非 CJK 与映射不可靠的段保留原笔迹；混排行不再走 HME。
9. **公式识别与渲染**：v38/v46 读取 Notes `files/hme` 模型，`SpenHmeRecognizerLatex` 识别 LaTeX，`SpenHmeRenderer` 渲染位图；构造 `SpenObjectFormula`（含源笔迹、LaTeX、图片、extra data）并追加可见 `SpenObjectImage` 兜底，作为一次撤销；`isPlausibleLatex` 门槛；v46 的 Math 容器试验未合入，三星公式编辑 UI 未打通。
10. **仿宋字形渲染**：固定 `InkPen2`、原颜色；当前代码 `loadMedians()` 读取 `assets/glyphs.txt`（gzip JSON），兼容 `[radius, points]` 与 `points` 两种结构；按字格缩放/平滑/低通滤波/加密采样/起收笔压力包络/时间戳；输出多条 `SpenObjectStroke`。
11. **字形数据来源与资源**：保留 LXGW WenKai OFL 许可与离线提取工具 `tools/extract_fangsong.py`、`extract_glyphs.py`、`characters.txt`。README 顶部称 LXGW WenKai，v50 段落称 FandolFang，git 历史 v52 改为 LXGW、v55 称朱雀仿宋，`THIRD_PARTY.md` 写 LXGW WenKai；这是旧文档/提交记录的不一致，重建不据此猜测，只只读沿用现有 `glyphs.txt` 与许可证。
12. **替换事务**：先追加全部新对象，再删除原笔画；失败回滚已追加/已删除对象；旧版在 `SpenAlreadyClosedException` 时通过隐藏 native `WPage_AppendObject`/`WPage_RemoveObject`/`WPage_GetObjectList` 绕过 `SpenWPage` 包装器。
13. **撤销**：内存最多 20 次；保存原 `StrokeData`（笔名、颜色、笔宽、点、压力、时间戳）和新对象引用；`undo` 删除新对象并重建原笔画；进程退出清空。
14. **桌面控制**：`ControlActivity` 启动入口，显示 Notes 返回的开关状态，按钮关闭/开启/打开三星笔记；通过有序广播读取 `status` extras。
15. **诊断/测试广播**：`status`、`latex`、`formula`（可 `convert`）、`tryconvert`、`addstroke`（任意折线路径注入）、`inktest`/`inkclear`、`size`/`color`/`redall`/`shift`/`line` 改页面对象、`recog`、`info`、`methods`、`fangsong` 直接指定文本转换。
16. **旧版已知验证边界**：物理 S Pen 压感/侧键未真笔验证；混排映射不可靠时保留原样；公式编辑 UI 未打通；撤销非持久化；复杂公式/长笔画有内存成本。

## 4. 重建版保留与舍弃

**保留（最小可靠子集）**：严格进程范围；公开 `getObjectList()` 单点 hook；默认关闭；基线/2500ms 防抖；空间分行；基础注释过滤；候选零纯中文识别；字库完整覆盖校验；按识别映射统一基线布局；固定 `InkPen2` 渲染；先追加后删除事务及失败回滚；内存撤销；ControlActivity 的开启/关闭/状态/打开 Notes；`status`/`on`/`off`/`undo` 广播（带 signature 权限的跨应用控制）。

**舍弃/降级（相对于旧版缺失）**：

- 不再 hook `WPage_GetObjectList`，不使用任何隐藏 native `WPage_*` 兜底。
- 不做候选回退（`I`→`工`）、不做笔画数重打分、不做候选一到候选零的替换。
- 不做混排中文分段替换（含任意非中文/不可靠映射时整行保留）。
- 不做公式识别/渲染/Formula/Image 对象链路。
- 不提供 `preferHanzi`、`autoFormula` 开关持久化，只保留 `auto`。
- 映射缺失时直接保留原笔迹，不再用整行等分兜底布局（避免错位）。
- 去掉所有测试/注入/改色改大小/直接指定文本转换/方法 dump 等广播操作。
- 未实现真机验证、未安装 APK、未在隔离 Android 环境执行 LSPosed 冒烟。

## 5. 验证计划

1. `bash test.sh`：主机 JVM 编译并运行纯 Java 核心测试，覆盖：
   - 手势坐标：合法/非法路径解析、越界/NaN/Infinity、点列校验、包围盒、同行/换行拆分、字符格映射布局、字形输出坐标/压力/时间戳/笔型。
   - 笔型生命周期：固定 `InkPen2`、颜色/字格笔宽、先追加后删除顺序、成功/追加失败/删除失败/回滚失败的状态与页面一致性。
   - 异常回退：识别异常、识别空结果、非中文/混排、缺字、映射缺失/越界/重叠、字形构造异常、追加失败、删除失败、注释过滤、`SafeCall` 兜底，全部不抛出且不丢原笔迹。
2. `bash build.sh`：现有 Android javac/D8/aapt/zipalign/apksigner 工具链编译出 `build/fangsong-p0.apk`，只读检查 APK 内容与清单，不安装。
3. 静态边界检查（`tools/check_control_security.sh`，已接入 `test.sh`；输出明确标注 source/static only，不等同真机验证）：确认新代码不含 `/dev`、`/proc`、`/sys`、挂载、binder、系统字体/框架/启动脚本操作，不含 `WPage_` native 反射调用、不含 `hookAllMethods`、不含危险广播 op；并确认清单 signature 权限声明/请求、API 33 5 参 `registerReceiver` + `RECEIVER_EXPORTED` + `broadcastPermission`、无无权限导出/3 参注册、Notes-only 初始化、空列表快照不提前 return 且接入 `PageTracker`（公开对象 key、wrapper/runtime 身份、无时间猜测、undo groupId）、`ControlActivity` 的显式 MemoListActivity 启动与包内回退、撤销按钮与 status/undo 发送链均使用 `null` receiverPermission、undo 权限守卫与 `ok`/`none`/`failed` UI 分支、Notes 端 undo 结果回传、`AndroidAppHelper` 仅在双失败时告警；若 `build/fangsong-p0.apk` 存在则同时校验 APK 清单。
4. 明确未验证：真实三星笔记进程内的 hook 生效、识别器实际返回映射格式、Samsung SDK 构造器兼容性、真笔压感、LSPosed 安装与撤销栈实际行为；以及跨应用控制权限实际授予、Notes 进程内动态接收器在 API 33+/Android 14 上能否送达有序广播、第三方 App/adb 是否实际被拒——这些仅做静态检查与主机测试，必须后续在隔离/备份环境中由用户授权验证。
