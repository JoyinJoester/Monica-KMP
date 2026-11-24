# Monica Android → KMP 架构迁移验收记录（2026-11-08）

状态：**阶段报告，最新成功联合构建 build45：139 suites / 717 项全部通过，Android APK 与 Windows 分发完成。2026-11-11 已完成本批 MuMu 附件预览、外部打开、Steam 绑定和全屏对比验收，范围与限制见末节。** 普通附件轮播和非主账号内容归属正在迁移；尚未达到全部本地页面及交互逐项等价。

本报告记录用户要求按原版 Monica Android 的实际页面、功能和动画迁移 KMP 架构后的工作。`local-kmp-20261108.md` 属于之前的简化版本阶段，其 281 项测试、截图或 Windows 限制不能替代本轮验收。下面按具体构建标识归属证据；较早包的模拟器观察也不自动覆盖后续源码。

## 范围、隔离与架构

- 目标为独立的 Android 和 Windows Desktop JVM 客户端。共享层包含领域模型、状态和 Compose UI；`jvmMain` 提供两平台共用的加密、文件及部分算法实现；`androidMain`、`desktopMain` 提供各自系统能力。没有 iOS 适配结论。
- 本轮按会话确定的 Monica 本地范围迁移。Bitwarden、KeePass 等在线或外部数据库连接不计入本轮功能验收；保留的 provider 模型、编解码和单元测试不代表产品已开放这些连接。在线 Steam、Send、远端备份同样不因相关测试存在而获得联网验收结论。
- 只修改独立 `Monica-KMP` 工程，原版 `Monica-main/Monica for Android` 只读。早期 `original-source-check.json` 对 6,037 个原版基线文件核对无差异；build20 前核验的 27 条变化均对应原版仓库其他工作后续提交（详见下文），本任务未修改或回退原版。
- Android 包名为 `com.monicapass.kmp`，与原版 `takagi.ru.monica` 分离。MuMu 复用实例 0 的任务专属合成用户 10；桌面交互测试使用独立临时加密库。没有把用户真实密码库作为测试夹具。
- 保留已有本地安全边界：真实主密码校验、独立加密保险库和附件、会话代校验、失败关闭及未知数据保留。KMP 存储不是原版 Room 数据库的替代文件，不能直接覆盖原库。
- 截图、录屏、Canvas 和 UI 失败图仅放在忽略的本地设计目录。Canvas 用于设计核对，不是运行证据；本报告不引用图片，也不把录屏样本作为所有页面通过的证据。

## 本轮已经实现且有相应证据的内容

下表是 build13 阶段的历史记录；其失败的后续处理以本文 build19 及之后的小节为准。“实现”说明源码范围；“验证”限定实际已观察或测试的路径，没有列出的交互不应推定通过。

| 区域 | 本轮实现 | 已取得的验证及边界 |
|---|---|---|
| 认证和恢复 | 原版两阶段新库密码确认；安全问题设置及双答案恢复；新密码确认、忙状态和失败返回；后台撤销恢复页面输入。 | build13 的 4 个真实 Compose 认证方法全部通过，包含错误答案、密码不一致不改密文、成功恢复后冷读、后台撤销、单次页面三次错误限制。三次限制是 UI 行为，不是服务端防猜锁定保证。MuMu build10 另有实际错误/成功恢复路径，见下节。 |
| 密码项目 | 原版普通密码实际使用内容编辑模式；多 URL、多个账号/密码、短备注、内容块、顺序、附件草稿、原子项目保存及显式 UUID metadata；未知字段/旧内容保留。 | 17 项项目语义测试、12 项迁移持久化测试全部通过。10 项真实密码 UI 方法为 6 过、4 失败，不能将失败方法预期的 Wi-Fi/旧条码编辑路径写成通过。原版保留的旧 classic 偏好不是普通密码当前入口，不再用旧偏好推断活跃页面。 |
| 密码详情及共享字段 | Copy、显示/隐藏、大字、QR/Code128；条码后台生成、临时 PNG 清理、切记录关闭密码详情子状态；Wi-Fi/旧条码兼容及受保护自定义字段详情。 | 已通过的方法包含详情操作、实际预览像素解码和无库写入断言。共享字段另有 3 项真实 UI 验证：320px/80 字母 Code128 拒绝超宽、QR 仍可解码；大字真实选择复制经敏感剪贴板自动清除；挂起选择复制在内容移除后取消，不写入剪贴板。只验证共享组件覆盖的选择路径，不声称全应用所有文本选择路径已接管。 |
| 验证器 | 原版存储/身份/密钥/预览/导入/发行者账号顺序和 Add content；HOTP 原子递增接口；类别 ID、编辑草稿、列表/网格与相关状态。 | build13 的 4 个真实编辑方法全部通过：HOTP 与类别保存/同 ID 重开，取消完整草稿且密文字节不变，已有五位 TOTP/HOTP 仅改标题后参数和独立预期代码不变。MuMu 对代表初始编辑页进行了布局对照，不等于全部类型/扫描流程验收。 |
| 卡包 | 银行卡、证件、地址及会员/积分/旅行模板；子页 Back 保留父草稿、父 Cancel 不提交；标题即可保存模板卡；原版有效期光标/选区/IME composition 映射；详情字段和卡面布局。 | 卡包/笔记真实 UI 合计 11 方法全部通过；其中包括三种模板标题保存后冷读、普通证件仍需号码、有效期中间选区编辑和旧 `7/30` 不被打开/保存自动归一化。另 7 项有效期、7 项裁剪几何、4 项登机牌解析、12 项堆叠动画策略等测试通过，几何/策略测试不替代所有手势与截图。 |
| 笔记 | 草稿加密持久化/恢复/消费；同 ID SaveAndStay 基线；还原已发布内容清理旧草稿；立即锁定前同步保留输入检查点；原版紧凑编辑面、浮动工具栏、全屏保存回普通编辑器。 | 11 项卡包/笔记方法中覆盖新旧笔记保存、恢复、取消、还原和排队 Save 后锁定/重新解锁冷读。2 项实际 Compose 时钟与像素动画测试通过，验证进入/退出首帧、过渡混合和单向进度；MuMu build12 观察到反向闪回消失。build13 的全屏栏居中胶囊/容器修正尚待最终设备对照。 |
| Markdown | H1–H6、无空格/超量井号兼容、重复引用符、未闭合代码围栏保留原文、任务行索引及裸 HTTP(S) 链接；显式链接不重复叠加。 | 7 项解析/链接测试全部通过；不等于完整 Markdown 标准实现或所有平台外部链接实际打开通过。 |
| 生成器 | 六种模式、原版新库默认值、符号/单词选项分离、结果复制后才写历史、GPG 身份验证、异步生成取消；兼容旧序列化偏好。 | 4 项真实 UI 和 3 项迁移策略测试通过，含真实随机生成、刷新不写历史、显示值复制/加密冷读、独立选项和 GPG 错误动态修正。生成器复制跨锁定/解锁后禁止旧历史发布的生命周期测试通过。所有模式完整 native 操作及长任务取消仍待设备/桌面覆盖。 |
| 设置和导航 | 新库原版三内容页加 Settings 默认值；保留旧库导航偏好；隐藏页顺序、拖动提交/取消、至少一内容页、单页自动隐藏和 Settings 入口；安全页/超时选择文案复用五语资源。 | 导航策略 6 项、导航持久化 2 项通过；真实导航 UI 2 项中 1 过、1 失败，拖动断言需复核。安全页选项仍为原有值：自动锁定 30/60/300/900 秒；剪贴板 0/10/20/30/60 秒。资源静态核对不替代五语全页面视觉验收。 |
| 本地 Steam、Passkey | 本地 Steam 共用 OTP 卡片、maFile 导入/导出及兼容处理；Passkey 元数据和身份验证后删除门控。 | 本地 Steam 文件编解码 4 项通过，涉及原字段保留、仅代码导出、SDA 加密输入及拒绝错误输入。没有在线账号结论。Android 系统 Passkey provider 仍未作为可用功能开放，不能把元数据管理或算法测试写成系统注册/签名验收。 |

## 构建及自动化测试

