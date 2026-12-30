# 11 · 反馈上报与日志

> 一站式用户反馈能力：内置诺基亚风格反馈页 + 日志打包 + 经网关动态 Token 鉴权的 HTTP 上传。
> 宿主 APP 五分钟接入，网关密钥放本地配置，不入库、不进 SDK。

## 核心类

| 类 | 职责 |
|---|---|
| `KeydroidxFeedbackConfig` | 全局配置（服务根地址 / 网关动态 Token 密钥 / 应用名 / 版本 / 日志目录） |
| `KeydroidxFeedback` | 门面：`init()` 注册配置、`submit()` 上传 |
| `KeydroidxFeedbackActivity` | SDK 内置复古反馈页，开箱即用 |
| `KeydroidxTextInputFragment` | 全屏文本编辑页（反馈页的联系方式/问题描述编辑器，宿主也可复用） |
| `FeedbackUploader` | 协议实现：身份字段与设备信息组装、日志 zip 打包、调用 `TokenProvider` 生成网关动态 Token、HTTP POST 上传 |
| `TokenProvider`（不入库） | 网关动态 Token 生成实现；仓库仅提供 `TokenProvider.java.example` 模板 |
| `DeviceInfoCollector` | 设备信息采集（extras 默认值） |
| `KeydroidxCrashReporter` | 崩溃/错误日志自动上报：落「待上传」标记 → 下次启动自动上传 → 成功后重置标记 |
| `KeydroidxLog` | SDK 内置零依赖文件日志器（对齐桌面架构，支持按天轮转、级别控制与崩溃同步落盘） |

包路径：反馈与安装统计为 `io.github.cctyl.nokia.common.feedback`，日志为 `common.log.KeydroidxLog`（`keycore.feedback` 下同名桥接类已于 2026-09-06 删除；原 `keycore.log` 下的日志桥接类已随 2026-09-06 类名重构删除）；反馈页 `KeydroidxFeedbackActivity` 在 `keycore.ui`（key-core 独有）。

---

## 一、快速接入（四步）

### ① 密钥与服务地址放 `local.properties`（该文件不进 Git）

```properties
FEEDBACK_URL=https://your.server.com/api/prefix
FEEDBACK_TOKEN_SECRET=<网关服务配置里的动态 Token 密钥>
```

> 只配一个服务端根地址 `FEEDBACK_URL`（可带网关前缀，不带任何接口路径）。SDK 内部会自动拼接
> 反馈上传路径 `/upload` 与安装统计路径 `/install`，无需也不允许单独配置。
>
> 后端本身不做请求签名；鉴权由前置网关负责。SDK 每次请求会自动生成动态 `Token` 头，
> 宿主无需参与，具体生成方式不对外公开。
> `FEEDBACK_URL` 与 `FEEDBACK_TOKEN_SECRET` 都会随部署环境变化，统一放在 `local.properties`
> （该文件不进 Git），换环境只改这里，不要写死在源码或示例里。
>
> 同一份 `baseUrl` / `appName` / `tokenSecret` 也用于读取下发配置（Version Code 与变量，
> 见 [18 · 应用配置读取](./18-app-config.md)）和检查更新（[14 · 检查更新](./14-update-check.md)）。

### ② 准备 `TokenProvider.java`（该文件不入 Git）

Token 生成实现不纳入版本控制，仓库只提供空模板 `TokenProvider.java.example`
（位于 `keydroidx-common/src/main/java/io/github/cctyl/nokia/common/feedback/`）。
克隆项目后先复制模板并改名为 `TokenProvider.java`，包名与类名保持不变：

```bash
cp keydroidx-common/src/main/java/io/github/cctyl/nokia/common/feedback/TokenProvider.java.example \
   keydroidx-common/src/main/java/io/github/cctyl/nokia/common/feedback/TokenProvider.java
```

