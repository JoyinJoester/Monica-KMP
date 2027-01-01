# KMP 设备同步互通记录 · 2027-01-01

## 使用

解锁后打开密码列表的「更多 → 设备同步 · WebRTC」。选择本地库或已解锁的 MDBX、同步方向和范围。原「局域网同步」入口仍可独立使用。RTC 信任和每个来源的历史保存在加密库中。信令与 TURN 凭据仅在对话框内使用。关闭对话框会停止持续同步。

- 手动模式由发起端显示邀请，响应端扫码或粘贴后显示返回码，发起端在原会话中接收返回码。桌面支持识别图片或剪贴板中的二维码，Android 使用应用内相机。二维码容量不足时可以复制完整连接码。
- WebDAV 使用自己的 HTTPS 地址、用户名和密码，自建 WebSocket 使用 WSS 地址和 Bearer 令牌。首次交换一次邀请，可信重连时双端选定设备并连接。按需配置 STUN、UDP TURN 或仅中继，可以单独测试 ICE 候选收集。没有内置 Monica 信令服务。
- 首次连接由双方分别核对六位数字，确认后自动进入内容轮。新登录可直接进入本地库。已有记录的修改、删除和 MDBX 写入进入待审列表，勾选后应用，或保留本地版本。持续模式的手动连接沿用当前通道，辅助连接按间隔重新连接。

## 来源与构建

