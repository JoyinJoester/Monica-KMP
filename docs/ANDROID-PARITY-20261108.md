# Monica KMP 功能与架构核对（保留早期审计）

2026-11-22 Bitwarden Steam来源补充：Windows可直接读取明确标记的原库加密maFile，提供Guard及已有在线操作；完整来源/修订/会话/导航绑定和缓存保存并发保护完成383项关联回归，五语言1.5倍暗色15图、单次失效提示及Windows包JAR对应已核对。见[Bitwarden原库读取](verification/kmp-pc-steam-bitwarden-source-20261122.md)。受保护来源授权、原附件会话写回和令牌替换继续开放；没有本轮Android构建或Bitwarden MuMu实测。下方各检查点保持历史。

2026-11-22 Steam身份补全补充：Windows KeePass/MDBX原项目缺失Steam ID登录补全、认证身份显式审阅和条件写入完成265项回归与Windows包JAR对应；五语言1.5倍暗色20图、60编译值已核对。缺确认密钥仍仅支持验证码，成功页只保留确定；取消/锁定/切库/冲突拒绝旧审阅。见[原库身份补全](verification/kmp-pc-steam-native-identity-20261122.md)。Bitwarden来源、已有令牌替换和完整PC集成仍开放。后面的Guard/原库检查点按各自日期保留历史。

2026-11-22 Steam Guard补充：复用MuMu实际Android界面，Windows KeePass/MDBX原库Guard列表/只读详情已对齐2＋3当前码、下一组码、共享进度与正常宽屏分栏；五语言1.5倍暗色及正常宽/窄屏共13图已核对，36 Guard编译值、255项回归和Windows包代码对应通过。上轮中断保留且不计成功；详见[Steam Guard验证](verification/kmp-pc-steam-guard-20261122.md)。MuMu自有14已移除，原用户/实例/数据保留。Bitwarden来源、原库缺失Steam ID绑定、已有令牌替换及完整PC集成继续开放。

2026-11-21 Steam原库来源补充：Windows KeePass/MDBX账号直接读取与条件会话回写、原库详情入口及后台/退出释放完成236项关联桌面回归，五语言1.5倍暗色实际页面与36新增编译资源核对；详见[原生Steam来源](verification/kmp-pc-steam-native-source-20261121.md)。账号投影只在进程内，原字段/附件/历史与恢复材料保留。后续Guard验收见上文。本文下方旧“首版范围”保持历史，不代表当前Windows功能边界。

2026-11-19 最新修订：本文下方的11月8日功能表为历史审计。Android 外部工作区、Bitwarden 附件恢复/逐操作认证/个人账号安全已于后续任务补齐限定验收，见 [恢复与工作区](verification/kmp-recovery-android-20261119.md)。Windows v2 原生消息接入已提供选择确认填充及软件 Passkey；旧HTTP桥仍停用。调用者校验/共享凭据引擎后续已接线，但Android系统provider继续禁用，真实DAL/完整系统流程仍待验收。本次独立更新、来源搜索/Bitwarden填充、备份可靠性、WebDAV手动版本同步及独立本地密码项目去重/选择恢复完成1296项桌面回归与Windows分发；复杂关联/跨provider去重和连续自动同步尚未覆盖，见 [当前验收记录](verification/kmp-product-completion-20261119.md)。本次没有Android编译/设备验证。

2026-11-19 Windows 日常使用补充：WebDAV 自动加密备份、原密文持久重试／核验、保留策略及笔记持续输入／失焦草稿检查点已完成1228项桌面回归、Windows分发及共享Android编译；原Android工程只读，当时KMP Android外部provider尚未组装，后续已完成限定验收。详细范围见 [日常使用可靠性](verification/windows-daily-reliability-20261119.md)。

同日完成无需占用用户桌面的真实 Windows 注册／持久快捷键和加密草稿跨 JVM 检查，10项定向测试通过，最终成品哈希未变。原生桌面与Android provider缺口保持开放，详见 [桌面剩余验收](verification/windows-desktop-remainder-20261119.md)。

核对日期：2026-11-08。基准是当前 `../Monica-main/Monica for Android`，KMP 起点为独立仓库提交 `bfe94e1a1e5ca1c498e51ed60a132fe8a5505d0d`。本文件记录源码审计和本轮修订边界；构建、MuMu 截图及 Windows 运行结论应以本轮实际验收记录为准，不能沿用旧任务的测试计数。

最新执行结果见 [本轮验收记录](verification/architecture-migration-20261108.md)：下表保留源码审计时的待验证标记，以该报告的实际执行范围为准。

## 首版范围