模板实现返回空字符串，项目可正常编译运行；需要对接网关时在该文件内填入自己的 Token
生成实现（第三方仓库没有对应网关时保持空实现即可）。真实的 `TokenProvider.java`
已被 `.gitignore` 忽略，不要提交到公开仓库。

### ③ 宿主 `build.gradle` 注入 BuildConfig（纯 SDK 零三方依赖）

```groovy
def localProps = new Properties()
def f = rootProject.file("local.properties")
if (f.exists()) localProps.load(new FileInputStream(f))

android {
    defaultConfig {
        buildConfigField "String", "FEEDBACK_URL",
            "\"${localProps.getProperty('FEEDBACK_URL', 'http://127.0.0.1')}\""
        buildConfigField "String", "FEEDBACK_TOKEN_SECRET",
            "\"${localProps.getProperty('FEEDBACK_TOKEN_SECRET', '')}\""
    }
    buildFeatures { buildConfig true }
}

dependencies {
    // 仅需依赖 keydroidx-key-core，禁止引入 OkHttp、协程等外部重型库
    implementation 'io.github.cctyl.nokia:keydroidx-key-core:1.0.0'
}
```

> 💡 **无 Key 友好性**：若本地未配置网关密钥，`FEEDBACK_TOKEN_SECRET` 默认赋空字符串 `""`，**项目编译与核心功能 100% 正常**。仅在提交反馈时提示「反馈功能未配置」，不会崩溃。

### ④ 初始化 + 入口跳转

在 `Application.onCreate` 或入口 Activity 中初始化（一次即可）：

**Kotlin 示例：**
```kotlin
class MyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        
        // 1. 初始化日志器（自动读取详细日志开关，安装崩溃捕获）
        KeydroidxLog.setTag("MyApp")
        KeydroidxLog.init(this)
        KeydroidxLog.installCrashHandler(this)

        // 2. 初始化反馈能力（传入 null 自动与 KeydroidxLog 目录对齐）
        KeydroidxFeedback.init(
            KeydroidxFeedbackConfig(
                BuildConfig.FEEDBACK_URL,
                BuildConfig.FEEDBACK_TOKEN_SECRET,
                "myapp", // 应用标识（需与服务端登记的名称一致）
                BuildConfig.VERSION_NAME,
                null
            )
        )
    }
}
```

**Java 示例：**
```java
public class MyApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();

        // 1. 初始化日志器
        KeydroidxLog.setTag("MyApp");
        KeydroidxLog.init(this);
        KeydroidxLog.installCrashHandler(this);

        // 2. 初始化反馈能力
        KeydroidxFeedback.init(new KeydroidxFeedbackConfig(
                BuildConfig.FEEDBACK_URL,
                BuildConfig.FEEDBACK_TOKEN_SECRET,
                "myapp",
                BuildConfig.VERSION_NAME,
                null)); // null 自动对齐 Android/data/<包名>/files/log
    }
}
```

**拉起反馈页：**
```java
// 宿主在任意菜单项或设置项中直接拉起
startActivity(new Intent(this, KeydroidxFeedbackActivity.class));
```

Manifest 权限（必须）：

```xml
<uses-permission android:name="android.permission.INTERNET" />
```

---

## 二、反馈页功能（`KeydroidxFeedbackActivity`）

继承 key-core 的 `KeydroidxBaseActivity`，自动获得统一骨架、点阵字体、主题跟随与桌面配置热同步：

- **问题类型**：值选择器行，LEFT/RIGHT 快速切换或 CENTER 弹出选项菜单（写入 extras 的 `feedback_type`）；
- **联系方式 / 问题描述**：必填。CENTER 进入全屏编辑页 `KeydroidxTextInputFragment`
  （输入区占满内容区、物理键盘直输、软键 确定/返回）；为空提交时自动定位到对应行并打开编辑页引导填写；
  编辑页压入返回栈，确定后回调写回并出栈恢复焦点；
