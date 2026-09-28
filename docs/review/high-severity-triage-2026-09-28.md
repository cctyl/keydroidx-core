# keydroidx-core Code Review — High 严重度 71 条逐条核验

> 评审来源：Open Code Review Viewer session `44055750-e0eb-46b8-8910-87d055bf6daa`
> （CWD `D:\project\keydroidx_ecosystem\keydroidx-core`，MODE `full_scan`，MODEL `glm-5.2`，110 文件，372 findings）
> 核验日期：2026-09-28　核验对象：Severity = High 的 71 条
> 核验方式：全部 71 条从 Viewer 导出后，逐条打开真实代码/资源核对（多组并行只读检索 + 字体 cmap 解析 + Google Material Icons 官方 codepoints 交叉验证），未做任何代码改动。

## 一、结论分布

| 结论 | 条数 | 含义 |
| :--- | :--- | :--- |
| 建议修复 | 29 | 事实成立且有实际影响，建议本次修掉 |
| 可选加固 | 22 | 事实成立但当前风险低/属设计取舍，可顺手加固 |
| 不采纳 | 20 | 不成立、已修复、有意设计，或 finding 本身判断有误 |

- 上一轮 Critical 修复（commit `4d66aff`）已使部分 High 条目**过时**：H22、H41 已修复；H20 的"双重回调"已修复。
- 有 **8 条 finding 的结论或修复建议本身有误**（H05/H21/H25/H26/H34/H55/H60/H61/H69 中的相应部分），照建议改会引入新错误，详见 §四。

> **修复状态（2026-09-28）**：§三 的 29 条中 28 条已修复；**H15 经产品决策回退**（充电绿允许覆盖低电量红，理由：充电即补电）。改动 25 个文件，四模块 `lintDebug` 通过；"可选加固"与"不采纳"两类按本表保持现状。逐条改动见 §六。

## 二、逐条核验总表

