# 在桌面版使用 Monica CLI 和 MCP

打开 **设置 → 安全 → Monica CLI / MCP**。这里显示随桌面版安装的命令行程序路径。「打开终端」进入完整 CLI 的终端界面；也可以在自己的终端中直接运行该路径。在 PowerShell 中，使用 `& "完整路径\monica-pass.exe" --help`。这些操作不要求另装独立 CLI，也不会把桌面主密码交给 AI。

## 管理桌面端本地、KeePass 和 Bitwarden 登录项

本地库解锁后即可授权。使用 KeePass 或 Bitwarden 时，先在 Monica 打开目标库或账号，再从该工作区按 `Ctrl+,` 进入设置，选择「安全」。在对应来源下点「允许 CLI 管理」，复制界面给出的命令。保留前面的 `desktop --client <会话文件>`，替换最后的子命令：

| 子命令 | 用途 |
| --- | --- |
| `sources` | 查看当前授权的来源、权限、联动协议版本，以及服务端公布的可用操作。 |
| `search [关键词] [--offset N]` | 按登录项标题搜索，每页 25 项；有下一页时返回 `nextOffset`。 |
| `open <handle>` | 在 Monica 打开该记录，可继续用桌面编辑器修改其他字段。 |
| `rename <handle> "新标题"` | 通过原库修改标题，核对记录版本，沿用该库的写入保护。 |

管理模式搜索返回临时的一次性 `handle`。使用后或记录发生变化时需要重新搜索。若写入超时，先在原库核对结果。KeePass 受保护标题和引用标题、回收站项目、Bitwarden 要求再次输入密码的记录不在查询范围内。目前只支持登录项，不提供批量导出、删除或终端密码显示。

随包 CLI 1.0.102 继续兼容已有桌面协议 v1。旧服务端没有能力清单时，`capabilitiesAdvertised` 为 `false`。提示协议不兼容时，请改用设置中显示的随包程序；提示授权不可读时，请检查系统凭据服务并在桌面重新授权。这两种错误都不需要重建密码库。[协议说明](https://github.com/Monica-Pass/Monica-cli/blob/341c4c008807885a86e0a1b7bcce232b9c439026/docs/desktop-protocol.md)。

要让 AI 搜索，单独点「允许 AI 搜索标题」，将生成的 MCP 配置复制到客户端。唯一工具是 `monica_search_login_titles`，只返回授权来源和匹配标题；标题本身对客户端可见。AI 不能打开或修改记录。每份授权上限 10 分钟、128 次认证请求；可在同处撤销。锁定桌面、切换来源或重新授权后，旧连接失效。参数使用会话文件的**路径**，不要复制文件内容。新授权需更新客户端的路径。

## 让 AI 处理指定仓库的 Issue

1. 在终端创建或打开网关的 MDBX。如果以前使用标准安装的 Monica CLI，原来的默认配置仍然适用。便携模式或自定义配置使用原 CLI 的 `--config`。不要把网关指向本地 MKV、KDBX 或 Bitwarden 缓存。
2. 创建具名授权。例如，运行 `monica-pass add work-reader --repo my-org/my-repo`；按终端提示输入凭据。这个授权默认只读。需要创建 Issue 时，在管理界面另建包含创建操作、指定仓库、有效期和人工写入确认的授权。
3. 在桌面设置输入授权名称，点「预览 MCP 配置」。检查后点击复制，粘贴到 AI 客户端的 MCP 设置中。预览不安装配置、不启动服务、不复制授权文件内容，也不修改密码库。使用自定义配置时，在自己的终端运行 `monica-pass --config <配置文件> mcp-config work-reader --preview-repository`。
4. 用随包终端界面或 `monica-pass serve` 解锁代理，再让 AI 客户端连接。代理与桌面密码库分别解锁、分别锁定；关闭桌面窗口并不结束独立终端的授权。使用完毕运行 `monica-pass lock`。授权过期需由本人续期；撤销后，已经连接的 AI 也不能继续访问。

AI 会看到已授权连接的公开说明，以及对应 GitHub/GitLab Issue 的列表、读取和获准的创建操作。该入口拒绝全服务通配授权、通用 API、模型代理以及没有人工写入确认的创建权限；不会返回密码、SSH/GPG 私钥或服务令牌。

## 命令行能做什么

随包提供实际的 Monica CLI：`commands --json` 可查看机器可读的命令及参数。人可以使用原有的库与分类管理、Android 兼容密码和 SSH/GPG 条目、连接和授权、加锁与审计、WebDAV、模型代理配置等功能。人工管理与受限 MCP 是不同入口。详见[上游 CLI 使用说明](https://github.com/Monica-Pass/Monica-cli)。

桌面 MDBX 工作区和 CLI 使用同一套 KMP 随附的 MDBX 核心、存储与同步源码。要在桌面查看 CLI 创建的本地库，请先锁定网关，再从桌面库连接页选择该 MDBX、重新解锁。反向编辑前也请先锁定另一端，避免并发写同一文件。没有后台复制、自动格式迁移或主密码共享。CLI 仍保留自己的类型编辑与 Tiga 限制；例如它不能打开 Glitter 库。这不是让模型通读桌面密码库的接口。

## 从源码打包

桌面打包任务会从固定 Git 提交读取 CLI 源码，用 Cargo 的锁文件和项目内的 MDBX crate 构建当前主机的命令行程序。可用 `-PmonicaGatewaySource=<已有的 CLI Git 仓库>` 离线复用该提交；否则首次构建从官方仓库获取。安装 Rust 1.97.0（可通过 `-PmonicaGatewayToolchain` 指定同版本的具体工具链）。`-PmonicaGatewayTarget` 或 `CARGO_TARGET_DIR` 可指定 Cargo 缓存目录，`-PmonicaGatewayWork` 可指定解出的固定源码目录。直接运行开发用 JVM 时没有打包资源，设置会说明需要使用桌面发行包。

[桌面三种密码库与只读 MCP 的验收记录](verification/kmp-desktop-provider-cli-20261130.md) · [独立 MDBX 与仓库 Issue MCP 的验收记录](verification/kmp-desktop-cli-mcp-20261130.md)
