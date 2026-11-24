2026-11-24：托盘菜单及全局填写窗的外缘改用 Windows 原生 DWM 圆角，由系统合成器平滑裁切。窗口在显示和焦点监听安装前准备原生句柄；原有 AWT 二值形状裁剪仅作为旧系统及其他桌面的回退。Compose 弹窗外层完整绘制主题底色，避免系统圆角与内部 Material 圆角之间出现白色空隙。

用户提供的两张截图及实际原生基线已查看。DWM 单独替换的 prototype02 虽返回 HRESULT0，但填写窗仍有四角白色三角，不计成品；prototype01 的瞬态窗口未完成捕获也保留。生产实现采用系统圆角并补齐底色，没有使用原型中的临时焦点监听移除。授权、锁代、目标、过期和显式填写逻辑保留。

`popup-corners-final01` 串行构建、桌面专项测试与隔离打包通过，805.165s；44/44，无失败、错误或跳过。构建期 1464 个输入哈希一致，单 worker、2 CPU、2560MiB，未修改全局 Gradle 配置。覆盖托盘/填写交互、键盘、事件派发、会话策略和已修复的定位/DPI/边缘问题。

`native-corners-final01` 使用最终打包生产 Controller，真实 Windows 150% 显示器隐藏图标点击通过。菜单与填写窗的水平偏差均 1px，向上间距均 13px；事件送达后移动鼠标仍保留锚点。两个原生窗口均无显式 AWT shape，DWM corner preference=2、读取 HRESULT0。位于系统圆角内、旧内部圆角外的四角采样与窗口底色差值均0，确认白色空隙消除；两份普通尺寸及原始物理分辨率截图已保存，并实际查看普通尺寸两张及物理分辨率菜单。该夹具没有库、账号或真实填写，不注册热键；结束已移除其托盘图标并关闭进程。

生产 JAR SHA-256：`f467e436004bf305d116937ea12f2fe4e346bb060d5c2224523d9b3ca95fe97a`；打包 JAR 与构建输出一致，7446 个生产 class 逐字节一致。原始日志、XML、输入冻结、原生事件/窗口/API/像素检查在 `D:/MonicaEvidence/20261124-kmp-popup-corners/` 与既有 `20261119-kmp-complete-pc/raw/`。定位前序报告为 `kmp-pc-tray-anchor-20261124.md`，失败和阶段 JAR 保留。

本地可编辑 Canvas 的两个页面已采用、预览并验证菜单进入填写窗。Canvas JSON、完整链接及截图只留忽略的 `docs/design/20261124-popup-corners/`；早期原型截图在定位阶段的忽略目录。图片不入库，本报告不引用图片链接。

新版包在 `D:/MonicaEvidence/20261124-kmp-popup-corners/distribution/main/app/Monica KMP/`。本地预览 cfg 仅额外指定既有合成测试数据目录 `D:/MonicaEvidence/20261124-kmp-compact-menus/native-workspace-fixture`，未改源码或写入数据。`open-preview.ps1` 会在旧预览仍运行时退出，要求保存并从托盘退出，防止同时打开同一测试库。旧 PID30992、数据和草稿保留，未强制关闭或覆盖旧安装目录。

实际原生视觉验证限当前 Windows 150% 显示器和锁定状态；其他 DPI/多屏/四边任务栏为几何验证，旧系统及其他桌面的形状回退未作本轮真机视觉认证。仅 desktopMain 的两处相关修改，无 Android 构建或设备操作、真实库写入、提交、推送或发布。
