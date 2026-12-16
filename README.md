# 仿宋手写（LSPosed）

挂载 `com.samsung.android.app.notes`。用户显式开启后，在新增手写笔迹连续 2.5 秒没有新笔画时，尝试用三星自身识别器和 **LXGW WenKai 真正仿宋字形**重画中文；不确定的输入保留原笔迹。默认不自动改写。

## 构建

```sh
bash build.sh
# build/fangsong-p0.apk
```

构建脚本使用自身所在目录作为项目根目录。若存在原项目签名密钥则复用，以便覆盖安装；否则生成本地测试密钥。

## 当前行为

- **默认关闭自动处理**；只有在桌面入口「仿宋手写开关」或广播中显式开启才工作。打开已有页面只建立基线，不转换旧内容；切换页面会重新建立基线。
- `WPage_GetObjectList` 检测新增笔画并重置 **2500ms** 防抖；期间任何新笔画都会取消本次计时并重新等待。按实际垂直间距拆分空间行，每次只处理本次新增的连续笔画。
- 中文识别使用 `SpenHwrTextRecognizer(zh_CN)`。纯中文只接受完整字库覆盖的结果；候选回退仅限前两名且至少三笔，既可把 `I` 回退为「工」，也避免把两笔箭头转成「十」或单笔对勾转成「一」。
- 混排行使用候选零的字符→笔画映射，按连续 CJK 片段拆分识别结果并替换；英文、数字、标点、空白及其他片段不进删除列表，原笔迹不动。映射缺失、越界、重叠或段内不连续时整行保留；混排行不做候选回退，也不会再送入 HME 公式通路。
- 孤立小点、长直线、包含其他笔画中心的闭环、局部下划线/删除线和反复折返的涂黑使用形态/位置过滤。多笔字内部的小点仍参与识别；下划线按局部字框和整行跨距双重判断，避免误删「世」的中横或真实「工」的底横。
- 字符按原始笔画框、统一字高和共同基线布局；候选变化后不会复用候选零的字符索引。替换先完整追加新对象，再删除原笔迹，失败会回滚。
- 画笔输出固定使用 InkPen2 和原颜色。v50 起主字形来自 LXGW WenKai 轮廓骨架及距离宽度，不再使用 Make Me a Hanzi 楷体 medians，也不跟随用户笔宽、压力或速度做方向放大。字形的横细竖粗、衬线和锋角来自固定字帖数据，输出仍为 `SpenObjectStroke`。
- 公式使用 Notes 已释放到 `files/hme` 的模型和 `SpenHmeRecognizerLatex`，再由 `SpenHmeRenderer` 渲染。手工 `SpenObjectFormula` 即使 `setRect` 成功也可能完全不可见，因此始终同时添加带同一 LaTeX 扩展数据的可见 `SpenObjectImage`；Formula 保留 LaTeX/源笔迹，二者作为一次撤销。
- 每次转换保存原笔画数据，`undo` 可撤销最近一次转换；最多保留 20 次，进程退出后清空。20 次仍是内存上限，不是持久化历史。
- `auto` 默认关闭，`autoFormula`、`preferHanzi` 默认开启。桌面开关或广播修改后同步写入 Notes 的 `shared_prefs/fangsong.xml`，重启 Notes 后保持。

## 手动打开和关闭（不用 adb）

在应用列表/桌面打开 **「仿宋手写开关」**：

- 「关闭自动转换（安全）」立即关闭并持久化，也会取消尚未触发的自动任务。
- 「开启自动转换」显式开启，只以当前内容为基线处理之后新增的笔画。
- 页面会显示 Notes 返回的真实状态；若 Notes 未运行，可点「打开三星笔记」后再操作。

## 广播控制与诊断

```sh
# 在 Android 侧执行
# 返回 result=1、data 中的三个布尔值，并带同名 boolean extras
am broadcast -a com.ruisui.fangsong.OP --es op status
am broadcast -a com.ruisui.fangsong.OP --es op off     # 关闭并持久化
am broadcast -a com.ruisui.fangsong.OP --es op on      # 开启、持久化，并以当前内容为基线
am broadcast -a com.ruisui.fangsong.OP --es op formulaoff  # 以下开关同样持久化
am broadcast -a com.ruisui.fangsong.OP --es op formulaon
am broadcast -a com.ruisui.fangsong.OP --es op preferhanzi --ez on false
am broadcast -a com.ruisui.fangsong.OP --es op preferhanzi --ez on true
am broadcast -a com.ruisui.fangsong.OP --es op undo
am broadcast -a com.ruisui.fangsong.OP --es op latex

# 仅识别最后 N 笔，不修改页面
am broadcast -a com.ruisui.fangsong.OP --es op formula --ei n 5
# 显式转换最后 N 笔（仅用于测试）
am broadcast -a com.ruisui.fangsong.OP --es op formula --ei n 5 --ez convert true
# 注入任意折线（仅用于测试）；坐标为页面坐标，点之间用分号分隔
am broadcast -a com.ruisui.fangsong.OP --es op addstroke --es path '150,1000;230,1000;300,1000'
# 将最后 N 笔按正常自动通路强制处理（仅用于测试）
am broadcast -a com.ruisui.fangsong.OP --es op tryconvert --ei n 5
```

