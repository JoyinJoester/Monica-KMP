# KMP 与 Android 近期功能对齐审计（2026-11-29）

本页保留 11 月 29 日的审计基线。后续入口和适用范围见[原生库使用说明](kmp-native-vault-workflows-20261130.md)，实际构建和测试结果见[验收记录](kmp-native-vault-acceptance-20261130.md)。

结论：KDBX、MDBX、Bitwarden 均有真实原生数据/协议接入，但外部库的主页面整合、填充、同步、跨库迁移和部分类型编辑仍未与 Android 对齐。不能把“库能打开、能写回”表述为“Android 的全部原生功能已经移植”。

本次是源码审计及既有证据复核，没有修改生产逻辑、重新构建、运行设备测试或操作用户数据库。Android 仓库仅只读参考。

## 基准与判断方法

- KMP 基准提交：`b97d174ffeccd979e48d7c4e769faad47c9bc998`，并检查当前本地工作树。开始时已有 44 条修改/未跟踪状态，本报告不提交这些既有修改。
- Android 基准提交：`debe680a02defea7b9f21b349179bb65fb39023f`。重点逐项核对 [1.0.331][A331]、[1.0.332][A332]，并检查 326–330 的外部库、填充、恢复等相关变更。
- “原生”按实际数据路径判断：KDBX 操作完整 KeePass 数据库模型并写回文件；MDBX 调用 Rust 原生引擎；Bitwarden 按服务端协议解密、修改、加密并提交 cipher。Bitwarden 的“原生”不表示使用官方客户端 SDK。
- “部分”表示已有实现但产品入口、支持范围或验收未齐。“缺少”限定为本次检查的生产接口、状态与 UI 路径中未发现对应闭环，不把底层符号、资源字符串、设计稿或测试替身当作已启用功能。
- 本地工作树不等于 GitHub main：例如 `ProviderWorkspaceScreen.kt`、`NativeKeePassFieldProjection.kt`、全局填充 UI 以及若干验证文件仍有本次之前的修改。此前包可能包含这些修改；已有测试成绩不能直接证明仅 checkout 当前 main 就具有相同状态。

## 三种接入实际做到哪里

| 来源 | 原生接入证据 | 已有能力 | 主要边界 |
| --- | --- | --- | --- |
| KDBX | [桌面装配][K1] → [工作区开库][K2] → [JvmNativeKeePassSession][K3]；修改原生 `KeePassDatabase`，编码后再解码、比较语义摘要，再以原修订写回来源 | 密码/密钥文件开库；原生分组、条目、字段、历史、附件、回收恢复；本地和 WebDAV KDBX 工作区 | 仍以独立工作区为主；缺少 Android 331 的双库比较、逐项合并并另存新库；没有接通 KDBX 桌面全局/浏览器密码填充 |
| MDBX | [DesktopMdbxWorkspaceGateway][M1] → [NativeMdbxWorkspaceSession][M2] → [NativeMdbxSession][M3] → UniFFI/Rust `executeKmpPrivateNativeOperationReported` | 原生目录/对象读取、修订约束写入、附件批量事务、提交历史、快照；稳定操作 ID、加密 journal、回执/未知结果处理；完整加密备份和独立恢复 | 底层可靠性与产品整合是两件事。缺少产品级远端合并/自动同步、统一填充、完整类型表单以及通用跨库/整树迁移流程 |
| Bitwarden | [JvmBitwardenVaultService][B1] 真正登录与 sync；`saveCipherInternal` 加密 patch 后向 `/ciphers` 发 POST/PUT，再同步并核对结果 | 五类 cipher 模型；原生字段/URI/附件；文件夹、回收恢复；受保护项目验证后操作；账号安全变更、持久附件恢复及 Send 共享账号 | 有加密本地缓存与进入页面后的刷新，但不等于通用离线编辑队列；尚缺 Android 332 的锁库新建、本地待上传及解锁后调度闭环 |

Windows 的正式 Main 装配了三种 gateway/service；[KMP Android MainActivity][P1] 也已装配 KDBX、MDBX、Bitwarden。旧报告所说的“Android 尚无 MDBX 原生接入”已经过时。

MDBX 是 Monica 的 MDBX 格式/引擎接入，不能与同名 libmdbx 键值数据库混淆。当前仍为 MDBX-2/schema17 兼容范围；[未来同步文档][M6] 是设计边界，不是已经实现的 MDBX 4 或云同步产品。

## 外部库在常用页面中的实际覆盖