环境为 JDK 17、Android compileSdk 35、Kotlin 2.1.20、Compose Multiplatform 1.8.2。后续集中构建使用单 worker、无 daemon、Kotlin in-process、6 GiB 堆；构建只针对 KMP。

代表联合命令：

```powershell
./gradlew.bat :composeApp:assembleDebug :composeApp:desktopTest :composeApp:createDistributable --no-daemon --max-workers=1 "-Dorg.gradle.jvmargs=-Xmx6g -Dfile.encoding=UTF-8" -Pkotlin.compiler.execution.strategy=in-process
```

build13 日志确认 `assembleDebug`、Android/Desktop 生产编译和测试编译完成；`desktopTest` 失败，联合构建整体为 FAILED，耗时 **8 分 53 秒**。这次日志没有完成 `createDistributable`，不能把旧桌面目录视为 build13 最终发行目录。

冻结 `build13-test-results` 的 88 个 XML suite 合计：**418 测试、412 通过、6 failures、0 errors、0 skipped**。各 suite 时间合计 89.551 秒，仅是 XML 时间相加，不能当作构建或全测试实际墙钟耗时。

| build13 重点测试类 | 结果 | XML 时间 |
|---|---:|---:|
| MigrationAuthenticationInteractionTest | 4/4 | 3.730s |
| MigrationAuthenticatorEditorInteractionTest | 4/4 | 3.977s |
| MigrationGeneratorInteractionTest | 4/4 | 4.658s |
| MigrationWalletNoteInteractionTest | 11/11 | 8.440s |
| SensitiveDetailInteractionTest | 3/3 | 1.329s |
| NoteEditorMotionFrameTest | 2/2 | 0.030s |
| WalletPaymentExpiryEditTest | 7/7 | 0.000s（XML 记录精度） |
| MarkdownPreviewParityTest | 7/7 | 0.018s |
| PasswordProjectMigrationTest | 17/17 | 0.037s |
| ArchitectureMigrationPersistenceTest | 12/12 | 0.159s |
| LocalVaultLifecycleTest | 8/8 | 0.127s |
| WifiMetadataCodecTest | 5/5 | 0.005s |
| WalletBarcodeRoundTripTest | 2/2 | 0.332s |
| MigrationPasswordInteractionTest | 6/10 | 18.597s |
| MigrationNavigationInteractionTest | 1/2 | 1.904s |
| LocalDesktopComposeAcceptanceTest | 0/1 | 38.523s |

上述交互测试使用真正的 Compose 组件、状态和独立加密文件存储；这比仅检查模型常量更完整，但仍是 Compose Desktop 测试环境，不是 MuMu instrumentation，也不是最终 Windows 可执行程序的原生鼠标/键盘验收。自动测试中的后台回调直接触发锁定，不能据此证明 Android 实际后台宽限期内立刻撤销显示。测试集内保留的远端/provider 类只表示其合成单元测试通过。

### build13 的六项失败与待复验

| 失败方法/类 | 冻结证据 | 当前处理状态 |
|---|---|---|
| importedWifiQrShowsCredentialsAndEditsTheSameEncryptedRecordWithoutDiscardingSourceExtensions | 标题全局匹配命中列表及已选中详情，要求唯一却找到 4 个节点。 | 改为真实列表行语义定位，保留唯一匹配和后续持久化断言；待 build14。尚未完成该方法的目标编辑路径。 |
| legacyWifiTextCanBeRenamedAndEditedWhileUnknownMetadataRemainsRecoverable | 全局标题匹配找到 3 个节点。 | 同上；待 build14。 |
| originalBarcodePasswordPayloadDisplaysAndEditsWithoutDiscardingLegacyStorage | 全局标题匹配找到 3 个节点。 | 同上；待 build14。 |
| apiKeyRequiresValueThenPersistsOnlyWithParentSaveAndReopensUnchanged | 已执行必填校验、保存和冷读；子编辑器 Back 同时命中父页面与 dialog 两个节点。 | Back 定位限制到内容块编辑器，保留原业务断言；待 build14。不能把整方法计为通过。 |
| LocalDesktopComposeAcceptanceTest | 30 秒等待失败；失败语义中安全页实际显示英文 Auto Lock，旧测试仍等待中文标签。 | 更新为实际英文标签，待 build14；没有以延长等待或删除安全断言解决。 |
| longPressDragCommitsNewOrderWhileCancelledDragRestoresIt | 预期 PASSWORDS、实际 WALLET；导航 UI 方法未完成通过。 | 由导航负责方核对拖动终点和顺序断言，待 build14。此处不提前定性生产拖动正确或错误。 |

失败 XML 保留；密码/旧验收相关 12 份失败图与语义文本另存本地 `build13-ui-failures`。修订选择器不抹去原失败，也不在重测前改记通过。

### 前序失败保留

- build07：Android/桌面生产输出生成，349 项中 347 通过、2 失败。旧验收仍假定同时显示密码确认输入；另一个测试要求编辑 provider 所有记录，与本地范围拒绝策略冲突。后续分别迁移真实创建流程和本地所有权夹具，并新增 provider 拒绝及密文字节不变断言。
- build08：2 GiB Kotlin daemon GC overhead/OOM，未取得该轮测试结论；之后改集中 6 GiB in-process 构建。
- build09：生产编译完成，测试编译因 Compose `waitUntil` 位置参数类型不匹配失败；修为具名 `timeoutMillis`。
- build10：373 项中 370 通过、3 失败。多密码保存发现真实生产 metadata UUID 不规范问题，后续修正新 group/password metadata 身份；另有选择器/旧验收问题。不能把这一轮归为纯测试夹具失败。
- build11：导航属性 setter 与显式函数同 JVM 签名，编译失败；显式 API 改名并保留 private setter。
- build12：Android/Desktop 生产编译完成，测试编译因动画测试错误 helper import 失败。修正后，该 2 项动画测试在 build13 通过。

初期 compile/build 日志也保留在本地任务证据目录；本报告不以仅看最后一次日志掩盖前序失败。

## MuMu 已观察路径和图像边界

使用复用 MuMu 实例的合成用户，物理画面 1080×1920，任务临时密度 420 用于对照手机布局。原始密度 280；结束前需要恢复。原版与 KMP 分别通过实际设置为合成库关闭截图保护以便观察；锁屏黑图不计视觉验收。

| 包阶段 | 已记录的实际操作/观察 | 不能据此推出的结论 |
|---|---|---|
| build07 | 新库两步创建→QuickSetup→Skip；密码填写→添加 API token 内容块→保存子块→保存父项目→列表/详情。 | 没有覆盖所有账号组、内容块、系统选文件或失败分支。 |
| build07 | 银行卡号码/持卡人/有效期/CVV→Notes 子页→系统 Back→重新打开保留子草稿→父 Save→详情。 | 不代表正反面照片、所有模板、卡面裁剪和跨页面键盘行为通过。 |
| build07/09/10 对照 | 实际查看原版与 KMP 的密码编辑、卡包新增/详情、笔记编辑等代表画面；根据源码尺寸修正累计偏移。 | 不把不同页面模式、旧包画面或局部坐标相符写成全页面像素一致。 |
| build10 | 实际安全问题设置→锁定→错误双答案拒绝→正确双答案→不一致新密码拒绝→成功重置；重启后密码、卡包、笔记三条合成记录仍可见。 | 错误答案和不一致新密码各有密文 SHA/字节未变回执；不代表生产用户数据、真实生物识别或所有恢复异常已覆盖。报告不记录测试口令/答案。 |
| build12 | 安装回执成功；查看验证器初始编辑、卡包详情、生成器、导航设置和单页 Settings 入口等代表画面。 | 列表中若回执 `required` 为空，只表明截取/读取成功，不算业务断言。导航完整拖动持久化结论仍需最终补录。 |
| build12 | 录制并实际查看笔记进入/退出全屏联系表，先前先跳终态再反向的闪回已消失。 | 仅覆盖笔记这一过渡的采样；不等于密码/卡包/导航/生成器全部动画验收。后加全屏栏容器与居中布局仍待最终包复看。 |

build12 设备安装回执记录 APK 为 30,594,885 字节，SHA-256 为 `37aebac9a70d2befe9ce93d7ecaa7d13f7fdeae54e484628da6a6af1366dcec5`。它只标识本节的 build12 设备证据，**不是最终交付 APK**。