- **主题跟随**：页面背景、行卡片、焦点高亮、文字颜色全部取自
  `KeydroidxClient.getCurrentTheme()`，与桌面当前主题实时一致（onResume 重取）；
- **附带运行日志**：强制开启不可关闭，行内实时显示「N 个文件 / X KB」，
  超限时提示「过大仅保留最新」；
- 提交中按钮置灰防连点；成功 Toast 后自动关闭；失败提示手动重试；
- 物理按键适配：方向键逐行移动焦点（不循环）、类型行 LEFT/RIGHT 切值、
  CENTER 激活当前行；左软键提交、右软键返回（按当前按键绑定动态解析）。

未调用 `init()` 或配置无效时，页面提交会给出明确错误提示。

---

## 三、生态标准日志器（`KeydroidxLog`）与目录约定

### 1. 统一日志目录

```
默认标准：Android/data/<包名>/files/log/yyyyMMdd.log
覆盖方式：KeydroidxFeedbackConfig 最后一个参数传入自定义 File
```

`KeydroidxFeedback` 与 `KeydroidxLog` 均以 `Android/data/<包名>/files/log` 为生态标准日志目录（与 `keydroidx-launcher` 桌面端完全对齐）。

### 2. `KeydroidxLog` 快速集成

宿主无需引入第三方日志框架，直接在 `Application.onCreate` 初始化：

```java
// 1.（可选）设置全局默认 TAG。
//    不调用时，init() 会自动以「应用名称」(Application label) 作为默认 TAG；
//    仅当需要自定义（应用名过长、多进程需区分等）时才显式设置。
KeydroidxLog.setTag("MyApp");

// 2. 初始化：自动读取详细日志开关，并设置文件落盘级别（开启=DEBUG，关闭=ERROR）
KeydroidxLog.init(this);

// 3. 安装崩溃落盘处理器：未捕获异常发生时，同步将堆栈刷入当日日志文件
KeydroidxLog.installCrashHandler(this);
```

**TAG 取值规则（重要）**：日志的 TAG **不是固定值**，按以下优先级解析：

1. 调用处**显式传入**的非空 TAG 优先。例如 `KeydroidxLog.d("Player", "msg")` 输出的 TAG 就是 `Player`；
2. 调用处**不传 TAG**（使用单参数重载）或传 `null`/空串时，回退到**全局默认 TAG** —— 即 `setTag(...)` 设置的值；
   未设置自定义 TAG（未调用 `setTag` 或已清除）时，则由 `init(this)` 自动以**应用名称**兜底。

因此下面的两种写法都合法，第一个字符串参数的含义就是「本条日志的来源标识」：

```java
KeydroidxLog.d("msg");           // TAG = 全局默认 TAG（setTag 值 / 应用名称）
KeydroidxLog.d("Player", "msg"); // TAG = "Player"（本条日志显式指定）
```

### 3. 详细日志级别与开关控制

`KeydroidxLog` 提供了通用持久化开关，对齐桌面端设计：

- **详细日志关闭（默认 / Release 正式版）**：`fileMinLevel = Log.ERROR`。平时仅在发生错误（`KeydroidxLog.e`）与应用崩溃（`FATAL`）时落盘，零性能开销、文件体积极小。
- **详细日志开启（排查模式 / Debug 构建）**：`fileMinLevel = Log.DEBUG`。记录所有业务 `DEBUG`、`INFO`、`WARN` 日志。
- **通用 API**：
  ```java
  // 读取当前开关（未设置时，Debug 构建默认 true，Release 构建默认 false）
  boolean enabled = KeydroidxLog.isDetailedLogEnabled(context);

  // 设置开关（自动持久化并实时更新内存中的落盘级别）
  KeydroidxLog.setDetailedLogEnabled(context, true);
  ```

---

### 4. 接入实战：在主界面或设置页增加「详细日志」开关

推荐直接放在主界面或设置页的左软键选项菜单中（如 `KeydroidxOptionsDialog`），方便用户排查问题时一键切换：