2026-11-19 Bitwarden 后续：Windows 原生工作区已补原账号／原密钥重认证、只读受保护详情确认和页面自动刷新；未知写入及已观察的认证撤销不会被普通刷新解除。最新范围、1207 项完整回归及尚未移植的附件恢复／账号管理见 [Bitwarden 可靠性对照](verification/bitwarden-reliability-20261119.md)。该早期阶段Android KMP外部连接入口尚未组装；最新状态见上方修订。

2026-11-17 范围更新：用户明确要求 Windows 支持 KeePass、WebDAV 和 Bitwarden，现已新增独立原生连接工作区。下面的“首版范围”和能力审计保留 11 月 8 日基线；不再用于判断这三个 Windows 连接是否开放。当前实现、Android 差距和测试范围见 [外部连接验证](verification/external-providers-20261117.md)。此处描述11月17日的旧平台范围。

用户明确优先 Android + Windows，仅 Monica 本地及其相关功能。保留本地密码、验证码、卡包、笔记、密码生成、本地 Steam Guard、分类、回收站、安全分析、加密备份和外观设置。Bitwarden、KeePass、MDBX、在线 Steam、远端备份和 Send 不属于首版接入范围。

`domain/ProductCapabilities.kt` 维护显式能力白名单。平台有某个适配器不代表本产品启用它；新增能力枚举不会自动开启。平台能力还需要分别检查，例如 Windows 不能直接复用 Android 生物识别或 Credential Provider。Android 与 Desktop 入口不注入外部服务；旧外部数据模型和编解码代码可作为后续迁移参考，不能通过历史导航偏好重新暴露入口。

## 11月8日功能差距表（历史基线）

“已实现”指有真实数据路径，不等于全页面截图通过；“部分”表示存在具体功能或平台差距；“需设备验证”表示源码已有实现但本审计没有实际运行结论。