| 使用路径 | 当前 KMP 行为 | 与 Android 的差距 |
| --- | --- | --- |
| 普通密码/笔记/验证器等本地页面 | [VaultAppState][U1] 从本地 `vault.getAll/getSecureItems/getPasskeys` 加载；[SecureVaultService][U2] 返回本机 snapshot。原生来源主要由独立 Provider 工作区处理，Steam 等已有专门来源桥接 | 没有完整统一的多来源主列表、各类型页面及来源锁状态模型。不能把导入到本机的副本当成持续读取原生库 |
| 已连接库搜索 | [searchConnectedVaults][U3] 搜本地、当前已开的 KDBX 和可搜索 Bitwarden 缓存；其他 KDBX 明示锁定。[搜索来源枚举][U4] 没有 MDBX | 有跨来源搜索，但还不是 Android 的全部来源聚合。MDBX 和多 KDBX 会话覆盖仍缺 |
| Windows 全局填充悬浮窗 | [DesktopGlobalFillController][U5] 的候选来自 `state.entries/state.secureItems`，执行时再在本地 entries 找账号 | 没有调用 KDBX/MDBX 原生读取，也没有把 Bitwarden 原生候选接进这一通路 |
| Windows 浏览器密码填充 | [BrowserPasswordConfirmation][U6] 检查本地账号和 Bitwarden 缓存，选择后重新核对来源与修订；受保护/冻结账号按现有策略排除 | Bitwarden 已部分接通，不能说所有外部源均不支持；KDBX/MDBX 未接通。受保护条目与所有 URI 匹配方式也未完全覆盖 |
| KMP Android 自动填充 | [MonicaAutofillService][U7] 读取本地 autofill snapshot，并向本地 `saveEntry` 保存 | 尚无 Android 主版的逐来源候选、多库检查范围、原生 KDBX/MDBX 读写和 Bitwarden 锁库保存闭环 |

上述差距优先级较高：用户在外部库中能看到一条记录，却可能无法在普通页面或全局填充中使用它。

## 最近新增能力逐项对照