MuMu UI dump 辅助进程曾在写出 XML 后返回 139，日志还记录过 135。只有后续核对到新鲜 XML/正确包的观察才采用；不能把辅助进程退出码直接当作应用崩溃，也不将异常静默算作成功。一次 ADB TCP 别名断开经 reconnect 恢复同实例/用户，未重建模拟器或清理应用数据。

## 仍未完成的关键路径

以下状态以最新成功 build21 及其原生设备记录为准；build22 的图标、手势和照片源码在后文另记，未执行的测试不抵销缺口。

1. 独立账号的数据作用域、批次保存和真实冷读已经取得证据；原版对照发现的选择面板、底栏、新账号焦点与共同信息布局修正在 build22 待验。更多独立账号附加字段和附件组合仍需逐项设备覆盖。
2. 嵌入卡包/笔记的真实资产复制与完整编辑。现有 envelope/未知字段保留不等于独立复制、验证和展示原图/附件；卡面、照片、票卡、Markdown/tags 等嵌入完整编辑仍有缺口。
3. 旅行票解析、4格式专属渲染与展开页面有自动化证据，相机页/相册入口已实际打开；有效/无效码经过系统文件选择器的原生识别、广泛横竖屏与大字状态仍未完成。
4. 图片正反面角色、质量确认、笔记来源与光标插图，以及原生拍照适配已写入下一批源码，须等待 build22 及真实图库/相机流程验证。平台进程重建、损坏图片和原设备差异不能仅靠共享层测试宣布通过。
5. 验证器 Google migration 单二维码多项导入、重复项默认不选和取消无写入已在设备验证；完整品牌图标、滑动、零选择状态和拖动取消待 build22。多二维码 batch 按原版拒绝，原版通知设置当前本身硬禁用。
6. 密码手动网站图标调用保留；离线品牌库/Emoji与统一显示待 build22。网络图标完整显示/订阅、混合补充项选择、快捷文件夹、横向连续选择、部分 URL 匹配策略和账号生成选项仍有差距。共享字段尚未覆盖原版全部 compact 行、系统 Share 和 QR 模板入口。
7. 本地 Steam 详情过渡、选择栏位置、离线身份信息与 maFile 导入重复更新语义仍待迁移；`local-steam-readonly-audit.md` 记录了活跃原版符号和差异，不把共享 OTP 卡片可用视为 Steam 页完整复刻。
8. 钱包/笔记低位置输入框的焦点滚动、软键盘遮挡、可访问性移动动作与触觉反馈需继续覆盖。常用姓名完整来源、排序、独立模板保存和建议选择已在 build21 测试及代表设备流程通过。
9. Windows build21 分发构建成功，原生输入、Esc、文件选择、缩放和冷重启仍待完成；此前原生聚焦受 CUA 权限错误阻断，Desktop UI 自动化不代替原生验收。
10. 完整项目去重/恢复点、全部本地导入格式无损迁移、所有语言页面、正常/大字号、明暗主题、物理真机/OEM、R8 release 及全部系统能力仍未完成。当前结论限合成数据；没有真实生物硬件、系统 Passkey 或真实浏览器自动填充端到端通过结论。

## 证据索引

本轮本地任务证据目录为工作区 `.codex-tasks/20261108-kmp-architecture-migration/`：

- `ROOT-HANDOFF.md`、`PLAN.md`：范围、各构建阶段和现场接续记录。旧阶段内容以同文件后续明确更正及实际日志为准。
- `password.md`、`settings-authentication.md`、`authenticator.md`、`generator.md`、`wallet-notes.md`、`wallet-notes-remaining.md`：原版符号映射、实现和剩余差距。早期“待实现/待测试”文字不覆盖后续实际构建结论。
- `build-07.txt` 至 `build-13.txt` 及前期 compile/build 日志；`build13-test-results/` 冻结 XML；`build13-ui-failures/` 保存的失败证据。
- `original-source-check.json`；`build12-apk-install.json`；`mumu-recovery-wrong-answer.json`、`mumu-recovery-mismatch.json`；`ui-actions.jsonl`、`ui-assertions.jsonl` 和录屏回执。

这些本地任务文件不是本报告已提交的附件，不把其中可能有合成秘密/完整 UI 内容的临时文件自动纳入仓库。仅提交文本验证说明时仍需排除图片、视频、设计 JSON、APK、私有库和临时运行目录。

## 后续联合验证：build19

2026-11-09 接续验证：build19 的 Android assembleDebug、Desktop 全量测试与 createDistributable 命令成功，耗时 1 分 17 秒；88 个 suite、418 项测试，0 失败、0 错误、0 跳过。冻结 XML 在本地 build19-test-results，精确汇总为 build19-result.json。APK 为 30,599,360 字节，SHA-256 `087a3f86bd48a603d515c63934a4da4e2d136d75de5052642956060867ae89f7`；这是已安装 MuMu 的阶段构建，后续功能迁移仍在进行，不能将它标成全功能最终包。

build13 的四项密码交互失败是双栏同名节点／子编辑器返回按钮定位歧义，旧桌面验收仍查找中文 Auto Lock 标签；修正测试选择器后，这些完整保存／取消／冷读断言均在 build15 和 build19 通过。没有删断言或跳过测试。

导航取消核查保留了两次失败：build13 的固定 110px 手势没有唯一指向第二项；build15 加入可见顺序断言后发现测试取消未发给页面。查看精确 Compose Desktop 1.8.2 字节码确认 enqueueCancel 是空实现，因此不能据此认定生产回滚缺陷。测试通过真实 scene.cancelPointerInput 发送取消，再清理测试驱动状态；navigation18 两项通过（runner 6.423 秒），后续 build19 全量通过。原几何、内存顺序、加密文件原字节和完整冷读断言全部保留，生产导航代码未因这个测试改写。

build14 在系统提交内存紧张时发生 JVM native malloc 失败；navigation17 的 PowerShell 父进程也报告内存不足，均不计通过。build15 使用本次命令范围的 4GiB／2 CPU／SerialGC，418 项中 417 通过；navigation18 与 build19 为增量验证，使用 2GiB／2 CPU／SerialGC。未修改项目或全局 JVM 配置，未终止其他任务的 Java 或虚拟机。原日志与 hs_err_pid300292.log 留存。

Windows 分发目录由 desktop-package-16 重新生成，耗时 28 秒。实际 EXE 以独立数据目录和 384MiB 堆启动，观察到标题为 Monica KMP 的原生窗口；截图为保护中的黑色表面，不算视觉通过。CUA 聚焦动作报 GetCursorPos 拒绝访问（0x80070005），故原生输入、Esc、文件选择等仍未验收。核对 PID／EXE 后正常 CloseMainWindow，未写默认用户库。

MuMu 原实例 0 在中途停止后由本任务重新启动，保留原数据盘和资源配置。已有合成 user10 实际为 managed profile；重启后父用户为 Owner，直接 switch-user 失败，正常 start-user 并以 --user 10 启动应用成功。驱动改为逐次验证 topResumedActivity 的 u10 和目标包，避免仅凭父用户号误判。阶段 APK 安装成功，原恢复后的口令冷开仍显示既有密码。重启时横屏／夜间设置与早前不同，保存现场后暂时固定竖屏／浅色用于对照；这些显示设置需在最终清理时恢复。

Android 实际 MotionEvent.CANCEL 验证有独立回执：长按 Authenticator 拖到 Passwords 后取消，回到列表顶部核对原顺序，并比较加密库原字节相同。第一次尝试回滚后首行滚出可视区，查找失败，未算通过；第二次明确滚回顶部后验证成功。build12 实际释放拖动则已发布 Auth／Pwd 顺序；单页隐藏底栏后仍能从 More Options 打开 Settings 并返回。

## 最终收尾待补

