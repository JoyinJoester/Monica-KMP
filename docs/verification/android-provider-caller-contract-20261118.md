# KMP Android provider 调用者契约 — 2026-11-18

本轮接管后仅修改 Monica-KMP 和本地证据。Android provider 仍在 Manifest 中禁用，系统功能尚未开放。本报告验收调用者／请求契约基础，不验收完整系统注册／签名。

旧 origin 解析移除 request JSON 参数，改为后台读取系统 CallingAppInfo 并与 PackageManager 当前安装证书逐字节比较。只支持单个当前 signer；轮换后的当前单证书可处理，多当前 signer 暂拒绝，历史证书不能代替当前证书。委托浏览器必须调用 AndroidX getOrigin(allowlist)，另核验包名与 release 签名名单和 HTTPS origin/RP关系。名单仅包含原 Android 公共名单中的稳定 Chrome／Edge 两个 release 条目，无 debug／未知浏览器授权。本轮没有对官方浏览器证书安装或系统调用做实机证明。

原生应用需要精确 RP 的 HTTPS /.well-known/assetlinks.json 声明 delegate_permission/common.get_login_creds，并同时匹配 android_app、精确包名和当前证书 SHA-256。原生 client-data origin 为 android:apk-key-hash: 加当前证书摘要。拒绝 public suffix/IP/localhost，HTTP、重定向/includes、错误状态/类型、不可读/无匹配及超限响应；最多256KiB／128声明，5秒连接/读取、8秒总时限，DNS拒绝本地/内网/组播/部分保留地址，取消关闭OkHttp调用，不缓存授权。关联返回前再读当前安装证书。本轮只验证解析和地址策略，未对真实网络服务器、证书轮换、系统CancellationSignal或OEM行为进行实机验收。

新增进程内一次性请求 lease：随机ID，绑定完整JSON摘要、clientDataHash副本、调用者/site、操作种类、选择的记录ID、会话代与有界期限。替换任一项撤销；一次领取、一次发布，取消与发布共用锁，晚到／重复响应不发布。lease 不保留记录对象、私钥或密码。此契约尚未接入 Service、PendingIntent 或 Activity；不能把其单元测试当作当前系统入口已具备这些保证。

旧 Activity 的origin核验提前到创建Keystore密钥前。旧响应路径若收到与实际返回clientDataJSON不同的系统clientDataHash，明确拒绝，不能签署一个摘要却返回另一份JSON；这暂时不支持由浏览器独立构造的不同clientDataJSON。旧主线程runBlocking、保留记录、独立Keystore签名、Boolean验证及缺少最终锁代／生命周期门控仍需整体替换。共享软件引擎仍只接受web origin，尚未连接已验证Android原生关联。

| 验证 | 结果 |
| --- | --- |
| caller-contract01 | DNS接口误作SAM，桌面编译失败，3m23s；测试未执行，日志及1956输入保留 |
| caller-contract02 | 14套件、99/99，无失败/错误/跳过；新增14契约方法通过 |
| 冻结与构建 | 1956输入未变；Windows分发及KMP Android编译通过，16m 53s；打包新增类与编译输出一致 |
| 原 Android 对照 | 8文件哈希未变；两个浏览器release条目精确来自只读名单 |

新增测试含独立SHA-256 origin核对、错证书/包名/关系/JSON类型/大小/地址拒绝、外部client hash不匹配拒绝，以及真实JVM线程的取消后晚到与8线程重复发布门控。现有软件密钥引擎、确认、浏览器、Android加密ZIP互通及安装资源相关方法在同批通过。此次为相关回归，未重跑全量1166方法或真实Chromium集成；此前全量1165/1166及修后85/85、Chromium native13证据继续按其原始输入范围保留，不能称单次全量全绿或泛化到本次全部源码。

下一步：Service/PendingIntent接入完整选项与一次性lease，连接共享确认／当前MDK证明／软件密钥引擎，处理可信原生origin和外部clientDataHash，再做API34+真实系统验收；公共API32无法覆盖。原生Windows鼠标／键盘／Hello及整体发布要求仍开放。凭据epic5/7，Android子任务1/5；第2步保留IN_PROGRESS。本轮无设备操作、正常浏览器注册、前台输入、系统认证提示、用户数据、提交／推送／发布或安装包交付。
