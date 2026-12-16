# v107：追加基线、公式门槛顺序、映射覆盖保护

版本：`versionCode 107` / `versionName 6.0-safety-r8`（分支 `safety-rebuild-v1`）
范围不变：仅 `com.samsung.android.app.notes` 进程、仅 `SpenWPage` 公开方法、无 native hook、无系统面改动。

## 1. 精确追加基线（appendObject / appendObjectList）

问题：冷/热新建笔记时第一次 `getObjectList` 回调可能已经是 6 或 10 笔，旧逻辑按"非空首快照 = 旧笔记"处理，导致新页首笔不转换；若改成"非空首快照 = 新页"又会误转旧笔记。

做法（可证明的公开信号）：

- 在同一个 `SpenWPage` 类上新增两个公开方法 hook：`appendObject(SpenObjectBase)`、`appendObjectList(ArrayList)`（`hookMethod`，不使用 `hookAllMethods`）。
- `before`：记录 `thisObject` 与 `getObjectCount(false)`；`after`：仅当无异常时，用参数个数得到本次追加数，`before` 即"用户追加前已有对象数"，也就是精确 baseline。
  - 空白页第一笔：`before=0` → `baseline=0`、`lastSeen=1`，2500ms 后转换。
  - 旧笔记第一次补笔：`before=N` → `baseline=N`，只处理第 N 笔之后的新增部分，旧内容永不进入替换范围。
- 模块自身写回时 `modifying=true`，`before/after` 回调直接返回，不重入、不影响 baseline。
- 精确基线标记 `authoritative`：此后同一页（wrapper / pageId / runtimeHandle 证明）的快照只更新 `lastSeen`，不再套用"空→多笔 = 已加载内容"的保护（该保护只用于未经 append 证明的冷启动首快照）。
- `getObjectList` 快照逻辑、`PageTracker` 的 alias 归并、undo groupId、2500ms 防抖全部保留；`processNewGroup` 在缓存列表落后于 `lastSeenSize` 时用 `modifying=true` 重新读取公开 `getObjectList` 再转换。
- 若 `appendObject`/`appendObjectList` 在该 Notes 版本不存在，只记录日志并退回原有 `getObjectList` 基线行为，不 panic、不改安全边界。

## 2. 公式门槛顺序修正

- 旧顺序先用 HWR 文本过 `FormulaGate`，导致 `1+1=2` 被 HWR 识别成 `I` 时根本不调用 HME。
- 现在：`formula=true` 且 HWR 文本**不含 CJK** 时，直接调用 HME；HWR 文本只用于排除中文行。HWR 文本为空时同样允许尝试 HME。
- HME 的 LaTeX 结果仍然必须通过 `FormulaGate.isPlausible`，并要求 `files/hme` 模型存在、layout 尺寸在 1..4096、render 返回非 false；任何失败保留原笔迹。
- HWR 含 CJK 时仍然绝不进入公式路径。

## 3. 纯 CJK 整行替换的映射覆盖保护

- 新增 `MappingCoverage.fullCoverage`：要求 `start[0]=0`、字符区间首尾相接、`end[last]=count-1`，即映射**恰好覆盖全部候选笔画一次**。
- 只有完整覆盖时才做纯 CJK 整行替换。
- 覆盖不完整时（例如识别出「八」但漏掉尾部拉丁笔画）：
  - `mixed=false`：整行保留，不删除任何笔迹；
  - `mixed=true`：只把映射可靠的 CJK run 纳入一次事务，未映射/拉丁笔画一律不删。

## 4. 测试

`bash test.sh`：408 断言（新增约 46 条）：

- `MappingCoverage`：完整/尾部未映射/首部未映射/中间空洞/重叠/越界/负数/长度不符/null/零笔画、`firstStroke`。
- Converter 覆盖：纯 CJK 文本 + 尾部未映射笔画，`mixed=false` 全保留、`mixed=true` 只删映射笔画、完整覆盖仍整行转换。
- 公式顺序：HWR `I` + HME `1+1=2` 转换成功且确实调用 HME；HWR 空文本仍尝试 HME；HME 结果不合格保留；CJK 行不调用 HME。
- 追加基线：空白页首笔 baseline=0 并调度、第二笔保持 0 并重新防抖、同 group；追加后快照不把新增当旧内容；旧笔记首笔 baseline=对象数、第二次追加不变；冷启动旧笔记首快照仍只建基线；不可用索引与 null wrapper fail-closed。

`tools/check_control_security.sh` 新增断言：三个定点 hook（getObjectList + appendObject + appendObjectList）、`modifying` 重入忽略、`getObjectCount` 公开读取、`MappingCoverage.fullCoverage` 必须用于整行替换、公式路径不得因弱 HWR 文本提前返回、HME LaTeX 仍受门槛约束。

全部为 JVM/源码静态验证，未在真机验证。

## 5. 需真机验证 / 未实现

- 温热新页第一笔是否 `append baseline=0` 并转换；旧测试页追加是否只转换新增部分；冷启动旧笔记是否仍只建基线。
- 公式正例（1+1=2 等）HME 输出是否可见、undo 是否恢复；HME 模型缺失/不合格时是否原样保留。
- 混排真实正例仍未取得（v106 真机只有安全保留负例），不得宣称混排或识别准确率已验收。
- 公式编辑 UI 仍未实现（只输出可见 Image，LaTeX 存 extra data）。