| 项目 | 当前状态 | 主流程后续应补证据 |
|---|---|---|
| build19 | 阶段完整 418/418、0 跳过通过 | 后续新增功能另行构建与回归，保留全部前序失败证据。 |
| 最终 MuMu | 待最终包回归 | 精确 APK 哈希、安装和冷启动、实际操作覆盖列表、已查看画面/动画及未覆盖项。 |
| Windows 原生 | 分发目录构建与独立启动通过；原生输入被系统拒绝 | `createDistributable` 完成记录、启动/进程、独立数据目录、原生输入/窗口/锁定/冷读结果或具体阻塞证据。 |
| 最终 Android 产物 | 待最终 APK | 大小、SHA-256、版本/包名、对应源码与构建；依据会话已有交付授权由主流程决定实际交付，不复用早期包。 |
| 原版保护与现场恢复 | 阶段 6,037 文件差异 0；现场恢复未在本初稿确认 | 最终原版哈希复核、恢复 MuMu 原密度/Owner、仅清理任务拥有测试用户和进程；不删公共设备配置或数据盘。 |
| Git/发布 | 本轮尚未据此报告提交、推送或发布 | 若有后续授权动作，另记准确提交/产物；不把构建成功当作已发布。 |

截至本初稿，已完成的部分具有明确源码映射和分层验证；仍需继续完成上述关键路径与最终平台验收。build13 的测试通过范围不会将整个迁移标记为完成。


## 2026-11-09 设备补验与下一批整合

在已安装的 build19 上完成实际 HOTP 新建、重开及仅修改名称：5 位数字、计数器 9 和显示的验证码保持不变。对应本地截图 110–116；早期将未分组数字作为显示断言的失败保留，最终按真实分组文案验证。笔记全屏进入／退出重新录屏并实际查看中间帧，新版居中切换栏和两侧按钮容器已在 MuMu 观察；未见先前的反向初帧闪回。此结论仅覆盖该过渡的采样。

密码详情实际打开用户名菜单、二维码及 Code 128；截图 124／125 分别由独立 zxingcpp 解码，结果均等于合成用户名。回执为本地 build19-device-field-code-result.json。这是实际画面可解码的证据，不只是渲染函数单元测试。

下一批实现包含 Google Authenticator 单二维码多项审阅／导入、独立账号完整草稿作用域、常用姓名与旅行票完整出示页及持续扫描。跨多个二维码的迁移批次按原版拒绝。交叉审查已修正独立账号确证写入后异常误报导致重复重试，以及密码 OTP 入口误复用批量导入：密码页只回填迁移首项及提示总数，父草稿取消不写入独立验证器。当前构建结果另行追加，不能用 build19 的 418 项覆盖新增实现。

原版源码只读边界复核：初始 6037 文件基线在本次检查有 27 条差异，全部对应原版仓库当前 HEAD f7bc49f29a 的内容（含仅 CRLF 差异）；原仓后续提交包括 75f286b716、e51e25c06d、f7bc49f29a。本任务未写入原版，也没有回退这些外部提交。最新记录 original-source-check-build20.json 替代“当前全体零差异”的旧状态描述，旧核验事实仍保留。


### build20：新增批次首轮结果

联合构建 8 分 25 秒：Android／Desktop 生产与测试编译完成、APK已生成，但全量测试 486 项中 485 通过、1 失败、0 errors、0 skipped，因此整体 FAILED，未进入该轮 createDistributable。101 suites 的原始XML冻结于 build20-test-results，汇总 build20-result.json。失败为 WalletCommonNameInteractionTest 的实际建议点击：建议“Ann A”点击后输入仍“Ann”，focused=false；不是名称源排序失败，也未把测试改成语义直接调用跳过指针。修复和复验结论后补。

Google migration 的 parser6／persistence6／state6／UI5，加密码OTP UI2共25项通过；独立账号策略6／持久化8及真实UI新增3项通过；旅行票专用渲染4／实际页面6、扫描状态3项通过。常用姓名来源4／持久化3／UI5通过，另1项失败保留。

Android-only 相机与相册来源竞态修正发生在 build20 Android 编译之后，所以该轮APK不包含这两行修正，最终包必须重新构建。


### build21：全量复验通过

build21 完成 Android assembleDebug、Desktop 测试与 createDistributable，耗时 6 分 42 秒。101 suites、487 项全部通过，0 failures、0 errors、0 skipped；冻结 build21-test-results 与 build21-result.json。APK 30,686,689 字节，SHA-256 `ab8f2122fc157672893c9237e97f790213df5ca303e1eafe7fc796b2e07e2fb8`，已覆盖安装至 MuMu 合成 profile10。

姓名建议修复保留真实点击与光标末尾断言，增加键盘聚焦建议→Enter选择→焦点回输入框；输入和建议共同参与焦点组，避免失焦先删除点击目标。MuMu 上还实际验证保存姓名模板、父卡片取消后模板仍在，以及输入片段后点建议正确回填。Google双项URI审阅取消前后加密库字节相同；重新确认后提示导入2项。后续设备范围继续追加，不能将全量测试通过等同完整功能或全部原生平台验收。


### build21 后续原生验证和边界

Google 双项导入成功后再次审阅，已有两项默认均不选；冷进程解锁后两项仍在。新建两个独立账号，分别输入用户名、密码和短备注，切换草稿保持隔离，保存后冷进程重开，两项详情仍对应各自内容。原版空白独立账号与选择面板也实际打开并录屏；发现 KMP 的说明行、切换条与选择面板布局尚有差距，因此后续批按原版活跃组件继续修正，不能将独立保存通过等同 UI 等价。

旅行票扫描页实际打开相机并进入系统文件选择器，但 managed profile 的文件选择器未列出本任务准备的合成图片，故有效、无效和不支持格式的真实相册识别仍未通过。创建仅含三张合成图的临时 DocumentsProvider 测试 APK 源码操作被自动审批拒绝（`blocked by policy`，未提供细分理由），操作未执行，也未以另一工具重试。解析器、渲染器和 UI 自动化通过不能抵销这个设备验收缺口。

字体截图172/173不计大字号验证：虽然 profile10 的 font_scale 曾写入1.5，实际 Activity 配置仍为1.0。已恢复 profile10 和核对 Owner 字体均1.0。结束该设备窗口时，只删除自有三条 MediaStore 记录并确认 No result found，移除对应三张临时图；content 辅助进程退出139的原始回执保留，未记为 KMP 崩溃或忽略失败。显示恢复 physical density280、自由旋转、夜间模式，正常关闭本任务启动的 MuMu0，保留合成 profile10 和原数据盘。

Windows build21 分发构建成功，但原生输入和文件选择仍无新的通过结论。下一批图标、独立账号选择面板、验证器手势和照片角色／裁切／质量／拍照尚未运行联合构建，另行记录结果。


### build22/23：新增图标、手势、照片批及失败记录

build22 的 Android APK 和 Desktop 生产代码均编译成功，测试编译因四处 Compose waitUntil 位置参数不匹配失败（5分46秒）。只将这些调用改为命名 timeoutMillis 后，build23 执行111个suite、545个测试结果，13失败、0错误、0跳过（3分52秒）。照片处理类原本6方法因一个非void测试方法整体初始化失败，仅计1个初始化失败；不能将其另外5方法算作跳过或通过。

13失败包括5项真实手势交互、照片类初始化/非法笔记草稿key/重复百分号3项、3项图标页面节点查询超时、1项品牌优先级预期、1项独立账号固定面板行滚动定位。失败XML完整冻结build23-test-results；新图标库1078张资源/Unicode Emoji和附件排序持久化等通过结果不抵销失败项。

手势分析发现并修正生产缺陷：已消费的取消up不能按松手提交；禁用左滑仍应消费已识别横向手势，避免穿透成为点击；选择模式下应取消卡片长按回调以允许排序处理。测试增加每次拖动必须先观察真实预览顺序，保留全部取消/文件字节/失败/冷读断言。图标和独立面板测试修正合并语义与固定行定位；品牌算法按原版原token先于别名，完整库x优先，另测twitter-only回退。照片测试保留像素/owner断言，修合法草稿key、JUnit Unit返回；五语言质量文案改为CMP适用的单百分号。build24定向回归进行中，不先宣称修复通过。

build23 APK为35,692,053字节，SHA256 `80ed10753f938de379a69ccf03b32b4d511085b81fb23f7671c19758f0e14d4d`。在MuMu合成profile10实际打开银行卡双面照片页，经系统Camera2拍照、Done返回裁切，跳过裁切进入质量确认，再取消返回裁切、继续取消回到照片页。质量确认时该次原始缓存文件已清理，目录为空。只使用虚拟相机的灰色画面；未点击最终Import/父Save，不据此宣称真实照片持久化、物理相机或进程死亡恢复通过。该包仍显示已记录的80%%错误，修正需下一包原生复验。显示设置恢复后正常停止本任务启动的MuMu0，合成库保留。


