# KMP 桌面端 M3E 设计审查 — 2026-12-03

审查基线：`ac016703fa61ca9325360d086712963f93b1a972`。本次只形成审查结果，没有修改生产代码、测试断言或用户数据。

目前的问题主要是页面骨架和交互规则没有统一。主题、字体、官方 Expressive 控件已经接入，但本地密码页、验证码详情、原生数据库页、Send 和部分设置仍沿用不同的布局与操作习惯。换用新版 Material 依赖不会自动消除这些差异。

以下优先级表示建议实施顺序，P1 应进入下一批改进，P2 随后统一，P3 为视觉精简。它们不是上游 Material 合规认证或安全漏洞等级。普通 Material 按钮、自定义圆角、没有背景模糊，本身都不构成问题。

## 优先处理

| 编号 | 优先级 | 页面 / 问题 | 用户影响 | 建议 |
| --- | --- | --- | --- | --- |
| M01 | P1 | 状态栏分类与详情不一致 | 同一个项目同时显示 `Work` 和 `No category`，当前位置不可信 | 分类名称与详情共用解析规则，先解析 `categoryId` |
| M02 | P1 | 聚合库的详情页重复导航和标题 | 验证码详情有两层返回、重复项目名；操作随类型换位置 | 由桌面详情容器统一负责返回、标题和操作区 |
| M03 | P1 | KeePass / Bitwarden / MDBX 工作区与本地页脱节 | 多排文字操作挤在列表之前，难区分数据库操作和项目操作 | 统一桌面工作区骨架，按操作对象分组，保留原生存储能力差异 |
| M04 | P2 | Send / 云数据库表单缺少一致的分组和操作层级 | 表单难扫读，部分标签不能点击，主要操作不够明确 | 统一表单分区、整行选择语义和主次按钮 |
| M05 | P2 | 菜单状态反馈弱，禁用说明重复撑高菜单 | 点击和键盘焦点不易区分；大字号下两项禁用说明占据很多空间 | 增加克制的整行状态层，精简重复说明，保留清晰键盘焦点 |
| M06 | P2 | 部分自定义动画绕过减少动画偏好 | 设置减少动画后仍可能出现局部尺寸/箭头动画 | 补齐统一动效开关，并分别采用主题 spatial/effects 规格 |
| M07 | P2 | 密码详情的空关联信息占据完整大卡片 | “未关联笔记”与实际凭据争夺空间 | 未关联时收敛为次要操作行，已关联时再展开内容 |
| M08 | P2 | 生成器重复生成入口分散 | 类型选择兼任生成、右下角另有无文字按钮，操作与结果相距较远 | 把带明确标签的生成动作放到结果附近，保留快捷键 |
| M09 | P3 | 设置导航和设置内容视觉权重接近 | 两栏都有逐行描边和图标底板，页面显得繁复 | 降低导航和普通行装饰，保留选中态、分组边界和关键状态 |
| M10 | P3 | 窄窗口笔记工具面板宽度固定 | 大字号下工具标题及按钮换行较多，正文空间被挤压 | 按可用宽度和字号调整工具面板，必要时改为可关闭侧面板/居中工具窗 |

## 证据与修订要求

### M01 — 状态栏确实仍有分类错误

当前合成运行截图 `audit01/vault-landscape-passwords.png` 中，`Alpha login` 标题下的分类为 `Work`，底部却是 `Monica › Passwords › No category › Alpha login`。浅色中文截图 `audit01/vault-detail-light-zh.png` 也保留了该路径差异。

