# 自动填充与 Passkey 请求基础

2026-11-18 继续“达到可发布商业级产品”的完整目标。本轮仅修改 KMP 的 WebAuthn 请求解析与站点关系策略，并设计凭据确认流程；没有把完整 Passkey、浏览器自动填充或产品发行验收标记完成。原 Android、F-Droid 和已有浏览器扩展项目未改动。

## 已核查的问题与改动

旧 WebAuthn 解析器接受缺失／空算法列表，忽略非 public-key 的 credential descriptor，未限制请求大小、深度和列表数量，允许重复 JSON 属性及不明确的类型；residentKey=preferred 不会生成可发现凭据，计数器超出 UInt32 时会直接截断。新解析器要求明确的 ES256 协商，校验字符串／布尔／数字／容器及枚举，规范化 Base64URL 二进制标识，拒绝非法填充与未使用位、重复属性和超限输入，并保留 credProps 请求及有界确认超时。clientDataJSON 使用真正的 JSON 编码；无符号计数器不能静默溢出。

新增站点策略接受**平台或浏览器适配器已核验的 origin**，不从请求 JSON 建立信任。只允许纯 HTTPS origin，核验 host／RP 同域或子域关系、IDN、端口及用户信息／路径／查询／片段限制。通过现有 OkHttp 公共和私有后缀数据库拒绝 `com`、`co.uk`、`github.io`、`blogspot.com` 等跨站申领；localhost HTTP 只在调用适配器明确选择开发策略时允许。这个函数核验域名关系，不代替平台调用者的签名／扩展身份验证。

请求最多 256 KiB、32 层 JSON、128 个 credential descriptor；challenge 16–1024 字节、credential ID 最多 1024 字节、user ID 1–64 字节。确认超时限制在 5–120 秒；不支持的必要 credential protection／large blob、Legacy AppID 和 enterprise attestation 请求明确拒绝，不能忽略后报告成功。PRF、largeBlob 等完整扩展行为仍在整个 Passkey 功能范围内待实现和验收。

## 完整凭据流程设计

本地九页 M3E Canvas 包含账号选择、创建、身份确认、密码填充、锁定、空账号、站点阻止、成功与取消。真实站点和用户可编辑的名称分开显示；账号列表／搜索与操作摘要分栏，主操作明确显示当前账号和作用范围，填充不提交表单。初始焦点放在账号选择；上下键、Ctrl+F、Tab 和 Esc 遵守桌面习惯。系统 Hello 仅在可用时出现，保留主密码确认；登录验证输入不能传给网站。

无界面独立 Chrome profile 已实际打开草图，并通过预览中的继续和取消操作检查“账号选择 → 身份确认 → 请求结束”；三张代表页面已查看。第一张草图右侧摘要的多行文本被 Canvas 折为一行，拆分独立文本后重新渲染。草图、完整 URL、浏览器 profile 与截图只留本地忽略 design，不入库。它们是交互设计证据，不是产品组件、真实系统 Hello 或 Windows 鼠标验收。

## 当前验证

- `credential-trust-target01`：3 组、20 方法通过，失败／错误／跳过均为 0；1916 份冻结源码与配置未变，构建 3m6s。独立契约场景覆盖算法协商、descriptor、强类型、必要扩展拒绝、Base64URL、请求资源预算、转义重复属性、超时、clientDataJSON、UInt32、IDN／同形域名、公私后缀和显式 localhost 策略。
- `credential-trust-full01`：193 组、1103 方法通过，失败／错误／跳过均为 0；Windows 分发及 KMP Android 编译同批通过，耗时 5m 7s。两轮 1916 份源码与配置冻结一致；218 份分发文件记录 SHA256，打包 helper 与源码一致；原 Android 只读参考 SHA256 未变。

原始证据位于本地 `.codex-tasks/20261118-kmp-credential-product/tasks/request-trust/raw/`。

## 完整目标仍需实现的部分

实际下载并检查 AndroidX Credentials 1.2.2 的 CallingAppInfo 原始源码，确认网页 origin 必须经 getOrigin(privilegedAllowlist) 核验调用者包名与签名；旧 AndroidPasskeyOrigin 直接接受 request JSON 的 HTTPS origin 或读取受限 origin 字段，不能作为可发布信任链。原 Android 站点关联／DAL、provider 生命周期与迟到响应仍需修复与设备测试。

KMP Android provider 保持原来的禁用状态；桌面旧 HTTP 密码列表桥接也未开放。后续必须实现真实加密软件密钥与 ES256 注册／签名、持久计数器、绑定请求的确认界面、锁定／取消最终门控，以及可信浏览器／平台适配器和原版数据交换。不能靠启用现有开关宣称完成自动填充或 Passkey。

整个产品仍缺实际浏览器与 native OS 验收、完整密码／Passkey 流程及发行要求审查。Windows Hello 真实成功路径之前仍未验证。本轮全部为命令及后台合成检查，没有占用鼠标、真实账号／用户库、前台系统提示、AVD、提交、推送、发布或安装包交付；全局目标保持进行中。