```kotlin
// 构建选项菜单列表
val isDetailedLog = KeydroidxLog.isDetailedLogEnabled(this)
val logTitle = if (isDetailedLog) "详细日志：开" else "详细日志：关"

val items = listOf(
    KeydroidxOptionsDialog.OptionItem(1, "意见反馈", KeydroidxIcons.ICON_EDIT),
    KeydroidxOptionsDialog.OptionItem(2, logTitle, KeydroidxIcons.ICON_SETTINGS),
    KeydroidxOptionsDialog.OptionItem(3, "关于", KeydroidxIcons.ICON_INFO)
)

KeydroidxOptionsDialog.show(this, "选项", items) { item ->
    when (item.id) {
        1 -> startActivity(Intent(this, KeydroidxFeedbackActivity::class.java))
        2 -> {
            val next = !KeydroidxLog.isDetailedLogEnabled(this)
            KeydroidxLog.setDetailedLogEnabled(this, next)
            val tip = if (next) "已开启详细日志（记录调试信息）" else "已关闭详细日志（仅记录错误与崩溃）"
            Toast.makeText(this, tip, Toast.LENGTH_SHORT).show()
        }
        3 -> startActivity(Intent(this, AboutActivity::class.java))
    }
}
```

---

### 5. 零成本桥接已有工程中的 `android.util.Log`

如果宿主工程中已有大量历史 `android.util.Log.d/i/w/e` 调用，无需逐一重构代码。推荐在宿主中建立一个 `NLog.kt` 门面：

```kotlin
package com.example.myapp.util

import io.github.cctyl.nokia.common.log.KeydroidxLog

object NLog {
    @JvmStatic fun v(tag: String, msg: String) = KeydroidxLog.v(tag, msg)
    @JvmStatic fun d(tag: String, msg: String) = KeydroidxLog.d(tag, msg)
    @JvmStatic fun i(tag: String, msg: String) = KeydroidxLog.i(tag, msg)
    @JvmStatic fun w(tag: String, msg: String, tr: Throwable? = null) = KeydroidxLog.w(tag, msg, tr)
    @JvmStatic fun e(tag: String, msg: String, tr: Throwable? = null) = KeydroidxLog.e(tag, msg, tr)
}
```

然后在业务 Kotlin 文件头部将 `import android.util.Log` 替换为：
```kotlin
import com.example.myapp.util.NLog as Log
```
这样文件内部现有的 `Log.d("Tag", "msg")`、`Log.e("Tag", "msg", tr)` 会自动且无缝地重定向到 `KeydroidxLog`，全部享受等级过滤、按天轮转与文件落盘能力！

> ⚠️ 注意：桥接后 `Log.d("Tag", "msg")` 中的 `"Tag"` 就是**本条日志的 TAG**，请把原调用处改成有意义的名字（如 `"Player"`），**不要保留字面量 `"Tag"`**；门面也可再加一个省略 TAG 的单参数重载，用于走全局默认 TAG（见 §2 的 TAG 取值规则）。

---

### 6. 业务代码规范打点示例

第一个字符串参数是 **TAG（日志来源标识）**，请填「模块 / 类名」这类有意义的名字，**不要写死成字面量 `"Tag"`**；
若确实不需要区分来源，可省略该参数，走全局默认 TAG（见 §2）。

```java
KeydroidxLog.d("Player", "切换歌曲: id=1001");   // TAG = Player
KeydroidxLog.i("Network", "请求完成: code=200"); // TAG = Network
KeydroidxLog.w("Cache", "缓存未命中");           // TAG = Cache
KeydroidxLog.e("Auth", "登录失败", exception);   // TAG = Auth

// 省略 TAG → 使用全局默认 TAG（setTag 值 / 应用名称）
KeydroidxLog.d("切换歌曲: id=1001");
```

### 5. 打包大小策略