### build24/25：修复后定向及全量通过

build24的11类定向回归76项全部通过，0错误/失败/跳过，耗时4分8秒，冻结build24-test-results；此前初始化失败的照片处理6方法这次实际全部执行通过，包括WebP4096→2048的像素与截断拒绝。三处手势真实缺陷的修复通过实际pointer取消、禁用左滑、拖动预览/失败/冷读断言。

相同1665个源码/资源/构建文件哈希冻结后，build25联合Android assembleDebug、Desktop全量测试、createDistributable成功，耗时3分38秒。111 suites、550项全部通过，0失败、0错误、0跳过；build25-test-results与build25-result.json完整保存。APK37,353,100字节，SHA256 `972dec422cd1ed10a7822a70df749e887502722951f46759a015584be7377bfb`。Windows分发目录重新生成，但原生输入限制没有因此消失。新包原生逐页复验另行追加，不能把单元/UI测试推定为所有设备、页面和原版行为等价。


### build25 原生后续

独立账号空白B与选择面板均按相同屏幕设置截图并与原版167/168对照，录屏联系表已查看：分组、共同信息、2/2切换条及选中项删除布局吻合，少量图标与间距继续按源码调整。图标库实际搜索github并选择成功，父取消未保存。验证器实际右滑选择、全选后清空保持0选择、系统Back退出，以及输入CANCEL后未选中均观察；批量操作父按钮实际enabled=false，初次错误读取内部图标enabled=true的驱动断言失败保留。

真实系统相机流程这次完成Import、父Save，随后force-stop/relaunch重新解锁，银行卡详情仍显示Front photo及所拍虚拟灰图。实际Activity字体配置1.5经dumpsys断言和记录后，照片按钮纵向排列、页面可滚动，截图已查看；随后恢复Owner和profile字体1.0。对照原版照片页发现图库glyph、按钮颜色/边框和空态透明度仍有差异，继续修正，不能宣布所有视觉一致。原版仅在合成profile浏览并取消，无保存或源码修改。结束时恢复density280/自由旋转/夜间并停止本任务MuMu实例。

build26另以真实加密文件测试复现本地Steam重复导入3项预期失败（44秒），完整XML保留。该新增测试尚未对应修复，不能计入build25的550项通过。后续Steam可靠性和内嵌资产/钱包编辑器仍在实施。


### build27/28：Steam 导入与内嵌资产定向回归

build27 在 Desktop 生产编译阶段失败（1分14秒），原因是缺少 PreparedLocalWalletCopy 导入与 Material3 实验 API opt-in，没有执行测试；日志和失败回执保留。修正两处后，build28 完成生产及测试编译，15 suites、112项中111通过、1失败，0错误/跳过（3分31秒），完整 XML 和1673文件源码清单冻结。

通过范围包括内嵌本地内容复制19项、完整钱包草稿编辑器5项，以及照片、独立笔记和密码回归。覆盖独立附件ID/父归属、照片/卡面/内联引用、原库及来源保留、取消和失败清理、旧损坏metadata仅改标题仍保留、新改内容严格核验、非本地来源拒绝。组件提取通过不等于已经完成密码页面的实际接线，当时完整子编辑器尚未接入。

唯一失败是 Steam 附件夹具在第二次导入前把存储返回的相对文件名当作进程工作目录路径读取，因而报 FileNotFoundException。改用实际 ID-based blob storage 读取密文，保留前后密文字节、完整元数据、未知JSON和冷开解密断言。该修正尚待下一次构建；不能把 build28 记为全绿。原三项Steam红测在build28均通过。

后续批已拆分完整钱包/笔记UI与独立保存生命周期，正在实际接入密码父页面，并补Steam详情反馈、备注取消/失败、仅密钥稳定导入及当前页动效。新增实现仍待统一编译、全量测试与设备验证。

### 原版内嵌流程设备核对（build28 后只读参考）

MuMu实例0、合成profile10实测：Payment Information直接打开完整Bank Card，首行Copy card、Favorite、真实大卡面，空号码也可子确认返回父页面。Copy card面板含品牌、银行/持卡人摘要、尾四位、来源和Results；源码进一步确认搜索只匹配标题、来源名、银行名和尾四位，持卡人只用于显示。

Notes入口先出现短备注及Add/Copy note中间页，Add才打开完整New Note。全屏系统Back仅退回普通编辑页并保留内容；再次全屏Save回Notes中间页，出现独立副本预览。随后中间页和父页均返回取消，密码/笔记列表只显示既有合成记录。未保存原版父记录；这只是UI列表观察，不作原库密文字节证明。截图213–230只留忽略目录，217/218/223等关键画面已实际查看。

空银行卡子确认后曾出现原版空白表面（220/221），Back回到列表；近期日志未见应用fatal，原因未确认，不把它列为需要复现的交互。正常恢复density280、自由旋转、夜间模式，核对Owner与profile字体1.0，并关闭本任务启动的MuMu0，保留数据。原版6037文件再次核验，27条基线差异仍全部对应原仓HEAD f7bc49f29a（或仅换行），本任务无原版写入。


### build29/30：完整子编辑器编译与回归失败

build29分别完成Android和Desktop生产编译（3分58秒），1561生产文件哈希未变；未执行测试或生成APK。随后build30联合构建生成Android APK，但在Desktop全量测试失败，未执行Windows分发打包：123 suites、631项中623通过、8失败、0错误/跳过，耗时3分35秒。完整XML、1689源码哈希和五份精确失败时源码均保留。APK38,413,822字节，SHA256 `9c35969e6754c7f0e693b73ce8f9828bac6838393a08c843716f95d152badf17`，尚未安装或作为通过包交付。

Steam导入19项及新增UI/state12项均通过，包括此前附件路径夹具修正。新增钱包实际UI两项被父/子同名Add content、Attachments造成歧义，已限制匹配在子编辑器内，保留唯一性与后续完整断言。附件取消测试等待超时，轮询时读取所有blob内容可能在Windows阻碍删除；同JDK17.0.1自有探针确认开放FileInputStream时删除报FileSystemException、关闭后成功，但历史测试未记录具体删除异常，仍仅列为疑似原因。等待改为只枚举文件名，结束后完整集合/字节/冷读断言保留。

四个原已通过的独立笔记/照片Back持久草稿回归失败，是提取后的真实行为退化：跨Composable传局部函数引用的相等性可保留旧捕获，导致Back读取初始草稿和“未修改”状态。字节码核对后，Back/Save改为调用时构造当前snapshot并读取最新发布基线，组件边界用显式lambda。原四项测试一字未改，待build31定向复验。另一个新笔记删除附件测试在点击Remove后找不到Add attachment，可能由浮动Save遮挡；调整滚动使两个动作均可见，并增加子页仍打开/尚未确认断言，不把未观察到的遮挡猜测写成已证根因。

### build31：笔记生命周期和内嵌编辑定向通过

build31完成8类61项定向回归，0失败、错误、跳过，耗时3分39秒。包括上述四项未修改的旧笔记/照片测试、完整内嵌钱包编辑、取消后的文件集合和字节核验、父保存冷读、笔记全屏动效帧与锁定生命周期。XML与1689文件源码哈希冻结保存；此前build30失败不改写为成功。build31只执行Desktop测试，未重新打包Android，结果文件中APK哈希仍属于build30。相同源码随后进入build32完整APK、全部Desktop测试及Windows分发构建；原生系统返回和多层取消仍需MuMu实测。

### build32/33：全量失败保留与修正后通过

build32完整回归123 suites、631项630通过1失败，0错误/跳过，耗时4分33秒。失败是旧复制取消测试在轮询时读取全部blob内容，等待文件清理超时；没有删除异常证据，不把文件句柄竞争称为已证唯一根因。冻结失败XML和源文件后，仅将该测试的两处轮询改为文件名枚举，增加父页已关闭断言，保留原15秒、最终全部文件字节、库字节和原来源冷读检查。生产代码未因本次测试失败改变。

