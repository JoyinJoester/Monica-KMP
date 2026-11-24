> 历史记录：本文截至2026-11-18下午的结论已被2026-11-19接管核对更新。最新状态见android-provider-lifecycle-20261119.md及credential-integrated-acceptance-20261119.md；下文失败和旧包范围原样保留。

# MuMu Edge system Passkey verification — 2026-11-18

官方 Edge 157.0.4341.53 在专用 MuMu 实例 2、Android 15/API35 的自有访客 10 中完成真实系统浏览器流程。system-edge02 的单个完整用例通过，runner 19.818 秒：navigator.credentials.create/get → 系统 CredentialManager/selector → Monica 共享确认和两次真实口令证明 → 便携软件密钥引擎 → 浏览器返回。独立 Node 核对实际网站 origin、挑战、RP 摘要、UP/UV、计数 0 及 ES256 签名；浏览器 AbortController 取消、系统 Home 后拒绝、仅一个加密记录及新 SecureVaultService 重新解密读取均通过。没有虚拟 authenticator 或扩展代替系统提供器。

这项结果只接受 system-edge02 的上述范围。后续扩展夹具增加提交口令后的取消、锁定和 Activity.recreate；最终扩展整批未通过。没有据此开放正式 Manifest 提供器，完整 Android 系统、原生 DAL 与凭据 epic 第 5/7 项继续未验收。

## 真实兼容问题与修复

system-edge01 已到达系统选择器和 Monica 创建界面，并提交一次共享口令确认；Edge 拒绝返回的 attestationObject。日志具体错误为 `MojoClassFromJSON failed to convert JSON: field missing or invalid: attestationObject`。旧 none attestation 的 CBOR map 排列为 fmt/authData/attStmt，不满足严格 CBOR 读者的键顺序。生产代码仅改为 fmt/attStmt/authData，COSE、密钥格式、签名摘要及身份门控不变。

测试用独立 CBOR 解码器增加严格键顺序检查，旧代码上的现有真实注册验证按预期失败 1/1（edge-cbor-red01）；修后 14 套件、102 项相关回归全过（edge-cbor-green01，2m48s）。Chromium 的 CBOR reader、attestation parser 与响应转换源码保存在本地 raw/edge-download，仅作诊断参考。浏览器拥有原始 clientDataJSON，并用系统传入的准确 clientDataHash 签名；占位 JSON 由浏览器覆盖，这次错误不是 clientDataJSON，不替换签名摘要来规避解析。

修后 Android 主/测试包构建 2m29s；后续仅扩展 Android instrumentation 的两次增量构建各 18s。system-edge02 使用修后生产主包；后续各扩展运行的生产主包 SHA 一致，最终测试包另记 SHA。最初失败主/测试 APK 的本地副本和哈希保留，不交付安装包。

## 后续失败与验收边界

| 运行 | 实际结果 |
| --- | --- |
| system-edge01 | 系统创建确认已提交；非规范 CBOR attestation 被 Edge 拒绝，未计注册成功 |
| system-edge02 | 整个基础系统浏览器用例通过，19.818s |
| system-edge03/04 | 页面焦点失败，未计注册成功 |
| system-edge05 | 注册通过；断言未完成并取消，整批失败 |
| system-edge06 | 注册/断言/独立验签/浏览器取消通过；提交口令取消阶段等待失败，整批失败 |
| system-edge07 | 提交口令后的浏览器取消调用太晚，已返回成功，负向断言失败；不称取消保护失效已被复现 |
| system-edge08/09 | 注册/断言/验签/浏览器取消及提交口令后的 Activity Back dispatcher 取消得到拒绝结果；扩展整批未通过，无最终冷读/无晚写证明 |

