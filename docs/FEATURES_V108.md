# v108：公开 ObjectEventListener 作为真实输入信号

版本：`versionCode 108` / `versionName 6.0-safety-r9`
范围不变：仅 `com.samsung.android.app.notes` 进程、仅 Samsung 公开 SDK 类型，无 native/private hook、无系统面改动。

## 1. v107 未命中的证据（记录，不当作已修复）

主 agent 真机（v107，SHA `7131f97e...`）流程：force-stop Notes → 重启 → auto on → 新笔记 → 等 4 秒 → 两条曲线「八」。

日志只有：

- 两个空快照 `reason=empty-identity-known; active page preserved`
- 两笔后 `page changed ... baseline=2 reason=empty-candidate-loaded-content`

**没有任何** v107 的 `append:` / `append-baseline-*` 回调。系统 Notes 日志显示真实写入为 `Model_WPage: AppendObject (...) object(...) type=[1]`，即真实手写没有经过公开 `SpenWPage.appendObject`/`appendObjectList` 包装方法。因此：

- v107 的公开 append hook 不能作为"捕获到用户输入"的证据；它只保留为模块自身公开写回路径（`modifying=true` 重入忽略）与可能的其他调用方使用。
- 该次真机结果：原笔迹保留、`status auto=true`，即首笔未转换。README 不再把 v107 首笔写成真机通过。

## 2. 本次采用的公开信号

在 `/tmp/fangsong-smali`（Notes APK 反汇编，只读分析）确认存在以下**公开** API：

- `SpenWNote.registerObjectEventListener(SpenWNote$ObjectEventListener)` / `deregisterObjectEventListener`
- `SpenWNote$ObjectEventListener`：
  - `onObjectAdded(SpenWPage page, ArrayList<SpenObjectBase> objectList, int historyEventType)`
  - `onObjectChanged(SpenWPage page, SpenObjectChangedInfo changedInfo, int historyEventType)`
  - `onObjectRemoved(SpenWPage page, ArrayList<SpenObjectBase> objectList, int historyEventType)`
  - 常量：`HISTORY_EVENT_TYPE_COMMIT=0`、`UNDO=1`、`REDO=2`、`REMOVE=3`、`SUBMIT=4`
- `SpenWPage.getObjectCount(boolean)`、`getObjectList()`、`getId()`、`getRuntimeHandle()`、`getWidth()/getHeight()`
- `SpenWNote.getPage(int)`、`getPageList()`、`getPageCount()`、`getPageIndexById(String)`、`getPageIdByIndex(int)`、`getDocumentType()`

实现方式（`FangSongModule.hookNoteObjectListener`）：

- 只对 `SpenWNote` 的**公开构造器**用 `hookAllConstructors`（唯一一处），构造完成后通过公开 `registerObjectEventListener` 注册一个 `java.lang.reflect.Proxy` 监听器；不 hook 任何 `WNote_*` native/private 方法，不 hook `Model_WPage`。
- 监听器只处理 `onObjectAdded`：
  - `historyEventType` 为 `COMMIT(0)` 或 `SUBMIT(4)` 才算用户新增；`UNDO/REDO/REMOVE` 与未知值一律忽略（不改基线、不调度、不动 undo）。
  - `addedCount = objectList.size()`，`afterCount = page.getObjectCount(false)`（失败时退化为 `lastSeenSize + addedCount`），于是 `before = afterCount - addedCount` 是精确的追加前对象数。
- 交给 `PageTracker.onObjectAddedEvent`，复用 v107 的精确基线状态机：
  - 空白页首笔：`baseline=0`、`lastSeen=1`，2500ms 后转换；
  - 旧笔记首次补笔：`baseline=已有对象数`，只处理新增部分；
  - 同一页（wrapper / pageId / runtimeHandle 证明）保留 group 与 undo；真实换页清 undo。
- 模块自身写回（`modifying=true`）在监听器里直接忽略并记录 `object listener: module write ignored`，避免自触发。
- 监听器收到新对象后，把 `objectList` 补进缓存的 `lastList`（前面用 `null` 占位对齐 baseline），必要时再用 `modifying=true` 重读公开 `getObjectList`，保证转换范围精确。
- 每页最多注册一次（`registeredNotes` 去重）；注册失败只记日志，退回 `getObjectList` 快照基线（fail-closed，不会误转旧笔记）。

## 3. 仍然 fail-closed 的部分

- 若该 Notes 版本既不触发公开 append 包装方法、也不触发公开 `ObjectEventListener`，则只保留 `getObjectList` 快照逻辑：冷启动旧笔记首个非空快照仍然**只建基线不转换**，新页首笔不转换（明确限制，不伪造修复）。
- 没有任何基于时间、修改时间或"空后非空"的新旧猜测；`PageTracker` 里也没有 `currentTimeMillis/nanoTime`。
- 监听器不读取笔迹正文、不写系统文件；日志只有 wrapper `identityHashCode`、page id、runtimeHandle、计数与原因字符串。

## 4. 测试

`bash test.sh`：438 断言（新增 30 条 `onObjectAddedEvent`）：

- 空白页 1 笔 → baseline 0 并调度；第 2 笔保持 0、lastSeen=2、同 group。
- 旧笔记（已有 6 对象）补 1 笔 → baseline 6、lastSeen 7；再补一笔仍 6/8。
- `SUBMIT` 批量 3 笔 → baseline 10、lastSeen 13。
- `UNDO/REDO/REMOVE/未知` 全部忽略，且不改 baseline/lastSeen、不调度。
- `addedCount=0`、`addedCount>afterCount`、null wrapper → fail-closed。
- authoritative 基线后出现更大快照：仍保持 baseline 0 并调度（不被"空→多笔"保护吞掉）。
- **模拟 v107 append hook 完全不命中**：只用监听器事件也能得到冷空白页 baseline 0、冷旧笔记 baseline=已有对象数。
- 没有任何证明的首次非空快照仍只建基线（fail-closed 保留）。

`tools/check_control_security.sh` 新增：`note_object_listener_baseline`，断言只有 1 处 `hookAllConstructors`、只 hook `SpenWNote` 公开构造器、通过公开 `registerObjectEventListener` + Proxy 注册、只处理 `onObjectAdded`、`isUserAddEvent` 过滤、禁止 `WNote_*`/`Model_WPage`/`WPage_AppendObject` 等 private/native token、authoritative 基线不得回退。

全部为 JVM/源码静态验证，未真机验证。

## 5. 需真机验证

- 真实手写是否触发公开 `ObjectEventListener.onObjectAdded`（这是本轮修复的关键假设，v107 已证明公开 append 包装方法不被使用）。
- 温热新页首笔是否 `baseline=0` 并转换；旧测试页追加是否只转换新增；冷启动旧笔记是否只建基线。
- `HISTORY_EVENT_TYPE` 实际取值与一次手写事件的 `objectList` 数量（1 笔是否就是 1 个对象）。
- 公式正例（v107 的 HME 顺序修复保留）与 undo、混排保留负例、纯中文与三种笔形回归。
- 混排仍只有安全保留负例，识别准确率未验收；公式编辑 UI 仍未实现。