按 [Android 接入指南](https://github.com/Monica-Pass/Monica/blob/main/docs/storage/WEBRTC-DEVICE-SYNC-INTEGRATION.zh-CN.md) 第 6 节执行。KMP 以 `b0572147ba45a48829d7b5c115eca4903b4e0dea` 为父提交，本文件与实现一起提交。

- [Android Rust 核心](https://github.com/Monica-Pass/Monica/tree/0574a5152c1c331af71b8f155b3a336303c633d6/Monica%20for%20Android/rust-lan-sync) 的 crate 清单声明 MIT。逐文件核对了 RTC、信令、流、RTC 会话、续传模块和测试。Cargo.lock 与该提交一致，LF 版 SHA-256 为 `079fcb53dde2da66dd185cd510e58f27f95fe9ce52ef9779a4994da8ae2c17de`。
- KMP 保留桌面分帧管道、Android cdylib/C ABI、局域网传输及按已审阅记录导出增量的补丁，合并了上游调度和传输入口。Rust 负责 MRTC1、协议 2、vault 内容版本 2、信令加密、Noise、DataChannel、附件和回执。首次只发送空副本，双方确认且持久化设备信任后才在原句柄调用 rtc_next。
- 每个来源按配对保存加密出站副本、映射、时钟及检查点。接收端使用独立临时副本预览和合并，按 ID 分页后在应用层按文件夹依赖排序。加密库持久化待审记录，写入前重读本地状态并核对修订。仅对已经安装的新行向临时副本确认应用。未应用的远端内容不进入出站扫描。删除的最终决定在真实库审阅时执行。
- Windows x64、JDK 25、Rust 1.97.0 GNU、Android NDK 28.2.13676358。分别以 locked release 构建桌面助手、Android x86_64 和 arm64-v8a 库。Gradle 离线构建 desktopTest 和 compileAndroidMain，复用已构建的原生组件。MuMu 另行加载 KMP x86_64 库，验证配置、收集 ICE 和释放句柄。KMP Android 整包、arm64 设备及其他桌面系统尚未实测。
- Android 普通版使用 MuMu x86_64 隔离应用、[Android 协调器基线](https://github.com/Monica-Pass/Monica/commit/202cdeaea16dfae9cf03e1a69a4afd40b235923d)、DevicePasswordSyncProvider、SecurityManager、JNI 和独立 Room 磁盘库。扩展使用本地 1.0.108 开发构建，工作树基于 [2af9293](https://github.com/Monica-Pass/Monica-for-Extension/commit/2af92930a268bd68c5058502464f5d3fdf987368) 并含并行开发改动，Native Messaging 助手 0.1.8。手动及 TLS 实验助手 SHA-256 前 16 位分别为 04601423d22606e8 和 f78effd9b1bdaace。

## A、B · 实际互通

每格为两次独立首配，双方各发起一次。每次用一条合成登录和一个空库，测试驱动在内存传递完整连接码，单边确认后检查零新增，双确认后原连接进入内容轮。重开接收库，把备注从 round-1 改为 round-2，断线重连写回，再做一次无变化重连。每轮检查两端仅有一条、密码和备注正确。KMP 驱动调用 RtcExecutor、DesktopNearbySync、SecureVaultService 及磁盘库，遇到无冲突的测试修改时调用正式审阅接口。浏览器使用实际扩展后台、助手及隔离库。

| 双端 | 手动 | HTTPS WebDAV | WSS |
| --- | --- | --- | --- |
| KMP Desktop ↔ Android | 2/2 | 2/2 | 2/2 |
| KMP Desktop ↔ Chrome 159.0.8154.113 | 2/2 | 2/2 | 2/2 |
| KMP Desktop ↔ Edge 159.0.4402.78 | 2/2 | 2/2 | 2/2 |
| KMP Desktop ↔ Firefox 155.0.1 | 2/2 | 2/2 | 2/2 |
| Android ↔ Chrome 159.0.8154.113 | 2/2 | 2/2 | 2/2 |
| Android ↔ Edge 159.0.4402.78 | 2/2 | 2/2 | 2/2 |
| Android ↔ Firefox 155.0.1 | 2/2 | 2/2 | 2/2 |

共 42 个场景、126 轮，含 KMP 直接参与的 24 个场景、72 轮。原 LAN 信任仍在，另测两进程 LAN 内容交换。Android 与 Edge 手动组初次还原临时注册时遇到其他测试更改注册项，核对助手路径、哈希及扩展来源后复用已有注册重跑。表中使用重跑结果。KMP 最后调整扫码与写入授权后重测了 Android 的六个场景。

- KMP 与浏览器使用同机直连。涉及 Android 的场景使用临时认证 UDP TURN 强制中继。WebDAV 与 Android 示例 WSS 邮箱运行在本地，模拟器通过 ADB 反向映射访问信令。辅助模式首配一次邀请，重连零邀请码，结束后信令槽为空。实验构建使用隔离测试 CA，保留 TLS 证书和主机名校验，正式依赖使用标准根。
- 初测暴露默认模式字段被省略，已启用默认字段序列化并复测。两种辅助模式的错误凭据和离线服务共 4 项均拒绝。Rust 测试覆盖过期、篡改、错误核对码和仅中继。KMP 双助手手动模式测试覆盖空闲轮与新增记录。另用实际 P、A、T 码生成 PNG 并解码比对。
- 未覆盖两台真机相机互扫、独立运营商网络、公网生产证书、第三方 WebDAV 产品及长期 TURN 部署。

## C · 内容与恢复

- KMP 双助手覆盖双向、仅发送对仅接收、同向冲突、独立 OTP、保护字段、历史、600000 字节附件、删除同意与拒绝、审阅中编辑和重试。额外使用真实 NativeMdbxWorkspaceSession 与本地库互通，重开两种库后审阅新增，MDBX 修改后反向同步，确认原 ID 和一条记录。旧 MDBX 会话在主库锁定后拒绝写入，重新打开会话后通过。
- 主库绑定 Passkey 和关联笔记的登录在发送端排除。文件夹层级可映射。复杂关联、Passkey、内嵌 OTP、SSH 和无法安全映射的类型暂不支持。解码时跳过的记录保留加密的 ID 和版本供追踪，重试需要对方再次提供。支持记录顶层未知字段与登录 extensions 仅随原设备回写，测试覆盖无符号 64 位整数。嵌套私有字段和所有类型的跨端无损往返未验收。
- 在 8 MiB 附件传输中终止本轮桌面助手，确认留下 614200 字节加密片段和出站检查点。重开库、重连、逐字节比对附件并再次交换，记录无重复且片段已清空。测试未测量重传字节数。Rust 另测前缀校验、损坏回退及过期清理。

## D · 撤权与故障

- Compose 桌面交互验证三种模式、六位前导零和退后台立即隐藏。测试覆盖配对中锁定、撤销设备、切库撤权、提交前授权失效、助手缺失和旧版纯 LAN 助手。注入磁盘库写入拒绝，双方未报成功，重开接收库为空，重试后仅一条。
- 扩展管理页断开、锁定、取消和会话替换的迟到结果通过现有 owner 和 manager-client 合约测试。真实浏览器在传输中强关管理页、终止整个 KMP 应用及手机系统杀进程仍未验证。
- Rust 常规 81 项通过，另行启动示例服务后通过默认忽略的辅助连接测试。Gradle 选定回归 78 项通过，1 项依赖 emulator-* 序列号的旧 LAN AVD 用例跳过。扩展 4 个测试文件 78 项通过。20 套 Compose 字符串资源的 11 个新增键一致。
