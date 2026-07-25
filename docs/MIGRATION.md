# Monica Android 到 KMP 迁移边界

## 基准工程

迁移来源为：

```text
../Monica-main/Monica for Android
```

原 Android 工程继续承担现有发行版本。KMP 工程采用独立目录和独立 Gradle 构建，功能迁移完成前不会替换原应用。

## 当前完成范围

`commonMain` 已包含首批跨平台代码：

| 领域 | 当前实现 |
|---|---|
| Vault Access | 共享访问页与锁定状态 |
| Password Vault | 共享条目模型、仓库契约和内存实现 |
| 查询 | 标题、用户名和网站过滤 |
| 写操作 | 新增、收藏与删除 |
| UI | 宽屏三栏和紧凑单栏 Compose 布局 |
| 验证 | Desktop 测试、Android 编译、两端产物构建 |

## 下一阶段

### 1. 稳定共享领域模型

从 Android 的 `PasswordEntry`、`SecureItem`、`Category` 与所有权模型中提取纯 Kotlin 模型。Room 注解、Android URI、Context 和数据库主键转换留在数据适配层。

共享模型需要覆盖以下业务概念：

1. Password Vault entry。
2. Secure Note。
3. Authenticator。
4. Wallet Item。
5. Attachment metadata。
6. Local、Bitwarden、KeePass 与 MDBX ownership。

### 2. 接入 Room KMP

Android 数据库当前为 schema version 72。接入持久化时应保持现有表名、字段、索引和主键语义，并建立旧数据库文件升级测试。

需要完成：

1. KMP Room database builder。
2. Android 与 Desktop SQLite driver。
3. Android version 72 数据库 fixture。
4. 数据库打开、查询、写入和升级测试。
5. Repository 接口与 Room DAO 之间的映射层。

旧 Android 数据库完成兼容验证前，KMP Android applicationId 保持 `com.monicapass.kmp`，避免覆盖正式应用数据。

### 3. 接入 Monica Core Engine

`../Monica Core Engine` 负责搜索、密码学、差异计算和敏感内存状态。KMP 侧定义稳定的 `VaultEngine` 接口：

| Source set | 绑定方式 |
|---|---|
| androidMain | 现有 Kotlin Android JNI adapter |
| desktopMain | 新增 Desktop JNI 或 C ABI adapter |
| iosMain | 后续使用 Kotlin Native C interop |

数据库、网络和平台生命周期继续由 KMP host application 管理。

### 4. 平台适配器

以下接口应在 `commonMain` 定义，在平台 source set 实现：

| 共享接口 | Android 实现 | Desktop 实现 |
|---|---|---|
| `SecureStorage` | Android Keystore | Windows Credential Locker 或 DPAPI |
| `BiometricGate` | AndroidX Biometric | Windows Hello |
| `FilePicker` | Activity Result API | AWT 或原生文件选择器 |
| `QrScanner` | CameraX 与 ML Kit | 文件导入，后续接摄像头 |
| `BackgroundScheduler` | WorkManager | 桌面调度器 |
| `ExternalUrlLauncher` | Android Intent | Desktop browse API |
| `ClipboardGateway` | Android ClipboardManager | Desktop clipboard |

Android Autofill Service、Credential Provider、Passkey、输入法、无障碍服务和快捷设置磁贴保留在 `androidMain`。Windows 自动填充与系统凭据能力作为独立桌面功能实现。

## 功能迁移顺序

1. 本地 Password Vault 持久化与正式 Vault Access。
2. Authenticator 与 TOTP。
3. Secure Note 和 Wallet Item。
4. 导入、导出和附件。
5. KeePass 与 MDBX host adapters。
6. Bitwarden 网络、加密与同步。
7. WebDAV 和 OneDrive。
8. Android 系统服务与 Desktop 平台集成。
9. iOS target、签名与打包。

每个阶段都应同时完成 Android 与 Desktop 验证，避免共享代码再次依赖单一平台类型。
