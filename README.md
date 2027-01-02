# Monica KMP

[桌面扩展开发与示例](pluginRuntime/README.md)涵盖 JSON 卡包模板、Lua 5.4 和 Luau 脚本的安装、权限与运行限制。

[桌面客户端访问](docs/desktop-cli-mcp.md)：在「设置 → 客户端访问」连接仓库、分发模型代理配置或授权密码库访问。

Monica KMP 是 Monica 的 Kotlin Multiplatform 客户端，优先开发桌面工作流。Windows 与 Linux 已有分发验证记录，macOS 适配仍待实机验收。移动产品走原生开发，仓库保留现有 KMP Android 目标。功能优先级和分平台验收见[桌面与 MDBX-3 计划](plans/desktop-mdbx3.md)。

KMP 主保险库首次成功解锁旧库时会自动升级为本地 V3，使用 Argon2id v1.3（32 MiB、3 次、单通道）和 HKDF-SHA256 保护 AES-256-GCM 数据密钥。旧版 KMP 无法直接打开升级后的本地文件。跨版本交换请使用兼容备份或同步功能，KMP 整库备份和 WebDAV 快照沿用 V1/V2 的 PBKDF2 保护。在设置的密保问题页面可启用随机恢复密钥，确认后替换本机密保问题。请离线保管密钥，恢复跨设备备份仍需导出时的密码。

桌面端使用 [MDBX-3 原生引擎](mdbxNative/README.md)。解锁 MDBX 库后，可以在“更多”中配置 WebDAV、手动同步或解绑。遇到上传结果待确认、冲突或附件缺块时，打开“WebDAV · 同步”，核对当前库、账号和远端路径，选择“只读核对远端文件”。复核只检查已生效的绑定。确认可继续后，选择“立即同步”应用增量或补齐附件。解绑会保留本地库、远端文件和账号。跨设备与升级验证范围见 [MDBX-3 验收记录](docs/verification/kmp-mdbx3-acceptance-20261217.md)。

在桌面托盘选择“搜索已连接的保险库”可唤回主窗口。Windows 默认快捷键为 `Ctrl+Alt+K`，可在搜索窗内修改。可按来源筛选，输入关键词后用 ↑↓ 选择条目，Enter 打开，Esc 返回。锁定时先解锁，切出应用后搜索结果清空。全局填充保留独立的快捷键。

打开本地 MDBX 旧库时，先核对格式和原件路径，勾选升级独立副本，再用原解锁方式认证。新库位于原件旁的 `monica-upgrade-*` 目录中，文件名以 `-MDBX-3.mdbx` 结尾。工作区只登记重开成功的新库，同步目标需单独配置。回退时使用升级前原件，连同原有附件目录一起保留。

## 当前状态

2026-11-25 修复 Windows 关闭到托盘后默认激活无法恢复主窗口：恢复同步 Compose 与原生窗口状态并保留最大化、模态确认与截图保护。55 项相关桌面回归、20 次生产托盘 listener 恢复和 8 次直接 EXE 最小化／恢复通过，Windows 分发包已更新；黑缩略图可能由截图保护产生，重复启动唤回与通用渲染卡死未在本次解决。见 [Windows 窗口恢复验证](docs/verification/windows-window-restore-20261125.md)。

2026-11-24 增加 Linux 与 macOS 桌面适配：共享 Compose UI 与本地加密库沿用现有实现，MDBX 根据宿主构建并校验 `.so`／`.dylib`，浏览器 v2 使用 jpackage 生成的 Unix 原生 stdio 入口。Linux 使用 Secret Service（`secret-tool`），macOS 使用原生 Keychain API 保存浏览器连接材料；provider 不可用时不会退回明文文件。Linux 已完成分发包、合成库冷恢复与相关回归；全量回归和原生退出仍有遗留问题，实测范围见 [Unix 桌面验证](docs/verification/kmp-unix-desktop-20261124.md)。macOS 按用户要求未构建或运行测试，ARM64 也未实测。