日志位于 `/data/adb/lspd/log/modules_*.log`，过滤 `FangSong`。

## v50 固定仿宋字形（2026-12-16）

- 主资源改为 `assets/glyphs.txt`：从 LXGW WenKai-Regular.otf 轮廓提取骨架及距离宽度，7905 个非空字形，APK 约 2.9MB；旧楷体资源已删除。空字形/未覆盖字符安全保留原笔迹。
- 字体来源、GPLv3 和生成方法见 `THIRD_PARTY.md`；离线生成器在 `tools/extract_fangsong.py`。
- 实机对照：`/sdcard/fangsong-pretty/font-comparison-sheet.png`，含旧楷体、新仿宋及参考字帖的「工等周围」「手写转仿宋」。
- 自动回归：`auto-before-v50.png`、`auto-1s-v50.png`、`auto-final-v50.png` 和日志。三笔「工」1 秒时保留，最后输入 2.502 秒后触发，`I→工`，`removed=3 made=5`；`undo-v50.png` 验证移除 5 条并恢复原 3 笔。
- 按主人要求停止后续耗时测试，本轮未重跑公式和完整标记矩阵；相关 v49 代码未改。最终便签恢复 `diff -r` 为 0，`auto=false`。APK：`/sdcard/fangsong-pretty/fangsong-v50.apk`，SHA-256 `15b7e86c42ffe2bcd5460e8aff4a5edf9d4d3db5db0e539862f1b5963253a124`。

## v49 紧急修复（2026-12-16）

针对真实 S Pen 写字被 500ms 自动替换打断、生成笔画像「断墨」的问题：

- 根因是旧 InkPen2 参数把横向压力降到 0.48、端点最低 0.08，且点距为 13；同时 500ms 静默窗口会在正常写字停顿中替换整组笔迹。
- 在同一测试页用相同原始 InkPen2 的笔名、笔宽、颜色，对「工等周围」比较 `old`、`dense`、`pressure`、`solid`、`bold` 五种实际渲染。只加密改善有限，抬高主体和端点压力后笔画才连续厚实；最终采用 `bold`。
- 自动触发延长到连续 2500ms 无新笔画，新笔画会重置等待；`auto` 默认关闭。替换仍先完整追加新对象，再删旧对象，任一步失败都回滚已追加/已删除对象。
- 新增桌面 Activity「仿宋手写开关」，提供开启、关闭、状态显示及打开 Notes 按钮，不再只有 adb 可控。

本轮截图、日志和 APK 在平板的 `/sdcard/fangsong-fix-ink/`：

- `ink-old.png`、`ink-dense.png`、`ink-pressure.png`、`ink-solid.png`、`ink-bold.png` 及 `ink-comparison-sheet.png` 是实际 InkPen2 渲染对照。
- `debounce-v49.log` 验证一组三笔在最后输入 2.503 秒后才处理，也验证每隔 1 秒续笔会取消前一次等待，最后一笔 2.503 秒后才处理；中途 `undo` 不增加，原笔迹不变。
- `auto-before-v49.png` / `auto-final-v49.png` / `auto-final-v49.log`：最终 APK 在原始 19 笔页面注入三笔，1 秒时仍保留原始蓝色 `I`，2.502 秒后识别候选回退为「工」并完成 `removed=3 made=3`，最终三笔连续厚实。
- `control-on-valid-v49.png` / `control-off-valid-v49.png` 及对应 status 文本：桌面 Activity 的真实「开启」「关闭」按钮分别得到 `auto=true` / `auto=false`，最终保持关闭。
- `final-restored-v49.png`、`final-status-v49.txt/xml`：恢复后重新打开便签为原始 19 笔，重启 Notes 后 `auto=false`；`final-restore.diff` 和 `final-restore-after-open.diff` 均为 0 字节。
- 最终 APK：`fangsong-v49.apk`，SHA-256 `aa6bc830b978c4f91a4e2b6d61754d893503a7853ba47aaeff09a960c45a753c`。

恢复便签时需同时清理该便签的 `files/SPenSDK30/a8a05547@1797348345605.sdocx` 缓存，否则旧测试笔迹会重新出现。当前 Notes 的应用用户是 `u0_a262`；从旧 `/sdcard` 备份复制后要 `chown -R u0_a262:u0_a262` 并 `restorecon -R`，否则 Notes 会因无权读取而误报文件损坏。

本轮自动回归仍使用注入笔画；物理 S Pen 的压感与侧键边界保持不变，需主人真笔冒烟。

## v48 实测（2026-12-16）

本轮截图、日志和 APK 在平板的 `/sdcard/fangsong-item7-r3/`：