| Android 能力 | KMP 现状 | 判断及建议优先级 |
| --- | --- | --- |
| 331：KDBX 比较与合并，审阅条目/目录/历史/附件/元数据，另存验证后的新库 | [原生接口][K4] 有单库操作与历史恢复，没有双库比较计划、冲突选择和生成合并库入口；本地 MKV 的 sync review 不是 KDBX 合并 | 缺少；高 |
| KDBX 高级元数据/Auto-Type 的完整管理 | 写回以完整原生模型与语义校验保留现有内容；公开 patch/页面覆盖的可编辑项有限 | 部分。保留数据不等于提供全部编辑功能；中 |
| 331–332：KDBX/MDBX 多库磁贴顺序、路径锁状态和点击解锁 | `ProviderConnections` 保存来源；独立工作区存在，但未发现与 Android 同等的持久库磁贴拖排序及全主列表来源锁栏闭环 | 部分；在统一来源 UI 阶段补齐 |
| 332：MDBX 前台保存触发自动同步、合并排队、失败重试和准确状态 | 本地 native journal/receipt 已实现；[工作区接口][M4] 没有远端同步/合并接口。Android SAF 使用私有权威副本，原来源只读，导出新版本 | 缺少产品级同步。备份上传、SAF 导出、本地原生提交不能代替远端合并；高 |
| 332：MDBX 登录/安全项目/Passkey/API Token/Steam 原生编辑 | [对象编辑器][M5] 为可解码登录提供基础表单；API Token 有专用编辑器及内容/附件校验，Steam 有专用来源操作；其他项目常走 JSON 预览/编辑 | 原生存储已接通，完整业务 UI 未齐；高 |
| 332：MDBX 多账号项目、关联字段和未知扩展保留 | 登录 patch 保留未修改 JSON 键，但表单主要是单组用户名、密码、网址、备注 | 部分。保存未知键不等于能正确编辑所有账号组/绑定关系；高 |
| 332：未来类型/版本只读 | 当前 MDBX 详情编辑入口主要按 `schema == 1` 放行；非 API Token 可进入原始 JSON 编辑，`saveNative` 也主要检查 schema | 需补已知类型及语义能力门控。这里只确认 UI/工作区层未充分区分未知类型，未实测底层是否最终拒绝，也未声称已造成数据损坏；优先核查 |
| 332：MDBX 目录操作恢复、整树跨库复制/移动、删源前目标核验 | native 层有目录/对象命令与稳定事务；当前 `saveFolder` 产品入口主要为新建，API Token 有批量库内移动，Steam 有定向复制 | 部分。没有完整通用目录生命周期、整树迁移与跨库目标/来源恢复编排；高 |
| 332：独立 Passkey 复制/移动到 MDBX，删源后中断恢复 | [本地 Passkey 状态][U1] 有本地分类移动；MDBX 工作区无对应 Passkey 跨库计划/操作日志入口 | 缺少端到端迁移。物理密钥功能不是该功能的替代；高 |
| 332：MDBX 完整加密备份、快照附件独立恢复、64 MiB 附件 | [11 月 29 日原生整合记录][M7] 已有实际原生与进程故障验证；接口提供 complete export/snapshot/recovery | 已有对应实现与限定验证。不能再沿用 11 月 26 日的“64 MiB 仍失败、Android 未接入”结论 |
| 332：附近同步按操作合并原生事务、精确 JSON 与附件依赖处理 | 当前原生工作区接口没有附近设备传输及目标提交协调入口；现有 MKV/WebDAV 同步与通用 sync 基础类不证明该能力 | 尚未形成同等产品路径；中高 |
| 332：Bitwarden 锁库新建后本机待上传，解锁按账号设置调度 | [mutateBitwarden][B2] 需要当前 account/view；[saveCipher][B1] 直接走授权后的网络写入。`pendingWrites` 记录未知写结果，附件/安全变更各有专用日志 | 缺少普通登录的新建离线队列。不能把“pending”字样当作锁库创建/通用离线同步已实现；高 |
| Bitwarden 多账号刷新与离线读取 | 支持多个已保存账号、加密缓存；[页面刷新][B3] 有可取消的进入页面延迟 sync，手动 sync 和写入后 sync 也存在 | 部分。不能说“完全没有自动刷新”，但未发现通用持续后台通知/离线编辑队列与 Android 同等账号调度闭环 |
| Bitwarden 主密码/KDF、受保护操作、附件持久恢复 | `changeAccountSecurity/recoverAccountSecurity`、`performProtectedCipherOperation`、`uploadAttachmentDurably` 等已有生产实现 | 已有，不再列为缺失。真实官方/自建服务器、多客户端冲突、证书环境的完整验收另计 |
| 332：文件夹备份，独立密码、定期/改动后触发、自动备份保留策略、统一恢复 | [AutomaticBackupService][F1] 是 WebDAV 目的地；另一 [scheduled backup 接口][F2] 仅 WebDAV/OneDrive。已有手动本地备份、云备份/恢复 | 缺少 Android 新文件夹备份的完整配置/触发/保留闭环，不能说 KMP 完全没有备份；中高 |
| 332：生成密码显示即入历史，自动填充分类，复制不重复记录 | [生成页面][G1] 更新结果；[copyGeneratedValue][G2] 才调用私有 `recordGeneratedValue` | 未对齐。当前是复制后记历史；中，适合独立小阶段 |
| 331：台湾繁体、印尼语、土耳其语、阿拉伯语及 RTL | [语言枚举][L1] 与 [布局方向][L2] 已实现；[本轮之前的本地化记录][L3] 覆盖 19 种应用语言 | 已接入，不应再当作缺少语言。资源齐全和抽样渲染不等于所有翻译都有母语审校 |
| Passkey 独立页面和物理密钥 | [Passkey 阶段记录][P2]：独立 Dock、CTAP PIN/凭据读取、Windows WebAuthn 网站流程，Android 管理适配 | 已有实现；实体 USB/NFC 密钥、真实网站/系统对话框尚未完成验收。KMP Android [CredentialProvider 仍禁用][P3]，不能声称系统级注册/登录已启用 |
| 完整项目去重与跨存储处理 | [VaultMaintenance][F3] 有本地审阅、恢复、去重，但明确排除外部来源及若干复杂关系 | 部分。不是 Android 跨库/完整项目包含关系引擎的全部覆盖；后续独立核对，保留不确定记录 |

## 应优先完成的阶段

1. **统一原生来源访问和能力门控。** 让普通页面、搜索、全局填充使用同一来源身份/修订/锁代；KDBX/MDBX/Bitwarden 按能力提供候选与授权后读取，读失败不能回退到旧本地副本。先补 MDBX 类型/schema/未知扩展的可编辑性判断。
2. **MDBX 产品能力。** 将成熟的本地事务/回执接入完整类型表单、账号组、目录和 Passkey 跨库操作；为远端同步另建传输日志、条件发布、双端冲突与恢复流程。跨库移动必须确认目标完整且未变后才删源，并能从删源后的中断恢复。
3. **KDBX 比较与合并。** 复用 Android 的语义边界，审阅完整模型差异，输出新的已验证加密库；保留两份来源，单独验证引用、历史、附件和高级元数据。
4. **Bitwarden 锁库新建与离线调度。** 持久化新登录的本地待上传意图；锁库不访问旧 cipher，真解锁后按账号设置提交；测试断网、401、远端成功但本机超时以及冷启动防重复。
5. **文件夹备份和其他近期体验。** 补目录授权、独立密码、改动后/定期触发、只回收明确属于本次安装的完整自动备份；生成历史改为显示即记录；库磁贴拖排序和状态栏一起验收。