2026-11-24 当前源码包含单篇笔记编辑／阅读／源码预览工作台、M3E 分组工具与大字号适配，以及 Windows 全局填充选择器和资源预算修复。同一篇笔记支持左右或上下源码预览分屏。最终笔记改动的 70 项相关桌面测试、Windows 分发打包和 Android 共享编译通过；这不是全项目或完整原生平台验收。见 [笔记 M3E 验证](docs/verification/kmp-note-m3e-20261124.md)、[单篇笔记与全局填充](docs/verification/kmp-single-note-global-fill-20261124.md)和[Windows 性能记录](docs/verification/windows-performance-20261124.md)。

2026-11-23 质量收尾：连接更新改为携带读取基线的字段更新，删除连接在保险库内检查最新未决写入、恢复记录和连接身份；云库分别校验必需密码和密钥文件。验证范围与待验收项见 [质量修复记录](docs/verification/kmp-quality-fixes-20261123.md)。已有 Windows MDBX 工作区、Steam 在线流程及 OneDrive/Google Drive 授权基础代码、目录浏览和现有 KDBX 连接；云端新建库文件、实际条件写回、完整云备份恢复、桌面 OAuth 注册和完整 MuMu 对照仍未验收。完整 Android/Windows 复刻尚未完成。

2026-11-23 KeePass 原生历史继续对齐 Android：未变化内容不写库、不增历史，真实修改沿用历史保留规则；历史列表、只读预览及恢复／删除二次确认接通桌面鼠标操作。最终74项复验、Windows打包和KMP Android生产／测试源码编译通过；前一轮全量1694/1695与失败修正记录保留。逐项目冲突合并和完整MuMu视觉验收仍开放；原生引用的后续进展见下段。见 [原生历史实现与界面对齐](docs/verification/kmp-keepass-history-alignment-20261123.md)。

2026-11-23 KeePass 原生引用继续对齐 Android：解析器仅适配包名，列表／详情显示解析值，编辑与保存保留原始表达式；历史快照不作为引用目标。原生字段卡片、鼠标复制显示值及五语言大字号已验，完整1709项桌面回归、Windows打包与KMP Android生产／测试源码编译通过。逐项目合并、完整元数据编辑及MuMu全流程仍开放。见 [原生引用实现与界面对齐](docs/verification/kmp-keepass-reference-alignment-20261123.md)。

以下是各阶段历史快照；其中的测试数量和“未开放”描述以对应日期与报告范围为准。

2026-11-19 前一阶段已验收基线：Bitwarden 附件密文持久恢复、逐操作认证及个人账号安全变更已接入，Android 外部工作区和合成归档冷恢复已补验。此前任务完整1256项桌面回归及16个不同API35设备方法的范围见 [恢复与 Android 工作区](docs/verification/kmp-recovery-android-20261119.md)。

本次完成独立 KMP 版本/更新通道、多来源搜索、Bitwarden 浏览器填充、备份导出撤销检查、WebDAV 手动同步，以及独立本地密码项目的保守去重和选择恢复。WebDAV 复用现有连接，双方从同一备份建立库，预览冲突后明确选择；写入前核验加密恢复点，未选项和后续修改保留。最终223套件/1296项桌面回归全部通过，Windows分发成功，五语言文案及代表大字界面已检查；首轮两个测试语言串扰失败与修正保留。见 [本次验收记录](docs/verification/kmp-product-completion-20261119.md)。本次仅受限串行桌面验证，没有Android构建/设备操作；连续自动同步、复杂关联项目/跨provider去重和原生平台验收仍有缺口。

2026-11-19 新增 Windows WebDAV 自动加密备份：明确配置后按间隔运行，保留原密文和上传意图，进程重启后核验原目标；保留策略只删除本机核验且未变的版本。补齐连续输入／失焦的加密笔记草稿检查点和 WebDAV 网络资源退出清理。完整1228项桌面回归、Windows分发与Android共享编译通过；实际多屏／输入法／托盘等现场验收继续保留。使用范围、失败记录和限制见 [日常使用可靠性](docs/verification/windows-daily-reliability-20261119.md)。

同日补验真实 Windows 快捷键注册的跨进程冲突／持久恢复，以及加密笔记草稿正常关闭／进程终止后的独立 JVM 恢复，10项定向检查通过。最终成品220文件保持原哈希；原生输入法、Explorer拖入和多屏切换仍未完成。结果见 [桌面剩余验收](docs/verification/windows-desktop-remainder-20261119.md)。后续实际主密码登录、自定义快捷键保存／tooltip、M3托盘菜单显示及真正Exit已补验，正常exit0、冷读76项和密文SHA保持；重启触发与其他交互尚未完成，见 [原生补验与完成度](docs/verification/windows-native-interactive-20261119.md)。