build33联合构建成功，耗时2分34秒，123 suites、631项全部通过，0失败/错误/跳过。Android APK为38,413,208字节，SHA256 `070c52cb0cf5d821e406e916f6b7182c84d8fb095d67bc054d1392cbd3ac6172`；Windows分发已重建，原生输入限制仍保留。1689源码文件冻结校验，XML完整保留。原版6037基线检查仍为27差异，全部对应当前原仓HEAD或换行，本任务未写原版。

### build33 MuMu 内嵌编辑器原生路径

复用MuMu0合成profile10，安装确切build33 APK。Payment直接完整银行卡编辑页、Copy card列表和原版217/218对照；复制后子确认只回父草稿，未写加密库；改子卡标题后Back取消、再次进入仍保留已确认的父草稿。Notes中间页→Add→输入→全屏→系统Back只退全屏并保留文本；再全屏Save回中间页。父取消回4项前的3项列表，库与全部附件SHA256和字节数均与操作前一致（build33-native-cancel-result.json）。

另建合成Native Embedded Saved，复制既有Migration Card和其虚拟相机灰图，创建Saved child note，父Save后force-stop/relaunch，PID2319变为新进程；重新解锁、父编辑重开卡片保留原字段，Photos显示原灰图，点击已有笔记预览读回标题与正文。初次照片控件期望标签不匹配、初次误点Add创建新笔记的驱动断言失败均保留，随后按实际标签和已有预览重试通过，没有把这两次驱动错误写成产品故障。截图236/原版217及243–246联系表、250照片已实际查看。

发现KMP全屏子Dialog状态栏为灰底白字，原版为浅底深字；后续改为平台全屏窗口属性，尚未在build33包内。详情仍字段/文件名，下一批卡面堆叠/笔记完整预览另行验收。显示恢复density280、自由旋转、夜间，Owner/profile字体均1.0，正常停止任务启动的MuMu0/PID297116，保留合成数据。Windows原生输入、旅行票系统相册及全部本地页面仍未通过完整验收。

### build34/35：详情与 Steam 列表批，失败待修复

build34的Android/Desktop生产代码编译成功并生成APK，测试编译因新投影测试三处VaultAttachment缺必填时间参数失败，5分32秒；未执行测试，未复制旧测试XML冒充该批结果。仅补三处创建/更新时间后，build35运行130 suites、669项，658通过、11失败、0错误/跳过，耗时3分5秒，XML与1708文件源清单冻结。普通附件资产预览、所有父内容顺序及系统端完整等价不在本次结论内。

新内嵌详情14项全部通过：实际密码页单卡/三卡堆叠/照片/导出/返回、父对象和加密资产不变、父切换/锁定/迟到读取、精确revision与metadata和明文SHA核验。Steam列表7项实际UI全部通过，含查询/分类/选择底栏、移动取消/失败重试、实际拖动预览和取消、隐藏槽位/其他来源保留与详情返回滚动。

11失败包括：新Steam存储夹具漏NOTE payload导致6项在准备阶段失败；新Note详情两图片超时与只读复选框缺Toggleable语义3项；旧密码测试仍在父页寻找已迁入卡面详情的CVV；导出异常测试将协程恢复堆栈后的IOException当作相同对象。分别补合法NOTE夹具、按真实新路径保留字段全操作和冷读断言、检查异常类型/消息/原始cause链。只读Checkbox补Role/ToggleableState/Disabled但仍无点击写回调；图片暂未判定根因，加入读取和语义树诊断，等待build36定向测试。七行代码块夹具修正为实际可折叠长度，保留展开/完整复制断言。

Android共享导出改为ActivityResult只传目标URI、元数据；实际写入在调用者结构化IO内完成write/flush/close后，调用者才能清除源字节。build35中确定性“写中取消不会提前擦源”和“取消前不打开目标”两项通过，异常身份断言待上述修正。已开始的阻塞provider写可完成，不承诺撤销或原子回滚；系统文件选择器和实际provider仍需新包设备验证。更细审计确认Local内嵌附件走AttachmentsDetailSection的预览分支，Native仅保存分支不代表本轮Local，后续普通附件预览缺口保留。

### build36/37：定向通过，完整批图片等待再次失败

build36定向7 suites、47项全部通过，0错误/失败/跳过，耗时4分4秒。包含新Note7项、Steam列表UI/存储、导出写入3项、旧密码字段完整菜单与新内嵌详情。图片生产逻辑在这次没有修正，仅加了解析、读取和失败语义树诊断；两项图片成功不能证明build35超时已解决。

相同源码build37联合Android/Desktop测试运行130 suites、669项668通过1失败，耗时4分45秒。唯一失败再次为Note父切换测试在首次图片显示前超时（15秒），尚未执行父切换。新诊断记录读取一次、失败标记0，语义树仍为图片占位文字，缺少实际bitmap。完整XML/源码/失败时四份关键文件和诊断文本保留。先前修正的全部其他失败本批通过；Windows分发被测试失败阻止。

当前沿读取、解码、状态发布和Markdown重组四个边界临时记录，专门复现这项问题。未把原因猜测写成已解决，未延长等待或删除图片像素/关闭/父切换断言。诊断代码不作为交付版本，须移除后完成回归与原生验收。

### build38–40：笔记图片发布问题复现与单点修正

build38临时日志诊断的NoteDetail 7项通过（2分24秒），但仅凭一次通过不认定修复。build39使用同一加密夹具和完整父切换UI流程重复20次，第2次在首次显示图片阶段失败，15秒超时（整批1分12秒）。日志顺序为UI读取空bitmap→解码成功→发布完成→effect完成，随后没有第二次UI读取；无读取异常、取消或失败标记。完整XML、语义树、源码哈希保留，构建期间源码未变。

最小生产修正将rememberNoteImagePreviews返回的可变SnapshotStateMap改为toMap()不可变版本视图，使宿主在Scaffold延迟内容之前订阅图片发布，给子组件提供对应版本。没有改变解码器、附件来源、锁代、父范围或明文清零。build40只包含这一生产变化，原NoteDetail 7项和20轮重复诊断全部通过（共8项、2 suites、0失败/错误/跳过，2分19秒）。这证明复现路径得到修正，不泛化为所有Compose实现的根因结论。

随后移除临时日志和重复诊断类，将20轮完整流程纳入原父切换回归方法；仍保持每轮新加密fixture、原15秒及全部UI/父范围/冷库断言。无诊断的完整构建和MuMu新包验收仍待执行。

### build41：无诊断完整构建通过

build41完成Android APK、全部Desktop测试及Windows分发，耗时12分58秒。130 suites、669项全部通过，0失败/错误/跳过；原Note父切换方法实际含20轮全新加密夹具和真实UI流程。1708文件源码清单前后无变化，临时日志和独立诊断类均已移除。APK 38,455,602字节，SHA256 `742f145dda7a27912a9f4a8886d726dc4cc1e7fa4e2084ddb0ce7ef16ada7a87`。完整XML和失败历史均保留。

原版6037文件复核仍有27条相对最初基线的差异，全部对应原仓当前HEAD f7bc49f29a或换行；本任务未写原版。MuMu新包验收已开始，尚不能将全量Desktop通过当作Android或Windows原生完整验收。

### build41 MuMu：内嵌详情、堆叠和本地Steam

复用MuMu0/profile10，精确安装build41 APK，既有4项列表保留。内嵌卡面→完整字段→照片放大→系统Back回卡片→Back回父，已有内嵌Note显示标题/正文且无独立Edit/Save/Delete，Back回父均通过。截图258/260/263已实际查看，发现浅色全屏Dialog状态栏仍为白字，照片Close为深色难辨；不得将此前decorFitsSystemWindows修改称为视觉修复完成。后续提取FullScreenDialog在子窗口内部设置系统栏，DialogWindowProvider优先、暗图按钮白色，等待新包复验。

添加合成证件、子Confirm后父Back取消，完整加密库和两份附件哈希/字节集合不变（build41-document-parent-cancel.json）。随后保存Native Identity Saved到既有Native Embedded Saved：父详情2 cards、展开、上下浏览第二张、两类详情进入/返回、收拢保留当前卡均通过。展开/收拢录屏联系表已实际查看。冷进程PID7559重新解锁后两卡及内嵌证件仍在。所有图片仅为既有虚拟相机灰色合成数据，不代表真实照片画质验证。