| # | 位置 | 问题要点 | 结论 |
| :--- | :--- | :--- | :--- |
| H01 | sample/build.gradle:36-39 | 签名回退 `test.jks` + 空密码 | 可选加固（示例模块有意用生态统一测试密钥；缺凭据时应 fail-fast 而非静默空密码） |
| H02 | sample/build.gradle:27 | `FEEDBACK_SECRET_KEY` 缺失时静默空串 | 可选加固（构建期 warn 即可） |
| H03 | settings.gradle:18 | JitPack 无 `content` 过滤 | 可选加固（实际仅用于 `com.github.getActivity:XXPermissions`，可安全加 `com.github.*` 过滤） |
| H04 | FeedbackRequest.java:35 | `unmodifiableMap` 未防御性拷贝 | 可选加固（契约瑕疵；现有调用方均传新建 map，无实际别名风险） |
| H05 | KeydroidXApps.java:72 | repo URL 拼写 `keydroidx-foucs` | **不采纳 — 误报**：该生态真实仓库名就是 `keydroidx-foucs`（`docs/NOKIA_DEVELOPMENT_RULES.md:424`、`docs/architecture/module-layering.md:28` 等多处一致） |
| H06 | DeviceInfoCollector.java:78-79 | API 33+ 无 flag 会抛 SecurityException | **不成立**（仅注册系统广播被豁免）；但"异常会连带跳过后续采集"值得加固（独立 try） |
| H07 | InstallUploader.java:156-158 | 必填字段写空串，服务端可能判违规封 IP | **建议修复** |
| H08 | FeedbackUploader.java:303-306 | 非前缀路径回退返回完整绝对路径（泄漏本地路径） | **建议修复**（与异常分支 `f.getName()` 对齐） |
| H09 | KeydroidxCrashReporter.java:342-361 | 配额在 submit 前递增 | 不采纳（`KEY_QUOTA_COUNT` 语义是"尝试次数"，与服务端 20 次/天限流一致，属有意设计） |
| H10 | KeydroidxFeedbackConfig.java:53-54 | 废弃构造硬编码 `http://` | 可选加固（`@Deprecated` 仍可调用；且 host 自带 scheme 时会拼出畸形 URL） |
| H11 | KeydroidxLog.java:310-311 | 崩溃日志走异步落盘 | 可选加固（已有 `pending_report.json` 同步 + fsync 兜底，现场不会全丢） |
| H12 | KeydroidxLog.java:86-88 | `mkdirs()` 返回值未校验 | 可选加固（失败后续 writeLine 会抛 IOException 被捕获，降级为仅 logcat） |
| H13 | KeydroidxFeedback.java:81-94 | `submit()` 未校验必填 `contact` | **建议修复**（服务端要求 1~100 字符，空值会被拒） |
| H14 | KeydroidxInstall.java:104-106 | appVersion 为 null 时去重失效且清键 | **建议修复**（每次启动重复上报） |
| H15 | KeydroidxBatteryDrawable.java:166-169 | 充电绿覆盖低电量红，与下方注释语义矛盾 | **不采纳（产品决策 2026-09-28）**：充电即意味着正在补电，绿色覆盖红色更符合直觉；finding 指出的只是注释措辞矛盾，已把注释改为明确表述 |
| H16 | KeydroidxTheme.java:48 | `sThemeProvider` 非 volatile | 可选加固（写同步读不同步） |
| H17 | KeydroidxFeedbackFragment.java:343 | `getView()` 未判空即解引用 | **建议修复**（NPE） |
| H18 | KeydroidxFeedbackFragment.java:317-325 | `isAdded()` 判断晚于 `requireContext()` | **建议修复**（detach 后 IllegalStateException） |
| H19 | KeydroidxBaseActivity.java:369-374 | 同一 receiver/filter 连续注册两次 | **建议修复**（onReceive 双触发 + 注销一次留泄漏） |
| H20 | KeydroidxPermissionManager.java:271-276 | 标准权限被拒直接回调、私有权限被丢弃 | 不采纳（"双重回调"已随上一轮 Fragment 改造消失；被拒即止为有意行为） |
| H21 | KeydroidxPermissionManager.java:140-146 | 未把 `GET_INSTALLED_APPS` 加入请求列表 | **不成立 — 已加入**（`perms.add(Permission.GET_INSTALLED_APPS)`） |
| H22 | KeydroidxFontManager.java:53-54 | 字段写同步读不同步 | **已修复**（`setFontScale`/`getFontScale`/`setCurrentFontId`/`getCurrentFontId` 均已 synchronized）；残留内部直读可加固 |
| H23 | KeydroidxFontManager.java:224 | `DISPLAY_NAME` 直拼文件名，可路径穿越 | **建议修复**（`new File(fileName).getName()` + 白名单扩展名） |
| H24 | KeydroidxFontManager.java:432 | 覆盖宿主已有 `OnHierarchyChangeListener` | 可选加固（保存并转发原 listener） |
| H25 | KeydroidxIcons.java:82 | `CLOUD_DOWNLOAD` 与 `CLOUD_OFF` 撞码点 `\uE2C0` | **建议修复**（应改 `CLOUD_OFF` 为 `\uE2C1`；finding 建议改 `CLOUD_DOWNLOAD` 为 E2C4 是错的） |
| H26 | KeydroidxIcons.java:119-120 | `BLUETOOTH_OFF` 与 `DATA_USAGE` 撞码点 `\uE1AF` | **建议修复**（`BLUETOOTH_OFF` → `\uE1A9`；`DATA_USAGE` 值正确、注释改为 `data_usage`） |
| H27 | KeydroidxTextInputFragment.java:139-142 | `setMaxBytes()` 被 onCreate 的 Bundle 覆盖 | **建议修复**（公开方法恒无效；写回 Bundle） |
| H28 | KeydroidxTextInputFragment.java:177-178 | 未 `setFreezesText(true)` 旋转丢输入 | 不采纳（宿主均声明 `configChanges`；EditText 有稳定 id，视图状态自动恢复） |
| H29 | KeydroidxAppPickerFragment.java:87-88 | `getActivity()` 判空后重复调用 | 可选加固（一行取局部变量；实际为极低概率 TOCTOU） |
| H30 | KeydroidxAppPickerFragment.java:98-99 | `getContext()` 判空后重复调用 | 可选加固（同上） |
| H31 | KeydroidxDashedLineDrawable.java:54-55 | y 忽略 `bounds.top`、仅适配 1px 点 | **建议修复**（该 Drawable 是规范指定实现，被 launcher 快捷栏消费） |
| H32 | KeydroidxOptionsDialog.java:166-168 | `optionsContainer` 未判空 | 可选加固（布局固定含该 id，不会实际 NPE；与同方法风格统一） |
| H33 | KeydroidxDialogFocus.java:42-45 | 设 `FOCUS_BLOCK_DESCENDANTS` 且不还原 | 不采纳（类注释明确目的即阻止子视图抢焦点，选中态由手动背景绘制，属有意设计） |
| H34 | KeydroidxConfirmDialog.java:76-77 | 无 `setOnCancelListener` | **不成立**（BACK 经 `DefaultKeyResolver` → `SOFT_RIGHT` → `handleCancel()` → `cancelListener` 已正确回调） |
| H35 | KeydroidxListPageFragment.java:176-177 | 先强转再 `instanceof` | **建议修复**（顺序颠倒，CCE 风险，instanceof 为死代码） |
| H36 | KeydroidxListFocusHelper.java:153-157 | `clearFocus()` 未清系统焦点 | 可选加固（与 `requestFocus()` 不对称） |
| H37 | KeydroidxUpdateConfig.java:82-90 | 未剥离 URL query/fragment | **建议修复**（会拼出非法 GitHub API 路径） |
| H38 | KeydroidxUpdateChecker.java:263 | 分块 UTF-8 解码跨块损坏 | **建议修复**（Release 正文常含中文） |
| H39 | KeydroidxAboutActivity.java:38 | `getSerializableExtra` 裸强转 | **建议修复**（加 `instanceof`） |
| H40 | KeydroidxKeyBinding.java:50-52 | `initDefaults()` 未 synchronized | 可选加固（仅构造期调用，对象未逸出；补上保持一致） |
| H41 | KeydroidxKeyBinding.java:138-146 | `loadLocal()` 残留反向映射 | **已修复**（上一轮 `bind()` 已同步清理双向映射，两表恒互逆） |
| H42 | KeydroidxKeyBinding.java:156-162 | `clone()` 保留默认绑定 | **建议修复**（先 `copy.clear()` / 只拷贝 >0 项） |
| H43 | KeydroidxKeyWizardActivity.java:132-135 | 600ms 延迟回调未取消，可连跳两步 | **建议修复**（`nextStep()` 内 `removeCallbacksAndMessages(null)`） |
| H44 | KeydroidxClient.java:66-69 | 4 个字段非 volatile | 可选加固（写端已收敛主线程，存在非主线程读路径） |
| H45 | KeydroidxClient.java:163-165 | `reload()` 的 synchronized 形同虚设 | 可选加固（锁只保护 Provider 查询入队；建议改注释说明） |
| H46 | KeydroidxDimens.java:52-56 | `textSize(TextView,float)` 零调用且绕过字体系统 | **建议修复**（删除死代码） |
| H47 | KeydroidxTextInputActivity.java:69-79 | listener 挂载在 `findFragmentById==null` 分支内 | **建议修复**（重建后监听器不重挂，确认键失效） |
| H48 | MiniShizukuClient.java:37 | `sLauncherPackage` 非 volatile | 可选加固（同文件 `sKey` 是 volatile，约定不一致） |
| H49 | MiniShizukuClient.java:40 | `sAppContext` 非 volatile | 可选加固（`KeydroidxCrashReporter` 同名字段已 volatile） |
| H50 | drawable/bg_keydroidx_divider_dashed.xml:5-9 | XML shape dash 在硬件加速下渲染为实线 | **建议修复**：该资源无人引用，且**违反 `NOKIA_DEVELOPMENT_RULES.md:637`（禁止 XML shape dash，须用 `KeydroidxDashedLineDrawable`）**，建议删除 |
| H51 | dialog_keydroidx_confirm.xml:46 | 正文用 `dialog_title_text`(13sp) | **建议修复**（应为 `dialog_body_text` 11sp，与 options/update_reminder 一致） |
| H52 | dialog_keydroidx_confirm.xml:68 | `paddingHorizontal` 需 API 26+（minSdk 19） | **建议修复**（改 `paddingStart/End`，否则 API 19-25 丢失 8dp padding） |
| H53 | dialog_keydroidx_confirm.xml:85 | 同上（softRight） | **建议修复** |
| H54 | drawable/bg_keydroidx_selected.xml:4-6 | `<solid android:alpha="102">` 无效，选中底色变全不透明 | **建议修复**（改 `#662196F3`，与 `_dark` 版本写法对齐） |
| H55 | activity_keydroidx_base.xml:101-104 | 底栏未参与权重分配 | **不采纳 finding 建议**：规范（`responsive-layout-spec.md` §固定区）要求底栏固定高度、中区弹性；建议只更新过时注释（7%/85%/8% 与实现不符） |
| H56 | dialog_keydroidx_options.xml:30-34 | ScrollView 的 `maxHeight` 不生效 | 可选加固（选项很多时弹窗会超高；可换自定义 ScrollView 或程序约束） |
| H57 | fragment_keydroidx_about.xml:116 | 硬编码"致谢清单：" | 不采纳（单语项目，全仓统一内联中文，无 i18n 需求） |
| H58 | fragment_keydroidx_app_picker.xml:32-38 | ScrollView 用 `wrap_content`，列表不滚动而撑开 | **建议修复**（应用列表长时溢出屏幕） |
| H59 | fragment_keydroidx_feedback.xml:187 | 隐私文案"不涉及个人隐私数据"与采集联系方式矛盾 | **建议修复**（改文案，合规风险；可抽 `@string`） |
| H60 | mini-shizuku/AndroidManifest.xml:2 | 缺 `package`/namespace | **不成立 — 误报**（library 模块，`namespace` 已在 build.gradle；与上一轮 Critical 误报同类） |
| H61 | mini-shizuku/AndroidManifest.xml:2-3 | 缺 Shizuku 权限与服务组件 | **不成立 — 误报**（该模块走自有 host/port 协议，不依赖 rikka.shizuku 库；`<queries>` 由宿主声明，见 `docs/guide/17-mini-shizuku.md`） |
| H62 | fragment_keydroidx_text_input.xml:37-39 | `paddingLeft/Right` 不支持 RTL | 不采纳（中文单语场景无 RTL 需求，全仓统一用 paddingLeft/Right） |
| H63 | activity_keydroidx_key_wizard.xml:117-127 | btnCancel 高度不足 48dp、`focusable=false` | 不采纳（按键机向导刻意禁用焦点走软键；改 Button 会破坏主题与现有交互） |
| H64 | activity_keydroidx_key_wizard.xml:98-100 | 缺 `contentDescription`、`focusable=false` | 不采纳（同上，无 TalkBack 场景；如后续要无障碍再统一做） |
| H65 | sample/activity_sample_main.xml:18… | 硬编码中文 | 不采纳（示例工程，单语） |
| H66 | sample/AndroidManifest.xml:17 | `usesCleartextTraffic="true"` | 可选加固（配合 `FEEDBACK_URL` 默认 `http://127.0.0.1` 的本地联调；可改 `networkSecurityConfig` 只放行该域） |
| H67 | sample/AndroidManifest.xml:7 | `READ_PHONE_STATE` 危险权限 | 不采纳（sample 的"测试权限申请"按钮 `MainActivity:89` 主动请求该权限，属示例演示）；建议补注释说明用途 |
| H68 | key-core/AndroidManifest.xml:19-22 | `KeydroidxTextInputActivity` 缺 `configChanges` | **建议修复**（与同模块另 3 个 Activity 保持一致，并同时解决 H47） |
| H69 | values/dimens.xml:13-14 | sp 字号会与系统 fontScale 双重缩放 | **不成立 — 误报**：`KeydroidxBaseActivity.attachBaseContext` 已固定 `newConfig.fontScale = 1.0f`；规范 `typography-and-font-spec.md` §5.2 明确要求用 sp、禁止 dp 写字号 |
| H70 | .gitignore:19 | 忽略 `gradle.properties` | 不采纳（仓库以 `gradle.properties.example` 提供模板，`gradle.properties` 含本地密钥，忽略是有意设计） |
| H71 | gradlew:139-150 | Cygwin 分支 case 仅支持 ≤9 参数 | 不采纳（上游 Gradle Wrapper 原样脚本，改动会与后续 wrapper 升级冲突） |

