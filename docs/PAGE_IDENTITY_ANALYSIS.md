# 页面身份信号分析（v105）

## 已有 probe / 旧实现检查

- 仓库内旧实现 `legacy/v57/src/com/ruisui/fangsong/FangSongModule.java` 与 `build/FangSongModule.v9.java.bak`：
  - 只 hook `SpenWPage.getObjectList` / 隐藏 native `WPage_GetObjectList`，捕获 `SpenWPage` 包装对象并只调用 `getId()` 作为页面身份。
  - 在 `id` 变化时直接重置 `autoBaseline` 并清空动作（旧版未做包装对象归并）；没有读取 `getRuntimeHandle()` 或对象列表身份。
- 已有 probe 资料：`/tmp/android-probe/api2.txt`（由项目早期反射 probe 生成，列出 Samsung Notes `/tmp/notes.apk` 中 `SpenWPage`、`SpenWNote`、`SpenObjectBase` 的公开/隐藏方法），以及 `/tmp/dex/classes8.dex` 中 `SpenWPage` 的反汇编检查（分析文件只写到项目 `build/analysis-smali/`，未修改设备）：
  - `SpenWPage` Kotlin 类只有私有字段 `mHandle`；公开方法包含 `getId()`、`getRuntimeHandle()`、`getObjectList()`、`getObjectList(int)`、`getModifiedTime()`、宽度/高度/模板等；**没有任何公开父文档/父笔记 getter**，无法从 `SpenWPage` 公开 API 直接取得所属 `SpenWNote`。
  - `SpenWPage.getId()` -> native `WPage_GetId` -> `SPen::WPage::GetId` -> `SPen::PageImplBase::GetUuid()`（页面 UUID 字段）。
  - `SpenWPage.getRuntimeHandle()` -> native `WPage_GetRuntimeHandle` -> `SPen::WPage::GetRuntimeHandle` -> `SPen::PageImplBase::GetRuntimeHandle()`（native 页面 runtime handle；`mHandle`/`WPageInstanceManager::FindPage` 也使用该 handle）。
  - `WPage_GetObjectList` 把 native `ObjectList` 转为 Java `SpenObjectBase` 列表；`SpenObjectBase` 公开 `getId()`（对象 UUID，native `ObjectBase::GetUuid`）与 `getRuntimeHandle()`（native 对象 runtime handle）。
  - `SpenWPage.equals/hashCode` 基于 `mHandle`；`mHandle` 不同即不同包装绑定。

## 真机证据与设计边界

主 agent 的 v104 真机日志显示：同一空白视觉页在 02:47:53.407 交替出现两个不同 `getId` 的空页快照（`33661448-...` 与 `33662672-...`），随后首笔只把其中一个 id 记为 baseline=1，第二笔在另一包装对象上触发 `auto 1->2`。说明不能只靠 `getId`/`thisObject` 判断视觉页面，也不能把所有 id 全局合并。

由于公开 API 没有父文档关系，v105 采用以下**可证明**信号（全部来自公开方法，不使用时间窗口猜测）：

1. **身份直接匹配**：同一 wrapper 对象、相同非空 pageId；或 pageId 缺失/一致时匹配 `getRuntimeHandle()`。若两个非空 pageId 冲突，则即使数字 handle 碰撞也不合并（fail-closed）。
2. **对象列表内容证明**：两个非空快照的对象列表按顺序满足前缀关系（相等/扩展/截断），且每个对应对象的公开 `getId()` 相同（两边都有 id 时要求 id 相等；id 缺失时才允许用 `getRuntimeHandle()` 匹配）。满足则判为同一视觉页，合并 alias、保留 baseline/group/undo，并按扩展/截断更新 lastSeen。任一 key 无效或序列前缀不匹配则不合并。
3. **空白页候选**：空白快照按身份记入有限的 empty candidate 集合（不立即清空已有内容的页面状态）。候选身份出现首笔（0→1）按新增处理；若一次暴露多条（>1）按已加载内容建 baseline，不转换。旧空白页组的身份在切换到新组前会保留为候选，支持两个不同 wrapper/id 的空白页交替首笔/次笔。
4. **fail-closed**：非空未知页面与当前内容无法证明同页时，按新页面处理：建立 baseline=size、不转换、清空 undo、隔离 group；空身份探针被记录为候选但不破坏当前活动页/定时器/undo。已有的多笔加载保护（空→多笔仅 baseline）保留。
5. **undo 绑定视觉页组**：`UndoEntry` 记录 `PageTracker` 的 groupId，撤销只在当前视觉页组未变时执行；同页包装对象交替合并保持 groupId，因此不会清 undo；真实换页/换笔记的新 group 会清旧 undo。

## 日志

新增日志只包含非敏感诊断字段：wrapper `identityHashCode`（十六进制）、页面 id/ runtime handle（原有页面标识）、对象数量、归并原因字符串（`same-identity`、`content-prefix-extension`、`empty-candidate-first-stroke`、`new-page-baseline` 等），不记录对象 UUID、坐标、正文等额外隐私数据。识别日志保持原行为。