通过真实设置启用Steam。key-only合成账号导入两次只出现一个账号；备注取消库字节一致，保存后冷进程保留；无结果/账号查询、打开详情清空查询、右滑选择、移动取消保留选择、系统Back退出选择通过。尚无自定义分类，分类菜单只确认All，不宣称设备分类移动完成；无意图删除。初次长按只有重排没有选择，不计为成功，后以真实右滑验证。发现缺ID展示内部monica-missing-steamid值，下一批按原版账户/身份规则修正。

导出maFile确认后正确进入Android DocumentsUI，Downloads、内部SM-A536E及MuMu Shared Files三个现有根SAVE按钮均enabled=false；未写出文件，系统Back返回原详情且没有成功提示。实际系统provider写入未通过，不以共享写入单元测试替代。此前临时DocumentsProvider测试APK创建被自动审批以blocked by policy拒绝，未重试/绕过。初次早期断言错误大小写、占位文本、查询未挂在EditText下、保存按钮点击后仍在DocumentsUI及冷启动立即pidof未就绪均保留，后按新层级和实际标签检查；不记为产品修复。

MuMu density恢复280、rotation free、night yes，Owner/profile字体1.0；正常关闭本任务启动的实例0/PID300632，保留profile10与合成数据。未写原版；截图256–310及两段录屏均仅本地design目录。Windows原生交互与Android外部provider实际写入仍有验证限制。

### build42：新详情、顺序与普通附件的定向验证

新增本地 Steam 详情字段/身份换算/条件绑定、父详情按保存 token 穿插内容、图片/文本/PDF 普通附件预览与外部打开。PDFBox 仅用于桌面，Android 使用 PdfRenderer；临时外开文件通过只读 URI 或桌面查看程序提供，返回、锁定、期限和退出时清理。桌面明确拒绝程序/脚本/快捷方式及未知扩展，不因伪造 MIME 进入系统执行；Windows 查看器仍持有文件时删除可能失败，下一次创建重试，不承诺收回外部程序已取得的副本。

build42 为 Desktop 定向测试，不更新 Android APK 或 Windows 分发。编译通过，8分37秒，13 suites / 77项，72通过、5失败，0错误/跳过；1746源文件构建前后哈希一致。完整 XML、失败时源码和结果冻结，输出 APK 仍属于 build41。新 saved attachment scope 5项、external gateway 7项、真实PDF/图片renderer 3项，以及旧Note详情8项均通过。失败为通用预览3项显示/错误等待超时、Steam重新解锁后入口等待1项、内容顺序用例1项点击目标缺失，正在逐项诊断，尚未判定全部根因。不会用延长等待或移除断言替代修复。

只读对照还确认普通附件入口尚未复刻原版横向卡片轮播；非主账号入口需要明确导航记录与共享内容归属，原版部分绑定/编辑路径本身混用ID。此两项另行迁移，不将预览可用和顺序投影通过描述为整页等价。MuMu未启动，原版代码保持只读，无提交、推送、发布。

### build43：确认附件预览界面未接收已完成结果

build43仅重跑三类17项，15通过、2失败，6分41秒；1746文件哈希未变，失败XML与诊断源码保留，APK仍build41。Steam详情8项及父顺序3项全通过。前者是隔离测试宿主绕过真实目的页导航，现先断言重新挂载的详情掩码/身份弹窗撤销，再执行实际selectDestination(STEAM)返回列表；后者精确点击包含标题的外层Card，保留分区/标题/唯一性和全部保存/冷读断言，均未修改生产逻辑或等待时间。

附件日志明确：PDF读取890字节、current=true并发布Pdf后，Dialog仅观察到Loading，未进入任何PDF页面渲染；文本读取18字节、发布Text后，Dialog亦停留Loading。损坏PDF错误提示本轮刷新并通过，切换owner可触发刷新，不能把其偶发通过当成根因消失。下一步仅让宿主先读取preview的不可变当前值并传入Dialog，保持原测试/时限/解析/权限边界，用build44验证后再移除诊断。

另用旧build41检查MuMu合成profile10：primary存储已挂载且内容查询正常，但DocumentsUI仍空、保存禁用；日志1600行样本中1598行为找不到MuMuShared root。未清系统数据或修改应用导出逻辑，仍不计系统provider写入通过。只停止该profile文件选择器进程后重开读取仍空，shell查询打印目录后异常退出不算应用崩溃。MuMu0已正常停止，配置、合成数据保留。用户撤回误发的其他会话资源请求，未交接资源或发送消息。

### build44：预览结果发布修复通过

仅在Dialog边界前读取当前preview值、再传给弹窗，未改变读取/解码/权限/测试时限。build44三类17项全部通过（2分22秒）：通用预览6项、真实PDF及图片renderer3项、原Note详情8项，0失败/错误/跳过；1746源码哈希一致。日志证实PDF进入真实页面渲染与翻页，文本和图片显示正常；旧build42/43失败保留。随后移除全部临时生产/测试DEBUG，保留合成fixture失败时的语义树诊断；相同断言进入build45完整Android APK、Desktop全量测试及Windows分发构建。本阶段仍无新APK设备验收。


### build45：全量通过与 2026-11-11 MuMu 验收

联合构建成功，13分23秒；139 suites / 717项全部通过，0失败/错误/跳过，1746来源文件哈希一致。Android APK为36,089,872字节，SHA256 `8bd301a1aac716f78ac75a994ff1cbc3317e6d238e89e3496bc72474e209813b`，含arm64-v8a/armeabi-v7a/x86/x86_64；Windows分发重新生成。此前失败及诊断源码保留，不用这次通过覆盖历史结果。用户此前明确要求APK，已另存相同字节的build45可试用包至忽略的build/deliverables，未发布或提交。

中断后确认已安装APK与上述哈希相同，合成profile10库与本任务准备副本相同。夹具通过实际JVM service在只读输入的副本中新增一个password及TXT/PNG/PDF三附件；原4个password、6个secure item和2个旧加密附件的模型及字节核验保留，新3文件冷读精确匹配。旧库tar及设备pre-preview45副本保留。此夹具不算原生添加附件通过。首次seed脚本shell引号错误被输出哈希拒绝，原库及原2附件未变；改直接cp后成功并核验，再次接管验证seed回执及设备精确哈希。

MuMu0/API35/x86_64、仅合成profile10：实际TXT多行显示、PNG左右红蓝像素、PDF第一页红色→Next第二页蓝色→Previous红色，1/2与2/2边界；Close与系统Back回原详情。保存选择器打开，取消仍在图片预览，未宣称provider写入。外部Open实际启动同profile系统Gallery并显示正确红蓝图，系统Back回父详情，external-attachments临时content.png/lease.lock目录移除。PDF具名临时目录为空，五个附件blob哈希全部不变，预览操作后的vault SHA与夹具基线相同。screenshots313/315/316/318联系表及321系统Gallery实际查看。

既有Native Embedded Saved进入双卡stack、完整银行卡字段与灰色合成照片；浅色全屏详情状态栏深字，暗照片Close白色且实际点击返回Card Details成功（325–327实际查看）。第一次点击尚在屏幕底部的Front photo后期待Close未找到，随后依据新UI树定位可点击父容器成功；连续快速Back驱动曾仍停在父详情，改逐步检查后继续，未据此声称产品故障。该MuMu正常状态栏未遮挡Close，不泛化所有刘海/OEM。

Steam缺失ID显示解释，不再显示内部monica-missing-steamid值。实际Set login→取消后库字节不变；选择Migration Example成功，用户名和默认8位掩码正确，Show后显示合成密码；force-stop重新启动的新PID再次解锁，绑定保留、密码恢复掩码。实际Clear解绑回Set login。进入/返回录屏联系表均已实际查看。此次没有新增有效SteamID夹具的原生身份格式/网站跳转，也未原生注入写入失败，相关结论仍限Desktop测试。

恢复自由旋转和night yes，current user0，正常关闭本任务启动的MuMu0/PID9532，保留全部用户及测试数据。不停止无关Java或更改他人资源owner；此前Android工具链协调请求已过期，资源文件显示其窗口已释放，未用旧消息再次调度对方。Windows原生输入验收、系统provider实际保存、普通附件轮播及非主账号共享内容仍有单列工作，未声称整体迁移完成。全部截图/视频仅留忽略design目录，未写原版源码、提交、推送或发布。