| 范围 | 当前状态 | 可核验的实现与剩余工作 |
| --- | --- | --- |
| 主密码创建、解锁、锁定 | 已实现，需设备验证 | `vault/SecureVaultService.kt` 使用真实口令派生、AES-GCM 包裹数据密钥和加密持久快照。Android 使用 `AndroidVaultRuntime`，Windows 使用文件存储。不是任意非空口令的内存演示；旧 README 的对应描述已经过时。需在两平台验证错误口令、重启、锁定及取消。 |
| 本地密码列表与编辑 | 已实现，部分 UI 待验收 | `PasswordListPane`、`PasswordDetailPane`、`PasswordEditorPane` 和 `VaultAppState.saveEntry` 有搜索、收藏、分类、字段、历史、附件、删除和保存路径。需对照原版实际新增/编辑/详情/空态/批量菜单及大字号，不能只比较首页。 |
| 验证码 | 已实现，部分 | `AuthenticatorVaultScreen`、`VaultOtpGenerator.jvm.kt` 支持 OTP 与详情/编辑/二维码。扫码由 Android 平台实现，桌面有平台限制。原版最新的验证码/Passkey 统一入口与卡片密度需截图核对。 |
| Passkey 元数据管理 | 已实现，部分 | 共享模型和管理页面保留。此状态不代表系统注册、签名和网站端到端可用。 |
| Android 系统 Passkey provider | 暂停启用 | 旧 `AndroidPasskeyOrigin.resolve` 允许请求 JSON 的 HTTPS origin 优先于可信调用者身份，尚缺完整调用者/证书/站点关联校验。首版 `PASSKEY_PROVIDER` 不在能力白名单，Manifest 的 `MonicaCredentialProviderService` 禁用。重新启用前需完成可信浏览器 origin、原生应用 DAL/证书、RP/public-suffix、clientDataHash、锁代/取消以及真实 Credential Manager 正负向测试。 |
| 卡包 | 已实现，部分 UI 待验收 | `WalletVaultScreen` 有卡片、证件、地址、支付账户、字段和加密图片路径。必须验证保存重开、掩码/显示、复制、附件和删除确认。 |
| 笔记 | 已实现，部分 UI 待验收 | `NoteVaultScreen`、`NoteContentCodec`、`MarkdownPreview` 有列表/网格、标签、Markdown、交互任务及加密图片。旧 Android 外部图片路径不能等同已经迁入 KMP 的附件字节。 |
| 密码/口令/PIN/SSH 生成 | 已实现，部分 | 安全随机生成与历史持久化有路径。`JvmSshKeyGenerator` 的旧 Ed25519 不可用时回退 RSA 行为仍需产品明确展示和设备验证，不能按选择项宣称已生成 Ed25519。 |
| 本地 Steam Guard | 已实现，需设备验证 | 本轮独立 `LocalSteamGuardScreen` 使用本地 OTP 数据。账号联网、市场、库存和在线确认不在首版范围。 |
| 分类、收藏、回收站、安全分析 | 已实现，需设备验证 | 由 `SecureVaultService` 和共享状态驱动，删除/恢复需核对持久化与锁后访问。安全分析不等于原版 325 的完整项目包含关系去重引擎。 |
| 完整项目去重、恢复点与选择恢复 | 缺失 | 原版 325 的项目包含关系证明、保留条件、恢复点和软删除流程未迁入；旧 KMP `smartDeduplicationEnabled` 仅影响列表展示策略，不能视为安全清理实现。 |
| 本地加密备份与恢复 | 已实现保守附件保护，需设备验证 | `VaultBackupBundle`、`VaultFileCodec`、`SecureVaultService` 有加密备份及校验恢复；Android 文件访问走 SAF。恢复写入前核验所有必需本地附件及认证内容，同 ID 不同密文拒绝、相同密文复用、只写不存在的附件；旧裸库缺少附件也拒绝。失败/取消可留下新孤立密文，旧附件保留；主库提交后取消不逆转已完成提交，不承诺多文件/跨进程原子恢复。原版数据库格式与 KMP `.mkv` 不同，不能直接替换。新增真实文件故障注入测试由主任务统一执行。 |
| CSV/JSON/原版迁移 | 部分 | 共享编解码支持受支持的字段与显式预览。未知属性、附件字节、原版最新内容块/绑定关系要按输入格式验证，不承诺无损全量迁移。 |
| 导入文件读取限额 | 已实现，需设备验证 | Android 分享 URI、SAF 通用选择和 Windows 文件选择统一使用 `ExchangeReadLimits` 与 JVM 有界流读取。CSV 16 MiB、原版迁移 CSV 32 MiB、JSON 64 MiB、maFile 2 MiB、迁移归档 96 MiB、加密备份 256 MiB；显式附件限额取更小值。超限在读取阶段拒绝并显示本地化错误，取消不作为导入成功。 |
| Android 自动填充 | 已实现边界修复，需设备验证 | 本轮加入取消、销毁清理、最终会话代校验和同代保存；原生应用仅精确包绑定，识别的浏览器只允许 HTTPS 完整主机匹配。未观察到可信 scheme、未知浏览器或混合域表单失败关闭；API 26–27 无可用 scheme 时不提供网站自动填充。没有系统认证弹窗/inline/各浏览器全量验收结论。 |
| 生物识别与设备密钥 | 已实现边界修复，需设备验证 | Android 初始化和密钥访问移到 IO；读丢失 alias 不再自动生成密钥，损坏密文保留。需要真实 BiometricPrompt、取消、密钥失效和慢 provider 测试；本轮不宣称等同原版完整 OMK/恢复体系。 |
| 截图保护 | 已实现平台接线，需设备验证 | Android actual 原先返回 false 占位；本轮使用 `Window.FLAG_SECURE` 并接 MainActivity。默认保护，锁屏保护，只有用户主动关闭后的解锁页面才可截图。Windows 使用已有窗口捕获适配，应分别验证实际结果。 |
| 外观、导航、设置 | 部分 | 本轮抽离本地导航策略、路由和设置子页，隐藏首版范围外入口。共享 Material 3 和当前原版 M3 Expressive 版本不同，动态色、圆角、间距、动画、状态栏/键盘 inset 要用实机渲染核验。 |
| 多语言 | 部分 | KMP 原有资源仅 values/zh/ja/ru/vi，且多页仍有中文常量；当前原版还包含繁中、韩语、德语、西语、法语、意大利语、波兰语和葡语等资源。不能称全部语言复刻完成。新增文案应使用资源，并逐步补齐所启用页面。 |
| Windows 本地平台集成 | 已有实现，需本轮验证 | 文件存储、剪贴板、窗口保护及 DPAPI/Hello 适配位于 desktopMain。桌面定时锁投递到 Swing EDT，返回前台、设置改变或关闭后拒绝旧排队回调。历史验收不是本轮验收；新项目/测试应使用独立合成库。 |
| Windows 浏览器桥接 | 首版停用 | 旧 `DesktopBrowserBridge.handleCredentials` 在读取凭据后、HTTP 响应前缺少最终锁代核验，存在锁后返回旧请求结果的风险。本轮 Desktop 入口不创建/启动服务、不发布描述符、不注入可用能力；`--native-messaging` 或已识别浏览器 origin 调用明确报不支持并以非零状态退出。旧适配源码保留，不能当作首版已支持。重新启用前需补齐最终锁代校验、取消与真实浏览器验收。 |
| iOS | 不在范围 | 当前 common + JVM 中间层支持 Android/Desktop。Kotpass、JCA、文件/网络实现依赖 JVM，没有 iOS target，不能凭 KMP 名称宣称 iOS 支持。 |