按用户保留鼠标／键盘的要求继续后台补验：最终成品DPAPI保护材料的跨进程恢复、损坏密文拒绝、超限写入保留与精确删除，6个独立进程检查通过；未替代Windows Hello认证验收。见 [后台DPAPI验收](docs/verification/windows-background-dpapi-20261119.md)。

2026-11-19 对照 Android 补充 Bitwarden 原账号重认证、受保护项目的主密码确认后只读查看，以及有页面／编辑／锁定保护的自动刷新。刷新或重认证不会解除未知写入暂停；后续已补附件持久恢复、逐操作受保护认证及个人账号密码/KDF/删除安全流程，见下方最新记录；此段1207项属于早期验证。完整 1207 项回归、Windows 分发与 Android 共享编译通过，范围见 [Bitwarden 可靠性与 Android 对照](docs/verification/bitwarden-reliability-20261119.md)。

项目已经使用真实主密码校验、AES-GCM 加密持久化保险库与加密附件。共享界面包含本地密码、验证码、卡包、笔记、生成器、本地 Steam Guard、分类、回收站、安全分析、导入/导出、加密备份与外观设置。默认没有示例记录，错误口令不能进入保险库。

2026-11-17 按用户要求扩展 Windows 连接范围：设置中的“数据库与连接”可打开或新建原生 KDBX、浏览 WebDAV 文件及上传／恢复 KMP 加密备份、连接 Bitwarden／Vaultwarden 并显式同步原生记录。凭据和离线缓存保存在本机加密保险库中；原生编辑保留原始字段、历史、附件与未知数据，无法安全编辑的内容只读。完整范围及验证结果见 [外部库与服务连接](docs/verification/external-providers-20261117.md)。这三个连接由独立工作区组装；`ProductCapabilities.LocalOnly` 继续限制旧导航和未开放服务，Android KMP 入口后续已组装这些连接；SAF 原文件只读，编辑使用独立私有副本。MDBX 连接、在线 Steam 及高级 Send 仍未开放。显式 Monica 迁移可识别受支持的 MDBX bundle 输入，需按迁移预览确认内容。

这是正在按原版实际页面、保存/返回规则与动效迁移的版本，不能视为全部功能已经复刻。具体源码差距与平台限制见 [Android 功能与架构核对](docs/ANDROID-PARITY-20261108.md)，最新构建、交互测试和 MuMu 录屏范围见 [架构迁移验收记录](docs/verification/architecture-migration-20261108.md)。[先前版本验收记录](docs/verification/local-kmp-20261108.md) 的 281 项测试、备份与截图结果属于早期版本，不代表当前全部页面或原生 Windows 操作已经通过。

2026-11-18 同步 KMP 本地主密码保护默认 600000 次 PBKDF2，并在旧库完整认证后升级密码包装，保留原 MDK 与密文。设置增加 Android 加密 ZIP V2 导出及 V1 旧端选项；Monica Android 迁移入口支持预览后导入密码、六类安全项目、分类、关系、历史、回收站和便携附件。原生库、硬件材料及未投影配置加密保留并可重新导出，不自动启用；独立 KMP 备份格式保留。兼容范围和交叉验证见 [Android 数据互通](docs/verification/android-data-interop-20261118.md)。

2026-11-18 完成 Windows v2 浏览器原生消息接入：独立 KMP 扩展支持明确选择并确认的单账号填充，以及便携软件 Passkey 创建／签名。扩展默认关闭，Chrome／Edge 注册由独立脚本显式安装，不写开机启动；锁定、取消、导航与标签页切换撤销请求，填充不提交表单。最终相关测试 85/85、Windows 分发及 KMP Android 编译通过，无界面 Chromium 使用最终成品完成独立签名和填充验证；全量批次 1165/1166 的旧脚本期望失败保留，修后相关方法通过，不能称单次全量全绿。常规主窗口与网站组合、真实 Hello 和 Android 系统 provider 仍待验收。详见 [浏览器接入验证](docs/verification/browser-native-integration-20261118.md)。

