# Android provider lifecycle continuation — 2026-11-19

接管聊天01a1ec83-cdeb-7563-8408-1eecfa6e7160的中断工作，核对11月18日晚最终设备证据并完成新的冻结回归。当前凭据epic仍5/7：真实Edge前台专项和进程退出/冷读已通过；最终包Home/后台/返回Edge与真实原生应用联网DAL仍开放，正式提供器默认disabled，完整商业目标未完成。

## 真实问题与修复

Android会在查询结束约5秒后解绑CredentialProviderService，而系统选择器或确认Activity此时仍可能打开。此前onDestroy统一撤销owner及lease，导致用户在口令页稍停就被取消。system-edge18-red在旧代码上等待至少7500ms后注册失败，浏览器返回NotAllowedError，instrumentation明确1项失败；日志和旧构建证据保留。

最终服务区分未完成查询与已交付系统的entry。onDestroy取消未交付查询并关闭自身scope，已交付entry保留有期限的进程内lease；CancellationSignal、clear、锁定、Activity取消/重建及进程丢失仍各自撤销授权。没有更改来源、证书、TLS、口令、KDF或软件密钥格式。旧的CBOR顺序修复和失败记录保留在android-provider-edge-20261118.md。

## 最终设备证据

以下均为MuMu既有实例2、Android15/API35、自有guest10、官方Edge157，非虚拟authenticator或扩展。最终Android主/测试包匹配edge-idle-unbind-final05哈希和1961输入快照。

| 回执 | 验证结果 | 边界 |
| --- | --- | --- |
| system-edge24-final | 整个前台专项通过，45.379s；注册及断言均等待至少7500ms后提交真实口令，独立Node验签 | 真实系统CredentialManager/selector/共享确认；不等同原生应用DAL |
| 同一前台专项 | 确认页Cancel、提交口令后的Back dispatcher取消、Activity.recreate、锁库均返回拒绝；最后仅1条记录/useCount1/counter0并用新服务解密冷读 | 提交后取消是具体触发，未证明任意签名时刻取消 |
| system-edge25-death | 已注册/断言后，在下一次未确认请求打开时主动kill进程10623；系统回到选择器，显式关闭选择器后Edge返回NotAllowedError | instrument首次Process crashed为有意终止；未宣称进程丢失后立即自动返回网页 |
| 同一death回执的独立cold用例 | 新PID10858，2.043s通过；只有此前完成的1条记录/useCount1，库SHA完全一致 | 冷读独立runner通过，未把首次终止runner称作正常通过 |
| provider-boundary-final | 12个不同Android边界方法全部通过，46.556s | Service部分直接调用，DAL为合成政策夹具，不冒充系统联网DAL |

前台专项与death阶段使用同一最终包；额外未完成请求没有写入成功使用次数或新增记录。软件Passkey不承诺多副本单调签名计数，counter0与本地useCount1分别核对。实际加密文件SHA为a33a80aff9cb4d81ae2f22054b420276d422583082822b8ee0612178aa0c6ffe，仅合成数据。

## 全量回归与成品

integrated-idle-unbind-full03真实重新执行Desktop测试：205套件/1189项，失败/错误/跳过均0，累计runner204.048s；Windows分发及Android编译联合任务3m 36s。原始日志明确desktopTest执行，未命中UP-TO-DATE。第一次integrated-idle-unbind-full01仅15s缓存检查，39任务up-to-date，没有执行新测试，单独保留且不计新通过批次。

1961输入在验证期间逐项未变。相对旧完整回归变更Android服务、Android系统测试和一个Desktop测试三个路径；相对最终设备包快照只改Desktop测试等待，所有生产代码/Android测试/browserExtension/browserNative原字节。220分发文件有SHA，6关键类与编译输出完全匹配，v2安装/卸载脚本与源一致，java.exe和原生launcher均在包内。Android主包SHA A54485ADE5BB7992DA02F97867B7455F223436A93A78E2C10C34501DF339848B；测试包SHA B8525ED2091628CA11D2A66B921B5F9A012FF22C18E489ADE1E5B1F91A51EF8B，仅用于验证，不交付安装包。

本次首次实际全量integrated-idle-unbind-full02为1188/1189，205套件/1失败/无错误或跳过，3m49s，冻结输入未变。MigrationPasswordOtpInteractionTest只等待isAddDialogOpen=false就断言列表有2条；生产独立批次有意在确认写入后先关闭编辑器，随后refresh，防止重复提交。测试改为同时等待editorSaveBusy=false后再执行原有2条、OTP归属、无独立验证器及冷读断言。没有改生产提交顺序/认证或放宽最终断言。原测试副本、失败XML和日志保留；focused2/2通过后重跑上述完整全量。

## 未完成条件与历史失败

最终包没有通过Home/后台/返回Edge的完整专项。前序system-edge02在旧生产包上有Home后拒绝的通过回执，不能冒充最终解绑修复包的完整验收。system-edge10及后续未通过运行保留；Edge ARM64翻译图形子进程crash与网页拒绝结果等待问题没有独立修复。最终前台通过不撤销这些失败。

真实原生Android应用/RP联网DAL正向需可控制的HTTPS测试域名，用户已答没有。现有精确合成DAL/真实证书/公共DNS/HTTPS/禁止redirect/include/有界读取策略不代替该验收。本轮不创建公开域名或发布assetlinks，不弱化TLS或生产关联检查。

当前Windows真实Hello/PIN/生物、原生IME/DPI/键鼠/文件工作流、OEM/R8、完整平台功能同等性等更广门控保留。Android完整系统验收及最终集成依赖仍未完成，因此不把第5/7项改DONE。历史自动审批拒绝Edge软件渲染参数修改/重开，只给blocked by policy；旧命令未执行，本轮没有重试该拒绝动作。

## 环境和恢复

raw/mumu2-final03/cleanup-20261118.json核验自启实例2/PID83528已停止，ADB1→0，原debug/credential设置恢复，flags/15584清除，切Owner0并只移除自有guest10；原Owner0、其他实例、配置/数据盘及ADB5037保留。本次收尾未启动模拟器、未操作当前正在运行的实例0。671份源/构建/设备/清理原始文件建立哈希索引。

只修改Monica-KMP的一处测试等待、说明和本地任务记录；保留既有生产代码及所有前序失败，没有新代理、Windows前台键鼠、真实账号/库、提交、推送、发布或安装包交付。机器可读结果android-provider-lifecycle-20261119-result.json；本地事实源tasks/android-provider/raw/idle-unbind-final-result.json及SUBTASKS.csv。
