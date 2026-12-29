# Monica 桌面扩展 API v1

解锁后进入「设置 → 功能拓展 → 安装扩展」，选择 JSON 或 `.monicaplugin` 文件。核对名称、ID、版本、作者和用途后确认。作者和版本来自包内自述，当前没有签名验证。相同 ID 会提示替换，停用状态会保留。安装和更新都不会运行脚本。

## 声明式卡包模板

直接安装 [student.json](examples/student.json)。进入「卡包 → 新建」，在顶部卡片类型菜单中选择「校园卡」，填写字段后保存。模板生成普通会员卡草稿，重复选择时保留已填的同名字段和已设置的卡面。停用或移除模板后，已保存的卡片仍可编辑。

- 清单使用 UTF-8，必填字段为 `id`、`name`、`version`、`runtime`。建议使用反向域名作为 ID，以小写字母开头，限定小写字母、数字、点、连字符和下划线，最多 64 个字符。版本以数字开头，最长 32 个字符。可选 `author`、`apiVersion`（默认为 1）和 `permissions`（默认为空数组）。
- 模板使用 `runtime = "declarative"` 和 `type = "wallet.template"`。`face` 可选 Membership（默认）、Library、Transit、Bank、Cafe、Fitness、Cinema、Travel、Sunset、Dusk。
- `fields` 包含 1 至 16 个字段，每个字段有唯一的 `id` 和 `label`。`type` 默认是 `text`，可设 `sensitive: true` 作为隐藏文本。布尔字段使用 `type: "boolean"`，初值为假。

## Lua 5.4 和 Luau

在仓库根目录运行下列命令生成三个可安装的示例包。也可以自行将清单和源码文件作为 ZIP 根目录的两个文件打包，改用 `.monicaplugin` 扩展名。

```sh
python pluginRuntime/examples/package.py build/examples
```

- [Lua 5.4](examples/lua54) 使用 `runtime = "lua54"` 和 `entry = "main.lua"`。示例去除首尾空白。
- [Luau](examples/luau) 使用 `runtime = "luau"` 和 `entry = "main.luau"`。示例按首次出现的顺序保留非空行。
- [整理文本行](examples/format-lines) 使用 Lua 5.4，演示必填文本、排序选项和去重开关。

解锁后打开侧栏的「扩展工具箱」。窄窗口从底部的「所有导航项」菜单进入。工具箱按名称或 ID 搜索已启用的脚本，点击「管理扩展」可以安装、停用或移除。也可以直接从设置页运行。

未声明表单时，输入文字再点击「运行」。全局 `input` 是本次输入，脚本直接返回 UTF-8 字符串。例如：

```lua
return string.upper(input)
```

也可用 `local m = require("@monica/sdk")` 读取 `m.input`，用 `m.commands.register({ execute = function(text) ... end })` 注册一个命令。回调返回字符串，或调用 `m.ui.toast(text)` 并返回 nil。结果只显示在当前对话框。脚本可使用 math、string、table、utf8 及基础函数，具体列表见 [运行器](src/lib.rs)。

## 声明式工具表单

Lua 5.4 和 Luau 都可在脚本清单中添加 `form`。控件由 Monica 按顺序渲染，见[示例清单](examples/format-lines/manifest.json)和[脚本](examples/format-lines/main.lua)。

- 最多 16 项。`id` 遵循扩展 ID 的字符规则，最长 48 个字符。`label` 最长 64 个字符。ID 和标签各自唯一。
- `text` 是默认类型，支持多行，初始为空。仅文本可设 `required: true`，纯空白不满足必填要求。
- `select` 需要 `options`，含 2 至 16 个不同的非空短字符串，每项最长 64 个字符。默认选中第一项，脚本收到选中的字符串。
- `boolean` 是开关，初始值为 `false`，脚本收到布尔值。所有字段共用 4096 字节额度，字符串按 UTF-8 计，开关占 1 字节。

点击运行时，脚本通过 `require("@monica/sdk").values` 或 `execute(text, values)` 的第二个参数按 ID 读取本次表单，例如 `values.lines`。此时 `input` 和第一个参数均为空字符串。未声明表单或表单为空时，`values` 为 nil，回调仍只接收一个文本参数。修改字段会清除上次结果，返回列表、关闭或锁定会丢弃表单内容。

## 权限和运行边界

v1 拒绝非空权限、未知字段、额外压缩包条目和预编译脚本。宿主只传入脚本源码和手动输入，不开放保险库、网络、文件、系统命令、剪贴板或后台事件 API。安装清单、源码及启停状态保存在本地工作区的 `extensions-v1.json` 中，切勿将密钥写进源码。脚本输入和输出不会写入该清单。

每次手动执行启动一个独立进程。关闭对话框或锁定时取消执行。虚拟机设置 8 MiB 堆限额及 150 ms 中断检查，宿主设 1.5 秒超时。Windows 额外使用 Job Object 限制进程数量、内存、CPU 和部分 UI 操作。文件和网络限制依赖脚本 API 白名单，尚未实现操作系统级文件或网络隔离。请仅安装来源可信的脚本。

压缩包上限 128 KiB，清单 16 KiB，源码 64 KiB，输入和输出各 4096 字节。每个工作区最多 64 个扩展，序列化后的本地清单上限 4 MiB。

桌面构建需要 Rust 1.97.0、C/C++ 工具链和 Cargo 依赖。Gradle 分别编译两个原生运行器，并将它们与许可说明放入应用资源的 `plugins` 目录。
