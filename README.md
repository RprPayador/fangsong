# 仿宋手写（LSPosed）

挂载 `com.samsung.android.app.notes`，在新增手写笔迹停笔约 500ms 后，尝试用三星自身识别器和 Make Me a Hanzi 中心线重画中文；不确定的输入保留原笔迹。

## 构建

```sh
bash build.sh
# build/fangsong-p0.apk
```

构建脚本使用自身所在目录作为项目根目录。若存在原项目签名密钥则复用，以便覆盖安装；否则生成本地测试密钥。

## 当前行为

- 默认开启自动处理，但打开已有页面只建立基线，不转换旧内容；切换页面会重新建立基线。
- `WPage_GetObjectList` 检测新增笔画并重置 500ms 防抖；按实际垂直间距拆分空间行。
- 中文识别使用 `SpenHwrTextRecognizer(zh_CN)`。只接受完整字库覆盖且含 CJK 的结果；候选回退仅限前两名且至少三笔，既可把 `I` 回退为「工」，也避免把两笔箭头转成「十」或单笔对勾转成「一」。
- 孤立小点、长直线、包含其他笔画中心的闭环、局部下划线/删除线和反复折返的涂黑使用形态/位置过滤。多笔字内部的小点仍参与识别；下划线按局部字框和整行跨距双重判断，避免误删「世」的中横或真实「工」的底横。
- 字符按原始笔画框、统一字高和共同基线布局；候选变化后不会复用候选零的字符索引。替换先完整追加新对象，再删除原笔迹，失败会回滚。
- 画笔使用方向相关压力（横细竖粗）、起笔/收笔渐变量和方向相关笔宽。
- 公式使用 Notes 已释放到 `files/hme` 的模型和 `SpenHmeRecognizerLatex`，再由 `SpenHmeRenderer` 渲染。手工 `SpenObjectFormula` 即使 `setRect` 成功也可能完全不可见，因此始终同时添加带同一 LaTeX 扩展数据的可见 `SpenObjectImage`；Formula 保留 LaTeX/源笔迹，二者作为一次撤销。
- 每次转换保存原笔画数据，`undo` 可撤销最近一次转换；最多保留 20 次，进程退出后清空。20 次仍是内存上限，不是持久化历史。
- `auto`、`autoFormula`、`preferHanzi` 默认开启，广播修改后同步写入 Notes 的 `shared_prefs/fangsong.xml`，重启 Notes 后保持。

## 控制与诊断

```sh
# 在 Android 侧执行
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

- 当前字形资源只覆盖中文，普通英文/数字文本会安全保留；混合行目前整行保留，数学表达式走独立 HME 通路。
- 识别 API 没有暴露数值置信度，形态阈值仍可能误伤不常见写法；需要主人真实 S Pen 的更多样本继续调参。
- 公式对象包含 LaTeX 和源笔画，但三星公式编辑 UI 尚未打通；可见部分由 Image 兜底，双击选中的是 Image。
- 撤销栈不是持久化历史；20 次上限会减少内存占用，但复杂公式/长笔画仍有进程内存成本。
