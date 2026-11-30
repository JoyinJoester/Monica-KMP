# 日常使用对照：从第一次解锁到填充

对照对象是个人密码库用户。开源产品按实现或官方指南核对；1Password 按公开支持文档核对，没有用商业账号实测。借鉴的是操作顺序，没有引入其他客户端、复制其代码或改变 Monica 的存储格式。

| 参考 | 具体可借鉴的做法 | Monica 的取舍 |
| --- | --- | --- |
| [KeePassDX 选库页](https://github.com/Kunzisoft/KeePassDX/blob/master/app/src/main/java/com/kunzisoft/keepass/activities/FileDatabaseSelectActivity.kt) | “创建”与“打开”有独立按钮；普通打开进入系统文档选择，自动填充选择模式下隐藏创建。 | 首次解锁可直接打开原生 KDBX 的凭据表单；创建仍在库管理页。始终复用原有文件、密钥文件和只读检查。 |
| [Keepass2Android 文件选择](https://github.com/PhilippC/keepass2android/blob/master/src/keepass2android-app/fileselect/FileSelectActivity.cs) | 打开文件先选择存储位置；是否列出最近文件取决于用户偏好和实际历史。 | 首次添加与以后重开分开。已连接的库留在加密的库管理页，锁屏不列库名，也不因点欢迎页而自动重开原文件。 |
| [KeePassXC 入门指南](https://keepassxc.org/docs/KeePassXC_GettingStarted) | 将建库、打开已有库、新增记录、搜索、生成密码、浏览器配置拆成独立任务。 | [入门页](../first-steps.md)从保存第一条、锁定找回写到填充；独立备份、比较合并等进阶操作另列，首次使用不必先配完。 |
| [Keyguard 添加账号](https://github.com/AChep/keyguard-app/blob/master/common/src/commonMain/kotlin/com/artemchep/keyguard/feature/home/vault/component/AddAccount.kt)和[自动填充设置](https://github.com/AChep/keyguard-app/blob/master/common/src/commonMain/kotlin/com/artemchep/keyguard/feature/home/settings/autofill/AutofillSettingsScreen.kt) | 按账号类型呈现对应说明与入口；自动填充按启用、匹配、保存等任务分组。 | 首页按本地、KeePass、Bitwarden、MDBX 分流，填充可直达平台设置。不会把没有平台实现的来源显示为可用。 |
| [1Password for Windows](https://support.1password.com/getting-started-windows/)、[Quick Access](https://support.1password.com/quick-access/)与[浏览器指南](https://support.1password.com/getting-started-browser/) | 在目标应用中唤起搜索/填充；浏览器的保存、站点填充、一次性密码与桌面管理是不同流程。 | Windows 展示已注册的快捷键，分开说明全局填充和浏览器桥接。Android 则展示系统服务状态、提供系统授权入口。两端均保留来源与匹配确认，不给 AI 增加读取密码的权限。 |

| 用户关心的问题 | 已有能力和证据 | 边界 |
| --- | --- | --- |
| 保存、找回、复用登录 | 本地密码、笔记、卡包、OTP 和生成器历史；跨来源搜索后回到所属库。[日常与设备验收](kmp-native-vault-acceptance-20261130.md) | 不从无法判定类型的原生项目猜测登录数据。 |
| 搬库、离线和恢复 | 原生 KDBX 比较合并、MDBX 迁移及 WebDAV 增量同步、Bitwarden 离线更改、加密文件夹备份。[工作流程](kmp-native-vault-workflows-20261130.md) | 独立数据库之间没有原子事务。文件夹自动备份需要前台、已解锁；不能代替保存独立备份密码。 |
| 发现有问题的密码 | 本地安全分析能列出弱、复用、过旧密码及 HTTP 网址（设置页按报告分类）。 | 这些规则不等于 1Password Watchtower 的在线泄露情报；也不能据此认定所有外部库已扫描。 |
| 平台密钥故障 | [恢复验证](kmp-store-recovery-20261130.md)覆盖主密码路径、Android 备份错误及 MDBX 只读恢复。 | 合成密钥故障不等于已在真实 OMK 和全部硬件验证。 |
| 命令行与 AI | 人用 CLI 可在授权来源中搜索、打开、改标题；密码库 MCP 只搜索获准来源的标题。[分来源验收](kmp-desktop-provider-cli-20261130.md) | 不把主密码交给 AI，不在 MCP 暴露条目密码或任意写入。 |

这份对照不表示 Monica 具备商业产品的家庭或企业管理、托管恢复、商业服务保障或全平台等价体验。真实新手能否独立走完全程，仍需独立用户观察。

## 本次验证

| 环境 | 结果 |
| --- | --- |
| Windows / Compose Desktop | 最终 26/26 通过，无跳过：首次使用 5、完整本地操作 1、多语言 7、快捷键 12、本地密码安全分析 1。新用户从设置主密码开始，直接保存第一条登录；取消修改、从磁盘重读、锁定、错误密码不改变密文、正确密码找回都已验证。KeePass 用真实加密文件，模拟文件选择器先取消、再返回文件，检查既有条目与原文件字节。Bitwarden 检查进入正确表单、取消不建立连接，以及锁定清除表单。 |
| Windows 打包成品 | 用分发目录**自带的 Java 和应用 JAR** 再跑首次使用 5/5；这 5 项包含在上面的 26 项内。应用 JAR 与编译输出 SHA-256 一致。用包内 CLI 再验本地、KDBX、本机合成 Bitwarden 服务的搜索和改名，及 MCP 只能搜索标题、写请求被拒。填充设置用指定的已注册快捷键验证显示；本轮没有向真实第三方 Windows 应用输入密码。 |
| MuMu Android 15 / API 35，x86_64，Debug | 初次解锁后用真实界面进入系统服务选择器，取消后仍未启用；再次选择 Monica、确认、从系统返回后，页面显示已启用，Android 的实际组件名也一致。另两项系统填充和保存到指定 KDBX 的回归通过。三项使用相同主 APK；两项回归使用较早的测试 APK，新入口在最终测试 APK 上通过。只使用合成资料和临时次用户，事后恢复原用户并保留模拟器。 |
| 语言与渲染 | 20 个资源配置、每个 6 个新增值，含快捷键占位符。实际检查了全部来源可用时的 Compose 欢迎页及 Android 系统选择器。截图和可编辑设计草图只在本地保留。 |

首次联合构建的桌面测试代码误用了等待 API 的位置参数，产品分发仍生成；修正后首轮桌面测试为 24/25。旧综合用例依次遇到已更换的设置导航节点、多根截图和笔记编辑器入口，更新为当前实际控件后完整通过。Android 新用例前三次分别停在无障碍点击、次用户服务名带前缀、系统确认后仍停留在选择器；最终通过真实触摸、核对服务标签和系统组件、返回应用重读来验证，未用直接修改系统设置代替用户的启用动作。本轮没有使用真实云账号、ARM64 真机，或对 macOS、OMK 做新的实测。
