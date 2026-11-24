# KMP Windows：受保护 Steam 在线来源（2026-11-23）

已接通受保护 Bitwarden 项目的独立在线访问确认、两分钟访问期限、原附件会话替换的新密码确认和结束访问入口。接管后的 UI 缺失按钮测试已通过完整受影响回归。此记录验收 Windows 合成场景增量，完整 PC/Steam 对齐仍在执行。

## 行为

读取授权只绑定一个完整原生项目、密钥、账号、设备、会话、导航及加密文档；有效期120秒。已有 Guard/详情显示证明不能授予在线访问。每次保存会话都要求新密码，沿用已验证的完整附件替换、加密恢复点、冷对账及历史流程；未知远端结果不自动重放。多请求写入不承诺跨客户端原子性。

取消、锁定、来源切换和后台撤销访问。新申请还绑定详情版本，关闭详情后迟到读取不能发布来源；已建立的 Steam 来源可以正常离开 Provider 详情并进入 Steam 页面。没有创建本地明文账号镜像。

大字号写入确认采用最多400dp的滚动说明区，密码框和确认/取消按钮在外部保持可达。五语言均实际滚动并断言密码框可见，空密码禁用确认，鼠标右键不提交，Enter提交一次，Escape/取消后重开密码为空，延迟请求返回不能恢复被取消的访问。

## 验证

`steam-online-affected06`：**314/314方法、58套件**，无失败、错误或跳过；runner **103.979秒**，串行构建/Windows distributable **187.315秒**。1,374个输入在构建前后及最终审计一致。25个不同的编译/打包类（原审计类列表重复列出NativeSteamSource，现已去重）、完整主JAR、200条编译文案及15个打包CVR一致；200个固定native路径、2个二进制夹具及3个Android源码引用一致。

Windows主JAR SHA-256：`ec5bf8582a9f1bbc43e69aae6125ef35c975c7490ff94f4fe6e8c6279892ba91`。

最终生成的五语言1.5字号深色读取/写入/滚动后共15图，以及英文正常字号浅色在线页1图均查看；单张原图和最终联系表分别用于检查细节与滚动前后布局。初始说明可滚动，未将整个说明区声称为一次全部可见；密码及操作按钮始终可见。截图/可编辑Canvas只留忽略design目录。Canvas三页的先前实际预览记录继续保留。

核验器与结构证据位于任务目录：`audit-service.py`、`online-package-audit.py`、`online-state-evidence.json`、`online-visual-review.json`。原始日志/XML/冻结输入保存在本地任务raw目录。

## 失败与诊断

- `steam-online-state01`: exit 1, 221.087 秒。
- `steam-online-ui01`: exit 1, 84.546 秒。
- `steam-online-detail-red02`: exit 1, 79.942 秒。
- `steam-online-visibility-red03`: exit 1, 80.415 秒。
- `steam-online-ui04`: exit 1, 250.605 秒。
- `steam-online-diagnostic05`: exit 0, 89.067 秒。

lease01的JUnit返回值和state01的缺失导入在前序修正；ui01 24/25包含两条实际UI通过，但详情关闭后迟到来源发布失败。detail-red02在读取返回前直接证明旧审阅仍有效；增加详情版本绑定后现已通过。visibility-red03直接证明大字号密码框不可见；固定密码框后五语言滚动验证通过。

ui04仍为24/25：实际Provider→Steam路径在状态完成后没有立即找到刷新会话节点。保留原源码后，unchanged-production diagnostic05运行同一五语言路径通过，缺失时的诊断探针未触发，因此没有证据把这项认定为已定位的生产页面故障。测试现在等待真实按钮节点进入语义树，再严格要求可见/启用；没有改生产渲染、安全断言或延长原状态等待。临时DEBUG已删除，最终完整回归通过。所有旧失败回执、XML与原源码继续保留。

## 限制和剩余任务

本轮仅合成加密账号、注入transport及生产Compose鼠标/键盘事件；未用真实用户库/云账号或验证多客户端竞态、真实IME、新平台/OEM。没有新Android构建、安装或ADB操作。

官方Computer Use可列出现有MuMu窗口，但只读`get_window_state`再次返回“Computer Use was not approved to use mumunxdevice”。没有切用户、点击模拟器、启动/停止实例或改数据盘；不经其他Windows UI工具绕过该拒绝。此次没有MuMu视觉验收，旧黑图也不计通过。

Epic 2/11、Steam 7/9、子任务5/7；完整MuMu视觉比较和最终全流程验收未关闭，其余PC模块继续开放。未提交、推送、发布或交付安装包。
