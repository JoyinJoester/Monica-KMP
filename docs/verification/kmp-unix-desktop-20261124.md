# Linux 与 macOS 桌面适配验证

2026-11-24，在 `7aa62f4e31758051abef1e2e54ad6ea8ebc89737` 新版 KMP 基线上增加 Linux / macOS 适配。Linux 已完成宿主构建、DEB 打包、相关回归及合成保险库／浏览器 stdio 验证；全量回归与原生退出仍有失败。macOS 按用户要求未构建、未运行测试，因此不能视为 Mac 验收通过。

## 实现范围

- MDBX 从固定源码与原有 PC overlay 构建宿主 `.so` / `.dylib`，按系统、x64 / ARM64 选择并校验资源 SHA；Windows DLL 构建保留。Unix 文件身份使用文件系统标识，工作区锁在打开重复句柄前按 inode 身份拒绝同进程重复占用，避免 POSIX 关闭重复句柄释放已有锁。
- Windows 保留 APPDATA / DPAPI；Linux 使用绝对 XDG_DATA_HOME 或 `~/.local/share/Monica Pass`，系统材料进入 Secret Service；macOS 使用 Application Support 与原生 Keychain API。材料按规范化数据目录和 alias 隔离，Linux 密文材料经 stdin 交给 secret-tool，系统 provider 不可用时没有明文文件回退。
- jpackage 生成额外原生浏览器入口，Linux 为 `bin/MonicaBrowserNative`，macOS 为 `Contents/MacOS/MonicaBrowserNative`；共用应用 JAR 与打包 runtime，以 headless / 256 MiB 配置运行。Unix 安装脚本显式注册当前用户的 Chromium 浏览器 manifest，保留外来或修改后的注册，不写开机启动。Linux 应用资源中的实际脚本路径为 `lib/app/resources/native-messaging/install-unix.py`。
- Linux / macOS 不启用 Windows 全局填充、Hello 和 Windows 截图阻止。Unix 托盘保留打开、锁定、退出。浏览器接入保留来源校验、握手与逐次确认；本轮没有 Linux 实际浏览器网页填充／Passkey 全流程验收。
- 更新筛选支持 Linux DEB 与 macOS DMG 的明确 x64 / ARM64 文件名，拒绝架构不明、矛盾或多个候选。macOS 默认 DMG 名称可能不含架构，上传发行资源前需重命名。

## 验证结果

Linux 环境为本机 WSL archlinux / x86_64，OpenJDK 17.0.21.1、Rust 1.100.0、UniFFI 0.31.1、X11 / Xvfb / Openbox、DejaVu / Noto / CJK 字体与隔离的 GNOME Keyring / DBus 会话。全部使用自有合成目录，无用户真实保险库或云账号。构建串行运行，单 worker、3 GiB Gradle heap、2 CPU；各次构建冻结输入。

| 检查 | 结果 | 说明 |
|---|---|---|
| Linux 完整桌面回归 validation02 | 1799 报告项，1759 报告通过、31 失败、9 跳过 | 888.682 秒；不是全量全绿 |
| Linux 相关回归 regression03 | 74 / 74 通过，无跳过 | 321.768 秒；包括跨进程锁／硬链接、草稿重启、窗口设置、17 项当前单篇笔记交互、真实 Secret Service、备份与附件恢复 |
| Unix 三动作托盘交互 package04 | 1 / 1 通过 | 不能代替真实桌面托盘／各发行版测试 |
| Linux MDBX native validation02 | 26 项，24 通过、1 失败、1 跳过 | 跳过直接 Win32 文件身份测试 |
| Windows MDBX native | 26 项，25 通过、1 失败 | 与 Linux 相同的 64 MiB 附件容量失败 |
| Windows 最终相关回归及分发包 unix-windows02 | 85 项，84 通过、1 Linux provider 跳过；打包通过 | 407.163 秒；输入 1492 文件前后不变 |
| Android 共享生产编译 unix-android01 | 通过 | 146.899 秒；没有设备测试；后续仅桌面实现、测试和打包调整 |
| 最终 Linux 应用目录与 DEB package07 | 通过 | 70.521 秒驱动总时长，Gradle 约 65 秒；2694 输入文件前后不变 |

Linux 完整回归中六个旧 DPAPI 测试在非 Windows 直接返回，其“报告通过”不算 Linux DPAPI 验证。后续 package04–07 的 native XML 为先前结果快照，不能重复计作新执行。