扩展驱动现在等 Android 页面焦点稳定后才切换模式，确认系统 Home 取得焦点后再恢复浏览器读取后台结果，并有 180s 总期限；本地脚本语法检查通过，最终修改没有重跑设备成功。Activity Back dispatcher 的提交后取消与浏览器 AbortController 是两个具体触发，不能泛化成任意签名时刻的取消保证。Activity 重建、锁定和进程销毁的完整系统验收仍开放。

MuMu 的官方 Edge ARM64 包通过翻译运行。system-edge09 日志记录 Edge 图形子进程 PID7952 原生 signal11 崩溃和 Chromium renderer/GPU crash；之后 Edge 黑屏、后台 JavaScript 响应未完成。软件渲染 flags 更新和 Edge 重开命令被自动审批拒绝，仅返回 `blocked by policy`，整条命令未执行，未尝试绕过。未关闭 TLS、改代理或放宽证书来源规则。

原生 Android 应用正向验证需由可控制的 HTTPS RP 发布精确测试包证书的 assetlinks.json。用户确认没有测试域名。现有本机合成 DAL/证书策略与此前 12 项 API35/MuMu 边界检查继续作为历史证据，不能冒充真实原生应用联网 DAL 正向验收。未新增域名发布、用户账号或用户库操作。

## 签名与环境归属

下载文件实际上是单体 ARM64 APK，包名 com.microsoft.emmx、code434105305。APK SHA256 `84A9F9693B23C441A090E17E2C5AE5D1B699EE3E58FBC12CC7E16D958CF6CA93`；证书 SHA256 `01e1999710a82c2749b4d50c445dc85d670b6136089d0a766a73827c82a1eac9` 与已有生产 Edge release pin 相同。已安装的 CREDENTIAL_MANAGER_SET_ORIGIN 实际 granted=true，Owner0 未安装此包，仅自有 guest10 安装。实际 CDP 报 EdgA157/com.microsoft.emmx，chrome_devtools_remote socket 已观察；Edge 使用 chrome-command-line 参数文件。保留签名核验、来源/HTTP Range/ETag 下载证据及最初截断下载。

复用实例 2，实际自启 MuMuNxDevice PID68220 和 startTicks 逐项核验；自有 guest10 为 Monica_KmpFinal_20261118，原仅 Owner0。用户先前已授权的临时 adb_enabled0→1 这次成功，原 proxy=null，未改代理。最终 cleanup-20261118.json 确认 ADB1→0、原 debug/credential 设置恢复，flags、UI/屏幕观察文件及15584转发移除；仅卸载访客10的 Edge/KMP/测试包，切回0、停止并移除10，再停止自启实例2。Owner0、原停止的0/1实例、数据盘和原ADB5037均保留；无残留本地浏览器驱动进程。

## 最终冻结回归与结论

integrated-edge-full01：205 套件、1189 项，失败/错误/跳过均0；runner194.439s，联合 Windows 分发/Android 编译3m32s。1961个源/配置输入逐项未变，220分发文件哈希、包含修正格式化器在内的6个关键成品类与编译输出一致，两份安装/卸载脚本与源字节相同，原生 launcher/java.exe 在包内。此前 integrated-full01 的1189/1189/4m26s及全部失败仍保留，最新完整回归不改写历史。

当前 epic 5/7。Android 调用方/lease 接线和实际共享确认已完成，冻结/成品核对已完成；第5项完整系统/原生验收、第7项最终集成依赖门控继续开放，正式 provider 默认 disabled，未达到完整商业发布条件。更广 Hello、原生桌面、OEM/R8 与平台功能同等性限制保留。本轮未提交、推送、发布、创建代理任务或交付安装包。

机器可读结果为 android-provider-edge-20261118-result.json。原始证据在本地 `.codex-tasks/20261118-kmp-credential-product/tasks/android-provider/raw/mumu2-final02/`、`raw/edge-cbor-*`、`raw/edge-lifecycle*`、`raw/integrated-edge-full01*`；最终归档核对脚本为 tasks/android-provider/finalize-edge.py。
