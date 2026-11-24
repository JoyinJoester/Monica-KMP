# KMP Android provider 共享引擎接线 — 2026-11-18

接管后继续仅修改 KMP 与本地证据。此阶段替换旧 Android Activity 的独立 Keystore 签名、Boolean 验证与主线程 runBlocking，接入已经过当前 MDK 密码证明的共享软件 Passkey 引擎和确认界面。provider 的 Manifest 默认仍禁用；本报告验收源码接线、共同引擎与 Windows 浏览器回归，未验收 Android 完整系统创建／使用。

已验证的 Android 关联被封装为不可复制的证明，才能进入共享引擎。普通调用者构造器继续只接受 HTTPS web origin，不能通过任意 android: 字符串开放原生签名。原生应用的 client-data 使用已核验当前证书摘要和包名，RP 必须与关联相同。可信委托浏览器须提供系统 32 字节 clientDataHash；复制该值后直接签署，按 Android 官方 provider 契约返回 JSON 占位值，由浏览器保留原始 clientDataJSON。此前调用者契约阶段的“不同摘要直接拒绝”旧响应实现已经被本阶段替换。硬件 alias／未知材料仍不可作为可迁移私钥。

Service 在后台核验调用者和站点，只准备公开候选。每项系统选项对应完整 JSON／clientDataHash、当前会话代和记录 ID 的一次性 lease，使用随机 URI 和 FLAG_ONE_SHOT；取消、clear、销毁和响应共享门控，回调最多一次。注册表有界且只在进程内保留公开请求元数据，进程重建不恢复旧授权。Activity 必须完整匹配真正的系统 request，不能凭 Intent extra 换选项；确认候选限定在原先选择的记录，复用当前语言、主题、界面比例与系统字号。后台、返回、重建、新 Intent、调用者包变化、锁定与晚到响应均撤销，最终 Main 线程交付再次检查前台／会话／lease。PackageManager 与系统回调之间仍无跨进程原子事务，不能宣称不存在所有跨应用竞态。

| 验证 | 结果 |
| --- | --- |
| shared-provider01 | 16套件108/108，无失败／错误／跳过；1959输入冻结未变 |
| 联合构建 | Windows分发与KMP Android编译通过，5分02秒 |
| 新增方法 | Registry 4项、原生／浏览器独立签名与冷读4项、确认记录限定1项 |
| 新成品 Chromium shared-provider-native01 | 7请求、4操作、2填充；独立签名、三次签名前取消、DOM替换／导航／切标签拒绝、加密冷读通过，提交0次；注册恢复 |
| 成品一致性 | 引擎、调用者、已验关联、确认控制器、lease及Registry六个类与编译输出逐字节一致 |

Android 原生 client-data 和外部浏览器摘要签名由独立 JCA 校验；原生软件凭据经真实加密存储与新服务重开后仍可签名。浏览器摘要复制后修改原数组不会改签名输入，返回占位 JSON 的摘要不会被误用。上述 Android 引擎方法目前在桌面 JVM 运行，不能替代 Android PackageManager、系统 selector、PendingIntent 与 Activity 真实生命周期验收。

Chrome 使用生产扩展脚本的字节一致副本，仅测试 host 名不同；独立 fixture 的显式选择／证明仍是合成测试动作，不称实际主窗口与网站的完整原生人工操作通过。本阶段未重跑全量1166方法；先前 full13 的1165/1166和修后final14的85/85、caller-contract01编译失败／caller-contract02的99/99及全部原日志保留。报告按各自冻结输入解释，不能称单次全量全绿。

下一步为 Android 实际平台与入口边界检查，以及独立合成 RP 的系统创建／使用、取消／背景／锁定／进程销毁。已发现并复用现有 Pixel_Fold_API_35（x86_64、16KiB镜像），以只读、无窗口、无相机／音频方式启动，避免新建 AVD 或操作公共API32。设备验收尚未在本报告中计通过。默认 provider、完整 Android 功能／数据互通、Windows原生键鼠／Hello与整体发布验收继续开放；凭据epic仍5/7。本阶段无用户账号／数据库、正常浏览器配置、前台键鼠、系统认证提示、提交／推送／发布或安装包交付。

官方契约依据：[Android Credential Provider 文档](https://developer.android.com/identity/sign-in/credential-provider)，本地保存的页面标注更新于2026-10-30。此前调用者／DAL／证书边界见 [调用者契约阶段](android-provider-caller-contract-20261118.md)。

后续实际API35边界12/12与未通过的系统网页尝试见[设备边界报告](android-provider-device-boundary-20261118.md)。共享接线仍不等于完整系统验收。