| 规则 | 值 |
|---|---|
| 协议上限 | 10 MB |
| SDK 打包预算 | **9 MB**（给 meta / 协议头留余量） |
| 单文件上限 | 8 MB（超出部分截断） |
| 超限裁剪顺序 | 按 `lastModified` **越新越优先**，装不下的旧文件丢弃 |
| 全部装不下 | 发空 zip |

打包统计通过 `FeedbackUploader.ZipResult` 返回（`includedFiles` / `skippedFiles`
/ `originalTotalBytes`），供 UI 展示裁剪情况。

### 日志脱敏建议

日志可能包含用户敏感信息（手机号、token 等）。建议宿主写日志前先做正则替换脱敏；
SDK 不代做脱敏（无法理解业务语义）。

---

### `catch` 块必须记一笔（强制）

**任何 `try/catch` 的 `catch` 分支都必须用 `KeydroidxLog.e(...)` 或 `KeydroidxLog.w(...)`（带 `Throwable` 重载）记录异常。**

```java
try {
    doSomething();
} catch (IOException e) {
    // 网络/IO 失败：外部因素、预期内 → w（仅 logcat；详细日志开启时才落盘，不触发上报）
    KeydroidxLog.w("Player", "播放失败（网络/IO）: " + path, e);
} catch (JSONException e) {
    // 自家配置格式错误：不该发生、需开发者修复 → e（落盘 + 落「待上传」标记，下次启动上报）
    KeydroidxLog.e("Config", "配置解析失败，回退默认值", e);
}
```

- **禁止**：空 `catch`、只 `e.printStackTrace()`、改用 `android.util.Log`（不落盘、不标记）。
  - ❌ `catch (Exception ignored) {}`
  - ❌ `catch (Exception e) { e.printStackTrace(); }`
  - ❌ `catch (IOException e) { return null; }`
- **为什么强制**：`KeydroidxCrashReporter` 只能感知「未捕获异常」与「走过 `KeydroidxLog.e` 的错误」（详见第四节）。
  被 `catch` 且不打日志的异常既不落盘也不落标记，**上报链路完全看不到**——这是「用户报障但服务端零日志」最常见的原因。
- **选级与配额红线（重要）**：`w` 在 Release（未开详细日志）下**只进 logcat、不落盘**；只有 `e` 会**落盘 + 落「待上传」标记**，从而触发下次启动的自动上报。
  而服务端 `/upload` 限流 **20 次/天、3 次/分，超额封 IP 30 分钟**（封禁会连带手动反馈一起不可用）。因此：
  **`e` 只用于「程序自身缺陷」**（不该发生的失败：资源缺失、自家数据解析/写入失败、状态机异常、自家逻辑 bug）；
  **网络异常 / 超时 / 权限不足 / 包未安装 / 系统版本不支持 / 反射调用失败 / 资源清理失败 / 探测失败等一律用 `w`**——
  这类属于外部环境或预期内情况，UI 侧通常已有兜底提示，不需要开发者介入修复。
  同时，**常驻 / 高频路径（按键分发、光标逐帧刷新、每次渲染、网络重试、逐项遍历）一律用 `w`**。
  否则配额会被日常降级异常打满，真实崩溃反而传不出去。
- **例外（不补日志，或只补 `w`）**：
  1. `catch` 后**重新抛出**（块内有 `throw ...`）：异常继续向上传播，最终由未捕获处理器与 `KeydroidxCrashReporter` 上报，不算盲区。
  2. 日志 / 上报链路**自身**的 `catch`（`KeydroidxLog`、`KeydroidxCrashReporter`、`FeedbackUploader`、`InstallUploader`、`DeviceInfoCollector`）：
     只能 `KeydroidxLog.w` 或保持静默。此处调 `KeydroidxLog.e` 会经 `notifyErrorMarker` 再次落「待上传」标记，存在递归落盘风险。
  3. 资源清理路径（`close()` / `eglDestroy*` / `deleteQuietly` 等）：用 `w` 或不补，避免刷屏淹没真实崩溃。
  4. `keydroidx-mini-shizuku`（含 launcher 内 `mini_shizuku` 服务端模块）与 J2ME 移植代码（`javax.*` / `org.microemu.*`）：不强制，前者保持零依赖、允许 `android.util.Log`。

