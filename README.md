# Monica KMP

Monica KMP 是 Monica Password Manager 的 Kotlin Multiplatform 客户端。工程以 `../Monica-main/Monica for Android` 为产品与行为基准，首批目标为 Android 和 Desktop JVM。

## 当前状态

首个共享功能切片已经完成：

1. Vault Access 访问页。
2. Password Vault 列表、搜索和详情。
3. 新增、收藏、显示密码和删除操作。
4. 宽屏三栏与紧凑单栏响应式布局。
5. Android APK 与 Windows 应用镜像构建。

当前仓库使用内存型 `VaultRepository` 和示例数据。任意非空主密码都可进入保险库，尚未接入持久化、正式主密码校验或 Monica Core Engine，因此当前产物仅用于架构验证和后续迁移开发。

## 工程结构

```text
composeApp/
  src/commonMain/    共享模型、状态和 Compose UI
  src/commonTest/    共享行为测试
  src/androidMain/   Android Activity 与 Manifest
  src/desktopMain/   Desktop JVM 启动器
docs/
  MIGRATION.md       Android 代码迁移边界与实施顺序
```

## 构建

环境要求：JDK 17、Android SDK 35、Windows PowerShell。

```powershell
./gradlew.bat :composeApp:desktopTest
./gradlew.bat :composeApp:createDistributable
./gradlew.bat :composeApp:assembleDebug
```

生成文件：

```text
composeApp/build/compose/binaries/main/app/Monica KMP/Monica KMP.exe
composeApp/build/outputs/apk/debug/composeApp-debug.apk
```

开发运行桌面端：

```powershell
./gradlew.bat :composeApp:run
```

## 技术版本

| 组件 | 版本 |
|---|---:|
| Kotlin | 2.1.20 |
| Compose Multiplatform | 1.8.2 |
| Android Gradle Plugin | 8.7.3 |
| Gradle Wrapper | 8.9 |
| Android minSdk | 26 |
| Android compileSdk | 35 |

后续迁移范围与数据库兼容要求见 [Android 到 KMP 迁移边界](./docs/MIGRATION.md)。

## 许可证

本项目沿用 Monica for Android 的 [GPL-3.0 许可证](./LICENSE)。