## 三、建议修复清单（29 条，已全部修复 ✅）

### A. 崩溃/NPE/资源泄漏（优先）
- H17、H18（`KeydroidxFeedbackFragment` 生命周期判空）
- H19（`KeydroidxBaseActivity` 重复注册广播）
- H35（`KeydroidxListPageFragment` 强转顺序）
- H39（`KeydroidxAboutActivity` 反序列化强转）
- H47 + H68（`KeydroidxTextInputActivity` 监听器重挂 + manifest `configChanges`）

### B. 数据正确性/业务逻辑
- H07、H08（上传必填项与 zip 内路径）
- H13、H14（`contact` / `appVersion` 校验与去重）
- H37、H38（更新检查 URL 解析、UTF-8 跨块解码）
- H42、H43（按键映射 clone 失真、向导连跳两步）
- H23（字体导入文件名净化）
- H27（`setMaxBytes` 写回 Bundle）
- H31（点线 Drawable 垂直居中，launcher 消费方受益）

### C. 视觉/资源一致性
- ~~H15~~（充电不覆盖低电量红）—— **已按产品决策回退**，充电绿可覆盖低电量红
- H25、H26（图标码点：`CLOUD_OFF=E2C1`、`BLUETOOTH_OFF=E1A9`、`DATA_USAGE` 注释改 `data_usage`）
- H50（删除违规 XML dash 死资源）
- H51、H52、H53、H54（确认弹窗字号与旧版本 padding、选中底色 alpha）
- H58（AppPicker 列表滚动失效）
- H59（反馈页隐私文案）