桌面软件 Passkey 按网站请求顺序协商 ES256、ES384、ESP384、RS256 和纯 ML-DSA-44/65/87。受支持的 Android 加密 ZIP 可按账号绑定交换；设备别名和未知算法不参与签名。Bitwarden 原生 FIDO2 仅接受 ECDSA P-256 与 P-384（ES384），不转换 ESP384 或 ML-DSA。详见 [桌面 Passkey 互通与验证范围](docs/verification/passkey-algorithms-20261215.md)。

2026-11-16 完成首批 Windows 本地使用修复：设置搜索、各页查询隔离、可见密码选择/手动堆叠、列表返回状态、卡包筛选以及文件对话框归属。761 项桌面测试、Windows 分发和共享 Android 编译任务通过，含笔记列表和网格的深滚动返回检查；原生启动/关闭和 DPAPI 已检查，原生解锁编辑等路径受截图/无障碍观察限制仍待验收。详见 [本批验证记录](docs/verification/windows-local-usability-20261115.md)。

第二轮补齐 Windows 文件导出保护：同名目标要求换名，取消或发布失败只清理本次临时文件，完整内容准备好后才创建新目标。完整桌面回归 773 项、Windows 分发和共享 Android 编译通过，另有五语言提示定向复测；独立原生合成夹具已检查省略扩展名的同名拦截、中文换名保存和取消。后台未保存草稿恢复及受保护主界面操作仍待专项验收，详见 [导出可靠性验证](docs/verification/windows-export-safety-20261116.md)。

2026-11-17 继续 Windows 桌面改造：编辑器提供鼠标拖动手柄，笔记、卡包和验证码详情支持可拖分栏，并接入托盘及可自定义的全局填充快捷键（默认 Ctrl+Alt+Space）。最终自动回归 895 项、Windows 分发和共享 Android 编译通过，含卡包拖动取消与会话失效检查。原生键鼠、托盘和跨软件填充仍待完成实际验收，不能视为 Windows 任务全部完成。详细范围和失败记录见 [桌面交互与全局填充验证](docs/verification/windows-desktop-completion-20261117.md)。

## 工程结构

```text
androidApp/          Android 应用打包入口（AGP 9）
composeApp/
  src/commonMain/    共享模型、状态和 Compose UI
  src/commonTest/    共享行为测试
  src/jvmMain/       Android / Desktop 共用加密、文件、OTP 等实现
  src/androidMain/   Activity、SAF、Keystore、自动填充与系统适配
  src/desktopMain/   Windows / Linux / macOS 启动器与平台适配
  src/desktopTest/   JVM 业务、安全边界及存储测试
docs/
  ANDROID-PARITY-20261108.md  当前范围、差距与重构记录
  MIGRATION.md               早期迁移设计，需结合当前源码阅读
```

## 构建

环境要求：最新维护版 JDK 25 LTS、Android SDK 37.1（含 Build Tools）。Kotlin 2.5.0、Compose Multiplatform 1.13.0、AGP 9.5.3 与 Gradle 9.9.3 由工程固定。以下命令在本项目根目录运行。SDK 路径通过本机 `ANDROID_HOME` 或不入库的 `local.properties` 配置。

当前 Windows x64 桌面构建还需要 PowerShell 7（`pwsh`）、Rust／Cargo 的 Windows MSVC 工具链及其 C++ 链接工具，以及 PATH 中的 `uniffi-bindgen 0.31.1`。MDBX 原生源码、版本清单、桌面扩展和测试夹具均在 `mdbxNative/` 中；构建会核对固定源码哈希并生成 DLL 与 Kotlin 绑定，无需相邻 Android 工程。浏览器原生消息启动器通过 Windows 自带的 .NET Framework 64 位 C# 编译器生成。安装 UniFFI 工具：

```powershell
cargo install uniffi --version 0.31.1 --features cli --locked
```

```powershell
./gradlew.bat :composeApp:desktopTest
./gradlew.bat :composeApp:createDistributable
./gradlew.bat :androidApp:assembleDebug
```

构建产物位置：