## 本轮安全边界的可验证实现

- `SecureVaultService.invalidateSessionAccess()` 用原子状态立即撤销访问，不等待 KDF/存储锁。创建、解锁和恢复在提交会话时核对原代并使用 compare-and-set；取消的协程也不能发布会话。
- 生产 Android/Windows 为服务注入单槽 IO dispatcher，通过 `withVaultLock` 在后台完成 KDF、解密、JSON 和存储操作。测试默认保留调用者调度；自动填充最终发布方法保留调用线程。延后清理使用 `clearRevokedSession()`，不会再次撤销刚完成的新解锁。
- 恢复在写任何附件之前完整预检所需 ID、现有密文和附件认证；缺失/冲突/认证失败均拒绝。恢复过程不会主动删除旧附件，新写孤立密文保留，候选解密密钥在失败或取消时清零。`VaultRestoreFileSafetyTest` 使用真实 `JvmFileVaultStorage` / `JvmFileAttachmentBlobStorage`，覆盖同 ID 不同密文、主库提交失败、取消、新目录冷重开、相同密文复用、裸库缺附件和篡改附件；未执行的测试不能计为已通过。
- 自动填充快照携带会话代。主线程最终核代后立即调用系统回调，与 UI/生命周期撤销保持同一调度顺序；保存另外在服务内部核对预期代。锁定后再次解锁不能使旧请求重新获得权限。
- `SecureSecretEnvelope` 沿用原 Android “4 字节大端 IV 长度 + IV + GCM 密文”格式，先校验总长度和固定 IV，再分配数组。失败不会删除旧密文或创建替代密钥。
- `AutofillMatchPolicy` 独立于 Android UI，测试覆盖伪造 webDomain、浏览器包绑定跨站、HTTP、域名后缀、userinfo 混淆、已删除条目和空调用者。
- 首版保留真实存储与口令校验，没有使用示例数据替代验证。系统 Passkey provider 的已知缺口通过禁用入口明确限制，元数据页面不得暗示系统能力已启用。

相关新测试为 `ProductCapabilitiesTest`、`SecureSecretEnvelopeTest`、`AutofillMatchPolicyTest`、`VaultSessionRevocationTest`、`BoundedFileReadTest`、`VaultWorkerDispatchTest`、`VaultRestoreFileSafetyTest`，并补充 `DesktopLifecycleLockControllerTest`。本审计子任务没有执行构建；是否通过由主任务的统一构建日志确认。

## 可执行的代码拆分顺序

1. **产品边界先行。** 所有平台组装、导航恢复和设置入口使用统一能力策略。保持外部 provider 的模型兼容数据，首版不创建联网服务，避免仅隐藏按钮却仍启动网络任务。
2. **保留领域与平台边界。** `domain` 只放 Kotlin 模型/策略；磁盘、JCA、系统文件选择器、窗口、自动填充在 JVM/Android/Desktop 适配。UI 不直接创建网络客户端、KeyStore 或文件仓库。
3. **拆应用状态。** `VaultAppState` 仍包含认证、记录编辑、附件、备份、在线 Steam/Send 和偏好。下一步按 `VaultSessionController`、`LocalVaultController`、`LocalExchangeController`、`PreferencesController` 拆分，以显式状态及事件 API 连接；共享会话代仍由单一服务负责，不能每个页面各造锁状态。
4. **拆大页面。** `AuthenticatorVaultScreen` 包含验证码、Passkey、详情和多个编辑器；`WalletVaultScreen` 混合多类详情/编辑；`CustomizationSettingsPages` 是多子页集合。分别拆 list/detail/editor 和独立纯策略，保持每次提取后的交互回归。不要仅把数千行整体移动到同名 helper。
5. **保留有价值的失败测试。** 拆分优先依赖口令错误/锁代/取消/恢复失败/保存重开的行为测试，以及原版对照的页面状态截图。无需为每个无副作用 getter 写实现镜像测试。

本轮已开始抽离 `LocalNavigationPolicy`、`VaultFilters`、`VaultPresentationModels`、`ui/navigation` 路由组件和 `ui/settings` 子页。仍有两千行级应用状态/验证码页面；应诚实保留这一后续重构范围。

## 原版只读边界

本审计及平台修复仅写入 `Monica-KMP` 和本地任务记录。按任务开始时的 `original-source-sha256.json` 重新核验普通 Android 工程 6,037 个文件，差异为 0。该回执是中途核验；主任务完成时应再次核对。截图、Canvas 和合成测试资料保持本地，不能进入原版代码或 Git 图片提交。
