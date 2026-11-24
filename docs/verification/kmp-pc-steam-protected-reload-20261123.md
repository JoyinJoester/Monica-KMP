# KMP Windows Steam：重新读取与倒计时（2026-11-23）

修复受保护在线来源的倒计时停滞和重新读取错误替换来源，并让鼠标操作的忙状态准确显示账号核验。完整PC对齐继续执行。

## 行为

- 页面保持打开时，剩余时间持续更新；到期撤销来源和会话访问。
- 重新读取核验同一原生账号及完整文档，保留原120秒截止时间；不重建或延长读取授权。来源改变、取消、锁定或到期后迟到读取不能恢复访问。
- 重新读取按钮显示“正在核验账号…”和进度；按钮忙时禁用，结束临时访问仍可用。确认请求及市场页面保留原内容状态，不误报正在读取它们的数据。
- 英中日俄越五语言及简体中文资源别名完整补齐。鼠标右键不提交，滚轮可读说明，Enter提交一次，Escape/取消清除密码；每次写入仍需新密码确认。

## 验证

`steam-protected-refresh-final10`：318/318方法、58套件，无失败/错误/跳过；runner 125.494秒，串行构建和Windows distributable 234.130秒。1374个输入在构建前后及最终审计一致。

26个编译/打包类、完整主JAR、242条源资源与编译值及21个打包CVR一致；200个固定原生源码路径、2个二进制夹具和3个Android源码引用一致。JAR SHA-256：`388c44dce741b3d820347171d7559fe13d057a1dd542d4cbd177283242c3c03a`。

22张当前生产Compose图已逐张查看或与已查看的相同字节核对：五语言1.5字号深色读取/写入/滚动后/账号核验，以及英文正常字号浅色在线页和119秒倒计时。Canvas Active/Checking/Guard三状态先前实际预览保留。图片和Canvas仅在忽略design目录；核验脚本、原始XML、冻结输入和旧源码留在本地任务证据中。

## 失败记录

- `steam-protected-refresh-red01`：exit 1，104.833秒；2方法，2失败。
- `steam-protected-reload-red02`：exit 1，97.741秒；1方法，1失败。
- `steam-protected-refresh-green03`：exit 1，252.158秒；停在测试编译，未执行用例。
- `steam-protected-refresh-green04`：exit 0，99.420秒；43方法，0失败。
- `steam-protected-refresh-mouse05`：exit 0，106.705秒；10方法，0失败。
- `steam-protected-refresh-affected06`：exit 1，124.734秒；318方法，1失败。
- `steam-protected-refresh-identity-diagnostic07`：exit 0，26.833秒；1方法，0失败。
- `steam-protected-refresh-busy-red08`：exit 1，97.134秒；1方法，1失败。
- `steam-protected-refresh-final09`：exit 1，450.412秒；318方法，1失败。

red01真正复现页面倒计时停滞，但其状态测试先在建立来源前失败，不计重新读取复现。修正为真实在线申请后，reload-red02证明ProtectedBitwardenNativeSteamSource被普通来源替换。green03只是新增测试夹具误用了不可变JsonObject；修正夹具后43项通过。busy-red08直接证明账号GET期间出现Loading confirmations；修复按请求拥有的核验状态，未放宽来源/写入校验。

affected06仍为317/318：既有身份补全UI在Compose LazyList测量发生Index2,size2；相同源码单项identity-diagnostic07通过。最终包含同一方法的完整318项通过，但没有单独定位或修复底层调度竞态，不把早期失败改写成通过。

final09也保留317/318：核验文字在可点击按钮内被合并，XML明确记录merged0/unmerged1；只将新标签的正负查找改为unmerged，仍断言真实显示，未修改生产逻辑、原断言或超时。

## 范围

仅Windows合成加密来源和生产Compose指针/键盘事件；未验证真实用户库、真实云账号、多客户端竞态、物理硬件或新Android/OEM环境。沿用原附件替换、冷对账、历史恢复及未知写入不重放约束。

此前官方Computer Use只读MuMu截图被自动审批拒绝（mumunxdevice未获使用批准）；本轮未再次操作设备或绕过拒绝。完整MuMu视觉比较未验收；原用户、实例和数据盘未操作。

Epic2/11，Steam7/9，来源子任务5/7；完整Steam和其他PC模块仍在执行。未提交、推送、发布或交付安装包。
