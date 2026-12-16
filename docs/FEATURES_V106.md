# v106 功能：笔形选择、安全混排、可选公式

版本：`versionCode 106` / `versionName 6.0-safety-r7`（分支 `safety-rebuild-v1`）
范围：仍然只在 `com.samsung.android.app.notes` 进程内、只 hook 公开 `SpenWPage.getObjectList()`；无 native hook、无 `/dev` `/proc` `/sys`、无挂载、无系统字体/框架改动、无其他包改动。

## 1. 笔形选择（`InkStyle`）

- `src/com/ruisui/fangsong/core/InkStyle.java` 提供三种可选风格，只影响**本模块生成的** `SpenObjectStroke` 的压力包络与 `setPenSize` 因子；用户原笔刷、原笔画对象一律不改。
  - `standard`（标准）：与 v105 完全相同的压力包络（0.80 起笔 / 0.96 主体 / 0.98 收笔，宽度因子全 1.0），默认值，升级后输出不变。
  - `bold`（加粗清晰）：沿用旧版 v49 `bold` 样张的方向压力（base 0.92 + 0.20×竖直度）与横细竖粗宽度因子（1.80 / 2.05 / 1.90 / 1.95）。
  - `pressure`（自然压力）：沿用旧版 v49 `pressure` 样张（base 0.84 + 0.30×竖直度，起收笔更轻）。
- 选择通过签名权限控制链的 `op=inkstyle` + `value=<key>` 完成，持久化到 Notes 的 `fangsong` SharedPreferences 键 `inkStyle`；未知 key 被拒绝并返回当前值（fail-closed，不改状态）。
- `ControlActivity` 为每种风格提供独立按钮，按钮文字包含名称与说明；当前风格显示在状态区。

## 2. 安全混排（`MixedPlanner`）

- 默认关闭（`mixed=false`）。开启后，仅当识别器**候选零**给出完整字符→笔画映射、且每个 CJK 字符都有字形时，才把连续 CJK 段规划为可替换 run。
- 只删除 run 覆盖的 CJK 笔画；英文、数字、标点、空白与任何未映射笔画**不进入删除列表**。
- 映射缺失、越界、负数、重叠、段内不连续、缺字时整行拒绝，原笔迹不动。
- 所有 run 的新笔画**先全部构造**，再与所有被替换 CJK 笔画做**一次** `Replacement.replace` 事务：追加成功后才删除，任何失败整体回滚，undo 一次恢复整行。
- 关闭混排时行为与 v105 完全一致（纯中文整行仍可转换，混排行整行保留）。

## 3. 可选公式（`FormulaGate` + 公开 HME）

- 默认关闭（`formula=false`）。开启后仅处理**不含中文**的行，并且必须同时满足：
  - 识别文本通过 `FormulaGate.isPlausible`（长度 2..1000、至少一个字母/数字、必须含 `= + * / ^` 或 `\frac/\sqrt/\sum/\int/\lim/\sin/\cos/\tan`，或"数字+减号"；拒绝 CJK、替换符、私用区）；
  - 笔画数 ≤ 40；
  - Notes 已释放的 `files/hme` 模型存在（`hme_language.dat`、`PcmgLstm.dat`），否则直接保留原笔迹；
  - `SpenHmeRecognizerLatex.recognize` 返回的 LaTeX 再次通过同一门槛；
  - `SpenHmeRenderer.layout` 的宽高在 1..4096 内，渲染返回非 false。
- 输出对象：仅用公开 `SpenObjectImage`（`setImage` + `SpenObjectBase.setRect` + `setExtraDataString` 记录 LaTeX）。**不使用** `SpenObjectFormula`/`SpenObjectMath`，因为旧版实测其可见性依赖 Image 兜底、公式编辑 UI 从未打通；不恢复该路径以免引入未验证行为。
- 全部失败路径（模型缺失、识别异常、LaTeX 不合格、布局非法、渲染 false、构造为空、追加失败）都只保留原笔迹；追加失败由 `Replacement` 回滚。
- 公式替换同样进入 undo 栈，可撤销。

## 4. 控制面

- 新增签名保护操作（`ControlProtocol` allow-list）：`inkstyle`、`mixed`、`formula`；仍然只允许同签名模块 App 发送，第三方与普通 adb shell 无权限。
- `status` 返回 `auto`、`inkStyle`、`mixed`、`formula` 四个值；`ControlActivity` 在 `onResume` 刷新并显示。
- `ControlActivity` 中公式按钮明确标注"实验，默认关闭"，不宣称已实现公式编辑或识别准确率。

## 5. 测试与边界

- `bash test.sh`：纯 Java 测试覆盖笔形（三风格存在/默认/未知回退/压力范围/包络连续/宽度方向/STANDARD 与 v105 逐点一致/渲染差异/仍为 InkPen2）、混排（单 run、双 run、关闭、越界、重叠、负数、不连续、映射长度、缺字、追加失败回滚、拉丁笔画不被删除、单事务）、公式（默认关闭无操作、合规转换、非数学文本拒绝、空 LaTeX 拒绝、识别异常、构造为空、追加失败回滚、CJK 不走公式）。
- `tools/check_control_security.sh`：新增静态断言（`inkstyle`/`mixed`/`formula` 常量与校验、默认关闭、`FormulaGate` 门限、混排单事务、公式只用公开 Image、禁止 `SpenObjectFormula`/`SpenObjectMath`/`WPage_`/`hookAllMethods`、控制页按钮与"实验默认关闭"文案、有序广播数量）。
- 全部为 JVM/源码静态验证，**未在真机验证**；公式识别与混排效果、笔形实际观感需主 agent 真机验收。

## 6. 明确未实现 / 需真机验证

- 公式：未实现三星公式编辑 UI 交互（历史版本也未打通）；输出为可见 Image，LaTeX 仅存 extra data，双击会选中图片而非进入公式编辑器。
- 混排：依赖识别器候选零的字符→笔画映射质量；映射不可靠时整行保留，可能少转。
- 笔形：三种参数来自历史样张，实际观感与断墨情况需真笔验证。
- 识别准确率未验收；公式与混排默认关闭，不影响既有纯中文流程。