### D. 死代码清理
- H46（`KeydroidxDimens.textSize`）

### 可选加固（22 条，建议随上述批次顺手做，不单独开批次）
H01 H02 H03 H04 H06 H10 H11 H12 H16 H22(残留) H24 H29 H30 H32 H36 H40 H44 H45 H48 H49 H56 H66

## 四、finding 本身有误的条目（照做会引入新问题）

| # | finding 的错误 | 正确做法 |
| :--- | :--- | :--- |
| H05 | 判定 `keydroidx-foucs` 是拼写错误 | 这是该生态**真实仓库名**（多篇文档一致），不要改 |
| H25 | 建议把 `CLOUD_DOWNLOAD` 改成 `\uE2C4` | 错。官方 codepoints：`cloud_download=e2c0`（现值正确）、`cloud_off=e2c1`。应改 **`CLOUD_OFF` → `\uE2C1`** |
| H26 | 建议把 `DATA_USAGE` 改成 `\uE1B0` | 错。`e1af=data_usage`（现值正确）、`e1b9=network_cell`、`bluetooth_disabled=e1a9`。应改 **`BLUETOOTH_OFF` → `\uE1A9`**，并把 `DATA_USAGE` 注释由 `network_cell` 改为 `data_usage` |
| H34 | 认为 BACK 不会触发取消回调 | `DefaultKeyResolver` 把 `KEYCODE_BACK` 映射为 `SOFT_RIGHT`，已走同一取消路径 |
| H55 | 要求底栏改 `0dp + weight=8` | 与规范"底栏固定高度、中区弹性"冲突；应只更新注释 |
| H60/H61 | 判定 manifest 不完整 | library 模块 + 自有 IPC 协议，均不成立 |
| H69 | 要求把 `sp` 改成 `dp` | 与规范相反（规范强制 sp，靠固定 `Configuration.fontScale=1.0` 消除二次缩放） |