- `mixed-v48.*` / `mixed-undo-v47.png`：「中国ab 1 2!?」识别后仅将「中国」12 笔替换为仿宋，`ab 1 2!?` 对应 9 笔保留；页面对象数 19→40，撤销仅恢复中文的 12 笔。截图直接可见中文变为仿宋而英文/数字/标点仍为原始笔迹。
- `context-v48.*`：最终版本回归三组「工」及涂黑下的一组「工」，圈、局部下划线、斜删除线和涂黑仍保留。
- `mixed-runs-v47.*`：「中a文b国」候选零将「文」识别为 `☆`，最终只转换映射可靠的「中」「国」两个独立 CJK 段，其余笔画保留；没有用候选一覆盖混合行。
- `multi-repeat-v47.*`：同一 Notes 进程连续三轮各注入「你好世界」「中文测试」共 52 笔，六组均完整转换，页面 19→71→123→175、撤销栈 0→2→4→6；字库加载后每轮两行识别和替换约 0.4～0.5 秒（不含 500ms 防抖）。
- `status-v47.txt/xml`：三个开关全关时广播直接返回 `auto=false,autoFormula=false,preferHanzi=false`，恢复后返回三个 `true`；最终均开启且已持久化。
- `formula-v47.*`：最终保留的 Formula+Image 通路回归 `x+1`，对象 LaTeX、矩形、可见图像和一次撤销均正常。
- `formula-math-*-v46.*`：隔离试验用 `SpenObjectMath(false)` 包裹 Formula，读回 `formulas=1 editable=true` 且矩形有效；但正常双击仍由 Image 截获，临时移除 Image 后 Math 不可见且双击无选中/编辑 UI，套索+双击也未进入编辑器，logcat 无 `SpenMathManager`/`FloatingMathEditor` 活动。该试验证明 SDK 能构造 Math 容器，但**没有打通三星公式编辑 UI**，最终代码未合入 Math 包装或诊断开关。
- Android `input stylus` 只有 tap/swipe/motionevent 等通用命令，没有压力或侧键参数；本轮仍只能复用上一轮 stylus 三笔通路结论，物理 S Pen 压感与 `BTN_STYLUS` 侧键需主人真笔冒烟。

## v44 实测（2026-12-16）

截图和逐项日志在平板的 `/sdcard/fangsong-item7-r2/`：

- `multi-v44.*`：连续注入「你好世界」和「中文测试」两行，每行四字，分别识别 27/25 笔并完整替换，无误过滤。
- `mixed-v39.*`：同一行「中国ab 1 2!?」识别正确，但因英文/数字没有字形覆盖，整行原样保留；HME 的可疑结果 `FFTab12!,` 未通过公式门槛。当前不做混合行的局部中文替换。
- `markers-before.*` / `markers-v42.*`：调参前箭头被回退成「十」、对勾被回退成「一」；调参后箭头、对勾、叉、小点、长竖线、涂黑均保留。`context-v44.*` 验证字周围的圈、局部下划线、斜删除线、涂黑保留，同时三组「工」及涂黑下的「工」正确转换。
- `formula-xplus1-v38.*`、`formula-adivb-v38.*`、`formula-xeq1-v38.*`：分别得到 `x+1`、`a/b`、`x=1` 并可见渲染。`formula-xplus1-v44.*` 为最终版本回归；`formula-undo-v39.*` 验证 Formula+Image 一次撤销恢复原五笔。
- `persist-v39-*.log/xml`：三个开关关闭后重启仍为关闭；`auto=true` 后立即强制重启也保留（因此使用同步 `commit`）。`preferHanzi=false` 时 `I` 原样保留，开启后可回退为「工」；`autoFormula=false` 时 `x+1` 不调 HME，开启后可转换。最终三个开关均恢复开启。
- `input-stylus-gong-v44.*`：`input stylus swipe` 三笔经 Android 输入通路生成真实 Notes 笔迹，识别 `I / 工` 并自动替换成功。普通 `input swipe`（touchscreen）不会生成笔画；物理 S Pen 的压感和侧键仍需主人真笔冒烟。
- `formula-editor-doubletap.png`：双击可见公式只选中兜底 Image，菜单为剪切/复制/删除/裁剪等，没有进入三星公式编辑器。因此目前**不能确认手工 Formula 可直接编辑**，实际双击通路由 Image 截获。

## 尚未完成 / 验证边界

- 当前字形资源只覆盖中文；普通英文/数字文本安全保留，混排行仅转换映射可靠的 CJK 连续段，数学表达式走独立 HME 通路。识别器分段映射不可靠时仍会整行保留。
- 识别 API 没有暴露数值置信度，形态阈值仍可能误伤不常见写法；混排行为避免误删不做候选回退，因此个别中文可能保留原样。需要主人真实 S Pen 的更多样本继续调参。
- 公式对象包含 LaTeX 和源笔画，但 v46 的 Formula/Math 容器试验仍未打通三星公式编辑 UI；可见部分由 Image 兜底，双击选中的是 Image。
- `input stylus` 无法指定压力或侧键，物理 S Pen 压感/侧键仍待主人真笔验证。
- 撤销栈不是持久化历史；20 次上限会减少内存占用，但复杂公式/长笔画仍有进程内存成本。
