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
- 中文识别使用 `SpenHwrTextRecognizer(zh_CN)`。只接受完整字库覆盖且含 CJK 的结果；候选回退仅限前两名，避免低排名候选把标记变成文字。
- 小点仍参与识别。长直线、包含其他笔画中心的闭环、下划线和涂改线使用形态/位置过滤，标记不进入识别也不会被删除。
- 字符按原始笔画框、统一字高和共同基线布局；候选变化后不会复用候选零的字符索引。替换先完整追加新对象，再删除原笔迹，失败会回滚。
- 画笔使用方向相关压力（横细竖粗）、起笔/收笔渐变量和方向相关笔宽。
- 公式使用 Notes 已释放到 `files/hme` 的模型和 `SpenHmeRecognizerLatex`，再由 `SpenHmeRenderer` 渲染。当前 Notes 版本的公式基类 `setRect` 会返回 `E_DATA_NOT_FOUND`，因此保留含 LaTeX/源笔迹的 `SpenObjectFormula`，并添加带同一 LaTeX 扩展数据的可见 `SpenObjectImage`；二者作为一次撤销。
- 每次转换保存原笔画数据，`undo` 可撤销最近一次转换；最多保留 5 次，进程退出后清空。

## 控制与诊断

```sh
# 在 Android 侧执行
am broadcast -a com.ruisui.fangsong.OP --es op status
am broadcast -a com.ruisui.fangsong.OP --es op off     # 本次进程关闭自动处理
am broadcast -a com.ruisui.fangsong.OP --es op on      # 开启，并以当前内容为基线
am broadcast -a com.ruisui.fangsong.OP --es op formulaoff
am broadcast -a com.ruisui.fangsong.OP --es op formulaon
am broadcast -a com.ruisui.fangsong.OP --es op undo
am broadcast -a com.ruisui.fangsong.OP --es op latex

# 仅识别最后 N 笔，不修改页面
am broadcast -a com.ruisui.fangsong.OP --es op formula --ei n 5
# 显式转换最后 N 笔（仅用于测试）
am broadcast -a com.ruisui.fangsong.OP --es op formula --ei n 5 --ez convert true
```

日志位于 `/data/adb/lspd/log/modules_*.log`，过滤 `FangSong`。

## 尚未完成 / 验证边界

- 当前字形资源只覆盖中文，普通英文/数字文本会安全保留；数学表达式走独立 HME 通路。
- 识别 API 没有暴露数值置信度，现用候选排名、完整字库覆盖、字符笔画映射和形态启发式降低误转换，仍需要更多真实笔迹样本调参。
- 设备自动通路使用 native `addstroke` 注入普通新笔画验证；还需一次真实 S Pen 书写冒烟测试。
- 公式对象包含 LaTeX 和源笔画，但尚未验证三星公式编辑 UI 是否能直接打开该手工对象；可见部分目前由图像兜底。
- 开关默认在重启 Notes 后恢复为开启；撤销栈不是持久化历史。
