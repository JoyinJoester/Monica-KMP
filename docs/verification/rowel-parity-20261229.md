# Monica KMP 与 Rowel 个人版功能对照 · 2026-12-29

AI 协作参考 Rowel 的[客户端授权](https://github.com/fwdai/rowel/blob/6ba7a5c7c159bea90bb27dab371b62290d6877e7/docs/agents.md)。其余产品功能和交互以 Monica Android 为准。下表保留此前按 [Rowel 功能说明](https://github.com/fwdai/rowel/blob/6ba7a5c7c159bea90bb27dab371b62290d6877e7/README.md#why-rowel)、[SSH 签名](https://github.com/fwdai/rowel/blob/6ba7a5c7c159bea90bb27dab371b62290d6877e7/docs/ssh-agent.md) 和 Monica 源码核对的历史差异，实际运行的范围另列。

| 用户操作 | Monica 已有入口或实现 | 仍需完成或验证 |
| --- | --- | --- |
| 离线管理登录、卡片、证件、笔记和附件 | 本地加密库、卡包、账号组、内容块、密码历史与时间线 | 补齐银行账户、许可证、服务器等模板和通用类型字段，逐类验证复制为新项目 |
| 保存开发凭据 | API Key 模板、SSH 密钥生成与指纹图、API Token 内容块、项目内的 .env 文件 | .env 独立项目和按环境筛选，原生 Token 编辑器的字段覆盖 |
| 从密码管理器迁入 | 设置的文件导入支持通用登录 CSV、Bitwarden JSON 和 Monica 格式，另有 KDBX 接入 | Enpass、FIDO CXF、Apple 和各浏览器版本的真实导出样本，逐项报告不支持的内容 |
| 从验证器迁入 | 验证器更多菜单支持 Google 迁移码、OTP URI、明文 Aegis 与 2FAS 备份 | 多张连续迁移码、加密备份、登录匹配与歧义确认 |
| 生成密码、口令与动态码 | PasswordGenerator、SecureTokenGenerator、VaultOtpGenerator | 覆盖导入后的跨设备互操作 |
| 多库搜索、移动、复制与填充 | Monica、KeePass、MDBX、Bitwarden 有各自工作区和多来源入口 | 同主密码下独立文件与同步账号、按库开关、整项跨库复制及移动，核对附件、历史和 Passkey 归属 |
| 多端同步与恢复 | SyncContracts、WebDAV、Google Drive 与 OneDrive 云库代码、本地目录和 WebDAV 自动加密备份 | Dropbox、iCloud、目录双向同步、首次云恢复、并发编辑与删除冲突测试。目录备份只能作为恢复点 |
| 解锁后控制明文范围 | SecureVaultService 在解锁时解密本地快照，锁定时撤销会话 | 按条目解密与可检索摘要，覆盖旧库迁移、锁定和大型库内存基线 |
| 忘记主密码或中断改密 | 密保问题、主密码变更和备份恢复 | 可更换、可撤销的纸质恢复码，以及改密中断后的冷启动恢复验证 |
| 生物识别与自动保护 | Windows Hello、Android 生物识别、空闲锁定、敏感剪贴板清理 | 实体设备认证及 Apple 平台验证 |
| 浏览器和系统填充 | 多网址规则、浏览器原生消息、Passkey、Android 填充和桌面快捷操作。Windows 注册脚本覆盖 Chrome 和 Edge，Unix 另有 Chromium 和 Brave | Firefox、Safari、Vivaldi、跨库填充策略、iOS AutoFill 与系统 Passkey 真机验收 |
| 查看密码健康 | PasswordSecurityAnalyzer 检查弱密码、复用组、过期和 HTTP 网站 | 隐私保护的泄漏查询、用户指定文件的本机风险检查及可恢复迁移 |
| 限时分享单条记录 | Bitwarden Send 提供过期、停用和删除等操作 | 本地单项加密链接、24 小时到期、撤销和收件端验证 |
| 从卡片或护照照片填写字段 | 卡包、图片附件和二维码识别 | 设备端 OCR、字段校对和确认写入 |
| 客户端授权与审计 | [CLI 和 MCP](../desktop-cli-mcp.md) 支持范围、时限、次数、撤销和最近操作。MCP 可按次请求用户在本机选取并打开登录项、分享单页标题或环境变量名，审批时可核对客户端用途 | 面向具体站点的登录授权、按 API 操作授权、长期审计和撤销后的并发验收 |
| SSH 与 Git 签名 | SSH 密钥管理和本地指纹图 | 默认关闭的系统 SSH agent、逐次授权或规则审批、Git 签名与撤销 |
| 导出与换机 | 设置中的登录 CSV、Bitwarden JSON 登录项导出、加密备份与恢复 | Bitwarden 官方客户端导入验证、其他项目类型的迁移、CXF 导出及跨应用验证 |
| 桌面发布与快捷操作 | 更新检查、全局快捷键、指针轮盘、设置搜索、多语言 | 签名验证后安装更新、构建来源证明及全局命令面板覆盖 |

## 本轮交互与数据验证

- 通过桌面网关进程发送 MCP 请求，使用合成库检查用途展示、无效参数拒绝、单页标题授权和本机选择。单次标题结果只含标题，私下选取成功只返回打开状态。核对拒绝、审批期间修改记录、黑名单过滤、已有授权时再次确认和锁定中断。尚未在外部 AI 客户端实测。
- 在密码编辑器中添加 .env 内容块，导入合成 UTF-8 文件，保存父条目后重新打开。核对换行、非 ASCII 文本、跨分块存取、默认掩码、主动明文导出和失败后保留草稿。256 KiB 上限包含序列化后的块元数据和转义开销。
- 在 API Key 模板中保存环境和权限范围，再次解锁检查原有字段。用公开 Ed25519 测试向量对照 OpenSSH 指纹图，指纹不匹配时隐藏图形。
- 验证器导入只接受受支持的明文备份，最多 4 MiB、256 项，支持 TOTP 和 HOTP。用合成数据核对选中项、重复项、周期、计数器、备注、异常整批拒绝，以及取消或锁定后迟到的读取结果。
- CSV 登录导入识别 LastPass 的 grouping、fav、totp 和 Bitwarden 的 login_totp。核对 OTP 参数、冲突列、未映射列计数与导出范围。常规 CSV 导出省略 OTP 和自定义字段。
- 在设置中预览 Bitwarden JSON 的登录项和跳过项数量。明文文件包含当前密码、网址匹配规则、分类、收藏和常规自定义字段，省略归档、回收站、特殊模板、附件、内部内容块与通行密钥。验证码密钥和历史密码分别勾选，每次预览默认关闭。核对四种组合、取消、空库、预览后修改记录、模拟保存等待期间锁库和缓冲区清零。用 Monica 导入器回读合成数据，尚未在 Bitwarden 官方客户端实测。
- 从时间线的创建事件选择同名副账号，核对主账号附件、编辑取消和锁定后的访问边界。密码历史事件用于版本对比。

测试使用临时合成库和 Compose 桌面控件。Android 仅编译共享实现。真实云账号、外部浏览器、系统认证、安装和其他操作系统尚待专项验证。
