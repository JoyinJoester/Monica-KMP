# KMP Windows：Steam Bitwarden 历史恢复验证（2026-11-23）

已连接真实 Steam 和 Provider 页面的独立历史入口、版本审阅、单次恢复确认、进度/取消以及每次独立的受保护密码确认。此记录仅验收该增量，不关闭完整 PC、Steam 或 session-writeback 子任务。

## 行为与边界

恢复核验所选完整历史记录、账号/设备/密钥、两份留存密文哈希和文件 MAC，再比较完整当前 native cipher 与所选最终版本，包括修订、未知属性、其他附件和字段顺序。只规范化对象键、附件顺序及附件运输 URL。原始 maFile 使用精确留存字节，不重新编码会话；没有 SteamID 或使用本地身份的原文件也可恢复，真实授权身份与恢复目标身份分别绑定。恢复创建新操作、新密文和当前版本的恢复点，保留旧历史；再恢复新历史可回到恢复前的完整会话。

普通会话写入和历史恢复共用完整替换协调器。分配、上传、移除及最终发布阶段继续保留原门控与只读冷对账；未知 DELETE 不重放。Android attachment DELETE 没有通用修订 CAS，前后证明和恢复数据保留不能保证多客户端跨请求原子性。

受保护历史可在未显示秘密的占位项上进入新的密码确认；这只是允许申请本次证明。服务仍为精确恢复操作核验新密码、完整当前项目和两份文件 MAC，旧 Guard/显示授权不可复用。关闭、后台、主页、来源切换、新审阅和迟到请求撤销旧确认；已发布的恢复材料保留，历史读取不能解除其他未确认写入。

JVM Steam 恢复/历史新增独立 `steam-replacements` 存储：64 个 UUID 密文文件、256 MiB 总额；每个账号仍在 32 条历史时拒绝新操作，不自动裁剪历史。通用 4 文件与维护 32 文件预算保持原值。旧位置只原地回退读取，不迁移、覆盖、遮蔽或删除。其他平台的默认接口回退未在本轮编译/设备验收。容量耗尽可能保留已写入的自有孤立密文，但不会开始远端分配；不承诺自动回收所有孤立文件。

## 最终验证

`steam-history-affected-final01` 完成 **301/301 方法、55 套件**，无失败、错误或跳过。Runner **99.793 秒**，串行构建/Windows distributable **114.649 秒**。**1,362** 个源码输入在运行前、后及最终核验时一致。此前 `steam-history-ui03` 的 48/48 聚焦测试通过，实际五语言指针/键盘路径和受保护 Provider 历史密码路径已执行。

18 个当前编译类与打包类、整个主 JAR、170 条实际编译文案和 10 份打包 CVR 一致；200 个固定 native 路径、2 个二进制夹具与 3 个 Android 引用源码哈希一致。完整 Windows 主 JAR SHA-256：`08871450ace995ec05ec10d096e6fe7c08faa70257aeec797540588bb50eb8a7`。

五种语言的 1.5 字号深色恢复审阅原生 Compose 图逐张查看，标题、原版本、完整说明及两个按钮均未裁切；最终回归生成的字节与已查看图一致。真实点击入口、滚动列表项、右键不提交、Shift+Tab/Enter 单次提交、Escape 返回、密码取消/重开为空、恢复完成关闭、旧确认重用拒绝和取消后迟到分配保持 pending 都有断言。仅五张恢复审阅截图；历史列表、密码和进度另有真实交互断言，不能将其称作独立视觉截图。可编辑 Canvas 三页已逐页预览；草图和 native 截图只留本地忽略 design 目录。

核验器及结构证据：任务目录 `audit-service.py`、`history-package-audit.py`、`history-state-evidence.json`、`history-visual-review.json`；原始回执与冻结输入在本地 `D:/MonicaEvidence/20261119-kmp-complete-pc/raw/`。

## 保留的失败

- `steam-history-service01`: exit 1, 269.664 秒。
- `steam-history-diagnostic02`: exit 1, 83.144 秒。
- `steam-history-location03`: exit 1, 243.835 秒。
- `steam-history-service04`: exit 0, 304.710 秒。
- `steam-history-ui01`: exit 1, 245.685 秒。
- `steam-history-ui02`: exit 1, 271.686 秒。

service01 47/49：一条测试错误跳过 PREPARED→ALLOCATING，另一条连续恢复触及通用四文件上限。diagnostic02 缩小到普通身份再次恢复、远端写入前失败；location03 的临时异常位置探针证实 `JvmBackupPayloadStore.create` 容量判断，探针已移除。service04 独立预算/旧位置回读及完整历史服务 73/73 通过。UI01 生产编译成功、测试缺协程入口，未运行测试/打包；UI02 45/48，身份缺失夹具错误使用 refresh、Provider 入口无可滚动父容器，以及后续静态审查发现受保护占位附件不可用。修正测试准备/定位和申请密码的 UI 门控后 UI03 与最终回归通过。历史入口从 pending-only 条件拆出，属于静态发现，未将其称作已执行的红测试。原始日志、XML、对应源码与先前全部失败继续保留。

## 尚未完成

仅 Windows/JVM、合成加密 native 账号和注入 transport、生产 Compose 指针/键盘注入；没有真实服务器账号、用户库或多客户端/OEM/新平台测试。没有本轮 MuMu 操作；此前目标拒绝与黑图不计视觉验收，原用户/数据盘/既有实例保持保留。受保护在线 Steam 来源与持续会话授权、完整 MuMu UI/UX 对照、其余全部 PC 模块和完整集成仍开放。Epic 2/11、Steam 7/9、子任务 3/7。未提交、推送、发布或交付安装包。