---

## 四、崩溃/错误日志自动上报（`KeydroidxCrashReporter`）

用户不点「意见反馈」，崩溃现场就永远拿不到。该组件把「崩溃 → 上传」做成闭环：

```
本进程任意 KeydroidxLog.e() / 未捕获异常（Error、RuntimeException…）
        ↓ 同步 + fsync 落标记（进程随时会被杀）
<logDir>/pending_report.json   ← 异常类型 / 消息 / 完整堆栈 / 进程 / 线程 / 时间
        ↓ 下次启动
uploadPendingIfAny(context) → KeydroidxFeedback.submit(附带日志 zip)
        ↓ HTTP 200
删除标记（重置）；失败则保留标记，下次启动继续尝试
```

### 1. 接入（两步）

```java
// Application 中，KeydroidxFeedback.init(...) 之后
KeydroidxCrashReporter.install(this);            // 注册标记（只注册，不上传）
KeydroidxCrashReporter.uploadPendingIfAny(this); // 上传上次遗留的报告 + 重置标记
```

多进程应用（如 `android:process=":midlet"`）：

```java
// 主进程：install() + uploadPendingIfAny()
// 子进程：只 install()（只落标记，上传交给主进程，避免重复上报）
```

### 2. 设计要点

- **标记先落盘，日志后补**：`fileCrash` 的日志写入是异步的（HandlerThread），崩溃时可能来不及落盘，
  因此标记里直接带**完整堆栈**（截断到 4000 字符）；标记文件本身也在日志目录中，
  会随日志 zip 一起上传，现场不会丢。
- **只在有标记时上传**，正常启动零网络开销；`Contact` 固定填 `自动上报`（服务端要求 1~100 字符），
  崩溃信息写入 `comment`（≤500 字符）与 `extras`（`crash_category` / `crash_type` / `crash_time` / `crash_process` / `crash_thread` / `crash_detail`）。
- **节流防封禁**：服务端 `/upload` 按出口 IP 限流（3 次/分、20 次/天，超额封禁 30 分钟，
  封禁会连带手动反馈一起不可用），故自动上报限制两次尝试间隔 ≥60 秒、每天 ≤10 次；
  被节流时标记保留，后续启动再传。手动反馈是人工操作，正常不会触到这层节流。
- **注释按字节控制（重要坑）**：`/upload` 的用户描述走 `X-Meta` **请求头**（body 只有 zip），
  服务端对 `comment` 的上限是 500 **字节**（Rust `s.len()`，超限判协议违规直接掐断 TCP，
  客户端表现为 `EOFException`）；而 SDK 的 `buildMetaJson` 是按**字符**截断的，中文 3 字节/字，
  所以长中文描述（>约 167 汉字）会失败。`KeydroidxCrashReporter` 已自行按 UTF-8 字节压到 480 以内。
- **开关**：`isAutoUploadEnabled(context)` / `setAutoUploadEnabled(context, boolean)`，默认开启。
  自动上报是静默的，日志可能含用户数据，接入方需在隐私政策中说明（可用该开关提供用户侧退出）。
