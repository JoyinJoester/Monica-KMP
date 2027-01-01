# Monica 桌面扩展 API v1

解锁后进入「设置 → 功能拓展」。首次打开时可以直接选择随附的「去除首尾空白」「去除重复行」「校园卡」或 Lagoon 轮盘主题，确认后安装。已有扩展时，点「随附扩展」可查看其余选项。可以按启用状态筛选，或搜索名称、ID、作者、运行时和轮盘标签。

点「安装扩展」可选择外部 JSON 或 `.monicaplugin` 文件。核对名称、ID、版本、作者和用途后确认。作者和版本来自包内自述，当前没有签名验证。相同 ID 会提示替换，停用状态会保留。安装和更新都不会运行脚本。

脚本可以在管理页或「扩展工具箱」运行。工具箱中点选待授权的工具可直接打开其设置。选择登录记录后，每次运行都要单独确认分享范围。结果区的复制按钮沿用 Monica 的剪贴板清理设置。

## 声明式卡包模板

直接安装 [student.json](examples/student.json)。进入「卡包 → 新建」，在顶部卡片类型菜单中选择「校园卡」，填写字段后保存。模板生成普通会员卡草稿，重复选择时保留已填的同名字段和已设置的卡面。停用或移除模板后，已保存的卡片仍可编辑。

- 清单使用 UTF-8，必填字段为 `id`、`name`、`version`、`runtime`。建议使用反向域名作为 ID，以小写字母开头，限定小写字母、数字、点、连字符和下划线，最多 64 个字符。版本以数字开头，最长 32 个字符。可选 `author`、`apiVersion`（默认为 1）和 `permissions`（默认为空数组）。
- 模板使用 `runtime = "declarative"` 和 `type = "wallet.template"`。`face` 可选 Membership（默认）、Library、Transit、Bank、Cafe、Fitness、Cinema、Travel、Sunset、Dusk。
- `fields` 包含 1 至 16 个字段，每个字段有唯一的 `id` 和 `label`。`type` 默认是 `text`，可设 `sensitive: true` 作为隐藏文本。布尔字段使用 `type: "boolean"`，初值为假。

## Lua 5.4 和 Luau

在仓库根目录运行下列命令生成四个可安装的示例包。也可以自行将清单和源码文件作为 ZIP 根目录的两个文件打包，改用 `.monicaplugin` 扩展名。

```sh
python pluginRuntime/examples/package.py build/examples
```

- [Lua 5.4](examples/lua54) 使用 `runtime = "lua54"` 和 `entry = "main.lua"`。示例去除首尾空白。
- [Luau](examples/luau) 使用 `runtime = "luau"` 和 `entry = "main.luau"`。示例按首次出现的顺序保留非空行。
- [整理文本行](examples/format-lines) 使用 Lua 5.4，演示必填文本、排序选项和去重开关。
- [登录标签](examples/entry-label) 使用 Luau，演示单选、编号和单次分享。安装后打开该扩展的「设置」，开启「允许选择登录记录」并保存。点击「运行」，选择记录，核对标题和主机名，点击「仅本次分享并运行」。

解锁后打开侧栏的「扩展工具箱」。窄窗口从底部的「所有导航项」菜单进入。工具箱按名称或 ID 搜索已启用的脚本，点击「管理扩展」可以安装、停用或移除。也可以直接从设置页运行。

未声明表单且未申请权限时，输入文字再点击「运行」。全局 `input` 是本次输入，脚本直接返回 UTF-8 字符串。例如：

```lua
return string.upper(input)
```

也可用 `local m = require("@monica/sdk")` 读取 `m.input`，用 `m.commands.register({ execute = function(text) ... end })` 注册一个命令。回调返回字符串，或调用 `m.ui.toast(text)` 并返回 nil。结果只显示在当前对话框。脚本可使用 math、string、table、utf8 及基础函数，具体列表见 [运行器](src/lib.rs)。

## Windows 快捷轮盘

解锁 Monica 后按 `Ctrl+Alt+M`，在指针位置打开轮盘。可在「设置 → 自动填充」更改快捷键。点击扇区，或按住鼠标左键拖动后松开。带箭头的扇区有外圈操作。点击中心、按 Esc 或再次按快捷键关闭。键盘可用左右键切换，上键进入子项，下键返回，Enter 选择。

「全局填充」打开账号选择器，外圈可以限定用户名、密码或当前验证码。选择账号并确认后才会尝试填充唤出轮盘前的目标。直接点击「扩展工具箱」可查看全部工具。

Lua 5.4 和 Luau 工具可在 `manifest.json` 中添加可选的 `wheel` 字段。例见[整理文本行](examples/format-lines/manifest.json)与[登录标签](examples/entry-label/manifest.json)。

```json
"wheel": { "label": "整理行", "icon": "list", "tone": "tertiary" }
```

- `label` 是必填短标签，最多 16 个 UTF-16 代码单元。中心显示工具全名。
- `icon` 可选 `code`（默认）、`edit`、`list`、`link`、`quote`、`favorite`。随主题变化的 `tone` 可选 `primary`（默认）、`secondary`、`tertiary`。
- 外圈按安装顺序显示前三个声明了轮盘且已启用、已获所需授权的脚本。停用或更改授权后，下次打开轮盘即生效。`wheel` 中的样式只作用于该工具的扇区。
- 展开轮盘时读取本地扩展目录，悬停只预览名称与样式。选择工具后可在 Monica 中填写表单，再确认运行。脚本接收原有 API 允许的输入。轮盘提供的样式和入口不增加权限。

## 快捷轮盘主题

