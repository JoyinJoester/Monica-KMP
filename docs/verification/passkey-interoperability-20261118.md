# 便携 Passkey 数据互通 — 2026-11-18

只修改 KMP；Android 主版本/F-Droid为只读对照。受支持 Android 加密 ZIP 的 PKCS#8私钥/SPKI公钥映射为已核验 P-256软件凭据，保留credentialId/userId、账号绑定、备份资格/状态和未知metadata。账号ID在导入/导出两端重映射；不匹配公私钥、无效备份位、明文私钥归档及同ID不同内容合并均拒绝。硬件alias/未知算法仍加密保留，不当作可用私钥。

AndroidPasskeyArchiveCompatibilityTest四项在最终final14通过：独立JCA签名验证、Android DTO/标志/绑定往返、完整归档投影、真实加密磁盘导入和另建服务读取/签名及合并冲突。full13其他相关方法通过；最终相关批85/85，Windows分发与KMP Android编译成功。原 Android 对照文件SHA核对一致。两个客户端对便携凭据使用零签名计数，保留原始metadata，不许诺跨设备单调计数。

软件密钥可按受支持档案契约交换；这不是原 Android 应用整库恢复/系统provider实机验收，也不使硬件私钥可迁移。Android系统provider仍禁用，原生库/云授权/设备句柄的完整功能互通与主桌面原生Hello等验收仍开着。此前600000次默认PBKDF2、旧保护包装升级和常规数据互通证据保留。本轮无真实账号/用户库、AVD、前台输入、提交/推送/发布或安装包交付。详细共用批次、失败与边界见browser-native-integration-20261118.md。
