# KMP Android 凭据提供器设备边界 — 2026-11-18

后续按用户要求切到 MuMu 的测试与环境恢复结果见 [MuMu continuation](android-provider-mumu-20261118.md)。本报告保留原 AVD 阶段的历史事实。

本轮继续原会话，仅修复 KMP 测试夹具、补独立浏览器系统验证驱动并保存证据。最终 Debug 主包与测试包构建通过，API35 的12项实际平台边界方法全部通过；完整系统网页创建／使用尚未通过，提供器在生产 Manifest 中仍默认禁用。凭据 epic 保持5/7，不能据此宣布商业产品或 Android provider 完成。

| 验证 | 结果 |
| --- | --- |
| 最终构建 android-boundary-final04 | 15s，主包与测试包均通过 |
| 最终 API35 / x86_64 / 16KiB镜像 | 12/12，runner 49.778秒，无失败／错误／跳过 |
| 首次有效设备批次 android-boundary03 | 同12个不同方法通过，runner50.608秒；不是另外12个方法 |
| 冻结输入 | 1961文件未变；其中1958与已通过shared-provider01阶段完全一致 |
| 本轮源文件增量 | 仅2个Android instrumentation源文件；已验共享生产代码未变化 |
| 原 Android 兼容性对照 | 8个既有引用文件哈希未变；未写主版或F-Droid |

实际 Android 检查包括当前已安装包签名与独立证书 origin 对比、不同证书不能冒用包身份、AndroidX getOrigin 使用生产 release pin 拒绝测试包委托 origin、精确包／证书的合成 DAL 关联，预取消 create／clear 无回调、clear 撤销请求且只回调一次，无归属／无真正系统 request／旧进程 token／不同操作的 Activity 拒绝。两个实际 Android 软件引擎方法检查加密磁盘新服务重开与独立平台 JCA 签名，以及原始委托浏览器摘要直接签名／占位 JSON。这些方法里的 Service 是直接调用，DAL及允许测试包的名单是明确的本地夹具；它们不等于系统 binder、selector 和网页的完整创建／使用，也不验证远端生产 DAL 可用性。

独立系统驱动使用设备现有官方签名 Chrome124，没有虚拟认证器或扩展。该版本需其公开 upstream WebAuthenticationAndroidCredMan功能开关；已保存原始源码和作用于只读测试实例的设置清单。网页内容由测试驱动提供，私钥验证使用独立 Node crypto。测试仅在显式systemBrowserFixture参数、自有guest10和原库文件不存在时运行；普通测试不会创建替代库或切换 provider。组件临时启用与恢复发生在测试代码中，生产默认未开放。

system-browser01中Chrome返回NotAllowedError，说明网页存在TLS证书错误；没有到达KMP确认、没有注册／签名成功计入。随后的真实网页探针报告ERR_PROXY_CONNECTION_FAILED，虚拟机原有本机代理127.0.0.1:18894不可连接。自动审批分别拒绝清除虚拟机全局代理及Chrome no-proxy-server覆盖，仅返回blocked by policy，没有详细理由。两条命令均未执行，未关闭证书校验或重路由绕过拒绝。原代理服务信息已向用户请求；完整系统响应、取消、后台、锁定、进程重建与实际RP关联仍待验收。

完整失败保留：android-boundary01缺candidateQueryData导致编译失败（2分50秒，未执行测试）；android-boundary02构建18秒通过但设备驱动的PowerShell换行截断，两个包安装成功后没有执行测试；改用参数数组后android-boundary03通过。独立系统测试的浏览器拒绝和instrumentation断言失败均保留。最终15秒构建包含显式运行条件后的夹具，同12个边界方法再验49.778秒通过。没有重跑全量桌面测试：1958个既有共享输入逐项匹配已验shared-provider01；唯一原有输入差异为composeApp/build.gradle.kts，前阶段已新增Android instrumentation依赖与runner设置，匹配接管时android-boundary01快照，本轮未改。108/108及Windows真实原生浏览器结果沿用并注明属于上一阶段。首轮报告校验发现该构建配置差异并失败，修正1959一致的草拟表述后重验；没有将差异忽略。

清理已核对实际AVD名称、PID及启动时间：恢复guest10的原credential选择，清除本任务Chrome调试／参数文件及15580转发，切回0。首次移除10失败，确认10已停止后重试成功，保留0/11。随后停止自启的readonly/headless Pixel_Fold_API_35 / emulator-5580 / PID57360；注册与配置SHA未变，保留基础数据盘及原5037 ADB，公共API32未操作。只读overlay内的临时修改随退出丢弃。原始清理失败和最终回执都保留。

本地原始证据位于`.codex-tasks/20261118-kmp-credential-product/tasks/android-provider/raw/`。主包SHA256：`DD488799758DA0459A7A15164117C1F7245894A092EAEA16DE3ED93182546EAF`；测试包SHA256：`A516B9FF368FBA5218167D4D050C41B968EA38179804DEBE20FEE6D9C74A6182`。没有真实用户库／账号、Windows前台键鼠、OS认证提示、提交／推送／发布或安装包交付。