```text
composeApp/build/compose/binaries/main/app/Monica KMP/Monica KMP.exe
androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

开发运行 Windows 桌面端：

```powershell
./gradlew.bat :composeApp:run
```

远程调试界面时，运行 `./gradlew.bat :composeApp:runRemotePreview` 即可打开可共享屏幕的“体验测试（合成数据）”窗口。在另一个终端再次运行同一命令会唤回原窗口，演示库已锁定时会自动重新进入。

演示库保存在 `composeApp/build/walkthrough-fixture`，仅供合成数据使用。预览使用独立的敏感内容剪贴板，系统文件选择会直接取消。正式桌面端的防截屏、托盘、全局填充和系统认证需另行验证。

Android 包名为 `com.monicapass.kmp`，与原版隔离。Windows 桌面端默认数据目录为 `%APPDATA%/Monica Pass`；运行时 JVM 属性 `monica.kmp.dataDir` 可指定独立测试目录。验收应使用合成数据和独立目录，不能把旧任务的安装包或测试结果当成本轮产物。

### Linux / macOS 桌面构建

在目标操作系统上安装最新维护版 JDK 25 LTS、Python 3、Rust/Cargo、C/C++ 编译与链接工具，以及 `uniffi-bindgen 0.31.1`。Linux 打包 DEB 需要 `dpkg-deb`、`fakeroot`，运行系统密钥存储需要 libsecret 的 `secret-tool` 和已解锁的 Secret Service（如 GNOME Keyring），图形界面需要可用的 X11／桌面会话及字体。macOS 需 Xcode Command Line Tools；DMG、签名和 Keychain 行为须在对应 Mac 上另行验证。当前只打包宿主系统和宿主架构，不生成其他系统的安装包。

```sh
cargo install uniffi --version 0.31.1 --features cli --locked
sh ./gradlew :composeApp:desktopTest :mdbxNative:test
sh ./gradlew :composeApp:createDistributable
sh ./gradlew :composeApp:packageDeb  # Linux
sh ./gradlew :composeApp:packageDmg  # macOS，尚未验证
```

| 系统 | 默认数据目录 | 系统密钥存储 |
|---|---|---|
| Windows | `%APPDATA%/Monica Pass` | 原有 DPAPI |
| Linux | 绝对 `$XDG_DATA_HOME/Monica Pass`，缺省 `~/.local/share/Monica Pass` | Secret Service |
| macOS | `~/Library/Application Support/Monica Pass` | Keychain |

`monica.kmp.dataDir` 可继续指定独立目录；Unix 系统密钥按规范化数据目录和 alias 隔离。主密码加密库保留原格式，系统密钥不可用不会删除或重建用户库。Linux / macOS 暂不提供 Windows 全局系统填充、Windows Hello 或 Windows 截图阻止；托盘保留打开、锁定和退出，浏览器填充仍需显式注册并逐次确认。

jpackage 额外生成 Linux `bin/MonicaBrowserNative` 与 macOS `Contents/MacOS/MonicaBrowserNative` 原生入口，和主应用使用同一组 JAR 与 runtime。Unix 浏览器注册使用应用资源目录中的 `install-unix.py install --app <Linux应用目录或macOS.app目录>`，卸载用 `uninstall`。脚本只操作当前用户的 Chrome／Chromium／Edge／Brave 原生消息 manifest，保留外来或修改后的注册，不写开机启动；需要 Python 3。Snap／Flatpak 等浏览器沙箱未验证。

发布 DEB／DMG 时文件名必须带明确架构标记（`amd64`／`x86_64`／`x64` 或 `arm64`／`aarch64`），例如 `monica-kmp_1.0.0_amd64.deb`、`Monica-KMP-1.0.0-arm64.dmg`。更新检查拒绝架构不明、矛盾或有多个候选的安装包；没有可用资源时只提供发行页。macOS DMG 的默认名称可能没有架构，上传前需明确重命名。

## 保护与数据边界

- Android / Windows 截图保护默认开启，锁屏页面强制保护。仅在设置中主动关闭后，解锁页面才允许截图；这也适用于模拟器截图验收。
- 锁定立即撤销会话访问；后台 KDF/解密、文件读取和自动填充晚到结果需要重新核验会话。Keystore 读取失败不会自动生成替代密钥或删除原密文。
- 本地导入在读取阶段限制大小：CSV 16 MiB、原版迁移 CSV 32 MiB、JSON 64 MiB、maFile 2 MiB、迁移归档 96 MiB、加密备份 256 MiB，附件还遵循操作自身更小的限额。超限或读取失败不提交导入，选择器取消返回取消结果。
- KMP 的 `.mkv` 是独立加密格式，不能直接覆盖原版 Room 数据库。迁移只覆盖明确支持的输入，未知字段、图片字节、内容块和绑定关系需另行核验。
- 恢复先核验全部必需附件及其认证内容。同 ID 的现有附件只有与备份密文字节完全相同时才复用，否则拒绝恢复；只写不存在的附件。旧裸保险库缺少附件内容时也拒绝恢复。失败或取消可能留下新的孤立密文，原附件不会因此被覆盖或删除。主库提交完成后的取消不会回滚已经写入的主库；这不是多文件或跨进程原子恢复。
- Android 系统 Passkey provider 暂时禁用，保留元数据管理。调用者证书／站点关联、一次性请求与共享确认／软件密钥引擎已接线，相关108项回归、Windows分发和Android编译通过，新成品Chromium回归通过。Android完整系统创建／使用及API34+实际验收仍待完成，不能宣称已提供可用系统 Passkey 服务。见 [调用者契约验证](docs/verification/android-provider-caller-contract-20261118.md)和[共享引擎接线](docs/verification/android-provider-shared-engine-20261118.md)。
- Android 自动填充采用明确的应用绑定或已识别浏览器的 HTTPS 完整主机匹配；未知来源失败关闭。真实浏览器、BiometricPrompt、OEM 行为和 Windows Hello 仍需各自验收。
- Windows Hello 已接入桌面专用窗口验证接口，设置中使用主密码与系统验证启用，锁屏手动触发；设备不可用时保留主密码入口，并允许关闭已有凭据。自动回归及分发构建通过，当前机器报告 `DeviceNotPresent`，真实 PIN／生物识别与冷启动验收仍待补齐。详情见 [Windows Hello 与统一锁屏输入框验证](docs/verification/windows-hello-lock-input-20261117.md)。
- 三点菜单与选择菜单复用统一视觉组件；桌面右键菜单按当前项目／可见选区分组，支持键盘导航、快捷操作和批量作用范围。安全分析在宽窗中并排显示分类与结果，可打开归主窗口所有的独立工具窗口，保留草稿确认和锁定清理。验证见 [桌面菜单与分析工具](docs/verification/desktop-workflows-20261117.md)及[共享菜单与分析](docs/verification/android-menus-security-20261117.md)。
- Windows 旧浏览器 HTTP 桥保持禁用；新 v2 原生消息接入使用独立扩展及严格来源名单，确认前只提供公开摘要。安装说明与验证边界见 [浏览器接入验证](docs/verification/browser-native-integration-20261118.md)。

当前还存在页面级多语言、部分原版高级功能、完整视觉状态以及多文件恢复事务的差距。当前目标没有 iOS；共享 JVM 实现不能直接当作 iOS 适配。

## 技术版本

| 组件 | 版本 |
|---|---:|
| Kotlin | 2.5.0 |
| Compose Multiplatform / Material3 | 1.13.0 |
| Android Gradle Plugin | 9.5.3 |
| Gradle Wrapper | 9.9.3 |
| 构建与桌面运行时 | JDK 25 LTS |
| Android minSdk | 26 |
| Android compileSdk / targetSdk | 37.1 / 37 |

依赖基线、Android 模块拆分及原生兼容约束见 [依赖维护说明](docs/dependency-policy.md)。

普通构建和测试不会自动提交、发布或复制安装包到交付目录。

## 许可证

本项目沿用 Monica for Android 的 [GPL-3.0 许可证](./LICENSE)。

离线品牌图库保留 Stratum Auth v1.4.0 的 1078 张原始 PNG、GPL-3.0 许可证与品牌商标说明；Emoji 校验使用 Unicode 17.0 数据并保留 Unicode-3.0 许可。来源及逐文件清单见 [图标与 Emoji 归属说明](docs/licenses/brand-icons.md)。
