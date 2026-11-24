> 历史记录：本文截至2026-11-18下午的结论已被2026-11-19接管核对更新。最新状态见android-provider-lifecycle-20261119.md及credential-integrated-acceptance-20261119.md；下文失败和旧包范围原样保留。

# Credential integrated acceptance — 2026-11-18

最新完整回归 integrated-edge-full01 通过：205套件、1189项，无失败/错误/跳过，runner194.439s；联合 Windows 分发及 Android 编译3m32s。1961个冻结输入逐项未变，220个分发文件有哈希记录，6个关键成品类（含修正的 PasskeyWebAuthn）与本次编译输出字节一致，两份 v2 安装/卸载脚本与源一致，原生 launcher 和 java.exe 在包内。

已用官方 Edge157 在 MuMu API35 自有访客10跑通真实系统浏览器注册/断言与两次共享口令证明。system-edge02整例19.818s通过；独立校验 origin、RP、挑战、UP/UV、零计数和ES256签名，浏览器取消、系统Home后的拒绝以及一个加密记录的新服务重开读取均通过。生产 none attestation 的 CBOR顺序问题在旧代码/严格独立解码器上先失败，再仅改字段顺序；102项相关回归通过。没有放宽TLS、签名、来源或口令门控。

这是基础系统浏览器范围的通过结果。后续扩展的提交后取消/锁定/Activity.recreate整批未通过；Edge ARM64图形子进程在MuMu上有真实native crash，软件渲染准备/重开被自动审批拒绝。用户确认没有可控制的HTTPS测试域名，真实原生应用/RP联网DAL正向验证仍无法完成。正式Manifest提供器继续disabled，凭据epic仍5/7。

| 要求 | 当前证据 | 结论与边界 |
| --- | --- | --- |
| 网页origin/RP/完整选项 | 请求/站点契约与最新1189全量回归 | 自动化通过；JSON不建立Android caller身份 |
| Android当前包证书/release pin | 既有API35/MuMu边界、实际Edge安装签名和系统origin权限 | 门控通过；允许列表未放宽 |
| 原生Android DAL | 精确合成DAL、公共地址/HTTPS/重定向/include/有界读取策略 | 策略已验；真实RP正向未验，用户无测试域名 |
| 便携P-256软件私钥 | 独立JCA/Node验签、加密持久与新服务重读、全量回归 | 受支持软件密钥通过，不宣称硬件绑定 |
| clientDataHash/签名/UP/UV | Edge系统注册/断言与独立浏览器返回验证 | 基础真实系统浏览器通过，摘要使用不变 |
| 账号/操作及口令确认 | 实际Compose自动化、Edge系统选择器/共享确认/两次证明 | 已接线且基础正向通过 |
| 取消/锁代/记录代/迟到回调 | 引擎/controller/lease回归、Edge02浏览器取消与后台拒绝 | 自动化及基础触发通过；扩展整批/进程销毁仍未验收 |
| Windows浏览器原生连接 | 既有native13真实宿主与未改扩展脚本 | 历史创建/断言/填充/三次签名前取消通过，submit0；本轮未重跑 |
| 安装/撤销边界 | 成品/源脚本一致及既有独立契约 | 仅显式v2安装、保留旧注册，无用户浏览器注册/开机启动写入 |
| Android软件Passkey归档 | 既有AndroidPasskeyArchiveCompatibilityTest与当前全量回归 | 受支持软件密钥/绑定；外国alias只加密保留 |
| Android系统create/get | Edge02完整例19.818s、独立验签/加密重读 | 基础浏览器通过；完整系统/原生目标仍开放 |
| Android完整生命周期 | Edge03-09扩展失败、真实Edge图形子进程crash | 提交后Back取消有拒绝结果但无最终整批冷读；锁定/重建/进程销毁未通过 |
| Windows Hello | 既有自动化及DeviceNotPresent探测 | 当前真实PIN/生物/冷启仍开放 |
| 更广原生桌面/OEM/R8/平台同等性 | 既有代表性证据及本次Compose回归 | 不能由凭据回归泛化完整原版复刻 |
| 二级菜单指针意图 | desktop-submenu-interaction.md | 当前单层；真实层级采用三角区内停住超过1.2s才切兄弟行 |

发布结论：尚未达到完整商业产品验收条件。第5项的实现/共享接线及最终冻结检查已完成，完整系统/原生验收仍失败；第7项的需求审查、当前完整回归与成品检查已完成，但最终集成验收依赖第5项，因此两项仍IN_PROGRESS。细节见 android-provider-edge-20261118.md 与同名JSON，不缩小原目标来关闭epic。

历史保留：首次integrated-full01同1189/1189、runner234.656s、4m26s及五类成品核对；此前browser full13的1165/1166和final14的85/85；API35/MuMu边界12项；Chrome代理/TLS/审批失败及清理；Android系统夹具counter0/useCount1修正；Edge首次非规范CBOR、后续焦点/取消等待/图形子进程崩溃与失败整批。新回归不改写这些记录。

最终MuMu2清理：ADB1→0、原global/secure设置恢复、自有参数/UI/屏幕文件和15584删除，切0并仅卸载/停止/移除自有guest10，停止本次PID68220实例2。原Owner0、实例0/1、配置与数据盘及ADB5037保留。没有用户账号/库、Windows前台输入、提交/推送/发布或安装包交付。

自动审批拒绝了自有Edge软件渲染参数修改及重开，仅返回blocked by policy，无详细原因；整条命令未执行。ADB授权修改和最终恢复均实际成功，不称全部权限全面恢复。机器可读结果为credential-integrated-acceptance-20261118-result.json；此前结果另外保存在tasks/acceptance/raw/pre-edge-final-result.json。
