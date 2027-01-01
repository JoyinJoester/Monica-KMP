# KMP 局域网同步、MDBX 和 KDBX 验证

2027-01-01 在 Windows 和 MuMu Android 35 x86_64 上使用合成库验证。桌面定向回归 237 项（含两个本地互操作探针），另跑 SecureVaultServiceTest 19 项、mdbxNative 53 项、Nearby Rust 75 项，全部通过，零跳过。Android 调试包和设备测试包均包含 arm64-v8a 和 x86_64 的 JNA、MDBX、Nearby 原生库。设备执行覆盖 x86_64。

## 局域网同步

- 先构建并安装 `:composeApp:assembleAndroidDeviceTest` 生成的设备测试 APK。将 `MONICA_NEARBY_EMULATOR` 设为运行中的 `emulator-端口号`，使用同一个 ADB 服务运行 `:composeApp:desktopTest --tests '*DesktopNearbySyncTest.exchangeWithAndroidEmulator' --rerun`。检查 XML 中该用例实际执行。单跑时未指定模拟器的用例会跳过。
- KMP Android 与 Windows 完成配对和五轮双向传输。模拟器通过 10.0.2.2 连接宿主，控制连接只交付配对邀请。测试让 Windows 当监听端。最后一轮向 Android 发送两级路径、收藏、受保护字段、密码历史及 600,000 字节附件，向 Windows 发送验证器、银行卡和带标签笔记。双方核对内容和跳过计数。
- 独立 Monica Android 的 NearbyBrowserInteropTest 与 Windows 另测配对和两轮密码双向同步。测试控制通道指定宿主端口，配对时固定合成监听端标识。Android 修改桌面传来的密码后，桌面解析到原记录 ID，Android 端保持两条记录。
- 服务层回归覆盖设备各自的增量状态、撤销、旧版本重放、冲突、删除与恢复确认、自动同步设备筛选。自动同步在解锁且前台可见时运行，MDBX 写入需要审阅。NearbyVaultTest 覆盖切库隔离、附件与原生 MDBX 写入。Rust 测试在传输中断后校验密文前缀和续传结果。实体手机经独立路由器组播发现、射频断连和 ARM64 执行尚未实测。

## MDBX

Android 设备上复用 AndroidMdbxPerformanceDeviceTest 的两组场景。64 MiB 附件库连续五次小改动保存用时 4718、424、330、307、240 ms，新增独占空间约 71 MiB。移开原库和附件目录后，两份恢复副本可分别读回。1 MiB 附件库保存 24 次，保留 15 份已确认备份并保留待确认副本。两组无变化保存均未新增备份。上述时间为一次模拟器运行的观察值。

## KDBX

Android 设备测试核对受保护密码、1 MiB 加 47 字节附件和锁定后重新打开。桌面用例覆盖 KDBX 3 和 4、压缩及不压缩、附件解压上限、恢复副本、修订冲突和锁定期间迟到的打开结果。

使用 Monica 创建包含受保护密码及 65,537 字节附件的合成库，分别用 KeePass 2.62 的 KeePassLib 修改备注、KeePassXC CLI 2.7.11 和 KeePassDX 4.6.3 新增组并保存。Monica 重新打开三个结果，均可写，外部修改可见，密码和附件逐字节校验通过。

原生 XML 读取按条目解析，保存时按节点写入 Okio，并在原文件替换前回读验证。Kotpass 0.13.0 的加密接口、源快照和返回附件的接口仍需要连续字节数组。升级 Kotpass 时需复核 NativeKeePassEncoder 使用的内部接口并重跑以上回归。

## 锁定后的内存

独立 JVM 使用桌面端的堆参数和一个带 8 MiB 随机附件的本地库。预热三轮后，连续执行 40 轮打开、读取附件、清除返回缓冲和锁定。最后锁定三秒后请求一次 GC，再静置十分钟，期间每分钟采集堆用量，每五秒采集进程工作集，结束时验证会话仍锁定。

堆已用量从回收前的 104.49 MiB 降到 9.47 MiB，十分钟后为 9.51 MiB。进程工作集采样最高 256.11 MiB，静置首分钟之后在 103.18–103.24 MiB 之间。采样范围仅包含 KDBX 会话进程，完整 Compose 窗口和原生托盘交接需单独测量。