在「设置 → 功能拓展 → 安装扩展」安装 [浅海 · Lagoon](examples/lagoon.json)，点击「预览轮盘主题」，确认后点「应用」。按 `Ctrl+Alt+M` 查看轮盘。点击「正在使用此轮盘主题 → 恢复默认值」可回到 Monica 的配色与形状。每次只能应用一个主题，停用、移除或替换当前主题会恢复默认。重新启用后可再次预览和应用。

纯样式插件使用 `runtime = "declarative"` 和 `type = "wheel.theme"`，只需一个 UTF-8 JSON 文件。Lua 5.4 与 Luau 工具也可在清单顶层添加同一个 `wheelTheme` 对象。`wheel` 描述脚本自己的快捷入口，`wheelTheme` 定义用户可以选择的整套轮盘外观。两者可独立使用。

```json
{
  "id": "example.lagoon",
  "name": "浅海 · Lagoon",
  "version": "1.0.0",
  "author": "Monica",
  "runtime": "declarative",
  "type": "wheel.theme",
  "wheelTheme": {
    "primary": "#006A68",
    "secondary": "#527CA9",
    "tertiary": "#C55822",
    "center": "clover",
    "cornerRadius": 16,
    "iconSize": 30
  }
}
```

- `primary`、`secondary`、`tertiary` 接受 `#RRGGBB` 色值。Monica 按当前浅色或深色模式生成容器色、选中色和前景色。省略颜色时使用应用主题作为来源。
- `center` 控制中心造型，可选 `flower`（默认）、`clover`、`circle`、`burst`。`cornerRadius` 是 8 到 36 的整数（默认 24），实际圆角随扇区空间收缩。`iconSize` 是 24 到 32 的整数（默认 28），随界面缩放。
- 安装、预览和应用主题只读取声明的样式。主题权限与脚本授权独立，操作名称、图标含义、点击目标和填充确认流程由 Monica 控制。

## 声明式工具表单

Lua 5.4 和 Luau 都可在脚本清单中添加 `form`。控件由 Monica 按顺序渲染，见[示例清单](examples/format-lines/manifest.json)和[脚本](examples/format-lines/main.lua)。

- 最多 16 项。`id` 遵循扩展 ID 的字符规则，最长 48 个字符。`label` 最长 64 个字符。ID 和标签各自唯一。
- `text` 是默认类型，支持多行，初始为空。仅文本可设 `required: true`，纯空白不满足必填要求。
- `select` 需要 `options`，含 2 至 16 个不同的非空短字符串，每项最长 64 个字符。默认选中第一项，脚本收到选中的字符串。
- `boolean` 是开关，初始值为 `false`，脚本收到布尔值。
- `radio` 与 `select` 规则相同，但显示为 2 至 5 个单选项。
- `counter` 是 1 至 100 的整数步进器，初值为 1，脚本收到数字。

所有字段和记录预览共用 4096 字节额度，字符串按 UTF-8 计，开关和整数各占 1 字节。用户可在每个工具的设置中保存非文本控件的默认值或恢复默认值。运行时调整选项只影响当次对话框。

点击运行时，脚本通过 `require("@monica/sdk").values` 或 `execute(text, values)` 的第二个参数按 ID 读取本次表单，例如 `values.lines`。此时 `input` 和第一个参数均为空字符串。表单为空且未申请权限时，`values` 为 nil，回调仍只接收一个文本参数。修改字段会清除上次结果，返回列表、关闭或锁定会丢弃表单内容。

## 权限和运行边界

在「设置 → 功能拓展」中展开任一扩展的「风险与权限」，可查看它的运行方式、可访问的数据和当前授权。安装或替换前也会显示这些信息，新版本首次申请登录预览时会单独提示。已授权的工具可在面板中直接撤销授权，保留表单默认值。

脚本可声明 `"permissions": ["entry.preview"]`，默认关闭。开启选择器后，每次运行仍要由用户选择一条本地登录记录并确认。选择器排除外部库、已归档、已删除、分组封面和非密码类型的条目。标题须符合标签规则（1 至 64 个字符，无首尾空白、控制符或格式控制符）。每次提交都会清除选择。停用会撤销权限，重新安装或替换会重置授权和默认值。

申请此权限的工具最多可定义 14 个控件，宿主保留两个字段。脚本通过 `values["entry.title"]` 和 `values["entry.host"]` 读取预览内容。主机名取自主网址的 HTTP(S) 主机部分，排除端口、路径、查询和片段。网址为空、过长、含用户信息或无法解析时，主机名为空字符串。即使未定义控件，这类脚本也使用表单调用约定。记录 ID、用户名、密码和备注均不会传入脚本。

v1 拒绝其他权限、模板权限、未知字段、额外压缩包条目和预编译脚本。脚本接口不提供保险库查询或写入、网络、文件、系统命令、剪贴板或后台事件。安装清单、源码、授权、默认选项及启停状态保存在本地工作区的 `extensions-v1.json` 中，切勿将密钥写进源码。运行时输入、记录预览和输出不会写入该清单。

每次手动执行启动一个独立进程。关闭对话框或锁定时取消执行。虚拟机设置 8 MiB 堆限额及 150 ms 中断检查，宿主设 1.5 秒超时。Windows 额外使用 Job Object 限制进程数量、内存、CPU 和部分 UI 操作。Windows 的虚拟机线程使用受限令牌，额外限制打开普通用户文件，限制设置失败时拒绝运行。网络限制依赖脚本 API 白名单，其他桌面平台的文件限制也依赖白名单。请仅安装来源可信的脚本。

压缩包上限 128 KiB，清单 16 KiB，源码 64 KiB，输入和输出各 4096 字节。每个工作区最多 64 个扩展，序列化后的本地清单上限 4 MiB。

桌面构建需要 Rust 1.97.0、C/C++ 工具链和 Cargo 依赖。Gradle 分别编译两个原生运行器，并将它们与许可说明放入应用资源的 `plugins` 目录。