[WorkspaceLocation.kt:79](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/desktop/WorkspaceLocation.kt#L79) 对密码详情直接使用 `selected.category`；[PasswordDetailPane.kt:114](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/password/PasswordDetailPane.kt#L114) 则先通过 `categoryId` 查找分类记录。当前夹具在 [UnifiedVaultInteractionTest.kt:433](../../composeApp/src/desktopTest/kotlin/com/monicapass/kmp/ui/desktop/UnifiedVaultInteractionTest.kt#L433) 创建的正是有 `categoryId` 的项目。

建议复用分类显示解析器，同时覆盖分类重命名、遗留文本分类、分类已删除、聚合视图和编辑状态。验收应断言标题分类、存储位置卡片和状态栏一致。状态栏在设置页保留底部占位的实现应继续保留；这里发现的是路径内容错误，不是先前按钮上下跳动问题再次出现。

### M02 — 聚合容器与子页面都在负责导航

截图 `audit01/vault-landscape-authenticator.png` 依次出现“返回 Vault”、带返回键的 `Charlie code` 顶栏、正文中的第二个 `Charlie code`。密码详情的编辑操作在底部，验证码详情的编辑/删除在顶部，Passkey 又采用另一套标题与操作方式。

[PasswordVaultScreen.kt:367](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/screens/PasswordVaultScreen.kt#L367) 在详情外层加入返回行，然后挂载子页面；[AuthenticatorVaultScreen.kt:1343](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/secondary/AuthenticatorVaultScreen.kt#L1343) 仍创建完整 `TopAppBar`，并在 [1368 行](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/secondary/AuthenticatorVaultScreen.kt#L1368) 再绘制项目标题。

建议为桌面嵌入详情建立明确的页面契约：只有一个返回入口和一个主标题，主要操作位置一致，危险操作分组；验证码本身继续作为视觉重点。单独打开页面时可保留独立页头。验收覆盖密码、验证码、Passkey、卡包、Steam，以及窄窗/大字和返回后的选择状态。

### M03 — 原生数据库页面需要统一工作区结构

当前截图 `audit01/providers-20261117/connected-search-chinese-large.png` 和 `audit02/mdbx-native/list-chinese.png` 显示多行同色文字操作：同步、备份、导出、新建、API Token、Passkey、Steam 导入等混排在列表上方。`bitwarden-retained-dark.png` 的详情则把编辑、移动、回收站放在字段上方，与本地详情工具条不一致。

对应代码：[ProviderWorkspaceScreen.kt:177](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/providers/ProviderWorkspaceScreen.kt#L177)、[227 行](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/providers/ProviderWorkspaceScreen.kt#L227)、[666 行](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/providers/ProviderWorkspaceScreen.kt#L666)，以及 [MdbxWorkspaceScreen.kt:169](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/providers/MdbxWorkspaceScreen.kt#L169)。

建议统一成数据库标题/状态、搜索与新建、文件夹和列表、项目详情四个区域。同步、备份、导出放入数据库工具区；新建项目为显著主操作；API Token 等类型入口与导入操作分开。详情共用字段和操作层级，源特有的只读、重新认证、历史、附件与保存限制必须保留并明确展示。中文截图里的 `Folder properties` / `KeePass metadata` 还需单独检查本地化。

验收比较同一个任务在本地、KeePass、Bitwarden、MDBX 的操作位置与命名；不要求不同存储具有相同写入能力。

### M04 — 表单分组、宽度和点击区域没有统一

[SendEditDialog.kt:45](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/secondary/SendEditDialog.kt#L45) 连续排列标题、内容、备注、访问次数、延期等描边输入，没有内容/访问/安全分区。[54 行](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/secondary/SendEditDialog.kt#L54) 和 [57 行](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/secondary/SendEditDialog.kt#L57) 的复选框、单选框只有控件自己接收操作，旁边文字没有整行 `toggleable` / `selectable`。保存和取消均为 `TextButton`。

桌面真实入口已经使用右侧嵌入编辑页：[SendVaultScreen.kt:404](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/secondary/SendVaultScreen.kt#L404)。本次 `send-edit-CHINESE.png` 等独立测试直接挂载默认对话框分支，使用普通 `MaterialTheme`，只用于核对共享字段结构，不能据此声称真实桌面入口仍是该窄弹窗或采用该颜色字体。

云库连接表单的当前原生渲染还显示姓名/说明框只有半宽，密码框却占满整行；[CloudWorkspaceScreen.kt:279](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/providers/CloudWorkspaceScreen.kt#L279) 的两个输入未指定与密码字段一致的宽度。对应当前截图为 `runtime-library-attach-runtime.png` 和 `runtime-library-large-font-runtime.png`。

建议共享桌面表单布局：内容、访问期限、安全分别成组；普通输入统一宽度和字段间距；长内容使用合适高度；整行单选/复选可点击并只产生一次变更；保存使用明确的主按钮；危险的“移除密码”与普通选项区分。保留草稿、忙碌门控、受保护字段、取消与保存语义。

### M05 — 菜单需要更清晰的状态层

`audit01/desktop-workflows-20261117/batch-menu-large-text.png` 中，“Open”和“Edit”分别重复一段“Select a single item…”说明，两项合计占据大量菜单高度。当前实现位于 [DesktopMouse.desktop.kt:176](../../composeApp/src/desktopMain/kotlin/com/monicapass/kmp/ui/desktop/DesktopMouse.desktop.kt#L176)。

共享菜单在 [MonicaMenu.kt:93](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/components/MonicaMenu.kt#L93) 关闭 ripple；[RowFeedback.kt:26](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/components/RowFeedback.kt#L26) 用 3dp 宽的侧边标记反馈悬停、聚焦和按压，聚焦和按压共用相同分支。这里并非“没有键盘焦点”，也不建议恢复用户反感的厚描边。

建议悬停/按压采用不同强度的整行 tonal state layer，键盘焦点保留清楚、克制的标记，选中和危险状态另行表达。单项限定说明在菜单头部集中显示，保留禁用项可发现性及原因；宽度依据内容、字号和窗口约束自适应。验收检查键盘上下移动、Enter/Escape、鼠标按下未释放、深浅色及 1.5 倍字号。

### M06 — 减少动画只覆盖了部分组件

主题已提供 [ReducedMaterialMotion](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/MonicaTheme.kt#L45)，桌面入口也有统一动效控制。仍有以下源码路径直接采用 Compose 默认动画：

- [SensitiveDetailField.kt:54](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/components/SensitiveDetailField.kt#L54)：无条件 `animateContentSize()`；长密码显隐或宽度变化可触发尺寸过渡。
- [PasswordEditorHeader.kt:69](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/password/PasswordEditorHeader.kt#L69)：类型下拉箭头使用默认 `animateFloatAsState`。
- [WalletCommonNameInput.kt:98](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/secondary/WalletCommonNameInput.kt#L98)：姓名建议使用默认 `AnimatedVisibility`。

`MotionScheme` 的 snap 设置不会自动改写这些独立 Compose animation 调用。这里是源码确认的接入缺口，本次没有新加逐帧测试来量化它们。Send 卡片也有硬编码 tween，但宽屏详情使用常展开模式，应先核对实际触发分支，不把它一概列为宽屏复现。

建议统一读应用减少动画偏好与系统 duration scale；空间移动/尺寸使用 spatial spec，颜色/透明度使用 effects spec。验收补默认、应用减少动画、系统 scale=0 三种情况。继续立即释放退出的敏感页面，不能为了退出动画保留上一页秘密内容。

### M07 — 空关联内容权重过高

`audit01/vault-landscape-passwords.png` 的“Linked note / No linked note / Linked note”占据完整卡片，重复标签使空状态与有效凭据接近同等重要。[PasswordProjectDetail.kt:141](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/password/PasswordProjectDetail.kt#L141) 无论是否关联笔记都创建同样的详情容器。

建议未关联时显示紧凑的“关联笔记”次要操作，已关联时展示摘要；元数据放在更安静的区域。存在关联 ID 但目标不可读/缺失时必须保留明确异常状态，不能当成普通空状态隐藏。验收覆盖未关联、已关联、目标不可读和解除关联。

### M08 — 生成动作应靠近结果且命名明确

`audit01/utility-layout-20261123/generator-wide.png` 中，结果在右上，另一个生成按钮在右下；左上分体按钮的主按钮文字却是生成类型名。[GeneratorVaultScreen.kt:161](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/secondary/GeneratorVaultScreen.kt#L161) 的 FAB 与 [201 行](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/secondary/GeneratorVaultScreen.kt#L201) 的分体按钮都可生成。官方 split button 实现本身是正确的，问题在入口位置和标签。

建议右侧结果附近集中“重新生成 / 复制 / 保存”操作；类型切换保持独立且清楚。不同生成模式要保留忙碌、错误和保存入口。验收连续生成十次、切换 SSH/GPG、窄窗和大字号时主要动作仍易发现，不遮挡结果。

### M09 — 设置页继续精简视觉层级

`audit01/settings-security-zh.png` 的左右两栏都使用逐行卡片边缘、图标底板和近似文字层级。设置选择与功能内容容易呈现相同视觉重量。[SettingsControlRow.kt:71](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/settings/SettingsControlRow.kt#L71) 对桌面普通行加入边框和 38dp 图标底板；[SettingsRows.kt:95](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/settings/SettingsRows.kt#L95) 另有外层分区描边。

这属于视觉优化建议，不是控件错误。建议导航更安静，当前选中项与右侧页标题更明确，普通组内行减少重复描边/底板。保留当前连接分组结构、足够的触控/鼠标目标、可读字号及禁用原因；不要通过整体缩字解决拥挤。

### M10 — 窄笔记工具区应按内容分配空间

`audit01/markdown-workspace-20261124/m3e-narrow-russian-large-find.png` 中，查找工具的标题与“全部替换”发生多行折返，正文同时被压窄。[DesktopNoteWorkspace.kt:119](../../composeApp/src/commonMain/kotlin/com/monicapass/kmp/ui/secondary/DesktopNoteWorkspace.kt#L119) 主要按 1000dp 断点在 248/216dp 固定宽度间切换，没有根据字号或工具所需宽度分配空间。

建议宽窗继续保留现有工具轨和编辑/预览分栏；窄窗结合字号决定工具面板宽度，必要时采用可关闭侧面板或居中工具窗。不是 bottom sheet。当前控件可达性测试已通过，不宣称按钮被裁掉或不能点击。后续视觉验收要检查 580dp 窗口、长语言、1.5 倍字号，以及返回编辑时的光标和草稿。

## 应保留的成果

- 锁定页沿用 `ac01670` 恢复后的整页居中布局。当前浅深色重绘和相关交互通过，不恢复浮卡/盾牌设计。
- 居中筛选已使用连接式 ToggleButton / tonal 选择项，分区和模态位置符合当前桌面方向。
- 官方 Slider、SplitButton、LoadingIndicator、MaterialShapes 和 expressive motion 已接入，见 [组件映射](../official-expressive-components.md)。不再重做这些控件的自定义仿制品。
- Google Sans Flex 已内置并配置字重、圆润度、光学尺寸；中文字体回退仍需分别在目标系统验收。
- 桌面模态层已经有背景模糊及清晰前景；正文、输入和编辑区应保持清楚。无需让每张卡片都使用高斯模糊。
- 桌面弹层通过 `AdaptiveModalPanel` 处理，源码中带 `Sheet` 的名字不等于桌面实际使用底部抽屉。本次没有发现 common/desktop 页面直接调用 `ModalBottomSheet` / `BottomSheetScaffold`。
- 设置页隐藏状态栏内容时保留等高底部空间；可调分栏、右键菜单、快捷键、笔记工具轨与敏感内容立即卸载应保留。

## 实施顺序与验收边界

第一批处理 M01/M02/M03：修路径，并形成所有桌面详情与数据库页可复用的布局契约。第二批处理 M04/M05/M06/M07：统一表单、状态层、减少动画及详情密度。最后处理 M08/M09/M10：优化主要动作、设置和窄窗工具区。

每批要用真实 Compose 页面并排比较本地/原生来源及浅色/深色/大字号。相同动作有稳定位置与名称，主按钮只强调当前主要任务，颜色用于选择/状态/层级，动画用于说明状态变化。不要把这些建议演变成全局替换圆角或对所有页面加相同的大卡片。

## 覆盖与验证

| 范围 | 本次覆盖 | 限制 |
| --- | --- | --- |
| commonMain / desktopMain UI | 扫描 334 个 Kotlin 文件，按组件、动画、表单和页面路由定位后重点阅读上述实现 | 正则数量只是定位索引，不作为设计违规数 |
| 主工作区、筛选、状态栏、密码详情/编辑、卡包、聚合 Passkey/验证码 | 当前源码的合成 Compose 页面、浅深色、宽窄窗和部分大字截图；相关交互 | 不是所有记录类型/数据组合的穷举 |
| 笔记、生成器、Send、Steam、安全分析 | 当前组件与工作区渲染；编辑、操作、锁定等已有测试 | 部分 Steam 帧是运动诊断用红色背景；Send 独立弹窗为普通主题夹具，不当成全应用配色证据 |
| 设置 | 概览、安全、权限、外观、缩放、数据库/备份、首次使用、客户端访问；其余路由源码索引 | 设置枚举有 27 个路由，未逐一穷举每个定制/导入导出/回收站弹窗；不是全软件每个状态已视觉验收 |
| KeePass / Bitwarden / MDBX / 云库 | 原生页面、连接/解锁/编辑/历史等当前合成数据渲染 | 云端为测试替身，未连接真实云账号 |
| CLI 接管与代理中心 | 2 项隔离 CLI UI 测试；首次使用套件的代理页；实现审阅 | CLI 独立页面部分使用普通 MaterialTheme；没有操作真实安装或用户 MDBX |
| 平台与视觉 | Windows Compose 测试宿主，代表性中英/日/俄/越与部分 1.5 倍字号；联系表浏览及重点原图核对 | 未运行 macOS/Linux；无真机色彩/读屏/完整焦点序列和所有主题组合的认证 |

现有 **19 个套件、170 项测试通过，失败/错误/跳过均为 0**。第一轮 137 项，481.842 秒；第二轮补充数据库、CLI、导航和首次使用 33 项，163.611 秒。两轮输入文件哈希与运行后源码一致，使用现有增量构建；没有编写“审美断言”、改变测试或重新打包。通过测试不表示本报告中的视觉问题已解决。

任务截图目录保留第一轮 128 张、第二轮 33 张；云库另有当前两张原图及三张导航截图由已有测试写入固定位置。联系表包含部分诊断帧和重复语言状态，不将截图数当作独立页面覆盖数。云库多语言循环只保留最后一个语言的同名截图，其他语言不能据此宣称已逐图检查。图片、图册、完整日志和源码哈希留在本地，不随本文提交；机器可读摘要见 [kmp-m3e-audit-20261203.json](kmp-m3e-audit-20261203.json)。

本次复用既有 D 盘 checkout、Gradle/Cargo 依赖和增量目录，没有创建安装包、APK、R8 mapping 或完整仓库副本。两轮验证后检查了 C/D 剩余空间和任务占用，没有发现本任务可回收的重复 APK/mapping；近期构建、测试、日志和恢复材料按七天规则保留。最终空间和本地证据位置记录在任务 `storage.json`。
