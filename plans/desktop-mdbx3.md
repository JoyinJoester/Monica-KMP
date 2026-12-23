# Monica KMP 桌面主线与 MDBX-3

从 2026-12-23 起，KMP 优先交付 Windows 桌面工作流，Linux 和 macOS 按宿主分别验收。移动产品由原生工程推进。现有 KMP Android 继续作为共享代码的兼容目标。桌面端首先解决用户怎样找到条目、判断当前库、控制同步和恢复数据。

## 已有能力与边界

基线为 [022e42b](https://github.com/JoyinJoester/Monica-KMP/commit/022e42bcf8640fd48df67b785a45bb6d5a233eee)。托盘、窗口恢复、页面搜索、跨库搜索、浏览器桥接和 Windows 全局填充均已有入口。全局填充会涉及向外部程序输入，独立快速搜索只负责定位并打开条目。社区版的 [桌面集成和 MDBX 健康页](https://github.com/Monica-Pass/Monica-by-Avalonia) 可作工作流参考。

[原生模块](../mdbxNative/README.md)固定 MDBX-3、schema 17。文件代际、对象 schema、API 能力和同步协议分别判断。同步代码中的 Mdbx2 名称沿用既有协议，切勿据此切换文件格式或改写远端目录。[12 月 17 日实测](../docs/verification/kmp-mdbx3-acceptance-20261217.md)覆盖双 Windows 原生会话、模拟 WebDAV、Sky/Multi 收敛、历史与附件和指定迁移夹具。真实云、Power 授权设备正向写入、旧客户端互操作和其他宿主需要各自的证据。[11 月 29 日的设计](../docs/verification/kmp-mdbx-future-sync-boundary-20261129.md)讨论未来 v4。

## 执行与验收

以下各步均从仓库根目录运行，Windows 使用 JDK 25 和 `.\gradlew.bat`，Unix 使用 `./gradlew`。按仓库约定在 main 单独提交通过验证的改动，核对远端提交。共用代码另跑 `.\gradlew.bat :composeApp:compileAndroidMain`。界面改动补齐 composeResources 的全部语言，运行 `python scripts/check-desktop-modal-boundary.py`，并检查浅色宽窗、深色窄窗 150% 字号及锁定。仅用隔离的合成数据，测试日志与截图留在本地。每步回退时保留其他步骤的代码，保留用户库、同步检查点、原始备份和操作回执。涉及持久格式时须先验证旧版本能否读取，无法读取则停写并从独立副本恢复。

### 1. 管理 WebDAV 绑定与限流（已完成 Windows 本地验收）

- 入口为 MdbxRemoteSyncPanel.kt、MdbxWorkspaceState.kt 和 JvmWebDavClient.kt。已绑定库允许在账号丢失后解绑。展示实际生效目标并请求确认，保存和解绑时核对打开弹窗时的连接、会话和持久化配置，成功后取消排队请求。原账号丢失时须手动选择替代账号。识别数字和 HTTP 日期两种 Retry-After，限流期间避免重复写入。
- 运行 `.\gradlew.bat :composeApp:desktopTest --tests '*MdbxWorkspaceStateTest' --tests '*MdbxDesktopLayoutInteractionTest' --tests '*WebDavClientTest' --tests '*MdbxWebDavTransportTest' --tests '*NativeMdbxRemoteSyncTest'`。取消、锁定、过期确认、失去账号、解绑重开及重新绑定均须有断言，服务端收到的请求数符合预期。回退后空绑定仍按本地库打开。

#### Windows 验收记录（2026-12-23）

在 Windows x64 上使用隔离的合成库。桌面 36 个测试类共 166 项、原生 JVM 15 个测试类共 51 项全部通过，零跳过。复跑沿用同一轮原生结果，重复测试只计一次。桌面 JAR、KMP Android 共享代码编译、桌面弹窗边界和 20 套语言资源检查通过。

复跑命令为 `.\gradlew.bat :composeApp:desktopJar :composeApp:compileAndroidMain :mdbxNative:test :composeApp:desktopTest --tests '*Mdbx*Test' --tests '*WebDavClientTest' --tests '*ProviderConnectionPersistenceTest' --tests '*WorkspaceStatusInteractionTest'`。

浅色宽窗中，原账号缺失且仅剩另一个账号时，保存按钮保持禁用，手动选择账号并改写草稿后，解绑确认仍显示原路径。深色窄窗使用 150% 字号，账号列表为空时仍能取消和确认解绑。确认后同步操作消失，本地库可继续编辑。锁定再重开同一库后，旧弹窗的保存和解绑请求均被拒绝。

本机 HTTP 服务分别返回未来、超过一小时、过期和无效的日期。客户端按服务端时间计算等待间隔，最长一小时。四次操作对应三次 GET、一次 PUT。双 Windows 原生会话使用内存 WebDAV，真实服务待验收。

### 2. 快速搜索与窗口唤回（已完成 Windows 本地验收）

- 在 Main.kt 和 DesktopGlobalFillController.kt 中沿用 WindowsGlobalHotkey.kt 的注册机制，在 Windows 的 DesktopFillTray.kt 原生菜单及 Unix 的 DesktopTrayMenu.kt Compose 菜单中增加快速搜索动作，复用 ProviderWorkspaceState.searchConnectedVaults 和 openSearchResult。托盘和可配置快捷键共用唤回逻辑，保留现有填充快捷键。锁定只进入解锁页，解锁后重新发起查询。模态编辑与未保存内容优先，失焦和锁定撤销结果。
- 运行 `.\gradlew.bat :composeApp:desktopTest --tests '*DesktopFillTrayTest' --tests '*DesktopTrayMenuInteractionTest' --tests '*DesktopMainWindowRestorerTest' --tests '*WindowsGlobalHotkeyTest' --tests '*ProviderSearchStateTest' --tests '*DesktopShortcutInteractionTest'`。补测同名跨库条目、陈旧结果、快捷键冲突、键盘返回。Windows 隔离实例实测最小化和托盘唤回，选中后定位原库且无自动输入。回退时注销新增热键，沿用原托盘和页面搜索。

#### Windows 验收记录（2026-12-23）

运行上面的测试，并加入 `DesktopQuickSearchTest`、`DesktopGlobalFill*Test` 和 `ProviderWorkspaceStateTest`。10 个测试类共 60 项通过，零跳过。真实 Windows SystemTray 中触发隔离实例的搜索菜单监听器，从隐藏且最小化的窗口恢复。浅色宽窗中，解锁前无搜索框，解锁后重新查询，Enter 定位合成条目，未保存草稿阻止再次打开。深色窄窗 150% 字号验证快捷键编辑、返回搜索框、同名来源选择及 Esc 关闭。状态测试覆盖同值旧结果、失焦撤销与同 ID 跨账号选择。

Windows 原生注册探针用 Ctrl+Alt+Shift+F23/F24 验证并存、冲突保留原键、替换、禁用及释放，共 9 项通过。未注入输入，未实按默认快捷键。Unix 菜单在 Windows Compose 测试中验证，宿主实测留到第 6 阶段。

### 3. 文件识别、升级与只读检查（已完成 Windows 本地验收）

- 先在 mdbxNative 的 NativeMdbxSession、MdbxNativeRuntime 与 DesktopMdbxWorkspaceGateway.kt 核对可披露的格式和能力。补齐工作区打开前后的升级提示、恢复副本位置和只读原因。区分已密封的 MDBX-2 schema 16/17、旧版未密封、MDBX-1、下载副本和未知高版本。沿用已认证升级路径，旧版迁移先在独立副本完成。未知关键扩展沿用拒绝打开策略。已打开的受支持库内，未知对象仅显示安全摘要，原生权限不足时禁用写入。
- 运行 `.\gradlew.bat :mdbxNative:test :composeApp:desktopTest --tests '*MdbxWorkspaceInteractionTest' --tests '*MdbxDurableWorkspaceStateTest' --tests '*MdbxCompletePackageTest'`。逐夹具核对错误口令、源文件、备份独立重开、快照附件、未知字段与撤销。回退保留升级前原件，禁止对已升级库执行原地降级。

#### Windows 验收记录（2026-12-23）

桌面端只在用户确认后升级本地独立副本。复制时核对文件身份、大小、修改时间和 WAL，使用 SQLite 在线备份并校验外置密文块。原生引擎认证工作副本、生成完整备份，工作区重开成功后才登记新路径。原件与原同步绑定保留，新副本需另行设置同步。

在 Windows x64 上运行 `.\gradlew.bat :composeApp:desktopJar :mdbxNative:test :composeApp:desktopTest --tests '*Mdbx*Test'`，并包含第 2 阶段的搜索和托盘测试。桌面 44 个测试类共 175 项、原生 JVM 15 个测试类共 51 项通过，零跳过。原生结果沿用本轮增量构建。补充混合权限文件夹分页断言后，单独复跑 `MdbxWorkspaceStateTest` 的 10 项全部通过，重复项只计一次。单独运行 `.\gradlew.bat :composeApp:compileAndroidMain` 编译通过。桌面弹窗边界和 20 套语言资源的键及占位符检查通过。

- 合成文件探针识别 MDBX-1、未密封 MDBX-2、密封 MDBX-2 schema 16 和 17、MDBX-3，拒绝未来格式、过高 schema 和未知关键扩展。8 个文件检查前后字节一致。未密封库和 schema 16 使用格式识别夹具，完整认证升级验证覆盖 MDBX-1 和密封 MDBX-2 schema 17。
- 浅色宽窗中，下载旧库提示获取 MDBX-3 副本并禁用打开。深色窄窗 150% 字号下，MDBX-1 勾选后才允许升级，锁定清除路径提示，重开新库后附件内容与夹具一致。密封 MDBX-2 拒绝原地打开、错误口令和换源确认，成功升级后独立重开，原件字节一致。
- 原生只读查询为界面提供库、文件夹和条目权限，写入时仍执行原生授权。测试覆盖受限设备拒写、未知对象摘要、刷新后权限收紧及跨文件夹全选过滤。Power 硬件正向授权、真实远端和其他宿主仍按后续阶段验收。

### 4. 同步冲突与恢复（已完成 Windows 本地验收）

- 从 NativeMdbxRemoteSync.kt、Mdbx2RemoteSyncCoordinator.kt 和 MdbxSyncState.kt 的计数与检查点追溯受阻原因。工作区区分本地已保存、远端待确认、冲突和缺块，允许核对来源后重试读取。先确认远端版本与本地回执，再决定能否继续。独立测试命名空间验证受支持 WebDAV 服务，记录服务版本和条件创建语义。
- 运行 `.\gradlew.bat :composeApp:desktopTest --tests '*Mdbx2RemoteSyncCoordinatorTest' --tests '*NativeMdbxRemoteSyncTest' --tests '*MdbxWebDavTransportTest' --tests '*MdbxSnapshotInteractionTest'`。两端离线分叉、同名目标、丢失上传响应、缺块、服务重启与重新授权后均能复核；未知结果不得重放业务写入。回退暂停自动同步，保留检查点与原始密文。

#### Windows 验收记录（2026-12-24）

解锁后从“更多 → WebDAV · 同步”查看当前库、已绑定账号、路径和同步状态。只读核对使用生效配置，检查本地回执、基础副本摘要、待传密文、已应用流的最后一段、序号连续性和附件块。复核时只发送 GET 和 PROPFIND，保留同步检查点，不应用增量。正式同步继续使用条件创建，遇到未确认上传、冲突、缺块或授权失败时暂停当前会话的自动重试。未知本地回执仍需按恢复流程处理。

Windows x64、JDK 25 上运行 `.\gradlew.bat :composeApp:desktopJar :mdbxNative:test :composeApp:desktopTest --tests '*Mdbx*Test' --tests '*WebDavClientTest' --tests '*ProviderConnectionPersistenceTest' --tests '*WorkspaceStatusInteractionTest'`，桌面 37 个测试类共 179 项、原生 JVM 15 个测试类共 51 项通过，零失败、零跳过。单独运行 `.\gradlew.bat :composeApp:compileAndroidMain` 编译通过。桌面弹窗边界及 20 套语言资源的键和占位符检查通过。下列本地探针单独验收，未计入测试数量。

- 两个原生会话离线修改同一条目，冲突在重开后仍可见。替换同名基础副本或篡改已应用片段时，复核和同步均识别冲突。同一流的同一序号出现两份候选时，保留两份并阻止该流应用，其他可用流继续接收。
- 浅色宽窗中，修改弹窗内的账号和路径草稿后，复核只读取原绑定目录。授权失败后再次复核可以恢复。深色窄窗 150% 字号下，账号缺失会禁用复核，解绑仍可使用。锁定后隐藏弹窗和路径，迟到结果无法恢复状态。
- 使用本机回环地址上的 WsgiDAV 4.3.3、独立文件目录和合成账号验证 KMP 客户端。PUT 携带 `If-None-Match: *`，首次创建返回 201，同名再写返回 412，原件字节一致。服务在保存增量片段后、发送响应前退出。重开库并在原端口重启服务、更改测试口令后，旧授权返回 401。更新授权后，复核只发出 2 次 GET 和 4 次 PROPFIND，加密检查点字节一致。继续同步时没有额外 PUT，第二个原生客户端只收到一个对应文件夹。
- 首次发布含 1,600,000 字节附件的合成库，无新增片段也能上传外置块。测试夹具移走一个块后，复核提示缺块，正式同步补传一个块。另一个客户端独立下载、解锁并核对附件，字节一致。
- 使用 [3ca700e](https://github.com/JoyinJoester/Monica-KMP/commit/3ca700ed7b9037a7a9254411bcb1bd2bbd5e77f3) 的同步模块验证检查点与附件缓存双向读取。旧检查点缺少基础副本摘要，首次通过原生备份检查核对库 ID、格式和 schema，正式同步时记录摘要。旧版未记录的历史字节无法追溯。另一份有效库被拒绝。新版只读复核前后检查点和缓存字节一致。Windows 待传片段路径长 286 个字符时复现导出失败，复用扩展路径后，287 个字符的路径完成导出和复核。

本次覆盖本机 WsgiDAV 和合成数据。第三方托管服务、硬件授权 Power 正向写入及 Linux、macOS 互操作仍待单独验收。冲突保留供后续处理。

### 5. 桌面跨入口一致性（已完成 Windows 本地验收）

- 从 Main.kt 的 DesktopBrowserCredentials 追踪 BrowserNativeChannel 和 BrowserPasswordConfirmation，核对 ProviderWorkspaceState.loginSources 与 Bitwarden 独立缓存审核路径。统一快速搜索、主窗口和浏览器对可见来源、只读状态与旧会话撤销的判断。使用合成站点和隔离浏览器配置验证逐次确认、切库和取消。浏览器仅验收获授权的受支持类型。在工作区逐类检查登录、令牌、笔记、钱包、Steam、Passkey 的读取、编辑或明确只读原因，记录未支持项。
- 运行 `.\gradlew.bat :composeApp:desktopTest --tests '*Browser*Test' --tests '*ProviderSearchStateTest' --tests '*Mdbx*Test'`。验收以错误来源零打开、锁定后无迟到结果、未知字段往返一致为准。回退撤下新增入口，保留原有确认与权限检查。

#### Windows 验收记录（2026-12-24）

主窗口跨库搜索与快速搜索共用 MDBX 目录摘要。重名库以位置区分，结果显示类型和已知只读状态。选中后重新核对库会话、修订、条目 ID、类型和所在文件夹，按目标文件夹与条目权限打开。未知类型与高版本对象保留原库摘要，跨库搜索排除这些对象。载荷在打开后才解析，格式不支持时详情只读。

浏览器密码请求绑定发起时的工作区，切库、同一路径重开、后台或锁定会撤销旧选择。屏幕上保留的其他库索引仅用于导航。Bitwarden 独立检查已保存缓存，搜索、列表和浏览器共用账号身份、密钥、快照及待确认写入检查。需要再次验证的受保护条目不进入搜索与填充。浏览器仅向当前匹配站点提供经选择和确认的单个登录账号。

- 在 Windows x64 上执行本节测试，加入桌面 JAR、原生 JVM 测试及 ProviderWorkspaceState、DesktopQuickSearch、NativeItemCatalog、PasswordFilterNativeInteraction、PasswordFilterProvider、DesktopGlobalFill 相关类。首轮把只读断言误用于可写的本地条目，修正后扩展回归 47 类 194 项通过，零跳过。原生 JVM 15 类 51 项复用 Gradle 已通过的增量结果。Android 共享编译、桌面弹窗边界检查、20 套资源的 14 个复用标签及占位符检查通过，区域资源按语言回退。
- [工作区回归](../composeApp/src/desktopTest/kotlin/com/monicapass/kmp/presentation/MdbxWorkspaceStateTest.kt)覆盖两个同名库中相同 ID、重新打开、混合只读权限、分页和锁定后迟到的详情。合成夹具中错误来源打开 0 次。浅色宽窗和深色窄窗 150% 字号检查了快捷搜索、详情和失焦撤销。
- 真实合成 MDBX-3 文件中，交替从两种搜索打开 10 条同名记录。登录、API 令牌、笔记、TOTP、银行卡、证件、账单地址、支付账户及 Passkey 显示字段共 9 类编辑后冷重开通过。Steam maFile 使用专用读取和会话更新流程，通用编辑器只读。10 个外层及 6 个嵌套扩展均保持一致，含超过 JavaScript 安全整数范围的值。Passkey 的 RP ID、凭证 ID 与密钥材料不作为通用编辑字段。
- 隔离 Chromium 153.0.8010.12 访问合成 localhost 表单，使用仓库扩展脚本、独立临时主机名和指向测试运行时的启动器。4 次请求中逐次选择并确认 2 次，切换 MDBX 库和页面导航各撤销 1 次，表单提交 0 次。夹具驱动[确认控制器](../composeApp/src/desktopMain/kotlin/com/monicapass/kmp/browser/BrowserPasswordConfirmation.kt)，填充对象为合成本地登录。桌面确认界面单独通过 Compose 交互测试。真实账号、完整分发包前台联动、硬件认证及其他宿主未实测。

### 6. 宿主和互操作验收（依赖 4、5）

- Windows x64、Linux 与 macOS 分别记录宿主、架构、原生库来源、测试数和已知限制。运行 `.\gradlew.bat :mdbxNative:test :composeApp:desktopTest :composeApp:createDistributable`，按宿主替换启动脚本。使用隔离数据目录实测分发包冷启动、托盘、退出、丢失系统密钥存储、完整导出与独立恢复。
- 用受支持原生客户端交换合成库，分别记录 Sky、Multi、Power 正向授权与拒绝结果、旧端拒读、附件字节和未知字段。缺少设备、服务或宿主时保留待验收项。回退只取用经过相同格式兼容验证的构建，保留新旧库副本。

并行时按文件归属串行合并共用入口及翻译。阶段拆分或跳过时，在本页记录依据、替代验证和依赖变化，完成后链接对应测试记录。