- **失败不做进程内重试**（与 `FeedbackUploader` 的约定一致），只在下次启动重试一次。
- **已知盲区：被 `catch` 且不打日志的异常**。标记的唯一入口是未捕获异常与 `KeydroidxLog.e(...)`，
  因此 `catch` 里静默吞掉异常（空 `catch` / 只 `printStackTrace()` / 改用 `android.util.Log`）时，
  该异常既不落盘也不会生成标记。**规范做法见上文「`catch` 块必须记一笔（强制）」一节：`catch` 分支必须 `KeydroidxLog.e/w` 记一笔**
  （`e` → 落盘 + 落「待上传」标记，触发自动上报；`w` → **不触发上报**，且**仅在详细日志开启时才落盘**
  ——详见上文「选级与配额红线」。按「是否意外 / 是否影响功能」选级）。
  启动阶段早期崩溃、进程被系统杀死、native 崩溃（NDK SIGSEGV）、ANR 同样抓不到，属机制限制。

### 3. 排查用 API

```java
boolean pending = KeydroidxCrashReporter.hasPending(context); // 是否有待上传标记
KeydroidxCrashReporter.clearPending(context);                 // 清除标记（文件 I/O，勿在主线程）
```

---

## 五、自动附带的设备信息（extras）

| 字段 | 来源 |
|---|---|
| device_brand / device_model / device_manufacturer | `Build.*` |
| android_version / android_api | `Build.VERSION.*` |
| supported_abis（或 cpu_abi） | `Build.SUPPORTED_ABIS` |
| cpu_cores | `Runtime.availableProcessors()` |
| cpu_model / cpu_hardware | `/proc/cpuinfo` |
| cpu_max_freq_mhz / cpu_min_freq_mhz | `/sys/.../cpufreq/` |
| gpu_renderer / gpu_vendor / gpu_version | EGL 临时上下文 GL strings |
| total_mem_mb / avail_mem_mb / memory_class_mb | `ActivityManager.MemoryInfo` |
| free_disk_mb / total_disk_mb | `StatFs` |
| screen_px / screen_density | `DisplayMetrics` |
| battery_pct / charging | `ACTION_BATTERY_CHANGED` 粘性广播 |
| locale / uptime_days | `Locale` / `SystemClock` |
| device_id / system_name / system_version | 协议必填身份字段：ANDROID_ID / `android` / `Build.VERSION.RELEASE`，SDK 自动写入 `X-Meta` |
| android_id | `Settings.Secure.ANDROID_ID`（仍保留在 extras 中） |
| app_package / app_version_name / app_version_code | `PackageManager` |

全部来自系统公开 API，不含 IMEI、MAC 地址、位置等隐私敏感数据。
`android_id` 为系统公开设备标识（Android 8+ 按签名密钥+设备唯一，无额外权限）。
宿主可通过 `submit()` 的 extraInfo 参数追加自己的字段（值支持 Number/Boolean/String，
String 自动截断 200 字符，序列化后 extras 总量 ≤4096 字节）。

---

## 六、排查问题（客户端视角）

- **请求方式**：`POST`，地址即 `KeydroidxFeedbackConfig.resolveUploadUrl()`（`baseUrl + /upload`）；
- **请求体**：zip 压缩后的字节流（无日志附件时长度为 0）；
- **请求鉴权**：SDK 用配置里的网关密钥自动生成动态 `Token` 头，宿主无需参与；后端不再校验签名；
- **失败判定**：非 200 一律视为失败，静默处理；
- **断网/超时/服务端异常/配置无效**：`submit()` 的所有异常都被捕获，只通过回调返回 `false` 并写日志
  （tag `KeydroidxFeedback` / `FeedbackUploader`），**绝不抛出异常或崩溃**，后台线程执行、不阻塞主线程；
- **禁止进程内自动重试**：重试只会加剧失败，SDK 不做进程内自动重试，UI 提示用户手动再试即可
  （唯一的例外是 `KeydroidxCrashReporter` 的「下次启动重试一次」，且带间隔/每日配额节流）；
- 客户端诊断日志 tag 为 `FeedbackUploader` / `KeydroidxFeedback` / `KeydroidxCrashReporter`。

> 自建服务端的同学请直接参考 `log_upload/docs/CLIENT_API.md` 与 `log_upload/docs/PROTOCOL.md`。

---