最终 Linux DEB 为 136024112 字节，SHA-256 `e8eb61521d54ec657274ae13589ffebab90c8aa59f00b868e7903822deea7310`。应用目录与 DEB 内浏览器原生入口均为 0755；先前 shell 资源方案因 jpackage 复制后丢执行权限被替换，失败记录保留。最终 Linux 输入清单与 Windows 原工作区在新增说明前逐字节一致；之后只增加本报告并更新 README，没有再改已验代码。

## 分发包实际检查

`packaged-smoke05` 使用最终包内 JVM 和 MDBX runtime，创建、加密保存、锁定，再用独立 JVM 冷认证读取；冷读前后保险库 SHA 一致。真实 Secret Service 中的合成连接材料与 jpackage 原生浏览器入口完成 token / origin 握手及 framed stdio 往返，错误 origin 和缺失 descriptor 均拒绝。主窗口启动后存活 12 秒，启动截图实际查看；该轮以 SIGTERM 清理窗口，不算正常退出验证。

最终 `gui05` 不设置 dataDir JVM 覆盖，使用隔离 XDG_DATA_HOME。实际界面输入主密码、二次确认、创建 `Monica Pass/vault.mkv`、跳过首次引导并进入主窗口，截图实际查看。Alt+F4 后外层启动器返回 0，独立包内 JVM 拒绝错误密码并用原合成密码认证，读取前后密文 SHA 相同。

**干净退出仍未验证通过：** GUI 日志出现 `pure virtual method called` / `terminate called without an active exception`；不能用外层 exit 0 证明内部原生退出正常，尚未定位原因。本轮主窗口实测仅合成空库与 Xvfb，不能外推到完整日常操作或物理桌面。

## 遗留失败与前序记录

完整回归 31 个失败的方法及消息保存在同名 JSON。POSIX 工作区锁、草稿进程清理和无窗口管理器的最大化问题分别修正实现／夹具／测试环境后，在 74 项相关回归中通过。其他托盘、Dock、旧笔记入口、Settings Tab、provider 交互及超时失败没有完整修复和复跑；部分选择器与新版单篇笔记不同，不能将全部失败都归因于 Linux 环境。

两平台原生附件测试 `NativeMdbxAttachmentCapacityTest.nativeTransactionAcceptsExactly64MiBRejectsExtraByteAndColdAuthenticates` 均失败：`resource limit exceeded for sync delta payload bytes: 16777218 > 16777216`。直接 UniFFI guarded composite 路径遇到固定 16 MiB sync-delta 限额；本轮没有改固定 native / overlay、降低测试附件大小或放宽安全限额，因此 native 套件仍非全绿。

保留前序工具镜像／签名／运行库准备失败、UniFFI cargo metadata 工作目录错误、缺字体导致主动停止的 validation01、缺 fakeroot、旧 shell 权限失败以及 smoke 驱动的编码／命令缺失失败。validation01 未完成全量运行；修正后 validation02 才完整结束。早期 GUI 探针只填第一遍密码，停在确认页；gui04 驱动误调用 gui03 并覆盖该轮部分派生输出，最终结论只依赖独立 gui05 和已保留原始日志，不将早期截图称为主界面。

## 边界与证据

macOS 的 x64 / ARM64 均未构建或运行，Keychain、DMG、签名／公证及原生浏览器入口须在 Mac 另行验收。Linux ARM64、Wayland、musl、其他发行版、Snap / Flatpak 浏览器未测。本轮 `.so` 引用的最高 GLIBC 符号版本为 2.34，不等于所有 GLIBC 2.34 环境通过。Windows 系统能力不会由共享 UI 自动获得 Unix 等价支持。

结构化结果见同名 JSON。本机原始 Linux 日志／XML／哈希在 `D:/MonicaEvidence/20261124-kmp-unix-desktop/raw`，Windows 日志在 `D:/MonicaEvidence/20261124-kmp-windows-performance/raw`；驱动与输入清单留在工作区外层 `.codex-tasks/20261124-kmp-unix-desktop`。截图仅在忽略目录和本机证据目录，不入库、不在提交文档嵌图。保留 WSL 环境、配置、工具与合成证据，仅停止本任务的临时会话／helper；不关闭用户的整个发行版。

本轮只提交源码与文字结果；没有发行标签、发布、安装包交付或用户数据操作。
