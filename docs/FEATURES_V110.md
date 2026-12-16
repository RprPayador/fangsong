# v110：公式字号改由行高主导 + 关闭 note 日志限频

版本：`versionCode 110` / `versionName 6.0-safety-r11`
范围不变：仅 `com.samsung.android.app.notes` 进程、仅 Samsung 公开 SDK，无 native/private hook、无系统面改动。

## 0. v109 真机结论（公式仍未通过）

真实日志（v109，`e7b79ecb...`）：

- HWR `added=6 text="+1=\"`，HME 输出 `+1=1`
- `formula: renderer ready font=1188.7816 path=.../files/hme/fonts`
- `formula: layout 8078x2023`
- `formula: failed stage=build cause=java.lang.IllegalStateException: unsafe formula layout 8078x2023`
- 原笔迹保留、无崩溃。

根因：`renderFormulaBitmapLocked` 用 `Math.max(box.width(), box.height()) * 0.65f` 决定字号。整行公式越宽字号越大，而 HME 按固定字号排版，布局宽度随「字号 × 长度」增长，形成平方级膨胀（12430px 宽 → 字号 1188 → 布局 8078x2023），随后被 `FormulaGate` 的 4096 上限拒绝。因此 **v109 公式并未通过**，只是安全地保留了原笔迹。

## 1. 字号策略（`FormulaSizing`）

- 新增纯 Java `core/FormulaSizing`：字号只由**行高**决定，`fontSize = clamp(boxHeight * 0.65, 36, 160)`，**完全忽略 ink width**。
- 同一个 `+1=1` 例子：高度约 180 → 字号 117（原 1188），布局不再随长度平方膨胀。
- `FormulaGate.isUsableLayout`（1..4096）、空位图拒绝、公开 `SpenObjectImage.setImage(Bitmap, Rect)`、单事务 `Replacement.replace` 与失败保留全部保留；门槛未放宽。
- 渲染日志继续保留 `renderer ready font=...` / `layout WxH` / `rendered WxH opaque=N`，便于下次真机判断是否走通。

## 2. 关闭 note 日志限频（`ClosedNoteLogPolicy`）

v109 只是不再刷异常栈，但每个新 closed note 仍各打一行 `note already closed; listener skipped (13/14/15/16 closed notes known)`。

- 新增纯 Java `core/ClosedNoteLogPolicy`：
  - 第一次进入降级状态记 1 行；
  - 之后每 `reportEvery`（默认 64）条记一次汇总；
  - 达到缓存上限（`CLOSED_NOTE_LIMIT=64`）时只记一次 `limit=` 告警；
  - 超过上限不再记录。
- `FangSongModule` 的两处 closed-note 日志（`isClosed()` 预判 与 `SpenAlreadyClosedException` 捕获）都改为经该策略判断，长会话最多 2 行。
- `closedNotes` 缓存仍保留（上限 64），活动/新文档的注册与监听行为完全不变，fail-closed 不变。

## 3. 测试（`bash test.sh`：481 断言，新增 29 条）

- `FormulaSizing`：宽 box 字号只由高度决定（12430x180 → 117）、与宽度无关、下限 36、上限 160、正常高度 200→130/400→160、NaN 回退、`isSaneFor` 接受 4000x900、仍拒绝 v109 的 8078x2023、拒绝 0 宽与超限宽；并断言旧宽度公式字号 > 新上限 5 倍、新字号不到旧值 1/5。
- `ClosedNoteLogPolicy`：首次记 1 行、第 2/3 条静默、间隔汇总、上限只记一次、超限静默、0 计数忽略；64 条只产生 2 行，之后 500 条不再增加，`loggedCount` 有界。

`tools/check_control_security.sh` 新增 `closed_note_log_throttle`、`formula_height_sizing`：断言两处日志都经 `closedNoteLog.shouldLog(`、`ClosedNoteLogPolicy` 存在且含 `limitReported`/`% reportEvery`、`FormulaSizing` 常量与 `h * HEIGHT_RATIO`、`renderFormulaBitmapLocked` 使用 `FormulaSizing.fontSize(box.width(), box.height())`、旧的 `Math.max(box.width(), box.height()) * 0.65f` 已移除。

全部为 JVM/源码静态验证，未真机验证。

## 4. 保留项

- v108 公开 `SpenWNote$ObjectEventListener` 基线（真机已通过：首笔 baseline=0、旧页只转新增、写回事件 modifying 忽略）。
- v107 `MappingCoverage` 全量覆盖保护、HWR 弱/空时进入 HME 的顺序。
- v109 公式失败阶段诊断（recognize/box/build + root）与公开 `setImage(Bitmap, Rect)`。
- 混排仍只有安全保留负例，识别准确率未验收；公式编辑 UI 仍未实现。

## 5. 需真机验证

- 公式：宽行是否出现 `formula: layout` 在 4096 以内、`formula: rendered WxH opaque=N`，公式 Image 是否可见、是否一次 undo 恢复原笔迹；若仍失败，新的 `stage=` 与 root 会直接指出原因。
- 每笔是否不再出现逐条 `note already closed` 行（长会话最多 2 行）。
- 冷启动旧笔记只建基线、旧页只转新增（v108 已通过，v110 回归确认）。
- 混排保留负例、纯中文与三种笔形回归。