这些阶段需要各自提交和验证，不能以一次“导入成功”或“编译通过”作为整体对齐验收。

## 验证与存储记录

本轮核查了装配、UI、状态、原生接口及实际写入调用链，并对照最新已存在的文本测试报告。报告中的历史测试是已有证据，不是本轮重跑；没有新增真实云端、硬件、R8 或用户库验证。

11 月 29 日 MDBX 原生记录取代旧报告中已修复的容量/Android接入限制；旧失败仍是历史事实。Bitwarden 的旧版只读/账号安全/附件限制也须以当前源码为准。Android 的手机专属 NFC、IME、HyperOS/LSPosed 不直接列为 Windows 必须照搬的缺陷；KMP Android 的平台能力另行验收。

任务记录位于本机 `.codex-tasks/20261129-kmp-android-parity-audit`。本轮只新增小型文本报告与审计记录，没有生成 APK、映射、仓库副本或构建目录，无已核实可回收产物。既有近期证据和恢复材料保留。

## 源码与证据索引

链接行号以审计时工作树为准；本地未提交差异已在基准中说明。

[A331]: https://github.com/Monica-Pass/Monica/blob/debe680a02defea7b9f21b349179bb65fb39023f/docs/releases/Monica-Android-1.0.331.md
[A332]: https://github.com/Monica-Pass/Monica/blob/debe680a02defea7b9f21b349179bb65fb39023f/docs/releases/Monica-Android-1.0.332.md
[K1]: ../../composeApp/src/desktopMain/kotlin/com/monicapass/kmp/Main.kt#L204
[K2]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/presentation/ProviderWorkspaceState.kt#L790
[K3]: ../../composeApp/src/jvmMain/kotlin/com/monicapass/kmp/providers/keepass/JvmNativeKeePassSession.kt#L78
[K4]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/providers/keepass/NativeKeePassSession.kt#L91
[M1]: ../../composeApp/src/desktopMain/kotlin/com/monicapass/kmp/providers/DesktopMdbxWorkspaceGateway.kt
[M2]: ../../composeApp/src/nativeJvmMain/kotlin/com/monicapass/kmp/providers/NativeMdbxWorkspaceSession.kt#L88
[M3]: ../../mdbxNative/src/main/kotlin/com/monicapass/kmp/mdbx/NativeMdbxSession.kt#L414
[M4]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/providers/mdbx/MdbxWorkspace.kt#L61
[M5]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/providers/MdbxObjectEditor.kt#L26
[M6]: kmp-mdbx-future-sync-boundary-20261129.md
[M7]: kmp-mdbx-native-integration-20261129.md
[B1]: ../../composeApp/src/jvmMain/kotlin/com/monicapass/kmp/providers/bitwarden/JvmBitwardenVaultService.kt#L492
[B2]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/presentation/ProviderWorkspaceState.kt#L1395
[B3]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/presentation/ProviderWorkspaceState.kt#L1351
[U1]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/presentation/VaultAppState.kt#L3968
[U2]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/vault/SecureVaultService.kt#L842
[U3]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/presentation/ProviderWorkspaceState.kt#L332
[U4]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/providers/ProviderSearch.kt#L8
[U5]: ../../composeApp/src/desktopMain/kotlin/com/monicapass/kmp/platform/DesktopGlobalFillController.kt#L391
[U6]: ../../composeApp/src/desktopMain/kotlin/com/monicapass/kmp/browser/BrowserPasswordConfirmation.kt#L43
[U7]: ../../composeApp/src/androidMain/kotlin/com/monicapass/kmp/autofill/MonicaAutofillService.kt#L47
[F1]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/providers/backup/AutomaticBackupService.kt#L70
[F2]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/platform/PlatformCapabilities.kt#L115
[F3]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/vault/VaultMaintenance.kt#L28
[G1]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/secondary/GeneratorVaultScreen.kt#L63
[G2]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/presentation/VaultAppState.kt#L3843
[L1]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/presentation/VaultPresentationModels.kt#L20
[L2]: ../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/MonicaLocalization.kt#L15
[L3]: kmp-ui-localization-20261129.md
[P1]: ../../composeApp/src/androidMain/kotlin/com/monicapass/kmp/MainActivity.kt#L88
[P2]: kmp-physical-passkey-20261129.md
[P3]: ../../composeApp/src/androidMain/AndroidManifest.xml#L86
