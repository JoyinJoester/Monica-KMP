# KMP Android provider MuMu continuation — 2026-11-18

按用户要求改用 MuMu，复用已存在的实例 2（Monica Release Upgrade Test，Android 15 / API35），只创建合成测试访客 10。相同主包／测试包的 12 项平台边界方法全部通过，runner 46.296 秒、驱动 47.733 秒。不是新增 12 个不同方法，也不等于完整系统网页验收；凭据 epic 仍为 5/7，正式 Manifest 的 provider 仍默认禁用。

主包 SHA256：`DD488799758DA0459A7A15164117C1F7245894A092EAEA16DE3ED93182546EAF`。测试包 SHA256：`A516B9FF368FBA5218167D4D050C41B968EA38179804DEBE20FEE6D9C74A6182`。沿用 android-boundary-final04 构建；本次没有新增生产代码修改或构建。冻结输入核对见同名 JSON。

Chrome 下载先取得 ARM32 bundle；签名核验通过但完整安装因 ABI 不匹配失败，基础 APK 缺 split 的失败也保留。最终经 APKMirror 正常下载取得 Chrome 158.0.8127.42、code 812704208 的独立 x86_64 APK，安装前核验 Google 生产证书 SHA256 `f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83`。APK SHA256 为 `E3BD8833E0ED9223EC8BA7917507F2B320B51061C0E872E41987843C7094B0A3`。实际 dumpsys 显示 `CREDENTIAL_MANAGER_SET_ORIGIN: granted=true`；未放宽生产允许列表。

MuMu 原网络无全局代理。Chrome 仍停在首次使用页面，15582 调试转发返回空响应。公开 Chromium CommandLineInitUtil 源码要求 debug_app 匹配且系统 ADB_ENABLED=1 才读取 `/data/local/tmp` 测试参数；MuMu 实际 ADB 已在线，但该标记为 0。自动审批两次拒绝临时设为 1，第二次发生在用户明确授权之后，两次均仅返回 `blocked by policy`、没有详细理由。两条命令均未执行，标记始终为 0；没有绕过拒绝、接受首次使用条款、关闭 TLS 校验或修改代理。MuMu 上独立系统浏览器 fixture 尚未启动，没有系统注册／断言／取消／后台成功计入。现有完整浏览器驱动和真实系统夹具保留，仍待允许的测试环境支持。

只修改本地驱动和说明：运行脚本支持 mumu2、按 PID／启动时间确认归属，恢复脚本保留原设置、用户和实例。直接 headless 启动的 OTA UUID 对应失败保留；随后通过官方 Manager 正常启动并隐藏窗口，未修改磁盘 UUID。清理首次被 PowerShell 数组条件拦截，未删除任何用户；修正判断后默认 uninstall 因 user0 未安装返回失败，再明确指定自有 user10，最终清理成功。前序失败没有算作通过。

最终恢复原 credential_service／primary、debug_app／wait_for_debugger，移除自有 Chrome 参数文件、UI 观察文件和 15582 转发。只卸载自有访客 10 的 Chrome／KMP／测试包，切回 0、停止并成功移除 10；原用户 0 保留。按实际 MuMuNxDevice PID44664 与启动时间核验后停止本任务启动的实例 2，原实例 0/1 保持停止，原配置与数据盘保留。ADB5037 的原 PID3824 保留。没有 Windows 前台键鼠、用户库／真实账号操作、提交／推送／发布或安装包交付。

本地原始证据：`.codex-tasks/20261118-kmp-credential-product/tasks/android-provider/raw/mumu2/`。此前 API35 AVD 的代理失败及 12 方法结果见 android-provider-device-boundary-20261118 报告，属于历史环境。当前菜单为单层；未来二级菜单按 desktop-submenu-interaction 文档执行三角区内停止超过 1.2 秒才切换同层项的规则。

后续2026-11-18用户改用Edge：已取得真实系统浏览器基础正向19.818s，修复非规范CBOR并完成最新1189项全量/3m32s/220成品冻结核对；扩展生命周期/真实原生DAL仍开放。MuMu2新session清理ADB0、guest10移除、15584/flags恢复、自启实例2停止完成。详见android-provider-edge-20261118.md；本报告原有Chrome与12项边界结论作为历史保留。