### 2026-11-11：附件轮播与多账号内容归属迁移

新增可编辑本地Canvas四个状态：次账号详情、附件浏览、预览返回和项目编辑；实际查看单页渲染并点击连接。草图JSON/完整链接/截图仅在忽略design目录。原版6309文件新基线已记录，HEAD273b2ccf来自其他原版任务，本任务仍只读。

原版轮播使用公开currentItem。精确CMP1.8.2源码没有此接口，最大可见宽度在拖动中切换的时刻与Pager不同，宽屏首尾也不等价。因此采用官方CMP1.9.1（Material3 Desktop1.9.0、Android1.4.0；Compose Android1.9.3），保留Kotlin2.1.20/AGP8.7.3/compileSdk35。桌面依赖解析1m22、Android解析28s、AAR metadata27s通过；该升级涉及runtime/foundation/UI/Skiko/lifecycle，不能称仅改一个组件。

共享轮播保留216dp高/260dp首选/8dp间隔/48–72dp小卡/28dp裁剪，计数与文件名置于mask外。图片仅从精确owner读取LOCAL+DOWNLOADED内容，32MiB/64M源像素边界与取消清零保留，缩略图驻留最大768px。卡面/照片与软删除附件不混入普通列表；详情点卡预览，添加/删除保留编辑器。本地来源标签使用现有翻译资源，中文为“本地”，是对原版硬编码Local的本地化差异。宽屏多focal末端遵循官方currentItem，不强行把计数设为最后一项；测试另核最后tile可见且可点击。

多账号详情分离导航记录与共享内容owner；标题/历史等导航语义保留原入口，共享字段/普通及内嵌附件/笔记操作核对同源完整项目成员及锁代。共享编辑不将主账号内容复制覆盖其他账号私有字段，即使旧值相同也保留原始值、空白、重复网址和独立附件。未知/矛盾metadata不推测共享owner、不开放共享编辑，但允许精确读取当前行已有附件；无依据的wallet-前缀不用于只读隐藏，原保守删除保护另行保留。

build46主Desktop编译通过，新增测试7处waitUntil位置参数在新API下类型不符，测试编译失败2m40；没有执行测试，旧XML不得记为本轮。仅改具名timeoutMillis，原15秒与断言不变。1754源码哈希一致，失败源码和日志保留。

build47定向13 suites/85项，78过7失败，1m29，源码1754哈希一致；APK仍build45。轮播7、standalone钱包3、Note8及通用预览6通过。4个新owner用例未找到实际More Options菜单（测试使用小写options）；2个embedded用例对内层横向轮播performScrollTo没有把外层详情滚入视口，预览尚未打开；旧坏metadata顺序用例发现普通wallet-ID附件因保守分类而被隐藏。对应分别修精确真实菜单/Timeline入口、明确外层track和tile可见后真实点击，以及只读预览分类，保留旧删除保护、时限和全部数据断言。完整失败XML和源码保留，build48重跑中，尚不宣称新APK/原生验收通过。

本机合成profile10快照在独立副本中通过冻结build45 service新增P/S/同标题异项目decoy和4个附件，S有同名异字节私有附件及历史入口。原5password/6secure items/5blob及全部其他模型、原密文和冷读明文哈希保留；原输入未变。这只是测试数据准备，不是新owner行为或原生Add验证。MuMu0 PID35096仅为快照启动后已正常停止，尚未seed新夹具；原用户0/10及数据保留。

### build48/49：附件轮播与共享内容完整构建

build48定向14 suites / 91项全部通过，2分38秒；build49完整Android APK、Desktop测试及Windows分发联合成功，6分10秒，144 suites / 747项，0失败、错误、跳过。两批1754份源码一致，验收结束时仍逐份匹配build49冻结哈希；独立子代理复核XML、91项包含关系及历史失败快照。build46未执行测试、build47的7项失败和对应源码继续保留，没有删除断言或延长时限。build49 APK为37,150,398字节，SHA256 `449aad1e9b628f5284d2a223ec44af3c10644b4ccfa3b02185645265aae17efc`，四ABI，Debug 0.1.0/code1。本轮没有再次修改生产源码或重复完整构建。

### build49 MuMu：次账号入口、轮播、编辑和冷读

复用MuMu0/API35/x86_64与本任务合成managed profile10，仅安装精确build49包；新owner夹具已seed一次，保留设备pre-owner库和主机原始tar，不得再次seed。真实列表More Options→Timeline→S的Password History进入详情，顶栏保留S入口，共享正文与三附件来自P；同标题异项目decoy没有参与。从S打开TXT显示P内容，未误读S同名异字节附件；PNG红蓝像素及PDF红色第一页、蓝色第二页、页码/边界按钮、Close和系统Back均通过。截图342/347/350和拖动344、返回348录屏联系表已查看。首次长横滑实际停在3/3，固定期望2/3的驱动断言失败保留；录屏中间帧确实出现2/3及相应文件名，后按实际3/3逐项点击，不将这次断言误记为产品缺陷或成功。

S→Edit读取P共享内容；修改标题后Back取消，加密库及全部9个blob与seed基线逐字节一致。随后真实Custom fields面板修改Shared marker为PRIMARY NATIVE EDITED，Confirm回编辑器、主Save后回详情。force-stop、独立只读快照及重新启动解锁后，通过Timeline再次进入该历史记录，字段和3附件保留。首次立即启动后的前台断言过早失败，等待实际Activity出现后重新观察；旧PID未写入回执，不声称已记录成对PID。冷启动流程、当前新PID和独立快照均已留证。

冷读比较最初2次失败保留：手写fixture的credential系统字段位于普通字段之前且显式带空note，现有rows/put保存规则将它移到字段末尾并省略空note。只读诊断及独立子代理确认这两个精确差异；比较器仅接受这两项规范化，其余credential属性及未知JSON成员、普通字段顺序/属性、S私有值/网址/备注/历史/同名附件仍严格比较。run03通过后run04进一步增加P完整模型及编辑字段完整属性比较，也通过。共享title/category/favorite与更新时间按项目保存规则允许更新；不是宣称S模型或metadata原字节不变。其他记录与非密码模型、全部9个加密附件及原附件明文字节均保持；比较前后输入目录哈希不变。

升级Compose后的代表路径也已实际检查：已有双卡堆叠→银行卡完整字段→合成灰色照片→白色Close返回→Back回堆叠→回父详情；内嵌笔记显示正文且没有独立Edit/Save/Delete；本地Steam列表→详情→返回。367/369/373截图实际查看，银行卡浅色系统栏与照片关闭按钮正常。只是合成照片和代表页面，不能推广到全部页面、所有主题/字号/OEM；最后上述只读操作后库及9个blob仍与编辑后快照相同。

Windows新分发使用独立合成目录启动，进程31472创建Monica KMP窗口并响应，未访问默认用户库。CUA截图全黑、Tab输入报GetCursorPos拒绝访问0x80070005，故不计Windows原生视觉/输入验收成功；已正常CloseMainWindow退出，没有用其他输入注入绕过。Desktop自动化747项通过不替代Windows原生验收。

当前仍未完成整体逐页1:1迁移；Bitwarden/KeePass继续排除，系统DocumentsUI实际写出仍未验证（此前三个根SAVE禁用），本轮预置附件不算原生Add附件通过。所有图片/视频和Canvas仅在忽略design目录；源码及结果正文不引用本地图片。原版新基线6309文件全部哈希相同，未写原版代码、提交、推送或发布。

验收结束恢复density280、自由旋转、night yes及原字体，当前user0；MuMuManager确认本任务启动的PID52468实例已停止，0/10及库、附件、备份和原配置保留。Windows自有进程已正常退出，仅更新本任务资源项为释放。按用户既有APK试用要求，精确复制并核对build49 APK至本地忽略的build/deliverables/Monica-KMP-migration-build49.apk，哈希与构建输出一致；没有提交、推送或发布。详细回执在任务目录build49-native-result.json、build49-native-cleanup.json、build49-delivery.json。
