# v111：原生 undo 后不再自动重做

版本：`versionCode 111` / `versionName 6.0-safety-r12`
范围不变：仅 `com.samsung.android.app.notes` 进程、仅 Samsung 公开 SDK，无 native/private hook、无系统面改动。

## 0. v110 真机结论

公式渲染已通过：新页 5 笔 HWR/HME 得到 `+1=`，`renderer ready font=160`、`layout 812x266`、`formula: rendered 828x282 opaque=1482 font=160`，公开 `setImage(Bitmap, Rect)` 生成单个可见 Image，原 5 笔被一次事务替换，截图可见。

但撤销后出现自动重做（失败）：

1. 初次转换后 `status baseline=1, lastSeen=1, list=1, undo=1`。
2. 点 Samsung Notes 原生 undo：5 条 `object listener: ignored history event 1`，实际已恢复原 5 笔。
3. 随后 `auto: strokes 1->5, wait 2500 ms reason=same-identity`。
4. 2.5 秒后重新识别 4 笔为 `-1=` 并渲染，再次 `auto: converted ... removed=4 added=1`，最终 `baseline=2, lastSeen=2, list=2, undo=2`。

根因：v110 只把 history 事件当"忽略"，既没有更新 baseline，也没有抑制后续 snapshot 触发的自动转换；恢复的 5 笔被当成"新增"重新转换。

## 1. 修复：history 恢复抑制 + 事务核对

新增两个纯 Java 组件：

- `core/HistoryGuard`
  - `isHistoryEvent(type)`：`UNDO(1)/REDO(2)/REMOVE(3)` 为历史事件；`COMMIT(0)/SUBMIT(4)` 才是用户新增。
  - `onHistoryEvent(type, groupId)`：进入抑制状态，并记录所属视觉页 group。
  - `onUserAdd(groupId)`：真正的用户新增才解除抑制（同 group）。
  - `isSuppressedFor(groupId)`：抑制按视觉页隔离，不会误伤其他页面。
- `core/UndoReconcile`
  - `decide(historyType, entryGroupId, currentGroupId, anyAddedStillPresent, anyOriginalPresent)` → `DROP / KEEP / CLEAR`。
  - 只有 `UNDO/REMOVE` 且**模块新增对象已全部不在页面上**、**至少一条原笔迹快照已回到页面**（按点数+首尾坐标比对）才 `DROP` 一次；`REDO` 或无法证明时 `KEEP`；跨 group 才 `CLEAR`。因此连续 undo/redo 不会重复扣栈，也不会误转换。

`FangSongModule` 接入：

- 监听器收到 `UNDO/REDO/REMOVE`：取消待执行任务 → `historyGuard.onHistoryEvent` → 用公开 `getObjectCount(false)` 取恢复后的对象数 → `PageTracker.forceBaseline(...)` 把**恢复内容作为新 baseline** → 刷新列表 → `reconcileUndoAfterHistoryLocked` 核对 undo 栈 → 记录 `history: type=... restored=... baseline=... auto suppressed undoDepth=...`。
- `onPageObjects` 快照路径：若当前 group 处于抑制状态且快照变大，不再调度转换，而是 `forceBaseline` 采用恢复后的大小并记录 `auto: suppressed after history; adopted restored baseline=N`。这正是 v110 里 `auto: strokes 1->5 ... reason=same-identity` 那条路径。
- `processNewGroupLocked` 增加抑制检查：抑制期间直接跳过并同步 baseline，日志 `auto: skipped; history restore suppression active`。
- 模块自身 undo（广播 `undo`）成功后也把恢复内容设为 baseline（`module-undo-baseline`）并进入抑制，避免自撤销后被自动重做。
- 抑制解除：只有收到真正的用户新增（`COMMIT/SUBMIT` 且被接受）才 `historyGuard.onUserAdd(groupId)`，此后仍按既有规则只处理新增组合。

## 2. 覆盖范围

- 文字事务与公式事务都走同一 `Replacement` + `pushUndo` + history 抑制路径，因此两者都被覆盖。
- undo 栈深度：`DROP` 只在"新增对象已消失且原笔迹已回来"时发生一次，`KEEP` 兜底，`CLEAR` 只用于换页；不会重复扣栈。
- 失败保守：无法证明恢复时 `KEEP`，只抑制转换，不删除、不改写任何笔迹。

## 3. 测试（`bash test.sh`：508 断言，新增 27 条）

- `HistoryGuard`：初始不抑制；undo/redo/remove 判定；抑制按 group 隔离；用户新增解除抑制；跨 group 用户新增不误解锁；reset 生效；事件计数。
- `UndoReconcile`：原生 undo 恢复原笔迹 → `DROP`；新增对象仍在 → `KEEP`；无法证明 → `KEEP`；redo → `KEEP`；remove → `DROP`；跨 group / 未知 group → `CLEAR`；纯函数幂等。
- `PageTracker.forceBaseline`：恢复内容不调度转换、baseline/lastSeen 采用恢复大小、身份保持；之后真实用户新增只转换新增一笔；恢复后的快照不重复转换；不同身份不误判为活动页。

`tools/check_control_security.sh` 新增 `history_restore_suppression`、`undo_reconcile`：断言 `HistoryGuard`/`UndoReconcile` 关键方法、`historyGuard.onHistoryEvent/onUserAdd`、`reconcileUndoAfterHistoryLocked`、`forceBaseline` + `history-restored-baseline`、抑制期间跳过转换的日志、模块 undo 采用 `module-undo-baseline`。

全部为 JVM/源码静态验证，未真机验证。

## 4. 保留项

- v110 `FormulaSizing`（行高定字号 36..160）、`ClosedNoteLogPolicy`、`FormulaGate`、公开 `setImage(Bitmap, Rect)`、空位图拒绝。
- v108 公开 `SpenWNote$ObjectEventListener` 基线（真机已通过）。
- v107 `MappingCoverage` 全量覆盖；混排仍只有安全保留负例，识别准确率未验收；公式编辑 UI 仍未实现。

## 5. 需真机验证

- 一次原生 undo 撤销公式/文字事务后，恢复的原笔迹是否保持、2.5 秒后不再自动重做；`status` 的 baseline/lastSeen/list 是否等于恢复后的数量、undo 深度是否与事务一致。
- 撤销后再真正新增笔迹，是否只处理新增组合。
- 连续 undo/redo 是否不重复扣栈、不误转换。
- 冷启动旧笔记只建基线、旧页只转新增回归；混排保留负例与三种笔形回归。
