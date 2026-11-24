# Credential integrated acceptance — 2026-11-19

当前凭据epic5/7，商业发布验收仍未完成。此次接管完成解绑生命周期修复的证据核对、真实重新执行的1189/1189完整回归及成品冻结核对。第5项完整系统/原生验收与第7项最终集成仍IN_PROGRESS。

| 要求 | 当前结论 |
| --- | --- |
| 请求/网页origin/RP/选项、便携软件密钥、账号/口令确认、浏览器原生连接、归档 | 既有验收与本轮205套件1189项无失败/错误/跳过；不泛化全部原版功能 |
| Android官方Edge真实系统create/get、原始clientDataHash、独立签名 | 最终包system-edge24-final通过45.379s，两个口令证明均延迟至少7500ms |
| Android确认取消、提交后取消、Activity重建、锁库、加密新服务冷读 | 同一最终前台专项通过，具体触发边界见详细报告 |
| Android进程丢失与原库冷启 | system-edge25-death主动终止旧PID10623，关闭重显选择器后网页拒绝；新PID10858独立2.043s冷读通过且库SHA不变 |
| Android真实证书/取消/非法入口/软件签名边界 | 最终12/12不同方法通过46.556s；原生DAL为合成夹具 |
| Android最终包Home/后台/返回Edge | 未验收；前序旧包通过和后续失败分开保留 |
| 原生Android RP线上DAL正向 | 未验收，用户无可控制HTTPS测试域名 |
| Windows分发和Android编译、冻结/安装边界 | 本轮联合3m 36s，1961输入未变/220分发文件/6关键类/2脚本核对；首轮15s缓存检查不算测试 |
| Windows真实Hello、完整原生桌面/OEM/R8/平台同等性 | 旧开放门控保留；无前台输入或认证提示，不能称商业发布就绪 |

Android提供器继续默认disabled。最新完整说明在android-provider-lifecycle-20261119.md，机器可读结果credential-integrated-acceptance-20261119-result.json。11月18日早期完整回归、CBOR失败、后台/Edge图形子进程问题、审批拒绝及有意进程终止均保留。没有提交/推送/发布或安装包交付。
