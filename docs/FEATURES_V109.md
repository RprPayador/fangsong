# v109：关闭 note 注册降噪 + 公式写回根因日志与修复

版本：`versionCode 109` / `versionName 6.0-safety-r10`
范围不变：仅 `com.samsung.android.app.notes` 进程、仅 Samsung 公开 SDK，无 native/private hook、无系统面改动。

## 0. v108 真机结论（已通过，保留）

- 温热新页真实手写触发公开 `SpenWNote$ObjectEventListener`：首笔 `object added ... after=1 baseline=0 reason=append-baseline-0`，第二笔 `after=2 baseline=0 reason=append-same-page`，随后 2500ms 防抖。
- 已有 4 笔的测试页追加两笔：`baseline=2` → `after=3/4`，只处理新增两笔，之后 auto baseline=4，旧内容未被纳入。
- 新页 6 笔中识别 `added=4 text="巾" map=0:巾=0-3`，事务 `converted removed=4 added=10`，模块写回事件全部 `modifying` 忽略；`MappingCoverage` 未越界删除剩余对象。
- 因此 v108 的公开监听基线路径**真机通过**，v109 不回退它。

## 1. 已关闭 note 的注册噪音

现象：每笔后约 2 次 `registerObjectEventListener: InvocationTargetException; root=SpenAlreadyClosedException: SpenWNote(...@0) is already closed`，活动文档监听正常、无崩溃，但旧/已关闭 note 被反复尝试注册。

修复（`FangSongModule.registerNoteListener`）：

- 注册前用公开 `SpenWNote.isClosed()` 与 `getHandle()`（==0）判断：已关闭则记入 `closedNotes`（上限 64）并跳过，日志只有一行 `note already closed; listener skipped (N closed notes known)`。
- 若注册调用仍抛异常且根因是 `SpenAlreadyClosedException`（按异常类名判断，不依赖私有类型）：同样记入 `closedNotes`，只记录一行 `registerObjectEventListener skipped: note already closed (closed notes known=N)`。
- 其它异常保留**一行**摘要（异常类 + message + 解包后的 root），不再每次刷完整栈；`logT` 不再用于该注册路径。
- 活动文档、新文档注册行为不变；`registeredNotes` 去重仍保留；fail-closed 不变（注册失败只退回 `getObjectList` 基线）。

## 2. 公式写回：根因日志 + 公开 API 修正

现象（v108 真机）：HME `Native_init` 成功，结果 `(-12.315529) +1=1`，`layout` 成功、latex `[+1=1]`，但随后只有 `auto: skipped: formula build failed; keep ink`，没有 `formula: rendered ...`。说明失败发生在 `layout` 之后到 `createFormulaImage` 之间，而 `Converter` 吞掉了具体 Throwable。

修复：

1. **受限根因日志**：`Converter` 新增 `Diagnostics` 接口，仅在公式路径失败时回调 `onFormulaFailure(stage, cause)`；`FangSongModule.logFormulaFailure` 输出
   `formula: failed stage=<recognize|box|build> cause=<异常类>: <message>; root=<根因类>: <message>`。
   只记录阶段、异常类与 message/根因，不含笔迹正文、坐标等隐私数据。非公式路径不产生该日志。
2. **渲染阶段可观测**：`renderFormulaBitmapLocked` 现在按阶段记录 `renderer ready font=... path=...`、`layout WxH`、`rendered WxH opaque=N font=...`，便于区分 layout 之后哪一步失败。
3. **空渲染拒绝**：渲染后按步长抽样统计非透明像素，若为 0 视为失败（保留原笔迹），避免把空 Bitmap 写回。
4. **公开 `SpenObjectImage.setImage` 修正**：改用公开重载 `setImage(Bitmap, Rect)`（附带源矩形），而不是只传 Bitmap 的 `setImage(Bitmap)`；后者会让源矩形为 null，写入/追加时可能被 Notes 丢弃，是"layout 成功但写回失败"的最可能公开 API 原因。仍只使用公开 `SpenObjectImage` + `SpenObjectBase.setRect` + `setExtraDataString`，不使用 `SpenObjectFormula`/`SpenObjectMath`。
5. 公式仍走单事务 `Replacement.replace`（先追加后删除、失败回滚、进入 undo 栈），失败一律保留原笔迹。

## 3. 未放宽的部分

- `FormulaGate` 门槛未放宽：仍要求非 CJK、长度 2..1000、必须有强数学标记或"数字+减号"、笔画数 ≤ 40、layout 1..4096。
- 本次真机 latex `+1=1` 来自 HWR `+1=\`，部分机械笔画质量差属于测试输入问题；不为追求正例修改门槛或删除原笔迹。
- 混排仍只有安全保留负例，识别准确率未验收；公式编辑 UI 仍未实现。

## 4. 测试（`bash test.sh`：452 断言，新增 14 条）

- 公式诊断：识别异常 → 一条 `recognize:` 记录且保留笔迹；构建/渲染异常 → 一条 `build:` 记录且保留笔迹；空对象 → `build:` 记录；成功转换 → 无失败记录；CJK 路径 → 无公式记录。
- 其余为 v107/v108 回归（MappingCoverage、HWR 弱文本进入 HME、ObjectEventListener 基线、PageTracker、InkStyle、混排单事务、替换回滚等）。

`tools/check_control_security.sh` 新增 `closed_note_guard`、`formula_root_cause_log`：断言 `closedNotes`/`CLOSED_NOTE_LIMIT`/`isNoteClosed`/`isClosed`/`getHandle`/`isAlreadyClosed`、注册失败不再用 `logT`、`Converter.Diagnostics` 与三处 `report(...)`、`formula: failed stage=`、`setImage(Bitmap, Rect)` 公开重载。

全部为 JVM/源码静态验证，未真机验证。

## 5. 需真机验证

- 每笔后 `SpenAlreadyClosedException` 刷屏是否消失，是否只剩一行降级日志。
- 公式：`formula: rendered WxH opaque=N` 是否出现，`formula: failed stage=build cause=...` 是否给出明确根因，公式 Image 是否可见、是否一次 undo 恢复原笔迹。
- 冷启动旧笔记仍只建基线、旧页只转新增（v108 已通过，v109 需回归确认）。
- 混排保留负例与纯中文/三种笔形回归。