## 五、验证方式

改动后按仓库红线执行模块 Lint（`minSdk 19`，`abortOnError true`）：

```bat
gradlew.bat :keydroidx-common:lintDebug :keydroidx-key-core:lintDebug :keydroidx-mini-shizuku:lintDebug :sample:lintDebug
```

真机回归建议（若执行 A/B 批次）：
1. 反馈页提交过程中按返回键退出（H18）；
2. 选中项底色透明度（H54）、云 / 蓝牙 / 数据图标形态（H25/H26）；
3. 文本输入页旋转屏幕后再按确认（H47/H68）；
4. 按键向导中"按键后 600ms 内点跳过"（H43）。

## 六、修复记录（2026-09-28）

已按 §三 清单实施，共 25 个文件（`+125 / −53`）。

### A. 崩溃 / NPE / 资源泄漏
| # | 文件 | 改动 |
| :--- | :--- | :--- |
| H17 | `KeydroidxFeedbackFragment.java` | `setFocusRow` 内 `getView()` 判空后再查 ScrollView |
| H18 | `KeydroidxFeedbackFragment.java` | `onResult` 开头 `if (!isAdded()) return;`，避免 detach 后 `requireContext()` 抛异常 |
| H19 | `KeydroidxBaseActivity.java` | 删除重复的 `registerReceiver`，只保留一次并取粘性广播 |
| H35 | `KeydroidxListPageFragment.java` | 改为 `ViewParent` → `instanceof` → 强转 |
| H39 | `KeydroidxAboutActivity.java` | 反序列化加 `instanceof` 防护（含 `java.io.Serializable` 导入） |
| H47 | `KeydroidxTextInputActivity.java` | `setOnConfirmListener` 移出 `page == null` 分支，重建后无条件重挂 |
| H68 | `keydroidx-key-core/src/main/AndroidManifest.xml` | `KeydroidxTextInputActivity` 补 `android:configChanges` |

### B. 数据正确性 / 业务逻辑
| # | 文件 | 改动 |
| :--- | :--- | :--- |
| H07 | `InstallUploader.java` | `buildInstallJson` 对 app / app_version / android_id 非空校验，缺失即抛异常（调用方有 Throwable 兜底） |
| H08 | `FeedbackUploader.java` | `relativePath` 非前缀回退改为 `File.separator + f.getName()`，不再泄漏绝对路径 |
| H13 | `KeydroidxFeedback.java` | `submit()` 增加 contact 必填校验，缺失走失败回调 |
| H14 | `KeydroidxInstall.java` | app_version 缺失时放弃上报，并去掉去重条件里的 null 短路 |
| H23 | `KeydroidxFontManager.java` | 字体文件名净化（取末段路径 + 剔除 `..`），防路径穿越 |
| H27 | `KeydroidxTextInputFragment.java` | `setMaxBytes()` 同步写回 arguments Bundle |
| H31 | `KeydroidxDashedLineDrawable.java` | `y = bounds.top + (h - mDotPx) / 2f`，修正纵向居中 |
| H37 | `KeydroidxUpdateConfig.java` | 解析 owner/repo 前剥离 `?query` 与 `#fragment` |
| H38 | `KeydroidxUpdateChecker.java` | 改 `ByteArrayOutputStream` 整体读取后一次性 UTF-8 解码 |
| H42 | `KeydroidxKeyBinding.java` | `clone()` 先 `clear()` 默认绑定，再按 `kc > 0` 拷贝 |
| H43 | `KeydroidxKeyWizardActivity.java` | `nextStep()` 开头 `handler.removeCallbacksAndMessages(null)` |

### C. 视觉 / 资源
| # | 文件 | 改动 |
| :--- | :--- | :--- |
| H15 | `KeydroidxBatteryDrawable.java` | **已回退**：产品决策认为充电绿覆盖低电量红是预期行为（充电即补电），恢复 `if (isCharging)` 并把注释改为明确表述 |
| H25 | `KeydroidxIcons.java` | `CLOUD_OFF` → `\uE2C1` |
| H26 | `KeydroidxIcons.java` | `BLUETOOTH_OFF` → `\uE1A9`；`DATA_USAGE` 注释订正为 `data_usage` |
| H50 | `res/drawable/bg_keydroidx_divider_dashed.xml` | 删除（无引用且违反"禁止 XML shape dash"红线） |
| H51 | `res/layout/dialog_keydroidx_confirm.xml` | 正文改用 `keydroidx_dialog_body_text` |
| H52/H53 | `res/layout/dialog_keydroidx_confirm.xml` | `paddingHorizontal` → `paddingStart/End`（兼容 minSdk 19） |
| H54 | `res/drawable/bg_keydroidx_selected.xml` | 改 `#662196F3`（ARGB 半透明） |
| H58 | `res/layout/fragment_keydroidx_app_picker.xml` | ScrollView `wrap_content` → `match_parent` |
| H59 | `res/layout/fragment_keydroidx_feedback.xml` | 隐私说明如实披露联系方式采集 |

### D. 死代码
| # | 文件 | 改动 |
| :--- | :--- | :--- |
| H46 | `KeydroidxDimens.java` | 删除零调用的 `textSize(TextView,float)` 及随之失效的 `TypedValue` / `TextView` 导入 |

### 验证结果
- `gradlew.bat :keydroidx-common:lintDebug :keydroidx-key-core:lintDebug :keydroidx-mini-shizuku:lintDebug :sample:lintDebug` → **BUILD SUCCESSFUL**（144 tasks，16s）
- 19 个改动 Java 文件 IDE 诊断 0 错误
- `buildInstallJson` 全仓唯一调用点 `KeydroidxInstall.doReportOnce` 已由 `catch (Throwable)` 兜底，新增校验不会逃逸成崩溃
- 删除 `bg_keydroidx_divider_dashed.xml` 后构建通过，确认无引用残留
